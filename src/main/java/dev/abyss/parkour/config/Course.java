package dev.abyss.parkour.config;

/** All positions, including the fall threshold, are relative to the template origin. */
public record Course(String id, String displayName, boolean enabled, String structure, String difficulty,
                     Spawn spawn, Goal goal, double fallY, Completion completion, int timeLimitSeconds, int weight,
                     Field field, Stars stars) {
    public record Stars(int threeSeconds, int twoSeconds) {
        public static final Stars DEFAULT = new Stars(60, 120);
        public int earned(int ticks) {
            if (ticks <= 0) throw new IllegalArgumentException("invalid finish time");
            return ticks <= threeSeconds * 20 ? 3 : ticks <= twoSeconds * 20 ? 2 : 1;
        }
    }

    public record Field(Theme theme, int animationTicks, int retractTicks) {
        public static final Field DEFAULT = new Field(Theme.NONE, 100, 60);
    }
    public enum Theme { NONE, OCEAN, CRYSTAL, EMBER, ABYSS }

    public Course(String id, String displayName, boolean enabled, String structure, String difficulty,
                  Spawn spawn, Goal goal, double fallY, Completion completion, int timeLimitSeconds, int weight) {
        this(id, displayName, enabled, structure, difficulty, spawn, goal, fallY, completion, timeLimitSeconds,
                weight, Field.DEFAULT, Stars.DEFAULT);
    }

    public record Size(int x, int y, int z) {}
    public record Point(double x, double y, double z) {}
    public record Spawn(double x, double y, double z, float yaw, float pitch) {}
    public record Goal(Point min, Point max) {
        public boolean contains(double x, double y, double z) {
            return min.x <= x && x < max.x && min.y <= y && y < max.y && min.z <= z && z < max.z;
        }
    }
    public enum Mode { ANY, ALL, COUNT }
    public record Completion(Mode mode, int requiredPlayers) {}
}
