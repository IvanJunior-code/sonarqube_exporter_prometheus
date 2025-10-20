package co.etam.sonar.prometheus;

import io.prometheus.client.CollectorRegistry;
import io.prometheus.client.Gauge;
import io.prometheus.client.exporter.common.TextFormat;
import org.sonar.api.config.Configuration;
import org.sonar.api.measures.CoreMetrics;
import org.sonar.api.measures.Metric;
import org.sonar.api.resources.Qualifiers;
import org.sonar.api.server.ws.WebService;
import org.sonarqube.ws.Components;
import org.sonarqube.ws.Measures;
import org.sonarqube.ws.Measures.Measure;
import org.sonarqube.ws.client.WsClient;
import org.sonarqube.ws.client.WsClientFactories;
import org.sonarqube.ws.client.components.SearchRequest;
import org.sonarqube.ws.client.measures.ComponentRequest;
import org.sonarqube.ws.client.measures.MeasuresService;

// testes via API
// import org.sonarqube.ws.Issues;
// import java.net.HttpURLConnection;
// import java.net.URL;
// import java.io.BufferedReader;
// import java.io.InputStreamReader;
// import com.google.gson.JsonObject;
// import com.google.gson.JsonArray;
// import com.google.gson.JsonParser;

import java.io.OutputStream;
import java.io.OutputStreamWriter;
import java.util.*;
import java.util.stream.Collectors;

import static java.util.Objects.nonNull;

public class PrometheusWebService implements WebService {

    static final Set<Metric<?>> SUPPORTED_METRICS = new HashSet<>();
    static final String CONFIG_PREFIX = "prometheus.export.";
    private static final String METRIC_PREFIX = "sonarqube_";

    private final Configuration configuration;
    private final Map<String, Gauge> gauges = new HashMap<>();
    private final Set<Metric<?>> enabledMetrics = new HashSet<>();

    static {

        SUPPORTED_METRICS.add(CoreMetrics.BUGS);
        SUPPORTED_METRICS.add(CoreMetrics.VULNERABILITIES);
        SUPPORTED_METRICS.add(CoreMetrics.CODE_SMELLS);
        SUPPORTED_METRICS.add(CoreMetrics.COVERAGE);
        SUPPORTED_METRICS.add(CoreMetrics.TECHNICAL_DEBT);
        SUPPORTED_METRICS.add(CoreMetrics.COMPLEXITY);
        SUPPORTED_METRICS.add(CoreMetrics.LINES_TO_COVER);
        SUPPORTED_METRICS.add(CoreMetrics.VIOLATIONS);
        SUPPORTED_METRICS.add(CoreMetrics.ALERT_STATUS);
        SUPPORTED_METRICS.add(CoreMetrics.SECURITY_HOTSPOTS);
        SUPPORTED_METRICS.add(CoreMetrics.DUPLICATED_LINES);
        SUPPORTED_METRICS.add(CoreMetrics.NCLOC);
        SUPPORTED_METRICS.add(CoreMetrics.LINES);
        SUPPORTED_METRICS.add(CoreMetrics.BLOCKER_VIOLATIONS);
        SUPPORTED_METRICS.add(CoreMetrics.CRITICAL_VIOLATIONS);
        SUPPORTED_METRICS.add(CoreMetrics.MAJOR_VIOLATIONS);
        SUPPORTED_METRICS.add(CoreMetrics.MINOR_VIOLATIONS );
        
    }

    public PrometheusWebService(Configuration configuration) {

        this.configuration = configuration;
    }

    @Override
    public void define(Context context) {

        updateEnabledMetrics();
        updateEnabledGauges();

        NewController controller = context.createController("api/prometheus");
        controller.setDescription("Prometheus Exporter");

        controller.createAction("metrics")
            .setHandler((request, response) -> {

                updateEnabledMetrics();
                updateEnabledGauges();

                if (!this.enabledMetrics.isEmpty()) {

                    WsClient wsClient = WsClientFactories.getLocal().newClient(request.localConnector());

                    List<Components.Component> projects = getProjects(wsClient);
                    projects.forEach(project -> {

                        Measures.ComponentWsResponse wsResponse = getMeasures(wsClient, project);

                        wsResponse.getComponent().getMeasuresList().forEach(measure -> {

                            if (this.gauges.containsKey(measure.getMetric())) {

                                Gauge gauge = this.gauges.get(measure.getMetric());
                                String metricKey = measure.getMetric();
                                String valueStr = measure.getValue();
                                double valueDouble;

                                if (CoreMetrics.ALERT_STATUS.key().equals(metricKey)) {
                                    // Map Quality Gate status string to numeric value
                                    valueDouble = mapAlertStatusToDouble(valueStr);
                                } else {
                                    // Attempt to parse other metrics as Double
                                    valueDouble = parseDoubleOrDefault(valueStr, 0.0); // Use 0.0 as default if parsing fails
                                }
                                gauge.labels(project.getKey(), project.getName()).set(valueDouble);
                            }
                        });

                        // // via API
                        // Map<String, Long> severityCounts = fetchBugSeverities(project.getKey());

                        // gauges.get("bugs_blocker").labels(project.getKey(), project.getName()).set(severityCounts.get("BLOCKER"));
                        // gauges.get("bugs_critical").labels(project.getKey(), project.getName()).set(severityCounts.get("CRITICAL"));
                        // gauges.get("bugs_major").labels(project.getKey(), project.getName()).set(severityCounts.get("MAJOR"));
                        // gauges.get("bugs_minor").labels(project.getKey(), project.getName()).set(severityCounts.get("MINOR"));
                        
                    });
                }

                OutputStream output = response.stream()
                    .setMediaType(TextFormat.CONTENT_TYPE_004)
                    .setStatus(200)
                    .output();

                try (OutputStreamWriter writer = new OutputStreamWriter(output)) {

                    TextFormat.write004(writer, CollectorRegistry.defaultRegistry.metricFamilySamples());
                }

            });

        controller.done();
    }

    private void updateEnabledMetrics() {

        Map<Boolean, List<Metric<?>>> byEnabledState = SUPPORTED_METRICS.stream()
            .collect(Collectors.groupingBy(metric -> this.configuration.getBoolean(CONFIG_PREFIX + metric.getKey()).orElse(false)));

        this.enabledMetrics.clear();

        if (nonNull(byEnabledState.get(true))) {
            this.enabledMetrics.addAll(byEnabledState.get(true));
        }
    }

    private void updateEnabledGauges() {

        CollectorRegistry.defaultRegistry.clear();

        // Métricas padrão habilitadas
        this.enabledMetrics.forEach(metric -> gauges.put(metric.getKey(), Gauge.build()
            .name(METRIC_PREFIX + metric.getKey())
            .help(metric.getDescription())
            .labelNames("key", "name")
            .register()));

        // via API
        // // Métricas customizadas por severidade de bugs
        // gauges.put("bugs_minor", Gauge.build()
        //     .name(METRIC_PREFIX + "bugs_minor")
        //     .help("Number of minor bugs")
        //     .labelNames("key", "name")
        //     .register());

        // gauges.put("bugs_major", Gauge.build()
        //     .name(METRIC_PREFIX + "bugs_major")
        //     .help("Number of major bugs")
        //     .labelNames("key", "name")
        //     .register());

        // gauges.put("bugs_critical", Gauge.build()
        //     .name(METRIC_PREFIX + "bugs_critical")
        //     .help("Number of critical bugs")
        //     .labelNames("key", "name")
        //     .register());

        // gauges.put("bugs_blocker", Gauge.build()
        //     .name(METRIC_PREFIX + "bugs_blocker")
        //     .help("Number of blocker bugs")
        //     .labelNames("key", "name")
        //     .register());
    }

    private Measures.ComponentWsResponse getMeasures(WsClient wsClient, Components.Component project) {

        List<String> metricKeys = this.enabledMetrics.stream()
            .map(Metric::getKey)
            .collect(Collectors.toList());

        return wsClient.measures().component(new ComponentRequest()
            .setComponent(project.getKey())
            .setMetricKeys(metricKeys));
    }

    private List<Components.Component> getProjects(WsClient wsClient) {

        return wsClient.components().search(new SearchRequest()
            .setQualifiers(Collections.singletonList(Qualifiers.PROJECT))
            .setPs("500"))
            .getComponentsList();
    }


    private double mapAlertStatusToDouble(String status) {
        if (status == null) {
            return 0.0;
        }
        switch (status.toUpperCase()) {
            case "OK": return 1.0;
            case "WARN": return 2.0;
            case "ERROR": return 3.0;
            default: return 0.0; // Unknown or unexpected status
        }
    }

    /**
     * Safely parses a String to a Double, returning a default value if parsing fails.
     */
    private double parseDoubleOrDefault(String value, double defaultValue) {
        try {
            return Double.parseDouble(value);
        } catch (NumberFormatException | NullPointerException e) {
            // Log potentially? For now, return default.
            return defaultValue;
        }
    }

    // // via API
    // private Map<String, Long> fetchBugSeverities(String projectKey) {
    //     Map<String, Long> counts = new HashMap<>();
    //     counts.put("BLOCKER", 0L);
    //     counts.put("CRITICAL", 0L);
    //     counts.put("MAJOR", 0L);
    //     counts.put("MINOR", 0L);

    //     try {
    //         String urlStr = "https://dominio.com.br/api/issues/search?componentKeys=" + projectKey +
    //             "&types=BUG&severities=BLOCKER,CRITICAL,MAJOR,MINOR&resolved=false";
    //         URL url = new URL(urlStr);
    //         HttpURLConnection conn = (HttpURLConnection) url.openConnection();
    //         conn.setRequestMethod("GET");
    //         conn.setRequestProperty("Accept", "application/json");

    //         BufferedReader br = new BufferedReader(new InputStreamReader(conn.getInputStream()));
    //         JsonObject json = JsonParser.parseReader(br).getAsJsonObject();
    //         JsonArray issues = json.getAsJsonArray("issues");

    //         for (int i = 0; i < issues.size(); i++) {
    //             String severity = issues.get(i).getAsJsonObject().get("severity").getAsString();
    //             counts.put(severity, counts.getOrDefault(severity, 0L) + 1);
    //         }

    //         conn.disconnect();
    //     } catch (Exception e) {
    //         e.printStackTrace();
    //     }

    //     return counts;
    // }
}