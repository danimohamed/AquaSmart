package com.aquasmart.common.api;

import com.aquasmart.common.error.InvalidQueryException;

import java.util.Locale;
import java.util.Set;

/**
 * The closed vocabulary of physical meanings a measurement series can carry.
 *
 * <p>These datasets are never interchangeable: only {@link #WATER_CONSUMPTION}
 * measures real demand in m³; {@link #RIVER_DISCHARGE} is a hydrological
 * observation in ft³/s; {@link #METEOROLOGICAL_PROXY} is a meteorological proxy
 * (°C) that must never be presented as water data.</p>
 */
public enum DatasetKind {

    WATER_CONSUMPTION(false, "Water consumption (real supply network)"),
    RIVER_DISCHARGE(false, "Hydrological observation (river discharge)"),
    METEOROLOGICAL_PROXY(true, "Meteorological proxy (not water data)");

    private final boolean proxy;
    private final String label;

    DatasetKind(boolean proxy, String label) {
        this.proxy = proxy;
        this.label = label;
    }

    public boolean isProxy() {
        return proxy;
    }

    public String label() {
        return label;
    }

    public static DatasetKind fromSlug(String value) {
        if (value == null || value.isBlank()) {
            throw new InvalidQueryException("datasetKind is required (one of " + slugs() + ")");
        }
        try {
            return DatasetKind.valueOf(value.trim().toUpperCase(Locale.ROOT));
        } catch (IllegalArgumentException ex) {
            throw new InvalidQueryException("Unknown datasetKind '" + value + "'. Allowed values: " + slugs());
        }
    }

    public static Set<String> slugs() {
        return Set.of("WATER_CONSUMPTION", "RIVER_DISCHARGE", "METEOROLOGICAL_PROXY");
    }
}
