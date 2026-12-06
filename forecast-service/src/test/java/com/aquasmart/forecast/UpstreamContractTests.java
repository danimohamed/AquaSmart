package com.aquasmart.forecast;

import com.aquasmart.common.api.DatasetKind;
import com.aquasmart.forecast.client.UpstreamContracts;
import com.aquasmart.forecast.domain.ModelVersion;
import com.aquasmart.forecast.service.WindowValidator;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.Test;

import java.time.Instant;
import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Contract tests of the two seams that broke the first end-to-end run:
 *
 * <ol>
 *   <li>ai-inference publishes snake_case JSON; a DTO without explicit
 *       {@code @JsonProperty} silently decoded {@code sequence_length} as 0;</li>
 *   <li>measurement-service only knows the dataset variables, so the feature
 *       order it offers is the dataset order (target first) while the model
 *       records its training order — the difference must be a permutation, not
 *       a refusal.</li>
 * </ol>
 */
class UpstreamContractTests {

    private final ObjectMapper mapper = new ObjectMapper();

    @Test
    void inferenceCatalogueMapsSnakeCasePayload() throws Exception {
        String json = """
                {"count":1,"models":[{"id":"lstm-usgs-seq48-v1","name":"LSTM","dataset":"usgs",
                "dataset_name":"USGS Potomac","sequence_length":48,"forecast_horizon":1,
                "target":"Discharge (ft3/s)","target_unit":"ft3/s","version":"1.0.0",
                "metrics":{"mae":3198.1,"rmse":7042.4,"r2":0.874},"servable":true}]}
                """;

        UpstreamContracts.InferenceModelsDto dto = mapper.readValue(json, UpstreamContracts.InferenceModelsDto.class);

        assertThat(dto.models()).hasSize(1);
        UpstreamContracts.InferenceModelDto model = dto.models().get(0);
        assertThat(model.sequenceLength()).isEqualTo(48);
        assertThat(model.forecastHorizon()).isEqualTo(1);
        assertThat(model.dataset()).isEqualTo("usgs");
        assertThat(model.version()).isEqualTo("1.0.0");
        assertThat(model.metrics()).containsEntry("mae", 3198.1);
    }

    @Test
    void inferencePredictionMapsSnakeCasePayload() throws Exception {
        String json = """
                {"model_id":"tcn-instructor-seq48-v1","name":"TCN","dataset":"instructor",
                "target":"Consumption","target_unit":"m3/h","forecast_horizon":1,"sequence_length":48,
                "prediction":[1573.6429],"prediction_timestamps":["2021-04-02T00:00:00+00:00"],
                "latency_ms":3.01,"model_version":"1.0.0",
                "history_used":{"source":"series history","count":48,
                "first_timestamp":"2021-03-31T00:00:00+00:00","last_timestamp":"2021-04-01T23:00:00+00:00"}}
                """;

        UpstreamContracts.InferenceResponseDto dto =
                mapper.readValue(json, UpstreamContracts.InferenceResponseDto.class);

        assertThat(dto.prediction()).containsExactly(1573.6429);
        assertThat(dto.predictionTimestamps()).containsExactly("2021-04-02T00:00:00+00:00");
        assertThat(dto.latencyMs()).isEqualTo(3.01);
        assertThat(dto.historyUsed().firstTimestamp()).isEqualTo("2021-03-31T00:00:00+00:00");
    }

    @Test
    void inferenceHealthMapsSnakeCasePayload() throws Exception {
        UpstreamContracts.InferenceHealthDto dto = mapper.readValue(
                "{\"status\":\"ok\",\"models_loaded\":0,\"models_available\":18,\"version\":\"1.0.0\"}",
                UpstreamContracts.InferenceHealthDto.class);

        assertThat(dto.status()).isEqualTo("ok");
        assertThat(dto.modelsAvailable()).isEqualTo(18);
    }

    @Test
    void featureOrderIsPermutedToTheTrainingOrder() {
        ModelVersion model = model("Consumption,Temperature,Rain,Sun");
        UpstreamContracts.WindowDto window = windowOrderedAs(List.of("Consumption", "Rain", "Sun", "Temperature"));

        WindowValidator.ValidatedWindow validated =
                WindowValidator.fromMeasurementWindow(window, model, "Consumption");

        // The model's training order wins, and the values follow it.
        assertThat(validated.rows().get(0)).containsExactly(2000.0, 10.0, 0.0, 1.0);
    }

    @Test
    void aDifferentVariableSetIsStillRefused() {
        ModelVersion model = model("Consumption,Temperature,Rain,Sun");
        UpstreamContracts.WindowDto window = windowOrderedAs(List.of("Consumption", "Water temp"));

        org.assertj.core.api.Assertions.assertThatThrownBy(
                        () -> WindowValidator.fromMeasurementWindow(window, model, "Consumption"))
                .isInstanceOf(com.aquasmart.common.error.BusinessRuleException.class)
                .satisfies(ex -> assertThat(((com.aquasmart.common.error.BusinessRuleException) ex).getCode())
                        .isEqualTo("FEATURE_MISMATCH"));
    }

    private static ModelVersion model(String featureOrder) {
        return new ModelVersion("tcn-instructor-seq48-v1", "TCN", "instructor", "KIT",
                DatasetKind.WATER_CONSUMPTION, "TCN", 48, 1, featureOrder, "Consumption", "m3/h",
                "standard", "[0,0,0,0]", "[1,1,1,1]", "1.0.0", "ai-inference", "ai-inference", "{}",
                Instant.parse("2021-04-01T23:00:00Z"), Map.of());
    }

    private static UpstreamContracts.WindowDto windowOrderedAs(List<String> order) {
        Instant start = Instant.parse("2021-03-31T00:00:00Z");
        List<UpstreamContracts.RowDto> rows = new java.util.ArrayList<>();
        Map<String, Double> sample = Map.of("Consumption", 2000.0, "Temperature", 10.0, "Rain", 0.0, "Sun", 1.0);
        for (int i = 0; i < 48; i++) {
            com.fasterxml.jackson.databind.node.ObjectNode features =
                    new com.fasterxml.jackson.databind.ObjectMapper().createObjectNode();
            order.forEach(feature -> features.put(feature, sample.getOrDefault(feature, 0.0)));
            rows.add(new UpstreamContracts.RowDto((long) i, start.plusSeconds(3600L * i).toString(),
                    sample.getOrDefault("Consumption", 0.0),
                    new com.fasterxml.jackson.databind.ObjectMapper().convertValue(features, Map.class)));
        }
        return new UpstreamContracts.WindowDto(0, 48, 48, 1, true, true, "PT1H", "m3/h",
                start.plusSeconds(3600L * 47).toString(), order, rows);
    }
}
