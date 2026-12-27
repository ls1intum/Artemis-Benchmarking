package de.tum.cit.aet.service.artemis.interaction;

import de.tum.cit.aet.domain.LiveQuizResult;
import de.tum.cit.aet.domain.RequestStat;
import de.tum.cit.aet.domain.RequestType;
import de.tum.cit.aet.domain.SimulationRun;
import de.tum.cit.aet.service.PrometheusService;
import de.tum.cit.aet.service.artemis.interaction.LiveQuizProtocol.*;
import de.tum.cit.aet.service.simulation.SimulationFailedException;
import de.tum.cit.aet.util.SimulationConcurrency;
import java.time.Duration;
import java.time.Instant;
import java.time.ZonedDateTime;
import java.util.Arrays;
import java.util.List;
import java.util.Objects;
import java.util.concurrent.*;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.function.Consumer;
import org.springframework.http.MediaType;
import org.springframework.web.reactive.function.BodyInserters;
import tools.jackson.databind.json.JsonMapper;

/** One synchronized quiz. Keep every student's own STOMP session open across the grading boundary. */
public final class LiveQuizSimulation {

    private static final Duration REQUEST_TIMEOUT = Duration.ofSeconds(30);
    private final JsonMapper mapper;
    private final PrometheusService prometheusService;
    private final SimulatedArtemisStudent[] students;
    private final SimulatedArtemisWebsocket[] sockets;
    private final LiveQuizDelivery[] deliveries;
    private final Consumer<String> progress;
    private final int concurrency;
    private final ConcurrentLinkedQueue<RequestStat> stats = new ConcurrentLinkedQueue<>();

    public LiveQuizSimulation(
        JsonMapper mapper,
        PrometheusService prometheusService,
        SimulatedArtemisStudent[] students,
        int maxConcurrency,
        Consumer<String> progress
    ) {
        this.mapper = mapper;
        this.prometheusService = prometheusService;
        this.students = students;
        this.progress = progress;
        concurrency = SimulationConcurrency.concurrencyFor(students.length, maxConcurrency);
        sockets = new SimulatedArtemisWebsocket[students.length];
        deliveries = new LiveQuizDelivery[students.length];
    }

    public record Outcome(LiveQuizResult result, List<RequestStat> requests) {}

    /**
     * Exercise one live quiz and wait for private results from the registered cohort.
     *
     * @param run the queued run with its quiz settings
     * @param admin authenticated course administrator
     * @param courseId the fresh course for this run
     * @return the aggregate delivery report and the underlying request statistics
     * @throws InterruptedException if the operator aborts the run
     */
    public Outcome run(SimulationRun run, SimulatedArtemisAdmin admin, long courseId) throws InterruptedException {
        var settings = run.getSimulation();
        int seconds = settings.getQuizDurationSeconds();
        var quiz = admin.webClient
            .post()
            .uri("api/quiz/courses/{id}/quiz-exercises", courseId)
            .contentType(MediaType.MULTIPART_FORM_DATA)
            .body(
                BodyInserters.fromMultipartData("exercise", LiveQuizProtocol.create(run.getId(), settings.getQuizQuestionCount(), seconds))
            )
            .retrieve()
            .bodyToMono(Quiz.class)
            .block(REQUEST_TIMEOUT);
        if (quiz == null || quiz.quizQuestions().size() != settings.getQuizQuestionCount()) {
            throw new SimulationFailedException("Unexpected quiz configuration");
        }
        LiveQuizResult result;
        QuizTimeline timeline;
        try {
            progress.accept("Signing in students for quiz " + quiz.id());
            timeline = new QuizTimeline();
            phase("login", 12, index -> {
                var student = students[index];
                stats.addAll(student.login(false));
                if (!student.authenticated) {
                    throw new SimulationFailedException("Student login failed");
                }
            });
            timeline.finish("Login", RequestType.AUTHENTICATION, stats);
            progress.accept("Joining the quiz and subscribing to private results");
            phase("join", 18, index -> join(index, quiz));
            timeline.finish("Join", RequestType.QUIZ_JOIN, stats);
            phase("connect", 16, index -> connect(index, courseId, quiz.id()));
            timeline.finish("WebSocket", RequestType.WEBSOCKET, stats);
            // The simple broker has no subscription receipts. Let both subscriptions settle before starting.
            Thread.sleep(2500);
            if (Arrays.stream(sockets).anyMatch(socket -> !socket.isConnected())) {
                phase("restore", 10, index -> {
                    if (!sockets[index].isConnected()) {
                        deliveries[index].restored = true;
                        connect(index, courseId, quiz.id());
                    }
                });
                Thread.sleep(2500);
            }
            if (Arrays.stream(sockets).anyMatch(socket -> !socket.isConnected())) {
                throw new SimulationFailedException("Some students are offline before quiz start");
            }

            var clock = synchronizeClock(admin);
            var dates = admin.webClient
                .put()
                .uri("api/quiz/quiz-exercises/{id}/start-now", quiz.id())
                .retrieve()
                .bodyToMono(Dates.class)
                .block(REQUEST_TIMEOUT);
            var end = dates.startDate().plusSeconds(seconds);
            long countdown = clock.toNanos(end);
            long graceMs = Duration.between(end, dates.dueDate()).toMillis();
            progress.accept("Quiz started. Submitting answers before " + end);
            Thread.sleep(2300);
            timeline.finish("Start and settle", System.nanoTime());
            try {
                submit(quiz.id(), seconds, countdown);
            } catch (SimulationFailedException failed) {
                // Keep measuring successful submissions. Missing acknowledgements make the run fail.
                progress.accept(failed.getMessage());
            }
            timeline.finish("Submissions", RequestType.QUIZ_SUBMIT, stats);
            timeline.finish("Remaining countdown", countdown);
            timeline.finish("Grace period", clock.toNanos(dates.dueDate()));
            progress.accept("Waiting for natural expiry and private WebSocket results");
            TimeUnit.NANOSECONDS.sleep(countdown - System.nanoTime());
            for (int i = 0; i < students.length; i++) {
                deliveries[i].connectedAtDeadline = sockets[i].isConnected();
            }
            collect(clock.toNanos(dates.dueDate().plusSeconds(180)));
            result = LiveQuizDelivery.summarize(
                courseId,
                quiz.id(),
                Arrays.asList(deliveries),
                countdown,
                graceMs,
                TimeUnit.NANOSECONDS.toMillis(clock.roundTrip())
            );
            timeline.delivery(result, countdown, System.nanoTime());
        } finally {
            Arrays.stream(sockets).filter(Objects::nonNull).forEach(SimulatedArtemisWebsocket::disconnect);
        }
        var profile = prometheusService.quizProfile(settings.getServer(), timeline.phases());
        return new Outcome(result.withProfile(profile), List.copyOf(stats));
    }

    private void join(int index, Quiz quiz) {
        long start = System.nanoTime();
        var participation = students[index].webClient
            .post()
            .uri("api/quiz/quiz-exercises/{id}/start-participation", quiz.id())
            .retrieve()
            .bodyToMono(Participation.class)
            .block(REQUEST_TIMEOUT);
        recordRequest(start, RequestType.QUIZ_JOIN);
        if (
            participation == null ||
            participation.exercise().id() != quiz.id() ||
            participation.id() <= 0 ||
            participation.submissions().size() != 1 ||
            participation.submissions().getFirst().id() <= 0
        ) {
            throw new SimulationFailedException("Missing quiz participation or submission");
        }
        var attempt = LiveQuizProtocol.answer(quiz, participation.submissions().getFirst().id(), index + 1);
        deliveries[index] = new LiveQuizDelivery(quiz.id(), participation.id(), attempt);
    }

    private void connect(int index, long courseId, long quizId) throws Exception {
        var student = students[index];
        var delivery = deliveries[index];
        var socket = new SimulatedArtemisWebsocket(student.artemisUrl, student.authToken.jwtToken());
        sockets[index] = socket;
        long start = System.nanoTime();
        if (!socket.connect()) {
            throw new SimulationFailedException("WebSocket connection failed");
        }
        recordRequest(start, RequestType.WEBSOCKET);
        socket.subscribe("/topic/courses/" + courseId + "/quizExercises", bytes -> {
            var message = mapper.readValue(bytes, Started.class);
            if (message.id() == quizId && message.quizStarted()) {
                delivery.started = true;
            }
        });
        socket.subscribe("/user/topic/exercise/" + quizId + "/participation", bytes -> delivery.receive(mapper, bytes));
    }

    private void submit(long quizId, int seconds, long countdown) throws InterruptedException {
        long start = System.nanoTime();
        long window = TimeUnit.MILLISECONDS.toNanos(Math.min(19000, seconds * 470L));
        var slot = new AtomicInteger();
        phase("submit", 16, index -> {
            TimeUnit.NANOSECONDS.sleep(start + (window * slot.getAndIncrement()) / students.length - System.nanoTime());
            var delivery = deliveries[index];
            long sent = System.nanoTime();
            if (sent >= countdown) {
                return;
            }
            var saved = students[index].webClient
                .post()
                .uri("api/quiz/exercises/{id}/submissions/live?submit=true", quizId)
                .bodyValue(delivery.attempt.submission())
                .retrieve()
                .bodyToMono(Submitted.class)
                .block(REQUEST_TIMEOUT);
            delivery.submitted = System.nanoTime() <= countdown && delivery.attempt.accepted(saved);
            recordRequest(sent, RequestType.QUIZ_SUBMIT);
        });
    }

    private void collect(long deadline) throws InterruptedException {
        var pending = CompletableFuture.allOf(
            Arrays.stream(deliveries)
                .filter(delivery -> delivery.submitted && delivery.connectedAtDeadline)
                .map(delivery -> delivery.receipt)
                .toArray(CompletableFuture[]::new)
        );
        try {
            pending.get(deadline - System.nanoTime(), TimeUnit.NANOSECONDS);
        } catch (TimeoutException ignored) {
            progress.accept("Result delivery timed out. Saving incomplete measurements.");
        } catch (ExecutionException ex) {
            throw new SimulationFailedException("Could not collect results", ex);
        }
        Thread.sleep(850); // Observe immediate duplicates after the last result.
        for (int i = 0; i < students.length; i++) {
            deliveries[i].disconnected = !sockets[i].isConnected();
        }
    }

    private void recordRequest(long start, RequestType type) {
        stats.add(new RequestStat(ZonedDateTime.now(), System.nanoTime() - start, type));
    }

    @FunctionalInterface
    private interface StudentAction {
        void run(int index) throws Exception;
    }

    private void phase(String name, int limit, StudentAction action) throws InterruptedException {
        var failures = new ConcurrentLinkedQueue<Exception>();
        SimulationConcurrency.forEachIndex(Math.min(concurrency, limit), students.length, index -> {
            try {
                action.run(index);
            } catch (Exception ex) {
                failures.add(ex);
            }
        });
        if (Thread.interrupted()) {
            throw new InterruptedException();
        }
        if (!failures.isEmpty()) {
            String message =
                failures.size() + " students failed during " + name + " (" + failures.element().getClass().getSimpleName() + ")";
            throw new SimulationFailedException(message, failures.element());
        }
    }

    private record ClockSample(Instant serverTime, long midpoint, long roundTrip) {
        long toNanos(Instant date) {
            return midpoint + Duration.between(serverTime, date).toNanos();
        }
    }

    // Use the shortest round trip to minimize network uncertainty. Elapsed times stay on the monotonic clock.
    private ClockSample synchronizeClock(SimulatedArtemisAdmin admin) {
        ClockSample best = null;
        for (int i = 0; i < 3; i++) {
            long start = System.nanoTime();
            var value = admin.webClient.get().uri("api/public/time").retrieve().bodyToMono(String.class).block(REQUEST_TIMEOUT);
            long elapsed = System.nanoTime() - start;
            if (best == null || elapsed < best.roundTrip()) {
                best = new ClockSample(Instant.parse(value.trim()), start + elapsed / 2, elapsed);
            }
        }
        return best;
    }
}
