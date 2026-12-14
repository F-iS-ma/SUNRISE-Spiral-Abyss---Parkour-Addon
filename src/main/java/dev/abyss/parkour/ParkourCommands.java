package dev.abyss.parkour;

import com.mojang.brigadier.CommandDispatcher;
import com.mojang.brigadier.arguments.StringArgumentType;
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

    private ParkourCommands() {}

    static void logout(UUID player) { DRAFTS.remove(player); }
    static void clear() { DRAFTS.clear(); }

    static void register(CommandDispatcher<CommandSourceStack> dispatcher) {
        var root = Commands.literal("abyssparkour").requires(source -> source.hasPermission(2));
        for (String action : List.of("reload", "validate", "list", "stop", "pos1", "pos2",
                "setspawn", "goal1", "goal2", "setfall", "save")) {
            root.then(Commands.literal(action).executes(ctx -> execute(ctx.getSource(), action, "")));
        }
        for (String action : List.of("info", "preview", "test", "create")) {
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
        dispatcher.register(root);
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
                            course.fallY(), course.timeLimitSeconds(), course.weight());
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

    private static Component edit(ServerPlayer player, String action, String id) throws Exception {
        ServerLevel level = player.serverLevel();
        if (level.dimension().equals(AbyssDimension.LEVEL)) throw error("abyss");
        if (action.equals("create")) {
            checkAvailable(id);
            DRAFTS.put(player.getUUID(), new Draft(id, level.dimension()));
            return message("created", id);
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
