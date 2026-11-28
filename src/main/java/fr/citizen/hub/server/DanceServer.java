package fr.citizen.hub.server;

import com.mojang.brigadier.arguments.StringArgumentType;
import com.mojang.brigadier.builder.LiteralArgumentBuilder;
import fr.citizen.hub.dance.Danses;
import fr.citizen.hub.network.DanceStatePayload;
import net.minecraft.ChatFormatting;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.commands.Commands;
import net.minecraft.commands.SharedSuggestionProvider;
import net.minecraft.network.chat.ClickEvent;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.HoverEvent;
import net.minecraft.network.chat.MutableComponent;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.neoforged.neoforge.network.PacketDistributor;

import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Danses : le joueur danse jusqu'à ce qu'il avance (ou bouge).
 * Le serveur garde la liste des danseurs et prévient tous les joueurs qui ont le mod ;
 * l'animation est jouée sur le PC de chacun (voir client/DanceAnimations).
 */
public final class DanceServer {
    private DanceServer() {}

    private record State(String dance, double x, double y, double z) {}

    private static final Map<UUID, State> DANCING = new ConcurrentHashMap<>();

    /** Distance (en blocs) au-delà de laquelle on considère que le joueur a bougé. */
    private static final double MOVE = 0.45;

    public static String danceOf(ServerPlayer player) {
        State s = DANCING.get(player.getUUID());
        return s == null ? null : s.dance();
    }

    // ------------------------------------------------------------------ commandes

    /** /citizen danse … et /danse … */
    public static LiteralArgumentBuilder<CommandSourceStack> command(String name) {
        return Commands.literal(name)
                .executes(c -> { list(c.getSource().getPlayerOrException()); return 1; })
                .then(Commands.literal("stop").executes(c -> {
                    ServerPlayer p = c.getSource().getPlayerOrException();
                    if (!stop(p, true)) p.displayClientMessage(Component.literal("Tu ne danses pas.").withStyle(ChatFormatting.GRAY), true);
                    return 1;
                }))
                .then(Commands.argument("danse", StringArgumentType.word())
                        .suggests((c, b) -> SharedSuggestionProvider.suggest(Danses.ALL.stream().map(Danses.Danse::id), b))
                        .executes(c -> {
                            ServerPlayer p = c.getSource().getPlayerOrException();
                            return start(p, StringArgumentType.getString(c, "danse")) ? 1 : 0;
                        }));
    }

    private static void list(ServerPlayer player) {
        MutableComponent line = Component.literal("♪ Danses : ").withStyle(ChatFormatting.GOLD);
        for (Danses.Danse d : Danses.ALL) {
            line.append(Component.literal("[" + d.nom() + "]").withStyle(st -> st
                    .withColor(ChatFormatting.YELLOW)
                    .withClickEvent(new ClickEvent(ClickEvent.Action.RUN_COMMAND, "/citizen danse " + d.id()))
                    .withHoverEvent(new HoverEvent(HoverEvent.Action.SHOW_TEXT,
                            Component.literal("/citizen danse " + d.id())))));
            line.append(Component.literal(" "));
        }
        player.sendSystemMessage(line);
        player.sendSystemMessage(Component.literal("Pour t'arrêter, avance simplement.").withStyle(ChatFormatting.GRAY));
    }

    // ------------------------------------------------------------------ début / fin

    public static boolean start(ServerPlayer player, String id) {
        Danses.Danse d = Danses.get(id);
        if (d == null) {
            player.sendSystemMessage(Component.literal("Danse inconnue. Tape /citizen danse pour la liste.").withStyle(ChatFormatting.RED));
            return false;
        }
        if (player.isPassenger() || player.isSleeping() || player.isSwimming() || player.isFallFlying()
                || !player.onGround() || player.isSpectator()) {
            player.displayClientMessage(Component.literal("Impossible de danser maintenant : pose-toi bien sur tes deux pieds.")
                    .withStyle(ChatFormatting.RED), true);
            return false;
        }
        HubServer.stopReading(player); // on range le parchemin pour avoir les mains libres
        DANCING.put(player.getUUID(), new State(d.id(), player.getX(), player.getY(), player.getZ()));
        broadcast(player, d.id());
        player.displayClientMessage(Component.literal("♪ " + d.nom() + " — avance pour t'arrêter ♪").withStyle(ChatFormatting.GOLD), true);
        player.serverLevel().playSound(null, player.blockPosition(), SoundEvents.NOTE_BLOCK_CHIME.value(),
                SoundSource.PLAYERS, 0.6f, 1.2f);
        return true;
    }

    /** @return vrai si le joueur dansait. */
    public static boolean stop(ServerPlayer player, boolean message) {
        if (DANCING.remove(player.getUUID()) == null) return false;
        broadcast(player, "");
        if (message) player.displayClientMessage(Component.literal("Tu arrêtes de danser.").withStyle(ChatFormatting.GRAY), true);
        return true;
    }

    public static void forget(UUID id) {
        DANCING.remove(id);
    }

    /** Appelé à chaque tick du joueur : il a bougé → fin de la danse (marche aussi pour les joueurs sans le mod). */
    public static void tick(ServerPlayer player) {
        State s = DANCING.get(player.getUUID());
        if (s == null) return;
        double dx = player.getX() - s.x(), dz = player.getZ() - s.z(), dy = player.getY() - s.y();
        if (dx * dx + dz * dz > MOVE * MOVE || Math.abs(dy) > 0.6 || player.isPassenger() || player.isSleeping()
                || player.isSwimming() || player.isFallFlying() || player.isSprinting() || player.isDeadOrDying()) {
            stop(player, false);
        }
    }

    // ------------------------------------------------------------------ synchronisation

    private static void broadcast(ServerPlayer player, String dance) {
        DanceStatePayload payload = new DanceStatePayload(player.getId(), dance);
        for (ServerPlayer other : player.serverLevel().players()) {
            if (HubServer.modded(other)) PacketDistributor.sendToPlayer(other, payload);
        }
    }

    /** Un joueur qui arrive à portée voit directement la danse en cours. */
    public static void sendTo(ServerPlayer watcher, ServerPlayer target) {
        String d = danceOf(target);
        if (d != null && HubServer.modded(watcher)) {
            PacketDistributor.sendToPlayer(watcher, new DanceStatePayload(target.getId(), d));
        }
    }
}
