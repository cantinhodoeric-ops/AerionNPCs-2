package pt.aerion;

import com.mojang.blaze3d.vertex.PoseStack;
import net.fabricmc.api.ClientModInitializer;
import net.fabricmc.fabric.api.client.networking.v1.ClientPlayNetworking;
import net.fabricmc.fabric.api.client.rendering.v1.EntityRendererRegistry;
import net.minecraft.client.model.PlayerModel;
import net.minecraft.client.model.geom.ModelLayers;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.entity.EntityRendererProvider;
import net.minecraft.client.renderer.entity.HumanoidMobRenderer;
import net.minecraft.resources.ResourceLocation;

public class AerionClient implements ClientModInitializer {
    static class Desenho extends HumanoidMobRenderer<HumanNpc, PlayerModel<HumanNpc>> {
        private final PlayerModel<HumanNpc> larga, fina;

        Desenho(EntityRendererProvider.Context ctx) {
            super(ctx, new PlayerModel<>(ctx.bakeLayer(ModelLayers.PLAYER), false), 0.5f);
            larga = model;
            fina = new PlayerModel<>(ctx.bakeLayer(ModelLayers.PLAYER_SLIM), true);
        }

        @Override
        public void render(HumanNpc e, float yaw, float parcial, PoseStack pose, MultiBufferSource buffer, int luz) {
            model = Skins.obter(e.getSkin()).fina() ? fina : larga;
            super.render(e, yaw, parcial, pose, buffer, luz);
        }

        @Override public ResourceLocation getTextureLocation(HumanNpc e) {
            return Skins.obter(e.getSkin()).textura();
        }
    }

    @Override
    public void onInitializeClient() {
        EntityRendererRegistry.register(AerionMod.HUMANO, Desenho::new);
        ClientPlayNetworking.registerGlobalReceiver(Rede.Estado.TIPO,
                (pacote, contexto) -> Ecra.receber(pacote.json()));
    }
}
