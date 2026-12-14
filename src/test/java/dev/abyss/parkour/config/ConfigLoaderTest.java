package dev.abyss.parkour.config;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.ByteArrayInputStream;
import java.io.DataInputStream;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Set;
import java.util.zip.GZIPInputStream;

import static org.junit.jupiter.api.Assertions.*;

class ConfigLoaderTest {
    private static final String PAIR = """
            {"floor":2,"wave":3,"selection":"random","courses":["easy_01","normal_01"]}
            """.strip();
    @TempDir Path root;
    private ConfigLoader loader;
    private Path course;
    private Path assignments;
    private Path settings;

    @BeforeEach
    void setup() throws IOException {
        loader = new ConfigLoader(root);
        loader.seed();
        course = root.resolve("courses/easy_01.json");
        assignments = root.resolve("assignments.json");
        settings = root.resolve("common.toml");
    }

    // Read the version and dimensions in the generator's known header order.
    // The full Minecraft template parser is supplied by the game adapter.
    private static Course.Size bundledHeader(byte[] bytes) throws IOException {
        try (var in = new DataInputStream(new GZIPInputStream(new ByteArrayInputStream(bytes)))) {
            assertEquals(10, in.readByte());
            assertEquals("", in.readUTF());
            assertEquals(3, in.readByte());
            assertEquals("DataVersion", in.readUTF());
            assertEquals(3465, in.readInt());
            assertEquals(9, in.readByte());
            assertEquals("size", in.readUTF());
            assertEquals(3, in.readByte());
            assertEquals(3, in.readInt());
            return new Course.Size(in.readInt(), in.readInt(), in.readInt());
        }
    }

    private Config load() throws IOException {
        return loader.load(ConfigLoaderTest::bundledHeader);
    }

    private void invalid(String... details) {
        String error = assertThrows(IOException.class, this::load).getMessage();
        for (String detail : details) assertTrue(error.contains(detail), error);
    }

    @Test
    void bundledDefaultsAndEditorRoundTrip() throws IOException {
        Config config = load();
        assertEquals(Set.of("easy_01", "normal_01", "hard_01"), config.courses().keySet());
        assertEquals("easy_01", config.select(1, 1, 0).id());
        assertEquals("normal_01", config.select(1, 2, 0).id());
        assertEquals("hard_01", config.select(1, 3, 0).id());
        assertNull(config.select(2, 1, 0));
        assertFalse(config.settings().allowBossReplacement());
        assertFalse(config.settings().rerollOnRetry());
        assertTrue(Files.isRegularFile(root.resolve("README.md")));
        for (Course original : config.courses().values()) {
            Course saved = ConfigJson.course(ConfigLoader.encode(original));
            assertEquals(original, saved);
            var min = saved.goal().min();
            assertTrue(saved.goal().contains(min.x(), min.y(), min.z()));
            assertFalse(saved.goal().contains(min.x(), min.y(), saved.goal().max().z()));
        }
    }

    @Test
    void seedingPreservesEditsAndDeliberateDeletions() throws IOException {
        Files.writeString(assignments, "{\"assignments\":[]}");
        Files.delete(course);
        Files.delete(root.resolve("structures/easy_01.nbt"));
        loader.seed();
        Config config = load();
        assertTrue(config.assignments().isEmpty());
        assertFalse(config.courses().containsKey("easy_01"));
        assertFalse(Files.exists(root.resolve("structures/easy_01.nbt")));
    }

    @Test
    void oldSnapshotSurvivesInvalidReloadAndTemplateReplacement() throws IOException {
        Config previous = load();
        assertThrows(UnsupportedOperationException.class, () -> previous.courses().clear());
        assertThrows(UnsupportedOperationException.class, () -> previous.assignments().clear());
        byte[] original = previous.structure("easy_01");
        previous.structure("easy_01")[0] = 0;
        Path template = root.resolve("structures/easy_01.nbt");
        Files.write(template, new byte[]{0, 1, 2});
        invalid("easy_01.json", "structure", "easy_01.nbt");
        Files.delete(template);
        invalid("easy_01.json", "easy_01.nbt", "missing");
        Files.copy(root.resolve("structures/normal_01.nbt"), template);
        Config next = load();
        assertArrayEquals(next.structure("normal_01"), next.structure("easy_01"));
        assertArrayEquals(original, previous.structure("easy_01"));
        assertEquals("easy_01", previous.select(1, 1, 50).id());
    }

    @Test
    void rejectsMalformedFilesAndDuplicateIds() throws IOException {
        String json = Files.readString(course);
        Files.writeString(course, "{bad-json}");
        invalid("easy_01.json");
        Files.writeString(course, "{\"id\":\"dup\"," + json.substring(1));
        invalid("id", "duplicate");
        Files.writeString(course, json);
        Files.copy(course, course.resolveSibling("other.json"));
        invalid("other.json", "duplicate id", "easy_01");
    }

    @Test
    void enforcesStrictCourseFieldsAndBounds() throws IOException {
        String json = Files.readString(course);
        for (String[] change : List.of(
                new String[]{"easy_01.nbt", "../outside.nbt", "structure"},
                new String[]{"\"weight\": 10", "\"weight\": 0", "weight"},
                new String[]{"\"weight\": 10", "\"weight\": 1.5", "weight"},
                new String[]{"\"enabled\": true", "\"enabled\": \"true\"", "enabled"},
                new String[]{"\"y\": 3", "\"y\": 1e200", "spawn"},
                new String[]{"\"fall_y\": -2", "\"fall_y\": -6", "fall_y"},
                new String[]{"\"fall_y\": -2", "\"fall_y\": 3", "fall_y"},
                new String[]{"\"pitch\": 12", "\"pitch\": -91", "pitch"},
                new String[]{"\"ANY\"", "\"UNKNOWN\"", "completion.mode"},
                new String[]{"\"required_players\": 1", "\"required_players\": 0", "required_players"},
                new String[]{"\"time_limit_seconds\": 0", "\"time_limit_seconds\": -1", "time_limit_seconds"})) {
            assertTrue(json.contains(change[0]), change[0]);
            Files.writeString(course, json.replace(change[0], change[1]));
            invalid("easy_01.json", change[2]);
        }
    }

    @Test
    void invalidGoalOrSizeCannotGiveAnInstantClear() throws IOException {
        Course c = load().courses().get("easy_01");
        for (Course.Goal goal : List.of(
                new Course.Goal(new Course.Point(5, 3, 2), new Course.Point(6, 4, 3)),
                new Course.Goal(c.goal().max(), c.goal().min()),
                new Course.Goal(c.goal().min(), new Course.Point(50, 50, 50)))) {
            Course changed = new Course(c.id(), c.displayName(), c.enabled(), c.structure(), c.difficulty(),
                    c.spawn(), goal, c.fallY(), c.completion(), c.timeLimitSeconds(), c.weight());
            Files.writeString(course, ConfigLoader.encode(changed));
            invalid("easy_01.json", "goal");
        }
        Files.writeString(course, ConfigLoader.encode(c));
        var error = assertThrows(IOException.class, () -> loader.load(bytes -> new Course.Size(56, 35, 55)));
        assertTrue(error.getMessage().contains("size"));
    }

    @Test
    void invalidAssignmentsAreRejectedAsOneUnit() throws IOException {
        for (String bad : List.of(PAIR + "," + PAIR, PAIR.replace("random", "fixed"),
                PAIR.replace("random", "unknown"), PAIR.replace("normal_01", "easy_01"),
                PAIR.replace("easy_01", "missing"), PAIR.replace("2", "7"), PAIR.replace("3", "0"))) {
            Files.writeString(assignments, "{\"assignments\":[" + bad + "]}");
            invalid("assignments.json", "assignments[");
        }
        Files.writeString(assignments, "{\"assignments\":[" + PAIR + "]}");
        Files.writeString(course, Files.readString(course).replace("true", "false"));
        invalid("assignments.json", "disabled course", "easy_01");
    }

    @Test
    void reproducibleRandomAndWeightedSelections() throws IOException {
        for (String mode : List.of("random", "weighted")) {
            Files.writeString(assignments, "{\"assignments\":[" + PAIR.replace("random", mode) + "]}");
            Config config = load();
            int easy = 0;
            for (long seed = 0; seed < 10_000; seed++) {
                Course choice = config.select(2, 3, seed);
                assertSame(choice, config.select(2, 3, seed));
                if (choice.id().equals("easy_01")) easy++;
            }
            double expected = mode.equals("random") ? 0.5 : 10.0 / 15;
            assertEquals(expected, easy / 10_000.0, 0.025);
        }
    }

    @Test
    void excessivelyNestedInputCannotCrashReload() throws IOException {
        String arrays = "[".repeat(20_000) + "]".repeat(20_000);
        Files.writeString(course, arrays);
        invalid("easy_01.json");
        Files.writeString(settings, Files.readString(settings).replace("blocked_items = []", "blocked_items = " + arrays));
        invalid("common.toml");
    }

    @Test
    void enforcesTypedTomlAndItemIds() throws IOException {
        String text = Files.readString(settings);
        Files.writeString(settings, text.replace("blocked_items = []", "blocked_items = [\"mod:item\", \"#mod:gear/jump\"]"));
        assertEquals(List.of("mod:item", "#mod:gear/jump"), load().settings().blockedItems());
        Files.writeString(settings, text.replace("blocked_items = []", "blocked_items = [\"bad id\"]"));
        invalid("common.toml", "blocked_items[0]");
        Files.writeString(settings, text.replace("allow_speed = false", "allow_speed = \"true\""));
        invalid("common.toml", "allow_speed");
        Files.writeString(settings, text + "unknown = 123\n");
        invalid("common.toml", "unknown");
    }

    @Test void handlesLegacyLayoutsWithoutMixedCombat() throws IOException {
        String original = "{\"assignments\":[{\"floor\":1,\"wave\":2,\"selection\":\"fixed\",\"courses\":[\"easy_01\"]}]}";
        Files.writeString(assignments, original);
        var config = load();
        assertEquals("easy_01", config.select(1, 1, 0).id());
        assertEquals("normal_01", config.select(1, 2, 0).id());
        assertEquals("hard_01", config.select(1, 3, 0).id());
        assertEquals(original, Files.readString(assignments));
        Files.writeString(assignments, "{\"assignments\":[" + PAIR + "]}");
        config = load();
        for (int i = 1; i <= 3; i++) assertNotNull(config.select(2, i, 10));
        assertNull(config.select(1, 1, 10));
    }

    @Test void validatesThreeSlotsAndRejectsMixedDuplicates() throws IOException {
        String seq = "{\"floor\":2,\"courses\":[\"easy_01\",\"normal_01\",\"hard_01\"]}";
        for (String bad : List.of(seq.replace(",\"hard_01\"", ""), seq + "," + PAIR, seq.replace("hard_01","missing"))) {
            Files.writeString(assignments, "{\"assignments\":[" + bad + "]}");
            invalid("assignments.json", "assignments[");
        }
    }

    @Test void validatesStarTimesAndOptInThemes() throws IOException {
        String json = Files.readString(course);
        var original = load().courses().get("easy_01");
        assertEquals(Course.Theme.NONE, original.field().theme());
        var custom = "{\"stars\":{\"three_seconds\":30,\"two_seconds\":75},\"field\":{\"theme\":\"ocean\",\"animation_ticks\":50,\"retract_ticks\":20}," + json.substring(1);
        Files.writeString(course, custom);
        var c = load().courses().get("easy_01");
        assertEquals(3, c.stars().earned(600));
        assertEquals(2, c.stars().earned(601));
        assertEquals(new Course.Field(Course.Theme.OCEAN, 50, 20), c.field());
        assertEquals(c, ConfigJson.course(ConfigLoader.encode(c)));
        Files.writeString(course, custom.replace(":75", ":30"));
        invalid("stars");
        Files.writeString(course, custom.replace(":50", ":201"));
        invalid("animation_ticks");
        Files.writeString(course, custom.replace("ocean", "unknown"));
        invalid("theme");
    }

    @Test void optionalPatternSnapshotIsStableAcrossChanges() throws IOException {
        assertNull(load().background("easy_01"));
        var pattern = root.resolve("backgrounds/easy_01.nbt");
        Files.write(pattern, new byte[]{5});
        var config = loader.load(ConfigLoaderTest::bundledHeader, b -> new Course.Size(b[0], 1, b[0]));
        config.background("easy_01")[0] = 0;
        Files.write(pattern, new byte[]{4});
        for (var bad : List.of(new Course.Size(4,1,4), new Course.Size(1,7,1),
                new Course.Size(61,1,61), new Course.Size(5,1,3))) {
            assertThrows(IOException.class, () -> loader.load(ConfigLoaderTest::bundledHeader, b -> bad));
        }
        assertEquals(5, config.background("easy_01")[0]);
        Files.delete(pattern);
        assertNull(load().background("easy_01"));
    }
}
