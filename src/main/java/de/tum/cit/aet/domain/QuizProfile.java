package de.tum.cit.aet.domain;

import com.fasterxml.jackson.annotation.JsonInclude;
import java.util.List;
import java.util.Map;

/** Wall-clock markers align the monotonic quiz clock with independent Prometheus scrapes. All times are in milliseconds. */
public record QuizProfile(List<Phase> phases, Map<String, List<Sample>> nodes, String notice) {
    public record Phase(String name, long startMs, long endMs, LiveQuizResult.Latency requests) {}

    /** Host and JVM scrapes can have different timestamps. An absent measurement is never a zero. */
    @JsonInclude(JsonInclude.Include.NON_NULL)
    public record Sample(
        long timeMs,
        Double cpuPercent,
        Long memoryBytes,
        Long heapBytes,
        Long heapMaxBytes,
        Long gcCount,
        Double gcPauseMs,
        Integer active,
        Integer maxConnections,
        Integer pending
    ) {}
}
