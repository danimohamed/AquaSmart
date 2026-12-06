import { useMemo, useState } from "react";
import { Link, useNavigate, useSearchParams } from "react-router-dom";

import { useAllSeries, usePredictions } from "../api/hooks";
import type { Prediction } from "../api/types";
import { Badge } from "../components/Badge";
import { LinkButton } from "../components/Button";
import { DataBoundary } from "../components/DataBoundary";
import { DataTable, TBody, Td, Th, THead } from "../components/DataTable";
import { DatasetKindBadge } from "../components/KindBadge";
import { PageHeader } from "../components/PageHeader";
import { Pagination } from "../components/Pagination";
import { FilterSelect } from "../components/SearchField";
import { SkeletonTable } from "../components/Skeleton";
import { formatDate, toIsoInstant } from "../lib/datetime";
import { formatLatency, formatNumber } from "../lib/format";
import { statusTone } from "../lib/prediction-status";

const STATUS_OPTIONS = [
  { value: "", label: "All statuses" },
  { value: "COMPLETED", label: "Completed" },
  { value: "PENDING", label: "Pending" },
  { value: "FAILED", label: "Failed" },
];

const MODEL_OPTIONS = [
  { value: "", label: "All models" },
  { value: "LSTM", label: "LSTM" },
  { value: "TCN", label: "TCN" },
];

export function PredictionsPage() {
  const [params, setParams] = useSearchParams();
  const navigate = useNavigate();
  const seriesQuery = useAllSeries();
  const [page, setPage] = useState(0);
  const [size, setSize] = useState(20);
  const [status, setStatus] = useState("");
  const [model, setModel] = useState(params.get("model") ?? "");
  const [dataset, setDataset] = useState(params.get("dataset") ?? "");
  const [from, setFrom] = useState(params.get("from") ?? "");
  const [to, setTo] = useState(params.get("to") ?? "");
  const seriesId = params.get("seriesId") ?? "";

  const listParams = useMemo(
    () => ({
      seriesId: seriesId || undefined,
      status: (status || undefined) as "COMPLETED" | "PENDING" | "FAILED" | undefined,
      model: model || undefined,
      dataset: dataset.trim() || undefined,
      from: toIsoInstant(from) ?? undefined,
      to: toIsoInstant(to) ?? undefined,
      page,
      size,
      sort: "createdAt,desc" as const,
    }),
    [seriesId, status, model, dataset, from, to, page, size],
  );
  const query = usePredictions(listParams);

  const reset = (patch: { key: string; value: string }) => {
    setPage(0);
    if (patch.key === "seriesId") {
      const next = new URLSearchParams(params);
      if (patch.value) next.set("seriesId", patch.value);
      else next.delete("seriesId");
      setParams(next, { replace: true });
    }
  };

  const seriesOptions = [
    { value: "", label: "All series" },
    ...(seriesQuery.data ?? []).map((series) => ({ value: series.id, label: `${series.variable} — ${series.datasetName}` })),
  ];

  const datasetKeyOptions = [
    { value: "", label: "All dataset keys" },
    { value: "instructor", label: "instructor" },
    { value: "usgs", label: "usgs" },
    { value: "jena", label: "jena" },
  ];

  return (
    <div className="space-y-4">
      <PageHeader
        title="Prediction history"
        description="Every archived forecast, including failed attempts (the service removes requests it refuses before calling the model, so a FAILED row means the inference call itself failed)."
        actions={<LinkButton to="/forecast" variant="primary">Run a forecast</LinkButton>}
      />

      <section aria-label="Filters" className="surface grid gap-3 p-4 sm:grid-cols-2 lg:grid-cols-4">
        <FilterSelect label="Series" value={seriesId} onChange={(value) => reset({ key: "seriesId", value })} options={seriesOptions} />
        <FilterSelect label="Model" value={model} onChange={(value) => { setModel(value); setPage(0); }} options={MODEL_OPTIONS} />
        <FilterSelect label="Status" value={status} onChange={(value) => { setStatus(value); setPage(0); }} options={STATUS_OPTIONS} />
        <FilterSelect label="Dataset key" value={dataset} onChange={(value) => { setDataset(value); setPage(0); }} options={datasetKeyOptions} />
        <label className="block">
          <span className="mb-1 block text-xs font-semibold tracking-wide text-[var(--text-muted)]">Created from</span>
          <input
            type="date"
            value={from}
            onChange={(event) => { setFrom(event.target.value); setPage(0); }}
            className="w-full rounded-lg border border-[var(--border-strong)] bg-[var(--bg-elevated)] px-2.5 py-2 text-sm text-[var(--text)]"
          />
        </label>
        <label className="block">
          <span className="mb-1 block text-xs font-semibold tracking-wide text-[var(--text-muted)]">Created until</span>
          <input
            type="date"
            value={to}
            onChange={(event) => { setTo(event.target.value); setPage(0); }}
            className="w-full rounded-lg border border-[var(--border-strong)] bg-[var(--bg-elevated)] px-2.5 py-2 text-sm text-[var(--text)]"
          />
        </label>
        <p className="text-xs text-[var(--text-subtle)] sm:col-span-2 lg:col-span-4">Dates are UTC days; the range filters on the forecast creation instant.</p>
      </section>

      <DataBoundary
        loading={query.isLoading}
        error={query.error}
        isEmpty={(query.data?.content.length ?? 0) === 0}
        skeleton={<SkeletonTable rows={8} columns={7} />}
        empty={{
          title: "No prediction matches these filters",
          description: "Clear the filters or run a forecast from the workspace.",
          action: <LinkButton to="/forecast" size="sm" variant="primary">Run a forecast</LinkButton>,
        }}
        onRetry={() => void query.refetch()}
      >
        <div className="surface overflow-hidden">
          <DataTable caption="Prediction history">
            <THead>
              <tr>
                <Th>Created (UTC)</Th>
                <Th>Model</Th>
                <Th>Dataset</Th>
                <Th numeric>Window</Th>
                <Th>Source</Th>
                <Th numeric>Prediction</Th>
                <Th numeric>Inference</Th>
                <Th>Status</Th>
              </tr>
            </THead>
            <TBody>
              {(query.data?.content ?? []).map((prediction) => (
                <PredictionRow key={prediction.id} prediction={prediction} onOpen={() => navigate(`/predictions/${prediction.id}`)} />
              ))}
            </TBody>
          </DataTable>
          {query.data ? (
            <Pagination
              page={query.data.page}
              size={query.data.size}
              totalElements={query.data.totalElements}
              totalPages={query.data.totalPages}
              onPage={setPage}
              onSize={(next) => {
                setSize(next);
                setPage(0);
              }}
              itemLabel="predictions"
            />
          ) : null}
        </div>
      </DataBoundary>
    </div>
  );
}

function PredictionRow({ prediction, onOpen }: { prediction: Prediction; onOpen: () => void }) {
  const value = prediction.values[0];
  return (
    <tr className="cursor-pointer hover:bg-[var(--bg-subtle)]" onClick={onOpen}>
      <Td className="whitespace-nowrap text-xs">{formatDate(prediction.createdAt)}</Td>
      <Td>
        <Link to={`/predictions/${prediction.id}`} className="link font-medium" onClick={(event) => event.stopPropagation()}>
          {prediction.model}
        </Link>
        <span className="ml-1.5 font-mono text-[11px] text-[var(--text-subtle)]">{prediction.modelId ?? prediction.modelVersion ?? "—"}</span>
      </Td>
      <Td>{prediction.datasetKind ? <DatasetKindBadge kind={prediction.datasetKind} /> : <span className="text-xs text-[var(--text-subtle)]">{prediction.datasetKey ?? "—"}</span>}</Td>
      <Td numeric>{prediction.sequenceLength}</Td>
      <Td className="text-xs">{prediction.inputSource}</Td>
      <Td numeric className="font-medium">
        {value ? `${formatNumber(value.predicted)} ${prediction.unit ?? ""}` : prediction.errorCode ?? "—"}
      </Td>
      <Td numeric>{formatLatency(prediction.inferenceLatencyMs)}</Td>
      <Td>
        <Badge tone={statusTone(prediction.status)}>{prediction.status}</Badge>
      </Td>
    </tr>
  );
}
