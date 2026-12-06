package com.aquasmart.measurement.service.imports;

import java.time.Instant;
import java.util.List;
import java.util.Map;

/**
 * Normalised content of an uploaded measurement file, independent of whether it
 * was CSV or JSON: one timestamp per row (sorted, strictly increasing), one
 * value per declared variable (in {@code variables} order), and the rows that
 * were deliberately excluded because of missing values.
 *
 * @param unitColumnIndex index of a {@code unit} column in the source file, or -1
 * @param declaredUnits   distinct units documented by the {@code unit} column
 * @param skippedRows     rows dropped on request because of missing values
 * @param skippedRowCount number of such rows
 */
public record ParsedTable(
        List<String> variables,
        List<Row> rows,
        Map<String, ColumnType> columnTypes,
        int unitColumnIndex,
        List<String> declaredUnits,
        List<Row> skippedRows,
        int skippedRowCount) {

    public enum ColumnType {
        NUMERIC, TEXT
    }

    /**
     * @param line 1-based line number used in error messages and reports
     */
    public record Row(int line, Instant timestamp, double[] values) {
    }

    /**
     * Strict parse without skipped rows.
     */
    public ParsedTable(List<String> variables, List<Row> rows) {
        this(variables, rows, Map.of(), -1, List.of(), List.of(), 0);
    }

    /**
     * Parser output that also carries the column types and the rows skipped on
     * request (JSON keeps every value, so no skipped rows).
     */
    public ParsedTable(List<String> variables, List<Row> rows, Map<String, ColumnType> columnTypes) {
        this(variables, rows, columnTypes, -1, List.of(), List.of(), 0);
    }

    public double maxAbsValue() {
        double max = 0d;
        for (Row row : rows) {
            for (double v : row.values()) {
                max = Math.max(max, Math.abs(v));
            }
        }
        return max;
    }
}
