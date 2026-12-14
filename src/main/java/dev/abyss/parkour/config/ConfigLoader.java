package dev.abyss.parkour.config;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.nio.file.Path;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.regex.Pattern;

public final class ConfigLoader {
    @FunctionalInterface
    public interface StructureReader {
        Course.Size read(byte[] nbt) throws Exception;
    }

    private static final Pattern ID = Pattern.compile("[a-z0-9_-]{1,64}");
    private static final Pattern STRUCTURE = Pattern.compile("[A-Za-z0-9_-][A-Za-z0-9_.-]*\\.nbt");
    private static final int MAX_TEXT = 1024 * 1024;
    private static final int MAX_STRUCTURE = 8 * 1024 * 1024;
    private static final int MAX_TOTAL = 64 * 1024 * 1024;
    private final Path root;

    public ConfigLoader(Path root) {
        this.root = root;
    }

    /** A marker lets an operator permanently remove examples and survives mod upgrades. */
    public void seed() throws IOException {
        Files.createDirectories(root.resolve("courses"));
        Files.createDirectories(root.resolve("structures"));
        Files.createDirectories(root.resolve("backgrounds"));
        Path marker = root.resolve(".initialized");
        if (Files.exists(marker)) return;
        for (String path : List.of("common.toml", "assignments.json", "README.md",
                "courses/easy_01.json", "courses/normal_01.json", "courses/hard_01.json",
                "structures/easy_01.nbt", "structures/normal_01.nbt", "structures/hard_01.nbt")) {
            Path target = root.resolve(path);
            if (Files.exists(target, LinkOption.NOFOLLOW_LINKS)) continue;
            try (var input = ConfigLoader.class.getResourceAsStream("/defaults/" + path)) {
                if (input == null) throw new IOException("missing bundled resource /defaults/" + path);
                Files.copy(input, target);
            }
        }
        Files.createFile(marker);
    }

    /** Construct a complete snapshot off to the side. The caller publishes only successful loads. */
    public Config load(StructureReader reader) throws IOException {
        return load(reader, reader);
    }

    public Config load(StructureReader reader, StructureReader backgroundReader) throws IOException {
        var backgrounds = new HashMap<String, byte[]>();
        var settings = parse(root.resolve("common.toml"), Settings::parse);
        var courses = new LinkedHashMap<String, Course>();
        var structures = new HashMap<String, byte[]>();
        var sizes = new HashMap<String, Course.Size>();
        int stored = 0;
        try (var paths = Files.list(root.resolve("courses"))) {
            for (Path path : paths.filter(p -> p.getFileName().toString().endsWith(".json")).sorted().toList()) {
                Course course = parse(path, ConfigJson::course);
                if (courses.putIfAbsent(course.id(), course) != null)
                    throw new IOException(path + " duplicate id " + course.id());
                if (!validId(course.id())) throw new IOException(path + " invalid id");
                Path pattern = root.resolve("backgrounds").resolve(course.id() + ".nbt");
                if (Files.exists(pattern, LinkOption.NOFOLLOW_LINKS)) {
                    try {
                        checkFile(pattern, MAX_STRUCTURE);
                        byte[] bytes = Files.readAllBytes(pattern);
                        stored += bytes.length;
                        require(stored <= MAX_TOTAL, "structures exceed 64 MiB in total");
                        validateBackground(backgroundReader.read(bytes.clone()));
                        backgrounds.put(course.id(), bytes);
                    } catch (Exception ex) {
                        throw new IOException(pattern + " " + ex.getMessage(), ex);
                    }
                }
                String name = course.structure();
                if (!STRUCTURE.matcher(name).matches())
                    throw new IOException(path + " structure must be a local .nbt filename");
                if (!structures.containsKey(name)) {
                    Path nbt = root.resolve("structures").resolve(name);
                    try {
                        checkFile(nbt, MAX_STRUCTURE);
                        byte[] bytes = Files.readAllBytes(nbt);
                        stored += bytes.length;
                        require(stored <= MAX_TOTAL, "structures exceed 64 MiB in total");
                        sizes.put(name, reader.read(bytes.clone()));
                        structures.put(name, bytes);
                    } catch (Exception ex) {
                        throw new IOException(path + " structure " + nbt + " " + ex.getMessage(), ex);
                    }
                }
                try {
                    validate(course, sizes.get(name));
                } catch (IllegalArgumentException ex) {
                    throw new IOException(path + " " + ex.getMessage(), ex);
                }
            }
        }
        var assignments = parse(root.resolve("assignments.json"), text -> ConfigJson.assignments(text, courses));
        return new Config(settings, courses, assignments, structures, backgrounds);
    }

    public static void validateBackground(Course.Size size) {
        require(size.x() >= 1 && size.x() <= 59 && size.x() % 2 == 1 && size.x() == size.z()
                && size.y() >= 1 && size.y() <= 6, "background requires an odd square 1..59 wide and 1..6 high");
    }

    public static String encode(Course course) {
        return ConfigJson.encode(course);
    }

    public static boolean validId(String id) {
        return id != null && ID.matcher(id).matches();
    }

    public static void validate(Course course, Course.Size size) {
        require(validId(course.id()), "id must match " + ID);
        require(!course.displayName().isBlank(), "display_name is blank");
        require(!course.difficulty().isBlank(), "difficulty is blank");
        require(STRUCTURE.matcher(course.structure()).matches(), "structure must be a local .nbt filename");
        require(size != null && size.x() > 0 && size.x() <= 55 && size.y() > 0 && size.y() <= 35
                && size.z() > 0 && size.z() <= 55, "structure size must fit 55 x 35 x 55");
        var spawn = course.spawn();
        require(spawn.x() >= 0 && spawn.x() < size.x() && spawn.y() >= 0 && spawn.y() < size.y()
                && spawn.z() >= 0 && spawn.z() < size.z(), "spawn outside structure");
        require(Float.isFinite(spawn.yaw()), "spawn.yaw must be finite");
        require(spawn.pitch() >= -90 && spawn.pitch() <= 90, "spawn.pitch must be -90..90");
        var min = course.goal().min();
        var max = course.goal().max();
        require(min.x() >= 0 && min.x() < max.x() && max.x() <= size.x()
                && min.y() >= 0 && min.y() < max.y() && max.y() <= size.y()
                && min.z() >= 0 && min.z() < max.z() && max.z() <= size.z(),
                "goal.min and goal.max must bound a positive volume inside structure");
        require(!course.goal().contains(spawn.x(), spawn.y(), spawn.z()), "goal contains spawn");
        require(course.fallY() >= -5 && course.fallY() < Math.min(spawn.y(), min.y()),
                "fall_y must be at least -5 and below spawn and goal.min");
        require(course.completion().requiredPlayers() >= 1, "completion.required_players must be positive");
        require(course.timeLimitSeconds() >= 0 && course.timeLimitSeconds() <= Integer.MAX_VALUE / 20,
                "time_limit_seconds must be non-negative and fit the tick counter");
        require(course.field().animationTicks() >= 0 && course.field().animationTicks() <= 200,
                "field.animation_ticks must be 0..200");
        require(course.field().retractTicks() >= 0 && course.field().retractTicks() <= 200,
                "field.retract_ticks must be 0..200");
        var stars = course.stars();
        require(stars.threeSeconds() > 0 && stars.threeSeconds() < stars.twoSeconds()
                && stars.twoSeconds() < 300, "stars must satisfy 0 < three_seconds < two_seconds < 300");
        require(course.weight() >= 1, "weight must be positive");
    }

    @FunctionalInterface
    private interface Parser<T> {
        T parse(String text) throws IOException;
    }

    private static <T> T parse(Path file, Parser<T> parser) throws IOException {
        try {
            checkFile(file, MAX_TEXT);
            return parser.parse(Files.readString(file));
        } catch (StackOverflowError ex) {
            // NightConfig 3.6.4 recursively parses arrays before we can validate their types.
            throw new IOException(file + " excessively nested values", ex);
        } catch (IOException | RuntimeException ex) {
            throw new IOException(file + " " + ex.getMessage(), ex);
        }
    }

    private static void checkFile(Path file, int limit) throws IOException {
        if (!Files.isRegularFile(file, LinkOption.NOFOLLOW_LINKS))
            throw new IOException("missing or not a regular file");
        if (Files.size(file) > limit) throw new IOException("file exceeds " + limit + " bytes");
    }

    private static void require(boolean condition, String error) {
        if (!condition) throw new IllegalArgumentException(error);
    }
}
