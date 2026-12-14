package dev.abyss.parkour;

import com.pla.spiral_abyss.event.AbyssArchitectureRepair;
import dev.abyss.parkour.config.Course;
import dev.abyss.parkour.core.FieldSequence;
import net.minecraft.core.particles.BlockParticleOption;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;

import java.util.stream.IntStream;

import static dev.abyss.parkour.core.FieldSequence.*;

/** A reversible animation. The durable journal remains authoritative even after a normal exit. */
final class FieldScene {
    final Terrain terrain;
    final FieldSequence sequence;
    private final Structures.Grid course, original, background;
    private final Block[] palette;
    private final int[] order;
    private int particles;

    FieldScene(Terrain terrain, Course definition, Structures.Grid course, Structures.Grid original,
               Structures.Grid background) {
        this.terrain = terrain;
        this.course = course;
        this.original = original;
        this.background = background;
        palette = switch (definition.field().theme()) {
            case NONE -> new Block[0];
            case OCEAN -> new Block[]{Blocks.PRISMARINE_BRICKS, Blocks.DARK_PRISMARINE, Blocks.QUARTZ_BLOCK, Blocks.SEA_LANTERN};
            case CRYSTAL -> new Block[]{Blocks.POLISHED_BLACKSTONE_BRICKS, Blocks.AMETHYST_BLOCK, Blocks.PURPUR_BLOCK, Blocks.SEA_LANTERN};
            case EMBER -> new Block[]{Blocks.NETHER_BRICKS, Blocks.CHISELED_NETHER_BRICKS, Blocks.RED_NETHER_BRICKS, Blocks.SHROOMLIGHT};
            case ABYSS -> new Block[]{Blocks.DEEPSLATE_TILES, Blocks.BLACKSTONE, Blocks.GILDED_BLACKSTONE, Blocks.GLOWSTONE};
        };
        order = IntStream.range(0, terrain.volume()).filter(i -> course.states()[i] != null &&
                (!course.states()[i].isAir() || !original.states()[i].isAir()))
                .boxed().sorted(courseOrder(definition, course.size())).mapToInt(Integer::intValue).toArray();
        sequence = new FieldSequence(definition.field(), order.length, background != null);
    }

    void ledge(boolean show) {
        AbyssArchitectureRepair.edit(terrain.level(), () -> {
            for (int slot = 0; slot < Terrain.LEDGE; slot++) {
                int index = terrain.ledgeIndex() + slot;
                if (show) terrain.write(terrain.position(index), Blocks.SEA_LANTERN.defaultBlockState(), null);
                else restore(index);
            }
        });
    }

    private void restore(int index) {
        terrain.write(terrain.position(index), original.states()[index], original.entities().get(index));
    }

    void step() {
        particles = 10;
        boolean building = sequence.phase() == Phase.BUILDING;
        AbyssArchitectureRepair.edit(terrain.level(), () -> sequence.advance(rank -> {
            if (rank < sequence.floorCount()) {
                int column = floorIndex(rank);
                for (int j = 0; j < terrain.layers(); j++) {
                    int layer = building ? j : terrain.layers() - 1 - j;
                    BlockState state = tileState(column, layer);
                    // Air in a user pattern leaves the original arena visible.
                    if (state == null || state.isAir()) continue;
                    change(terrain.volume() + column + layer * FLOOR, state, building, rank % 12 == 0);
                }
            } else {
                int index = order[rank - sequence.floorCount()];
                change(index, course.states()[index], building, true);
            }
        }));
    }

    private BlockState tileState(int column, int layer) {
        int x = x(column), z = z(column);
        if (background == null) return palette[tile(x, z).ordinal()].defaultBlockState();
        int width = background.size().x();
        return background.states()[background.index(sample(x, width), layer, sample(z, width))];
    }

    private void change(int index, BlockState state, boolean building, boolean effect) {
        var pos = terrain.position(index);
        if (building) terrain.write(pos, state, index < terrain.volume() ? course.entities().get(index) : null);
        else restore(index);
        if (effect && particles > 0 && !state.isAir()) {
            particles--;
            terrain.level().sendParticles(new BlockParticleOption(ParticleTypes.BLOCK, state),
                    pos.getX() + 0.5, pos.getY() + 1.1, pos.getZ() + 0.5, 3, 0.3, 0.15, 0.3, 0.025);
        }
    }
}
