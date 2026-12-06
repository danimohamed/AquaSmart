import type { AlertRule, AlertRuleRequest, DatasetKind, MetricSlug, SeveritySlug } from "../api/types";

/**
 * Pure validation and serialisation of the alert-rule form, mirroring the
 * server-side `@AssertTrue` constraints of `AlertRuleRequest`. The server is
 * still authoritative; this only prevents avoidable round trips.
 */

export interface RuleDraft {
  seriesId: string;
  seriesLabel: string;
  datasetKind: string;
  metric: MetricSlug;
  severity: SeveritySlug;
  upperWarning: string;
  upperCritical: string;
  lowerWarning: string;
  lowerCritical: string;
  sustainedPoints: string;
  unit: string;
  notifyConsole: boolean;
  notifyWebhook: string;
  notifyEmail: string;
  enabled: boolean;
}

export type RuleErrors = Partial<Record<keyof RuleDraft, string>>;

export const EMPTY_RULE: RuleDraft = {
  seriesId: "",
  seriesLabel: "",
  datasetKind: "",
  metric: "MEASUREMENT",
  severity: "WARNING",
  upperWarning: "",
  upperCritical: "",
  lowerWarning: "",
  lowerCritical: "",
  sustainedPoints: "1",
  unit: "",
  notifyConsole: true,
  notifyWebhook: "",
  notifyEmail: "",
  enabled: true,
};

export function draftFromRule(rule: AlertRule): RuleDraft {
  const asString = (value: number | null) => (value === null || value === undefined ? "" : String(value));
  return {
    seriesId: rule.seriesId,
    seriesLabel: rule.seriesLabel ?? "",
    datasetKind: rule.datasetKind,
    metric: rule.metric,
    severity: rule.severity,
    upperWarning: asString(rule.upperWarning),
    upperCritical: asString(rule.upperCritical),
    lowerWarning: asString(rule.lowerWarning),
    lowerCritical: asString(rule.lowerCritical),
    sustainedPoints: String(rule.sustainedPoints ?? 1),
    unit: rule.unit,
    notifyConsole: rule.notifyConsole,
    notifyWebhook: rule.notifyWebhook ?? "",
    notifyEmail: rule.notifyEmail ?? "",
    enabled: rule.enabled,
  };
}

function parseBound(value: string): number | null {
  const trimmed = value.trim();
  if (!trimmed) return null;
  const parsed = Number(trimmed);
  return Number.isFinite(parsed) ? parsed : Number.NaN;
}

export function validateRule(draft: RuleDraft): RuleErrors {
  const errors: RuleErrors = {};
  if (!draft.seriesId) errors.seriesId = "Choose the series this rule watches.";
  if (!draft.datasetKind) errors.datasetKind = "The series' dataset kind is required.";
  if (!draft.unit.trim()) errors.unit = "Unit is required (shown with the threshold values).";

  const bounds = {
    upperWarning: parseBound(draft.upperWarning),
    upperCritical: parseBound(draft.upperCritical),
    lowerWarning: parseBound(draft.lowerWarning),
    lowerCritical: parseBound(draft.lowerCritical),
  };
  for (const [field, value] of Object.entries(bounds)) {
    if (Number.isNaN(value)) errors[field as keyof RuleDraft] = "Enter a number (decimals use a dot).";
  }
  const present = Object.values(bounds).filter((value) => value !== null && !Number.isNaN(value));
  if (present.length === 0) {
    errors.upperCritical = "Set at least one threshold (upper or lower, warning or critical).";
  }
  const { upperWarning, upperCritical, lowerWarning, lowerCritical } = bounds;
  if (!Number.isNaN(upperWarning) && !Number.isNaN(upperCritical) && upperWarning !== null && upperCritical !== null && upperWarning >= upperCritical) {
    errors.upperWarning = "The upper warning must be strictly below the upper critical.";
  }
  if (!Number.isNaN(lowerWarning) && !Number.isNaN(lowerCritical) && lowerWarning !== null && lowerCritical !== null && lowerCritical >= lowerWarning) {
    errors.lowerCritical = "The lower critical must be strictly below the lower warning.";
  }

  const sustained = Number(draft.sustainedPoints);
  if (!Number.isInteger(sustained) || sustained < 1 || sustained > 100) {
    errors.sustainedPoints = "Sustained points must be a whole number between 1 and 100.";
  }

  const webhook = draft.notifyWebhook.trim();
  if (webhook && !/^https?:\/\//i.test(webhook)) errors.notifyWebhook = "The webhook must start with http:// or https://.";
  const email = draft.notifyEmail.trim();
  if (email && !/^[^\s@]+@[^\s@]+\.[^\s@]+$/.test(email)) errors.notifyEmail = "Enter a valid e-mail address.";
  if (!draft.notifyConsole && !webhook && !email) {
    errors.notifyWebhook = "Enable at least one notification channel (console, webhook or e-mail).";
  }

  return errors;
}

const num = (value: string): number | null => {
  const trimmed = value.trim();
  if (!trimmed) return null;
  const parsed = Number(trimmed);
  return Number.isFinite(parsed) ? parsed : null;
};

export function toRuleRequest(draft: RuleDraft): AlertRuleRequest {
  return {
    seriesId: draft.seriesId,
    seriesLabel: draft.seriesLabel.trim() || null,
    datasetKind: draft.datasetKind as DatasetKind,
    metric: draft.metric,
    eventSource: draft.metric,
    upperWarning: num(draft.upperWarning),
    upperCritical: num(draft.upperCritical),
    lowerWarning: num(draft.lowerWarning),
    lowerCritical: num(draft.lowerCritical),
    severity: draft.severity,
    sustainedPoints: Number(draft.sustainedPoints),
    unit: draft.unit.trim(),
    notifyConsole: draft.notifyConsole,
    notifyWebhook: draft.notifyWebhook.trim() || null,
    notifyEmail: draft.notifyEmail.trim() || null,
    enabled: draft.enabled,
  };
}
