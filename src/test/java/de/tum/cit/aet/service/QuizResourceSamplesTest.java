package de.tum.cit.aet.service;

import static org.junit.jupiter.api.Assertions.*;

import de.tum.cit.aet.domain.LiveQuizResult;
import de.tum.cit.aet.domain.QuizProfile;
import de.tum.cit.aet.prometheus.QueryResponse.Result;
import de.tum.cit.aet.util.ArtemisServer;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;
import org.springframework.test.util.ReflectionTestUtils;
import tools.jackson.databind.json.JsonMapper;

class QuizResourceSamplesTest {

    private static final List<QuizProfile.Phase> PHASES = List.of(new QuizProfile.Phase("Login", 10500, 11500, null));

    private Result metric(String name, String node, double before, double now, String... extra) {
        Map<String, String> labels = new HashMap<>();
        labels.put("__name__", name);
        labels.put("node", node);
        labels.put("job", name.startsWith("node_") ? "artemis-quiz-host" : "artemis-quiz-jvm");
        for (int i = 0; i < extra.length; i += 2) {
            labels.put(extra[i], extra[i + 1]);
        }
        Result result = new Result();
        result.setMetric(labels);
        result.setValues(new Object[][] {
            { 10, Double.toString(before) },
            { 11.125, Double.toString(now) },
        });
        return result;
    }

    @Test
    void calculatesCpuFromBusyTimeAcrossCoresAndKeepsHostRamSeparate() {
        var series = new Result[] {
            metric("node_cpu_seconds_total", "core", 5, 6, "mode", "user", "cpu", "0"),
            metric("node_cpu_seconds_total", "core", 2, 2.5, "mode", "idle", "cpu", "1"),
            metric("node_cpu_seconds_total", "core", 1, 1.5, "mode", "iowait", "cpu", "1"),
            metric("node_memory_MemTotal_bytes", "core", 4096, 4096),
            metric("node_memory_MemAvailable_bytes", "core", 100, 1024),
            metric("node_memory_MemTotal_bytes", "db", 2048, 2048),
            metric("node_memory_MemAvailable_bytes", "db", 100, 1024),
        };
        var profile = QuizResourceSamples.collect(PHASES, series);
        assertNull(profile.notice());
        var core = profile.nodes().get("core").getFirst();
        assertEquals(11125, core.timeMs());
        assertEquals(50, core.cpuPercent());
        assertEquals(3072, core.memoryBytes());
        assertNull(core.heapBytes());
        assertEquals(1024, profile.nodes().get("db").getFirst().memoryBytes());
    }

    @Test
    void sumsHeapAndGcCausesAndPreservesPoolGauges() {
        var series = new Result[] {
            metric("jvm_memory_used_bytes", "a", 0, 100, "area", "heap"),
            metric("jvm_memory_used_bytes", "a", 0, 190, "area", "heap"),
            metric("jvm_memory_used_bytes", "a", 0, 500, "area", "nonheap"),
            metric("jvm_memory_max_bytes", "a", -1, -1, "area", "heap"),
            metric("jvm_memory_max_bytes", "a", 900, 900, "area", "heap"),
            metric("jvm_gc_pause_seconds_sum", "a", 3, 3.025),
            metric("jvm_gc_pause_seconds_sum", "a", 1, 1.005),
            metric("jvm_gc_pause_seconds_count", "a", 4, 6),
            metric("hikaricp_connections_active", "a", 0, 3),
            metric("hikaricp_connections_max", "a", 10, 10),
            metric("hikaricp_connections_pending", "a", 0, 0),
        };
        var sample = QuizResourceSamples.collect(PHASES, series).nodes().get("a").getFirst();
        assertEquals(290, sample.heapBytes());
        assertEquals(900, sample.heapMaxBytes());
        assertEquals(2, sample.gcCount());
        assertEquals(30, sample.gcPauseMs(), 0.0001);
        assertEquals(3, sample.active());
        assertEquals(10, sample.maxConnections());
        assertEquals(0, sample.pending());
        assertNull(sample.cpuPercent());
    }

    @Test
    void excludesCoarseSamplesAndDoesNotInventValuesAcrossCounterResets() {
        var coarse = metric("jvm_gc_pause_seconds_count", "a", 5, 6);
        coarse.setValues(new Object[][] {
            { 10, "2" },
            { 25, "100" },
        });
        var phases = List.of(new QuizProfile.Phase("Join", 10500, 26000, null));
        var profile = QuizResourceSamples.collect(phases, new Result[] { coarse });
        assertTrue(profile.nodes().isEmpty());
        assertNotNull(profile.notice());
        var reset = metric("jvm_gc_pause_seconds_sum", "a", 9, 0);
        var partial = QuizResourceSamples.collect(phases, new Result[] { reset, metric("hikaricp_connections_active", "a", 0, 1) });
        assertNull(partial.nodes().get("a").getFirst().gcPauseMs());
        assertNotNull(partial.notice());
    }

    @Test
    void unavailableMonitoringDoesNotDiscardTheQuizPhases() {
        var service = new PrometheusService(null);
        ReflectionTestUtils.setField(service, "quizServers", List.of("LOCAL"));
        var disabled = service.quizProfile(ArtemisServer.STAGING, PHASES);
        assertEquals(PHASES, disabled.phases());
        assertTrue(disabled.nodes().isEmpty());
        ReflectionTestUtils.setField(service, "baseUrl", "http://127.0.0.1:0");
        var unavailable = service.quizProfile(ArtemisServer.LOCAL, PHASES);
        assertEquals(PHASES, unavailable.phases());
        assertTrue(unavailable.nodes().isEmpty());
        assertNotNull(unavailable.notice());
    }

    @Test
    void legacyResultsStillDeserializeAndProfilesRoundTrip() {
        var mapper = JsonMapper.builder().build();
        var older = mapper.readValue(
            """
            {"courseId":123,"quizId":456,"expected":1,"joined":1,"started":1,"submitted":1,"restoredBeforeStart":0,
            "connectedAtDeadline":1,"received":1,"valid":1,"duplicates":0,"incorrect":0,"disconnected":0,"withinTenSeconds":1,
            "graceMs":5000,"clockRoundTripMs":1,"fromCountdown":{"first":5200,"p50":5200,"p95":5200,"p99":5200,"last":5200},
            "fromDueDate":{"first":200,"p50":200,"p95":200,"p99":200,"last":200}}
            """,
            LiveQuizResult.class
        );
        assertNull(older.profile());
        var withProfile = older.withProfile(
            QuizResourceSamples.collect(PHASES, new Result[] { metric("hikaricp_connections_active", "a", 0, 1) })
        );
        assertEquals(withProfile, mapper.readValue(mapper.writeValueAsBytes(withProfile), LiveQuizResult.class));
        assertEquals(older, withProfile.withProfile(null));
    }
}
