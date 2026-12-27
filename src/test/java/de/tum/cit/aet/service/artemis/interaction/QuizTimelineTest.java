package de.tum.cit.aet.service.artemis.interaction;

import static org.junit.jupiter.api.Assertions.*;

import de.tum.cit.aet.domain.LiveQuizResult;
import de.tum.cit.aet.domain.RequestStat;
import de.tum.cit.aet.domain.RequestType;
import java.time.ZonedDateTime;
import java.util.List;
import java.util.concurrent.TimeUnit;
import org.junit.jupiter.api.Test;

class QuizTimelineTest {

    @Test
    void preservesGraceAndOverlappingGradingAndDeliveryBoundaries() {
        var timeline = new QuizTimeline();
        long zero = System.nanoTime() + TimeUnit.SECONDS.toNanos(10);
        timeline.finish("Countdown", zero);
        timeline.finish("Grace", zero + TimeUnit.SECONDS.toNanos(5));
        var latencies = new LiveQuizResult.Latency(5191, 5976, 6688, 6752, 6754);
        var result = new LiveQuizResult(15, 39, 1000, 1000, 1000, 1000, 0, 1000, 1000, 1000, 0, 0, 0, 1000, 5000, 1, latencies, null, null);
        timeline.delivery(result, zero, zero + TimeUnit.MILLISECONDS.toNanos(7604));
        var phases = timeline.phases();
        assertEquals(5, phases.size());
        assertEquals(5000, phases.get(1).endMs() - phases.get(1).startMs());
        assertEquals(191, phases.get(2).endMs() - phases.get(2).startMs());
        assertEquals(1563, phases.get(3).endMs() - phases.get(3).startMs());
        assertEquals(850, phases.get(4).endMs() - phases.get(4).startMs());
        for (int i = 1; i < phases.size(); i++) {
            assertEquals(phases.get(i - 1).endMs(), phases.get(i).startMs());
        }
    }

    @Test
    void calculatesRequestTimingsForTheSelectedPhaseOnly() {
        var timeline = new QuizTimeline();
        var now = ZonedDateTime.now();
        var requests = List.of(
            new RequestStat(now, 198000000L, RequestType.AUTHENTICATION),
            new RequestStat(now, 62000000L, RequestType.QUIZ_JOIN)
        );
        timeline.finish("Join", RequestType.QUIZ_JOIN, requests);
        assertEquals(62, timeline.phases().getFirst().requests().p50());
    }
}
