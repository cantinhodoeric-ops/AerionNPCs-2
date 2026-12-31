package pt.aerion;

import com.google.gson.*;
import com.mojang.serialization.JsonOps;
import com.mojang.text2speech.Narrator;
import net.fabricmc.fabric.api.client.networking.v1.ClientPlayNetworking;
import net.minecraft.client.Camera;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.AbstractButton;
import net.minecraft.client.gui.components.EditBox;
import net.minecraft.client.gui.narration.NarrationElementOutput;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.gui.screens.inventory.InventoryScreen;
import net.minecraft.network.chat.Component;
import net.minecraft.util.FormattedCharSequence;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.phys.Vec3;
import org.joml.Quaternionf;
import org.joml.Vector3f;

import java.util.*;
import java.util.function.Consumer;

/** Todas as interfaces do NPC: fala, loja e configurações. */
public class Ecra extends Screen {
    private static final int FUNDO = 0xF0101014, PAINEL = 0xFF1B1B22, BOTAO = 0xFF2A2A35,
            ATIVO = 0xFF3D6BE0, TEXTO = 0xFFFFFFFF, CINZA = 0xFFA0A0AA, OURO = 0xFFFFD45C;
    private static final String[] TIPOS = {"Normal", "Fogo", "Água", "Erva", "Elétrico", "Gelo", "Lutador",
            "Venenoso", "Terrestre", "Voador", "Psíquico", "Inseto", "Pedra", "Fantasma", "Dragão", "Sombrio",
            "Aço", "Fada"};
    private static final String[] ABAS = {"Nome", "Diálogo", "Skin", "Pokémons do NPC", "TMs", "Itens",
            "Batalha", "Apagar"};

    private JsonObject e;
    private String vista, aba = "Nome", aviso = "";
    private int tipo = 0, slot = -1, ticks = 0;
    private String confirmar = "";
    private final Map<String, String> campos = new HashMap<>(), traducoes = new HashMap<>();
    private final Map<String, Integer> rolos = new HashMap<>();
    private final List<Zona> zonas = new ArrayList<>();
    private final List<Consumer<GuiGraphics>> desenhos = new ArrayList<>();

    private record Zona(String chave, int x, int y, int w, int h, int max) {}
    private interface Celula { void criar(int i, int x, int y); }

    private Ecra(JsonObject estado) {
        super(Component.literal("Aerion"));
        e = estado;
        vista = texto(e, "vista");
    }

    static void receber(String json) {
        Minecraft mc = Minecraft.getInstance();
        JsonObject novo = JsonParser.parseString(json).getAsJsonObject();
        if (novo.has("vista") && !novo.get("vista").isJsonNull()) {
            Ecra ecra = new Ecra(novo);
            mc.setScreen(ecra);
            if (ecra.vista.equals("fala")) ecra.falar();
        } else if (mc.screen instanceof Ecra ecra && texto(ecra.e, "npc").equals(texto(novo, "npc"))) {
            // mantém o catálogo de TMs já carregado
            if (!novo.has("catalogo") && ecra.e.has("catalogo")) {
                novo.add("catalogo", ecra.e.get("catalogo"));
                novo.add("catalogoTipo", ecra.e.get("catalogoTipo"));
            }
            ecra.e = novo;
            ecra.aviso = texto(novo, "aviso");
            ecra.confirmar = "";
            ecra.rebuildWidgets();
        }
    }

    // ---------- Ajudas ----------
    private static String texto(JsonObject o, String k) {
        return o.has(k) && !o.get(k).isJsonNull() ? o.get(k).getAsString() : "";
    }

    private JsonArray lista(String k) { return e.has(k) ? e.getAsJsonArray(k) : new JsonArray(); }

    private ItemStack item(JsonObject o) {
        return ItemStack.CODEC.parse(minecraft.level.registryAccess().createSerializationContext(JsonOps.INSTANCE),
                o.get("item")).result().orElse(ItemStack.EMPTY);
    }

    private String nomeDe(JsonObject o) {
        Component c = Component.Serializer.fromJson(texto(o, "nome"), minecraft.level.registryAccess());
        return c == null ? "?" : c.getString();
    }

    private void pedir(String acao, Object... pares) {
        JsonObject o = new JsonObject();
        o.addProperty("acao", acao);
        o.addProperty("npc", texto(e, "npc"));
        for (int i = 0; i < pares.length; i += 2) o.addProperty((String) pares[i], String.valueOf(pares[i + 1]));
        ClientPlayNetworking.send(new Rede.Pedido(o.toString()));
    }

    private Entity npc() {
        UUID id = UUID.fromString(texto(e, "npc"));
        for (Entity x : minecraft.level.entitiesForRendering()) if (x.getUUID().equals(id)) return x;
        return null;
    }

    private void falar() {
        Tradutor.traduzir(texto(e, "dialogo")).thenAccept(t -> Minecraft.getInstance().execute(() -> {
            traducoes.put("dialogo", t);
            if (Minecraft.getInstance().screen == this) Narrator.getNarrator().say(t, true);
        }));
    }

    /** Texto traduzido (ou o original enquanto a tradução não chega). */
    private String tr(String original) {
        if (!traducoes.containsKey(original)) {
            var pedido = Tradutor.traduzir(original);
            traducoes.put(original, pedido.getNow(original));
            // se já estava pronta, não reconstruir o ecrã a meio do init()
            if (!pedido.isDone()) pedido.thenAccept(t -> Minecraft.getInstance().execute(() -> {
                traducoes.put(original, t);
                if (Minecraft.getInstance().screen == this) rebuildWidgets();
            }));
        }
        return traducoes.get(original);
    }

    private void ir(String nova) {
        vista = nova;
        aviso = "";
        confirmar = "";
        rolos.clear();
        rebuildWidgets();
    }

    // ---------- Componentes ----------
    private class Botao extends AbstractButton {
        private final Runnable acao;
        boolean ativo;

        Botao(int x, int y, int w, int h, String t, Runnable acao) {
            super(x, y, w, h, Component.literal(t));
            this.acao = acao;
        }

        @Override public void onPress() { acao.run(); }

        @Override protected void renderWidget(GuiGraphics g, int mx, int my, float dt) {
            g.fill(getX(), getY(), getX() + width, getY() + height, ativo ? ATIVO : BOTAO);
            if (isHoveredOrFocused()) g.renderOutline(getX(), getY(), width, height, ATIVO | 0x00606060);
            desenhar(g);
        }

        void desenhar(GuiGraphics g) {
            g.drawCenteredString(font, curto(getMessage().getString(), width - 4),
                    getX() + width / 2, getY() + (height - 8) / 2, TEXTO);
        }

        @Override protected void updateWidgetNarration(NarrationElementOutput n) { defaultButtonNarrationText(n); }
    }

    /** Cartão: imagem, nome por baixo, preço por baixo do nome. */
    private class Cartao extends Botao {
        private final ItemStack imagem;
        private final String preco;

        Cartao(int x, int y, int w, int h, ItemStack imagem, String nome, String preco, Runnable acao) {
            super(x, y, w, h, nome, acao);
            this.imagem = imagem;
            this.preco = preco;
        }

        @Override void desenhar(GuiGraphics g) {
            g.pose().pushPose();
            g.pose().translate(getX() + width / 2f - 12, getY() + 4, 0);
            g.pose().scale(1.5f, 1.5f, 1.5f);
            g.renderItem(imagem, 0, 0);
            g.pose().popPose();
            g.drawCenteredString(font, curto(getMessage().getString(), width - 4), getX() + width / 2, getY() + 32, TEXTO);
            g.drawCenteredString(font, curto(preco, width - 4), getX() + width / 2, getY() + 43, OURO);
        }
    }

    private String curto(String s, int w) {
        return font.width(s) <= w ? s : font.plainSubstrByWidth(s, w - 6) + "…";
    }

    private Botao botao(int x, int y, int w, int h, String t, Runnable acao) {
        return addRenderableWidget(new Botao(x, y, w, h, t, acao));
    }

    private EditBox campo(String chave, String inicial, int x, int y, int w, String dica) {
        EditBox c = new EditBox(font, x, y, w, 16, Component.literal(dica));
        c.setMaxLength(300);
        c.setValue(campos.computeIfAbsent(chave, k -> inicial));
        c.setResponder(v -> campos.put(chave, v));
        c.setHint(Component.literal(dica));
        return addRenderableWidget(c);
    }

    private String valor(String chave) { return campos.getOrDefault(chave, ""); }

    private void escrever(String t, int x, int y, int cor) {
        desenhos.add(g -> g.drawString(font, t, x, y, cor));
    }

    private void painel(int x, int y, int w, int h) { desenhos.add(g -> g.fill(x, y, x + w, y + h, PAINEL)); }

    /** Grelha com scroll pela roda do rato. */
    private void grelha(String chave, int x, int y, int cw, int ch, int cols, int linhas, int total, Celula c) {
        linhas = Math.max(1, linhas);
        int max = Math.max(0, (total + cols - 1) / cols - linhas);
        int rolo = Math.min(rolos.getOrDefault(chave, 0), max);
        zonas.add(new Zona(chave, x, y, cols * cw, linhas * ch, max));
        for (int i = rolo * cols; i < total && i < (rolo + linhas) * cols; i++) {
            int k = i - rolo * cols;
            c.criar(i, x + (k % cols) * cw, y + (k / cols) * ch);
        }
        if (max > 0) {
            int alt = linhas * ch, barra = Math.max(8, alt * linhas / (linhas + max));
            int by = y + (alt - barra) * rolo / max, bx = x + cols * cw;
            desenhos.add(g -> g.fill(bx, by, bx + 2, by + barra, CINZA));
        }
    }

    @Override public boolean mouseScrolled(double mx, double my, double dx, double dy) {
        for (Zona z : zonas)
            if (z.max > 0 && mx >= z.x && mx < z.x + z.w + 3 && my >= z.y && my < z.y + z.h) {
                int novo = rolos.getOrDefault(z.chave, 0) - (int) Math.signum(dy);
                rolos.put(z.chave, Math.max(0, Math.min(z.max, novo)));
                rebuildWidgets();
                return true;
            }
        return super.mouseScrolled(mx, my, dx, dy);
    }

    // ---------- Construção ----------
    @Override protected void init() {
        zonas.clear();
        desenhos.clear();
        switch (vista) {
            case "fala" -> fala();
            case "config" -> config();
            default -> loja();
        }
    }

    private void fala() {
        // As posições são atualizadas a cada frame para acompanhar o NPC
        List<String[]> opcoes = new ArrayList<>();
        String batalha = texto(e, "batalha");
        if (!batalha.equals("AO_INTERAGIR")) {
            opcoes.add(new String[]{"Vender Pokémons", "vender"});
            opcoes.add(new String[]{"Comprar TMs", "tms"});
            opcoes.add(new String[]{"Comprar itens", "itens"});
            if (batalha.equals("BOTAO")) opcoes.add(new String[]{"Batalhar", "batalhar"});
        }
        opcoes.add(new String[]{"Adeus", "sair"});
        for (int i = 0; i < opcoes.size(); i++) {
            String destino = opcoes.get(i)[1];
            botao(width / 2 + 60, height / 2 - 50 + i * 22, 120, 20, tr(opcoes.get(i)[0]), () -> {
                if (destino.equals("sair")) onClose();
                else if (destino.equals("batalhar")) { pedir("batalhar"); onClose(); }
                else ir(destino);
            });
        }
    }

    private void loja() {
        int w = Math.min(width - 20, 400), h = Math.min(height - 20, 240);
        int x = (width - w) / 2, y = (height - h) / 2;
        desenhos.add(g -> g.fill(x, y, x + w, y + h, FUNDO));
        String titulo = vista.equals("vender") ? "Vender Pokémons" : vista.equals("tms") ? "TMs" : "Itens";
        escrever(texto(e, "nome") + "  •  " + tr(titulo), x + 8, y + 8, TEXTO);
        escrever("Saldo: " + e.get("saldo").getAsLong(), x + w - 100, y + 8, OURO);
        botao(x + w - 58, y + h - 20, 52, 16, tr("Voltar"), () -> ir("fala"));
        escrever(aviso, x + 8, y + h - 16, CINZA);
        int topo = y + 24, alt = h - 48;

        if (vista.equals("tms")) {
            painel(x + 4, topo, 128, alt);
            JsonArray tms = lista("tms");
            for (int i = 0; i < TIPOS.length; i++) {
                int t = i;
                botao(x + 6 + (i % 2) * 63, topo + 2 + (i / 2) * (alt / 9), 61, alt / 9 - 2, tr(TIPOS[i]),
                        () -> { tipo = t; rolos.remove("tms"); rebuildWidgets(); }).ativo = tipo == i;
            }
            List<Integer> desteTipo = new ArrayList<>();
            for (int i = 0; i < tms.size(); i++)
                if (tms.get(i).getAsJsonObject().get("tipo").getAsInt() == tipo) desteTipo.add(i);
            if (desteTipo.isEmpty()) escrever(tr("Sem TMs deste tipo."), x + 142, topo + 8, CINZA);
            grelha("tms", x + 136, topo, 64, 57, Math.max(1, (w - 144) / 64), alt / 57, desteTipo.size(), (k, cx, cy) -> {
                int i = desteTipo.get(k);
                JsonObject o = tms.get(i).getAsJsonObject();
                addRenderableWidget(new Cartao(cx, cy, 61, 54, item(o), nomeDe(o), texto(o, "preco"),
                        () -> pedir("tm", "i", i)));
            });
            return;
        }

        boolean vender = vista.equals("vender");
        JsonArray l = lista(vender ? "meus" : "vendas");
        if (l.isEmpty()) escrever(tr(vender ? "Não tens Pokémons que eu queira comprar." : "Não há itens à venda."),
                x + 8, topo + 8, CINZA);
        int cols = (w - 12) / 76;
        grelha(vista, x + (w - cols * 76) / 2, topo, 76, 58, cols, alt / 58, l.size(), (i, cx, cy) -> {
            JsonObject o = l.get(i).getAsJsonObject();
            String nome = nomeDe(o), preco = texto(o, "preco");
            if (vender) {
                String uuid = texto(o, "uuid");
                nome += (o.get("shiny").getAsBoolean() ? " ★" : "") + " " + texto(o, "nivel");
                preco = confirmar.equals(uuid) ? tr("Confirmar?") : preco + " • " + texto(o, "onde");
                addRenderableWidget(new Cartao(cx, cy, 73, 55, item(o), nome, preco, () -> {
                    if (confirmar.equals(uuid)) pedir("vender", "v", uuid);
                    else { confirmar = uuid; rebuildWidgets(); }
                }));
            } else {
                int resta = o.get("resta").getAsInt();
                if (resta >= 0) preco += " (x" + resta + ")";
                addRenderableWidget(new Cartao(cx, cy, 73, 55, item(o), nome, preco, () -> pedir("item", "i", i)));
            }
        });
    }

    private void config() {
        int w = Math.min(width - 12, 420), h = Math.min(height - 12, 260);
        int x = (width - w) / 2, y = (height - h) / 2;
        desenhos.add(g -> g.fill(x, y, x + w, y + h, FUNDO));
        painel(x + 4, y + 4, 106, h - 8);
        for (int i = 0; i < ABAS.length; i++) {
            String a = ABAS[i];
            botao(x + 8, y + 8 + i * 22, 98, 20, a, () -> {
                aba = a;
                aviso = "";
                confirmar = "";
                if (a.equals("TMs")) pedir("catalogo", "i", tipo);
                rebuildWidgets();
            }).ativo = aba.equals(a);
        }
        int dx = x + 114, dw = w - 118;
        painel(dx, y + 4, dw, 72);
        escrever(texto(e, "nome"), dx + 6, y + 8, TEXTO);
        desenhos.add(g -> {
            if (npc() instanceof LivingEntity vivo) {
                int escala = (int) (52 / Math.max(1f, Math.max(vivo.getBbHeight(), vivo.getBbWidth())));
                InventoryScreen.renderEntityInInventoryFollowsMouse(g, dx + 2, y + 16, dx + dw - 2, y + 74,
                        escala, 0.06f, ratoX, ratoY, vivo);
            }
        });
        int py = y + 80, ph = h - 84;
        painel(dx, py, dw, ph);
        escrever(aba, dx + 6, py + 5, OURO);
        escrever(curto(aviso, dw - 12), dx + 6, py + ph - 11, CINZA);
        int cx = dx + 6, cy = py + 18, cw = dw - 14, fim = py + ph - 14;

        switch (aba) {
            case "Nome", "Diálogo", "Skin" -> {
                String chave = aba.equals("Nome") ? "nome" : aba.equals("Skin") ? "skin" : "dialogo";
                if (aba.equals("Skin") && !e.get("humano").getAsBoolean()) {
                    escrever("Só os NPCs humanos têm skin.", cx, cy, CINZA);
                    break;
                }
                campo(chave, texto(e, chave), cx, cy, cw, aba.equals("Skin") ? "Nick ou URL https (slim URL)" : aba);
                botao(cx, cy + 22, 80, 18, "Guardar", () -> pedir(chave, "v", valor(chave)));
                if (aba.equals("Diálogo")) {
                    int ty = cy + 46;
                    desenhos.add(g -> {
                        int linha = ty;
                        for (FormattedCharSequence s : font.split(Component.literal(valor("dialogo")), cw)) {
                            if (linha > fim - 8) break;
                            g.drawString(font, s, cx, linha, CINZA);
                            linha += 10;
                        }
                    });
                }
            }
            case "Pokémons do NPC" -> {
                campo("especie", "", cx, cy, cw - 120, "Nome do Pokémon");
                campo("pPokemon", "", cx + cw - 116, cy, 60, "Preço");
                botao(cx + cw - 52, cy - 1, 52, 18, "Juntar",
                        () -> pedir("compra+", "v", valor("especie"), "preco", valor("pPokemon")));
                remover("compras", "compra-", cx, cy + 22, cw - 4, fim);
            }
            case "TMs" -> {
                int meio = cw / 2;
                botao(cx, cy, 16, 16, "<", () -> mudarTipo(-1));
                botao(cx + meio - 22, cy, 16, 16, ">", () -> mudarTipo(1));
                escrever(TIPOS[tipo], cx + 22, cy + 4, TEXTO);
                campo("pTm", "", cx + meio, cy, meio - 4, "Preço da TM");
                JsonArray cat = e.has("catalogoTipo") && e.get("catalogoTipo").getAsInt() == tipo
                        ? lista("catalogo") : new JsonArray();
                grelha("catalogo", cx, cy + 20, meio - 6, 16, 1, (fim - cy - 20) / 16, cat.size(),
                        (i, bx, by) -> botao(bx, by, meio - 6, 15, "+ " + nomeDe(cat.get(i).getAsJsonObject()),
                                () -> pedir("tm+", "i", i, "tipo", tipo, "preco", valor("pTm"))));
                remover("tms", "tm-", cx + meio, cy + 20, meio - 4, fim);
            }
            case "Itens" -> {
                var inv = minecraft.player.getInventory();
                for (int i = 0; i < 36; i++) {
                    int s = i, sx = cx + (i % 9) * 17, sy = cy + (i / 9) * 17;
                    Botao b = botao(sx, sy, 16, 16, "", () -> { slot = s; rebuildWidgets(); });
                    b.ativo = slot == i;
                    desenhos.add(g -> {
                        g.pose().pushPose();
                        g.pose().translate(0, 0, 200);
                        g.renderItem(inv.getItem(s), sx, sy);
                        g.pose().popPose();
                    });
                }
                campo("pItem", "", cx, cy + 72, 56, "Preço");
                campo("stock", "", cx + 60, cy + 72, 50, "Stock ∞");
                botao(cx + 114, cy + 71, 40, 18, "Juntar", () -> pedir("item+", "i", slot,
                        "preco", valor("pItem"), "stock", valor("stock")));
                remover("vendas", "item-", cx + 160, cy, cw - 164, fim);
            }
            case "Batalha" -> {
                botao(cx, cy, cw, 16, "Modo: " + texto(e, "batalha").replace('_', ' '), () -> pedir("batalha"));
                escrever("Equipa fixa" + (e.get("aleatorio").getAsBoolean() ? "" : " (ativa)"), cx, cy + 22, TEXTO);
                campo("equipa", texto(e, "equipa"), cx, cy + 33, cw - 60, "pikachu 30, charizard 50");
                botao(cx + cw - 54, cy + 32, 54, 18, "Usar", () -> pedir("equipa", "v", valor("equipa")));
                escrever("Aleatória: qtd min max" + (e.get("aleatorio").getAsBoolean() ? " (ativa)" : ""),
                        cx, cy + 56, TEXTO);
                campo("sorteio", texto(e, "sorteio"), cx, cy + 67, cw - 60, "3 20 40");
                botao(cx + cw - 54, cy + 66, 54, 18, "Usar", () -> pedir("aleatoria", "v", valor("sorteio")));
            }
            case "Apagar" -> {
                escrever("Não há como desfazer.", cx, cy, CINZA);
                botao(cx, cy + 16, 120, 20, confirmar.equals("apagar") ? "Confirmar" : "Apagar NPC", () -> {
                    if (confirmar.equals("apagar")) { pedir("apagar"); onClose(); }
                    else { confirmar = "apagar"; rebuildWidgets(); }
                });
            }
        }
    }

    /** Lista do que o NPC tem; clicar retira. */
    private void remover(String chave, String acao, int x, int y, int w, int fim) {
        JsonArray l = lista(chave);
        grelha(chave, x, y, w, 16, 1, (fim - y) / 16, l.size(), (i, bx, by) -> {
            JsonObject o = l.get(i).getAsJsonObject();
            botao(bx, by, w - 1, 15, "✕ " + nomeDe(o) + " " + texto(o, "preco"), () -> pedir(acao, "i", i));
        });
    }

    private void mudarTipo(int d) {
        tipo = Math.floorMod(tipo + d, TIPOS.length);
        rolos.remove("catalogo");
        pedir("catalogo", "i", tipo);
        rebuildWidgets();
    }

    // ---------- Desenho ----------
    private int ratoX, ratoY;

    @Override public void renderBackground(GuiGraphics g, int mx, int my, float dt) {
        ratoX = mx;
        ratoY = my;
        if (vista.equals("fala")) balao(g, dt);
        else desenhos.forEach(d -> d.accept(g));
    }

    /** Balão por cima da cabeça do NPC, com as opções à direita. */
    private void balao(GuiGraphics g, float dt) {
        Entity n = npc();
        int ax = width / 2, ay = height / 3;
        if (n != null) {
            Camera camara = minecraft.gameRenderer.getMainCamera();
            Vec3 d = n.getPosition(dt).add(0, n.getBbHeight() + 0.6, 0).subtract(camara.getPosition());
            Vector3f v = new Vector3f((float) d.x, (float) d.y, (float) d.z)
                    .rotate(new Quaternionf(camara.rotation()).conjugate());
            if (v.z < -0.1f) {
                double f = height / 2.0 / Math.tan(Math.toRadians(minecraft.options.fov().get()) / 2);
                ax = (int) (width / 2.0 + v.x / -v.z * f);
                ay = (int) (height / 2.0 - v.y / -v.z * f);
            }
        }
        List<FormattedCharSequence> linhas = font.split(Component.literal(
                traducoes.getOrDefault("dialogo", "…")), 160);
        int bw = 172, bh = linhas.size() * 10 + 22;
        ax = Math.max(bw / 2 + 4, Math.min(width - bw / 2 - 130, ax));
        ay = Math.max(bh + 4, Math.min(height - 10, ay));
        int bx = ax - bw / 2, by = ay - bh - 6;
        g.fill(bx + 1, by - 1, bx + bw - 1, by + bh + 1, FUNDO);
        g.fill(bx, by, bx + bw, by + bh, FUNDO);
        for (int i = 0; i < 6; i++) g.fill(ax - 6 + i, by + bh + i, ax + 6 - i, by + bh + i + 1, FUNDO);
        g.drawString(font, texto(e, "nome"), bx + 6, by + 5, OURO);
        for (int i = 0; i < linhas.size(); i++) g.drawString(font, linhas.get(i), bx + 6, by + 18 + i * 10, TEXTO);

        int ox = bx + bw + 6, oy = Math.max(4, by);
        for (var filho : children())
            if (filho instanceof Botao b) {
                b.setPosition(ox, oy);
                oy += 22;
            }
    }

    @Override public void tick() {
        if (vista.equals("fala") && texto(e, "batalha").equals("AO_INTERAGIR") && ++ticks == 60) {
            pedir("batalhar");
            onClose();
        }
    }

    @Override public boolean isPauseScreen() { return false; }
}
