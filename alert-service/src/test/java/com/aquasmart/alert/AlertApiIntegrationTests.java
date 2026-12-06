package com.aquasmart.alert;

import com.aquasmart.alert.api.dto.AlertResponse;
import com.aquasmart.alert.api.dto.EvaluationResult;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.MediaType;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.TestPropertySource;
import org.springframework.test.web.servlet.MockMvc;

import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.httpBasic;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * End-to-end tests of the alert API on the H2 profile: rule CRUD, threshold
 * evaluation (upper/lower, severity), duplicate prevention, acknowledgement and
 * history retrieval.
 */
@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("test")
@TestPropertySource(properties = {
        "aquasmart.security.user=tester",
        "aquasmart.security.password=tester",
        "aquasmart.security.admin-user=operator",
        "aquasmart.security.admin-password=operator"})
class AlertApiIntegrationTests {

    @Autowired
    private MockMvc mvc;

    @Autowired
    private ObjectMapper mapper;

    private static String op() {
        return "operator";
    }

    private String createRule(UUID seriesId, String metric, Map<String, Object> bounds) throws Exception {
        Map<String, Object> body = new java.util.LinkedHashMap<>();
        body.put("seriesId", seriesId.toString());
        body.put("seriesLabel", "KIT consumption — " + seriesId.toString().substring(0, 8));
        body.put("datasetKind", "WATER_CONSUMPTION");
        body.put("metric", metric);
        body.put("severity", "WARNING");
        body.put("sustainedPoints", 1);
        body.put("unit", "m3");
        body.put("notifyConsole", false);
        body.putAll(bounds);
        String response = mvc.perform(post("/api/alerts/rules").contentType(MediaType.APPLICATION_JSON)
                        .content(mapper.writeValueAsString(body))
                        .with(httpBasic(op(), "operator")))
                .andExpect(status().isCreated())
                .andReturn().getResponse().getContentAsString(StandardCharsets.UTF_8);
        return mapper.readTree(response).get("id").asText();
    }

    private EvaluationResult evaluate(UUID seriesId, String source, List<Map<String, Object>> points)
            throws Exception {
        Map<String, Object> body = Map.of(
                "seriesId", seriesId.toString(),
                "source", source,
                "points", points);
        String response = mvc.perform(post("/api/evaluations").contentType(MediaType.APPLICATION_JSON)
                        .content(mapper.writeValueAsString(body))
                        .with(httpBasic(op(), "operator")))
                .andExpect(status().isOk())
                .andReturn().getResponse().getContentAsString(StandardCharsets.UTF_8);
        return mapper.readValue(response, EvaluationResult.class);
    }

    private static Map<String, Object> point(String timestamp, double value) {
        return Map.of("timestamp", timestamp, "value", value);
    }

    private AlertResponse alert(String id) throws Exception {
        String response = mvc.perform(get("/api/alerts/{id}", id).with(httpBasic("tester", "tester")))
                .andReturn().getResponse().getContentAsString(StandardCharsets.UTF_8);
        return mapper.readValue(response, AlertResponse.class);
    }

    @Test
    void contextLoads() {
        assertThat(mvc).isNotNull();
    }

    @Test
    void ruleCrudAndValidation() throws Exception {
        UUID seriesId = UUID.randomUUID();
        String ruleId = createRule(seriesId, "MEASUREMENT",
                Map.of("upperWarning", 4000, "upperCritical", 4500));

        mvc.perform(get("/api/alerts/rules").with(httpBasic("tester", "tester")))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$[?(@.id == '" + ruleId + "')].datasetKind").value("WATER_CONSUMPTION"));

        mvc.perform(put("/api/alerts/rules/{id}", ruleId).contentType(MediaType.APPLICATION_JSON)
                        .content(mapper.writeValueAsString(Map.of(
                                "seriesId", seriesId.toString(),
                                "datasetKind", "WATER_CONSUMPTION",
                                "metric", "MEASUREMENT",
                                "upperWarning", 4200,
                                "upperCritical", 4800,
                                "severity", "CRITICAL",
                                "unit", "m3",
                                "sustainedPoints", 2)))
                        .with(httpBasic(op(), "operator")))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.upperWarning").value(4200))
                .andExpect(jsonPath("$.sustainedPoints").value(2));

        // A second rule for the same metric of the same series is refused.
        mvc.perform(post("/api/alerts/rules").contentType(MediaType.APPLICATION_JSON)
                        .content(mapper.writeValueAsString(Map.of(
                                "seriesId", seriesId.toString(),
                                "datasetKind", "WATER_CONSUMPTION",
                                "metric", "MEASUREMENT",
                                "upperWarning", 5000,
                                "unit", "m3")))
                        .with(httpBasic(op(), "operator")))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("RULE_ALREADY_EXISTS"));

        // Inverted thresholds are a validation error.
        mvc.perform(post("/api/alerts/rules").contentType(MediaType.APPLICATION_JSON)
                        .content(mapper.writeValueAsString(Map.of(
                                "seriesId", UUID.randomUUID().toString(),
                                "datasetKind", "WATER_CONSUMPTION",
                                "metric", "MEASUREMENT",
                                "upperWarning", 5000,
                                "upperCritical", 4000,
                                "unit", "m3")))
                        .with(httpBasic(op(), "operator")))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("VALIDATION_ERROR"));
    }

    @Test
    void upperThresholdRaisesAndDuplicatesAreNotCreated() throws Exception {
        UUID seriesId = UUID.randomUUID();
        createRule(seriesId, "MEASUREMENT", Map.of("upperWarning", 3000, "upperCritical", 3500));

        EvaluationResult first = evaluate(seriesId, "MEASUREMENT", List.of(
                point("2026-12-01T10:00:00Z", 3100.0),
                point("2026-12-01T10:15:00Z", 3200.0)));
        assertThat(first.raised()).hasSize(1);

        EvaluationResult second = evaluate(seriesId, "MEASUREMENT", List.of(
                point("2026-12-01T10:30:00Z", 3300.0),
                point("2026-12-01T10:45:00Z", 3400.0)));
        assertThat(second.raised()).isEmpty();
        assertThat(second.updated()).hasSize(1);

        AlertResponse alert = alert(first.raised().get(0).toString());
        assertThat(alert.direction()).isEqualTo("ABOVE");
        assertThat(alert.severity()).isEqualTo("WARNING");
        assertThat(alert.occurrences()).isGreaterThanOrEqualTo(1);
        assertThat(alert.eventSource()).isEqualTo("MEASUREMENT");

        mvc.perform(get("/api/alerts").param("seriesId", seriesId.toString()).with(httpBasic("tester", "tester")))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.totalElements").value(1));
    }

    @Test
    void criticalSeverityIsSelectedAboveTheCriticalBound() throws Exception {
        UUID seriesId = UUID.randomUUID();
        createRule(seriesId, "MEASUREMENT", Map.of("upperWarning", 3000, "upperCritical", 3500));
        EvaluationResult result = evaluate(seriesId, "MEASUREMENT",
                List.of(point("2026-12-02T09:00:00Z", 3600.0)));
        assertThat(result.raised()).hasSize(1);
        assertThat(alert(result.raised().get(0).toString()).severity()).isEqualTo("CRITICAL");
    }

    @Test
    void lowerThresholdIsDetected() throws Exception {
        UUID seriesId = UUID.randomUUID();
        createRule(seriesId, "MEASUREMENT", Map.of("lowerWarning", 1000, "lowerCritical", 500));
        EvaluationResult result = evaluate(seriesId, "MEASUREMENT",
                List.of(point("2026-12-02T11:00:00Z", 800.0)));
        assertThat(result.raised()).hasSize(1);
        AlertResponse alert = alert(result.raised().get(0).toString());
        assertThat(alert.direction()).isEqualTo("BELOW");
        assertThat(alert.severity()).isEqualTo("WARNING");
    }

    @Test
    void forecastAndMeasurementRulesAreKeptApart() throws Exception {
        UUID seriesId = UUID.randomUUID();
        createRule(seriesId, "MEASUREMENT", Map.of("upperWarning", 3000));
        createRule(seriesId, "FORECAST", Map.of("upperWarning", 3000));
        // A measured point only triggers the measurement rule.
        EvaluationResult measured = evaluate(seriesId, "MEASUREMENT",
                List.of(point("2026-12-02T12:00:00Z", 3200.0)));
        assertThat(measured.rulesEvaluated()).isEqualTo(1);
        assertThat(measured.raised()).hasSize(1);
        // A forecast point only triggers the forecast rule.
        EvaluationResult forecast = evaluate(seriesId, "FORECAST",
                List.of(point("2026-12-03T12:00:00Z", 3200.0)));
        assertThat(forecast.rulesEvaluated()).isEqualTo(1);
        assertThat(forecast.raised()).hasSize(1);
        assertThat(alert(forecast.raised().get(0).toString()).eventSource()).isEqualTo("FORECAST");
    }

    @Test
    void acknowledgementIsRecordedIdempotently() throws Exception {
        UUID seriesId = UUID.randomUUID();
        createRule(seriesId, "MEASUREMENT", Map.of("upperWarning", 3000));
        EvaluationResult result = evaluate(seriesId, "MEASUREMENT",
                List.of(point("2026-12-02T13:00:00Z", 3200.0)));
        UUID alertId = result.raised().get(0);

        for (int i = 0; i < 2; i++) {
            mvc.perform(patch("/api/alerts/{id}/acknowledge", alertId).with(httpBasic(op(), "operator")))
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.status").value("ACKNOWLEDGED"))
                    .andExpect(jsonPath("$.acknowledgedBy").value("operator"));
        }

        // The viewer role cannot acknowledge.
        mvc.perform(patch("/api/alerts/{id}/acknowledge", alertId).with(httpBasic("tester", "tester")))
                .andExpect(status().isForbidden());

        mvc.perform(get("/api/alerts").param("status", "ACKNOWLEDGED").with(httpBasic("tester", "tester")))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.content[?(@.id == '" + alertId + "')]").exists());

        mvc.perform(get("/api/alerts/{id}/notifications", alertId).with(httpBasic("tester", "tester")))
                .andExpect(status().isOk());
    }

    @Test
    void measuredViolationResolvesWhenTheValueReturnsInsideTheThresholds() throws Exception {
        UUID seriesId = UUID.randomUUID();
        createRule(seriesId, "MEASUREMENT", Map.of("upperWarning", 3000));
        EvaluationResult raised = evaluate(seriesId, "MEASUREMENT",
                List.of(point("2026-12-02T14:00:00Z", 3200.0)));
        assertThat(raised.raised()).hasSize(1);
        evaluate(seriesId, "MEASUREMENT", List.of(point("2026-12-02T15:00:00Z", 2500.0)));
        assertThat(alert(raised.raised().get(0).toString()).status()).isEqualTo("RESOLVED");
    }

    @Test
    void summaryAndUnknownAlert() throws Exception {
        mvc.perform(get("/api/alerts/summary").with(httpBasic("tester", "tester")))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.active").isNumber())
                .andExpect(jsonPath("$.latest").isArray());

        mvc.perform(get("/api/alerts/{id}", UUID.randomUUID()).with(httpBasic("tester", "tester")))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.code").value("RESOURCE_NOT_FOUND"));
    }

    @Test
    void historyFilteringBySourceAndSeverity() throws Exception {
        UUID seriesId = UUID.randomUUID();
        createRule(seriesId, "FORECAST", Map.of("upperWarning", 3000, "upperCritical", 3500));
        evaluate(seriesId, "FORECAST", List.of(point("2026-12-04T10:00:00Z", 3600.0)));
        mvc.perform(get("/api/alerts").param("seriesId", seriesId.toString())
                        .param("source", "FORECAST").param("severity", "CRITICAL")
                        .with(httpBasic("tester", "tester")))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.totalElements").value(1));
        mvc.perform(get("/api/alerts").param("seriesId", seriesId.toString())
                        .param("source", "MEASUREMENT").with(httpBasic("tester", "tester")))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.totalElements").value(0));
    }

    @Test
    void historyReturnsAPageEnvelope() throws Exception {
        String response = mvc.perform(get("/api/alerts").param("size", "5").with(httpBasic("tester", "tester")))
                .andReturn().getResponse().getContentAsString(StandardCharsets.UTF_8);
        var root = mapper.readTree(response);
        assertThat(root.has("content")).isTrue();
        assertThat(root.get("content").isArray()).isTrue();
        assertThat(root.get("size").asInt()).isEqualTo(5);
        assertThat(root.has("totalElements")).isTrue();
    }
}
