package de.tum.cit.aet.domain;

import java.util.List;

/** Aggregate only. Student identities, answers and private WebSocket frames never enter the run history. */
public record LiveQuizResult(
    long courseId,
    long quizId,
    int expected,
    int joined,
    int started,
    int submitted,
    int restoredBeforeStart,
    int connectedAtDeadline,
    int received,
    int valid,
    int duplicates,
    int incorrect,
    int disconnected,
    int withinTenSeconds,
    long graceMs,
    long clockRoundTripMs,
    Latency fromCountdown,
    Latency fromDueDate
) {
    /** @return whether the full cohort submitted and received exactly one correct result each */
    public boolean complete() {
        return (
            expected > 0 &&
            joined == expected &&
            started == expected &&
            submitted == expected &&
            connectedAtDeadline == expected &&
            valid == expected &&
            duplicates == 0 &&
            incorrect == 0 &&
            disconnected == 0
        );
    }

    /** Nearest-rank percentiles in milliseconds. There is no latency sample for a missing or incorrect result. */
    public record Latency(long first, long p50, long p95, long p99, long last) {
        /**
         * Summarize the observed latencies without mutating the caller's samples.
         *
         * @param millis result delivery latencies in milliseconds
         * @return first, median, tail and last observations, or null when no result was valid
         */
        public static Latency of(List<Long> millis) {
            if (millis.isEmpty()) {
                return null;
            }
            var sorted = millis.stream().sorted().toList();
            return new Latency(sorted.getFirst(), percentile(sorted, 50), percentile(sorted, 95), percentile(sorted, 99), sorted.getLast());
        }

        private static long percentile(List<Long> sorted, int percent) {
            return sorted.get(Math.ceilDiv(sorted.size() * percent, 100) - 1);
        }
    }
}
