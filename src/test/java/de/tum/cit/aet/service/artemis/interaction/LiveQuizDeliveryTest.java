package de.tum.cit.aet.service.artemis.interaction;

import static org.junit.jupiter.api.Assertions.*;

import de.tum.cit.aet.domain.LiveQuizResult;
import de.tum.cit.aet.service.artemis.interaction.LiveQuizProtocol.*;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.TimeUnit;
import java.util.stream.IntStream;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import tools.jackson.databind.json.JsonMapper;

class LiveQuizDeliveryTest {

    private final JsonMapper mapper = JsonMapper.builder().build();

    private LiveQuizDelivery student() {
        var question = new Question(10, List.of(new Option(11, true), new Option(12, false)));
        var attempt = LiveQuizProtocol.answer(new Quiz(1, List.of(question)), 3, 1);
        var delivery = new LiveQuizDelivery(1, 2, attempt);
        delivery.started = true;
        delivery.connectedAtDeadline = true;
        delivery.submitted = true;
        return delivery;
    }

    private static final String VALID = """
    {"id":2,"exercise":{"id":1,"quizEnded":true},"submissions":[
      {"id":3,"submitted":true,"submittedAnswers":[{"id":4}],"results":[{"id":5,"rated":true,"score":100.0}]}]}
    """;

    @Test
    void matchesTheStudentsOwnRatedResultAndOnlyTimesTheFirstCopy() {
        var delivery = student();
        delivery.receive(mapper, "{\"id\":2,\"submissions\":[{\"id\":3}]}".getBytes());
        assertFalse(delivery.receipt.isDone());
        delivery.receive(mapper, VALID.getBytes());
        long first = delivery.receipt.join();
        long zero = first - TimeUnit.MILLISECONDS.toNanos(5500);
        var result = LiveQuizDelivery.summarize(7, 1, List.of(delivery), zero, 5000, 3);
        assertTrue(result.complete());
        assertEquals(5500, result.fromCountdown().p50());
        assertEquals(500, result.fromDueDate().p99());
        assertEquals(1, result.withinTenSeconds());
        assertEquals(result, mapper.readValue(mapper.writeValueAsBytes(result), LiveQuizResult.class));

        delivery.receive(mapper, VALID.getBytes());
        var duplicate = LiveQuizDelivery.summarize(7, 1, List.of(delivery), zero, 5000, 3);
        assertFalse(duplicate.complete());
        assertEquals(first, delivery.receipt.join());
        assertEquals(1, duplicate.valid());
        assertEquals(1, duplicate.duplicates());
    }

    @ParameterizedTest
    @ValueSource(
        strings = { "\"id\":1", "\"id\":2", "\"id\":3", "\"rated\":true", "\"submitted\":true", "\"quizEnded\":true", "\"score\":100.0" }
    )
    void rejectsWrongExerciseStudentSubmissionOrGrade(String part) {
        var delivery = student();
        delivery.receive(
            mapper,
            VALID.replace(part, part.substring(0, part.indexOf(':') + 1) + (part.endsWith("true") ? "false" : "9")).getBytes()
        );
        var result = LiveQuizDelivery.summarize(7, 1, List.of(delivery), 0, 5000, 2);
        assertFalse(result.complete());
        assertEquals(1, result.incorrect());
        assertEquals(1, result.received());
        assertEquals(0, result.valid());
        assertNull(result.fromCountdown());
        assertNull(result.fromDueDate());
    }

    @Test
    void reportsCoverageSeparatelyFromTimingsWhenAStudentDropsOrSubmitsLate() {
        var submitted = student();
        submitted.restored = true;
        submitted.receipt.complete(TimeUnit.MILLISECONDS.toNanos(10001));
        var dropped = student();
        dropped.connectedAtDeadline = false;
        dropped.disconnected = true;
        var late = student();
        late.submitted = false;
        late.receipt.complete(TimeUnit.MILLISECONDS.toNanos(6000));
        var result = LiveQuizDelivery.summarize(7, 1, List.of(submitted, dropped, late), 0, 5000, 3);
        assertFalse(result.complete());
        assertEquals(3, result.expected());
        assertEquals(2, result.submitted());
        assertEquals(2, result.connectedAtDeadline());
        assertEquals(1, result.restoredBeforeStart());
        assertEquals(1, result.disconnected());
        assertEquals(2, result.received());
        assertEquals(1, result.valid());
        assertEquals(0, result.withinTenSeconds());
        assertEquals(10001, result.fromCountdown().first());
        assertEquals(5001, result.fromDueDate().last());
    }

    @Test
    void reportsNearestRankPercentilesForAnUnorderedCohort() {
        var times = IntStream.rangeClosed(1, 1000)
            .mapToLong(i -> 1001L - i)
            .boxed()
            .toList();
        assertEquals(new LiveQuizResult.Latency(1, 500, 950, 990, 1000), LiveQuizResult.Latency.of(times));
    }

    @Test
    void reproducibleAnswersIncludeBothCorrectAndIncorrectChoices() {
        var questions = new ArrayList<Question>();
        for (int i = 0; i < 5; i++) {
            questions.add(new Question(i + 1, List.of(new Option(2 * i + 1, true), new Option(2 * i + 2, false))));
        }
        var quiz = new Quiz(1, questions);
        int total = 0;
        for (int student = 1; student <= 1000; student++) {
            var attempt = LiveQuizProtocol.answer(quiz, student, student);
            assertEquals(attempt, LiveQuizProtocol.answer(quiz, student, student));
            assertEquals(5, attempt.submission().submittedAnswers().size());
            long correct = attempt
                .submission()
                .submittedAnswers()
                .stream()
                .filter(a -> a.selectedOptions().getFirst().id() % 2 == 1)
                .count();
            assertEquals(correct, attempt.points());
            total += attempt.points();
        }
        assertTrue(total > 3400 && total < 3600);
    }
}
