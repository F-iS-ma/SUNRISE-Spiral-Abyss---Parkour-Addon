package dev.abyss.parkour.core;

import dev.abyss.parkour.config.Course;
import org.junit.jupiter.api.Test;
import java.util.*;
import java.util.stream.IntStream;
import static dev.abyss.parkour.core.FieldSequence.*;
import static org.junit.jupiter.api.Assertions.*;

class FieldSequenceTest {
    @Test void noBackgroundByDefault() {
        var seq = new FieldSequence(Course.Field.DEFAULT, 53, false);
        assertEquals(0, seq.floorCount());
        var edits = new ArrayList<Integer>();
        for (int i = 0; i < 100; i++) seq.advance(edits::add);
        assertEquals(IntStream.range(0, 53).boxed().toList(), edits);
        assertEquals(Phase.PLAYING, seq.phase());
        assertEquals(FLOOR, new FieldSequence(Course.Field.DEFAULT, 53, true).floorCount());
    }

    @Test void radialPermutationAndPatternCenter() {
        var seen = new HashSet<Integer>();
        int last = 0;
        for (int i = 0; i < FLOOR; i++) {
            int cell = floorIndex(i);
            assertTrue(seen.add(cell));
            int x = x(cell), z = z(cell);
            assertTrue(Math.max(Math.abs(x), Math.abs(z)) <= 29);
            int distance = x * x + z * z;
            assertTrue(distance >= last);
            last = distance;
            assertEquals(tile(x, z), tile(-z, x));
            assertEquals(x + 29, sample(x, 59));
            assertEquals(0, sample(z, 1));
            assertEquals(sample(x, 5), sample(x - 5, 5));
        }
        assertEquals(2, sample(0, 5));
        assertEquals(4, sample(-3, 5));
    }

    @Test void everyAnimationReversesExactlyOnce() {
        for (int duration : List.of(0, 1, 2, 3, 10, 99, 200)) {
            for (var theme : Course.Theme.values()) {
                var seq = new FieldSequence(new Course.Field(theme, duration, duration), 44, false);
                assertThrows(IllegalStateException.class, seq::retract);
                var edits = new ArrayList<Integer>();
                for (int i = 0; i < Math.max(1, duration); i++) {
                    assertEquals(Phase.BUILDING, seq.phase());
                    seq.advance(edits::add);
                    if (duration == 10 && i == 3 && theme != Course.Theme.NONE) assertEquals(FLOOR, edits.size());
                }
                assertEquals(Phase.PLAYING, seq.phase());
                seq.advance(edits::add);
                assertEquals(IntStream.range(0, 44 + seq.floorCount()).boxed().toList(), edits);
                seq.retract();
                for (int i = 0; i < Math.max(1, duration); i++) {
                    assertEquals(Phase.RETRACTING, seq.phase());
                    seq.advance(rank -> assertEquals(edits.remove(edits.size()-1).intValue(), rank));
                }
                assertEquals(Phase.DONE, seq.phase());
                assertTrue(edits.isEmpty());
                seq.advance(rank -> fail());
            }
        }
    }

    @Test void sweepFollowsSpawnToGoalEvenTowardsNegativeX() {
        var course = new Course("a", "a", true, "a.nbt", "easy",
                new Course.Spawn(4.5, 1, 0.5, 0, 0),
                new Course.Goal(new Course.Point(0, 1, 0), new Course.Point(1, 2, 1)), -1,
                new Course.Completion(Course.Mode.ANY, 1), 0, 1);
        var order = courseOrder(course, new Course.Size(5, 2, 1));
        assertEquals(List.of(4, 9, 3, 8, 2, 7, 1, 6, 0, 5), IntStream.range(0, 10).boxed().sorted(order).toList());
    }

    @Test void starsUseInclusiveTickBoundaries() {
        var rule = Course.Stars.DEFAULT;
        assertThrows(IllegalArgumentException.class, () -> rule.earned(0));
        assertEquals(3, rule.earned(1200));
        assertEquals(2, rule.earned(1201));
        assertEquals(2, rule.earned(2400));
        assertEquals(1, rule.earned(2401));
        assertEquals(1, rule.earned(5999));
    }
}
