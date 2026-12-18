package com.henriquegabriel.cinematicas.client;

import com.henriquegabriel.cinematicas.Cena;
import com.henriquegabriel.cinematicas.CinematicasFragmentadas;
import com.henriquegabriel.cinematicas.Rede;
import com.mojang.blaze3d.platform.InputConstants;
import net.minecraft.client.CameraType;
import net.minecraft.client.KeyMapping;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.player.Input;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.sounds.SoundEvent;
import net.minecraft.sounds.SoundSource;
import net.minecraft.util.Mth;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.level.ClipContext;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.phys.Vec3;
import net.minecraft.world.phys.shapes.CollisionContext;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.neoforge.client.event.ClientPlayerNetworkEvent;
import net.neoforged.neoforge.client.event.ClientTickEvent;
import net.neoforged.neoforge.client.event.InputEvent;
import net.neoforged.neoforge.client.event.MovementInputUpdateEvent;
import net.neoforged.neoforge.client.event.RegisterKeyMappingsEvent;
import net.neoforged.neoforge.client.event.RenderFrameEvent;
import net.neoforged.neoforge.client.event.RenderGuiEvent;
import net.neoforged.neoforge.client.event.RenderGuiLayerEvent;
import net.neoforged.neoforge.client.event.RenderHandEvent;
import net.neoforged.neoforge.client.event.RenderHighlightEvent;
import net.neoforged.neoforge.client.event.ViewportEvent;
import net.neoforged.neoforge.common.NeoForge;
import net.neoforged.neoforge.network.PacketDistributor;
import org.lwjgl.glfw.GLFW;

/**
 * Lado do cliente: move a câmera pelos quadros da cena, desenha as faixas de cinema,
 * o título do boss, toca os sons e treme a tela.
 *
 * A câmera é uma entidade "marcador" que não existe no mundo; o jogo só olha por ela.
 */
public final class ClienteCena {
    public static final KeyMapping TECLA_PULAR = new KeyMapping(
            "key.cinematicasfragmentadas.pular", InputConstants.Type.KEYSYM, GLFW.GLFW_KEY_ENTER,
            "key.categories.cinematicasfragmentadas");

    private static final int FADE_FINAL = 10;   // ticks escurecendo no fim
    private static final int FADE_VOLTA = 12;   // ticks clareando depois da cena
    private static final int FAIXAS = 12;       // ticks para as faixas entrarem/saírem

    // estado da cena atual
    private static boolean ativa;
    private static Cena cena;
    private static int bossId;
    private static ClientLevel nivel;
    private static Entity camera;
    private static CameraType tipoCameraAntes;
    private static int tick;
    private static int fadeVolta;
    private static Vec3 posBoss = Vec3.ZERO;
    private static float yRotJogador, xRotJogador;

    // quadros já convertidos para o mundo
    private static int[] tempos = new int[0];
    private static Vec3[] posicoes = new Vec3[0];
    private static Vec3[] olhares = new Vec3[0];
    private static boolean[] saidaSuave = new boolean[0];
    private static boolean[] chegadaSuave = new boolean[0];

    private ClienteCena() { }

    public static void registrar(IEventBus modBus) {
        modBus.addListener(RegisterKeyMappingsEvent.class, e -> e.register(TECLA_PULAR));
        NeoForge.EVENT_BUS.addListener(ClientTickEvent.Post.class, e -> aoTick());
        NeoForge.EVENT_BUS.addListener(RenderFrameEvent.Pre.class, ClienteCena::aoQuadro);
        NeoForge.EVENT_BUS.addListener(ViewportEvent.ComputeCameraAngles.class, ClienteCena::aoAngulos);
        NeoForge.EVENT_BUS.addListener(ViewportEvent.ComputeFov.class, ClienteCena::aoFov);
        NeoForge.EVENT_BUS.addListener(MovementInputUpdateEvent.class, ClienteCena::aoMovimento);
        NeoForge.EVENT_BUS.addListener(InputEvent.InteractionKeyMappingTriggered.class, e -> {
            if (ativa) {
                e.setCanceled(true);
                e.setSwingHand(false);
            }
        });
        NeoForge.EVENT_BUS.addListener(RenderGuiLayerEvent.Pre.class, e -> {
            if (ativa) e.setCanceled(true);
        });
        NeoForge.EVENT_BUS.addListener(RenderHandEvent.class, e -> {
            if (ativa) e.setCanceled(true);
        });
        NeoForge.EVENT_BUS.addListener(RenderHighlightEvent.Block.class, e -> {
            if (ativa) e.setCanceled(true);
        });
        NeoForge.EVENT_BUS.addListener(RenderGuiEvent.Post.class, ClienteCena::aoDesenharTela);
        NeoForge.EVENT_BUS.addListener(ClientPlayerNetworkEvent.LoggingOut.class, e -> {
            if (ativa) terminar(false);
            fadeVolta = 0;
        });
    }

    // ---------------------------------------------------------------- início e fim

    public static void iniciar(int idBoss, String json) {
        Minecraft mc = Minecraft.getInstance();
        LocalPlayer player = mc.player;
        if (player == null || mc.level == null) return;
        if (ativa) terminar(false);

        Cena c;
        try {
            c = Cena.ler(json);
        } catch (RuntimeException ex) {
            CinematicasFragmentadas.LOGGER.error("Cena inválida recebida do servidor: {}", ex.toString());
            PacketDistributor.sendToServer(Rede.PularCena.INSTANCIA);
            return;
        }
        Entity boss = mc.level.getEntity(idBoss);
        if (boss == null || c.quadros.isEmpty()) {
            PacketDistributor.sendToServer(Rede.PularCena.INSTANCIA);
            return;
        }

        Entity marcador = EntityType.MARKER.create(mc.level);
        if (marcador == null) {
            PacketDistributor.sendToServer(Rede.PularCena.INSTANCIA);
            return;
        }

        cena = c;
        bossId = idBoss;
        nivel = mc.level;
        tick = 0;
        fadeVolta = 0;
        yRotJogador = player.getYRot();
        xRotJogador = player.getXRot();
        montarQuadros(mc.level, player, boss);

        camera = marcador;
        posicionarCamera(0);
        tipoCameraAntes = mc.options.getCameraType();
        mc.options.setCameraType(CameraType.FIRST_PERSON);
        mc.setCameraEntity(camera);
        ativa = true;
    }

    /** O servidor mandou parar (cena acabou ou boss sumiu). */
    public static void terminarDoServidor(int idBoss) {
        if (ativa && idBoss == bossId) terminar(false);
    }

    private static void terminar(boolean avisarServidor) {
        Minecraft mc = Minecraft.getInstance();
        if (mc.player != null && mc.getCameraEntity() == camera) mc.setCameraEntity(mc.player);
        if (tipoCameraAntes != null) mc.options.setCameraType(tipoCameraAntes);
        ativa = false;
        camera = null;
        cena = null;
        nivel = null;
        fadeVolta = FADE_VOLTA;
        if (avisarServidor && mc.getConnection() != null) PacketDistributor.sendToServer(Rede.PularCena.INSTANCIA);
    }

    // ---------------------------------------------------------------- quadros de câmera

    private static void montarQuadros(ClientLevel level, LocalPlayer player, Entity boss) {
        posBoss = boss.position();
        double escala = cena.escalaPelaAltura ? Math.max(0.5, boss.getBbHeight()) : 1.0;

        // "frente": do boss para o jogador (ou para onde o boss olha)
        Vec3 frente = null;
        if (cena.referenciaNoJogador) {
            Vec3 d = player.position().subtract(posBoss);
            d = new Vec3(d.x, 0, d.z);
            if (d.lengthSqr() > 0.25) frente = d.normalize();
        }
        if (frente == null) {
            float yaw = boss instanceof LivingEntity le ? le.yBodyRot : boss.getYRot();
            double r = Math.toRadians(yaw);
            frente = new Vec3(-Math.sin(r), 0, Math.cos(r));
        }
        Vec3 direita = new Vec3(-frente.z, 0, frente.x);
        Vec3 cima = new Vec3(0, 1, 0);

        int n = cena.quadros.size();
        tempos = new int[n];
        posicoes = new Vec3[n];
        olhares = new Vec3[n];
        saidaSuave = new boolean[n];
        chegadaSuave = new boolean[n];

        Vec3 olho = player.getEyePosition();
        Vec3 visao = player.getViewVector(1.0F);
        for (int i = 0; i < n; i++) {
            Cena.Quadro q = cena.quadros.get(i);
            tempos[i] = q.tempo();
            String s = q.suavizar() == null ? "" : q.suavizar().toLowerCase();
            saidaSuave[i] = s.equals("saida") || s.equals("saída") || s.equals("ambos");
            chegadaSuave[i] = s.equals("chegada") || s.equals("ambos");
            if (q.doJogador()) {
                posicoes[i] = olho;
                olhares[i] = olho.add(visao.scale(8));
                continue;
            }
            Vec3 alvo = local(q.olhar(), direita, cima, frente, escala);
            Vec3 desejado = local(q.posicao(), direita, cima, frente, escala);
            posicoes[i] = semAtravessarParede(level, alvo, desejado);
            olhares[i] = alvo;
        }
    }

    private static Vec3 local(Vec3 v, Vec3 direita, Vec3 cima, Vec3 frente, double escala) {
        return posBoss
                .add(direita.scale(v.x * escala))
                .add(cima.scale(v.y * escala))
                .add(frente.scale(v.z * escala));
    }

    /** Se houver parede entre o ponto olhado e a câmera, a câmera fica antes da parede. */
    private static Vec3 semAtravessarParede(ClientLevel level, Vec3 alvo, Vec3 desejado) {
        BlockHitResult hit = level.clip(new ClipContext(alvo, desejado,
                ClipContext.Block.VISUAL, ClipContext.Fluid.NONE, CollisionContext.empty()));
        if (hit.getType() == HitResult.Type.MISS) return desejado;
        Vec3 dir = desejado.subtract(alvo);
        double dist = dir.length();
        if (dist < 1.0E-4) return desejado;
        dir = dir.scale(1.0 / dist);
        double ate = Math.max(0.6, hit.getLocation().distanceTo(alvo) - 0.4);
        return alvo.add(dir.scale(Math.min(ate, dist)));
    }

    private static void posicionarCamera(float t) {
        int n = tempos.length;
        Vec3 pos;
        Vec3 olhar;
        if (n == 1 || t <= tempos[0]) {
            pos = posicoes[0];
            olhar = olhares[0];
        } else if (t >= tempos[n - 1]) {
            pos = posicoes[n - 1];
            olhar = olhares[n - 1];
        } else {
            int i = 0;
            while (i < n - 2 && t >= tempos[i + 1]) i++;
            float dur = Math.max(1, tempos[i + 1] - tempos[i]);
            float u = Mth.clamp((t - tempos[i]) / dur, 0F, 1F);
            boolean ini = saidaSuave[i];
            boolean fim = chegadaSuave[i + 1];
            if (ini && fim) u = u * u * (3 - 2 * u);
            else if (ini) u = u * u;
            else if (fim) u = 1 - (1 - u) * (1 - u);
            pos = catmullRom(posicoes, i, u);
            olhar = catmullRom(olhares, i, u);
        }

        Vec3 d = olhar.subtract(pos);
        double horiz = Math.sqrt(d.x * d.x + d.z * d.z);
        float yaw = (float) (Mth.atan2(d.z, d.x) * Mth.RAD_TO_DEG) - 90.0F;
        float pitch = (float) (-(Mth.atan2(d.y, horiz) * Mth.RAD_TO_DEG));
        if (d.lengthSqr() < 1.0E-6) {
            yaw = camera.getYRot();
            pitch = camera.getXRot();
        }

        camera.setPos(pos.x, pos.y, pos.z);
        camera.xo = camera.xOld = pos.x;
        camera.yo = camera.yOld = pos.y;
        camera.zo = camera.zOld = pos.z;
        camera.setYRot(yaw);
        camera.setXRot(pitch);
        camera.yRotO = yaw;
        camera.xRotO = pitch;
    }

    private static Vec3 catmullRom(Vec3[] p, int i, float u) {
        Vec3 p1 = p[i];
        Vec3 p2 = p[i + 1];
        Vec3 p0 = i > 0 ? p[i - 1] : p1.scale(2).subtract(p2);
        Vec3 p3 = i + 2 < p.length ? p[i + 2] : p2.scale(2).subtract(p1);
        double u2 = u * u;
        double u3 = u2 * u;
        return p1.scale(2)
                .add(p2.subtract(p0).scale(u))
                .add(p0.scale(2).subtract(p1.scale(5)).add(p2.scale(4)).subtract(p3).scale(u2))
                .add(p0.scale(-1).add(p1.scale(3)).subtract(p2.scale(3)).add(p3).scale(u3))
                .scale(0.5);
    }

    // ---------------------------------------------------------------- eventos

    private static void aoTick() {
        Minecraft mc = Minecraft.getInstance();
        if (fadeVolta > 0) fadeVolta--;
        if (!ativa) return;
        if (mc.player == null || mc.level == null || mc.level != nivel || !mc.player.isAlive()) {
            terminar(false);
            return;
        }
        if (TECLA_PULAR.consumeClick()) {
            while (TECLA_PULAR.consumeClick()) { /* esvaziar */ }
            terminar(true);
            return;
        }

        Entity boss = mc.level.getEntity(bossId);
        Vec3 origemSom = boss != null ? boss.position().add(0, boss.getBbHeight() * 0.6, 0) : posBoss;
        for (Cena.Som s : cena.sons) {
            if (s.tempo() == tick) {
                mc.level.playLocalSound(origemSom.x, origemSom.y, origemSom.z,
                        SoundEvent.createVariableRangeEvent(s.som()), SoundSource.HOSTILE,
                        s.volume(), s.tom(), false);
            }
        }

        tick++;
        if (tick >= cena.duracao) terminar(true);
    }

    private static float tempoAtual(float parcial) {
        return Math.min(tick + parcial, cena.duracao);
    }

    private static void aoQuadro(RenderFrameEvent.Pre e) {
        if (!ativa || camera == null) return;
        Minecraft mc = Minecraft.getInstance();
        float parcial = e.getPartialTick().getGameTimeDeltaPartialTick(true);
        posicionarCamera(tempoAtual(parcial));
        if (mc.getCameraEntity() != camera) mc.setCameraEntity(camera);
        // o jogador não vira a cabeça com o mouse durante a cena
        LocalPlayer p = mc.player;
        if (p != null) {
            p.setYRot(yRotJogador);
            p.setXRot(xRotJogador);
            p.yRotO = yRotJogador;
            p.xRotO = xRotJogador;
        }
    }

    private static void aoAngulos(ViewportEvent.ComputeCameraAngles e) {
        if (!ativa) return;
        float t = tempoAtual((float) e.getPartialTick());
        float forca = 0;
        for (Cena.Tremor tr : cena.tremores) {
            float dt = t - tr.tempo();
            if (dt >= 0 && dt < tr.duracao()) forca += tr.forca() * (1 - dt / tr.duracao());
        }
        if (forca <= 0) return;
        e.setYaw(e.getYaw() + (float) (Math.sin(t * 2.9) + Math.sin(t * 7.3)) * 0.5F * forca);
        e.setPitch(e.getPitch() + (float) (Math.sin(t * 3.7 + 1) + Math.sin(t * 9.1)) * 0.5F * forca);
        e.setRoll(e.getRoll() + (float) Math.sin(t * 5.3 + 2) * 0.6F * forca);
    }

    private static void aoFov(ViewportEvent.ComputeFov e) {
        if (ativa && cena.fov > 0) e.setFOV(cena.fov);
    }

    private static void aoMovimento(MovementInputUpdateEvent e) {
        if (!ativa) return;
        Input in = e.getInput();
        in.leftImpulse = 0;
        in.forwardImpulse = 0;
        in.up = in.down = in.left = in.right = false;
        in.jumping = false;
        in.shiftKeyDown = false;
    }

    // ---------------------------------------------------------------- tela

    private static void aoDesenharTela(RenderGuiEvent.Post e) {
        GuiGraphics g = e.getGuiGraphics();
        int w = g.guiWidth();
        int h = g.guiHeight();

        if (!ativa) {
            if (fadeVolta > 0) {
                float parcial = e.getPartialTick().getGameTimeDeltaPartialTick(true);
                float a = Mth.clamp((fadeVolta - parcial) / FADE_VOLTA, 0, 1);
                g.fill(0, 0, w, h, cor(a, 0x000000));
            }
            return;
        }

        Minecraft mc = Minecraft.getInstance();
        Font font = mc.font;
        float parcial = e.getPartialTick().getGameTimeDeltaPartialTick(true);
        float t = tempoAtual(parcial);
        int dur = cena.duracao;

        // faixas pretas de cinema
        float k = Math.min(Mth.clamp(t / FAIXAS, 0, 1), Mth.clamp((dur - t) / FAIXAS + 0.6F, 0, 1));
        k = k * k * (3 - 2 * k);
        int faixa = (int) (h * 0.11F * k);
        if (faixa > 0) {
            g.fill(0, 0, w, faixa, 0xFF000000);
            g.fill(0, h - faixa, w, h, 0xFF000000);
        }

        // título do boss
        Cena.Titulo ti = cena.titulo;
        float tt = t - ti.tempo();
        if (tt >= 0 && tt < ti.duracao() && !ti.nome().isEmpty()) {
            float a = Mth.clamp(tt / 10F, 0, 1) * Mth.clamp((ti.duracao() - tt) / 10F, 0, 1)
                    * Mth.clamp((dur - t) / FADE_FINAL, 0, 1);
            int cx = w / 2;
            int y = (int) (h * 0.30F);
            if (!ti.sobretitulo().isEmpty()) {
                texto(g, font, "— " + ti.sobretitulo() + " —", cx, y, 1.0F, cor(a * 0.85F, 0xB8B8B8));
                y += 14;
            }
            float escalaNome = 3.0F;
            // o nome "chega" um pouco maior e assenta
            float pulso = 1 + 0.15F * (1 - Mth.clamp(tt / 8F, 0, 1));
            texto(g, font, ti.nome(), cx, y, escalaNome * pulso, cor(a, ti.cor()));
            y += (int) (font.lineHeight * escalaNome) + 4;
            int larguraNome = (int) (font.width(ti.nome()) * escalaNome);
            int linha = (int) ((larguraNome + 30) * Mth.clamp(tt / 15F, 0, 1));
            if (linha > 1) g.fill(cx - linha / 2, y, cx + linha / 2, y + 1, cor(a * 0.9F, ti.cor()));
            y += 6;
            if (!ti.subtitulo().isEmpty()) {
                texto(g, font, ti.subtitulo(), cx, y, 1.25F, cor(a * 0.9F, 0xDDDDDD));
            }
        }

        // dica para pular
        if (faixa > 10) {
            String dica = TECLA_PULAR.getTranslatedKeyMessage().getString() + ": pular";
            int c = cor(0.55F * k, 0xAAAAAA);
            if (((c >>> 24) & 0xFF) >= 5) {
                g.drawString(font, dica, w - font.width(dica) - 8, h - faixa / 2 - font.lineHeight / 2, c, false);
            }
        }

        // escurece no fim
        float fim = Mth.clamp(1 - (dur - t) / FADE_FINAL, 0, 1);
        if (fim > 0) g.fill(0, 0, w, h, cor(fim, 0x000000));
    }

    private static void texto(GuiGraphics g, Font font, String s, int cx, int y, float escala, int cor) {
        if (((cor >>> 24) & 0xFF) < 5) return;
        g.pose().pushPose();
        g.pose().translate(cx, y, 0);
        g.pose().scale(escala, escala, 1);
        g.drawString(font, s, -font.width(s) / 2, 0, cor, true);
        g.pose().popPose();
    }

    private static int cor(float alfa, int rgb) {
        int a = (int) (Mth.clamp(alfa, 0, 1) * 255);
        return (a << 24) | (rgb & 0xFFFFFF);
    }
}
