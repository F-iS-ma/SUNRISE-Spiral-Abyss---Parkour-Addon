package dev.abyss.parkour.config;

import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.SplittableRandom;

/** One validated generation. A running instance can retain it across any number of reloads. */
public final class Config {
    public record Slot(int floor, int wave) {}
    public record Assignment(String selection, List<String> courses) {
        public Assignment {
            courses = List.copyOf(courses);
        }
    }

    private final Settings settings;
    private final Map<String, Course> courses;
    private final Map<Slot, Assignment> assignments;
    private final Map<String, byte[]> structures;
    private final Map<String, byte[]> backgrounds;

    Config(Settings settings, Map<String, Course> courses, Map<Slot, Assignment> assignments, Map<String, byte[]> structures,
           Map<String, byte[]> backgrounds) {
        this.settings = settings;
        this.courses = Collections.unmodifiableMap(new LinkedHashMap<>(courses));
        this.assignments = Map.copyOf(assignments);
        // The loader retains no external reference to the compressed templates.
        this.structures = Map.copyOf(structures);
        this.backgrounds = Map.copyOf(backgrounds);
    }

    public byte[] background(String id) {
        byte[] bytes = backgrounds.get(id);
        return bytes == null ? null : bytes.clone();
    }

    public Settings settings() { return settings; }
    public Map<String, Course> courses() { return courses; }
    public Map<Slot, Assignment> assignments() { return assignments; }

    public byte[] structure(String id) {
        var course = courses.get(id);
        if (course == null) throw new IllegalArgumentException("unknown course " + id);
        return structures.get(course.structure()).clone();
    }

    /** The caller chooses whether to reuse the seed on a retry. An unassigned slot stays combat. */
    public Course select(int floor, int wave, long seed) {
        var assignment = assignments.get(new Slot(floor, wave));
        if (assignment == null) return null;
        var ids = assignment.courses();
        var random = new SplittableRandom(seed ^ ((long) floor << 32) ^ wave);
        return switch (assignment.selection()) {
            case "fixed" -> courses.get(ids.get(0));
            case "random" -> courses.get(ids.get(random.nextInt(ids.size())));
            case "weighted" -> weighted(ids, random);
            default -> throw new IllegalStateException("unknown selection " + assignment.selection());
        };
    }

    private Course weighted(List<String> ids, SplittableRandom random) {
        long total = ids.stream().mapToLong(id -> courses.get(id).weight()).sum();
        long ticket = random.nextLong(total);
        for (var id : ids) {
            Course course = courses.get(id);
            ticket -= course.weight();
            if (ticket < 0) return course;
        }
        throw new IllegalStateException("invalid total weight");
    }
}
