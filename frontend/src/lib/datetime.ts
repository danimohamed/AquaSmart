/**
 * Date/time formatting. The API emits ISO-8601 instants (UTC); the UI shows
 * them in UTC and always labels the timezone so an operator never confuses a
 * wall-clock reading with an instant.
 */

const DEFAULT_LOCALE = "en-US";

const utcDateTime = new Intl.DateTimeFormat(DEFAULT_LOCALE, {
  timeZone: "UTC",
  day: "2-digit",
  month: "short",
  year: "numeric",
  hour: "2-digit",
  minute: "2-digit",
  hour12: false,
});

const utcDate = new Intl.DateTimeFormat(DEFAULT_LOCALE, {
  timeZone: "UTC",
  day: "2-digit",
  month: "short",
  year: "numeric",
});

const utcTime = new Intl.DateTimeFormat(DEFAULT_LOCALE, {
  timeZone: "UTC",
  hour: "2-digit",
  minute: "2-digit",
  second: "2-digit",
  hour12: false,
});

function dayFirst(value: string): string {
  // Intl en-US prints "Dec 31, 2019"; the dashboard standard is "31 Dec 2019".
  const match = value.match(/^([A-Za-z]{3}) (\d{1,2}),? (\d{4})(.*)$/);
  if (!match) return value;
  const [, month, day, year, rest] = match;
  return `${day.padStart(2, "0")} ${month} ${year}${rest}`;
}

function toDate(value: string | number | Date | null | undefined): Date | null {
  if (value === null || value === undefined || value === "") return null;
  const date = value instanceof Date ? value : new Date(value);
  return Number.isNaN(date.getTime()) ? null : date;
}

/** `31 Dec 2019 00:00 UTC` — the canonical instant format of the dashboard. */
export function formatDate(value: string | number | Date | null | undefined): string {
  const date = toDate(value);
  if (!date) return "—";
  // en-US orders "Dec 31, 2019"; the dashboard uses day-first ("31 Dec 2019") everywhere.
  return `${dayFirst(utcDateTime.format(date)).replace(",", "")} UTC`;
}

/** `31 Dec 2019` (UTC calendar date). */
export function formatDay(value: string | number | Date | null | undefined): string {
  const date = toDate(value);
  if (!date) return "—";
  return dayFirst(utcDate.format(date));
}

/** `21:14:05 UTC`. */
export function formatTime(value: string | number | Date | null | undefined): string {
  const date = toDate(value);
  if (!date) return "—";
  return `${utcTime.format(date)} UTC`;
}

/**
 * ISO-8601 value for inputs and API query parameters. Accepts a date from an
 * `<input type="date">` (interpreted at 00:00 UTC) or a datetime-local value.
 */
export function toIsoInstant(value: string | null | undefined): string | null {
  if (!value) return null;
  const withZone = /[zZ]|[+-]\d{2}:?\d{2}$/.test(value) ? value : `${value}${value.length === 10 ? "T00:00:00" : ""}Z`;
  const date = new Date(withZone);
  return Number.isNaN(date.getTime()) ? null : date.toISOString();
}

/** Relative age for freshness badges: `just now`, `12 min ago`, `3 h ago`, `2 d ago`. */
export function formatRelative(value: string | number | Date | null | undefined, now: Date = new Date()): string {
  const date = toDate(value);
  if (!date) return "—";
  const seconds = Math.round((now.getTime() - date.getTime()) / 1000);
  if (seconds < 45) return seconds <= 5 ? "just now" : `${seconds} s ago`;
  const minutes = Math.round(seconds / 60);
  if (minutes < 60) return `${minutes} min ago`;
  const hours = Math.round(minutes / 60);
  if (hours < 48) return `${hours} h ago`;
  const days = Math.round(hours / 24);
  return `${days} d ago`;
}
