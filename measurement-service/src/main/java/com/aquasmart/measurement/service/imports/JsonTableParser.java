package com.aquasmart.measurement.service.imports;

import com.aquasmart.common.error.InvalidImportException;
import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;

import java.time.Instant;
import java.util.ArrayList;
import java.util.Iterator;
import java.util.LinkedHashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * Parses measurement JSON documents.
 *
 * <p>Two layouts are accepted:</p>
 * <pre>
 * {"rows": [{"timestamp": "2018-08-18T00:00:00Z", "discharge": 11800.0, "waterTemp": 24.1}]}
 *
 * {"variables": ["discharge", "waterTemp"],
 *  "data": [{"timestamp": "2018-08-18T00:00:00Z", "values": [11800.0, 24.1]}]}
 * </pre>
 */
public final class JsonTableParser {

    private JsonTableParser() {
    }

    public static ParsedTable parse(String content, ObjectMapper mapper) {
        if (content == null || content.isBlank()) {
            throw new InvalidImportException("The uploaded JSON payload is empty", Map.of("violations", List.of()));
        }
        JsonNode root;
        try {
            root = mapper.readTree(content);
        } catch (JsonProcessingException ex) {
            throw new InvalidImportException("The JSON payload is not valid JSON: " + ex.getOriginalMessage(),
                    Map.of("violations", List.of()));
        }
        if (root == null || !root.isObject()) {
            throw new InvalidImportException("The JSON payload must be an object", Map.of("violations", List.of()));
        }

        List<MeasurementValidator.ImportViolation> violations = new ArrayList<>();
        List<String> variables = new ArrayList<>();
        JsonNode valuesArray = root.path("variables");
        if (valuesArray.isArray() && !valuesArray.isEmpty()) {
            valuesArray.forEach(node -> variables.add(node.asText()));
        }

        List<ParsedTable.Row> rows = new ArrayList<>();
        Set<Instant> seen = new LinkedHashSet<>();
        JsonNode data = root.has("rows") ? root.get("rows") : root.get("data");
        if (data == null || !data.isArray() || data.isEmpty()) {
            throw new InvalidImportException("The JSON payload must contain a non-empty 'rows' or 'data' array",
                    Map.of("violations", List.of()));
        }

        for (int i = 0; i < data.size(); i++) {
            JsonNode item = data.get(i);
            int line = i + 1;
            if (!item.isObject()) {
                violations.add(new MeasurementValidator.ImportViolation(line, "row", "Row must be an object"));
                continue;
            }
            JsonNode tsNode = item.has("timestamp") ? item.get("timestamp") : item.get("time");
            Instant ts = tsNode == null || tsNode.isNull() ? null
                    : CsvTableParser.parseTimestamp(tsNode.asText(), line, violations);
            if (ts != null && !seen.add(ts)) {
                violations.add(new MeasurementValidator.ImportViolation(line, "timestamp",
                        "Duplicate timestamp " + ts));
                ts = null;
            }

            double[] values;
            if (!variables.isEmpty() && item.has("values")) {
                JsonNode arr = item.get("values");
                values = new double[variables.size()];
                if (!arr.isArray() || arr.size() != variables.size()) {
                    violations.add(new MeasurementValidator.ImportViolation(line, "values",
                            "Expected " + variables.size() + " values (one per variable)"));
                    continue;
                }
                for (int v = 0; v < variables.size(); v++) {
                    values[v] = asDouble(arr.get(v), variables.get(v), line, violations);
                }
            } else {
                Map<String, Double> numeric = new LinkedHashMap<>();
                Iterator<Map.Entry<String, JsonNode>> fields = item.fields();
                while (fields.hasNext()) {
                    Map.Entry<String, JsonNode> field = fields.next();
                    String name = field.getKey();
                    if (name.equalsIgnoreCase("timestamp") || name.equalsIgnoreCase("time")) {
                        continue;
                    }
                    if (field.getValue().isNumber()) {
                        numeric.put(name, field.getValue().asDouble());
                    } else if (field.getValue().isNull()) {
                        violations.add(new MeasurementValidator.ImportViolation(line, name,
                                "Missing value: every observation must be present"));
                    } else {
                        violations.add(new MeasurementValidator.ImportViolation(line, name,
                                "Value is not numeric: '" + field.getValue().asText() + "'"));
                    }
                }
                if (variables.isEmpty()) {
                    variables.addAll(numeric.keySet());
                } else if (!numeric.keySet().equals(new LinkedHashSet<>(variables))) {
                    violations.add(new MeasurementValidator.ImportViolation(line, "row",
                            "Row fields " + numeric.keySet() + " do not match the variable list " + variables));
                }
                values = new double[variables.size()];
                for (int v = 0; v < variables.size(); v++) {
                    Double value = numeric.get(variables.get(v));
                    values[v] = value == null ? Double.NaN : value;
                }
            }
            if (ts != null) {
                rows.add(new ParsedTable.Row(line, ts, values));
            }
        }
        if (variables.isEmpty()) {
            throw new InvalidImportException("No numeric variable found in the JSON rows",
                    Map.of("violations", List.of()));
        }
        if (!violations.isEmpty()) {
            throw new InvalidImportException(violations.size() + " invalid row(s) in the JSON payload",
                    Map.of("violations", violations));
        }
        CsvTableParser.sortAndCheck(rows);
        return new ParsedTable(variables, rows, Map.of());
    }

    private static double asDouble(JsonNode node, String variable, int line,
                                   List<MeasurementValidator.ImportViolation> violations) {
        if (node == null || node.isNull()) {
            violations.add(new MeasurementValidator.ImportViolation(line, variable,
                    "Missing value: every observation must be present"));
            return Double.NaN;
        }
        if (node.isNumber()) {
            return node.asDouble();
        }
        return CsvTableParser.parseValue(node.asText(), variable, line, violations);
    }
}
