package dev.abyss.parkour;

import com.pla.spiral_abyss.world.ArenaSession;
import dev.abyss.parkour.config.Course;
import dev.abyss.parkour.config.Settings;
import dev.abyss.parkour.core.WaveProgress;
import net.minecraft.network.chat.Component;
import net.minecraft.network.protocol.game.ClientboundSetEntityMotionPacket;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.phys.Vec3;

import java.io.IOException;
import java.util.*;

final class Round {
    enum Kind { WAVE, TEST, PREVIEW }
    final ArenaSession session;
    final Settings settings;
    final Course course;
    final Terrain terrain;
    final Kind kind;
    private final WaveProgress progress;
    private final Map<UUID, ServerPlayer> members = new HashMap<>();
    private final Map<UUID, Movement> movement = new HashMap<>();
    private int ticks;

    Round(ArenaSession session, Settings settings, Course course, Terrain terrain, Kind kind) {
        this.session = session;
        this.settings = settings;
        this.course = course;
        this.terrain = terrain;
        this.kind = kind;
        this.progress = new WaveProgress(course, kind == Kind.TEST);
    }

    boolean owns(UUID id) { return members.containsKey(id); }
    boolean enrolled(ServerPlayer p) { return members.get(p.getUUID()) == p; }
    boolean active(ServerPlayer p) {
        return enrolled(p) && !p.hasDisconnected() && session.contains(p) && p.isAlive()
                && !p.isSpectator() && (kind != Kind.WAVE || session.isCombatant(p));
    }

    void join(ServerPlayer player) {
        members.put(player.getUUID(), player);
        var state = new Movement(player, settings);
        movement.put(player.getUUID(), state);
        state.enforce();
        respawn(player);
        player.sendSystemMessage(Component.translatable("parkour.start", course.displayName()));
    }

    boolean falling(ServerPlayer p) {
        return p.getY() <= terrain.origin().getY() + course.fallY();
    }

    private void move(ServerPlayer player, double x, double y, double z, float yaw, float pitch) {
        player.stopRiding();
        if (player.isFallFlying()) player.stopFallFlying();
        player.fallDistance = 0;
        player.teleportTo(session.level(), x, y, z, yaw, pitch);
        player.setDeltaMovement(Vec3.ZERO);
        player.fallDistance = 0;
        player.connection.send(new ClientboundSetEntityMotionPacket(player));
    }

    void respawn(ServerPlayer player) {
        var s = course.spawn();
        var origin = terrain.origin();
        move(player, origin.getX() + s.x(), origin.getY() + s.y(), origin.getZ() + s.z(), s.yaw(), s.pitch());
    }

    void leave(UUID id) {
        members.remove(id);
        progress.leave(id);
        Movement state = movement.remove(id);
        if (state != null) state.release();
    }

    WaveProgress.Result tick() {
        ticks++;
        List<ServerPlayer> players;
        if (kind == Kind.WAVE) players = session.combatants();
        else {
            players = session.players();
            if (players.size() != 1 || !active(players.get(0)) || session.controller().active())
                return WaveProgress.Result.NO_PARTY;
        }
        for (var member : List.copyOf(members.values())) {
            if (!active(member)) leave(member.getUUID());
        }
        var positions = new HashMap<UUID, Course.Point>();
        var origin = terrain.origin();
        for (var p : players) {
            if (!enrolled(p)) join(p);
            movement.get(p.getUUID()).enforce();
            positions.put(p.getUUID(), new Course.Point(p.getX() - origin.getX(),
                    p.getY() - origin.getY(), p.getZ() - origin.getZ()));
        }
        if (kind == Kind.PREVIEW) return WaveProgress.Result.RUNNING;
        var frame = progress.tick(positions);
        frame.falls().forEach(id -> respawn(members.get(id)));
        if (frame.result() == WaveProgress.Result.TOO_SMALL)
            players.forEach(p -> p.sendSystemMessage(Component.translatable("parkour.too_small", frame.required())));
        if (kind == Kind.TEST && frame.result() != WaveProgress.Result.RUNNING)
            players.forEach(p -> p.sendSystemMessage(Component.translatable(
                    frame.result() == WaveProgress.Result.FINISHED ? "parkour.test_done" : "parkour.timeout")));
        if (ticks % 10 == 1) {
            var ctrl = session.controller();
            int seconds = (progress.remaining(kind == Kind.WAVE ? ctrl.remainingTicks() : Integer.MAX_VALUE - 20) + 19) / 20;
            String time = kind == Kind.TEST && course.timeLimitSeconds() == 0 ? "∞"
                    : String.format(Locale.ROOT, "%02d:%02d", seconds / 60, seconds % 60);
            var title = kind == Kind.WAVE ? Component.translatable("parkour.wave", ctrl.currentFloor(), ctrl.currentWave())
                    : Component.translatable("parkour.test");
            players.forEach(p -> p.displayClientMessage(Component.translatable("parkour.hud",
                    title, frame.arrived(), frame.required(), time), true));
        }
        return frame.result();
    }

    void close() throws IOException {
        boolean failed = false;
        try {
            var entrance = session.bounds().entrance();
            for (var p : List.copyOf(members.values())) {
                try {
                    leave(p.getUUID());
                    if (!p.hasDisconnected() && session.contains(p) && p.isAlive() && !p.isSpectator())
                        move(p, entrance.x, entrance.y, entrance.z, 180, 0);
                } catch (RuntimeException e) {
                    Parkour.LOG.error("Player return failed for {}", p.getUUID(), e);
                    failed = true;
                }
            }
        } finally { terrain.restore(); }
        if (failed) throw new IOException("Player cleanup failed");
    }
}
