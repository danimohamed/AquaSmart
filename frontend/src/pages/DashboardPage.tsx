import { useMemo, useState } from "react";
import { Link } from "react-router-dom";

import { useAlertSummary, useAllSeries, useModels, useObservationWindow, usePredictions } from "../api/hooks";
import type { Prediction } from "../api/types";
import { ApiClientError } from "../api/client";
import { AlertRow } from "../components/AlertRow";
import { Badge } from "../components/Badge";
import { LinkButton } from "../components/Button";
import { Card } from "../components/Card";
import { ObservationsChart } from "../components/charts/Charts";
import { DataBoundary } from "../components/DataBoundary";
import { DataTable, TBody, Td, Th, THead } from "../components/DataTable";
import { HealthStrip } from "../components/HealthStrip";
import { DatasetKindBadge } from "../components/KindBadge";
import { PageHeader } from "../components/PageHeader";
import { SkeletonCard, SkeletonChart, SkeletonTiles } from "../components/Skeleton";
import { ErrorState } from "../components/States";
import { StatTile, Unavailable } from "../components/StatTile";
import { formatDate } from "../lib/datetime";
import { formatCompactCount, formatLatency, formatNumber } from "../lib/format";

const CHART_WINDOW = 200;

export function DashboardPage() {
  const series = useAllSeries();
  const predictions = usePredictions({ page: 0, size: 8, sort: "createdAt,desc" }, true);
  const summary = useAlertSummary();
  const models = useModels();

  const seriesList = series.data ?? [];
  const [selectedId, setSelectedId] = useState<string | null>(null);
  const selected = useMemo(
    () => seriesList.find((item) => item.id === selectedId) ?? seriesList.find((item) => item.target) ?? seriesList[0] ?? null,
    [seriesList, selectedId],
  );
  const window = useObservationWindow(selected?.id, CHART_WINDOW);

  const totalObservations = useMemo(
    () => seriesList.reduce((acc, item) => acc + (item.observationCount ?? 0), 0),
    [seriesList],
  );
  const predictionTotal = predictions.data?.totalElements ?? null;
  const completedLatencies = useMemo(() => {
    const values = (predictions.data?.content ?? [])
      .filter((p) => p.status === "COMPLETED" && p.inferenceLatencyMs !== null)
      .map((p) => p.inferenceLatencyMs as number);
    if (values.length === 0) return null;
    const sorted = [...values].sort((a, b) => a - b);
    return { median: sorted[Math.floor(sorted.length / 2)], min: sorted[0], max: sorted[sorted.length - 1], n: sorted.length };
  }, [predictions.data]);

  const seriesError = series.error instanceof ApiClientError ? series.error.friendlyMessage : null;

  return (
    <div className="space-y-5">
      <PageHeader
        level={2}
        title="Operational overview"
        description="Live view of the measurement catalogue, the latest one-step forecasts and threshold alerts. Every figure below is read from a service response; a failed call is shown as unavailable, never estimated."
        actions={
          <>
            <LinkButton to="/import">Import data</LinkButton>
            <LinkButton to="/forecast" variant="primary">
              Run a forecast
            </LinkButton>
          </>
        }
      />

      <h1 className="sr-only">Operational overview</h1>
      <HealthStrip />

      {/* KPI row */}
      {series.isLoading && summary.isLoading ? (
        <SkeletonTiles count={4} />
      ) : (
        <div className="grid gap-3 sm:grid-cols-2 xl:grid-cols-4">
          <StatTile
            label="Metered series"
            value={series.error ? <Unavailable reason="measurement service" /> : formatCompactCount(seriesList.length)}
            hint={
              series.error
                ? seriesError
                : `${seriesList.filter((s) => s.waterConsumption).length} water consumption · ${seriesList.filter((s) => s.proxy).length} proxy`
            }
          />
          <StatTile
            label="Stored observations"
            value={series.error ? <Unavailable reason="measurement service" /> : formatCompactCount(totalObservations)}
            hint={series.error ? seriesError : "Sum of observationCount over every series"}
          />
          <StatTile
            label="Archived forecasts"
            value={
              predictions.error ? (
                <Unavailable reason="forecast service" />
              ) : predictions.isLoading ? (
                <span className="text-base font-medium text-[var(--text-subtle)]">…</span>
              ) : (
                formatCompactCount(predictionTotal)
              )
            }
            hint={
              predictions.data
                ? `${predictions.data.content.filter((p) => p.status === "FAILED").length} failed in the latest batch`
                : (predictions.error instanceof ApiClientError ? predictions.error.friendlyMessage : "Not loaded")
            }
          />
          <StatTile
            label="Active alerts"
            tone={(summary.data?.criticalActive ?? 0) > 0 ? "danger" : "neutral"}
            value={summary.error ? <Unavailable reason="alert service" /> : summary.data ? formatCompactCount(summary.data.active) : "…"}
            hint={
              summary.data
                ? `${summary.data.criticalActive} critical · ${summary.data.warningActive} warning · ${summary.data.acknowledged} acknowledged`
                : (summary.error instanceof ApiClientError ? summary.error.friendlyMessage : "Not loaded")
            }
            footer={
              summary.data?.lastAlertAt ? (
                <p className="text-xs text-[var(--text-subtle)]">Last alert {formatDate(summary.data.lastAlertAt)}</p>
              ) : null
            }
          />
        </div>
      )}

      <div className="grid gap-4 xl:grid-cols-[minmax(0,1.6fr)_minmax(0,1fr)]">
        {/* Series trend */}
        <Card
          title="Series trend"
          description={selected ? `${selected.variable} · ${selected.unit} · last ${CHART_WINDOW} stored observations` : "Select a series"}
          actions={
            selected && seriesList.length > 0 ? (
              <label className="flex items-center gap-2 text-xs text-[var(--text-muted)]">
                <span className="sr-only">Series to chart</span>
                <select
                  value={selected.id}
                  onChange={(event) => setSelectedId(event.target.value)}
                  className="max-w-[16rem] rounded-lg border border-[var(--border-strong)] bg-[var(--bg-elevated)] px-2 py-1.5 text-xs text-[var(--text)]"
                >
                  {seriesList.map((item) => (
                    <option key={item.id} value={item.id}>
                      {item.variable} — {item.datasetName}
                    </option>
                  ))}
                </select>
              </label>
            ) : null
          }
        >
          <div className="px-5 py-4">
            {series.error ? (
              <ErrorState error={series.error} onRetry={() => void series.refetch()} />
            ) : series.isLoading ? (
              <SkeletonChart />
            ) : !selected ? (
              <p className="py-10 text-center text-sm text-[var(--text-muted)]">
                No series yet. <Link className="link" to="/import">Import a measurement file</Link> to start.
              </p>
            ) : (
              <>
                <div className="mb-3 flex flex-wrap items-center gap-2">
                  <DatasetKindBadge kind={selected.datasetKind} />
                  <Badge tone="neutral">{selected.frequency}</Badge>
                  {selected.target ? <Badge tone="info">model target</Badge> : <Badge tone="neutral">driver</Badge>}
                  <span className="text-xs text-[var(--text-muted)]">
                    {formatDate(selected.startAt)} → {formatDate(selected.endAt)}
                  </span>
                </div>
                <DataBoundary
                  loading={window.isLoading}
                  error={window.error}
                  isEmpty={(window.data?.content.length ?? 0) === 0}
                  skeleton={<SkeletonChart />}
                  empty={{ title: "No observations stored for this series yet" }}
                  onRetry={() => void window.refetch()}
                >
                  <ObservationsChart
                    title={`${selected.variable} over time`}
                    caption={`Observed values in ${selected.unit}, UTC. Source: measurement-service (${selected.observationCount} rows stored).`}
                    points={(window.data?.content ?? []).map((row) => ({ timestamp: row.timestamp, value: row.value }))}
                    unit={selected.unit}
                  />
                </DataBoundary>
              </>
            )}
          </div>
        </Card>

        <div className="space-y-4">
          {/* Inference latency */}
          <Card title="Model inference latency" description="ai-inference latency reported by the latest completed forecasts">
            <div className="px-5 py-4">
              {predictions.error ? (
                <p className="text-sm text-[var(--text-muted)]">
                  <Unavailable reason={predictions.error instanceof ApiClientError ? predictions.error.friendlyMessage : "forecast service"} />
                </p>
              ) : predictions.isLoading ? (
                <SkeletonCard rows={2} />
              ) : completedLatencies ? (
                <div className="space-y-2">
                  <p className="tabular text-3xl font-semibold text-[var(--text)]">{formatLatency(completedLatencies.median)}</p>
                  <p className="text-xs text-[var(--text-muted)]">
                    median over {completedLatencies.n} completed forecast{completedLatencies.n === 1 ? "" : "s"} · range{" "}
                    {formatLatency(completedLatencies.min)} – {formatLatency(completedLatencies.max)}
                  </p>
                  <p className="text-[11px] text-[var(--text-subtle)]">
                    Model inference only (scale + forward pass). The reference-window read is separate and reported per forecast.
                  </p>
                </div>
              ) : (
                <p className="text-sm text-[var(--text-muted)]">No completed forecast yet — latency is measured per request, nothing to average.</p>
              )}
            </div>
          </Card>

          {/* Latest forecasts */}
          <Card
            as="article"
            title="Latest forecasts"
            description="One-step-ahead predictions, newest first"
            actions={
              <Link className="link text-xs" to="/predictions">
                All predictions
              </Link>
            }
          >
            <div className="px-5 py-3">
              <DataBoundary
                loading={predictions.isLoading}
                error={predictions.error}
                isEmpty={(predictions.data?.content.length ?? 0) === 0}
                skeleton={<SkeletonCard rows={3} />}
                empty={{
                  title: "No forecast archived yet",
                  description: "Run one from the forecasting workspace.",
                  action: <LinkButton to="/forecast" size="sm" variant="primary">Run a forecast</LinkButton>,
                }}
                onRetry={() => void predictions.refetch()}
              >
                <ul className="divide-y divide-[var(--border)]">
                  {(predictions.data?.content ?? []).map((prediction) => (
                    <ForecastListItem key={prediction.id} prediction={prediction} />
                  ))}
                </ul>
              </DataBoundary>
            </div>
          </Card>
        </div>
      </div>

      {/* Latest alerts */}
      <Card
        as="article"
        title="Latest alerts"
        description="Measurement alerts are real threshold violations; forecast alerts warn about a predicted value."
        actions={
          <Link className="link text-xs" to="/alerts">
            Manage alerts
          </Link>
        }
      >
        <div className="px-5 py-4">
          <DataBoundary
            loading={summary.isLoading}
            error={summary.error}
            isEmpty={(summary.data?.latest.length ?? 0) === 0}
            skeleton={<SkeletonCard rows={4} />}
            empty={{ title: "No alert recorded", description: "Create a threshold rule to start monitoring a series." }}
            onRetry={() => void summary.refetch()}
          >
            <ul className="space-y-2">
              {(summary.data?.latest ?? []).slice(0, 6).map((alert) => (
                <AlertRow key={alert.id} alert={alert} dense />
              ))}
            </ul>
          </DataBoundary>
        </div>
      </Card>

      {/* Registry summary (models available) */}
      <Card title="Model registry" description="Deployable LSTM/TCN versions mirrored from ai-inference" actions={<Link className="link text-xs" to="/models">Open registry</Link>}>
        <div className="px-5 py-4">
          {models.error ? (
            <p className="text-sm">
              <Unavailable reason={models.error instanceof ApiClientError ? models.error.friendlyMessage : "forecast service"} />
            </p>
          ) : models.isLoading ? (
            <SkeletonCard rows={2} />
          ) : (models.data?.length ?? 0) === 0 ? (
            <p className="text-sm text-[var(--text-muted)]">The model catalogue is empty — sync it from the registry page.</p>
          ) : (
            <DataTable caption="Models available by dataset">
              <THead>
                <tr>
                  <Th>Dataset</Th>
                  <Th numeric>LSTM</Th>
                  <Th numeric>TCN</Th>
                  <Th numeric>Windows</Th>
                </tr>
              </THead>
              <TBody>
                {Object.entries(
                  (models.data ?? []).reduce<Record<string, { lstm: number; tcn: number; windows: Set<number> }>>((acc, model) => {
                    const entry = (acc[model.datasetKey] ??= { lstm: 0, tcn: 0, windows: new Set<number>() });
                    if (model.name === "LSTM") entry.lstm += 1;
                    if (model.name === "TCN") entry.tcn += 1;
                    entry.windows.add(model.sequenceLength);
                    return acc;
                  }, {}),
                ).map(([key, counts]) => (
                  <tr key={key}>
                    <Td className="font-medium">{key}</Td>
                    <Td numeric>{counts.lstm}</Td>
                    <Td numeric>{counts.tcn}</Td>
                    <Td numeric>{[...counts.windows].sort((a, b) => a - b).join(" / ")}</Td>
                  </tr>
                ))}
              </TBody>
            </DataTable>
          )}
        </div>
      </Card>
    </div>
  );
}

function ForecastListItem({ prediction }: { prediction: Prediction }) {
  const value = prediction.values[0];
  const statusTone = prediction.status === "COMPLETED" ? "success" : prediction.status === "FAILED" ? "danger" : "warning";
  return (
    <li className="py-2.5 first:pt-0 last:pb-0">
      <div className="flex flex-wrap items-center gap-2">
        <Link to={`/predictions/${prediction.id}`} className="link text-sm font-semibold">
          {prediction.model} · {prediction.modelId ?? prediction.modelVersion ?? "—"}
        </Link>
        <Badge tone={statusTone}>{prediction.status}</Badge>
        <span className="ml-auto text-xs text-[var(--text-muted)]">
          {prediction.forecastStartAt ? formatDate(prediction.forecastStartAt) : "—"}
        </span>
      </div>
      <div className="mt-1 flex flex-wrap items-center gap-x-4 gap-y-1 text-xs text-[var(--text-muted)]">
        <span className="tabular font-semibold text-[var(--text)]">
          {value ? `${formatNumber(value.predicted)} ${prediction.unit ?? ""}` : prediction.errorCode ?? "no value"}
        </span>
        <span>window {prediction.sequenceLength}</span>
        <span>source {prediction.inputSource}</span>
        <span>inference {formatLatency(prediction.inferenceLatencyMs)}</span>
      </div>
    </li>
  );
}
