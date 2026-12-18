package com.henriquegabriel.cinematicas;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.phys.Vec3;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

/**
 * Uma cena de abertura, lida de config/cinematicasfragmentadas/cenas.json.
 *
 * O servidor lê o arquivo e manda o texto JSON da cena para o cliente, que lê com esta
 * mesma classe. Assim o jogador não precisa ter o arquivo de configuração.
 *
 * Coordenadas dos quadros: [direita, cima, frente] a partir dos pés do boss.
 * "frente" aponta do boss para o jogador que disparou a cena (ou para onde o boss olha,
 * se "referencia" for "boss"). Com "escalaPelaAltura" = true, os números são multiplicados
 * pela altura do boss.
 */
public final class Cena {

    public record Quadro(int tempo, boolean doJogador, Vec3 posicao, Vec3 olhar, String suavizar) { }

    public record Som(int tempo, ResourceLocation som, float volume, float tom) { }

    public record Tremor(int tempo, int duracao, float forca) { }

    public record Titulo(int tempo, int duracao, String sobretitulo, String nome, String subtitulo, int cor) { }

    public final String id;
    public final ResourceLocation entidade;
    public final double raio;
    public final int duracao;
    public final boolean referenciaNoJogador;
    public final boolean escalaPelaAltura;
    public final boolean exigirVisao;
    public final float fov;
    public final Titulo titulo;
    public final List<Quadro> quadros;
    public final List<Som> sons;
    public final List<Tremor> tremores;
    /** Texto JSON original, enviado ao cliente. */
    public final String json;

    private Cena(JsonObject o) {
        this.json = o.toString();
        this.id = texto(o, "id", "cena");
        this.entidade = ResourceLocation.parse(texto(o, "entidade", "minecraft:pig"));
        this.raio = numero(o, "raio", 14);
        this.duracao = Math.max(20, (int) numero(o, "duracao", 140));
        this.referenciaNoJogador = !"boss".equalsIgnoreCase(texto(o, "referencia", "jogador"));
        this.escalaPelaAltura = booleano(o, "escalaPelaAltura", true);
        this.exigirVisao = booleano(o, "exigirVisao", true);
        this.fov = (float) numero(o, "fov", 0);

        JsonObject t = o.has("titulo") && o.get("titulo").isJsonObject() ? o.getAsJsonObject("titulo") : new JsonObject();
        this.titulo = new Titulo(
                (int) numero(t, "tempo", duracao / 2),
                (int) numero(t, "duracao", duracao),
                texto(t, "sobretitulo", ""),
                texto(t, "nome", ""),
                texto(t, "subtitulo", ""),
                cor(texto(t, "cor", "#FFFFFF")));

        List<Quadro> qs = new ArrayList<>();
        for (JsonElement e : lista(o, "quadros")) {
            if (!e.isJsonObject()) continue;
            JsonObject q = e.getAsJsonObject();
            qs.add(new Quadro(
                    (int) numero(q, "tempo", 0),
                    booleano(q, "jogador", false),
                    vetor(q, "posicao"),
                    vetor(q, "olhar"),
                    texto(q, "suavizar", "nenhum")));
        }
        qs.sort((a, b) -> Integer.compare(a.tempo(), b.tempo()));
        this.quadros = Collections.unmodifiableList(qs);

        List<Som> ss = new ArrayList<>();
        for (JsonElement e : lista(o, "sons")) {
            if (!e.isJsonObject()) continue;
            JsonObject s = e.getAsJsonObject();
            ResourceLocation rl = ResourceLocation.tryParse(texto(s, "som", ""));
            if (rl == null) continue;
            ss.add(new Som((int) numero(s, "tempo", 0), rl,
                    (float) numero(s, "volume", 1), (float) numero(s, "tom", 1)));
        }
        this.sons = Collections.unmodifiableList(ss);

        List<Tremor> ts = new ArrayList<>();
        for (JsonElement e : lista(o, "tremores")) {
            if (!e.isJsonObject()) continue;
            JsonObject s = e.getAsJsonObject();
            ts.add(new Tremor((int) numero(s, "tempo", 0), Math.max(1, (int) numero(s, "duracao", 20)),
                    (float) numero(s, "forca", 1)));
        }
        this.tremores = Collections.unmodifiableList(ts);
    }

    public static Cena ler(JsonObject o) {
        return new Cena(o);
    }

    public static Cena ler(String json) {
        return new Cena(JsonParser.parseString(json).getAsJsonObject());
    }

    // ---------- ajudantes de leitura ----------

    private static String texto(JsonObject o, String chave, String padrao) {
        return o.has(chave) && o.get(chave).isJsonPrimitive() ? o.get(chave).getAsString() : padrao;
    }

    private static double numero(JsonObject o, String chave, double padrao) {
        try {
            return o.has(chave) ? o.get(chave).getAsDouble() : padrao;
        } catch (RuntimeException e) {
            return padrao;
        }
    }

    private static boolean booleano(JsonObject o, String chave, boolean padrao) {
        try {
            return o.has(chave) ? o.get(chave).getAsBoolean() : padrao;
        } catch (RuntimeException e) {
            return padrao;
        }
    }

    private static JsonArray lista(JsonObject o, String chave) {
        return o.has(chave) && o.get(chave).isJsonArray() ? o.getAsJsonArray(chave) : new JsonArray();
    }

    private static Vec3 vetor(JsonObject o, String chave) {
        if (!o.has(chave) || !o.get(chave).isJsonArray()) return Vec3.ZERO;
        JsonArray a = o.getAsJsonArray(chave);
        double x = a.size() > 0 ? a.get(0).getAsDouble() : 0;
        double y = a.size() > 1 ? a.get(1).getAsDouble() : 0;
        double z = a.size() > 2 ? a.get(2).getAsDouble() : 0;
        return new Vec3(x, y, z);
    }

    private static int cor(String s) {
        try {
            String h = s.startsWith("#") ? s.substring(1) : s;
            return (int) (Long.parseLong(h, 16) & 0xFFFFFF);
        } catch (RuntimeException e) {
            return 0xFFFFFF;
        }
    }
}
