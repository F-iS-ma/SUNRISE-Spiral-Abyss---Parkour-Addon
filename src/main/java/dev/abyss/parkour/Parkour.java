package dev.abyss.parkour;

import com.pla.spiral_abyss.encounter.data.FloorDefinition;
import com.pla.spiral_abyss.network.AbyssNetwork;
import com.pla.spiral_abyss.encounter.data.MobCategory;
import com.pla.spiral_abyss.world.AbyssParties;
import com.pla.spiral_abyss.world.ArenaSession;
import dev.abyss.parkour.config.*;
import dev.abyss.parkour.core.WaveProgress;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerPlayer;
import net.minecraftforge.event.RegisterCommandsEvent;
import net.minecraftforge.event.TickEvent;
import net.minecraftforge.event.entity.player.PlayerEvent;
import net.minecraftforge.event.server.*;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;
import net.minecraftforge.fml.loading.FMLPaths;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.io.IOException;
import java.nio.file.Path;
import java.util.*;

@Mod(Parkour.ID)
@Mod.EventBusSubscriber(modid = Parkour.ID)
public final class Parkour {
    public static final String ID = "spiral_abyss_parkour";
    static final Logger LOG = LoggerFactory.getLogger(ID);
    // Accessed only from the logical server. Arena identity changes when a lease is reused.
    private static final Map<ArenaSession, Round> rounds = new IdentityHashMap<>();
    private static Config current;

    static Path root() { return FMLPaths.CONFIGDIR.get().resolve(ID); }

    static Config validate() throws IOException {
        Config next = new ConfigLoader(root()).load(Structures::read, bytes -> Structures.background(bytes).size());
        for (var course : next.courses().values()) {
            try { Structures.checkSpawn(course, next.structure(course.id())); }
            catch (Exception ex) {
                throw new IOException(course.id() + " (" + course.structure() + ") spawn: " + ex.getMessage(), ex);
            }
        }
        return next;
    }

    static Config reload() throws IOException {
        Config next = validate();
        current = next;
        return next;
    }

    static Config config() {
        if (current == null) throw new IllegalStateException("Run /abyssparkour validate and reload");
        return current;
    }

    public static Config snapshot() { return current; }

    @SubscribeEvent
    public static void start(ServerStartingEvent event) {
        Terrain.recover(event.getServer());
        try {
            new ConfigLoader(root()).seed();
            LOG.info("Loaded {} parkour courses", reload().courses().size());
        } catch (Exception e) {
            LOG.error("Parkour disabled until /abyssparkour reload succeeds", e);
        }
    }

    @SubscribeEvent
    public static void register(RegisterCommandsEvent event) {
        ParkourCommands.register(event.getDispatcher());
    }

    @SubscribeEvent
    public static void stopping(ServerStoppingEvent event) {
        List.copyOf(rounds.keySet()).forEach(Parkour::close);
    }

    @SubscribeEvent
    public static void stopped(ServerStoppedEvent event) {
        rounds.clear();
        current = null;
        ParkourCommands.clear();
    }

    @SubscribeEvent
    public static void respawned(PlayerEvent.PlayerRespawnEvent event) {
        if (event.getEntity() instanceof ServerPlayer player) ParkourCommands.respawned(player);
    }

    @SubscribeEvent
    public static void logout(PlayerEvent.PlayerLoggedOutEvent event) {
        if (event.getEntity() instanceof ServerPlayer p) {
            ParkourCommands.logout(p.getUUID());
            for (var round : List.copyOf(rounds.values())) {
                if (round.enrolled(p)) leave(round.session, p.getUUID());
            }
        }
    }

    // Never replace just the non-boss portion of a protected floor.
    public static boolean assigned(Config config, FloorDefinition floor) {
        if (config == null || floor == null || floor.waves().size() != 3
                || !config.assignments().containsKey(new Config.Slot(floor.number(), 1))) return false;
        return config.settings().allowBossReplacement() || floor.waves().stream().noneMatch(wave ->
                !wave.bosses().isEmpty() || wave.categories().getOrDefault(MobCategory.BOSS, 0) > 0
                || wave.waveTypes().stream().flatMap(t -> t.groups().stream())
                        .anyMatch(g -> g.category() == MobCategory.BOSS));
    }

    public static boolean begin(ArenaSession session, Config config, FloorDefinition floor, int index) {
        if (session.endless() || !assigned(config, floor)) return false;
        var controller = session.controller();
        int number = index + 1;
        long seed = config.settings().rerollOnRetry()
                ? controller.runId().getMostSignificantBits() : session.endlessSeed(number);
        Course course = config.select(controller.currentFloor(), number, seed);
        if (course == null) return false;
        var players = session.combatants();
        if (course.completion().mode() == Course.Mode.COUNT &&
                course.completion().requiredPlayers() > players.size()) {
            players.forEach(p -> p.sendSystemMessage(Component.translatable("parkour.too_small",
                    course.completion().requiredPlayers())));
            throw new IllegalStateException("Insufficient party for " + course.id());
        }
        try { open(session, config, course, Round.Kind.WAVE, players); }
        catch (IOException e) { throw new IllegalStateException("Cannot place " + course.id(), e); }
        return true;
    }

    private static void open(ArenaSession session, Config config, Course course, Round.Kind kind,
                             List<ServerPlayer> players) throws IOException {
        if (rounds.containsKey(session) || players.isEmpty()) throw new IOException("Arena busy or empty");
        var scene = Terrain.prepare(session, course, config.structure(course.id()), config.background(course.id()));
        var round = new Round(session, config.settings(), course, scene, kind);
        rounds.put(session, round);
        try {
            scene.ledge(true);
            players.forEach(round::join);
        }
        catch (RuntimeException ex) { close(session); throw ex; }
    }

    public record Outcome(WaveProgress.Result result, int stars) {}

    public static boolean transitioning(ArenaSession session) {
        Round round = rounds.get(session);
        return round != null && round.transitioning();
    }

    public static AbyssNetwork.EncounterStatus hud(ArenaSession session, AbyssNetwork.EncounterStatus status, int lastStars) {
        Round round = rounds.get(session);
        List<AbyssNetwork.ChallengeView> views;
        int seconds = status.seconds();
        if (round == null || round.kind != Round.Kind.WAVE) {
            views = List.of(new AbyssNetwork.ChallengeView(Component.translatable(lastStars > 0 ?
                    "parkour.scored" : "parkour.ready", lastStars), 0, 0, lastStars > 0, false));
        } else {
            int elapsed = round.elapsed();
            int earned = elapsed == 0 ? 3 : round.course.stars().earned(elapsed);
            boolean done = round.transitioning() && elapsed > 0;
            var limits = round.course.stars();
            views = List.of(
                    new AbyssNetwork.ChallengeView(Component.translatable("parkour.finish"), 0, 0, done, false),
                    new AbyssNetwork.ChallengeView(Component.translatable("parkour.two", limits.twoSeconds()), 0, 0, done && earned >= 2, earned < 2),
                    new AbyssNetwork.ChallengeView(Component.translatable("parkour.three", limits.threeSeconds()), 0, 0, done && earned == 3, earned < 3));
            if (round.course.timeLimitSeconds() > 0)
                seconds = Math.min(seconds, Math.max(0, round.course.timeLimitSeconds() - elapsed / 20));
        }
        return new AbyssNetwork.EncounterStatus(true, status.preparing(), status.floor(), status.wave(),
                0, 0, seconds, status.countdownSeconds(), views);
    }

    public static Outcome tick(ArenaSession session) {
        Round round = rounds.get(session);
        var closed = new Outcome(WaveProgress.Result.CLOSED, 0);
        if (round == null) return closed;
        try {
            var result = round.tick();
            if (result == WaveProgress.Result.RUNNING) return new Outcome(result, 0);
            List<ServerPlayer> recipients = result == WaveProgress.Result.FINISHED
                    ? List.copyOf(round.kind == Round.Kind.TEST ? session.players() : session.combatants()) : List.of();
            if (!finish(session)) return closed;
            int stars = result == WaveProgress.Result.FINISHED ? round.course.stars().earned(round.elapsed()) : 0;
            if (stars > 0 && round.kind != Round.Kind.PREVIEW) {
                String time = String.format(Locale.ROOT, "%.2f", round.elapsed() / 20.0);
                recipients.forEach(p -> p.sendSystemMessage(Component.translatable(
                        "parkour.record", round.course.displayName(), time, stars)));
            }
            return new Outcome(result, stars);
        } catch (Exception e) {
            LOG.error("Parkour failed in {}", session.host(), e);
            close(session);
            return closed;
        }
    }

    public static boolean contain(ArenaSession session, ServerPlayer player) {
        Round round = rounds.get(session);
        if (round == null || !round.active(player)) return false;
        round.contain(player);
        return true;
    }

    public static void leave(ArenaSession session, UUID id) {
        Round round = rounds.get(session);
        if (round == null) return;
        if (round.kind != Round.Kind.WAVE && round.owns(id)) close(session);
        else round.leave(id);
    }

    public static void close(ArenaSession session) { finish(session); }

    private static boolean finish(ArenaSession session) {
        Round round = rounds.remove(session);
        if (round == null) return true;
        try { round.close(); return true; }
        catch (Exception e) {
            LOG.error("Parkour cleanup failed for {}. Check {}", session.host(), round.terrain.journal().path(), e);
            return false;
        }
    }

    static Round playing(ServerPlayer player) {
        for (var round : rounds.values()) if (round.active(player)) return round;
        return null;
    }

    public static boolean noCollision(ServerPlayer player, ServerPlayer other) {
        Round round = playing(player);
        return round != null && !round.settings.allowCollision() && round.active(other);
    }

    public static boolean previewing(ArenaSession session) {
        Round round = rounds.get(session);
        return round != null && round.kind != Round.Kind.WAVE;
    }

    static void preview(ServerPlayer player, String id, boolean test) throws Exception {
        var session = AbyssParties.get(player.serverLevel().getServer()).sessionFor(player);
        if (session == null || session.endless() || session.controller().active()
                || session.controller().showsChest() || session.looting() || session.players().size() != 1
                || rounds.containsKey(session) || player.isSpectator() || !player.isAlive())
            throw new com.mojang.brigadier.exceptions.SimpleCommandExceptionType(
                    Component.translatable("parkour.solo")).create();
        var course = config().courses().get(id);
        if (course == null) throw new IllegalArgumentException("Unknown course " + id);
        open(session, config(), course, test ? Round.Kind.TEST : Round.Kind.PREVIEW, List.of(player));
    }

    static void stop(ServerPlayer player) throws IOException {
        var round = playing(player);
        if (round == null || round.kind == Round.Kind.WAVE) throw new IOException("No active preview or test");
        if (!finish(round.session)) throw new IOException("Terrain recovery failed. Check server log");
    }

    @SubscribeEvent
    public static void tickPreviews(TickEvent.ServerTickEvent event) {
        if (event.phase != TickEvent.Phase.END) return;
        ParkourCommands.outlines();
        for (var round : List.copyOf(rounds.values())) {
            if (round.kind != Round.Kind.WAVE) tick(round.session);
        }
    }
}
