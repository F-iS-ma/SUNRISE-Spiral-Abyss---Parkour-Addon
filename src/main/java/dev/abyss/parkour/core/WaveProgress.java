package dev.abyss.parkour.core;

import dev.abyss.parkour.config.Course;
import java.util.HashSet;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

/** One server-side wave. A frame is the current combatants' feet relative to the origin. */
public final class WaveProgress {
    public enum Result { RUNNING, FINISHED, TIMEOUT, NO_PARTY, TOO_SMALL, CLOSED }
    public record Frame(Result result, Set<UUID> falls, int arrived, int required) {}

    private final Course course;
    private final boolean soloTest;
    private final Set<UUID> arrived = new HashSet<>();
    private boolean closed;
    private int elapsed;

    public WaveProgress(Course course) { this(course, false); }

    public WaveProgress(Course course, boolean soloTest) {
        this.soloTest = soloTest;
        this.course = course;
    }

    public int elapsed() { return elapsed; }

    public int remaining(int originalTicks) {
        return course.timeLimitSeconds() == 0 ? originalTicks :
                Math.min(originalTicks, course.timeLimitSeconds() * 20 - elapsed);
    }

    public Frame tick(Map<UUID, Course.Point> active) {
        if (closed) return new Frame(Result.CLOSED, Set.of(), 0, 0);
        elapsed++;
        arrived.retainAll(active.keySet());
        int required = soloTest ? 1 : switch (course.completion().mode()) {
            case ANY -> 1;
            case ALL -> active.size();
            case COUNT -> course.completion().requiredPlayers();
        };
        var falls = new HashSet<UUID>();
        Result result = Result.RUNNING;
        if (active.isEmpty()) result = Result.NO_PARTY;
        else if (required > active.size()) result = Result.TOO_SMALL;
        else if (remaining(Integer.MAX_VALUE) <= 0) result = Result.TIMEOUT;
        else {
            active.forEach((id, pos) -> {
                if (pos.y() <= course.fallY()) falls.add(id);
                else if (course.goal().contains(pos.x(), pos.y(), pos.z())) arrived.add(id);
            });
            if (arrived.size() >= required) result = Result.FINISHED;
        }
        closed = result != Result.RUNNING;
        return new Frame(result, Set.copyOf(falls), arrived.size(), required);
    }

    public void leave(UUID id) { arrived.remove(id); }
}
