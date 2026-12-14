package dev.abyss.parkour.core;

import dev.abyss.parkour.config.Course;
import dev.abyss.parkour.config.Course.Mode;
import dev.abyss.parkour.config.Course.Point;
import dev.abyss.parkour.core.WaveProgress.Frame;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;

import java.util.Map;
import java.util.Set;
import java.util.UUID;

import static dev.abyss.parkour.config.Course.Mode.*;
import static dev.abyss.parkour.core.WaveProgress.Result.*;
import static org.junit.jupiter.api.Assertions.*;

class WaveProgressTest {
    private static final UUID A = new UUID(0, 1);
    private static final UUID B = new UUID(0, 2);
    private static final UUID C = new UUID(0, 3);
    private static final Point START = new Point(2.5, 3, 2.5);
    private static final Point GOAL = new Point(12, 5, 20);
    private static final Point FALL = new Point(14, -3, 22);

    private static Course course(Mode mode, int required, int seconds) {
        return new Course("course", "Course", true, "course.nbt", "easy",
                new Course.Spawn(START.x(), START.y(), START.z(), 0, 0),
                new Course.Goal(GOAL, new Point(16, 8, 24)), FALL.y(),
                new Course.Completion(mode, required), seconds, 1);
    }

    private static void assertClosed(WaveProgress wave) {
        // A subsequent notification can never complete the wave again or request a teleport.
        wave.leave(A);
        var next = wave.tick(Map.of(A, GOAL, B, GOAL, C, FALL));
        assertEquals(CLOSED, next.result());
        assertTrue(next.falls().isEmpty());
    }

    @Test
    void adminTestCanFinishSoloWithoutRelaxingCountForRealParties() {
        var settings = course(COUNT, 3, 0);
        var test = new WaveProgress(settings, true);
        var live = new WaveProgress(settings);
        assertEquals(RUNNING, test.tick(Map.of(A, START)).result());
        assertEquals(FINISHED, test.tick(Map.of(A, GOAL)).result());
        assertEquals(TOO_SMALL, live.tick(Map.of(A, GOAL)).result());
        assertClosed(test);
    }

    @Test
    void anyWaitsForOneValidArrivalEvenAfterTheCombatClearDelay() {
        var wave = new WaveProgress(course(ANY, 1, 0));
        for (int i = 0; i < 100; i++) {
            assertEquals(RUNNING, wave.tick(Map.of(A, START, B, START)).result());
        }
        assertEquals(5900, wave.remaining(5900));
        assertEquals(new Frame(FINISHED, Set.of(), 1, 1), wave.tick(Map.of(A, START, B, GOAL)));
        assertClosed(wave);
    }

    @Test
    void onlyFeetInsideTheHalfOpenGoalCount() {
        var wave = new WaveProgress(course(ANY, 1, 0));
        for (Point p : new Point[]{new Point(16, 5, 20), new Point(12, 8, 20), new Point(12, 5, 24),
                new Point(11.99, 5, 20), new Point(12, 4.99, 20), new Point(12, 5, 19.99)}) {
            assertEquals(RUNNING, wave.tick(Map.of(A, p)).result());
        }
        assertEquals(FINISHED, wave.tick(Map.of(A, GOAL)).result());
    }

    @ParameterizedTest
    @EnumSource(Mode.class)
    void simultaneousArrivalsProduceOneTerminalFrame(Mode mode) {
        var wave = new WaveProgress(course(mode, 2, 0));
        int required = switch (mode) { case ANY -> 1; case ALL -> 3; case COUNT -> 2; };
        assertEquals(new Frame(FINISHED, Set.of(), 3, required), wave.tick(Map.of(A, GOAL, B, GOAL, C, GOAL)));
        assertClosed(wave);
    }

    @Test
    void countUsesDistinctPlayersAndKeepsCreditAfterMovingAway() {
        var wave = new WaveProgress(course(COUNT, 2, 0));
        for (int i = 0; i < 3; i++) {
            assertEquals(new Frame(RUNNING, Set.of(), 1, 2), wave.tick(Map.of(A, GOAL, B, START, C, START)));
        }
        assertEquals(new Frame(FINISHED, Set.of(), 2, 2), wave.tick(Map.of(A, START, B, GOAL, C, START)));
        assertClosed(wave);
    }

    @Test
    void fallsAffectOnlyPlayersAtOrBelowTheThreshold() {
        var wave = new WaveProgress(course(ALL, 1, 0));
        var justAbove = new Point(14, Math.nextUp(FALL.y()), 22);
        var first = wave.tick(Map.of(A, GOAL, B, FALL, C, justAbove));
        assertEquals(new Frame(RUNNING, Set.of(B), 1, 3), first);
        assertThrows(UnsupportedOperationException.class, () -> first.falls().add(C));

        // A completed arrival is still credited even when the player falls later.
        var second = wave.tick(Map.of(A, FALL, B, START, C, new Point(2, -10, 4)));
        assertEquals(new Frame(RUNNING, Set.of(A, C), 1, 3), second);
        assertEquals(new Frame(FINISHED, Set.of(), 3, 3), wave.tick(Map.of(A, START, B, GOAL, C, GOAL)));
    }

    @Test
    void removingAnArrivedCombatantForfeitsCreditOnReentry() {
        var wave = new WaveProgress(course(ALL, 1, 0));
        assertEquals(1, wave.tick(Map.of(A, GOAL, B, START)).arrived());
        // The arena adapter omits spectators, defeated players and disconnected players.
        assertEquals(new Frame(RUNNING, Set.of(), 0, 1), wave.tick(Map.of(B, START)));
        assertEquals(new Frame(RUNNING, Set.of(), 1, 2), wave.tick(Map.of(A, START, B, GOAL)));
        assertEquals(FINISHED, wave.tick(Map.of(A, GOAL, B, START)).result());
    }

    @Test
    void explicitLeaveBeforeTheNextTickForgetsTheSameUuid() {
        var wave = new WaveProgress(course(COUNT, 2, 0));
        wave.tick(Map.of(A, GOAL, B, START));
        wave.leave(A);
        wave.leave(A);
        assertEquals(new Frame(RUNNING, Set.of(), 1, 2), wave.tick(Map.of(A, START, B, GOAL)));
        assertEquals(FINISHED, wave.tick(Map.of(A, GOAL, B, GOAL)).result());
    }

    @Test
    void allRecomputesTheThresholdForRemainingCombatants() {
        var wave = new WaveProgress(course(ALL, 1, 0));
        assertEquals(new Frame(RUNNING, Set.of(), 1, 2), wave.tick(Map.of(A, GOAL, B, START)));
        assertEquals(new Frame(FINISHED, Set.of(), 1, 1), wave.tick(Map.of(A, START)));
        assertClosed(wave);
    }

    @ParameterizedTest
    @EnumSource(Mode.class)
    void anEmptyPartyCannotWinOrResume(Mode mode) {
        var wave = new WaveProgress(course(mode, 2, 0));
        assertEquals(RUNNING, wave.tick(Map.of(A, START, B, START)).result());
        assertEquals(NO_PARTY, wave.tick(Map.of()).result());
        assertClosed(wave);
    }

    @Test
    void impossibleCountFailsAtStartAndAfterPartyShrinks() {
        var config = course(COUNT, 2, 0);
        var solo = new WaveProgress(config);
        assertEquals(TOO_SMALL, solo.tick(Map.of(A, GOAL)).result());
        assertClosed(solo);

        var team = new WaveProgress(config);
        team.tick(Map.of(A, GOAL, B, START));
        assertEquals(TOO_SMALL, team.tick(Map.of(A, GOAL)).result());
        assertClosed(team);
    }

    @Test
    void courseDeadlineBeatsArrivalOnTheLastTickAndNeverExtendsTheOriginalClock() {
        var config = course(ANY, 1, 1);
        var wave = new WaveProgress(config);
        assertEquals(20, wave.remaining(6000));
        assertEquals(3, wave.remaining(3));
        for (int tick = 1; tick < 20; tick++) {
            assertEquals(RUNNING, wave.tick(Map.of(A, START)).result());
            assertEquals(20 - tick, wave.remaining(6000));
        }
        assertEquals(new Frame(TIMEOUT, Set.of(), 0, 1), wave.tick(Map.of(A, GOAL)));
        assertEquals(0, wave.remaining(6000));
        assertClosed(wave);

        var retry = new WaveProgress(config);
        for (int tick = 1; tick < 19; tick++) retry.tick(Map.of(A, START));
        assertEquals(FINISHED, retry.tick(Map.of(A, GOAL)).result());
    }

    @Test
    void separateInstancesOfTheSameCourseShareNeitherArrivalsNorTime() {
        var config = course(ALL, 1, 10);
        var first = new WaveProgress(config);
        var second = new WaveProgress(config);
        first.tick(Map.of(A, GOAL, B, START));
        first.tick(Map.of(A, START, B, GOAL));
        assertClosed(first);
        assertEquals(200, second.remaining(6000));
        assertEquals(new Frame(RUNNING, Set.of(), 1, 2), second.tick(Map.of(A, START, B, GOAL)));
    }
}
