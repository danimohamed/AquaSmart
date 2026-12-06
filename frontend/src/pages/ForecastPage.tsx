import { useEffect, useMemo, useState } from "react";
import { Link, useSearchParams } from "react-router-dom";

import { ApiClientError } from "../api/client";
import { useAllSeries, useCreatePrediction, useModels } from "../api/hooks";
import type { InputSourceSlug, ModelName, Prediction } from "../api/types";
import { LinkButton } from "../components/Button";
import { Callout } from "../components/Callout";
import { Card } from "../components/Card";
import { DataTable, TBody, Td } from "../components/DataTable";
import { RadioCards, SelectField } from "../components/Field";
import { DatasetKindBadge } from "../components/KindBadge";
import { PageHeader } from "../components/PageHeader";
import { SkeletonCard } from "../components/Skeleton";
import { formatDate } from "../lib/datetime";
import {
  applyChoice,
  availableModelNames,
  availableWindows,
  EMPTY_SELECTION,
  INPUT_SOURCES,
  isInputSourceAvailable,
  resolveModelVersion,
  validateSelection,
  WINDOWS,
  type ForecastFormErrors,
  type ForecastSelectionState,
  type SelectionContext,
  type WindowSize,
} from "../lib/forecast-selection";
import { DATASET_KEY_LABELS } from "../lib/dataset";
import { selectedDatasetKeyLabel } from "../lib/forecast-labels";import { formatLatency, formatNumber } from "../lib/format";

export function ForecastPage() {
  const [params, setParams] = useSearchParams();
  const seriesQuery = useAllSeries();
  const modelsQuery = useModels();
  const createPrediction = useCreatePrediction();

  const seriesList = seriesQuery.data ?? [];
  const models = modelsQuery.data ?? [];

  const [state, setState] = useState<ForecastSelectionState>(() => ({
    ...EMPTY_SELECTION,
    seriesId: params.get("series"),
  }));
  const [errors, setErrors] = useState<ForecastFormErrors>({});
  const [notes, setNotes] = useState<string[]>([]);
  const [lastPrediction, setLastPrediction] = useState<Prediction | null>(null);

  const series = useMemo(() => seriesList.find((item) => item.id === state.seriesId) ?? null, [seriesList, state.seriesId]);
  const context: SelectionContext = { series, models };
  const resolvedModel = resolveModelVersion(state, context);
  const targetOptions = useMemo(() => {
    const targets = seriesList.filter((item) => item.target);
    return (targets.length > 0 ? targets : seriesList).map((item) => ({
      value: item.id,
      label: `${item.variable} — ${item.datasetName} (${item.unit})`,
    }));
  }, [seriesList]);

  // Once data arrives, auto-pick a valid selection the first time.
  useEffect(() => {
    if (state.seriesId) return;
    if (seriesList.length === 0 || models.length === 0) return;
    const first = seriesList.find((item) => item.target) ?? seriesList[0];
    setState((current) => applyChoice(current, { seriesId: first.id }, { series: first, models }, first).state);
    setParams({ series: first.id }, { replace: true });
  }, [models.length, seriesList, state.seriesId, setParams]);

  const choose = (patch: Partial<ForecastSelectionState>) => {
    const nextSeries = patch.seriesId !== undefined ? seriesList.find((item) => item.id === patch.seriesId) ?? null : series;
    const result = applyChoice(state, patch, context, nextSeries);
    setState(result.state);
    setNotes(result.notes);
    setErrors({});
    if (patch.seriesId !== undefined) setParams({ series: patch.seriesId ?? "" }, { replace: true });
    setLastPrediction(null);
  };

  const submit = (event: React.FormEvent) => {
    event.preventDefault();
    const found = validateSelection(state, context);
    setErrors(found);
    if (Object.keys(found).length > 0 || !resolvedModel) return;
    createPrediction.mutate(
      {
        seriesId: state.seriesId as string,
        model: state.model as ModelName,
        modelId: resolvedModel.modelId,
        sequenceLength: state.sequenceLength as number,
        inputSource: state.inputSource,
      },
      { onSuccess: (prediction) => setLastPrediction(prediction) },
    );
  };

  const modelNames = availableModelNames(series, models);
  const windows = availableWindows(state, context);
  const error = createPrediction.error instanceof ApiClientError ? createPrediction.error : null;
  const backendError = error
    ? {
        title:
          error.status === 409
            ? "This forecast is not possible for the selected series"
            : error.status === 503
              ? "The AI inference service is unavailable"
              : error.code === "PREDICTION_NOT_COMPLETED"
                ? "The forecast did not complete"
                : "The forecast service rejected the request",
        tone: error.status === 503 || error.kind === "network" || error.kind === "timeout" ? ("warning" as const) : ("danger" as const),
      }
    : null;

  return (
    <div className="space-y-4">
      <PageHeader
        title="Forecasting workspace"
        description="Compose one forecast from an archived series, a deployed model and an input window. Models are strictly one-step-ahead; the horizon is fixed at 1 by design."
        actions={<LinkButton to="/predictions">Prediction history</LinkButton>}
      />

      {seriesQuery.error ? (
        <Callout tone="danger" role="alert" title="Could not load the series catalogue">
          {seriesQuery.error instanceof ApiClientError ? seriesQuery.error.friendlyMessage : "Measurement service unavailable."}
        </Callout>
      ) : null}

      <div className="grid gap-4 xl:grid-cols-[minmax(0,1fr)_minmax(0,1fr)]">
        <form className="surface space-y-5 p-5" onSubmit={submit} noValidate aria-labelledby="forecast-form-heading">
          <h2 id="forecast-form-heading" className="text-sm font-semibold">
            1 · Series and model
          </h2>

          {seriesQuery.isLoading || modelsQuery.isLoading ? (
            <SkeletonCard rows={4} />
          ) : seriesList.length === 0 ? (
            <Callout tone="info" title="No series to forecast">
              <Link className="link" to="/import">
                Import a measurement file
              </Link>{" "}
              first; forecasts run on stored series.
            </Callout>
          ) : (
            <SelectField
              label="Measurement series (target variables first)"
              required
              value={state.seriesId ?? ""}
              onChange={(seriesId) => choose({ seriesId })}
              options={targetOptions}
              placeholder="Choose a series…"
              error={errors.seriesId}
            />
          )}

          {series ? (
            <div className="flex flex-wrap items-center gap-2 rounded-lg bg-[var(--bg-subtle)] px-3 py-2 text-xs">
              <DatasetKindBadge kind={series.datasetKind} />
              <span className="text-[var(--text-muted)]">dataset key</span>
              <span className="font-mono font-semibold text-[var(--text)]">{selectedDatasetKeyLabel(series.datasetName)}</span>
              <span className="text-[var(--text-muted)]">· target {series.variable} ({series.unit})</span>
            </div>
          ) : null}

          {modelsQuery.error ? (
            <Callout tone="danger" role="alert" title="Could not load the model registry">
              {modelsQuery.error instanceof ApiClientError ? modelsQuery.error.friendlyMessage : "Forecast service unavailable."}
            </Callout>
          ) : null}

          <fieldset>
            <legend className="mb-2 text-xs font-semibold tracking-wide text-[var(--text-muted)]">Model</legend>
            {modelNames.length === 0 ? (
              <p className="text-sm text-[var(--text-muted)]">No deployable model for this dataset's key.</p>
            ) : (
              <div className="grid grid-cols-2 gap-2">
                {modelNames.map((name) => (
                  <label
                    key={name}
                    className={`flex cursor-pointer items-center gap-2 rounded-xl border px-3 py-2.5 text-sm ${
                      state.model === name ? "border-[var(--accent)] bg-[var(--accent-soft)] font-semibold text-[var(--accent-soft-text)]" : "border-[var(--border-strong)]"
                    }`}
                  >
                    <input
                      type="radio"
                      name="model"
                      className="h-4 w-4 accent-[var(--accent)]"
                      checked={state.model === name}
                      onChange={() => choose({ model: name })}
                    />
                    {name === "LSTM" ? "LSTM — recurrent baseline" : "TCN — temporal convolutional"}
                  </label>
                ))}
              </div>
            )}
            {errors.model ? (
              <p role="alert" className="mt-1.5 text-xs font-medium text-[var(--danger)]">
                {errors.model}
              </p>
            ) : null}
          </fieldset>

          <RadioCards
            legend="Input window (timesteps)"
            value={state.sequenceLength ? String(state.sequenceLength) : ""}
            onChange={(value) => choose({ sequenceLength: Number(value) as WindowSize })}
            options={WINDOWS.map((window) => ({
              value: String(window),
              title: `${window} steps`,
              description: windows.includes(window) ? "trained" : "not trained",
              disabled: !windows.includes(window),
            }))}
            error={errors.sequenceLength}
          />

          <RadioCards
            legend="Input source"
            value={state.inputSource}
            onChange={(value) => choose({ inputSource: value as InputSourceSlug })}
            options={INPUT_SOURCES.map((source) => ({
              value: source.value,
              title: source.title,
              description: source.description,
              disabled: !isInputSourceAvailable(source.value, series),
              badge: source.value === "REFERENCE_LIVE" ? "USGS only · live NWIS" : source.value.startsWith("REFERENCE") ? "reference data" : undefined,
            }))}
            error={errors.inputSource}
          />

          <div className="rounded-xl border border-[var(--border)] bg-[var(--bg-subtle)] px-4 py-3">
            <p className="text-xs font-semibold uppercase tracking-wide text-[var(--text-muted)]">Horizon</p>
            <p className="mt-0.5 text-sm text-[var(--text)]">
              1 step (fixed) — <span className="text-[var(--text-muted)]">every LSTM/TCN artefact is a one-step-ahead model; multi-step forecasts would need recursion and separate validation.</span>
            </p>
          </div>

          {notes.length > 0 ? (
            <Callout tone="info" title="Selection adjusted">
              <ul className="list-disc space-y-0.5 pl-4">
                {notes.map((note) => (
                  <li key={note}>{note}</li>
                ))}
              </ul>
            </Callout>
          ) : null}

          {errors.general ? (
            <Callout tone="warning" role="alert" title="No matching model version">
              {errors.general}
            </Callout>
          ) : null}

          <div className="flex flex-wrap items-center gap-2">
            <button
              type="submit"
              className="inline-flex items-center gap-2 rounded-lg bg-[var(--accent)] px-3.5 py-2 text-sm font-medium text-[var(--accent-contrast)] hover:bg-[var(--accent-hover)] disabled:cursor-not-allowed disabled:opacity-50"
              disabled={createPrediction.isPending || !state.seriesId}
            >
              {createPrediction.isPending ? "Running forecast…" : "Run forecast"}
            </button>
            {resolvedModel ? (
              <span className="text-xs text-[var(--text-muted)]">
                model <span className="font-mono text-[var(--text)]">{resolvedModel.modelId}</span>
              </span>
            ) : null}
          </div>
        </form>

        <div className="space-y-4">
          <Card title="2 · Model contract" description="Read-only facts from the deployment registry">
            {modelsQuery.isLoading ? (
              <div className="p-5">
                <SkeletonCard rows={3} />
              </div>
            ) : !resolvedModel ? (
              <p className="px-5 py-4 text-sm text-[var(--text-muted)]">Pick a series, model and window to see its contract.</p>
            ) : (
              <dl className="space-y-3 px-5 py-4 text-sm">
                <div className="grid grid-cols-2 gap-2">
                  <Fact label="Dataset key" value={DATASET_KEY_LABELS[resolvedModel.datasetKey] ?? resolvedModel.datasetKey} />
                  <Fact label="Version" value={resolvedModel.version} />
                  <Fact label="Scaler" value={resolvedModel.scalerKind} />
                  <Fact label="Trained" value={resolvedModel.trainedAt ? formatDate(resolvedModel.trainedAt) : "—"} />
                </div>
                <div>
                  <dt className="text-[11px] font-semibold uppercase tracking-wide text-[var(--text-muted)]">Feature order (model input)</dt>
                  <dd>
                    <ol className="mt-1 flex flex-wrap gap-1.5">
                      {resolvedModel.features.map((feature, index) => (
                        <li key={feature} className="rounded-md bg-[var(--bg-subtle)] px-2 py-0.5 font-mono text-[11px]">
                          {index + 1}. {feature}
                        </li>
                      ))}
                    </ol>
                  </dd>
                </div>
                <div>
                  <dt className="text-[11px] font-semibold uppercase tracking-wide text-[var(--text-muted)]">Architecture</dt>
                  <dd className="text-xs text-[var(--text-muted)]">{resolvedModel.architecture}</dd>
                </div>
              </dl>
            )}
          </Card>

          {backendError && error ? (
            <Callout tone={backendError.tone} role="alert" title={backendError.title}>
              <p>{error.friendlyMessage}</p>
              {error.code ? <p className="mt-1 font-mono text-xs opacity-80">{error.code}{error.status ? ` · HTTP ${error.status}` : ""}</p> : null}
            </Callout>
          ) : null}

          {lastPrediction ? <PredictionResult prediction={lastPrediction} /> : null}
        </div>
      </div>
    </div>
  );
}

function Fact({ label, value }: { label: string; value: string }) {
  return (
    <div>
      <dt className="text-[11px] font-semibold uppercase tracking-wide text-[var(--text-muted)]">{label}</dt>
      <dd className="font-medium text-[var(--text)]">{value}</dd>
    </div>
  );
}

function PredictionResult({ prediction }: { prediction: Prediction }) {
  const value = prediction.values[0];
  return (
    <Card
      title="Forecast result"
      description={`Archived ${formatDate(prediction.createdAt)} · status ${prediction.status}`}
      actions={
        <LinkButton to={`/predictions/${prediction.id}`} size="sm">
          Compare with actual
        </LinkButton>
      }
    >
      <div className="space-y-3 px-5 py-4">
        {prediction.status === "COMPLETED" && value ? (
          <p className="tabular text-3xl font-semibold text-[var(--text)]">
            {formatNumber(value.predicted)} <span className="text-base font-medium text-[var(--text-muted)]">{prediction.unit}</span>
          </p>
        ) : (
          <Callout tone="warning">
            The forecast did not produce a value{prediction.errorMessage ? `: ${prediction.errorMessage}` : "."}
          </Callout>
        )}
        <DataTable caption="Forecast provenance">
          <TBody>
            <tr>
              <Td className="text-xs text-[var(--text-muted)]">Forecast instant (UTC)</Td>
              <Td>{value ? formatDate(value.forecastAt) : "—"}</Td>
            </tr>
            <tr>
              <Td className="text-xs text-[var(--text-muted)]">Model / version</Td>
              <Td>
                {prediction.model} · <span className="font-mono text-xs">{prediction.modelId ?? prediction.modelVersion ?? "—"}</span>
              </Td>
            </tr>
            <tr>
              <Td className="text-xs text-[var(--text-muted)]">Input source</Td>
              <Td>
                {prediction.inputSource}
                {prediction.historyUsed?.liveRowsAdded ? ` (+${prediction.historyUsed.liveRowsAdded} live rows)` : ""}
              </Td>
            </tr>
            <tr>
              <Td className="text-xs text-[var(--text-muted)]">History window</Td>
              <Td className="text-xs">
                {formatDate(prediction.historyStartAt)} → {formatDate(prediction.historyEndAt)}
              </Td>
            </tr>
            <tr>
              <Td className="text-xs text-[var(--text-muted)]">Inference latency</Td>
              <Td>
                {formatLatency(prediction.inferenceLatencyMs)}
                <span className="ml-2 text-xs text-[var(--text-muted)]">total {formatLatency(prediction.totalLatencyMs)}</span>
              </Td>
            </tr>
            {prediction.historyUsed?.note ? (
              <tr>
                <Td className="text-xs text-[var(--text-muted)]">History note</Td>
                <Td className="text-xs">{prediction.historyUsed.note}</Td>
              </tr>
            ) : null}
          </TBody>
        </DataTable>
        <p className="text-xs text-[var(--text-subtle)]">
          <Link className="link" to={`/predictions?seriesId=${prediction.seriesId}`}>
            All predictions for this series
          </Link>
        </p>
      </div>
    </Card>
  );
}
