import { useMemo, useState } from "react";
import { Link, useNavigate, useParams } from "react-router-dom";

import { useObservationWindow, useObservations, useSeries, useSeriesStatistics } from "../api/hooks";
import { Badge } from "../components/Badge";
import { LinkButton } from "../components/Button";
import { Card } from "../components/Card";
import { ObservationsChart } from "../components/charts/Charts";
import { DataBoundary } from "../components/DataBoundary";
import { DataTable, TBody, Td, Th, THead } from "../components/DataTable";
import { DatasetKindBadge } from "../components/KindBadge";
import { PageHeader } from "../components/PageHeader";
import { Pagination } from "../components/Pagination";
import { SkeletonCard, SkeletonChart, SkeletonTable } from "../components/Skeleton";
import { ErrorState } from "../components/States";
import { formatDate } from "../lib/datetime";
import { formatExact, formatNumber } from "../lib/format";

const RANGE_OPTIONS = [
  { value: "100", label: "Last 100" },
  { value: "500", label: "Last 500" },
] as const;

type ChartRange = (typeof RANGE_OPTIONS)[number]["value"];

export function SeriesDetailPage() {
  const { id } = useParams<{ id: string }>();
  const navigate = useNavigate();
  const series = useSeries(id);
  const statistics = useSeriesStatistics(id);
  const [chartRange, setChartRange] = useState<ChartRange | "page">("100");
  const [page, setPage] = useState(0);
  const [size, setSize] = useState(50);
  const table = useObservations(id, { page, size, sort: "observedAt,desc" });
  const window = useObservationWindow(id, Number(chartRange === "page" ? size : chartRange));

  const stats = statistics.data;
  const chartPoints = useMemo(
    () => (window.data?.content ?? []).map((row) => ({ timestamp: row.timestamp, value: row.value })),
    [window.data],
  );

  if (series.error) {
    return (
      <div className="space-y-4">
        <PageHeader title="Series" description={`Identifier ${id ?? "—"}`} />
        <div className="surface">
          <ErrorState error={series.error} onRetry={() => void series.refetch()} title="Could not load this series" />
          <div className="px-5 pb-5">
            <LinkButton to="/series">
              Back to series
            </LinkButton>
          </div>
        </div>
      </div>
    );
  }

  return (
    <div className="space-y-4">
      <PageHeader
        eyebrow={
          <nav aria-label="Breadcrumb" className="flex items-center gap-1.5">
            <Link className="link" to="/series">
              Series
            </Link>
            <span aria-hidden="true">/</span>
            <span>{series.data?.variable ?? "…"}</span>
          </nav>
        }
        title={series.data ? `${series.data.variable} · ${series.data.unit}` : "Loading series…"}
        description={series.data?.datasetName ?? undefined}
        actions={<LinkButton to={`/forecast?series=${id ?? ""}`} variant="primary">Forecast this series</LinkButton>}
      />

      {series.isLoading ? (
        <SkeletonCard rows={2} />
      ) : series.data ? (
        <section aria-label="Series metadata" className="surface flex flex-wrap items-center gap-x-5 gap-y-2 px-4 py-3 text-sm">
          <DatasetKindBadge kind={series.data.datasetKind} />
          <Badge tone="neutral">{series.data.frequency}</Badge>
          {series.data.target ? <Badge tone="info">model target</Badge> : <Badge tone="neutral">driver</Badge>}
          <span className="text-[var(--text-muted)]">{series.data.observationCount.toLocaleString("en-US")} observations</span>
          <span className="text-[var(--text-muted)]">
            {formatDate(series.data.startAt)} → {formatDate(series.data.endAt)}
          </span>
          {series.data.datasetSource ? <span className="text-xs text-[var(--text-subtle)]">source: {series.data.datasetSource}</span> : null}
          {series.data.skippedRows > 0 ? <span className="text-xs text-[var(--warning)]">{series.data.skippedRows} rows skipped at import</span> : null}
        </section>
      ) : null}

      <div className="grid gap-4 xl:grid-cols-[minmax(0,1fr)_320px]">
        <Card
          title="Observations"
          description="Stored values in UTC. The range selector only changes the plotted window, never the data."
          actions={
            <fieldset className="flex items-center gap-1" aria-label="Chart range">
              <legend className="sr-only">Chart range</legend>
              {RANGE_OPTIONS.map((option) => (
                <button
                  key={option.value}
                  type="button"
                  aria-pressed={chartRange === option.value}
                  onClick={() => setChartRange(option.value)}
                  className={`rounded-md px-2 py-1 text-xs ${chartRange === option.value ? "bg-[var(--accent-soft)] font-semibold text-[var(--accent-soft-text)]" : "text-[var(--text-muted)] hover:bg-[var(--bg-subtle)]"}`}
                >
                  {option.label}
                </button>
              ))}
              <button
                type="button"
                aria-pressed={chartRange === "page"}
                onClick={() => setChartRange("page")}
                className={`rounded-md px-2 py-1 text-xs ${chartRange === "page" ? "bg-[var(--accent-soft)] font-semibold text-[var(--accent-soft-text)]" : "text-[var(--text-muted)] hover:bg-[var(--bg-subtle)]"}`}
              >
                Current page
              </button>
            </fieldset>
          }
        >
          <div className="px-5 py-4">
            <DataBoundary
              loading={window.isLoading}
              error={window.error}
              isEmpty={chartPoints.length === 0}
              skeleton={<SkeletonChart />}
              empty={{ title: "No observations in this window" }}
              onRetry={() => void window.refetch()}
            >
              <ObservationsChart
                title={`${series.data?.variable ?? "Series"} observations`}
                caption={`${
                  chartRange === "page" ? "The rows of the current table page" : `The last ${chartRange} stored observations`
                }, in ${series.data?.unit ?? ""}, UTC.`}
                points={chartPoints}
                unit={series.data?.unit ?? ""}
              />
            </DataBoundary>
          </div>
        </Card>

        <Card title="Statistics" description={stats ? `${stats.count.toLocaleString("en-US")} values${stats.from ? ` since ${formatDate(stats.from)}` : ""}` : undefined}>
          <div className="px-5 py-4">
            <DataBoundary
              loading={statistics.isLoading}
              error={statistics.error}
              skeleton={<SkeletonCard rows={6} />}
              onRetry={() => void statistics.refetch()}
            >
              {stats && stats.count === 0 ? (
                <p className="text-sm text-[var(--text-muted)]">No values to summarise yet.</p>
              ) : (
                <dl className="grid grid-cols-2 gap-x-4 gap-y-3 text-sm">
                  {(
                    [
                      ["Minimum", stats?.min],
                      ["Maximum", stats?.max],
                      ["Mean", stats?.mean],
                      ["Median", stats?.median],
                      ["P05", stats?.p05],
                      ["P95", stats?.p95],
                      ["Std. deviation", stats?.stddev],
                    ] as const
                  ).map(([label, value]) => (
                    <div key={label}>
                      <dt className="text-[11px] font-semibold uppercase tracking-wide text-[var(--text-muted)]">{label}</dt>
                      <dd className="tabular font-medium">
                        {value === null || value === undefined ? "n/a" : `${formatNumber(value)} ${stats?.unit ?? ""}`}
                      </dd>
                    </div>
                  ))}
                </dl>
              )}
            </DataBoundary>
          </div>
        </Card>
      </div>

      <Card title="Observation table" description="Newest first; each row is one stored instant">
        <DataBoundary
          loading={table.isLoading}
          error={table.error}
          isEmpty={(table.data?.content.length ?? 0) === 0}
          skeleton={<SkeletonTable rows={8} columns={3} />}
          empty={{ title: "No observations stored" }}
          onRetry={() => void table.refetch()}
        >
          <DataTable caption={`Observations of ${series.data?.variable ?? "series"}`}>
            <THead>
              <tr>
                <Th>Timestamp (UTC)</Th>
                <Th numeric>Value ({series.data?.unit ?? ""})</Th>
                <Th>Features recorded</Th>
              </tr>
            </THead>
            <TBody>
              {(table.data?.content ?? []).map((row) => (
                <tr key={row.id}>
                  <Td>{formatDate(row.timestamp)}</Td>
                  <Td numeric className="font-medium">
                    {formatExact(row.value)}
                  </Td>
                  <Td className="text-xs text-[var(--text-muted)]">
                    {Object.entries(row.features ?? {})
                      .filter(([name]) => name !== series.data?.variable)
                      .map(([name, value]) => `${name}=${formatNumber(value)}`)
                      .join(", ") || "—"}
                  </Td>
                </tr>
              ))}
            </TBody>
          </DataTable>
          {table.data ? (
            <Pagination
              page={table.data.page}
              size={table.data.size}
              totalElements={table.data.totalElements}
              totalPages={table.data.totalPages}
              onPage={setPage}
              onSize={(next) => {
                setSize(next);
                setPage(0);
              }}
              itemLabel="observations"
            />
          ) : null}
        </DataBoundary>
      </Card>
      <p className="text-xs text-[var(--text-subtle)]">
        <Link className="link" to="/series">
          ← All series
        </Link>
        {" · "}
        <button type="button" className="link" onClick={() => navigate(`/predictions?seriesId=${id ?? ""}`)}>
          Predictions for this series
        </button>
      </p>
    </div>
  );
}
