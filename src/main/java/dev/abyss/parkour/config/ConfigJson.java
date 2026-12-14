package dev.abyss.parkour.config;

import com.google.gson.FieldNamingPolicy;
import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import com.google.gson.JsonSerializer;
import com.google.gson.stream.JsonReader;
import com.google.gson.stream.JsonToken;
import dev.abyss.parkour.config.Course.Point;

import java.io.IOException;
import java.io.StringReader;
import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/** Strict, path-aware decoding. Never coerce strings, booleans or fractional counts. */
final class ConfigJson {
    private static final Gson WRITER = new GsonBuilder().setPrettyPrinting()
            .setFieldNamingPolicy(FieldNamingPolicy.LOWER_CASE_WITH_UNDERSCORES)
            .registerTypeAdapter(Point.class, (JsonSerializer<Point>) (point, type, context) ->
                    context.serialize(new double[]{point.x(), point.y(), point.z()}))
            .create();

    private ConfigJson() {}

    static String encode(Course course) {
        return WRITER.toJson(course) + "\n";
    }

    static Course course(String text) throws IOException {
        Fields c = parse(text);
        Fields s = c.take("spawn", Fields.class);
        Fields g = c.take("goal", Fields.class);
        Fields rule = c.take("completion", Fields.class);
        Course.Mode mode;
        String value = rule.string("mode");
        try {
            mode = Course.Mode.valueOf(value);
        } catch (IllegalArgumentException ex) {
            throw new IllegalArgumentException("completion.mode must be ANY, ALL or COUNT");
        }
        Course.Field field = Course.Field.DEFAULT;
        if (c.values.containsKey("field")) {
            Fields f = c.take("field", Fields.class);
            String theme = f.values.containsKey("theme") ? f.string("theme") : "NONE";
            Course.Theme selected;
            try {
                selected = Course.Theme.valueOf(theme.toUpperCase(java.util.Locale.ROOT));
            } catch (IllegalArgumentException e) {
                throw new IllegalArgumentException("field.theme must be NONE, OCEAN, CRYSTAL, EMBER or ABYSS");
            }
            field = new Course.Field(selected,
                    f.values.containsKey("animation_ticks") ? f.integer("animation_ticks") : field.animationTicks(),
                    f.values.containsKey("retract_ticks") ? f.integer("retract_ticks") : field.retractTicks());
            f.finish();
        }
        var stars = Course.Stars.DEFAULT;
        if (c.values.containsKey("stars")) {
            Fields times = c.take("stars", Fields.class);
            stars = new Course.Stars(times.integer("three_seconds"), times.integer("two_seconds"));
            times.finish();
        }
        Course result = new Course(c.string("id"), c.string("display_name"), c.take("enabled", Boolean.class),
                c.string("structure"), c.string("difficulty"),
                new Course.Spawn(s.number("x"), s.number("y"), s.number("z"),
                        (float) s.number("yaw"), (float) s.number("pitch")),
                new Course.Goal(g.point("min"), g.point("max")), c.number("fall_y"),
                new Course.Completion(mode, rule.integer("required_players")),
                c.integer("time_limit_seconds"), c.integer("weight"), field, stars);
        s.finish();
        g.finish();
        rule.finish();
        c.finish();
        return result;
    }

    static Map<Config.Slot, Config.Assignment> assignments(String text, Map<String, Course> courses) throws IOException {
        var result = new LinkedHashMap<Config.Slot, Config.Assignment>();
        Fields root = parse(text);
        List<?> slots = root.take("assignments", List.class);
        root.finish();
        for (int i = 0; i < slots.size(); i++) {
            String path = "assignments[" + i + "].";
            if (!(slots.get(i) instanceof Fields a)) throw new IllegalArgumentException(path + "expected object");
            int floor = a.integer("floor");
            if (!a.values.containsKey("wave")) {
                if (floor < 1 || floor > 6) throw new IllegalArgumentException(path + "floor must be 1..6");
                List<?> ids = a.take("courses", List.class);
                a.finish();
                if (ids.size() != 3) throw new IllegalArgumentException(path + "expected three courses");
                for (int wave = 1; wave <= 3; wave++) {
                    Object entry = ids.get(wave - 1);
                    if (!(entry instanceof String id) || !courses.containsKey(id) || !courses.get(id).enabled())
                        throw new IllegalArgumentException(path + "unknown or disabled course " + entry);
                    if (result.putIfAbsent(new Config.Slot(floor, wave),
                            new Config.Assignment("fixed", List.of(id))) != null)
                        throw new IllegalArgumentException(path + "duplicate floor/wave");
                }
                continue;
            }
            var slot = new Config.Slot(floor, a.integer("wave"));
            if (slot.floor() < 1 || slot.floor() > 6) throw new IllegalArgumentException(path + "floor must be 1..6");
            if (slot.wave() < 1 || slot.wave() > 3) throw new IllegalArgumentException(path + "wave must be 1..3");
            String selection = a.string("selection");
            List<?> candidates = a.take("courses", List.class);
            a.finish();
            if (!List.of("fixed", "random", "weighted").contains(selection))
                throw new IllegalArgumentException(path + "selection must be fixed, random or weighted");
            if (candidates.isEmpty() || (selection.equals("fixed") && candidates.size() != 1))
                throw new IllegalArgumentException(path + "courses needs at least one ID, exactly one for fixed");
            var ids = new ArrayList<String>();
            var seen = new HashSet<String>();
            for (Object candidate : candidates) {
                String key = path + "courses[" + ids.size() + "]";
                if (!(candidate instanceof String id) || !courses.containsKey(id))
                    throw new IllegalArgumentException(key + " unknown course " + candidate);
                if (!courses.get(id).enabled()) throw new IllegalArgumentException(key + " disabled course " + id);
                if (!seen.add(id)) throw new IllegalArgumentException(key + " duplicate course " + id);
                ids.add(id);
            }
            if (result.putIfAbsent(slot, new Config.Assignment(selection, ids)) != null)
                throw new IllegalArgumentException(path + "duplicate floor/wave " + slot);
        }
        // Keep existing files intact. Recognize the original bundled example in memory only.
        if (result.size() == 1 && new Config.Assignment("fixed", List.of("easy_01"))
                .equals(result.get(new Config.Slot(1, 2))) && courses.containsKey("normal_01")
                && courses.get("normal_01").enabled() && courses.containsKey("hard_01") && courses.get("hard_01").enabled()) {
            var ids = List.of("easy_01", "normal_01", "hard_01");
            for (int i = 0; i < 3; i++)
                result.put(new Config.Slot(1, i + 1), new Config.Assignment("fixed", List.of(ids.get(i))));
        }
        // Other legacy partial layouts use the first configured pool for unassigned waves.
        for (int floor = 1; floor <= 6; floor++) {
            Config.Assignment first = null;
            for (int i = 1; i <= 3 && first == null; i++) first = result.get(new Config.Slot(floor, i));
            if (first != null) for (int i = 1; i <= 3; i++) result.putIfAbsent(new Config.Slot(floor, i), first);
        }
        return result;
    }

    private record Fields(String path, Map<String, Object> values) {
        <T> T take(String key, Class<T> type) {
            Object value = values.remove(key);
            if (value == null) throw new IllegalArgumentException(path + "." + key + " is required");
            if (!type.isInstance(value)) throw new IllegalArgumentException(path + "." + key + " has wrong type");
            return type.cast(value);
        }

        String string(String key) { return take(key, String.class); }
        double number(String key) { return take(key, BigDecimal.class).doubleValue(); }

        int integer(String key) {
            try {
                return take(key, BigDecimal.class).intValueExact();
            } catch (ArithmeticException ex) {
                throw new IllegalArgumentException(path + "." + key + " must be a 32-bit integer");
            }
        }

        Point point(String key) {
            List<?> xyz = take(key, List.class);
            if (xyz.size() != 3 || !(xyz.get(0) instanceof BigDecimal x) ||
                    !(xyz.get(1) instanceof BigDecimal y) || !(xyz.get(2) instanceof BigDecimal z))
                throw new IllegalArgumentException(path + "." + key + " must contain three numbers");
            return new Point(x.doubleValue(), y.doubleValue(), z.doubleValue());
        }

        void finish() {
            if (!values.isEmpty()) throw new IllegalArgumentException(path + " unknown field " + values.keySet());
        }
    }

    private static Fields parse(String text) throws IOException {
        try (var reader = new JsonReader(new StringReader(text))) {
            if (!(read(reader, 0) instanceof Fields root)) throw new IllegalArgumentException("expected JSON object");
            if (reader.peek() != JsonToken.END_DOCUMENT) throw new IllegalArgumentException("trailing JSON data");
            return root;
        }
    }

    // Gson's tree parser normally accepts comments, unquoted strings and duplicate keys.
    private static Object read(JsonReader reader, int depth) throws IOException {
        if (depth > 8) throw new IllegalArgumentException(reader.getPath() + " too many nested values");
        return switch (reader.peek()) {
            case BEGIN_OBJECT -> {
                Fields fields = new Fields(reader.getPath(), new LinkedHashMap<>());
                reader.beginObject();
                while (reader.hasNext()) {
                    String key = reader.nextName();
                    if (fields.values.containsKey(key)) throw new IllegalArgumentException(reader.getPath() + " duplicate key");
                    fields.values.put(key, read(reader, depth + 1));
                }
                reader.endObject();
                yield fields;
            }
            case BEGIN_ARRAY -> {
                var values = new ArrayList<>();
                reader.beginArray();
                while (reader.hasNext()) values.add(read(reader, depth + 1));
                reader.endArray();
                yield values;
            }
            case STRING -> reader.nextString();
            case BOOLEAN -> reader.nextBoolean();
            case NUMBER -> new BigDecimal(reader.nextString());
            default -> throw new IllegalArgumentException(reader.getPath() + " expected a non-null value");
        };
    }
}
