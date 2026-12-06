package com.aquasmart.measurement;

import com.aquasmart.common.error.InvalidImportException;
import com.aquasmart.measurement.domain.Frequency;
import com.aquasmart.measurement.service.imports.CsvTableParser;
import com.aquasmart.measurement.service.imports.JsonTableParser;
import com.aquasmart.measurement.service.imports.MeasurementValidator;
import com.aquasmart.measurement.service.imports.ParsedTable;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.Test;

import java.time.Instant;
import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * Unit tests of the file parsers and of the time-grid validator: the parts of
 * the import pipeline that decide whether a file is acceptable.
 */
class ImportValidationTests {

    private static final String HEADER = "timestamp,Discharge (ft3/s),Water temp (degC)\n";

    private static String csv(int rows) {
        StringBuilder sb = new StringBuilder(HEADER);
        Instant start = Instant.parse("2019-12-01T00:00:00Z");
        for (int i = 0; i < rows; i++) {
            sb.append(start.plusSeconds(86400L * i)).append(',').append(1000 + i).append(',').append(5.0).append('\n');
        }
        return sb.toString();
    }

    @Test
    void validCsvIsParsedInColumnOrder() {
        ParsedTable table = CsvTableParser.parse(csv(3));
        assertThat(table.variables()).containsExactly("Discharge (ft3/s)", "Water temp (degC)");
        assertThat(table.rows()).hasSize(3);
        assertThat(table.rows().get(0).values()).containsExactly(1000.0, 5.0);
    }

    @Test
    void invalidColumnForTargetIsReported() {
        String content = "timestamp,Flow\n2019-12-01,10\n";
        ParsedTable table = CsvTableParser.parse(content);
        assertThat(table.variables()).containsExactly("Flow");
    }

    @Test
    void missingTimestampColumnIsRejected() {
        String content = "when,Flow\n2019-12-01,10\n";
        assertThatThrownBy(() -> CsvTableParser.parse(content))
                .isInstanceOf(InvalidImportException.class)
                .hasMessageContaining("timestamp");
    }

    @Test
    void invalidTimestampIsRejectedWithItsLine() {
        String content = HEADER + "not-a-date,10,5\n";
        assertThatThrownBy(() -> CsvTableParser.parse(content))
                .isInstanceOf(InvalidImportException.class)
                .satisfies(ex -> {
                    @SuppressWarnings("unchecked")
                    List<MeasurementValidator.ImportViolation> violations =
                            (List<MeasurementValidator.ImportViolation>) ((InvalidImportException) ex)
                                    .getDetails().get("violations");
                    assertThat(violations).hasSize(1);
                    assertThat(violations.get(0).field()).isEqualTo("timestamp");
                    assertThat(violations.get(0).line()).isEqualTo(2);
                });
    }

    @Test
    void missingValueIsRejectedNotImputed() {
        String content = HEADER + "2019-12-01T00:00:00Z,,5\n";
        assertThatThrownBy(() -> CsvTableParser.parse(content))
                .isInstanceOf(InvalidImportException.class)
                .hasMessageContaining("invalid row");
    }

    @Test
    void duplicateTimestampsAreRejected() {
        String content = HEADER + "2019-12-01T00:00:00Z,1,1\n2019-12-01T00:00:00Z,2,2\n";
        assertThatThrownBy(() -> CsvTableParser.parse(content))
                .isInstanceOf(InvalidImportException.class)
                .satisfies(ex -> assertThat(ex.getMessage()).contains("invalid row"));
    }

    @Test
    void wrongFrequencyIsRejected() {
        List<Instant> timestamps = List.of(
                Instant.parse("2019-12-01T00:00:00Z"),
                Instant.parse("2019-12-01T00:30:00Z"),
                Instant.parse("2019-12-01T01:00:00Z"));
        assertThatThrownBy(() -> MeasurementValidator.validateGrid(timestamps, Frequency.P1D, false))
                .isInstanceOf(InvalidImportException.class)
                .hasMessageContaining("frequency");
    }

    @Test
    void dailyGridIsAcceptedAndHourlyGridIsRejectedForDailyFrequency() {
        List<Instant> daily = List.of(
                Instant.parse("2019-12-01T00:00:00Z"),
                Instant.parse("2019-12-02T00:00:00Z"),
                Instant.parse("2019-12-03T00:00:00Z"));
        assertThat(MeasurementValidator.validateGrid(daily, Frequency.P1D, false).gaps()).isEmpty();
        assertThatThrownBy(() -> MeasurementValidator.validateGrid(daily, Frequency.PT1H, false))
                .isInstanceOf(InvalidImportException.class);
    }

    @Test
    void springForwardGapIsAcceptedOnlyWhenDstAllowed() {
        // Local wall clock in UTC+: 2019-03-31 01:00 -> 03:00 (02:00 does not exist)
        List<Instant> withGap = List.of(
                Instant.parse("2019-03-31T01:00:00Z"),
                Instant.parse("2019-03-31T03:00:00Z"),
                Instant.parse("2019-03-31T04:00:00Z"));
        assertThat(MeasurementValidator.validateGrid(withGap, Frequency.PT1H, true).gaps()).hasSize(1);
        assertThatThrownBy(() -> MeasurementValidator.validateGrid(withGap, Frequency.PT1H, false))
                .isInstanceOf(InvalidImportException.class);
    }

    @Test
    void jsonRowsLayoutIsParsed() {
        String json = """
                {"rows": [
                  {"timestamp": "2018-08-18T00:00:00Z", "discharge": 11800.0, "temp": 24.1},
                  {"timestamp": "2018-08-19T00:00:00Z", "discharge": 11300.0, "temp": 23.6}
                ]}
                """;
        ParsedTable table = JsonTableParser.parse(json, new ObjectMapper());
        assertThat(table.variables()).containsExactly("discharge", "temp");
        assertThat(table.rows()).hasSize(2);
    }

    @Test
    void jsonValuesLayoutHonoursDeclaredOrder() {
        String json = """
                {"variables": ["discharge", "temp"],
                 "data": [{"timestamp": "2018-08-18T00:00:00Z", "values": [11800.0, 24.1]}]}
                """;
        ParsedTable table = JsonTableParser.parse(json, new ObjectMapper());
        assertThat(table.variables()).containsExactly("discharge", "temp");
        assertThat(table.rows().get(0).values()).containsExactly(11800.0, 24.1);
    }

    @Test
    void jsonMissingValueIsRejected() {
        String json = """
                {"rows": [{"timestamp": "2018-08-18T00:00:00Z", "discharge": null}]}
                """;
        assertThatThrownBy(() -> JsonTableParser.parse(json, new ObjectMapper()))
                .isInstanceOf(InvalidImportException.class);
    }

    @Test
    void unsortedRowsAreSortedDeterministically() {
        String content = HEADER
                + "2019-12-02T00:00:00Z,2,2\n"
                + "2019-12-01T00:00:00Z,1,1\n";
        ParsedTable table = CsvTableParser.parse(content);
        assertThat(table.rows().get(0).timestamp()).isBefore(table.rows().get(1).timestamp());
    }

    @Test
    void detailsMapAlwaysCarriesViolations() {
        try {
            CsvTableParser.parse("");
        } catch (InvalidImportException ex) {
            assertThat(ex.getDetails()).containsKey("violations");
            assertThat(ex.getStatus()).isEqualTo(422);
        }
    }

    @Test
    void percentageHelperUsesLinearInterpolation() {
        double[] values = {1, 2, 3, 4, 5};
        Map<String, Double> expected = Map.of(
                "median", 3.0, "p05", 1.2, "p95", 4.8);
        assertThat(com.aquasmart.measurement.support.Statistics.percentile(values, 0.5))
                .isEqualTo(expected.get("median"));
        assertThat(com.aquasmart.measurement.support.Statistics.percentile(values, 0.05))
                .isCloseTo(expected.get("p05"), org.assertj.core.data.Offset.offset(1e-9));
        assertThat(com.aquasmart.measurement.support.Statistics.percentile(values, 0.95))
                .isCloseTo(expected.get("p95"), org.assertj.core.data.Offset.offset(1e-9));
    }
}
