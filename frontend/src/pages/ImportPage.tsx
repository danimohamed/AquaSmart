import { useRef, useState, type DragEvent } from "react";
import { useMutation, useQueryClient } from "@tanstack/react-query";

import { ApiClientError } from "../api/client";
import { queryKeys } from "../api/query-keys";
import { measurementApi } from "../api/measurement";
import type { DatasetKind, FrequencySlug, ImportResult } from "../api/types";
import { Badge } from "../components/Badge";
import { Button } from "../components/Button";
import { Callout } from "../components/Callout";
import { Card } from "../components/Card";
import { DataTable, TBody, Td, Th, THead } from "../components/DataTable";
import { FieldShell, SelectField, TextField, ToggleField } from "../components/Field";
import { DatasetKindBadge } from "../components/KindBadge";
import { PageHeader } from "../components/PageHeader";
import { describeSize, EMPTY_IMPORT, fieldLabel, fileExtension, hasErrors, validateImport, type ImportDraft, type ImportErrors } from "../lib/import-validation";
import { formatDate } from "../lib/datetime";
import { formatExact } from "../lib/format";

const FREQUENCY_OPTIONS = [
  { value: "PT15M", label: "PT15M — every 15 minutes" },
  { value: "PT30M", label: "PT30M — every 30 minutes" },
  { value: "PT1H", label: "PT1H — hourly" },
  { value: "PT6H", label: "PT6H — every 6 hours" },
  { value: "P1D", label: "P1D — daily" },
];

const KIND_OPTIONS = [
  { value: "", label: "Select the physical meaning…" },
  { value: "WATER_CONSUMPTION", label: "Water consumption — real supply network (m³)" },
  { value: "RIVER_DISCHARGE", label: "River discharge — hydrological observation (ft³/s)" },
  { value: "METEOROLOGICAL_PROXY", label: "Meteorological proxy — NOT water data (°C)" },
];

const QUICK_STARTS = [
  {
    title: "KIT water demand (instructor dataset)",
    body: "Columns: Date, Time (HH:00-HH:00 interval), Consumption, Temperature, Rain, Sun — one hourly row per line.",
    datasetName: "Hourly Water Demand of a Mixed District (KIT / Siemens AG)",
    datasetKind: "WATER_CONSUMPTION",
    targetVariable: "Consumption",
    unit: "m³",
    frequency: "PT1H",
    source: "https://doi.org/10.5281/zenodo.11045013",
  },
  {
    title: "USGS Potomac (site 01646500)",
    body: "Export the daily-values RDB as CSV with columns timestamp, Discharge (ft3/s), Water temp (degC), Specific conductance (uS/cm).",
    datasetName: "USGS Potomac River at Little Falls (01646500)",
    datasetKind: "RIVER_DISCHARGE",
    targetVariable: "Discharge (ft3/s)",
    unit: "ft³/s",
    frequency: "P1D",
    source: "https://waterdata.usgs.gov/nwis/",
  },
  {
    title: "Jena climate (meteorological proxy)",
    body: "Export the hourly series with columns T (degC), Tdew (degC), rh (%), VPmax (mbar), VPact (mbar), sh (g/kg), p (mbar).",
    datasetName: "Jena Climate (MPI-BGC)",
    datasetKind: "METEOROLOGICAL_PROXY",
    targetVariable: "T (degC)",
    unit: "°C",
    frequency: "PT1H",
    source: "https://www.bgc-jena.mpg.de/wetter/",
  },
] as const;

export function ImportPage() {
  const client = useQueryClient();
  const [draft, setDraft] = useState<ImportDraft>(EMPTY_IMPORT);
  const [errors, setErrors] = useState<ImportErrors>({});
  const [touchedSubmit, setTouchedSubmit] = useState(false);
  const [dragging, setDragging] = useState(false);
  const inputRef = useRef<HTMLInputElement>(null);

  const mutation = useMutation({
    mutationFn: () =>
      measurementApi.importFile({
        file: draft.file as File,
        datasetName: draft.datasetName.trim(),
        datasetKind: draft.datasetKind as DatasetKind,
        targetVariable: draft.targetVariable.trim(),
        unit: draft.unit.trim(),
        frequency: draft.frequency as FrequencySlug,
        source: draft.source.trim() || undefined,
        startTime: draft.startTime.trim() || undefined,
        endTime: draft.endTime.trim() || undefined,
        allowDstGap: draft.allowDstGap,
        skipInvalidRows: draft.skipInvalidRows,
      }),
    onSuccess: () => {
      void client.invalidateQueries({ queryKey: queryKeys.series.all });
      void client.invalidateQueries({ queryKey: queryKeys.series.datasets });
    },
  });

  const update = (patch: Partial<ImportDraft>) => {
    setDraft((current) => ({ ...current, ...patch }));
    if (touchedSubmit) {
      const next = { ...draft, ...patch };
      setErrors(validateImport(next));
    }
  };

  const onFile = (file: File | null) => {
    if (!file) return;
    const ext = fileExtension(file.name);
    const next = { ...draft, file };
    // Fingerprint the file type so switching datasets is one click.
    if (ext === "csv" && !draft.datasetName) next.datasetName = file.name.replace(/\.[^.]+$/, "");
    setDraft(next);
    if (touchedSubmit) setErrors(validateImport(next));
  };

  const onSubmit = (event: React.FormEvent) => {
    event.preventDefault();
    setTouchedSubmit(true);
    const found = validateImport(draft);
    setErrors(found);
    if (hasErrors(found)) {
      const first = document.getElementById(`field-${Object.keys(found)[0]}`);
      first?.focus();
      return;
    }
    mutation.mutate();
  };

  const serverError = mutation.error instanceof ApiClientError ? mutation.error : null;
  const serverFieldErrors = serverError?.fieldErrors() ?? {};
  const violations = extractViolations(mutation.error);

  return (
    <div className="space-y-4">
      <PageHeader
        title="Import measurements"
        description="Upload a CSV or JSON file. The measurement service validates columns, timestamps, frequency, units and missing values before writing anything; a rejected file returns per-line violations."
      />

      <div className="grid gap-4 xl:grid-cols-[minmax(0,1.4fr)_minmax(0,1fr)]">
        <form className="surface space-y-5 p-5" onSubmit={onSubmit} noValidate aria-labelledby="import-form-heading">
          <h2 id="import-form-heading" className="text-sm font-semibold">
            File and dataset description
          </h2>

          <div id="field-file" tabIndex={-1}>
            <FieldShell id="file-control" label="Measurement file" required error={errors.file} hint="UTF-8 CSV (comma, semicolon or tab) or JSON. Maximum 25 MB.">
              {(ids) => (
                <div
                  onDragOver={(event: DragEvent) => {
                    event.preventDefault();
                    setDragging(true);
                  }}
                  onDragLeave={() => setDragging(false)}
                  onDrop={(event: DragEvent) => {
                    event.preventDefault();
                    setDragging(false);
                    onFile(event.dataTransfer.files?.[0] ?? null);
                  }}
                  className={`flex flex-col items-center justify-center gap-2 rounded-xl border-2 border-dashed px-4 py-8 text-center transition-colors ${
                    dragging ? "border-[var(--accent)] bg-[var(--accent-soft)]" : "border-[var(--border-strong)] bg-[var(--bg-subtle)]"
                  }`}
                >
                  <p className="text-sm text-[var(--text-muted)]">Drag a file here, or</p>
                  <Button variant="secondary" size="sm" onClick={() => inputRef.current?.click()}>
                    Choose a file
                  </Button>
                  <input
                    {...ids}
                    ref={inputRef}
                    type="file"
                    accept=".csv,.json,text/csv,application/json"
                    className="sr-only"
                    onChange={(event) => onFile(event.target.files?.[0] ?? null)}
                  />
                  {draft.file ? (
                    <p className="text-sm font-medium text-[var(--text)]">
                      {draft.file.name} <span className="font-normal text-[var(--text-muted)]">({describeSize(draft.file.size)})</span>
                    </p>
                  ) : (
                    <p className="text-xs text-[var(--text-subtle)]">No file selected</p>
                  )}
                </div>
              )}
            </FieldShell>
          </div>

          <div className="grid gap-4 sm:grid-cols-2">
            <div id="field-datasetName" tabIndex={-1}>
              <TextField
                label="Dataset name"
                required
                value={draft.datasetName}
                onChange={(datasetName) => update({ datasetName })}
                error={errors.datasetName ?? serverFieldErrors.datasetName ?? null}
                placeholder="USGS Potomac River at Little Falls (01646500)"
                maxLength={120}
                hint="Recognised by the forecast service: names containing KIT / Water demand / consumption → instructor, Jena → jena, USGS / Potomac → usgs."
              />
            </div>
            <div id="field-datasetKind" tabIndex={-1}>
              <SelectField
                label="Physical meaning"
                required
                value={draft.datasetKind}
                onChange={(datasetKind) => update({ datasetKind })}
                options={KIND_OPTIONS}
                error={errors.datasetKind ?? serverFieldErrors.datasetKind ?? null}
              />
            </div>
            <div id="field-targetVariable" tabIndex={-1}>
              <TextField
                label="Target variable"
                required
                value={draft.targetVariable}
                onChange={(targetVariable) => update({ targetVariable })}
                error={errors.targetVariable ?? serverFieldErrors.targetVariable ?? null}
                placeholder="Discharge (ft3/s)"
                hint="The column the LSTM/TCN models predict."
              />
            </div>
            <div id="field-unit" tabIndex={-1}>
              <TextField
                label="Unit"
                required
                value={draft.unit}
                onChange={(unit) => update({ unit })}
                error={errors.unit ?? serverFieldErrors.unit ?? null}
                placeholder="ft³/s"
                maxLength={40}
                hint="Shown verbatim everywhere; never converted by the dashboard."
              />
            </div>
            <div id="field-frequency" tabIndex={-1}>
              <SelectField
                label="Frequency"
                required
                value={draft.frequency}
                onChange={(frequency) => update({ frequency })}
                options={[{ value: "", label: "Select the sampling frequency…" }, ...FREQUENCY_OPTIONS]}
                error={errors.frequency ?? serverFieldErrors.frequency ?? null}
              />
            </div>
            <div id="field-source" tabIndex={-1}>
              <TextField
                label="Source"
                optionalHint="optional"
                value={draft.source}
                onChange={(source) => update({ source })}
                error={errors.source ?? null}
                placeholder="URL, DOI or provider"
              />
            </div>
            <div id="field-startTime" tabIndex={-1}>
              <TextField
                label="Keep from"
                type="datetime-local"
                optionalHint="optional"
                value={draft.startTime}
                onChange={(startTime) => update({ startTime })}
                error={errors.startTime ?? null}
                hint="UTC instant; rows before it are discarded."
              />
            </div>
            <div id="field-endTime" tabIndex={-1}>
              <TextField
                label="Keep until"
                type="datetime-local"
                optionalHint="optional"
                value={draft.endTime}
                onChange={(endTime) => update({ endTime })}
                error={errors.endTime ?? null}
                hint="UTC instant; rows after it are discarded."
              />
            </div>
          </div>

          <fieldset className="space-y-2.5 rounded-xl bg-[var(--bg-subtle)] p-3">
            <legend className="px-1 text-xs font-semibold uppercase tracking-wide text-[var(--text-muted)]">Import options</legend>
            <ToggleField
              label="Accept daylight-saving gaps"
              checked={draft.allowDstGap}
              onChange={(allowDstGap) => update({ allowDstGap })}
              hint="Spring-forward files miss one hour (23-hour days). Keep this on for local wall-clock exports."
            />
            <ToggleField
              label="Skip rows with empty values instead of rejecting the file"
              checked={draft.skipInvalidRows}
              onChange={(skipInvalidRows) => update({ skipInvalidRows })}
              hint="Gaps are reported as skipped rows and never interpolated."
            />
          </fieldset>

          {hasErrors(errors) && touchedSubmit ? (
            <Callout tone="danger" role="alert" title={`Please fix ${Object.keys(errors).length} field${Object.keys(errors).length === 1 ? "" : "s"} before importing`}>
              <ul className="list-disc space-y-0.5 pl-4">
                {Object.entries(errors).map(([field, message]) => (
                  <li key={field}>
                    <span className="font-medium">{fieldLabel(field)}:</span> {message}
                  </li>
                ))}
              </ul>
            </Callout>
          ) : null}

          {serverError ? (
            <Callout tone={serverError.status === 401 || serverError.status === 403 ? "warning" : "danger"} role="alert" title={serverError.status === 403 ? "Operator role required" : `The service rejected the import (${serverError.code ?? serverError.status})`}>
              <p>{serverError.friendlyMessage}</p>
              {violations.length > 0 ? <ViolationList violations={violations} /> : null}
              {Object.keys(serverFieldErrors).length > 0 ? (
                <ul className="mt-2 list-disc space-y-0.5 pl-4">
                  {Object.entries(serverFieldErrors).map(([field, message]) => (
                    <li key={field}>
                      <span className="font-medium">{fieldLabel(field)}:</span> {message}
                    </li>
                  ))}
                </ul>
              ) : null}
            </Callout>
          ) : null}

          <div className="flex flex-wrap items-center gap-2">
            <Button type="submit" busy={mutation.isPending}>
              {mutation.isPending ? "Importing…" : "Import file"}
            </Button>
            <Button
              variant="secondary"
              onClick={() => {
                setDraft(EMPTY_IMPORT);
                setErrors({});
                setTouchedSubmit(false);
                mutation.reset();
              }}
            >
              Reset
            </Button>
            {mutation.isPending ? <span className="text-xs text-[var(--text-muted)]">Validating and writing rows…</span> : null}
          </div>
        </form>

        <div className="space-y-4">
          {mutation.data ? <ImportSummary result={mutation.data} /> : null}

          <Card title="Quick start" description="No data is embedded — export a file from each source in the column layout below.">
            <ul className="divide-y divide-[var(--border)]">
              {QUICK_STARTS.map((guide) => (
                <li key={guide.title} className="px-5 py-3">
                  <p className="text-sm font-semibold text-[var(--text)]">{guide.title}</p>
                  <p className="mt-0.5 text-xs text-[var(--text-muted)]">{guide.body}</p>
                  <p className="mt-1 text-xs text-[var(--text-subtle)]">
                    target <span className="font-medium text-[var(--text-muted)]">{guide.targetVariable}</span> · {guide.frequency} · {guide.unit}
                  </p>
                  <div className="mt-2 flex flex-wrap items-center gap-2">
                    <DatasetKindBadge kind={guide.datasetKind} />
                    <Button
                      size="sm"
                      variant="ghost"
                      onClick={() =>
                        update({
                          datasetName: guide.datasetName,
                          datasetKind: guide.datasetKind,
                          targetVariable: guide.targetVariable,
                          unit: guide.unit,
                          frequency: guide.frequency,
                          source: guide.source,
                        })
                      }
                    >
                      Prefill form
                    </Button>
                  </div>
                </li>
              ))}
            </ul>
          </Card>
        </div>
      </div>
    </div>
  );
}

interface ViolationLike {
  line?: number;
  field?: string;
  message?: string;
}

function extractViolations(error: unknown): ViolationLike[] {
  if (!(error instanceof ApiClientError)) return [];
  const raw = (error.body?.violations ?? error.details?.violations) as unknown;
  if (!Array.isArray(raw)) return [];
  return raw.filter((item): item is ViolationLike => Boolean(item) && typeof item === "object");
}

function ViolationList({ violations }: { violations: ViolationLike[] }) {
  return (
    <div className="mt-2">
      <p className="text-xs font-semibold">Violations ({violations.length})</p>
      <ul className="mt-1 max-h-56 list-disc space-y-0.5 overflow-y-auto pl-4 text-xs">
        {violations.slice(0, 200).map((violation, index) => (
          <li key={index}>
            {violation.line !== undefined ? `Line ${violation.line}` : "File"}
            {violation.field ? ` · ${violation.field}` : ""}: {violation.message ?? "invalid value"}
          </li>
        ))}
      </ul>
    </div>
  );
}

function ImportSummary({ result }: { result: ImportResult }) {
  return (
    <Card title="Import accepted" description={`${result.format.toUpperCase()} · job ${result.importJobId.slice(0, 8)}`}>
      <div className="space-y-3 px-5 py-4">
        <div className="flex flex-wrap items-center gap-2">
          <DatasetKindBadge kind={result.datasetKind} />
          <Badge tone="success">{result.insertedRows.toLocaleString("en-US")} rows inserted</Badge>
          {result.skippedRows > 0 ? <Badge tone="warning">{result.skippedRows} skipped</Badge> : null}
          <Badge tone="neutral">{result.frequency}</Badge>
        </div>
        <p className="text-xs text-[var(--text-muted)]">
          {result.datasetName} · target {result.targetVariable} ({result.unit}) · {formatDate(result.startAt)} → {formatDate(result.endAt)}
        </p>
        <DataTable caption="Imported variables">
          <THead>
            <tr>
              <Th>Variable</Th>
              <Th>Unit</Th>
              <Th numeric>Rows</Th>
              <Th numeric>Min</Th>
              <Th numeric>Max</Th>
            </tr>
          </THead>
          <TBody>
            {result.series.map((series) => (
              <tr key={series.id}>
                <Td>
                  {series.variable}
                  {series.target ? <span className="ml-1.5 text-[10px] font-semibold uppercase text-[var(--accent)]">target</span> : null}
                </Td>
                <Td>{series.unit}</Td>
                <Td numeric>{series.observationCount.toLocaleString("en-US")}</Td>
                <Td numeric>{formatExact(series.valueMin)}</Td>
                <Td numeric>{formatExact(series.valueMax)}</Td>
              </tr>
            ))}
          </TBody>
        </DataTable>
        {result.skipped.length > 0 ? <ViolationList violations={result.skipped} /> : null}
      </div>
    </Card>
  );
}
