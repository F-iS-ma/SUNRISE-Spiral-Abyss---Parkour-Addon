package dev.abyss.parkour.config;

/** All positions, including the fall threshold, are relative to the template origin. */
public record Course(String id, String displayName, boolean enabled, String structure, String difficulty,
                     Spawn spawn, Goal goal, double fallY, Completion completion, int timeLimitSeconds, int weight) {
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
