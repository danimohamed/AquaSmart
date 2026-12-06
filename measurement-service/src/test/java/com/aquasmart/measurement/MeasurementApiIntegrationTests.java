package com.aquasmart.measurement;

import com.aquasmart.measurement.api.dto.ImportResult;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.MediaType;
import org.springframework.mock.web.MockMultipartFile;
import org.springframework.security.test.context.support.WithMockUser;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.TestPropertySource;
import org.springframework.test.web.servlet.MockMvc;

import java.nio.charset.StandardCharsets;
import java.time.Instant;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.anonymous;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.httpBasic;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.multipart;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * REST-level acceptance tests of the measurement API: CSV and JSON import,
 * validation errors, persistence, pagination, filtering, statistics, the
 * feature window and the physical-meaning guards. Each test creates its own
 * dataset, so the suite is order-independent.
 */
@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("test")
@TestPropertySource(properties = {
        "aquasmart.security.user=tester",
        "aquasmart.security.password=tester",
        "aquasmart.security.admin-user=operator",
        "aquasmart.security.admin-password=operator"})
class MeasurementApiIntegrationTests {

    private static final Instant START = Instant.parse("2019-11-01T00:00:00Z");

    @Autowired
    private MockMvc mvc;

    @Autowired
    private ObjectMapper mapper;

    @Test
    void importsValidCsvAndPersistsObservations() throws Exception {
        String dataset = MeasurementFixtures.uniqueDatasetName("csv");
        ImportResult result = MeasurementFixtures.importCsv(mvc, mapper, dataset,
                MeasurementFixtures.dailyCsv(START, 120));
        assertThat(result.insertedRows()).isEqualTo(120);
        String seriesId = result.series().get(0).id().toString();

        mvc.perform(get("/api/series/{id}", seriesId)
                        .with(httpBasic(MeasurementFixtures.VIEWER, MeasurementFixtures.VIEWER_PASSWORD)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.variable").value(MeasurementFixtures.TARGET))
                .andExpect(jsonPath("$.unit").value("ft3/s"))
                .andExpect(jsonPath("$.datasetKind").value("RIVER_DISCHARGE"))
                .andExpect(jsonPath("$.datasetKindLabel").value(org.hamcrest.Matchers.containsString("Hydrological")))
                .andExpect(jsonPath("$.waterConsumption").value(false))
                .andExpect(jsonPath("$.proxy").value(false))
                .andExpect(jsonPath("$.frequency").value("P1D"))
                .andExpect(jsonPath("$.observationCount").value(120))
                .andExpect(jsonPath("$.startAt").value("2019-11-01T00:00:00Z"))
                .andExpect(jsonPath("$.endAt").value("2020-02-28T00:00:00Z"));

        mvc.perform(get("/api/series/{id}/observations", seriesId)
                        .param("size", "10")
                        .with(httpBasic(MeasurementFixtures.VIEWER, MeasurementFixtures.VIEWER_PASSWORD)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.totalElements").value(120))
                .andExpect(jsonPath("$.content.length()").value(10))
                .andExpect(jsonPath("$.content[0].timestamp").value("2019-11-01T00:00:00Z"))
                .andExpect(jsonPath("$.content[0].features['" + MeasurementFixtures.TARGET + "']").exists());
    }

    @Test
    void paginationAndFilteringWork() throws Exception {
        String dataset = MeasurementFixtures.uniqueDatasetName("paging");
        MeasurementFixtures.importCsv(mvc, mapper, dataset, MeasurementFixtures.dailyCsv(START, 120));

        mvc.perform(get("/api/series").param("dataset", dataset).param("page", "0").param("size", "1")
                        .with(httpBasic(MeasurementFixtures.VIEWER, MeasurementFixtures.VIEWER_PASSWORD)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.size").value(1))
                .andExpect(jsonPath("$.content.length()").value(1))
                .andExpect(jsonPath("$.totalElements").value(2))
                .andExpect(jsonPath("$.totalPages").value(2))
                .andExpect(jsonPath("$.last").value(false));

        mvc.perform(get("/api/series").param("dataset", dataset).param("search", "Water temp")
                        .with(httpBasic(MeasurementFixtures.VIEWER, MeasurementFixtures.VIEWER_PASSWORD)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.totalElements").value(1));

        mvc.perform(get("/api/series").param("dataset", dataset).param("kind", "WATER_CONSUMPTION")
                        .with(httpBasic(MeasurementFixtures.VIEWER, MeasurementFixtures.VIEWER_PASSWORD)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.totalElements").value(0));

        mvc.perform(get("/api/series").param("kind", "NOT_A_KIND")
                        .with(httpBasic(MeasurementFixtures.VIEWER, MeasurementFixtures.VIEWER_PASSWORD)))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("INVALID_QUERY"));

        mvc.perform(get("/api/series").param("size", "100000")
                        .with(httpBasic(MeasurementFixtures.VIEWER, MeasurementFixtures.VIEWER_PASSWORD)))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("INVALID_QUERY"));
    }

    @Test
    void statisticsWindowAndRangeAreComputedFromStoredData() throws Exception {
        String dataset = MeasurementFixtures.uniqueDatasetName("stats");
        ImportResult result = MeasurementFixtures.importCsv(mvc, mapper, dataset,
                MeasurementFixtures.dailyCsv(START, 120));
        String seriesId = result.series().get(0).id().toString();

        mvc.perform(get("/api/series/{id}/statistics", seriesId)
                        .with(httpBasic(MeasurementFixtures.VIEWER, MeasurementFixtures.VIEWER_PASSWORD)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.count").value(120))
                .andExpect(jsonPath("$.min").value(1000.0))
                .andExpect(jsonPath("$.max").isNumber())
                .andExpect(jsonPath("$.median").isNumber())
                .andExpect(jsonPath("$.p95").isNumber())
                .andExpect(jsonPath("$.stddev").isNumber())
                .andExpect(jsonPath("$.latest.length()").value(12));

        mvc.perform(get("/api/series/{id}/window", seriesId).param("size", "24")
                        .with(httpBasic(MeasurementFixtures.VIEWER, MeasurementFixtures.VIEWER_PASSWORD)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.content.length()").value(24))
                .andExpect(jsonPath("$.featureOrder[0]").value(MeasurementFixtures.TARGET))
                .andExpect(jsonPath("$.frequency").value("P1D"));

        mvc.perform(get("/api/series/{id}/range", seriesId)
                        .param("from", "2019-11-01T00:00:00Z")
                        .param("to", "2019-11-10T00:00:00Z")
                        .with(httpBasic(MeasurementFixtures.VIEWER, MeasurementFixtures.VIEWER_PASSWORD)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.length()").value(10));
    }

    @Test
    void importsJsonBodyForAWaterConsumptionDataset() throws Exception {
        String payload = """
                {"rows": [
                  {"timestamp": "2020-01-01T00:00:00Z", "cons": 2500.0, "temp": 3.0},
                  {"timestamp": "2020-01-01T01:00:00Z", "cons": 2400.0, "temp": 2.8},
                  {"timestamp": "2020-01-01T02:00:00Z", "cons": 2300.0, "temp": 2.5}
                ]}""";
        String dataset = MeasurementFixtures.uniqueDatasetName("kit");
        String body = mapper.writeValueAsString(java.util.Map.of(
                "fileName", "consumption.json",
                "request", java.util.Map.of(
                        "datasetName", dataset,
                        "datasetKind", "WATER_CONSUMPTION",
                        "targetVariable", "cons",
                        "unit", "m3",
                        "frequency", "PT1H",
                        "source", "Zenodo record 11045013 (test fixture)"),
                "content", payload));

        mvc.perform(post("/api/data/import/json").contentType(MediaType.APPLICATION_JSON)
                        .content(body)
                        .with(httpBasic(MeasurementFixtures.OPERATOR, MeasurementFixtures.OPERATOR_PASSWORD)))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.datasetKind").value("WATER_CONSUMPTION"))
                .andExpect(jsonPath("$.insertedRows").value(3))
                .andExpect(jsonPath("$.series[0].unit").value("m3"));

        mvc.perform(get("/api/series").param("dataset", dataset)
                        .with(httpBasic(MeasurementFixtures.VIEWER, MeasurementFixtures.VIEWER_PASSWORD)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.content[0].waterConsumption").value(true))
                .andExpect(jsonPath("$.content[0].unit").value("m3"));
    }

    @Test
    void jsonMultipartImportWorks() throws Exception {
        String dataset = MeasurementFixtures.uniqueDatasetName("jsonfile");
        MeasurementFixtures.importCsv(mvc, mapper, dataset, MeasurementFixtures.dailyCsv(START, 3));
        String json = """
                {"variables": ["flow"], "data": [
                   {"timestamp": "2021-01-01T00:00:00Z", "values": [10.0]},
                   {"timestamp": "2021-01-02T00:00:00Z", "values": [12.0]}
                ]}""";
        MockMultipartFile file = new MockMultipartFile("file", "flow.json", "application/json",
                json.getBytes(StandardCharsets.UTF_8));
        mvc.perform(multipart("/api/data/import").file(file)
                        .param("datasetName", dataset)
                        .param("datasetKind", "RIVER_DISCHARGE")
                        .param("targetVariable", "flow")
                        .param("unit", "m3/s")
                        .param("frequency", "P1D")
                        .with(httpBasic(MeasurementFixtures.OPERATOR, MeasurementFixtures.OPERATOR_PASSWORD)))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.format").value("JSON"))
                .andExpect(jsonPath("$.insertedRows").value(2));
    }

    @Test
    void invalidColumnSetIsRejected() throws Exception {
        MockMultipartFile file = new MockMultipartFile("file", "bad.csv", "text/csv",
                ("timestamp,Unknown\n2019-11-01,1.0\n")
                        .getBytes(StandardCharsets.UTF_8));
        mvc.perform(multipart("/api/data/import").file(file)
                        .param("datasetName", MeasurementFixtures.uniqueDatasetName("badcolumns"))
                        .param("datasetKind", "RIVER_DISCHARGE")
                        .param("targetVariable", MeasurementFixtures.TARGET)
                        .param("unit", "ft3/s")
                        .param("frequency", "P1D")
                        .with(httpBasic(MeasurementFixtures.OPERATOR, MeasurementFixtures.OPERATOR_PASSWORD)))
                .andExpect(status().isUnprocessableEntity())
                .andExpect(jsonPath("$.code").value("INVALID_IMPORT"))
                .andExpect(jsonPath("$.details.violations[0].field").value("targetVariable"))
                .andExpect(jsonPath("$.details.violations[0].message")
                        .value(org.hamcrest.Matchers.containsString("Available columns")));
        // (the rejected upload never reaches persistence)
    }

    @Test
    void invalidTimestampsMissingValuesAndFrequencyAreRejected() throws Exception {
        String dataset = MeasurementFixtures.uniqueDatasetName("invalid");
        MockMultipartFile badTime = new MockMultipartFile("file", "bad.csv", "text/csv",
                ("timestamp," + MeasurementFixtures.TARGET + "\nnot-a-date,1\n").getBytes(StandardCharsets.UTF_8));
        mvc.perform(multipart("/api/data/import").file(badTime)
                        .param("datasetName", dataset)
                        .param("datasetKind", "RIVER_DISCHARGE")
                        .param("targetVariable", MeasurementFixtures.TARGET)
                        .param("unit", "ft3/s")
                        .param("frequency", "P1D")
                        .with(httpBasic(MeasurementFixtures.OPERATOR, MeasurementFixtures.OPERATOR_PASSWORD)))
                .andExpect(status().isUnprocessableEntity())
                .andExpect(jsonPath("$.details.violations[0].field").value("timestamp"));

        MockMultipartFile missing = new MockMultipartFile("file", "bad2.csv", "text/csv",
                ("timestamp," + MeasurementFixtures.TARGET + "\n2019-11-01,\n").getBytes(StandardCharsets.UTF_8));
        mvc.perform(multipart("/api/data/import").file(missing)
                        .param("datasetName", dataset)
                        .param("datasetKind", "RIVER_DISCHARGE")
                        .param("targetVariable", MeasurementFixtures.TARGET)
                        .param("unit", "ft3/s")
                        .param("frequency", "P1D")
                        .with(httpBasic(MeasurementFixtures.OPERATOR, MeasurementFixtures.OPERATOR_PASSWORD)))
                .andExpect(status().isUnprocessableEntity())
                .andExpect(jsonPath("$.details.violations[0].message")
                        .value(org.hamcrest.Matchers.containsString("Missing value")));

        MockMultipartFile wrongFrequency = new MockMultipartFile("file", "hourly.csv", "text/csv",
                ("timestamp," + MeasurementFixtures.TARGET
                        + "\n2020-01-01T00:00:00Z,1\n2020-01-01T00:30:00Z,2\n").getBytes(StandardCharsets.UTF_8));
        mvc.perform(multipart("/api/data/import").file(wrongFrequency)
                        .param("datasetName", dataset)
                        .param("datasetKind", "RIVER_DISCHARGE")
                        .param("targetVariable", MeasurementFixtures.TARGET)
                        .param("unit", "ft3/s")
                        .param("frequency", "P1D")
                        .param("allowDstGap", "false")
                        .with(httpBasic(MeasurementFixtures.OPERATOR, MeasurementFixtures.OPERATOR_PASSWORD)))
                .andExpect(status().isUnprocessableEntity())
                .andExpect(jsonPath("$.message").value(org.hamcrest.Matchers.containsString("frequency")));

        // Nothing was persisted by any of the rejected uploads.
        mvc.perform(get("/api/series").param("dataset", dataset)
                        .with(httpBasic(MeasurementFixtures.VIEWER, MeasurementFixtures.VIEWER_PASSWORD)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.totalElements").value(0));
    }

    @Test
    void physicalMeaningConflictsAreRefused() throws Exception {
        String dataset = MeasurementFixtures.uniqueDatasetName("guards");
        MeasurementFixtures.importCsv(mvc, mapper, dataset, MeasurementFixtures.dailyCsv(START, 3));

        // A meteorological proxy can never be merged into a hydrological dataset.
        MockMultipartFile mix = new MockMultipartFile("file", "mix.csv", "text/csv",
                ("timestamp," + MeasurementFixtures.TARGET + "\n2019-12-31T00:00:00Z,1\n")
                        .getBytes(StandardCharsets.UTF_8));
        mvc.perform(multipart("/api/data/import").file(mix)
                        .param("datasetName", dataset)
                        .param("datasetKind", "METEOROLOGICAL_PROXY")
                        .param("targetVariable", MeasurementFixtures.TARGET)
                        .param("unit", "ft3/s")
                        .param("frequency", "P1D")
                        .with(httpBasic(MeasurementFixtures.OPERATOR, MeasurementFixtures.OPERATOR_PASSWORD)))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("DATASET_KIND_CONFLICT"));

        // The same series cannot change unit.
        mvc.perform(multipart("/api/data/import").file(mix)
                        .param("datasetName", dataset)
                        .param("datasetKind", "RIVER_DISCHARGE")
                        .param("targetVariable", MeasurementFixtures.TARGET)
                        .param("unit", "m3/s")
                        .param("frequency", "P1D")
                        .with(httpBasic(MeasurementFixtures.OPERATOR, MeasurementFixtures.OPERATOR_PASSWORD)))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("UNIT_CONFLICT"));
    }

    @Test
    void duplicateObservationIsRefusedByTheUniqueConstraint() throws Exception {
        String dataset = MeasurementFixtures.uniqueDatasetName("duplicate");
        String csv = MeasurementFixtures.dailyCsv(START, 3);
        MeasurementFixtures.importCsv(mvc, mapper, dataset, csv);

        MockMultipartFile file = new MockMultipartFile("file", "measurements.csv", "text/csv",
                csv.getBytes(StandardCharsets.UTF_8));
        mvc.perform(multipart("/api/data/import").file(file)
                        .param("datasetName", dataset)
                        .param("datasetKind", "RIVER_DISCHARGE")
                        .param("datasetDescription", "Potomac daily means (test fixture)")
                        .param("targetVariable", MeasurementFixtures.TARGET)
                        .param("unit", "ft3/s")
                        .param("frequency", "P1D")
                        .param("source", "USGS NWIS test fixture")
                        .with(httpBasic(MeasurementFixtures.OPERATOR, MeasurementFixtures.OPERATOR_PASSWORD)))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("DATA_INTEGRITY_VIOLATION"));
    }

    @Test
    void unknownSeriesReturns404() throws Exception {
        mvc.perform(get("/api/series/{id}", java.util.UUID.randomUUID())
                        .with(httpBasic(MeasurementFixtures.VIEWER, MeasurementFixtures.VIEWER_PASSWORD)))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.code").value("RESOURCE_NOT_FOUND"));
    }

    @Test
    void writesRequireOperatorAndReadsRequireAuthentication() throws Exception {
        String dataset = MeasurementFixtures.uniqueDatasetName("security");
        MockMultipartFile file = new MockMultipartFile("file", "s.csv", "text/csv",
                ("timestamp," + MeasurementFixtures.TARGET + "\n2019-11-01,1\n").getBytes(StandardCharsets.UTF_8));

        mvc.perform(multipart("/api/data/import").file(file)
                        .param("datasetName", dataset)
                        .param("datasetKind", "RIVER_DISCHARGE")
                        .param("targetVariable", MeasurementFixtures.TARGET)
                        .param("unit", "ft3/s")
                        .param("frequency", "P1D")
                        .with(httpBasic(MeasurementFixtures.VIEWER, MeasurementFixtures.VIEWER_PASSWORD)))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.code").value("ACCESS_DENIED"));

        mvc.perform(multipart("/api/data/import").file(file)
                        .param("datasetName", dataset)
                        .param("datasetKind", "RIVER_DISCHARGE")
                        .param("targetVariable", MeasurementFixtures.TARGET)
                        .param("unit", "ft3/s")
                        .param("frequency", "P1D")
                        .with(anonymous()))
                .andExpect(status().isUnauthorized());

        // Basic-auth rejections are produced by the container, so only the
        // status is asserted for anonymous callers.
        mvc.perform(get("/api/series")).andExpect(status().isUnauthorized());
    }

    @Test
    @WithMockUser
    void searchWithoutMatchesReturnsAnEmptyPage() throws Exception {
        mvc.perform(get("/api/series").param("search", "no-such-dataset-xyz"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.totalElements").value(0));
    }
    /**
     * Regression: the multivariate vector of one timestamp must carry each
     * variable of the dataset (target = 1000, water temperature = 4), not the
     * target value repeated for every feature. Repeating the target silently
     * destroyed the exogenous signal the LSTM/TCN models were trained on.
     */
    @Test
    void windowRowsCarryEveryVariableOfTheDataset() throws Exception {
        String dataset = MeasurementFixtures.uniqueDatasetName("features");
        ImportResult result = MeasurementFixtures.importCsv(mvc, mapper, dataset,
                MeasurementFixtures.dailyCsv(START, 12));
        String targetSeries = result.series().stream().filter(s -> s.target())
                .findFirst().orElseThrow().id().toString();

        mvc.perform(get("/api/series/{id}/window", targetSeries).param("size", "2")
                        .with(httpBasic(MeasurementFixtures.VIEWER, MeasurementFixtures.VIEWER_PASSWORD)))
                .andExpect(status().isOk())
                // The window is the LATEST observations of the series: the last
                // imported day is index 11 -> 1000 + (11*37)%500 = 1407, temperature 4 + 11%7 = 8.
                .andExpect(jsonPath("$.content[0].features['Discharge (ft3/s)']").value(1370.0))
                .andExpect(jsonPath("$.content[0].features['Water temp (degC)']").value(7.0))
                .andExpect(jsonPath("$.content[1].features['Discharge (ft3/s)']").value(1407.0))
                .andExpect(jsonPath("$.content[1].features['Water temp (degC)']").value(8.0))
                .andExpect(jsonPath("$.content[1].timestamp").value(START.plusSeconds(86400L * 11).toString()));
    }
}
