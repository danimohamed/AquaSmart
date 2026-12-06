package com.aquasmart.measurement;

import com.aquasmart.measurement.api.dto.ImportResult;
import org.springframework.mock.web.MockMultipartFile;
import org.springframework.test.web.servlet.MockMvc;

import java.nio.charset.StandardCharsets;
import java.time.Instant;

import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.httpBasic;

/**
 * Shared fixtures for the measurement tests. Every scenario uses its own
 * dataset name and time span so that tests never depend on execution order
 * (the unique constraint on (series, timestamp) must not be hit accidentally).
 */
final class MeasurementFixtures {

    static final String TARGET = "Discharge (ft3/s)";
    static final String OPERATOR = "operator";
    static final String OPERATOR_PASSWORD = "operator";
    static final String VIEWER = "tester";
    static final String VIEWER_PASSWORD = "tester";

    private MeasurementFixtures() {
    }

    /** A daily series with {@code days} rows starting at {@code start}. */
    static String dailyCsv(Instant start, int days) {
        StringBuilder sb = new StringBuilder("timestamp,Discharge (ft3/s),Water temp (degC)\n");
        for (int i = 0; i < days; i++) {
            sb.append(start.plusSeconds(86400L * i)).append(',')
                    .append(1000 + (i * 37) % 500).append(',')
                    .append(4.0 + (i % 7)).append('\n');
        }
        return sb.toString();
    }

    static String uniqueDatasetName(String scenario) {
        return "TEST " + scenario + " " + java.util.UUID.randomUUID();
    }

    /** Imports {@code csv} through the REST API as OPERATOR and returns the result. */
    static ImportResult importCsv(MockMvc mvc, com.fasterxml.jackson.databind.ObjectMapper mapper,
                                  String datasetName, String csv) throws Exception {
        MockMultipartFile file = new MockMultipartFile("file", "measurements.csv", "text/csv",
                csv.getBytes(StandardCharsets.UTF_8));
        String body = mvc.perform(org.springframework.test.web.servlet.request.MockMvcRequestBuilders
                        .multipart("/api/data/import")
                        .file(file)
                        .param("datasetName", datasetName)
                        .param("datasetKind", "RIVER_DISCHARGE")
                        .param("datasetDescription", "Potomac daily means (test fixture)")
                        .param("targetVariable", TARGET)
                        .param("unit", "ft3/s")
                        .param("frequency", "P1D")
                        .param("source", "USGS NWIS test fixture")
                        .with(httpBasic(OPERATOR, OPERATOR_PASSWORD)))
                .andReturn().getResponse().getContentAsString(StandardCharsets.UTF_8);
        return mapper.readValue(body, ImportResult.class);
    }
}
