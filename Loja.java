package pt.aerion;

import com.cobblemon.mod.common.api.moves.MoveTemplate;
import com.cobblemon.mod.common.api.moves.Moves;
import com.cobblemon.mod.common.api.tms.TechnicalMachine;
import com.cobblemon.mod.common.api.types.ElementalType;
import com.cobblemon.mod.common.api.types.ElementalTypes;
import com.cobblemon.mod.common.battles.BattleRegistry;
import com.cobblemon.mod.common.item.PokemonItem;
import com.cobblemon.mod.common.pokemon.Pokemon;
import com.cobblemon.mod.common.pokemon.Species;
import com.cobblemon.mod.common.util.PlayerExtensionsKt;
import com.google.gson.*;
import com.mojang.serialization.JsonOps;
import net.fabricmc.fabric.api.networking.v1.ServerPlayNetworking;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.item.ItemStack;

import java.lang.reflect.Method;
import java.util.*;

/** Lado do servidor: valida cada pedido e envia o estado ao ecrã. */
public class Loja {
    static void msg(ServerPlayer p, String t) { p.sendSystemMessage(Component.literal(t)); }

    static JsonElement json(ServerPlayer p, ItemStack s) {
        return ItemStack.CODEC.encodeStart(p.registryAccess().createSerializationContext(JsonOps.INSTANCE), s)
                .result().orElse(JsonNull.INSTANCE);
    }

    static ItemStack ler(ServerPlayer p, JsonElement json) {
        return ItemStack.CODEC.parse(p.registryAccess().createSerializationContext(JsonOps.INSTANCE), json)
                .result().orElse(ItemStack.EMPTY);
    }

    static String nome(ServerPlayer p, Component c) { return Component.Serializer.toJson(c, p.registryAccess()); }

    private static JsonObject cartao(ServerPlayer p, ItemStack icone, Component nome, long preco) {
        JsonObject o = new JsonObject();
        o.add("item", json(p, icone));
        o.addProperty("nome", nome(p, nome));
        o.addProperty("preco", preco);
        return o;
    }

    /** vista "fala" ou "config" abre o ecrã; null só atualiza o que já está aberto. */
    static void enviar(ServerPlayer p, UUID id, String vista, String aviso) {
        enviar(p, id, vista, aviso, -1);
    }

    static void enviar(ServerPlayer p, UUID id, String vista, String aviso, int catalogo) {
        Dados.Npc n = Dados.get().npcs.get(id.toString());
        if (n == null) return;
        boolean admin = p.hasPermissions(2);
        JsonObject o = new JsonObject();
        o.addProperty("vista", vista);
        o.addProperty("aviso", aviso);
        o.addProperty("npc", id.toString());
        o.addProperty("nome", n.nome);
        o.addProperty("dialogo", n.dialogo);
        o.addProperty("skin", n.skin == null ? "" : n.skin);
        o.addProperty("humano", n.especie == null);
        o.addProperty("saldo", Dados.saldo(p.getUUID()));
        o.addProperty("batalha", n.batalha.name());
        if (admin) {
            o.addProperty("aleatorio", n.aleatorio);
            o.addProperty("equipa", String.join(", ", n.equipa));
            o.addProperty("sorteio", n.qtd + " " + n.nivelMin + " " + n.nivelMax);
        }

        JsonArray compras = new JsonArray();
        Map<String, Long> precos = new HashMap<>();
        for (Dados.Compra c : n.compras) {
            Species s = Precos.especie(c.especie);
            if (s == null) continue;
            precos.put(Precos.id(s), c.preco);
            compras.add(cartao(p, PokemonItem.from(s, Set.of(), 1, null), s.getTranslatedName(), c.preco));
        }
        o.add("compras", compras);

        JsonArray meus = new JsonArray();
        List<Pokemon> todos = new ArrayList<>();
        PlayerExtensionsKt.party(p).forEach(todos::add);
        int naEquipa = todos.size();
        PlayerExtensionsKt.pc(p).forEach(todos::add);
        for (int i = 0; i < todos.size() && meus.size() < 400; i++) {
            Pokemon pk = todos.get(i);
            Long preco = precos.get(Precos.id(pk.getSpecies()));
            if (preco == null) continue;
            JsonObject m = cartao(p, PokemonItem.from(pk.getSpecies(), Set.of(), 1, null),
                    pk.getSpecies().getTranslatedName(), preco);
            m.addProperty("uuid", pk.getUuid().toString());
            m.addProperty("nivel", pk.getLevel());
            m.addProperty("onde", i < naEquipa ? "Equipa" : "PC");
            m.addProperty("shiny", pk.getShiny());
            meus.add(m);
        }
        o.add("meus", meus);

        JsonArray vendas = new JsonArray();
        for (Dados.Venda v : n.vendas) {
            ItemStack s = ler(p, v.item);
            JsonObject m = cartao(p, s, s.getHoverName(), v.preco);
            m.addProperty("resta", v.stock < 0 ? -1
                    : Math.max(0, v.stock - v.compras.getOrDefault(p.getStringUUID(), 0)));
            vendas.add(m);
        }
        o.add("vendas", vendas);

        JsonArray tms = new JsonArray();
        for (Dados.VendaTm t : n.tms) {
            JsonObject m = new JsonObject();
            m.add("item", t.item);
            m.addProperty("nome", t.nome);
            m.addProperty("preco", t.preco);
            m.addProperty("tipo", t.tipo);
            tms.add(m);
        }
        o.add("tms", tms);

        if (admin && catalogo >= 0 && catalogo < 18) {
            JsonArray lista = new JsonArray();
            for (Tm t : catalogo(p, catalogo)) lista.add(cartao(p, t.item(), t.nome(), 0));
            o.add("catalogo", lista);
            o.addProperty("catalogoTipo", catalogo);
        }
        ServerPlayNetworking.send(p, new Rede.Estado(o.toString()));
    }

    static void pedido(ServerPlayer p, String texto) {
        try {
            JsonObject o = JsonParser.parseString(texto).getAsJsonObject();
            UUID id = UUID.fromString(o.get("npc").getAsString());
            Dados.Npc n = Dados.get().npcs.get(id.toString());
            Entity e = p.serverLevel().getEntity(id);
            if (n == null || e == null || p.distanceToSqr(e) > 144) return;
            String acao = o.get("acao").getAsString();
            String v = o.has("v") ? o.get("v").getAsString().trim() : "";
            int i = o.has("i") ? o.get("i").getAsInt() : -1;

            switch (acao) {
                case "vender" -> enviar(p, id, null, vender(p, n, UUID.fromString(v)));
                case "tm" -> enviar(p, id, null, comprarTm(p, n, i));
                case "item" -> enviar(p, id, null, comprarItem(p, n, i));
                case "batalhar" -> {
                    if (n.batalha != Dados.Batalha.DESLIGADA) Batalha.iniciar(p, id);
                }
                default -> {
                    if (!p.hasPermissions(2)) return;
                    if (acao.equals("apagar")) { NpcManager.apagar(p, id); return; }
                    if (acao.equals("catalogo")) { enviar(p, id, null, null, i); return; }
                    String erro = configurar(p, id, n, acao, v, i, o);
                    if (erro == null) Dados.guardar();
                    enviar(p, id, null, erro == null ? "Guardado." : erro,
                            acao.startsWith("tm") && o.has("tipo") ? o.get("tipo").getAsInt() : -1);
                }
            }
        } catch (RuntimeException ex) {
            ex.printStackTrace();
            msg(p, "Ocorreu um erro no NPC (vê o log do servidor).");
        }
    }

    /** Devolve null se correu bem, ou a mensagem de erro. */
    static String configurar(ServerPlayer p, UUID id, Dados.Npc n, String acao, String v, int i, JsonObject o) {
        long preco = o.has("preco") ? preco(o.get("preco").getAsString()) : -1;
        switch (acao) {
            case "nome" -> {
                if (v.isEmpty()) return "Escreve um nome.";
                n.nome = v;
                NpcManager.renomear(p, id, v);
            }
            case "dialogo" -> {
                if (v.isEmpty()) return "Escreve um diálogo.";
                n.dialogo = v;
            }
            case "skin" -> {
                if (n.especie != null) return "Só os NPCs humanos têm skin.";
                if (!v.isEmpty() && !v.matches("[A-Za-z0-9_]{3,16}") && !v.matches("(slim )?https://\\S+"))
                    return "Usa um nick ou um URL https.";
                n.skin = v;
                if (p.serverLevel().getEntity(id) instanceof HumanNpc h) h.setSkin(v);
            }
            case "compra+" -> {
                Species s = Precos.especie(v.replace(" ", ""));
                if (s == null) return "Não conheço esse Pokémon.";
                if (preco < 0) return "Preço inválido.";
                n.compras.removeIf(c -> c.especie.equals(Precos.id(s)));
                Dados.Compra c = new Dados.Compra();
                c.especie = Precos.id(s);
                c.preco = preco;
                n.compras.add(c);
            }
            case "compra-" -> { if (i >= 0 && i < n.compras.size()) n.compras.remove(i); }
            case "tm+" -> {
                int tipo = o.get("tipo").getAsInt();
                List<Tm> l = catalogo(p, tipo);
                if (i < 0 || i >= l.size()) return "TM inválida.";
                if (preco < 0) return "Escreve primeiro o preço.";
                Dados.VendaTm t = new Dados.VendaTm();
                t.item = json(p, l.get(i).item());
                t.nome = nome(p, l.get(i).nome());
                t.tipo = tipo;
                t.preco = preco;
                n.tms.removeIf(x -> x.item.equals(t.item));
                n.tms.add(t);
            }
            case "tm-" -> { if (i >= 0 && i < n.tms.size()) n.tms.remove(i); }
            case "item+" -> {
                if (i < 0 || i >= 36 || p.getInventory().getItem(i).isEmpty()) return "Escolhe um item.";
                int stock = o.get("stock").getAsString().isBlank() ? -1
                        : Admin.numero(o.get("stock").getAsString().trim());
                if (preco < 0 || (stock != -1 && stock < 1)) return "Preço ou stock inválido.";
                Dados.Venda nova = new Dados.Venda();
                nova.item = json(p, p.getInventory().getItem(i));
                nova.preco = preco;
                nova.stock = stock;
                n.vendas.add(nova);
            }
            case "item-" -> { if (i >= 0 && i < n.vendas.size()) n.vendas.remove(i); }
            case "batalha" -> n.batalha = Dados.Batalha.values()[(n.batalha.ordinal() + 1) % 3];
            case "equipa" -> { if (!Admin.equipa(n, v)) return "Ex: pikachu 30, charizard 50"; }
            case "aleatoria" -> { if (!Admin.aleatoria(n, v)) return "Ex: 3 20 40"; }
            default -> { return "Ação desconhecida."; }
        }
        return null;
    }

    /** Aceita 5000, 5k, 1.5k ou 1,5k. */
    static long preco(String s) {
        s = s.trim().toLowerCase(Locale.ROOT).replace(',', '.');
        int mult = 1;
        if (s.endsWith("k")) { mult = 1000; s = s.substring(0, s.length() - 1); }
        if (!s.matches("\\d{1,9}(\\.\\d{1,3})?")) return -1;
        return Math.round(Double.parseDouble(s) * mult);
    }

    static String vender(ServerPlayer p, Dados.Npc n, UUID uuid) {
        if (BattleRegistry.INSTANCE.getBattleByParticipatingPlayer(p) != null) return "Estás numa batalha.";
        var equipa = PlayerExtensionsKt.party(p);
        var pc = PlayerExtensionsKt.pc(p);
        Pokemon alvo = null;
        boolean naEquipa = false;
        int total = 0;
        for (Pokemon pk : equipa) {
            total++;
            if (pk.getUuid().equals(uuid)) { alvo = pk; naEquipa = true; }
        }
        for (Pokemon pk : pc) if (pk.getUuid().equals(uuid)) alvo = pk;
        if (alvo == null) return "Já não tens esse Pokémon.";
        if (naEquipa && total <= 1) return "Não podes vender o último Pokémon da equipa.";
        if (!alvo.heldItem().isEmpty()) return "Retira primeiro o item que ele segura.";
        String especie = Precos.id(alvo.getSpecies());
        Dados.Compra c = n.compras.stream().filter(x -> x.especie.equals(especie)).findFirst().orElse(null);
        if (c == null) return "Este NPC não compra esse Pokémon.";
        alvo.recall();
        if (!(naEquipa ? equipa.remove(alvo) : pc.remove(alvo))) return "Não foi possível vender.";
        Dados.get().saldos.merge(p.getStringUUID(), c.preco, Long::sum);
        Dados.guardar();
        return "Vendido por " + c.preco + " moedas.";
    }

    static String comprarTm(ServerPlayer p, Dados.Npc n, int i) {
        if (i < 0 || i >= n.tms.size()) return "Essa TM já não está à venda.";
        Dados.VendaTm t = n.tms.get(i);
        ItemStack s = ler(p, t.item);
        if (s.isEmpty()) return "Essa TM já não existe.";
        if (!Dados.pagar(p.getUUID(), t.preco)) return "Não tens dinheiro suficiente.";
        p.getInventory().placeItemBackInInventory(s);
        return "TM comprada.";
    }

    static String comprarItem(ServerPlayer p, Dados.Npc n, int i) {
        if (i < 0 || i >= n.vendas.size()) return "Esse item já não está à venda.";
        Dados.Venda v = n.vendas.get(i);
        int ja = v.compras.getOrDefault(p.getStringUUID(), 0);
        ItemStack s = ler(p, v.item);
        if (s.isEmpty()) return "Esse item já não existe.";
        if (v.stock >= 0 && ja >= v.stock) return "Já atingiste o limite deste item.";
        if (!Dados.pagar(p.getUUID(), v.preco)) return "Não tens dinheiro suficiente.";
        v.compras.put(p.getStringUUID(), ja + 1);
        Dados.guardar();
        p.getInventory().placeItemBackInInventory(s);
        return "Compra feita.";
    }

    // ---------- Catálogo de TMs (ordem dos tipos igual à do ecrã) ----------
    record Tm(ItemStack item, String golpe, Component nome) {}

    static List<Tm> catalogo(ServerPlayer p, int indice) {
        ElementalType[] tipos = {ElementalTypes.NORMAL, ElementalTypes.FIRE, ElementalTypes.WATER,
                ElementalTypes.GRASS, ElementalTypes.ELECTRIC, ElementalTypes.ICE, ElementalTypes.FIGHTING,
                ElementalTypes.POISON, ElementalTypes.GROUND, ElementalTypes.FLYING, ElementalTypes.PSYCHIC,
                ElementalTypes.BUG, ElementalTypes.ROCK, ElementalTypes.GHOST, ElementalTypes.DRAGON,
                ElementalTypes.DARK, ElementalTypes.STEEL, ElementalTypes.FAIRY};
        List<Tm> lista = new ArrayList<>();
        if (indice < 0 || indice >= tipos.length) return lista;
        TechnicalMachine[] todas = TechnicalMachine.Companion
                .filterTms(null, tipos[indice], null, null, true).toArray(TechnicalMachine[]::new);
        for (TechnicalMachine t : todas) {
            MoveTemplate g = golpeDe(t);
            ItemStack s = t.createItemStack();
            lista.add(new Tm(s, g == null ? s.getHoverName().getString() : g.getName(),
                    g == null ? s.getHoverName() : g.getDisplayName()));
        }
        lista.sort(Comparator.comparing(Tm::golpe));
        return lista;
    }

    /** Descobre o golpe de uma TM sem depender do nome exato do campo na versão do Cobblemon. */
    static MoveTemplate golpeDe(TechnicalMachine tm) {
        List<Method> metodos = new ArrayList<>(Arrays.asList(tm.getClass().getMethods()));
        metodos.sort(Comparator.comparingInt(x -> x.getName().toLowerCase().contains("move") ? 0 : 1));
        for (Method x : metodos) {
            if (x.getParameterCount() != 0 || !x.getName().startsWith("get") || x.getName().equals("getClass")) continue;
            try {
                Object v = x.invoke(tm);
                if (v instanceof MoveTemplate g) return g;
                if (v == null) continue;
                String s = v.toString();
                MoveTemplate g = Moves.INSTANCE.getByName(s.substring(s.lastIndexOf(':') + 1));
                if (g != null) return g;
            } catch (ReflectiveOperationException ignored) { }
        }
        return null;
    }
}
