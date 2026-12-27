package de.tum.cit.aet.service;

import de.tum.cit.aet.domain.QuizProfile;
import de.tum.cit.aet.domain.QuizProfile.Phase;
import de.tum.cit.aet.domain.QuizProfile.Sample;
import de.tum.cit.aet.prometheus.QueryResponse;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;

/** Convert original scrape times and counters. A one-second range-query step would repeat old gauges between scrapes. */
final class QuizResourceSamples {

    private QuizResourceSamples() {}

    static QuizProfile collect(List<Phase> phases, QueryResponse.Result[] series) {
        Map<String, Map<String, TreeMap<Long, Counters>>> nodes = new TreeMap<>();
        for (var metric : series) {
            var labels = metric.getMetric();
            var node = labels.get("node");
            if (node == null || node.isBlank()) {
                continue;
            }
            var source = nodes.computeIfAbsent(node, key -> new HashMap<>()).computeIfAbsent(labels.get("job"), key -> new TreeMap<>());
            for (var value : metric.getValues()) {
                long time = Math.round(((Number) value[0]).doubleValue() * 1000);
                double number = Double.parseDouble(value[1].toString());
                if (Double.isFinite(number) && number >= 0) {
                    source.computeIfAbsent(time, key -> new Counters()).add(labels, number);
                }
            }
        }

        long start = phases.getFirst().startMs();
        long end = phases.getLast().endMs();
        Map<String, List<Sample>> data = new TreeMap<>();
        boolean partial = false;
        for (var node : nodes.entrySet()) {
            List<Sample> samples = new ArrayList<>();
            for (var source : node.getValue().values()) {
                long previousTime = 0;
                Counters previous = null;
                for (var entry : source.entrySet()) {
                    long time = entry.getKey();
                    if (time > end) {
                        break;
                    }
                    if (time >= start) {
                        long interval = time - previousTime;
                        if (interval >= 500 && interval <= 1500) {
                            samples.add(entry.getValue().sample(time, previous));
                        } else {
                            partial = true;
                        }
                    }
                    previousTime = time;
                    previous = entry.getValue();
                }
                partial |= previousTime < end - 1500 || source.firstKey() > start;
            }
            if (!samples.isEmpty()) {
                samples.sort(Comparator.comparingLong(Sample::timeMs));
                data.put(node.getKey(), samples);
            }
        }
        String notice = null;
        if (data.isEmpty()) {
            notice = "No one-second samples. Check the quiz scrape jobs and server label.";
        } else if (partial || data.size() != nodes.size()) {
            notice = "Some samples are missing or too far apart. Gaps are excluded.";
        }
        return new QuizProfile(phases, data, notice);
    }

    private static final class Counters {

        private final Map<String, Double> metrics = new HashMap<>();

        void add(Map<String, String> labels, double value) {
            String name = labels.get("__name__");
            if (name.startsWith("jvm_memory_") && !"heap".equals(labels.get("area"))) {
                return;
            }
            if (name.equals("node_cpu_seconds_total")) {
                String mode = labels.get("mode");
                if (mode.equals("guest") || mode.equals("guest_nice")) {
                    return;
                }
                if (!mode.equals("idle") && !mode.equals("iowait") && !mode.equals("steal")) {
                    metrics.merge("busy", value, Double::sum);
                }
            }
            metrics.merge(name, value, Double::sum);
        }

        private Double delta(String key, Counters previous) {
            Double now = metrics.get(key);
            Double before = previous.metrics.get(key);
            return now == null || before == null || now < before ? null : now - before;
        }

        private Long bytes(String key) {
            return metrics.containsKey(key) ? metrics.get(key).longValue() : null;
        }

        private Integer connections(String gauge) {
            Double value = metrics.get("hikaricp_connections_" + gauge);
            return value == null ? null : value.intValue();
        }

        Sample sample(long time, Counters previous) {
            Double total = delta("node_cpu_seconds_total", previous);
            Double busy = delta("busy", previous);
            Long ram = bytes("node_memory_MemTotal_bytes");
            Long available = bytes("node_memory_MemAvailable_bytes");
            Double pauses = delta("jvm_gc_pause_seconds_count", previous);
            Double seconds = delta("jvm_gc_pause_seconds_sum", previous);
            return new Sample(
                time,
                total != null && total > 0 && busy != null && busy <= total ? (100 * busy) / total : null,
                ram != null && available != null ? ram - available : null,
                bytes("jvm_memory_used_bytes"),
                bytes("jvm_memory_max_bytes"),
                pauses == null ? null : pauses.longValue(),
                seconds == null ? null : 1000 * seconds,
                connections("active"),
                connections("max"),
                connections("pending")
            );
        }
    }
}
