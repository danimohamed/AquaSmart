package com.aquasmart.measurement.service.imports;

import com.aquasmart.common.error.InvalidImportException;
import org.apache.commons.csv.CSVFormat;
import org.apache.commons.csv.CSVParser;
import org.apache.commons.csv.CSVRecord;

import java.io.IOException;
import java.io.StringReader;
import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.time.format.DateTimeFormatter;
import java.time.format.DateTimeParseException;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.regex.Pattern;

/**
 * Parses measurement CSV files.
 *
 * <p>Layout: the first row is the header. A {@code timestamp} column (also
 * accepted: {@code datetime}, {@code date time}, {@code time}, {@code date}) is
 * required; an optional {@code unit} column documents the unit (USGS exports
 * contain one). Every other column is a numeric variable.</p>
 *
 * <p>Missing values are rejected rather than filled (the importer never
 * interpolates). When the file deliberately contains gaps, use
 * {@link Options#lenient()} so that the incomplete rows are reported as skipped
 * instead of failing the upload.</p>
 *
 * <p>Timestamps are ISO-8601 ({@code 2020-01-01T00:00:00Z},
 * {@code 2020-01-01 00:00:00}) or a plain date ({@code 2020-01-01}, midnight
 * UTC); wall-clock values are stored as UTC.</p>
 */
public final class CsvTableParser {

    private static final Pattern TIME_COLUMN = Pattern.compile(
            "^(timestamp|datetime|date\\s*time|time|date)$", Pattern.CASE_INSENSITIVE);
    private static final Pattern UNIT_COLUMN = Pattern.compile("^unit$", Pattern.CASE_INSENSITIVE);
    private static final List<DateTimeFormatter> DATE_TIME_FORMATS = List.of(
            DateTimeFormatter.ISO_LOCAL_DATE_TIME,
            DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss", Locale.ROOT),
            DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm", Locale.ROOT),
            DateTimeFormatter.ofPattern("yyyy/MM/dd HH:mm:ss", Locale.ROOT),
            DateTimeFormatter.ofPattern("yyyy/MM/dd HH:mm", Locale.ROOT));

    /**
     * @param skipRowsWithMissingValues count a row that has an empty value as
     *                                  skipped instead of rejecting the file
     */
    public record Options(boolean skipRowsWithMissingValues) {

        public static final Options STRICT = new Options(false);

        public static Options lenient() {
            return new Options(true);
        }
    }

    private CsvTableParser() {
    }

    public static ParsedTable parse(String content) {
        return parse(content, Options.STRICT);
    }

    public static ParsedTable parse(String content, Options options) {
        if (content == null || content.isBlank()) {
            throw new InvalidImportException("The uploaded CSV file is empty", Map.of("violations", List.of()));
        }
        try (CSVParser parser = CSVFormat.DEFAULT.builder()
                .setHeader()
                .setSkipHeaderRecord(true)
                .setIgnoreEmptyLines(true)
                .setTrim(true)
                .build()
                .parse(new StringReader(stripUtf8Bom(content)))) {

            Map<String, Integer> headers = parser.getHeaderMap();
            if (headers == null || headers.isEmpty()) {
                throw violation(0, "header", "The CSV file has no header row");
            }
            int timeIndex = -1;
            int unitIndex = -1;
            List<String> variables = new ArrayList<>();
            for (Map.Entry<String, Integer> entry : headers.entrySet()) {
                String name = entry.getKey().trim();
                if (timeIndex < 0 && TIME_COLUMN.matcher(name).matches()) {
                    timeIndex = entry.getValue();
                } else if (unitIndex < 0 && UNIT_COLUMN.matcher(name).matches()) {
                    unitIndex = entry.getValue();
                } else if (!name.isBlank()) {
                    variables.add(name);
                }
            }
            if (timeIndex < 0) {
                throw violation(0, "timestamp",
                        "No timestamp column found. Expected one of: timestamp, datetime, date time, time, date. "
                                + "Found: " + headers.keySet());
            }
            if (variables.isEmpty()) {
                throw violation(0, "columns",
                        "No measurement column found besides the timestamp. Found: " + headers.keySet());
            }

            List<ParsedTable.Row> rows = new ArrayList<>();
            List<ParsedTable.Row> skippedRows = new ArrayList<>();
            List<MeasurementValidator.ImportViolation> violations = new ArrayList<>();
            Set<Instant> seen = new LinkedHashSet<>();
            Set<String> declaredUnits = new LinkedHashSet<>();
            for (CSVRecord record : parser) {
                int line = (int) record.getRecordNumber() + 1;
                if (unitIndex >= 0) {
                    String unit = record.get(unitIndex).trim();
                    if (!unit.isEmpty() && !unit.equalsIgnoreCase("na")) {
                        declaredUnits.add(unit);
                    }
                }
                Instant ts = parseTimestamp(record.get(timeIndex), line, violations);
                double[] values = new double[variables.size()];
                List<MeasurementValidator.ImportViolation> missing = new ArrayList<>();
                for (int v = 0; v < variables.size(); v++) {
                    String raw = record.get(headers.get(variables.get(v))).trim();
                    List<MeasurementValidator.ImportViolation> sink = raw.isEmpty() ? missing : violations;
                    values[v] = parseValue(raw, variables.get(v), line, sink);
                }
                if (ts == null) {
                    continue;
                }
                if (!seen.add(ts)) {
                    violations.add(new MeasurementValidator.ImportViolation(line, "timestamp",
                            "Duplicate timestamp " + ts));
                    continue;
                }
                if (!missing.isEmpty() && options.skipRowsWithMissingValues()) {
                    skippedRows.add(new ParsedTable.Row(line, ts, values));
                    continue;
                }
                violations.addAll(missing);
                rows.add(new ParsedTable.Row(line, ts, values));
            }
            if (!violations.isEmpty()) {
                throw new InvalidImportException(violations.size() + " invalid row(s) in the CSV file",
                        Map.of("violations", violations.subList(0,
                                Math.min(violations.size(), MeasurementValidator.MAX_REPORTED_VIOLATIONS))));
            }
            sortAndCheck(rows);
            Map<String, ParsedTable.ColumnType> types = new LinkedHashMap<>();
            return new ParsedTable(variables, rows, types, unitIndex, new ArrayList<>(declaredUnits),
                    skippedRows, skippedRows.size());
        } catch (IOException | IllegalStateException ex) {
            throw new InvalidImportException("The CSV file could not be parsed: " + ex.getMessage(),
                    Map.of("violations", List.of()));
        }
    }

    static double parseValue(String raw, String column, int line,
                             List<MeasurementValidator.ImportViolation> violations) {
        String normalised = raw.replace('\u2212', '-');
        if (normalised.isEmpty() || normalised.equalsIgnoreCase("na") || normalised.equalsIgnoreCase("nan")
                || normalised.equals("null")) {
            violations.add(new MeasurementValidator.ImportViolation(line, column,
                    "Missing value: every observation must be present (no interpolation is performed on import)"));
            return Double.NaN;
        }
        try {
            double value = Double.parseDouble(normalised);
            if (!Double.isFinite(value)) {
                violations.add(new MeasurementValidator.ImportViolation(line, column,
                        "Value is not a finite number: " + raw));
            }
            return value;
        } catch (NumberFormatException ex) {
            violations.add(new MeasurementValidator.ImportViolation(line, column,
                    "Value is not numeric: '" + raw + "'"));
            return Double.NaN;
        }
    }

    static Instant parseTimestamp(String raw, int line,
                                  List<MeasurementValidator.ImportViolation> violations) {
        String value = raw == null ? "" : raw.trim();
        if (value.isEmpty()) {
            violations.add(new MeasurementValidator.ImportViolation(line, "timestamp", "Missing timestamp"));
            return null;
        }
        try {
            return OffsetDateTime.parse(value).toInstant();
        } catch (DateTimeParseException ignored) {
            // fall through to local formats
        }
        for (DateTimeFormatter format : DATE_TIME_FORMATS) {
            try {
                return LocalDateTime.parse(value, format).toInstant(ZoneOffset.UTC);
            } catch (DateTimeParseException ignored) {
                // try next format
            }
        }
        try {
            return LocalDate.parse(value).atStartOfDay().toInstant(ZoneOffset.UTC);
        } catch (DateTimeParseException ignored) {
            violations.add(new MeasurementValidator.ImportViolation(line, "timestamp",
                    "Invalid timestamp '" + value + "' (expected ISO-8601, e.g. 2020-01-01T00:00:00Z)"));
            return null;
        }
    }

    static void sortAndCheck(List<ParsedTable.Row> rows) {
        if (rows.isEmpty()) {
            throw violation(0, "rows", "The file contains no observations");
        }
        for (int i = 1; i < rows.size(); i++) {
            if (rows.get(i).timestamp().isBefore(rows.get(i - 1).timestamp())) {
                // Deterministic repair: chronological order is required by every
                // downstream consumer, so the rows are sorted instead of failing.
                rows.sort(java.util.Comparator.comparing(ParsedTable.Row::timestamp));
                return;
            }
        }
    }

    private static InvalidImportException violation(int line, String field, String message) {
        return new InvalidImportException(message,
                Map.of("violations", List.of(new MeasurementValidator.ImportViolation(line, field, message))));
    }

    private static String stripUtf8Bom(String content) {
        return content.startsWith("\uFEFF") ? content.substring(1) : content;
    }
}
