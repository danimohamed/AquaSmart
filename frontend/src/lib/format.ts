/**
 * Number formatting. Units are always printed exactly as the API reports them
 * (never translated, never converted): the dashboard must not create the
 * impression that m³, ft³/s and °C are interchangeable.
 */

const DEFAULT_LOCALE = "en-US";

const numberFormatters = new Map<string, Intl.NumberFormat>();

function formatter(options: Intl.NumberFormatOptions): Intl.NumberFormat {
  const key = JSON.stringify(options);
  const cached = numberFormatters.get(key);
  if (cached) return cached;
  const created = new Intl.NumberFormat(DEFAULT_LOCALE, options);
  numberFormatters.set(key, created);
  return created;
}

/** Compact magnitude labels used for counts above 10 000 (e.g. 42.1K). */
function compact(value: number): string {
  return formatter({ notation: "compact", maximumFractionDigits: 1 }).format(value);
}

/**
 * Format a measurement value with a sensible number of significant decimals
 * depending on its magnitude. Do not use for display where the exact API value
 * matters (see {@link formatExact}).
 */
export function formatNumber(value: number | null | undefined): string {
  if (value === null || value === undefined || Number.isNaN(value)) return "—";
  if (!Number.isFinite(value)) return String(value);
  const abs = Math.abs(value);
  let digits: Intl.NumberFormatOptions;
  if (abs === 0) digits = { maximumFractionDigits: 0 };
  else if (abs < 0.01) digits = { maximumFractionDigits: 4, minimumFractionDigits: 2 };
  else if (abs < 1) digits = { maximumFractionDigits: 3, minimumFractionDigits: 2 };
  else if (abs < 100) digits = { maximumFractionDigits: 2, minimumFractionDigits: 2 };
  else if (abs < 10_000) digits = { maximumFractionDigits: 1, minimumFractionDigits: 1 };
  else digits = { maximumFractionDigits: 0 };
  return formatter(digits).format(value);
}

/** Exact value with up to 6 decimal places (used in tables of stored values). */
export function formatExact(value: number | null | undefined): string {
  if (value === null || value === undefined || Number.isNaN(value)) return "—";
  return formatter({ maximumFractionDigits: 6 }).format(value);
}

/** Value followed by the unit reported by the API (e.g. `1 234.5 ft³/s`). */
export function formatWithUnit(value: number | null | undefined, unit: string | null | undefined): string {
  if (value === null || value === undefined || Number.isNaN(value)) return "—";
  const formatted = formatNumber(value);
  return unit ? `${formatted} ${unit}` : formatted;
}

/** Integer count with thousands separators (`3 652`). */
export function formatCount(value: number | null | undefined): string {
  if (value === null || value === undefined || Number.isNaN(value)) return "—";
  return formatter({ maximumFractionDigits: 0 }).format(value);
}

/** Compact count for KPI cards (`12.4K`), exact below 10 000. */
export function formatCompactCount(value: number | null | undefined): string {
  if (value === null || value === undefined || Number.isNaN(value)) return "—";
  return Math.abs(value) >= 10_000 ? compact(value) : formatCount(value);
}

/** Milliseconds: `0.23 ms`, `12.4 ms`, `1 250 ms`. */
export function formatLatency(ms: number | null | undefined): string {
  if (ms === null || ms === undefined || Number.isNaN(ms)) return "—";
  if (ms < 1) return `${formatter({ maximumFractionDigits: 3 }).format(ms)} ms`;
  if (ms < 100) return `${formatter({ maximumFractionDigits: 2 }).format(ms)} ms`;
  return `${formatter({ maximumFractionDigits: 0 }).format(ms)} ms`;
}

/** Percentage with one decimal (`96.2 %`); the API already returns 0-100 values. */
export function formatPercent(value: number | null | undefined): string {
  if (value === null || value === undefined || Number.isNaN(value)) return "—";
  return `${formatter({ maximumFractionDigits: 2 }).format(value)} %`;
}
