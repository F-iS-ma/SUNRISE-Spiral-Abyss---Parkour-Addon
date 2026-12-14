package dev.abyss.parkour;

import com.pla.spiral_abyss.event.AbyssArchitectureRepair;
import com.pla.spiral_abyss.world.AbyssDimension;
import com.pla.spiral_abyss.world.ArenaSession;
import dev.abyss.parkour.config.Course;
import dev.abyss.parkour.core.RecoveryFile;
import dev.abyss.parkour.core.FieldSequence;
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
record Terrain(ServerLevel level, BlockPos center, BlockPos origin, Course.Size size, RecoveryFile journal, int layers) {
    private static final int FLAGS = Block.UPDATE_CLIENTS | Block.UPDATE_KNOWN_SHAPE | Block.UPDATE_SUPPRESS_DROPS;

    private static Path directory(MinecraftServer server) {
        return server.getWorldPath(LevelResource.ROOT).resolve("data").resolve(Parkour.ID);
    }

    private static Terrain bounds(ServerLevel level, BlockPos center, Course.Size size, int layers) throws IOException {
        require(level.dimension().equals(AbyssDimension.LEVEL) && center.getY() == 65, "not an Abyss arena");
        require(size.x() > 0 && size.x() <= 55 && size.y() > 0 && size.y() <= 35
                && size.z() > 0 && size.z() <= 55, "invalid terrain extent");
        var origin = center.offset(-size.x() / 2, 11, -size.z() / 2);
        var end = origin.offset(size.x() - 1, size.y() - 1, size.z() - 1);
        require(!level.isOutsideBuildHeight(origin) && !level.isOutsideBuildHeight(end)
                && level.getWorldBorder().isWithinBounds(origin) && level.getWorldBorder().isWithinBounds(end),
                "terrain outside world");
        if (layers >= 0) {
            require(level.getWorldBorder().isWithinBounds(center.offset(-29, -1, -29))
                    && level.getWorldBorder().isWithinBounds(center.offset(29, -1, 29)), "field outside world");
        }
        Path path = directory(level.getServer()).resolve(center.getX() + "_" + center.getZ() + ".nbt");
        return new Terrain(level, center, origin, size, new RecoveryFile(path), layers);
    }

    static FieldScene prepare(ArenaSession session, Course course, byte[] template, byte[] pattern) throws IOException {
        var grid = Structures.parse(template);
        var background = pattern == null ? null : Structures.background(pattern);
        int layers = background != null ? background.size().y() : course.field().theme() == Course.Theme.NONE ? 0 : 1;
        var area = bounds(session.level(), BlockPos.containing(session.bounds().center()), grid.size(), layers);
        var original = new Structures.Grid(grid.size(), new BlockState[area.total()], new HashMap<>());
        var snapshot = area.capture(original);
        var scene = new FieldScene(area, course, grid, original, background);
        // One atomic record covers all three regions before even the viewing ledge appears.
        area.journal.prepare(snapshot);
        return scene;
    }

    void checkSpawn(Course course) throws IOException {
        var s = course.spawn();
        double x = origin.getX() + s.x(), y = origin.getY() + s.y(), z = origin.getZ() + s.z();
        var body = new AABB(x - 0.3, y, z - 0.3, x + 0.3, y + 1.8, z + 0.3);
        require(level.noCollision(body) && !level.noCollision(body.move(0, -0.08, 0)),
                "spawn is obstructed or unsupported");
    }

    boolean includes(BlockPos pos) {
        return pos.getX() >= origin.getX() && pos.getX() < origin.getX() + size.x()
                && pos.getY() >= origin.getY() && pos.getY() < origin.getY() + size.y()
                && pos.getZ() >= origin.getZ() && pos.getZ() < origin.getZ() + size.z();
    }

    static final int LEDGE = 10;
    int volume() { return size.x() * size.y() * size.z(); }
    int ledgeIndex() { return volume() + layers * FieldSequence.FLOOR; }
    private int total() { return layers < 0 ? volume() : ledgeIndex() + LEDGE; }
    int ledgeY() { return origin.getY() + size.y() / 2 + 4; }

    BlockPos position(int i) {
        int extra = i - volume();
        if (layers >= 0 && i >= ledgeIndex()) {
            int slot = i - ledgeIndex();
            return new BlockPos(center.getX() + slot % 5 - 2, ledgeY(), center.getZ() - 28 - slot / 5);
        }
        if (extra >= 0) return center.offset(FieldSequence.x(extra), extra / FieldSequence.FLOOR - 1,
                FieldSequence.z(extra % FieldSequence.FLOOR));
        return origin.offset(i % size.x(), i / (size.x() * size.z()), i / size.x() % size.z());
    }

    private byte[] capture(Structures.Grid original) throws IOException {
        CompoundTag root = new CompoundTag();
        root.putInt("version", 2);
        root.putInt("layers", layers);
        root.put("center", NbtUtils.writeBlockPos(center));
        root.putIntArray("size", new int[]{size.x(), size.y(), size.z()});
        int[] cells = new int[total()];
        var palette = new LinkedHashMap<BlockState, Integer>();
        var entities = new CompoundTag();
        for (int i = 0; i < cells.length; i++) {
            BlockPos pos = position(i);
            var state = level.getBlockState(pos);
            original.states()[i] = state;
            cells[i] = palette.computeIfAbsent(state, ignored -> palette.size());
            var entity = level.getBlockEntity(pos);
            if (entity != null) {
                CompoundTag data = entity.saveWithFullMetadata();
                original.entities().put(i, data);
                entities.put(Integer.toString(i), data);
            }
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
                write(position(i), grid.states()[i], grid.entities().get(i));
            }
        });
    }

    void write(BlockPos pos, BlockState desired, CompoundTag tag) {
        if (desired == null) return;
        BlockState old = level.getBlockState(pos);
        if (old == desired && !old.hasBlockEntity()) return;
        var previous = level.getBlockEntity(pos);
        if (previous != null) {
            Clearable.tryClear(previous);
            set(pos, Blocks.BARRIER.defaultBlockState());
        }
        set(pos, desired);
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
            int version = root.getInt("version");
            require((version == 1 || version == 2) && dimensions.length == 3, "invalid journal header");
            var size = new Course.Size(dimensions[0], dimensions[1], dimensions[2]);
            int layers = version == 1 ? -1 : root.getInt("layers");
            require(version == 1 || (root.contains("layers", Tag.TAG_INT) && layers >= 0 && layers <= 6),
                    "invalid background height");
            var area = bounds(level, NbtUtils.readBlockPos(root.getCompound("center")), size, layers);
            require(file.equals(area.journal), "journal does not match arena");
            var cells = root.getIntArray("cells");
            require(cells.length == area.total(), "invalid cell count");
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
