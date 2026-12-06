import { useMemo, useState } from "react";
import { Link, useNavigate } from "react-router-dom";

import { useSeriesList } from "../api/hooks";
import type { SeriesSort } from "../api/measurement";
import type { DatasetKind } from "../api/types";
import { LinkButton } from "../components/Button";
import { DataBoundary } from "../components/DataBoundary";
import { DataTable, TBody, Td, Th, THead } from "../components/DataTable";
import { DatasetKindBadge } from "../components/KindBadge";
import { PageHeader } from "../components/PageHeader";
import { Pagination } from "../components/Pagination";
import { FilterSelect, SearchField } from "../components/SearchField";
import { SkeletonTable } from "../components/Skeleton";
import { formatDate } from "../lib/datetime";
import { formatCompactCount, formatNumber } from "../lib/format";

const KIND_OPTIONS = [
  { value: "", label: "All kinds" },
  { value: "WATER_CONSUMPTION", label: "Water consumption (m³)" },
  { value: "RIVER_DISCHARGE", label: "River discharge (ft³/s)" },
  { value: "METEOROLOGICAL_PROXY", label: "Meteorological proxy (°C)" },
];

const SORT_OPTIONS: { value: Exclude<SeriesSort, null>; label: string }[] = [
  { value: "observationCount,desc", label: "Most observations" },
  { value: "observationCount,asc", label: "Fewest observations" },
  { value: "createdAt,asc", label: "Oldest import first" },
  { value: "createdAt,desc", label: "Newest import first" },
];

export function SeriesPage() {
  const navigate = useNavigate();
  const [filters, setFilters] = useState<{
    search: string;
    kind: DatasetKind | "";
    dataset: string;
    onlyTargets: boolean;
    page: number;
    size: number;
    sort: SeriesSort;
  }>({
    search: "",
    kind: "",
    dataset: "",
    onlyTargets: false,
    page: 0,
    size: 20,
    sort: "createdAt,desc",
  });

  const query = useSeriesList(filters);
  const update = (patch: Partial<typeof filters>) => setFilters((current) => ({ ...current, page: 0, ...patch }));

  const datasetNames = useMemo(
    () => Array.from(new Set((query.data?.content ?? []).map((series) => series.datasetName))).sort(),
    [query.data],
  );

  return (
    <div className="space-y-4">
      <PageHeader
        title="Measurement series"
        description="Every imported variable. The kind badge states the physical meaning: consumption, river discharge or a meteorological proxy that is not water data."
        actions={<LinkButton to="/import" variant="primary">Import data</LinkButton>}
      />

      <section aria-label="Filters" className="surface grid gap-3 p-4 sm:grid-cols-2 lg:grid-cols-4">
        <SearchField label="Search" value={filters.search} onChange={(search) => update({ search })} placeholder="variable or dataset" />
        <FilterSelect label="Physical meaning" value={filters.kind} onChange={(kind) => update({ kind: kind as DatasetKind | "" })} options={KIND_OPTIONS} />
        <FilterSelect
          label="Dataset"
          value={filters.dataset}
          onChange={(dataset) => update({ dataset })}
          options={[{ value: "", label: "All datasets" }, ...datasetNames.map((name) => ({ value: name, label: name }))]}
        />
        <FilterSelect
          label="Order"
          value={filters.sort ?? ""}
          onChange={(sort) => update({ sort: (sort || "createdAt,desc") as SeriesSort })}
          options={[{ value: "", label: "Default order" }, ...SORT_OPTIONS]}
        />
        <label className="flex items-center gap-2 text-sm text-[var(--text-muted)] sm:col-span-2 lg:col-span-4">
          <input
            type="checkbox"
            checked={filters.onlyTargets}
            onChange={(event) => update({ onlyTargets: event.target.checked })}
            className="h-4 w-4 accent-[var(--accent)]"
          />
          Only model target variables (the quantities the forecasters predict)
        </label>
      </section>

      <DataBoundary
        loading={query.isLoading}
        error={query.error}
        isEmpty={(query.data?.content.length ?? 0) === 0}
        skeleton={<SkeletonTable rows={8} columns={6} />}
        empty={{
          title: filters.search || filters.kind || filters.dataset ? "No series match these filters" : "No series imported yet",
          description:
            filters.search || filters.kind || filters.dataset
              ? "Adjust the search or clear the filters."
              : "Import a CSV or JSON file to create the first series.",
          action: <LinkButton to="/import" size="sm" variant="primary">Import data</LinkButton>,
        }}
        onRetry={() => void query.refetch()}
      >
        <div className="surface overflow-hidden">
          <DataTable caption="Measurement series">
            <THead>
              <tr>
                <Th>Variable</Th>
                <Th>Physical meaning</Th>
                <Th>Dataset</Th>
                <Th>Frequency</Th>
                <Th numeric>Observations</Th>
                <Th>Coverage (UTC)</Th>
                <Th numeric>Range</Th>
              </tr>
            </THead>
            <TBody>
              {(query.data?.content ?? []).map((series) => (
                <tr
                  key={series.id}
                  className="cursor-pointer hover:bg-[var(--bg-subtle)]"
                  onClick={() => navigate(`/series/${series.id}`)}
                >
                  <Td>
                    <Link to={`/series/${series.id}`} className="link font-medium" onClick={(event) => event.stopPropagation()}>
                      {series.variable}
                    </Link>
                    <span className="ml-1.5 text-xs text-[var(--text-subtle)]">{series.unit}</span>
                    {series.target ? <span className="ml-2 text-[10px] font-semibold uppercase tracking-wide text-[var(--accent)]">target</span> : null}
                  </Td>
                  <Td>
                    <DatasetKindBadge kind={series.datasetKind} />
                  </Td>
                  <Td className="max-w-[16rem] truncate" title={series.datasetName}>
                    {series.datasetName}
                  </Td>
                  <Td>{series.frequency}</Td>
                  <Td numeric>{formatCompactCount(series.observationCount)}</Td>
                  <Td className="whitespace-nowrap text-xs">
                    {formatDate(series.startAt)} → {formatDate(series.endAt)}
                  </Td>
                  <Td numeric className="text-xs">
                    {formatNumber(series.valueMin)} – {formatNumber(series.valueMax)}
                  </Td>
                </tr>
              ))}
            </TBody>
          </DataTable>
          {query.data ? (
            <Pagination
              page={query.data.page}
              size={query.data.size}
              totalElements={query.data.totalElements}
              totalPages={query.data.totalPages}
              onPage={(page) => setFilters((current) => ({ ...current, page }))}
              onSize={(size) => setFilters((current) => ({ ...current, size, page: 0 }))}
              itemLabel="series"
            />
          ) : null}
        </div>
      </DataBoundary>
    </div>
  );
}
