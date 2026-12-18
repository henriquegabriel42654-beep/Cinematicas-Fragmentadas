package com.henriquegabriel.cinematicas;

import io.netty.buffer.ByteBuf;
import net.minecraft.network.codec.ByteBufCodecs;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerPlayer;
import net.neoforged.neoforge.network.event.RegisterPayloadHandlersEvent;
import net.neoforged.neoforge.network.registration.PayloadRegistrar;

/** Pacotes entre servidor e cliente. */
public final class Rede {
    private Rede() { }

    /** Servidor → cliente: começa a cena do boss (id da entidade) com o JSON da cena. */
    public record IniciarCena(int boss, String json) implements CustomPacketPayload {
        public static final Type<IniciarCena> TYPE =
                new Type<>(ResourceLocation.fromNamespaceAndPath(CinematicasFragmentadas.MODID, "iniciar_cena"));
        public static final StreamCodec<ByteBuf, IniciarCena> CODEC = StreamCodec.composite(
                ByteBufCodecs.VAR_INT, IniciarCena::boss,
                ByteBufCodecs.STRING_UTF8, IniciarCena::json,
                IniciarCena::new);

        @Override
        public Type<? extends CustomPacketPayload> type() {
            return TYPE;
        }
    }

    /** Servidor → cliente: termina a cena agora (boss sumiu, comando, etc.). */
    public record TerminarCena(int boss) implements CustomPacketPayload {
        public static final Type<TerminarCena> TYPE =
                new Type<>(ResourceLocation.fromNamespaceAndPath(CinematicasFragmentadas.MODID, "terminar_cena"));
        public static final StreamCodec<ByteBuf, TerminarCena> CODEC = StreamCodec.composite(
                ByteBufCodecs.VAR_INT, TerminarCena::boss,
                TerminarCena::new);

        @Override
        public Type<? extends CustomPacketPayload> type() {
            return TYPE;
        }
    }

    /** Cliente → servidor: o jogador pulou a cena (ou ela acabou do lado dele). */
    public record PularCena() implements CustomPacketPayload {
        public static final PularCena INSTANCIA = new PularCena();
        public static final Type<PularCena> TYPE =
                new Type<>(ResourceLocation.fromNamespaceAndPath(CinematicasFragmentadas.MODID, "pular_cena"));
        public static final StreamCodec<ByteBuf, PularCena> CODEC = StreamCodec.unit(INSTANCIA);

        @Override
        public Type<? extends CustomPacketPayload> type() {
            return TYPE;
        }
    }

    public static void registrar(RegisterPayloadHandlersEvent event) {
        PayloadRegistrar r = event.registrar("1");
        // As lambdas só tocam no código do cliente quando rodam, então o servidor dedicado
        // nunca carrega a classe ClienteCena.
        r.playToClient(IniciarCena.TYPE, IniciarCena.CODEC,
                (p, ctx) -> com.henriquegabriel.cinematicas.client.ClienteCena.iniciar(p.boss(), p.json()));
        r.playToClient(TerminarCena.TYPE, TerminarCena.CODEC,
                (p, ctx) -> com.henriquegabriel.cinematicas.client.ClienteCena.terminarDoServidor(p.boss()));
        r.playToServer(PularCena.TYPE, PularCena.CODEC, (p, ctx) -> {
            if (ctx.player() instanceof ServerPlayer sp) Servidor.jogadorSaiu(sp);
        });
    }
}
