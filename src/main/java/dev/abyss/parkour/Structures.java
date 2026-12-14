package dev.abyss.parkour;

import dev.abyss.parkour.config.Course;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.nbt.*;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;

import java.io.*;
import java.util.HashMap;
import java.util.Map;
import java.util.zip.GZIPInputStream;

/** Validates vanilla structure-block files before any world write. Entities are never spawned. */
final class Structures {
    record Grid(Course.Size size, BlockState[] states, Map<Integer, CompoundTag> entities) {
        int index(int x, int y, int z) { return (y * size.z() + z) * size.x() + x; }
    }

    static CompoundTag decode(byte[] bytes) throws IOException {
        try (var input = new DataInputStream(new BufferedInputStream(
                new GZIPInputStream(new ByteArrayInputStream(bytes))))) {
            CompoundTag root = NbtIo.read(input, new NbtAccounter(128L << 20));
            require(input.read() == -1, "trailing NBT data");
            return root;
        }
    }

    static void require(boolean valid, String problem) throws IOException {
        if (!valid) throw new IOException(problem);
    }

    static Course.Size read(byte[] nbt) throws IOException { return parse(nbt).size(); }

    static Grid parse(byte[] nbt) throws IOException {
        return parse(nbt, false);
    }

    static Grid background(byte[] nbt) throws IOException {
        return parse(nbt, true);
    }

    private static Grid parse(byte[] nbt, boolean background) throws IOException {
        var tag = decode(nbt);
        var dimensions = tag.getList("size", Tag.TAG_INT);
        require(dimensions.size() == 3, "size must contain three integers");
        var size = new Course.Size(dimensions.getInt(0), dimensions.getInt(1), dimensions.getInt(2));
        if (background) dev.abyss.parkour.config.ConfigLoader.validateBackground(size);
        else require(size.x() > 0 && size.x() <= 55 && size.y() > 0 && size.y() <= 35
                && size.z() > 0 && size.z() <= 55, "size must fit 55 x 35 x 55");
        var blocks = tag.getList("blocks", Tag.TAG_COMPOUND);
        var grid = new Grid(size, new BlockState[size.x() * size.y() * size.z()], new HashMap<>());
        require(!blocks.isEmpty() && blocks.size() <= grid.states.length, "invalid blocks count");
        var palette = tag.getList("palette", Tag.TAG_COMPOUND);
        require(!palette.isEmpty() && !tag.contains("palettes"), "expected a single vanilla palette");
        var states = new BlockState[palette.size()];
        for (int i = 0; i < states.length; i++) {
            states[i] = state(palette.getCompound(i));
            // Active fluids and technical blocks can edit cells outside the journal.
            var b = states[i].getBlock();
            if (background) require(!states[i].hasBlockEntity(), "no block entities in backgrounds");
            require(b != Blocks.COMMAND_BLOCK && b != Blocks.CHAIN_COMMAND_BLOCK &&
                    b != Blocks.REPEATING_COMMAND_BLOCK && b != Blocks.STRUCTURE_BLOCK &&
                    b != Blocks.JIGSAW && b != Blocks.TNT && b != Blocks.LAVA && b != Blocks.WATER
                    && b != Blocks.SPAWNER && b != Blocks.FIRE && b != Blocks.SOUL_FIRE
                    && b != Blocks.PISTON && b != Blocks.STICKY_PISTON && b != Blocks.MOVING_PISTON
                    && !"true".equals(NbtUtils.writeBlockState(states[i]).getCompound("Properties").getString("waterlogged")),
                    "unsupported dynamic block in palette[" + i + "]");
        }
        for (int i = 0; i < blocks.size(); i++) {
            var cell = blocks.getCompound(i);
            var pos = cell.getList("pos", Tag.TAG_INT);
            String field = "blocks[" + i + "]";
            require(pos.size() == 3, field + ".pos must contain three integers");
            int x = pos.getInt(0), y = pos.getInt(1), z = pos.getInt(2);
            require(x >= 0 && x < size.x() && y >= 0 && y < size.y() && z >= 0 && z < size.z(),
                    field + ".pos outside structure");
            int index = grid.index(x, y, z);
            require(grid.states[index] == null, field + ".pos duplicate");
            int key = cell.getInt("state");
            require(cell.contains("state", Tag.TAG_INT) && key >= 0 && key < states.length, field + ".state invalid");
            grid.states[index] = states[key];
            if (cell.contains("nbt")) {
                require(states[key].hasBlockEntity() && cell.contains("nbt", Tag.TAG_COMPOUND),
                        field + ".nbt does not belong to a block entity");
                CompoundTag data = cell.getCompound("nbt");
                require(!data.contains("LootTable") && data.getList("Items", Tag.TAG_COMPOUND).isEmpty(),
                        field + ".nbt contains loot or stored items");
                grid.entities.put(index, data);
            }
        }
        for (int i = 0; i < grid.states.length; i++) {
            if (grid.states[i] != null && grid.states[i].is(Blocks.STRUCTURE_VOID)) grid.states[i] = null;
        }
        if (background) require(java.util.Arrays.stream(grid.states).anyMatch(s -> s != null && !s.isAir()),
                "background contains no blocks");
        return grid;
    }

    static BlockState state(CompoundTag tag) throws IOException {
        String name = tag.getString("Name");
        var id = ResourceLocation.tryParse(name);
        require(id != null && BuiltInRegistries.BLOCK.containsKey(id), "unknown block " + name);
        var state = NbtUtils.readBlockState(BuiltInRegistries.BLOCK.asLookup(), tag);
        if (tag.contains("Properties")) {
            require(tag.contains("Properties", Tag.TAG_COMPOUND), "invalid Properties for " + name);
            var properties = tag.getCompound("Properties");
            var decoded = NbtUtils.writeBlockState(state).getCompound("Properties");
            for (String key : properties.getAllKeys()) {
                require(properties.get(key).equals(decoded.get(key)), "unknown block property " + name + "." + key);
            }
        }
        return state;
    }

    static void checkSpawn(Course course, byte[] nbt) throws IOException {
        Grid grid = parse(nbt);
        var s = course.spawn();
        int x = (int) s.x(), z = (int) s.z(), y = (int) Math.ceil(s.y()) - 1;
        require(y >= 0, "spawn requires a platform inside the template");
        BlockState support = grid.states[grid.index(x, y, z)];
        require(support != null && !support.isAir() && !support.is(Blocks.STRUCTURE_VOID),
                "spawn has no support underneath");
        // Partial blocks (e.g. slabs) are collision-tested in the actual level at placement.
    }
}
