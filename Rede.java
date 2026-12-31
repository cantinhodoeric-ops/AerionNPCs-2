package pt.aerion;

import net.fabricmc.fabric.api.networking.v1.PayloadTypeRegistry;
import net.fabricmc.fabric.api.networking.v1.ServerPlayNetworking;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.codec.ByteBufCodecs;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceLocation;

/** Dois pacotes em JSON: o cliente faz um pedido, o servidor responde com o estado do NPC. */
public class Rede {
    public record Pedido(String json) implements CustomPacketPayload {
        public static final Type<Pedido> TIPO = new Type<>(ResourceLocation.fromNamespaceAndPath("aerion", "pedido"));
        static final StreamCodec<RegistryFriendlyByteBuf, Pedido> CODEC =
                StreamCodec.composite(ByteBufCodecs.stringUtf8(30000), Pedido::json, Pedido::new);
        @Override public Type<Pedido> type() { return TIPO; }
    }

    public record Estado(String json) implements CustomPacketPayload {
        public static final Type<Estado> TIPO = new Type<>(ResourceLocation.fromNamespaceAndPath("aerion", "estado"));
        static final StreamCodec<RegistryFriendlyByteBuf, Estado> CODEC =
                StreamCodec.composite(ByteBufCodecs.stringUtf8(262144), Estado::json, Estado::new);
        @Override public Type<Estado> type() { return TIPO; }
    }

    static void registar() {
        PayloadTypeRegistry.playC2S().register(Pedido.TIPO, Pedido.CODEC);
        PayloadTypeRegistry.playS2C().register(Estado.TIPO, Estado.CODEC);
        ServerPlayNetworking.registerGlobalReceiver(Pedido.TIPO,
                (pacote, contexto) -> Loja.pedido(contexto.player(), pacote.json()));
    }
}
