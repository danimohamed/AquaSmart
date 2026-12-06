/**
 * Physical-meaning helpers shared by every page.
 *
 * The three training datasets look alike in a table but are not the same
 * physical quantity. Every badge, colour and copy string derives from the
 * API's `datasetKind` / series flags through this module, so the UI can never
 * imply that Jena (°C weather) is water data.
 */

export interface DatasetKindInfo {
  slug: DatasetKindSlug;
  badge: string;
  short: string;
  description: string;
  /** Canonical unit shown in legends ("m³", "ft³/s", "°C"). */
  canonicalUnit: string;
  /** True when the data is not water at all (must carry a warning). */
  proxy: boolean;
  tone: "water" | "river" | "proxy";
}

export type DatasetKindSlug =
  | "WATER_CONSUMPTION"
  | "RIVER_DISCHARGE"
  | "METEOROLOGICAL_PROXY";

const KINDS: Record<DatasetKindSlug, DatasetKindInfo> = {
  WATER_CONSUMPTION: {
    slug: "WATER_CONSUMPTION",
    badge: "m³ water consumption",
    short: "water consumption",
    description: "Measured water demand of a real supply network (KIT / Siemens).",
    canonicalUnit: "m³",
    proxy: false,
    tone: "water",
  },
  RIVER_DISCHARGE: {
    slug: "RIVER_DISCHARGE",
    badge: "ft³/s river discharge",
    short: "river discharge",
    description: "Hydrological observation from USGS NWIS (Potomac River).",
    canonicalUnit: "ft³/s",
    proxy: false,
    tone: "river",
  },
  METEOROLOGICAL_PROXY: {
    slug: "METEOROLOGICAL_PROXY",
    badge: "°C meteorological proxy — not water",
    short: "meteorological proxy",
    description: "Weather observations used as a proxy; NOT water consumption.",
    canonicalUnit: "°C",
    proxy: true,
    tone: "proxy",
  },
};

export function datasetKindInfo(kind: string | null | undefined): DatasetKindInfo {
  if (kind && kind in KINDS) return KINDS[kind as DatasetKindSlug];
  return {
    slug: "METEOROLOGICAL_PROXY",
    badge: "unknown dataset kind",
    short: "unknown",
    description: "The API did not report a recognised dataset kind.",
    canonicalUnit: "",
    proxy: false,
    tone: "proxy",
  };
}

export const DATASET_KIND_OPTIONS: { value: DatasetKindSlug; label: string }[] = [
  { value: "WATER_CONSUMPTION", label: "Water consumption (real supply network) · m³" },
  { value: "RIVER_DISCHARGE", label: "River discharge (hydrological observation) · ft³/s" },
  { value: "METEOROLOGICAL_PROXY", label: "Meteorological proxy (NOT water data) · °C" },
];

/**
 * Map a dataset name to the research dataset key the AI models were trained on
 * (mirrors `PredictionService.datasetKeyOf` on the backend). Returns null when
 * the dataset is unknown; the forecast service will reject it with a 409.
 */
export function datasetKey(datasetName: string | null | undefined): "instructor" | "jena" | "usgs" | null {
  const name = (datasetName ?? "").toLowerCase();
  if (name.includes("kit") || name.includes("water demand") || name.includes("consumption")) return "instructor";
  if (name.includes("jena")) return "jena";
  if (name.includes("usgs") || name.includes("potomac")) return "usgs";
  return null;
}

export const DATASET_KEY_LABELS: Record<string, string> = {
  instructor: "KIT water demand",
  usgs: "USGS Potomac",
  jena: "Jena climate",
};

/** Physical units acknowledged by the import form (free text is still allowed). */
export const UNIT_SUGGESTIONS = ["m³", "ft³/s", "°C", "m3/h", "L/s", "mm/h", "uS/cm", "degC"] as const;
