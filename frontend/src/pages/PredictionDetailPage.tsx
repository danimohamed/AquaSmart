import { Link, useParams } from "react-router-dom";

import { ApiClientError } from "../api/client";
import { useComparison, usePrediction } from "../api/hooks";
import { Badge } from "../components/Badge";
import { LinkButton } from "../components/Button";
import { Callout } from "../components/Callout";
import { Card } from "../components/Card";
import { ActualVsPredictedChart, ErrorChart } from "../components/charts/Charts";
import { DataBoundary } from "../components/DataBoundary";
import { DataTable, TBody, Td, Th, THead } from "../components/DataTable";
import { DatasetKindBadge } from "../components/KindBadge";
import { PageHeader } from "../components/PageHeader";
import { SkeletonCard, SkeletonChart, SkeletonTiles } from "../components/Skeleton";
import { StatTile } from "../components/StatTile";
import { ErrorState } from "../components/States";
import { formatDate } from "../lib/datetime";
import { formatExact, formatLatency, formatNumber, formatPercent } from "../lib/format";
import { statusTone } from "../lib/prediction-status";

export function PredictionDetailPage() {
  const { id } = useParams<{ id: string }>();
  const prediction = usePrediction(id);
  const comparison = useComparison(id);

  const comparisonError = comparison.error instanceof ApiClientError ? comparison.error : null;
  const notCompleted = comparisonError?.status === 409;

  return (
    <div className="space-y-4">
      <PageHeader
        eyebrow={
          <nav aria-label="Breadcrumb" className="flex items-center gap-1.5">
            <Link className="link" to="/predictions">
              Predictions
            </Link>
            <span aria-hidden="true">/</span>
            <span className="font-mono">{id?.slice(0, 8) ?? "…"}</span>
          </nav>
        }
        title={prediction.data ? `${prediction.data.model} forecast · ${prediction.data.target ?? ""}` : "Prediction"}
        description={prediction.data?.forecastStartAt ? `Forecast instant ${formatDate(prediction.data.forecastStartAt)} (UTC)` : undefined}
        actions={
          prediction.data?.seriesId ? (
            <LinkButton to={`/series/${prediction.data.seriesId}`}>Open series</LinkButton>
          ) : null
        }
      />

      {prediction.error ? (
        <div className="surface">
          <ErrorState error={prediction.error} onRetry={() => void prediction.refetch()} title="Could not load this prediction" />
        </div>
      ) : prediction.isLoading ? (
        <SkeletonCard rows={4} />
      ) : prediction.data ? (
        <>
          <section aria-label="Forecast provenance" className="grid gap-3 sm:grid-cols-2 xl:grid-cols-4">
            <StatTile
              label="Prediction"
              value={prediction.data.values[0] ? formatNumber(prediction.data.values[0].predicted) : "—"}
              unit={prediction.data.unit}
              hint={prediction.data.values[0] ? formatDate(prediction.data.values[0].forecastAt) : "no value stored"}
            />
            <StatTile label="Model version" value={<span className="font-mono text-base">{prediction.data.modelId ?? prediction.data.modelVersion ?? "—"}</span>} hint={`window ${prediction.data.sequenceLength} · horizon ${prediction.data.horizon}`} />
            <StatTile label="Input source" value={prediction.data.inputSource} hint={prediction.data.historyUsed?.note ?? `history ${prediction.data.historyStartAt ? formatDate(prediction.data.historyStartAt) : "—"} → ${prediction.data.historyEndAt ? formatDate(prediction.data.historyEndAt) : "—"}`} />
            <StatTile label="Inference latency" value={formatLatency(prediction.data.inferenceLatencyMs)} hint={`total request ${formatLatency(prediction.data.totalLatencyMs)}`} />
          </section>

          <div className="flex flex-wrap items-center gap-2">
            <Badge tone={statusTone(prediction.data.status)}>{prediction.data.status}</Badge>
            {prediction.data.datasetKind ? <DatasetKindBadge kind={prediction.data.datasetKind} /> : null}
            <span className="text-xs text-[var(--text-muted)]">created {formatDate(prediction.data.createdAt)}</span>
            {prediction.data.errorMessage ? <span className="text-xs text-[var(--danger)]">{prediction.data.errorCode}: {prediction.data.errorMessage}</span> : null}
          </div>

          {notCompleted ? (
            <Callout tone="warning" title="This forecast cannot be compared">
              {comparisonError?.friendlyMessage}
            </Callout>
          ) : (
            <>
              <Card title="Accuracy" description="MAE, RMSE and MAPE are computed by the forecast service from the stored forecast and the measured values — never by the dashboard.">
                <div className="px-5 py-4">
                  {comparison.isLoading ? (
                    <SkeletonTiles count={3} />
                  ) : comparison.error ? (
                    <ErrorState error={comparison.error} onRetry={() => void comparison.refetch()} title="Could not load the comparison" />
                  ) : (
                    <>
                      <div className="grid gap-3 sm:grid-cols-3">
                        <StatTile
                          label="MAE"
                          value={comparison.data?.mae === null || comparison.data?.mae === undefined ? "n/a" : formatNumber(comparison.data.mae)}
                          unit={comparison.data?.mae !== null && comparison.data?.mae !== undefined ? comparison.data?.unit : null}
                          hint="mean absolute error"
                        />
                        <StatTile
                          label="RMSE"
                          value={comparison.data?.rmse === null || comparison.data?.rmse === undefined ? "n/a" : formatNumber(comparison.data.rmse)}
                          unit={comparison.data?.rmse !== null && comparison.data?.rmse !== undefined ? comparison.data?.unit : null}
                          hint="root mean square error"
                        />
                        <StatTile
                          label="MAPE"
                          value={comparison.data?.mape === null || comparison.data?.mape === undefined ? "n/a" : formatPercent(comparison.data.mape)}
                          hint="mean absolute percentage error"
                        />
                      </div>
                      <p className="mt-3 text-xs text-[var(--text-muted)]">
                        {comparison.data?.comparedPoints ?? 0} compared point(s) · {comparison.data?.missingActualPoints ?? 0} without a measured value
                        {comparison.data && comparison.data.comparedPoints === 0
                          ? " — n/a means no measured value exists at the forecast instant yet (one-step horizon: a single forecast is one point)."
                          : "."}
                      </p>
                    </>
                  )}
                </div>
              </Card>

              <div className="grid gap-4 xl:grid-cols-2">
                <Card title="Actual vs predicted">
                  <div className="px-5 py-4">
                    <DataBoundary
                      loading={comparison.isLoading}
                      error={comparison.error}
                      isEmpty={(comparison.data?.points.length ?? 0) === 0}
                      skeleton={<SkeletonChart />}
                      empty={{ title: "No comparison point", description: "The forecast has no stored value to compare." }}
                      onRetry={() => void comparison.refetch()}
                    >
                      <ActualVsPredictedChart
                        title="Predicted and measured values"
                        caption={`Values in ${comparison.data?.unit ?? ""} at the forecast instant (UTC). Predicted is dashed; actual is solid.`}
                        points={(comparison.data?.points ?? []).map((point) => ({
                          forecastAt: point.forecastAt,
                          predicted: point.predicted,
                          actual: point.actual,
                          error: point.error,
                        }))}
                        unit={comparison.data?.unit ?? ""}
                      />
                    </DataBoundary>
                  </div>
                </Card>
                <Card title="Error">
                  <div className="px-5 py-4">
                    <DataBoundary
                      loading={comparison.isLoading}
                      error={comparison.error}
                      isEmpty={(comparison.data?.points ?? []).every((point) => point.error === null)}
                      skeleton={<SkeletonChart height={180} />}
                      empty={{ title: "No measured value yet", description: "The residual appears once the observation at the forecast instant is imported." }}
                    >
                      <ErrorChart
                        points={(comparison.data?.points ?? []).map((point) => ({
                          forecastAt: point.forecastAt,
                          predicted: point.predicted,
                          actual: point.actual,
                          error: point.error,
                        }))}
                        unit={comparison.data?.unit ?? ""}
                      />
                    </DataBoundary>
                  </div>
                </Card>
              </div>

              <Card title="Comparison table" description="One row per forecast step">
                <DataBoundary
                  loading={comparison.isLoading}
                  error={comparison.error}
                  isEmpty={(comparison.data?.points.length ?? 0) === 0}
                  skeleton={<SkeletonCard rows={3} />}
                  empty={{ title: "No comparison point" }}
                >
                  <DataTable caption="Predicted, actual and error">
                    <THead>
                      <tr>
                        <Th numeric>Step</Th>
                        <Th>Forecast instant (UTC)</Th>
                        <Th numeric>Predicted ({comparison.data?.unit ?? ""})</Th>
                        <Th numeric>Actual ({comparison.data?.unit ?? ""})</Th>
                        <Th numeric>Error</Th>
                      </tr>
                    </THead>
                    <TBody>
                      {(comparison.data?.points ?? []).map((point) => (
                        <tr key={point.step}>
                          <Td numeric>{point.step}</Td>
                          <Td>{formatDate(point.forecastAt)}</Td>
                          <Td numeric className="font-medium">{formatExact(point.predicted)}</Td>
                          <Td numeric>{point.actual === null ? <span className="text-[var(--text-subtle)]">not measured</span> : formatExact(point.actual)}</Td>
                          <Td numeric>{point.error === null ? "—" : formatExact(point.error)}</Td>
                        </tr>
                      ))}
                    </TBody>
                  </DataTable>
                </DataBoundary>
              </Card>
            </>
          )}

          <Card title="Stored values" description="Values archived with the forecast row">
            <DataTable caption="Stored forecast values">
              <THead>
                <tr>
                  <Th numeric>Step</Th>
                  <Th>Forecast instant (UTC)</Th>
                  <Th numeric>Predicted ({prediction.data.unit ?? ""})</Th>
                  <Th numeric>Actual</Th>
                </tr>
              </THead>
              <TBody>
                {prediction.data.values.map((value) => (
                  <tr key={value.step}>
                    <Td numeric>{value.step}</Td>
                    <Td>{formatDate(value.forecastAt)}</Td>
                    <Td numeric className="font-medium">{formatExact(value.predicted)}</Td>
                    <Td numeric>{value.actual === null ? "—" : formatExact(value.actual)}</Td>
                  </tr>
                ))}
              </TBody>
            </DataTable>
          </Card>
        </>
      ) : null}
    </div>
  );
}
