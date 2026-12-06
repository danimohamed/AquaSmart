import { describe, expect, it } from "vitest";

import { formatCompactCount, formatCount, formatExact, formatLatency, formatNumber, formatPercent, formatWithUnit } from "../src/lib/format";
import { formatDate, formatDay, formatRelative, formatTime, toIsoInstant } from "../src/lib/datetime";
import { datasetKey, datasetKindInfo } from "../src/lib/dataset";

describe("formatNumber", () => {
  it("scales decimals with magnitude", () => {
    expect(formatNumber(0)).toBe("0");
    expect(formatNumber(0.003412)).toBe("0.0034");
    expect(formatNumber(0.5123)).toBe("0.512");
    expect(formatNumber(12.3456)).toBe("12.35");
    expect(formatNumber(1573.6429)).toBe("1,573.6");
    expect(formatNumber(15535.5823)).toBe("15,536");
  });

  it("renders missing values as an em dash, never as zero", () => {
    expect(formatNumber(null)).toBe("—");
    expect(formatNumber(undefined)).toBe("—");
    expect(formatNumber(Number.NaN)).toBe("—");
  });

  it("keeps negative values and exact tables", () => {
    expect(formatNumber(-4.2)).toBe("-4.20");
    expect(formatExact(1234.5678901)).toBe("1,234.56789");
  });

  it("appends the API unit verbatim", () => {
    expect(formatWithUnit(1234.56, "ft³/s")).toBe("1,234.6 ft³/s");
    expect(formatWithUnit(18.2, "°C")).toBe("18.20 °C");
    expect(formatWithUnit(null, "m³")).toBe("—");
  });

  it("formats counts, compact counts and latency", () => {
    expect(formatCount(3652)).toBe("3,652");
    expect(formatCompactCount(4200)).toBe("4,200");
    expect(formatCompactCount(12_400)).toBe("12.4K");
    expect(formatLatency(0.232)).toBe("0.232 ms");
    expect(formatLatency(12.456)).toBe("12.46 ms");
    expect(formatLatency(1250.4)).toBe("1,250 ms");
    expect(formatLatency(null)).toBe("—");
    expect(formatPercent(95.19395)).toBe("95.19 %");
  });
});

describe("formatDate", () => {
  it("shows UTC instants with an explicit timezone label", () => {
    expect(formatDate("2019-12-31T00:00:00Z")).toBe("31 Dec 2019 00:00 UTC");
    expect(formatTime("2021-04-01T23:05:09Z")).toBe("23:05:09 UTC");
    expect(formatDay("2016-01-01T00:00:00Z")).toBe("01 Jan 2016");
  });

  it("rejects nothing silently: invalid input renders an em dash", () => {
    expect(formatDate(null)).toBe("—");
    expect(formatDate("not-a-date")).toBe("—");
  });

  it("formats relative ages", () => {
    const now = new Date("2026-12-04T12:00:00Z");
    expect(formatRelative("2026-12-04T11:59:58Z", now)).toBe("just now");
    expect(formatRelative("2026-12-04T11:30:00Z", now)).toBe("30 min ago");
    expect(formatRelative("2026-12-04T09:00:00Z", now)).toBe("3 h ago");
    expect(formatRelative("2026-12-01T12:00:00Z", now)).toBe("3 d ago");
  });
});

describe("toIsoInstant", () => {
  it("turns a calendar day into midnight UTC and passes instants through", () => {
    expect(toIsoInstant("2020-01-15")).toBe("2020-01-15T00:00:00.000Z");
    expect(toIsoInstant("2020-01-15T06:30:00Z")).toBe("2020-01-15T06:30:00.000Z");
    expect(toIsoInstant("")).toBeNull();
  });
});

describe("datasetKey", () => {
  it("maps the training dataset names to model keys", () => {
    expect(datasetKey("Hourly Water Demand of a Mixed District (KIT / Siemens AG)")).toBe("instructor");
    expect(datasetKey("USGS NWIS — Potomac River at Little Falls (01646500)")).toBe("usgs");
    expect(datasetKey("Jena Climate (MPI-BGC)")).toBe("jena");
    expect(datasetKey("Reservoir level sensor #4")).toBeNull();
    expect(datasetKey(null)).toBeNull();
  });

  it("labels each kind and flags the meteorological proxy", () => {
    expect(datasetKindInfo("WATER_CONSUMPTION").badge).toBe("m³ water consumption");
    expect(datasetKindInfo("RIVER_DISCHARGE").badge).toBe("ft³/s river discharge");
    expect(datasetKindInfo("METEOROLOGICAL_PROXY").proxy).toBe(true);
    expect(datasetKindInfo("METEOROLOGICAL_PROXY").badge).toMatch(/not water/);
    expect(datasetKindInfo(undefined).badge).toBe("unknown dataset kind");
  });
});
