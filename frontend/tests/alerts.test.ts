import { describe, expect, it } from "vitest";

import {
  alertHeadline,
  SEVERITY_ROW,
  SEVERITY_STYLE,
  severityClass,
  severityLabel,
  sourceClass,
  STATUS_STYLE,
  statusClass,
} from "../src/lib/alert-style";
import { draftFromRule, EMPTY_RULE, toRuleRequest, validateRule } from "../src/lib/rule-form";
import type { AlertRule } from "../src/api/types";

describe("alert severity and source mapping", () => {
  it("maps severities to a class and keeps the word for non-colour meaning", () => {
    expect(severityClass("CRITICAL")).toBe("critical");
    expect(severityClass("WARNING")).toBe("warning");
    expect(severityClass("INFO")).toBe("info");
    expect(severityClass("everything-else")).toBe("info");
    expect(severityLabel("CRITICAL")).toBe("CRITICAL");
    expect(severityLabel(undefined)).toBe("INFO");
  });

  it("uses distinct visual tokens per severity", () => {
    const critical = SEVERITY_STYLE.critical;
    const warning = SEVERITY_STYLE.warning;
    expect(critical).not.toBe(warning);
    expect(SEVERITY_ROW.critical).toContain("danger");
    expect(SEVERITY_ROW.warning).toContain("warning");
  });

  it("distinguishes measurement violations from forecast warnings", () => {
    expect(sourceClass("MEASUREMENT")).toBe("measurement");
    expect(sourceClass("FORECAST")).toBe("forecast");
    expect(alertHeadline({ eventSource: "FORECAST", direction: "ABOVE", unit: "ft³/s", observedValue: 12000, thresholdValue: 10000, severity: "WARNING" })).toMatch(/Forecast.*predicted/);
    expect(alertHeadline({ eventSource: "MEASUREMENT", direction: "BELOW", unit: "m³", observedValue: 10, thresholdValue: 20, severity: "CRITICAL" })).toMatch(/Measured value below/);
  });

  it("maps statuses to distinct chips", () => {
    expect(statusClass("ACTIVE")).toBe("active");
    expect(statusClass("ACKNOWLEDGED")).toBe("acknowledged");
    expect(statusClass("RESOLVED")).toBe("resolved");
    expect(new Set(Object.values(STATUS_STYLE)).size).toBe(3);
  });
});

describe("rule form", () => {
  it("requires a series, at least one threshold and ordered bounds", () => {
    const errors = validateRule(EMPTY_RULE);
    expect(errors.seriesId).toBeDefined();
    expect(errors.unit).toBeDefined();
    expect(errors.upperCritical).toMatch(/at least one threshold/);
  });

  it("enforces the server bounds ordering", () => {
    const errors = validateRule({
      ...EMPTY_RULE,
      seriesId: "s1",
      datasetKind: "RIVER_DISCHARGE",
      unit: "ft³/s",
      upperWarning: "20",
      upperCritical: "10",
      lowerWarning: "5",
      lowerCritical: "6",
    });
    expect(errors.upperWarning).toMatch(/strictly below the upper critical/);
    expect(errors.lowerCritical).toMatch(/strictly below the lower warning/);
  });

  it("validates notification channels", () => {
    expect(validateRule({ ...EMPTY_RULE, seriesId: "s", datasetKind: "RIVER_DISCHARGE", unit: "x", upperCritical: "10", notifyWebhook: "ftp://x" }).notifyWebhook).toMatch(/http/);
    expect(validateRule({ ...EMPTY_RULE, seriesId: "s", datasetKind: "RIVER_DISCHARGE", unit: "x", upperCritical: "10", notifyEmail: "nope" }).notifyEmail).toBeDefined();
    expect(validateRule({ ...EMPTY_RULE, seriesId: "s", datasetKind: "RIVER_DISCHARGE", unit: "x", upperCritical: "10", notifyConsole: false }).notifyWebhook).toMatch(/at least one notification channel/);
  });

  it("serialises a valid rule exactly as the API expects", () => {
    const request = toRuleRequest({
      ...EMPTY_RULE,
      seriesId: "s1",
      datasetKind: "WATER_CONSUMPTION",
      metric: "FORECAST",
      unit: "m³",
      upperWarning: "3000",
      sustainedPoints: "3",
    });
    expect(request).toMatchObject({
      seriesId: "s1",
      datasetKind: "WATER_CONSUMPTION",
      metric: "FORECAST",
      eventSource: "FORECAST",
      upperWarning: 3000,
      upperCritical: null,
      sustainedPoints: 3,
      unit: "m³",
      notifyWebhook: null,
    });
  });

  it("round-trips an existing rule into the editor draft", () => {
    const rule: AlertRule = {
      id: "r1",
      seriesId: "s1",
      seriesLabel: "Consumption — KIT",
      datasetKind: "WATER_CONSUMPTION",
      metric: "MEASUREMENT",
      eventSource: "MEASUREMENT",
      upperWarning: 3000,
      upperCritical: 3500.5,
      lowerWarning: null,
      lowerCritical: null,
      severity: "CRITICAL",
      sustainedPoints: 2,
      unit: "m³",
      evaluationIntervalMinutes: null,
      notifyConsole: true,
      notifyWebhook: null,
      notifyEmail: "ops@example.org",
      enabled: false,
      createdAt: null,
      updatedAt: null,
    };
    const draft = draftFromRule(rule);
    expect(draft.upperCritical).toBe("3500.5");
    expect(draft.lowerWarning).toBe("");
    expect(draft.enabled).toBe(false);
    expect(validateRule(draft)).toEqual({});
  });
});
