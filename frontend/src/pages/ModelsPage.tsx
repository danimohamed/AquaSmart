import { useMemo, useState } from "react";
import { Link, useSearchParams } from "react-router-dom";

import { useModels } from "../api/hooks";
import type { ModelVersion } from "../api/types";
import { Badge } from "../components/Badge";
import { Callout } from "../components/Callout";
import { Card } from "../components/Card";
import { DataBoundary } from "../components/DataBoundary";
import { DataTable, TBody, Td, Th, THead } from "../components/DataTable";
import { DatasetKindBadge } from "../components/KindBadge";
import { PageHeader } from "../components/PageHeader";
import { FilterSelect, SearchField } from "../components/SearchField";
import { SkeletonTable } from "../components/Skeleton";
import { formatDate } from "../lib/datetime";
import { formatNumber, formatPercent } from "../lib/format";
import { DATASET_KEY_LABELS } from "../lib/dataset";
import { parseMetrics } from "../lib/models";

const KEY_OPTIONS = [
  { value: "", label: "All dataset keys" },
  { value: "instructor", label: "instructor" },
  { value: "usgs", label: "usgs" },
  { value: "jena", label: "jena" },
];

export function ModelsPage() {
  const [params] = useSearchParams();
  const highlight = params.get("highlight") ?? "";
  const models = useModels();
  const [search, setSearch] = useState("");
  const [key, setKey] = useState("");

  const filtered = useMemo(() => {
    const needle = search.trim().toLowerCase();
    return (models.data ?? []).filter(
      (model) =>
        (!key || model.datasetKey === key) &&
        (!needle ||
          model.modelId.toLowerCase().includes(needle) ||
          model.name.toLowerCase().includes(needle) ||
          model.datasetName.toLowerCase().includes(needle)),
    );
  }, [models.data, key, search]);

  const metricsOf = (model: ModelVersion) => parseMetrics(model.metrics);

  return (
    <div className="space-y-4">
      <PageHeader
        title="Model registry"
        description="LSTM and TCN versions mirrored from the ai-inference registry. Each row is a deployable artefact with its exact feature order, scaler and test metrics."
      />

      <Callout tone="info" title="Persistence and Random Forest are research-only">
        The research report compares the neural forecasters with persistence and Random Forest baselines. They have no inference
        artefact and are not in this catalogue: the forecast service only serves LSTM and TCN versions.
      </Callout>

      <section aria-label="Filters" className="surface grid gap-3 p-4 sm:grid-cols-2 lg:grid-cols-3">
        <SearchField label="Search" value={search} onChange={setSearch} placeholder="model id, name or dataset" />
        <FilterSelect label="Dataset key" value={key} onChange={setKey} options={KEY_OPTIONS} />
      </section>

      <DataBoundary
        loading={models.isLoading}
        error={models.error}
        isEmpty={filtered.length === 0}
        skeleton={<SkeletonTable rows={8} columns={6} />}
        empty={{
          title: models.data?.length ? "No model matches these filters" : "The model catalogue is empty",
          description: models.data?.length
            ? "Clear the search or the dataset filter."
            : "The forecast service imports the catalogue from ai-inference on startup (POST /api/models/sync forces it).",
        }}
        onRetry={() => void models.refetch()}
      >
        <div className="grid gap-3 lg:grid-cols-2 2xl:grid-cols-3">
          {filtered.map((model) => {
            const metrics = metricsOf(model);
            const highlighted = model.modelId === highlight;
            return (
              <Card
                key={model.id}
                as="article"
                className={highlighted ? "ring-2 ring-[var(--accent)]" : ""}
              >
                <div className="space-y-3 px-5 py-4">
                  <div className="flex flex-wrap items-center gap-2">
                    <h2 className="font-mono text-sm font-semibold text-[var(--text)]">{model.modelId}</h2>
                    <Badge tone="info">{model.version}</Badge>
                    <Badge tone="neutral">window {model.sequenceLength}</Badge>
                    {model.servedBy ? <span className="text-[11px] text-[var(--text-subtle)]">served by {model.servedBy}</span> : null}
                  </div>
                  <div className="flex flex-wrap items-center gap-2">
                    <DatasetKindBadge kind={model.datasetKind} />
                    <Badge tone="neutral">{DATASET_KEY_LABELS[model.datasetKey] ?? model.datasetKey}</Badge>
                    <Badge tone="neutral">scaler {model.scalerKind}</Badge>
                  </div>
                  <p className="text-xs text-[var(--text-muted)]">{model.architecture}</p>
                  <div>
                    <p className="text-[11px] font-semibold uppercase tracking-wide text-[var(--text-muted)]">Feature order</p>
                    <ol className="mt-1 flex flex-wrap gap-1.5">
                      {model.features.map((feature, index) => (
                        <li key={feature} className="rounded-md bg-[var(--bg-subtle)] px-1.5 py-0.5 font-mono text-[11px]">
                          {index + 1}. {feature}
                        </li>
                      ))}
                    </ol>
                  </div>
                  <DataTable caption={`Test metrics of ${model.modelId}`}>
                    <THead>
                      <tr>
                        <Th numeric>MAE</Th>
                        <Th numeric>RMSE</Th>
                        <Th numeric>R²</Th>
                      </tr>
                    </THead>
                    <TBody>
                      <tr>
                        <Td numeric>{metrics.mae === undefined ? "n/a" : `${formatNumber(metrics.mae)} ${model.unit}`}</Td>
                        <Td numeric>{metrics.rmse === undefined ? "n/a" : `${formatNumber(metrics.rmse)} ${model.unit}`}</Td>
                        <Td numeric>{metrics.r2 === undefined ? "n/a" : formatPercent(metrics.r2 * 100)}</Td>
                      </tr>
                    </TBody>
                  </DataTable>
                  <p className="text-[11px] text-[var(--text-subtle)]">
                    trained {model.trainedAt ? formatDate(model.trainedAt) : "—"} · registered {model.registeredAt ? formatDate(model.registeredAt) : "—"} · target {model.target}
                  </p>
                  <Link className="link text-xs" to={`/forecast?dataset=${model.datasetKey}`}>
                    Forecast with this dataset
                  </Link>
                </div>
              </Card>
            );
          })}
        </div>
      </DataBoundary>
    </div>
  );
}
