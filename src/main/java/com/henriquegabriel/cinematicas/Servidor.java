package com.henriquegabriel.cinematicas;

import com.mojang.brigadier.CommandDispatcher;
import com.mojang.brigadier.arguments.IntegerArgumentType;
import com.mojang.brigadier.context.CommandContext;
import com.mojang.brigadier.exceptions.CommandSyntaxException;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.commands.Commands;
import net.minecraft.commands.arguments.EntityArgument;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.network.chat.Component;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.common.NeoForge;
import net.neoforged.neoforge.event.RegisterCommandsEvent;
import net.neoforged.neoforge.event.entity.living.LivingChangeTargetEvent;
import net.neoforged.neoforge.event.entity.living.LivingIncomingDamageEvent;
import net.neoforged.neoforge.event.entity.player.PlayerEvent;
import net.neoforged.neoforge.event.server.ServerStartingEvent;
import net.neoforged.neoforge.event.server.ServerStoppingEvent;
import net.neoforged.neoforge.event.tick.ServerTickEvent;
import net.neoforged.neoforge.network.PacketDistributor;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Iterator;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

/**
 * Lado do servidor: percebe quando um jogador chega perto de um boss com cena, congela o boss,
 * deixa os jogadores invulneráveis e avisa os clientes. Quando a cena acaba, solta o boss.
 */
public final class Servidor {
    /** Marca gravada no boss depois que a cena dele tocou (fica salva no mundo). */
    public static final String TAG_VISTA = "cinematicasfragmentadas.vista";

    private static final class Sessao {
        final LivingEntity boss;
        final Cena cena;
        final Set<UUID> jogadores = new HashSet<>();
        final boolean noAiAntes;
        int tick;

        Sessao(LivingEntity boss, Cena cena) {
            this.boss = boss;
            this.cena = cena;
            this.noAiAntes = boss instanceof Mob mob && mob.isNoAi();
        }
    }

    private static final List<Sessao> SESSOES = new ArrayList<>();
    private static final Map<UUID, Sessao> JOGADOR_EM_CENA = new HashMap<>();

    private Servidor() { }

    public static void registrar() {
        NeoForge.EVENT_BUS.addListener(ServerStartingEvent.class, e -> Cenas.carregar());
        NeoForge.EVENT_BUS.addListener(ServerStoppingEvent.class, e -> {
            for (Sessao s : new ArrayList<>(SESSOES)) terminar(s);
        });
        NeoForge.EVENT_BUS.addListener(ServerTickEvent.Post.class, e -> tick(e.getServer()));
        NeoForge.EVENT_BUS.addListener(LivingIncomingDamageEvent.class, Servidor::aoReceberDano);
        NeoForge.EVENT_BUS.addListener(LivingChangeTargetEvent.class, Servidor::aoMudarAlvo);
        NeoForge.EVENT_BUS.addListener(PlayerEvent.PlayerLoggedOutEvent.class, e -> {
            if (e.getEntity() instanceof ServerPlayer sp) jogadorSaiu(sp);
        });
        NeoForge.EVENT_BUS.addListener(RegisterCommandsEvent.class, e -> comandos(e.getDispatcher()));
    }

    // ---------------------------------------------------------------- detecção

    private static void tick(MinecraftServer server) {
        // sessões em andamento
        Iterator<Sessao> it = SESSOES.iterator();
        List<Sessao> acabaram = new ArrayList<>();
        while (it.hasNext()) {
            Sessao s = it.next();
            s.tick++;
            if (!s.boss.isAlive() || s.boss.isRemoved() || s.jogadores.isEmpty()
                    || s.tick > s.cena.duracao + 10) {
                acabaram.add(s);
                continue;
            }
            // o boss fica parado durante a cena
            Vec3 v = s.boss.getDeltaMovement();
            s.boss.setDeltaMovement(0, Math.min(0, v.y), 0);
        }
        for (Sessao s : acabaram) terminar(s);

        // procurar bosses novos a cada meio segundo
        if (server.getTickCount() % 10 != 0 || Cenas.vazio()) return;
        double raioBusca = Cenas.maiorRaio();
        for (ServerPlayer p : server.getPlayerList().getPlayers()) {
            if (JOGADOR_EM_CENA.containsKey(p.getUUID()) || p.isSpectator() || !p.isAlive()) continue;
            if (p.isCreative() && !Cenas.criativoTambem()) continue;
            ServerLevel level = p.serverLevel();
            AABB caixa = p.getBoundingBox().inflate(raioBusca);
            for (LivingEntity e : level.getEntitiesOfClass(LivingEntity.class, caixa,
                    x -> x.isAlive() && !(x instanceof ServerPlayer) && !x.getTags().contains(TAG_VISTA))) {
                Cena cena = Cenas.daEntidade(BuiltInRegistries.ENTITY_TYPE.getKey(e.getType()));
                if (cena == null || emSessao(e)) continue;
                if (e.distanceToSqr(p) > cena.raio * cena.raio) continue;
                if (cena.exigirVisao && !p.hasLineOfSight(e)) continue;
                iniciar(e, cena, p, true, false);
                break;
            }
        }
    }

    private static boolean emSessao(Entity boss) {
        for (Sessao s : SESSOES) if (s.boss == boss) return true;
        return false;
    }

    // ---------------------------------------------------------------- início e fim

    /**
     * Começa a cena do boss.
     * @param marcar grava no boss que a cena já tocou (não toca de novo)
     * @param soGatilho mostra só para quem disparou (usado pelo comando de teste)
     */
    public static void iniciar(LivingEntity boss, Cena cena, ServerPlayer gatilho, boolean marcar, boolean soGatilho) {
        if (marcar) boss.addTag(TAG_VISTA);
        Sessao s = new Sessao(boss, cena);

        List<ServerPlayer> participantes = new ArrayList<>();
        participantes.add(gatilho);
        if (!soGatilho) {
            double r = cena.raio + 10;
            for (ServerPlayer p : gatilho.serverLevel().players()) {
                if (p == gatilho || p.isSpectator() || JOGADOR_EM_CENA.containsKey(p.getUUID())) continue;
                if (p.distanceToSqr(boss) <= r * r) participantes.add(p);
            }
        }

        if (boss instanceof Mob mob) {
            mob.setNoAi(true);
            mob.setTarget(null);
        }
        boss.setDeltaMovement(Vec3.ZERO);

        for (ServerPlayer p : participantes) {
            // fecha cena antiga, se houver
            Sessao antiga = JOGADOR_EM_CENA.remove(p.getUUID());
            if (antiga != null) antiga.jogadores.remove(p.getUUID());
            s.jogadores.add(p.getUUID());
            JOGADOR_EM_CENA.put(p.getUUID(), s);
            PacketDistributor.sendToPlayer(p, new Rede.IniciarCena(boss.getId(), cena.json));
        }

        // monstros por perto esquecem os jogadores da cena
        for (Mob m : boss.level().getEntitiesOfClass(Mob.class, boss.getBoundingBox().inflate(48))) {
            LivingEntity alvo = m.getTarget();
            if (alvo != null && JOGADOR_EM_CENA.containsKey(alvo.getUUID())) m.setTarget(null);
        }

        SESSOES.add(s);
        CinematicasFragmentadas.LOGGER.debug("Cena '{}' começou para {} jogador(es).", cena.id, participantes.size());
    }

    private static void terminar(Sessao s) {
        SESSOES.remove(s);
        MinecraftServer server = s.boss.getServer();
        ServerPlayer maisPerto = null;
        double menor = Double.MAX_VALUE;
        for (UUID id : s.jogadores) {
            JOGADOR_EM_CENA.remove(id);
            ServerPlayer p = server == null ? null : server.getPlayerList().getPlayer(id);
            if (p == null) continue;
            PacketDistributor.sendToPlayer(p, new Rede.TerminarCena(s.boss.getId()));
            if (p.level() == s.boss.level() && p.isAlive() && !p.isCreative() && !p.isSpectator()) {
                double d = p.distanceToSqr(s.boss);
                if (d < menor) {
                    menor = d;
                    maisPerto = p;
                }
            }
        }
        s.jogadores.clear();

        if (s.boss instanceof Mob mob && s.boss.isAlive()) {
            mob.setNoAi(s.noAiAntes);
            // a luta começa: o boss já sabe quem atacar
            if (!s.noAiAntes && maisPerto != null) mob.setTarget(maisPerto);
        }
    }

    /** O jogador pulou a cena, saiu do jogo ou a cena acabou do lado dele. */
    public static void jogadorSaiu(ServerPlayer p) {
        Sessao s = JOGADOR_EM_CENA.remove(p.getUUID());
        if (s != null) s.jogadores.remove(p.getUUID());
        // quando o último jogador sai, o tick seguinte termina a sessão
    }

    // ---------------------------------------------------------------- proteção durante a cena

    private static void aoReceberDano(LivingIncomingDamageEvent e) {
        LivingEntity alvo = e.getEntity();
        if (JOGADOR_EM_CENA.containsKey(alvo.getUUID())) {
            e.setCanceled(true);
            return;
        }
        for (Sessao s : SESSOES) {
            if (s.boss == alvo) {
                e.setCanceled(true);
                return;
            }
        }
    }

    private static void aoMudarAlvo(LivingChangeTargetEvent e) {
        LivingEntity novo = e.getNewAboutToBeSetTarget();
        if (novo != null && JOGADOR_EM_CENA.containsKey(novo.getUUID())) e.setCanceled(true);
    }

    // ---------------------------------------------------------------- comandos

    private static void comandos(CommandDispatcher<CommandSourceStack> d) {
        d.register(Commands.literal("cinematica")
                .requires(s -> s.hasPermission(2))
                .then(Commands.literal("tocar")
                        .then(Commands.argument("boss", EntityArgument.entity())
                                .executes(Servidor::cmdTocar)))
                .then(Commands.literal("resetar")
                        .executes(c -> cmdResetar(c, 64))
                        .then(Commands.argument("raio", IntegerArgumentType.integer(1, 512))
                                .executes(c -> cmdResetar(c, IntegerArgumentType.getInteger(c, "raio")))))
                .then(Commands.literal("recarregar")
                        .executes(c -> {
                            int n = Cenas.carregar();
                            if (n < 0) {
                                c.getSource().sendFailure(Component.literal(
                                        "Erro lendo cenas.json. Veja o log do jogo (latest.log)."));
                                return 0;
                            }
                            c.getSource().sendSuccess(() -> Component.literal(n + " cena(s) carregada(s)."), true);
                            return n;
                        }))
                .then(Commands.literal("parar")
                        .executes(c -> {
                            ServerPlayer p = c.getSource().getPlayerOrException();
                            Sessao s = JOGADOR_EM_CENA.get(p.getUUID());
                            if (s == null) {
                                c.getSource().sendFailure(Component.literal("Você não está numa cena."));
                                return 0;
                            }
                            terminar(s);
                            return 1;
                        })));
    }

    private static int cmdTocar(CommandContext<CommandSourceStack> c) throws CommandSyntaxException {
        ServerPlayer p = c.getSource().getPlayerOrException();
        Entity alvo = EntityArgument.getEntity(c, "boss");
        if (!(alvo instanceof LivingEntity boss) || alvo instanceof ServerPlayer) {
            c.getSource().sendFailure(Component.literal("Escolha um boss (uma criatura)."));
            return 0;
        }
        Cena cena = Cenas.daEntidade(BuiltInRegistries.ENTITY_TYPE.getKey(boss.getType()));
        if (cena == null) {
            c.getSource().sendFailure(Component.literal("Essa criatura não tem cena em cenas.json: "
                    + BuiltInRegistries.ENTITY_TYPE.getKey(boss.getType())));
            return 0;
        }
        if (emSessao(boss)) {
            c.getSource().sendFailure(Component.literal("A cena desse boss já está tocando."));
            return 0;
        }
        if (p.level() != boss.level()) {
            c.getSource().sendFailure(Component.literal("O boss precisa estar na mesma dimensão que você."));
            return 0;
        }
        iniciar(boss, cena, p, false, true);
        return 1;
    }

    private static int cmdResetar(CommandContext<CommandSourceStack> c, int raio) {
        CommandSourceStack src = c.getSource();
        AABB caixa = AABB.ofSize(src.getPosition(), raio * 2.0, raio * 2.0, raio * 2.0);
        int n = 0;
        for (LivingEntity e : src.getLevel().getEntitiesOfClass(LivingEntity.class, caixa)) {
            if (e.removeTag(TAG_VISTA)) n++;
        }
        final int total = n;
        src.sendSuccess(() -> Component.literal(total + " boss(es) vão mostrar a cena de novo."), true);
        return n;
    }
}
