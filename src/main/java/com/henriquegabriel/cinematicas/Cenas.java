package com.henriquegabriel.cinematicas;

import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import net.minecraft.resources.ResourceLocation;
import net.neoforged.fml.loading.FMLPaths;

import java.io.InputStream;
import java.io.Reader;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.HashMap;
import java.util.Map;

/** Lê config/cinematicasfragmentadas/cenas.json (e cria o arquivo na primeira vez). */
public final class Cenas {
    private static final String PADRAO = "/cinematicasfragmentadas/cenas_padrao.json";

    private static Map<ResourceLocation, Cena> porEntidade = Map.of();
    private static Map<String, Cena> porId = Map.of();
    private static boolean criativoTambem = false;

    private Cenas() { }

    public static Path arquivo() {
        return FMLPaths.CONFIGDIR.get().resolve(CinematicasFragmentadas.MODID).resolve("cenas.json");
    }

    /** Recarrega o arquivo. Devolve quantas cenas foram lidas. */
    public static int carregar() {
        Path arq = arquivo();
        try {
            if (!Files.exists(arq)) {
                Files.createDirectories(arq.getParent());
                try (InputStream in = Cenas.class.getResourceAsStream(PADRAO)) {
                    if (in != null) Files.copy(in, arq);
                }
            }
            JsonObject raiz;
            try (Reader r = Files.newBufferedReader(arq, StandardCharsets.UTF_8)) {
                raiz = JsonParser.parseReader(r).getAsJsonObject();
            }
            criativoTambem = raiz.has("criativoTambem") && raiz.get("criativoTambem").getAsBoolean();

            Map<ResourceLocation, Cena> ent = new HashMap<>();
            Map<String, Cena> ids = new HashMap<>();
            if (raiz.has("cenas") && raiz.get("cenas").isJsonArray()) {
                for (JsonElement e : raiz.getAsJsonArray("cenas")) {
                    if (!e.isJsonObject()) continue;
                    try {
                        Cena c = Cena.ler(e.getAsJsonObject());
                        if (c.quadros.isEmpty()) {
                            CinematicasFragmentadas.LOGGER.warn("Cena '{}' não tem quadros de câmera; ignorada.", c.id);
                            continue;
                        }
                        ent.put(c.entidade, c);
                        ids.put(c.id, c);
                    } catch (RuntimeException ex) {
                        CinematicasFragmentadas.LOGGER.error("Erro lendo uma cena de {}: {}", arq, ex.toString());
                    }
                }
            }
            porEntidade = ent;
            porId = ids;
            CinematicasFragmentadas.LOGGER.info("Cinemáticas Fragmentadas: {} cena(s) carregada(s).", ent.size());
            return ent.size();
        } catch (Exception ex) {
            CinematicasFragmentadas.LOGGER.error("Não consegui ler {}: {}", arq, ex.toString());
            return -1;
        }
    }

    public static Cena daEntidade(ResourceLocation id) {
        return porEntidade.get(id);
    }

    public static Cena doId(String id) {
        return porId.get(id);
    }

    public static Iterable<String> ids() {
        return porId.keySet();
    }

    public static double maiorRaio() {
        double m = 0;
        for (Cena c : porEntidade.values()) m = Math.max(m, c.raio);
        return m;
    }

    public static boolean vazio() {
        return porEntidade.isEmpty();
    }

    public static boolean criativoTambem() {
        return criativoTambem;
    }
}
