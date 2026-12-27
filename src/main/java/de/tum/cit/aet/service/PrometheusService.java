package de.tum.cit.aet.service;

import de.tum.cit.aet.domain.QuizProfile;
import de.tum.cit.aet.domain.SimulationRun;
import de.tum.cit.aet.prometheus.Metric;
import de.tum.cit.aet.prometheus.MetricValue;
import de.tum.cit.aet.prometheus.QueryResponse;
import de.tum.cit.aet.service.artemis.ArtemisConfiguration;
import de.tum.cit.aet.util.ArtemisServer;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneId;
import java.time.ZonedDateTime;
import java.util.Arrays;
import java.util.LinkedList;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.http.client.reactive.ReactorClientHttpConnector;
import org.springframework.stereotype.Service;
import org.springframework.web.reactive.function.client.WebClient;

@Service
public class PrometheusService {

    private final Logger log = LoggerFactory.getLogger(PrometheusService.class);

    @Value("${prometheus.api-url}")
    private String baseUrl;

    @Value("${prometheus.auth-token}")
    private String authToken;

    @Value("${prometheus.resolution}")
    private int resolution;

    @Value("${prometheus.quiz-servers:}")
    private List<String> quizServers;

    private WebClient webClient;
    private final ArtemisConfiguration artemisConfiguration;

    public PrometheusService(ArtemisConfiguration artemisConfiguration) {
        this.artemisConfiguration = artemisConfiguration;
    }

    /**
     * Get the CPU usage of the Artemis instance for the given run.
     * @param run The run to get the CPU usage for.
     * @return A list of CPU usage values. An empty list if no Prometheus instance is configured for Artemis.
     */
    public List<Metric> getCpuUsageArtemis(SimulationRun run) {
        log.debug("Getting Artemis CPU usage for {}", run);
        var instances = artemisConfiguration.getPrometheusInstancesArtemis(run.getSimulation().getServer());
        if (instances == null || instances.length == 0) {
            log.warn("No Prometheus instance configured for Artemis on {}", run.getSimulation().getServer());
            return List.of();
        }
        List<Metric> result = new LinkedList<>();
        for (String instance : instances) {
            result.add(new Metric(instance, getCpuUsage(run, instance)));
        }
        return result;
    }

    /**
     * Get the CPU usage of the VCS for the given run.
     * @param run The run to get the CPU usage for.
     * @return A list of CPU usage values. An empty list if no Prometheus instance is configured for the VCS.
     */
    public List<Metric> getCpuUsageVcs(SimulationRun run) {
        log.debug("Getting VCS CPU usage for {}", run);
        var instances = artemisConfiguration.getPrometheusInstancesVcs(run.getSimulation().getServer());
        if (instances == null || instances.length == 0) {
            log.warn("No Prometheus instance configured for VCS on {}", run.getSimulation().getServer());
            return List.of();
        }
        List<Metric> result = new LinkedList<>();
        for (String instance : instances) {
            result.add(new Metric(instance, getCpuUsage(run, instance)));
        }
        return result;
    }

    /**
     * Get the CPU usage of the CI system for the given run.
     * @param run The run to get the CPU usage for.
     * @return A list of CPU usage values. An empty list if no Prometheus instance is configured for the CI system.
     */
    public List<Metric> getCpuUsageCi(SimulationRun run) {
        log.debug("Getting CI CPU usage for {}", run);
        var instances = artemisConfiguration.getPrometheusInstancesCi(run.getSimulation().getServer());
        if (instances == null || instances.length == 0) {
            log.warn("No Prometheus instance configured for CI on {}", run.getSimulation().getServer());
            return List.of();
        }
        List<Metric> result = new LinkedList<>();
        for (String instance : instances) {
            result.add(new Metric(instance, getCpuUsage(run, instance)));
        }
        return result;
    }

    /**
     * Execute a Prometheus query. The query is executed for the given time range.
     * @param query The query to execute.
     * @param start The start of the time range.
     * @param end The end of the time range.
     * @return The response from Prometheus.
     */
    public QueryResponse executeQuery(String query, ZonedDateTime start, ZonedDateTime end) {
        log.debug("Querying Prometheus: {}", query);
        if (webClient == null) {
            setupWebclient();
        }
        return webClient
            .get()
            .uri(uriBuilder ->
                uriBuilder
                    .path("/api/v1/query_range")
                    .query("query={query}&start={start}&end={end}&step={resolution}")
                    .build(query, asPrometheusTimestamp(start), asPrometheusTimestamp(end), resolution)
            )
            .retrieve()
            .bodyToMono(QueryResponse.class)
            .block();
    }

    private List<MetricValue> getCpuUsage(SimulationRun run, String instance) {
        // Prometheus query to get the idle-percentage of the given instance`s CPUs.
        // We use the idle-percentage because it is the inverse of the CPU usage.
        // We take the average across all CPUs.
        // The percentage is calculated over the last minute.
        var query = "avg(rate(node_cpu_seconds_total{instance=\"" + instance + "\", mode=\"idle\"}[1m]))";

        // If the run is still running, we want to get the CPU usage until now.
        // If the run is finished, we want to get the CPU usage until the end of the run plus 30 minutes.
        ZonedDateTime end = nowUTC();
        if (
            run.getStatus() == SimulationRun.Status.FINISHED ||
            run.getStatus() == SimulationRun.Status.FAILED ||
            run.getStatus() == SimulationRun.Status.CANCELLED
        ) {
            if (run.getEndDateTime() != null) {
                end = run.getEndDateTime().withZoneSameInstant(ZoneId.of("UTC")).plusMinutes(30);
            } else {
                // Edge case where the run is over but the end date is not set.
                end = run.getStartDateTime().withZoneSameInstant(ZoneId.of("UTC")).plusMinutes(30);
            }
            // We don't want to get CPU usage in the future, that results in weird graphs.
            if (end.isAfter(nowUTC())) {
                end = nowUTC();
            }
        }
        var res = executeQuery(query, run.getStartDateTime().withZoneSameInstant(ZoneId.of("UTC")).minusMinutes(30), end);
        List<MetricValue> values = new LinkedList<>();
        Arrays.stream(res.getData().getResult()).forEach(r ->
            Arrays.stream(r.getValues()).forEach(v -> {
                // Prometheus returns a list of lists, where the first value is the timestamp and the second value is the cpu percentage in idle mode.
                // We invert the value to get the cpu usage.
                // The timestamp can be either a double or an int, depending on the given time range.
                try {
                    values.add(new MetricValue((double) v[0], 1.0 - Double.parseDouble((String) v[1])));
                } catch (ClassCastException e) {
                    values.add(new MetricValue((int) v[0], 1.0 - Double.parseDouble((String) v[1])));
                }
            })
        );
        return values;
    }

    /**
     * Fetch the dedicated one-second series once, after all timed quiz operations. Monitoring is optional.
     *
     * @param server target selected for this run
     * @param phases observed phase boundaries
     * @return the profile, including timings even when monitoring is unavailable
     */
    public QuizProfile quizProfile(ArtemisServer server, List<QuizProfile.Phase> phases) {
        if (!quizServers.contains(server.name())) {
            return new QuizProfile(phases, Map.of(), "Resource monitoring is not configured for this server.");
        }
        try {
            if (webClient == null) {
                setupWebclient();
            }
            long end = phases.getLast().endMs();
            long seconds = Math.ceilDiv(end - phases.getFirst().startMs(), 1000L) + 2;
            String query = """
            {job=~"artemis-quiz-host|artemis-quiz-jvm",server="%s",node!="",
             __name__=~"node_cpu_seconds_total|node_memory_Mem(Total|Available)_bytes|jvm_memory_(used|max)_bytes|jvm_gc_pause_seconds_(sum|count)|hikaricp_connections_(active|max|pending)"}[%ds]
            """.formatted(server.name(), seconds);
            var response = webClient
                .mutate()
                .codecs(codecs -> codecs.defaultCodecs().maxInMemorySize(16 * 1024 * 1024))
                .build()
                .get()
                .uri(builder ->
                    builder
                        .path("/api/v1/query")
                        .queryParam("query", "{q}")
                        .queryParam("time", "{t}")
                        .build(query, end / 1000.0)
                )
                .retrieve()
                .bodyToMono(QueryResponse.class)
                .block(Duration.ofSeconds(5));
            return QuizResourceSamples.collect(phases, response.getData().getResult());
        } catch (RuntimeException ex) {
            log.warn("Quiz metrics unavailable for {} ({})", server, ex.getClass().getSimpleName());
            return new QuizProfile(phases, Map.of(), "Prometheus metrics could not be loaded.");
        }
    }

    private String asPrometheusTimestamp(ZonedDateTime dateTime) {
        Instant instant = dateTime.toInstant();
        double timestamp = instant.getEpochSecond() + instant.getNano() / 1_000_000_000.0;
        return String.format(Locale.US, "%.3f", timestamp);
    }

    private ZonedDateTime nowUTC() {
        return ZonedDateTime.now(ZoneId.of("UTC"));
    }

    private void setupWebclient() {
        this.webClient = WebClient.builder()
            .clientConnector(new ReactorClientHttpConnector())
            .baseUrl(baseUrl)
            .defaultHeader(HttpHeaders.AUTHORIZATION, "Basic " + authToken)
            .defaultHeader(HttpHeaders.ACCEPT, MediaType.APPLICATION_JSON_VALUE)
            .defaultHeader(HttpHeaders.CONTENT_TYPE, MediaType.APPLICATION_JSON_VALUE)
            .build();
    }
}
