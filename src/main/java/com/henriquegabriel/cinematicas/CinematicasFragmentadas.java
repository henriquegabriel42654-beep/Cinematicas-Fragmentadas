package com.henriquegabriel.cinematicas;

import com.mojang.logging.LogUtils;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.fml.ModContainer;
import net.neoforged.fml.common.Mod;
import net.neoforged.fml.loading.FMLEnvironment;
import net.neoforged.neoforge.network.event.RegisterPayloadHandlersEvent;
import org.slf4j.Logger;

/**
 * Cinemáticas Fragmentadas: cenas de abertura para os bosses do modpack.
 *
 * Quando um jogador chega perto de um boss que tem cena em config/cinematicasfragmentadas/cenas.json,
 * a câmera passeia pela arena, o nome do boss aparece na tela e só depois a luta começa.
 * Durante a cena ninguém leva dano e o boss fica parado. Cada boss mostra a cena uma vez.
 */
@Mod(CinematicasFragmentadas.MODID)
public class CinematicasFragmentadas {
    public static final String MODID = "cinematicasfragmentadas";
    public static final Logger LOGGER = LogUtils.getLogger();

    public CinematicasFragmentadas(IEventBus modBus, ModContainer container) {
        modBus.addListener(RegisterPayloadHandlersEvent.class, Rede::registrar);
        Servidor.registrar();
        if (FMLEnvironment.dist.isClient()) {
            com.henriquegabriel.cinematicas.client.ClienteCena.registrar(modBus);
        }
    }
}
