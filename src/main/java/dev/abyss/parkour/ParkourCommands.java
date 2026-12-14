package dev.abyss.parkour;

import com.mojang.brigadier.CommandDispatcher;
import com.mojang.brigadier.arguments.StringArgumentType;
import com.mojang.brigadier.arguments.IntegerArgumentType;
import net.minecraft.core.particles.ParticleTypes;
import com.mojang.brigadier.exceptions.CommandSyntaxException;
import com.mojang.brigadier.exceptions.SimpleCommandExceptionType;
import com.pla.spiral_abyss.world.AbyssDimension;
import dev.abyss.parkour.config.Config;
import dev.abyss.parkour.config.ConfigLoader;
import dev.abyss.parkour.config.Course;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.commands.Commands;
import net.minecraft.commands.SharedSuggestionProvider;
import net.minecraft.core.BlockPos;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.NbtIo;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceKey;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.levelgen.structure.templatesystem.StructureTemplate;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.nio.file.Path;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

final class ParkourCommands {
    private static final Map<UUID, Draft> DRAFTS = new HashMap<>();

    private static final Map<UUID, Pattern> PATTERNS = new HashMap<>();

    private ParkourCommands() {}

    static void logout(UUID player) { DRAFTS.remove(player); PATTERNS.remove(player); }
    static void clear() { DRAFTS.clear(); PATTERNS.clear(); }

    static void register(CommandDispatcher<CommandSourceStack> dispatcher) {
        var root = Commands.literal("abyssparkour").requires(source -> source.hasPermission(2));
        for (String action : List.of("reload", "validate", "list", "stop", "pos1", "pos2",
                "cancelbackground", "setspawn", "goal1", "goal2", "setfall", "save")) {
            root.then(Commands.literal(action).executes(ctx -> execute(ctx.getSource(), action, "")));
        }
        for (String action : List.of("info", "preview", "test", "create", "clearbackground")) {
            var course = Commands.argument("course", StringArgumentType.word());
            if (!action.equals("create")) {
                course.suggests((ctx, builder) -> {
                    try {
                        return SharedSuggestionProvider.suggest(Parkour.config().courses().keySet(), builder);
                    } catch (IllegalStateException unavailable) {
                        return builder.buildFuture();
                    }
                });
            }
            root.then(Commands.literal(action).then(course.executes(ctx ->
                    execute(ctx.getSource(), action, StringArgumentType.getString(ctx, "course")))));
        }
        var target = Commands.argument("course", StringArgumentType.word())
                .suggests((ctx, builder) -> Parkour.snapshot() == null ? builder.buildFuture() : SharedSuggestionProvider.suggest(Parkour.config().courses().keySet(), builder))
                .executes(ctx -> mark(ctx.getSource(), StringArgumentType.getString(ctx, "course"), 0, 1));
        var radius = Commands.argument("radius", IntegerArgumentType.integer(0, 29))
                .executes(ctx -> mark(ctx.getSource(), StringArgumentType.getString(ctx, "course"),
                        IntegerArgumentType.getInteger(ctx, "radius"), 1));
        radius.then(Commands.argument("height", IntegerArgumentType.integer(1, 6))
                .executes(ctx -> mark(ctx.getSource(), StringArgumentType.getString(ctx, "course"),
                        IntegerArgumentType.getInteger(ctx, "radius"), IntegerArgumentType.getInteger(ctx, "height"))));
        dispatcher.register(root.then(Commands.literal("background").then(target.then(radius))));
    }

    private static int execute(CommandSourceStack source, String action, String id) throws CommandSyntaxException {
        try {
            Component reply = switch (action) {
                case "reload", "validate" -> {
                    Config config = action.equals("reload") ? Parkour.reload() : Parkour.validate();
                    yield message(action, config.courses().size(), config.assignments().size());
                }
                case "list" -> {
                    var ids = Parkour.config().courses().keySet();
                    yield message("list", ids.size(), String.join(", ", ids));
                }
                case "info" -> {
                    Course course = Parkour.config().courses().get(id);
                    if (course == null) throw error("unknown", id);
                    yield message("info", id, course.displayName(), course.enabled(), course.difficulty(),
                            course.structure(), course.completion().mode().name(), course.completion().requiredPlayers(),
                            course.fallY(), course.timeLimitSeconds(), course.weight(), course.stars().threeSeconds(),
                            course.stars().twoSeconds(), Parkour.config().background(id) == null ? course.field().theme().name() : "NBT");
                }
                case "preview", "test" -> {
                    Parkour.preview(source.getPlayerOrException(), id, action.equals("test"));
                    yield message(action, id);
                }
                case "stop" -> {
                    Parkour.stop(source.getPlayerOrException());
                    yield message("stop");
                }
                default -> edit(source.getPlayerOrException(), action, id);
            };
            source.sendSuccess(() -> reply, false);
            return 1;
        } catch (CommandSyntaxException ex) {
            throw ex;
        } catch (Exception ex) {
            source.sendFailure(message("error", detail(ex)));
            return 0;
        }
    }

    private static Path patternPath(String id) {
        return Parkour.root().resolve("backgrounds").resolve(id + ".nbt");
    }

    private static int mark(CommandSourceStack source, String id, int radius, int height) throws CommandSyntaxException {
        var player = source.getPlayerOrException();
        if (player.serverLevel().dimension().equals(AbyssDimension.LEVEL)) throw error("abyss");
        if (Parkour.snapshot() == null || !Parkour.config().courses().containsKey(id)) throw error("unknown", id);
        if (Files.exists(patternPath(id), LinkOption.NOFOLLOW_LINKS)) throw error("pattern_exists", id);
        BlockPos origin = player.blockPosition().offset(-radius, -1, -radius);
        int width = radius * 2 + 1;
        var pattern = new Pattern(player, id, origin, width, height);
        PATTERNS.put(player.getUUID(), pattern);
        pattern.outline();
        source.sendSuccess(() -> message("pattern", id, width, width, height), false);
        return 1;
    }

    static void respawned(ServerPlayer player) {
        Pattern pattern = PATTERNS.get(player.getUUID());
        if (pattern != null) pattern.player = player;
    }

    static void outlines() {
        for (Pattern pattern : PATTERNS.values()) {
            if (pattern.ticks > 0 && --pattern.ticks % 10 == 0) pattern.outline();
        }
    }

    private static final class Pattern {
        ServerPlayer player;
        final ResourceKey<Level> dimension;
        final String id;
        final BlockPos origin;
        final int width, height;
        int ticks = 600;

        Pattern(ServerPlayer player, String id, BlockPos origin, int width, int height) {
            this.player = player;
            this.dimension = player.serverLevel().dimension();
            this.id = id;
            this.origin = origin;
            this.width = width;
            this.height = height;
        }

        void outline() {
            if (player.hasDisconnected() || !player.serverLevel().dimension().equals(dimension)) return;
            int samples = Math.min(24, width * 2);
            for (int i = 0; i < samples; i++) {
                double d = (double) width * i / samples;
                dot(d, 0); dot(width, d); dot(width - d, width); dot(0, width - d);
            }
        }

        void dot(double x, double z) {
            player.serverLevel().sendParticles(player, ParticleTypes.END_ROD, true,
                    origin.getX() + x, origin.getY() + height + 0.1, origin.getZ() + z, 1, 0, 0, 0, 0);
        }

        void save(ServerLevel level) throws Exception {
            if (!level.dimension().equals(dimension)) throw error("dimension");
            if (!Parkour.config().courses().containsKey(id)) throw error("unknown", id);
            var last = origin.offset(width - 1, height - 1, width - 1);
            if (level.isOutsideBuildHeight(origin) || level.isOutsideBuildHeight(last)
                    || !level.hasChunksAt(origin, last)) throw error("unloaded");
            var template = new StructureTemplate();
            template.fillFromWorld(level, origin, new BlockPos(width, height, width), false, Blocks.STRUCTURE_VOID);
            var buffer = new ByteArrayOutputStream();
            NbtIo.writeCompressed(template.save(new CompoundTag()), buffer);
            byte[] bytes = buffer.toByteArray();
            Structures.background(bytes);
            Path file = patternPath(id);
            if (Files.exists(file, LinkOption.NOFOLLOW_LINKS)) throw error("pattern_exists", id);
            Path temp = Files.createTempFile(file.getParent(), ".pattern-", ".tmp");
            try {
                Files.write(temp, bytes);
                Files.move(temp, file);
                try { Parkour.reload(); }
                catch (Exception ex) { Files.deleteIfExists(file); throw ex; }
            } finally { Files.deleteIfExists(temp); }
        }
    }

    private static Component edit(ServerPlayer player, String action, String id) throws Exception {
        ServerLevel level = player.serverLevel();
        if (level.dimension().equals(AbyssDimension.LEVEL)) throw error("abyss");
        if (action.equals("create")) {
            checkAvailable(id);
            PATTERNS.remove(player.getUUID());
            DRAFTS.put(player.getUUID(), new Draft(id, level.dimension()));
            return message("created", id);
        }
        if (action.equals("cancelbackground")) {
            PATTERNS.remove(player.getUUID());
            return message("cancelled");
        }
        if (action.equals("clearbackground")) {
            if (!Parkour.config().courses().containsKey(id)) throw error("unknown", id);
            var file = patternPath(id);
            if (!Files.isRegularFile(file, LinkOption.NOFOLLOW_LINKS)) throw error("no_pattern", id);
            Path backup = Files.createTempFile(file.getParent(), id + "-", ".bak");
            Files.move(file, backup, java.nio.file.StandardCopyOption.REPLACE_EXISTING);
            try { Parkour.reload(); }
            catch (Exception ex) { Files.move(backup, file); throw ex; }
            return message("pattern_cleared", id, backup.getFileName().toString());
        }
        Pattern pattern = PATTERNS.get(player.getUUID());
        if (pattern != null) {
            if (!action.equals("save")) throw error("pending");
            pattern.save(level);
            PATTERNS.remove(player.getUUID());
            return message("pattern_saved", pattern.id);
        }
        Draft draft = DRAFTS.get(player.getUUID());
        if (draft == null) throw error("missing");
        if (!draft.dimension.equals(level.dimension())) throw error("dimension");
        BlockPos pos = player.blockPosition().immutable();
        switch (action) {
            case "pos1" -> draft.pos1 = pos;
            case "pos2" -> draft.pos2 = pos;
            case "goal1" -> draft.goal1 = pos;
            case "goal2" -> draft.goal2 = pos;
            case "setspawn" -> draft.spawn = new Course.Spawn(player.getX(), player.getY(), player.getZ(),
                    player.getYRot(), player.getXRot());
            case "setfall" -> draft.fall = player.getY();
            case "save" -> {
                draft.save(level);
                logout(player.getUUID());
                try {
                    Parkour.reload();
                } catch (Exception ex) {
                    return message("inactive", draft.id, detail(ex));
                }
                return message("saved", draft.id);
            }
            default -> throw new IllegalArgumentException(action);
        }
        return message("marked", action, pos.toShortString(), draft.id);
    }

    private static void checkAvailable(String id) throws CommandSyntaxException {
        if (!ConfigLoader.validId(id)) throw error("invalid");
        if (Parkour.config().courses().containsKey(id)
                || Files.exists(jsonPath(id), LinkOption.NOFOLLOW_LINKS)
                || Files.exists(nbtPath(id), LinkOption.NOFOLLOW_LINKS)) {
            throw error("exists", id);
        }
    }

    private static Path jsonPath(String id) { return Parkour.root().resolve("courses").resolve(id + ".json"); }
    private static Path nbtPath(String id) { return Parkour.root().resolve("structures").resolve(id + ".nbt"); }

    private static final class Draft {
        final String id;
        final ResourceKey<Level> dimension;
        BlockPos pos1, pos2, goal1, goal2;
        Course.Spawn spawn;
        Double fall;

        Draft(String id, ResourceKey<Level> dimension) {
            this.id = id;
            this.dimension = dimension;
        }

        void save(ServerLevel level) throws IOException, CommandSyntaxException {
            if (pos1 == null || pos2 == null || goal1 == null || goal2 == null || spawn == null || fall == null)
                throw error("incomplete");
            checkAvailable(id);
            BlockPos origin = lower(pos1, pos2);
            BlockPos last = upper(pos1, pos2);
            BlockPos size = last.subtract(origin).offset(1, 1, 1);
            Course.Spawn start = new Course.Spawn(spawn.x() - origin.getX(), spawn.y() - origin.getY(),
                    spawn.z() - origin.getZ(), spawn.yaw(), spawn.pitch());
            // Both selections include their last block. The runtime uses a half-open goal box.
            Course.Goal goal = new Course.Goal(point(lower(goal1, goal2).subtract(origin)),
                    point(upper(goal1, goal2).subtract(origin).offset(1, 1, 1)));
            Course course = new Course(id, id, true, id + ".nbt", "custom", start, goal, fall - origin.getY(),
                    new Course.Completion(Course.Mode.ANY, 1), 0, 1);
            // Reject oversized or out-of-world areas before asking Minecraft to read any blocks.
            ConfigLoader.validate(course, new Course.Size(size.getX(), size.getY(), size.getZ()));
            if (origin.getY() < level.getMinBuildHeight() || last.getY() >= level.getMaxBuildHeight()
                    || !level.hasChunksAt(origin, last)) throw error("unloaded");

            StructureTemplate template = new StructureTemplate();
            template.fillFromWorld(level, origin, size, false, Blocks.STRUCTURE_VOID);
            var buffer = new ByteArrayOutputStream();
            NbtIo.writeCompressed(template.save(new CompoundTag()), buffer);
            byte[] bytes = buffer.toByteArray();
            ConfigLoader.validate(course, Structures.read(bytes));
            Structures.checkSpawn(course, bytes);
            publish(course, bytes);
        }

        private static BlockPos lower(BlockPos a, BlockPos b) {
            return new BlockPos(Math.min(a.getX(), b.getX()), Math.min(a.getY(), b.getY()), Math.min(a.getZ(), b.getZ()));
        }

        private static BlockPos upper(BlockPos a, BlockPos b) {
            return new BlockPos(Math.max(a.getX(), b.getX()), Math.max(a.getY(), b.getY()), Math.max(a.getZ(), b.getZ()));
        }

        private static Course.Point point(BlockPos pos) {
            return new Course.Point(pos.getX(), pos.getY(), pos.getZ());
        }
    }

    // Only *.json files are discovered. Stage both siblings, then expose the JSON last.
    private static void publish(Course course, byte[] bytes) throws IOException {
        Path nbt = nbtPath(course.id());
        Path json = jsonPath(course.id());
        Path stagedNbt = Files.createTempFile(nbt.getParent(), ".parkour-", ".tmp");
        try {
            Path stagedJson = Files.createTempFile(json.getParent(), ".parkour-", ".tmp");
            try {
                Files.write(stagedNbt, bytes);
                Files.writeString(stagedJson, ConfigLoader.encode(course));
                Files.move(stagedNbt, nbt);
                try {
                    Files.move(stagedJson, json);
                } catch (IOException | RuntimeException ex) {
                    Files.deleteIfExists(nbt);
                    throw ex;
                }
            } finally {
                Files.deleteIfExists(stagedJson);
            }
        } finally {
            Files.deleteIfExists(stagedNbt);
        }
    }

    private static String detail(Exception ex) {
        return ex.getMessage() == null ? ex.getClass().getSimpleName() : ex.getMessage();
    }

    private static Component message(String key, Object... args) {
        return Component.translatable("parkour.command." + key, args);
    }

    private static CommandSyntaxException error(String key, Object... args) {
        return new SimpleCommandExceptionType(message(key, args)).create();
    }
}
