package de.tum.cit.aet.service.artemis.interaction;

import de.tum.cit.aet.domain.LiveQuizResult;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import tools.jackson.databind.json.JsonMapper;

/** One instance per private subscription. A second frame never replaces the first observation. */
final class LiveQuizDelivery {

    private final long quizId;
    private final long participationId;
    final LiveQuizProtocol.Attempt attempt;
    final CompletableFuture<Long> receipt = new CompletableFuture<>();
    final AtomicInteger duplicates = new AtomicInteger();
    final AtomicInteger incorrect = new AtomicInteger();
    volatile boolean started;
    boolean restored;
    boolean submitted;
    boolean connectedAtDeadline;
    boolean disconnected;

    LiveQuizDelivery(long quizId, long participationId, LiveQuizProtocol.Attempt attempt) {
        this.quizId = quizId;
        this.participationId = participationId;
        this.attempt = attempt;
    }

    void receive(JsonMapper mapper, byte[] payload) {
        long arrival = System.nanoTime();
        try {
            var message = mapper.readValue(payload, LiveQuizProtocol.Participation.class);
            // The participation channel also carries updates without a result while the quiz is open.
            if (
                message.submissions() == null ||
                message
                    .submissions()
                    .stream()
                    .noneMatch(s -> s.results() != null && !s.results().isEmpty())
            ) {
                return;
            }
            if (!attempt.matches(message, quizId, participationId)) {
                incorrect.incrementAndGet();
                return;
            }
            if (!receipt.complete(arrival)) {
                duplicates.incrementAndGet();
            }
        } catch (RuntimeException ex) {
            incorrect.incrementAndGet();
        }
    }

    static LiveQuizResult summarize(
        long courseId,
        long quizId,
        List<LiveQuizDelivery> deliveries,
        long countdownNanos,
        long graceMs,
        long roundTripMs
    ) {
        int restored = 0,
            joined = 0,
            started = 0,
            submitted = 0,
            connected = 0,
            received = 0,
            disconnected = 0,
            duplicates = 0,
            incorrect = 0;
        List<Long> samples = new ArrayList<>();
        for (var delivery : deliveries) {
            if (delivery == null) {
                continue;
            }
            joined++;
            if (delivery.restored) {
                restored++;
            }
            if (delivery.started) {
                started++;
            }
            if (delivery.submitted) {
                submitted++;
            }
            if (delivery.connectedAtDeadline) {
                connected++;
            }
            if (delivery.disconnected) {
                disconnected++;
            }
            duplicates += delivery.duplicates.get();
            incorrect += delivery.incorrect.get();
            Long nanos = delivery.receipt.getNow(null);
            if (nanos != null || delivery.incorrect.get() > 0) {
                received++;
            }
            if (nanos != null && nanos >= countdownNanos && delivery.submitted) {
                samples.add(TimeUnit.NANOSECONDS.toMillis(nanos - countdownNanos));
            }
        }
        var afterDueDate = samples
            .stream()
            .map(millis -> millis - graceMs)
            .toList();
        return new LiveQuizResult(
            courseId,
            quizId,
            deliveries.size(),
            joined,
            started,
            submitted,
            restored,
            connected,
            received,
            samples.size(),
            duplicates,
            incorrect,
            disconnected,
            (int) samples
                .stream()
                .filter(ms -> ms <= 10_000)
                .count(),
            graceMs,
            roundTripMs,
            LiveQuizResult.Latency.of(samples),
            LiveQuizResult.Latency.of(afterDueDate),
            null
        );
    }
}
