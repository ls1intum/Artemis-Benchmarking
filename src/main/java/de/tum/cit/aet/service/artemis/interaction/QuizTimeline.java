package de.tum.cit.aet.service.artemis.interaction;

import de.tum.cit.aet.domain.LiveQuizResult;
import de.tum.cit.aet.domain.QuizProfile.Phase;
import de.tum.cit.aet.domain.RequestStat;
import de.tum.cit.aet.domain.RequestType;
import java.util.ArrayList;
import java.util.Collection;
import java.util.List;
import java.util.concurrent.TimeUnit;

/** Phase boundaries use the same monotonic clock as result receipts, including when a wall clock is adjusted. */
final class QuizTimeline {

    private final long origin = System.nanoTime();
    private final long epochMs = System.currentTimeMillis();
    private final List<Phase> phases = new ArrayList<>();
    private long previousMs = epochMs;

    void finish(String name, RequestType type, Collection<RequestStat> requests) {
        long end = System.nanoTime();
        var times = requests
            .stream()
            .filter(r -> r.type() == type)
            .map(r -> TimeUnit.NANOSECONDS.toMillis(r.duration()))
            .toList();
        append(name, end, LiveQuizResult.Latency.of(times));
    }

    void finish(String name, long end) {
        append(name, end, null);
    }

    private void append(String name, long end, LiveQuizResult.Latency latency) {
        long endMs = epochMs + TimeUnit.NANOSECONDS.toMillis(end - origin);
        if (endMs > previousMs || (endMs == previousMs && latency != null)) {
            phases.add(new Phase(name, previousMs, endMs, latency));
            previousMs = endMs;
        }
    }

    // Grading overlaps delivery. A result's completionDate is its submission time, not the end of grading.
    void delivery(LiveQuizResult result, long countdown, long observedUntil) {
        if (result.fromCountdown() != null) {
            finish("Deadline to first result", countdown + TimeUnit.MILLISECONDS.toNanos(result.fromCountdown().first()));
            finish("First to last result", countdown + TimeUnit.MILLISECONDS.toNanos(result.fromCountdown().last()));
        }
        finish(result.valid() == result.expected() ? "Duplicate check" : "Incomplete delivery", observedUntil);
    }

    List<Phase> phases() {
        return List.copyOf(phases);
    }
}
