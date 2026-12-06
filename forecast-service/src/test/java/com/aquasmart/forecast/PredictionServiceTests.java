package com.aquasmart.forecast;

import com.aquasmart.forecast.api.dto.PredictionRequest;
import com.aquasmart.forecast.client.AlertClient;
import com.aquasmart.forecast.client.InferenceClient;
import com.aquasmart.forecast.client.MeasurementClient;
import com.aquasmart.forecast.client.UpstreamContracts;
import com.aquasmart.forecast.domain.ModelVersion;
import com.aquasmart.forecast.domain.Prediction;
import com.aquasmart.forecast.domain.PredictionStatus;
import com.aquasmart.forecast.domain.PredictionValue;
import com.aquasmart.forecast.repository.ModelVersionRepository;
import com.aquasmart.forecast.repository.PredictionRepository;
import com.aquasmart.forecast.service.ModelRegistryService;
import com.aquasmart.forecast.service.PredictionService;
import com.aquasmart.common.error.BusinessRuleException;
import com.aquasmart.common.error.ResourceNotFoundException;
import com.aquasmart.common.error.ServiceUnavailableException;
import com.aquasmart.common.error.UpstreamServiceException;
import com.aquasmart.common.api.DatasetKind;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.test.util.ReflectionTestUtils;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * Unit tests of the forecasting workflow with mocked upstream services.
 */
class PredictionServiceTests {

    private static final UUID SERIES = UUID.randomUUID();
    private static final Instant END = Instant.parse("2021-04-01T23:00:00Z");

    private final MeasurementClient measurement = mock(MeasurementClient.class);

    private final InferenceClient inference = mock(InferenceClient.class);

    private final AlertClient alerts = mock(AlertClient.class);

    private final ModelRegistryService registry = mock(ModelRegistryService.class);




    private PredictionRepository predictions;
    private PredictionService service;
    private ModelVersion tcn;

    @BeforeEach
    void setUp() {
        predictions = repositoryHoldingTheRows();
        service = new PredictionService(measurement, inference, alerts, registry, predictions,
                new PredictionService.PredictionStore(predictions));
        ReflectionTestUtils.setField(service, "defaultSequenceLength", 48);
        tcn = new ModelVersion("tcn-instructor-seq48-v1", "TCN", "instructor", "KIT",
                DatasetKind.WATER_CONSUMPTION, "TCN", 48, 1,
                "Consumption,Temperature,Rain,Sun", "Consumption", "m3/h", "standard",
                "[1,2,3,4]", "[1,2,3,4]", "1.0.0", "ai-inference", "ai-inference", "{}", END,
                Map.of());
    }

    private UpstreamContracts.SeriesDto series(String datasetName, String unit) {
        return new UpstreamContracts.SeriesDto(SERIES.toString(), UUID.randomUUID().toString(), datasetName,
                "desc", "src", "WATER_CONSUMPTION", "label", false, true, "Consumption", unit, "PT1H", true,
                1000, "2016-01-01T00:00:00Z", END.toString(), null, null, null, null);
    }

    private UpstreamContracts.WindowDto window(int rows, int stepSeconds) {
        List<String> order = List.of("Consumption", "Temperature", "Rain", "Sun");
        List<UpstreamContracts.RowDto> content = new ArrayList<>();
        for (int i = rows - 1; i >= 0; i--) {
            String ts = END.minusSeconds((long) stepSeconds * i).toString();
            content.add(new UpstreamContracts.RowDto((long) i, ts, 2000.0 + i,
                    Map.of("Consumption", 2000.0 + i, "Temperature", 10.0, "Rain", 0.0, "Sun", 1.0)));
        }
        return new UpstreamContracts.WindowDto(0, rows, rows, 1, true, true, "PT1H", "m3/h", END.toString(),
                order, content);
    }

    private UpstreamContracts.InferenceResponseDto inferenceResponse() {
        return new UpstreamContracts.InferenceResponseDto("tcn-instructor-seq48-v1", "TCN", "instructor",
                "water consumption", false, true, "Consumption", "m3/h", 1, 48,
                List.of(2410.5), List.of("2021-04-02T00:00:00Z"), 3.2, "1.0.0", "training-run",
                Map.of(), new UpstreamContracts.HistoryUsedDto("series history", 48, null, null, null, null, null));
    }

    private PredictionRequest request(String model) {
        return new PredictionRequest(SERIES, model, null, 48, 1, null, null, null);
    }

    @Test
    void validForecastIsStoredWithModelMetadata() {
        when(measurement.series(SERIES)).thenReturn(series("Hourly Water Demand of a Mixed District (KIT / Siemens AG)", "m3/h"));
        when(registry.resolve("TCN", "instructor", 48, null)).thenReturn(tcn);
        when(measurement.window(eq(SERIES), any(), eq(48))).thenReturn(window(48, 3600));
        when(inference.predict(eq("tcn-instructor-seq48-v1"), any(), any())).thenReturn(inferenceResponse());

        var response = service.create(request("TCN"), "operator");

        assertThat(response.status()).isEqualTo("COMPLETED");
        assertThat(response.model()).isEqualTo("TCN");
        assertThat(response.modelVersion()).isEqualTo("1.0.0");
        assertThat(response.horizon()).isEqualTo(1);
        assertThat(response.forecastStartAt()).isEqualTo(Instant.parse("2021-04-02T00:00:00Z"));
        assertThat(response.values()).hasSize(1);
        assertThat(response.values().get(0).predicted()).isEqualByComparingTo("2410.5");
        assertThat(response.inferenceLatencyMs()).isEqualTo(3.2);
        verify(alerts).evaluate(response.id());
    }

    @Test
    void insufficientHistoryIsRejectedWithoutCallingInference() {
        when(measurement.series(SERIES)).thenReturn(series("Hourly Water Demand of a Mixed District (KIT / Siemens AG)", "m3/h"));
        when(registry.resolve("TCN", "instructor", 48, null)).thenReturn(tcn);
        when(measurement.window(eq(SERIES), any(), eq(48))).thenReturn(window(20, 3600));

        assertThatThrownBy(() -> service.create(request("TCN"), "operator"))
                .isInstanceOf(BusinessRuleException.class)
                .satisfies(ex -> assertThat(((BusinessRuleException) ex).getCode()).isEqualTo("INSUFFICIENT_HISTORY"));
        verify(inference, never()).predict(anyString(), any(), any());
    }

    @Test
    void missingObservationGapIsRejectedNeverExtrapolated() {
        when(measurement.series(SERIES)).thenReturn(series("Hourly Water Demand of a Mixed District (KIT / Siemens AG)", "m3/h"));
        when(registry.resolve("TCN", "instructor", 48, null)).thenReturn(tcn);
        UpstreamContracts.WindowDto gap = window(46, 3600);
        when(measurement.window(eq(SERIES), any(), eq(48))).thenReturn(gap);
        assertThatThrownBy(() -> service.create(request("TCN"), "operator"))
                .isInstanceOf(com.aquasmart.common.error.BusinessRuleException.class)
                .satisfies(ex -> assertThat(((BusinessRuleException) ex).getCode()).isEqualTo("INSUFFICIENT_HISTORY"));
    }

    @Test
    void nonConstantGridIsRejected() {
        when(measurement.series(SERIES)).thenReturn(series("Hourly Water Demand of a Mixed District (KIT / Siemens AG)", "m3/h"));
        when(registry.resolve("TCN", "instructor", 48, null)).thenReturn(tcn);
        UpstreamContracts.WindowDto window = window(48, 3600);
        List<UpstreamContracts.RowDto> rows = new ArrayList<>(window.content());
        // Shift one row by half a step: the grid is still strictly increasing
        // but no longer hourly, so it must be refused as a frequency mismatch.
        UpstreamContracts.RowDto row = rows.get(24);
        rows.set(24, new UpstreamContracts.RowDto(row.id(), Instant.parse(row.timestamp()).plusSeconds(1800).toString(),
                row.value(), row.features()));
        when(measurement.window(eq(SERIES), any(), eq(48))).thenReturn(new UpstreamContracts.WindowDto(0, 48, 48,
                1, true, true, "PT1H", "m3/h", END.toString(), window.featureOrder(), rows));

        assertThatThrownBy(() -> service.create(request("TCN"), "operator"))
                .isInstanceOf(BusinessRuleException.class)
                .satisfies(ex -> assertThat(((BusinessRuleException) ex).getCode()).isEqualTo("FREQUENCY_MISMATCH"));
    }

    @Test
    void unknownSeriesReturns404() {
        when(measurement.series(SERIES)).thenThrow(new ResourceNotFoundException("Measurement series unknown"));
        assertThatThrownBy(() -> service.create(request("LSTM"), "operator"))
                .isInstanceOf(ResourceNotFoundException.class);
    }

    @Test
    void incompatibleModelAndDatasetIsRefused() {
        when(measurement.series(SERIES)).thenReturn(series("Hourly Water Demand of a Mixed District (KIT / Siemens AG)", "m3/h"));
        when(registry.resolve("LSTM", "instructor", 48, "lstm-usgs-seq48-v1"))
                .thenThrow(new BusinessRuleException("INCOMPATIBLE_MODEL", "mismatch", Map.of()));
        PredictionRequest withExplicitId = new PredictionRequest(SERIES, "LSTM", "lstm-usgs-seq48-v1", 48, 1,
                null, null, null);
        assertThatThrownBy(() -> service.create(withExplicitId, "operator"))
                .isInstanceOf(BusinessRuleException.class)
                .satisfies(ex -> assertThat(((BusinessRuleException) ex).getCode()).isEqualTo("INCOMPATIBLE_MODEL"));
    }

    @Test
    void researchModelsCannotBeDeployed() {
        assertThatThrownBy(() -> service.create(request("Random Forest"), "operator"))
                .isInstanceOf(BusinessRuleException.class)
                .satisfies(ex -> assertThat(((BusinessRuleException) ex).getCode()).isEqualTo("MODEL_NOT_DEPLOYABLE"));
        assertThatThrownBy(() -> service.create(request("Persistence"), "operator"))
                .isInstanceOf(BusinessRuleException.class);
    }

    @Test
    void multiStepHorizonIsRefused() {
        PredictionRequest twoSteps = new PredictionRequest(SERIES, "TCN", null, 48, 2, null, null, null);
        assertThatThrownBy(() -> service.create(twoSteps, "operator"))
                .isInstanceOf(BusinessRuleException.class)
                .satisfies(ex -> assertThat(((BusinessRuleException) ex).getCode()).isEqualTo("UNSUPPORTED_HORIZON"));
    }

    @Test
    void unitMismatchIsRefused() {
        when(measurement.series(SERIES)).thenReturn(series("Hourly Water Demand of a Mixed District (KIT / Siemens AG)", "ft3/s"));
        when(registry.resolve("TCN", "instructor", 48, null)).thenReturn(tcn);
        assertThatThrownBy(() -> service.create(request("TCN"), "operator"))
                .isInstanceOf(BusinessRuleException.class)
                .satisfies(ex -> assertThat(((BusinessRuleException) ex).getCode()).isEqualTo("UNIT_MISMATCH"));
    }

    @Test
    void inferenceServiceUnavailableIsArchivedAsFailed() {
        when(measurement.series(SERIES)).thenReturn(series("Hourly Water Demand of a Mixed District (KIT / Siemens AG)", "m3/h"));
        when(registry.resolve("TCN", "instructor", 48, null)).thenReturn(tcn);
        when(measurement.window(eq(SERIES), any(), eq(48))).thenReturn(window(48, 3600));
        when(inference.predict(anyString(), any(), any())).thenThrow(
                new ServiceUnavailableException("INFERENCE_UNAVAILABLE", "down", Map.of()));

        assertThatThrownBy(() -> service.create(request("TCN"), "operator"))
                .isInstanceOf(ServiceUnavailableException.class);
        assertThat(predictions.findAll()).hasSize(1);
        assertThat(predictions.findAll().get(0).getStatus()).isEqualTo(PredictionStatus.FAILED);
        assertThat(predictions.findAll().get(0).getErrorCode()).isEqualTo("INFERENCE_UNAVAILABLE");
    }

    @Test
    void rejectedInferenceIsArchivedAsFailed() {
        when(measurement.series(SERIES)).thenReturn(series("Hourly Water Demand of a Mixed District (KIT / Siemens AG)", "m3/h"));
        when(registry.resolve("TCN", "instructor", 48, null)).thenReturn(tcn);
        when(measurement.window(eq(SERIES), any(), eq(48))).thenReturn(window(48, 3600));
        when(inference.predict(anyString(), any(), any())).thenThrow(
                new UpstreamServiceException("INFERENCE_REJECTED", "bad window", java.util.Map.of(), null));

        assertThatThrownBy(() -> service.create(request("TCN"), "operator"))
                .isInstanceOf(UpstreamServiceException.class);
        assertThat(predictions.findAll()).hasSize(1);
        assertThat(predictions.findAll().get(0).getStatus()).isEqualTo(PredictionStatus.FAILED);
        assertThat(predictions.findAll().get(0).getErrorCode()).isEqualTo("INFERENCE_REJECTED");
    }

    @Test
    void referenceHistoryUsesTheAiServiceWindow() {
        when(measurement.series(SERIES)).thenReturn(series("Hourly Water Demand of a Mixed District (KIT / Siemens AG)", "m3/h"));
        when(registry.resolve("TCN", "instructor", 48, null)).thenReturn(tcn);
        when(inference.predictFromReference(eq("tcn-instructor-seq48-v1"), eq("snapshot"), eq(null)))
                .thenReturn(inferenceResponse());
        PredictionRequest reference = new PredictionRequest(SERIES, "TCN", null, 48, 1,
                com.aquasmart.forecast.domain.InputSource.REFERENCE_SNAPSHOT, null, null);

        var response = service.create(reference, "operator");
        assertThat(response.status()).isEqualTo("COMPLETED");
        assertThat(response.inputSource()).isEqualTo("REFERENCE_SNAPSHOT");
        verify(measurement, never()).window(any(), any(), anyInt());
    }

    @Test
    void explicitHistoryIsValidatedAndForwarded() {
        when(measurement.series(SERIES)).thenReturn(series("Hourly Water Demand of a Mixed District (KIT / Siemens AG)", "m3/h"));
        when(registry.resolve("TCN", "instructor", 48, null)).thenReturn(tcn);
        when(inference.predict(eq("tcn-instructor-seq48-v1"), any(), any())).thenReturn(inferenceResponse());
        List<PredictionRequest.HistoryRow> rows = new ArrayList<>();
        for (int i = 0; i < 48; i++) {
            rows.add(new PredictionRequest.HistoryRow(END.minusSeconds(3600L * (47 - i)).toString(),
                    List.of(2000.0 + i, 10.0, 0.0, 1.0)));
        }
        PredictionRequest explicit = new PredictionRequest(SERIES, "TCN", null, 48, 1,
                com.aquasmart.forecast.domain.InputSource.EXPLICIT, null, rows);
        var response = service.create(explicit, "operator");
        assertThat(response.status()).isEqualTo("COMPLETED");
        assertThat(response.historyEndAt()).isEqualTo(END);
    }

    @Test
    void datasetKeyIsDerivedFromTheDatasetName() {
        assertThat(PredictionService.datasetKeyOf(series("USGS NWIS — Potomac River at Little Falls (01646500)", "ft3/s")))
                .isEqualTo("usgs");
        assertThat(PredictionService.datasetKeyOf(series("Jena Climate (MPI-BGC)", "degC"))).isEqualTo("jena");
        assertThat(PredictionService.datasetKeyOf(series("Hourly Water Demand of a Mixed District (KIT / Siemens AG)", "m3")))
                .isEqualTo("instructor");
    }

    /**
     * Repository double: the service only persists through {@link PredictionService.PredictionStore},
     * so the mock holds the archived rows and the store delegates to it unchanged.
     */
    private PredictionRepository repositoryHoldingTheRows() {
        PredictionRepository repository = mock(PredictionRepository.class);
        java.util.Map<UUID, Prediction> rows = new LinkedHashMap<>();
        when(repository.save(any(Prediction.class))).thenAnswer(invocation -> {
            Prediction row = invocation.getArgument(0);
            if (row.getId() == null) {
                ReflectionTestUtils.setField(row, "id", UUID.randomUUID());
            }
            rows.put(row.getId(), row);
            return row;
        });
        when(repository.findById(any())).thenAnswer(invocation -> Optional.ofNullable(rows.get(invocation.getArgument(0))));
        when(repository.findDetailedById(any())).thenAnswer(invocation -> Optional.ofNullable(rows.get(invocation.getArgument(0))));
        when(repository.findAll()).thenAnswer(invocation -> new ArrayList<>(rows.values()));
        doAnswer(invocation -> rows.remove(((Prediction) invocation.getArgument(0)).getId()))
                .when(repository).delete(any(Prediction.class));
        doAnswer(invocation -> rows.remove(invocation.getArgument(0)))
                .when(repository).deleteById(any(UUID.class));
        return repository;
    }
}

