package dev.abyss.parkour.core;

import dev.abyss.parkour.config.Course;
import java.util.Comparator;
import java.util.stream.IntStream;

/** Indices 0..3480 are a 59x59 floor centered in the original 60-block arena. */
public final class FieldSequence {
    public static final int RADIUS = 29, WIDTH = 2 * RADIUS + 1, FLOOR = WIDTH * WIDTH;
    private static final int[] OUTWARD = IntStream.range(0, FLOOR).boxed()
            .sorted(Comparator.comparingInt(i -> x(i) * x(i) + z(i) * z(i)))
            .mapToInt(Integer::intValue).toArray();

    public static int x(int index) { return index % WIDTH - RADIUS; }
    public static int z(int index) { return index / WIDTH - RADIUS; }
    public static int floorIndex(int rank) { return OUTWARD[rank]; }

    public static int sample(int offset, int width) {
        return Math.floorMod(offset + width / 2, width);
    }

    public enum Tile { BASE, TRIM, INLAY, LIGHT }

    /** A compass rose, two luminous rings, and a frame at the edge of the room. */
    public static Tile tile(int x, int z) {
        int a = Math.abs(x), b = Math.abs(z);
        int major = Math.max(a,b), minor = Math.min(a,b);
        int distance = (int) Math.round(Math.hypot(a,b));
        if (major == RADIUS) return minor % 6 == 0 ? Tile.LIGHT : Tile.TRIM;
        if (distance == 0 || distance == 9 || distance == 23)
            return minor <= 1 || major - minor <= 1 ? Tile.LIGHT : Tile.INLAY;
        if (distance == 10 || distance == 22 || major == RADIUS - 1) return Tile.TRIM;
        if (major + 5 * minor <= 20 || major + 4 * (major - minor) <= 12)
            return minor == 0 || major == minor ? Tile.INLAY : Tile.TRIM;
        if (major % 8 == 0 && minor % 8 == 0) return Tile.LIGHT;
        return (major + minor) % 12 == 0 ? Tile.TRIM : Tile.BASE;
    }

    /** Sweep along the spawn-to-goal axis, including diagonal or vertical courses. */
    public static Comparator<Integer> courseOrder(Course course, Course.Size size) {
        var s = course.spawn();
        var min = course.goal().min();
        var max = course.goal().max();
        double dx = (min.x() + max.x()) / 2 - s.x();
        double dz = (min.z() + max.z()) / 2 - s.z();
        double dy = dx == 0 && dz == 0 ? (min.y() + max.y()) / 2 - s.y() : 0;
        return Comparator.<Integer>comparingDouble(i -> dx * (i % size.x())
                + dz * (i / size.x() % size.z()) + dy * (i / size.x() / size.z()))
                .thenComparingInt(i -> i);
    }

    public enum Phase { BUILDING, PLAYING, RETRACTING, DONE }
    private final Course.Field field;
    private final int platforms, floor;
    private Phase phase = Phase.BUILDING;
    private int tick, visible;

    public FieldSequence(Course.Field field, int platforms, boolean custom) {
        this.floor = custom || field.theme() != Course.Theme.NONE ? FLOOR : 0;
        this.field = field;
        this.platforms = platforms;
    }

    public int floorCount() { return floor; }
    public Phase phase() { return phase; }
    public int visible() { return visible; }
    public void retract() {
        if (phase != Phase.PLAYING) throw new IllegalStateException("course not active");
        phase = Phase.RETRACTING;
        tick = 0;
    }

    /** Each step emits a contiguous slice of one reversible list, floor first, course second. */
    public void advance(java.util.function.IntConsumer edit) {
        if (phase == Phase.PLAYING || phase == Phase.DONE) return;
        boolean building = phase == Phase.BUILDING;
        int duration = building ? field.animationTicks() : field.retractTicks();
        tick = Math.min(tick + 1, duration);
        int progress = building ? tick : duration - tick;
        int split = floor == 0 ? 0 : duration * 2 / 5;
        int target;
        if (progress == 0 && (duration > 0 || !building)) target = 0;
        else if (progress == duration) target = floor + platforms;
        else if (progress < split) target = floor * progress / split;
        else target = floor + platforms * (progress - split) / (duration - split);
        while (visible < target) edit.accept(visible++);
        while (visible > target) edit.accept(--visible);
        if (tick == duration) phase = building ? Phase.PLAYING : Phase.DONE;
    }
}
