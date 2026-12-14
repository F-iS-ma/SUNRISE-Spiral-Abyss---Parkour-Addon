package dev.abyss.parkour;

import com.pla.spiral_abyss.event.AbyssArchitectureRepair;
import com.pla.spiral_abyss.world.AbyssDimension;
import com.pla.spiral_abyss.world.ArenaSession;
import dev.abyss.parkour.config.Course;
import dev.abyss.parkour.core.RecoveryFile;
import net.minecraft.core.BlockPos;
import net.minecraft.nbt.*;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.Clearable;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.storage.LevelResource;
import net.minecraft.world.phys.AABB;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.HashMap;
import java.util.LinkedHashMap;

import static dev.abyss.parkour.Structures.require;

/** The footprint, undo file and edit scope belong to one leased arena, never a floor number. */
record Terrain(ServerLevel level, BlockPos center, BlockPos origin, Course.Size size, RecoveryFile journal) {
    private static final int FLAGS = Block.UPDATE_CLIENTS | Block.UPDATE_KNOWN_SHAPE | Block.UPDATE_SUPPRESS_DROPS;

    private static Path directory(MinecraftServer server) {
        return server.getWorldPath(LevelResource.ROOT).resolve("data").resolve(Parkour.ID);
    }

    private static Terrain bounds(ServerLevel level, BlockPos center, Course.Size size) throws IOException {
        require(level.dimension().equals(AbyssDimension.LEVEL) && center.getY() == 65, "not an Abyss arena");
        require(size.x() > 0 && size.x() <= 55 && size.y() > 0 && size.y() <= 35
                && size.z() > 0 && size.z() <= 55, "invalid terrain extent");
        var origin = center.offset(-size.x() / 2, 11, -size.z() / 2);
        var end = origin.offset(size.x() - 1, size.y() - 1, size.z() - 1);
        require(!level.isOutsideBuildHeight(origin) && !level.isOutsideBuildHeight(end)
                && level.getWorldBorder().isWithinBounds(origin) && level.getWorldBorder().isWithinBounds(end),
                "terrain outside world");
        Path path = directory(level.getServer()).resolve(center.getX() + "_" + center.getZ() + ".nbt");
        return new Terrain(level, center, origin, size, new RecoveryFile(path));
    }

    static Terrain place(ArenaSession session, Course course, byte[] template) throws IOException {
        var grid = Structures.parse(template);
        var area = bounds(session.level(), BlockPos.containing(session.bounds().center()), grid.size());
        area.journal.prepare(area.capture());
        try {
            area.apply(grid);
            var s = course.spawn();
            double x = area.origin.getX() + s.x(), y = area.origin.getY() + s.y(), z = area.origin.getZ() + s.z();
            var body = new AABB(x - 0.3, y, z - 0.3, x + 0.3, y + 1.8, z + 0.3);
            require(area.level.noCollision(body) && !area.level.noCollision(body.move(0, -0.08, 0)),
                    "spawn is obstructed or unsupported");
            return area;
        } catch (RuntimeException | IOException failure) {
            try { area.restore(); }
            catch (Exception rollback) { failure.addSuppressed(rollback); }
            throw failure;
        }
    }

    boolean includes(BlockPos pos) {
        return pos.getX() >= origin.getX() && pos.getX() < origin.getX() + size.x()
                && pos.getY() >= origin.getY() && pos.getY() < origin.getY() + size.y()
                && pos.getZ() >= origin.getZ() && pos.getZ() < origin.getZ() + size.z();
    }

    private BlockPos position(int i) {
        return origin.offset(i % size.x(), i / (size.x() * size.z()), i / size.x() % size.z());
    }

    private byte[] capture() throws IOException {
        CompoundTag root = new CompoundTag();
        root.putInt("version", 1);
        root.put("center", NbtUtils.writeBlockPos(center));
        root.putIntArray("size", new int[]{size.x(), size.y(), size.z()});
        int[] cells = new int[size.x() * size.y() * size.z()];
        var palette = new LinkedHashMap<BlockState, Integer>();
        var entities = new CompoundTag();
        for (int i = 0; i < cells.length; i++) {
            BlockPos pos = position(i);
            var state = level.getBlockState(pos);
            cells[i] = palette.computeIfAbsent(state, ignored -> palette.size());
            var entity = level.getBlockEntity(pos);
            if (entity != null) entities.put(Integer.toString(i), entity.saveWithFullMetadata());
            else require(!state.hasBlockEntity(), "missing original block entity at " + pos);
        }
        var states = new ListTag();
        for (var value : palette.keySet()) states.add(NbtUtils.writeBlockState(value));
        root.put("palette", states);
        root.put("entities", entities);
        root.putIntArray("cells", cells);
        var bytes = new ByteArrayOutputStream();
        NbtIo.writeCompressed(root, bytes);
        byte[] snapshot = bytes.toByteArray();
        // Ensure the saved state fits the same NBT budget used for restart recovery.
        Structures.decode(snapshot);
        return snapshot;
    }

    private void apply(Structures.Grid grid) {
        AbyssArchitectureRepair.edit(level, () -> {
            for (int i = 0; i < grid.states().length; i++) {
                BlockState desired = grid.states()[i];
                if (desired == null) continue;
                BlockPos pos = position(i);
                BlockState old = level.getBlockState(pos);
                if (old == desired && !old.hasBlockEntity()) continue;
                var previous = level.getBlockEntity(pos);
                if (previous != null) {
                    Clearable.tryClear(previous);
                    set(pos, Blocks.BARRIER.defaultBlockState());
                }
                set(pos, desired);
                var tag = grid.entities().get(i);
                if (tag != null) {
                    var entity = level.getBlockEntity(pos);
                    if (entity == null) throw new IllegalStateException("missing block entity at " + pos);
                    var data = tag.copy();
                    data.putInt("x", pos.getX());
                    data.putInt("y", pos.getY());
                    data.putInt("z", pos.getZ());
                    entity.load(data);
                    entity.setChanged();
                    level.sendBlockUpdated(pos, old, desired, Block.UPDATE_CLIENTS);
                }
            }
        });
    }

    private void set(BlockPos pos, BlockState state) {
        if (level.getBlockState(pos) != state && !level.setBlock(pos, state, FLAGS))
            throw new IllegalStateException("block write rejected at " + pos);
        if (level.getBlockState(pos) != state) throw new IllegalStateException("block mismatch at " + pos);
    }

    void restore() throws IOException { restore(level, journal); }

    private static void restore(ServerLevel level, RecoveryFile file) throws IOException {
        file.recover(bytes -> {
            var root = Structures.decode(bytes);
            var dimensions = root.getIntArray("size");
            require(root.getInt("version") == 1 && dimensions.length == 3, "invalid journal header");
            var size = new Course.Size(dimensions[0], dimensions[1], dimensions[2]);
            var area = bounds(level, NbtUtils.readBlockPos(root.getCompound("center")), size);
            require(file.equals(area.journal), "journal does not match arena");
            var cells = root.getIntArray("cells");
            require(cells.length == size.x() * size.y() * size.z(), "invalid cell count");
            var list = root.getList("palette", Tag.TAG_COMPOUND);
            BlockState[] palette = new BlockState[list.size()];
            for (int i = 0; i < palette.length; i++) palette[i] = Structures.state(list.getCompound(i));
            var grid = new Structures.Grid(size, new BlockState[cells.length], new HashMap<>());
            var entities = root.getCompound("entities");
            for (int i = 0; i < cells.length; i++) {
                require(cells[i] >= 0 && cells[i] < palette.length, "invalid journal palette index");
                grid.states()[i] = palette[cells[i]];
                String key = Integer.toString(i);
                if (grid.states()[i].hasBlockEntity()) {
                    require(entities.contains(key, Tag.TAG_COMPOUND), "missing block entity " + key);
                    grid.entities().put(i, entities.getCompound(key));
                }
            }
            area.apply(grid);
            // A crash after a chunk autosave must not resurrect the overlay after journal deletion.
            level.getChunkSource().save(true);
        });
    }

    static void recover(MinecraftServer server) {
        Path dir = directory(server);
        if (!Files.isDirectory(dir)) return;
        var level = server.getLevel(AbyssDimension.LEVEL);
        if (level == null) {
            Parkour.LOG.error("Abyss dimension unavailable. Preserving recovery files in {}", dir);
            return;
        }
        try (var entries = Files.newDirectoryStream(dir, "*.nbt")) {
            for (var path : entries) {
                try { restore(level, new RecoveryFile(path)); }
                catch (Exception e) { Parkour.LOG.error("Could not restore {}, retained for retry", path, e); }
            }
        } catch (IOException e) { Parkour.LOG.error("Cannot read recovery directory {}", dir, e); }
    }
}
