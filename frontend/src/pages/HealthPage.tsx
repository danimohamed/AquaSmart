import { Link } from "react-router-dom";

import { ApiClientError } from "../api/client";
import { useHealth, useModels, useReference } from "../api/hooks";
import { Badge } from "../components/Badge";
import { Button } from "../components/Button";
import { Card } from "../components/Card";
import { DataTable, TBody, Td, Th, THead } from "../components/DataTable";
import { PageHeader } from "../components/PageHeader";
import { SkeletonCard } from "../components/Skeleton";
import { formatDate, formatRelative } from "../lib/datetime";
import { formatNumber } from "../lib/format";

type Tone = "success" | "warning" | "danger" | "neutral";

interface Dependency {
  name: string;
  target: string;
  status: string;
  tone: Tone;
  detail: string[];
}

function toneForStatus(status: string): Tone {
  const value = status.toUpperCase();
  if (value === "UP" || value === "OK") return "success";
  if (value === "DEGRADED") return "warning";
  if (value === "DOWN" || value === "UNAVAILABLE" || value === "ERROR" || value === "UNREACHABLE") return "danger";
  return "neutral";
}

function describeError(error: unknown): string {
  return error instanceof ApiClientError ? error.friendlyMessage : "No response";
}

export function HealthPage() {
  const health = useHealth();
  const models = useModels();
  const instructor = useReference("instructor");
  const usgs = useReference("usgs");
  const jena = useReference("jena");

  const dependencies: Dependency[] = [];
  if (health.data) {
    const measurement = health.data.measurement;
    dependencies.push({
      name: "measurement-service",
      target: "GET /measurement/actuator/health",
      status: measurement.status === "fulfilled" ? (measurement.value?.status ?? "unknown") : "unavailable",
      tone: measurement.status === "fulfilled" ? toneForStatus(measurement.value?.status ?? "") : "danger",
      detail: measurement.status === "rejected" ? [describeError(measurement.reason)] : ["Actuator health probe"],
    });
    if (health.data.forecast.status === "fulfilled") {
      const forecast = health.data.forecast.value;
      dependencies.push({
        name: "forecast-service",
        target: "GET /forecast/api/health",
        status: "UP",
        tone: "success",
        detail: [
          `${forecast.modelsRegistered} model versions registered`,
          `${forecast.predictions.total} predictions (${forecast.predictions.completed} completed, ${forecast.predictions.failed} failed)`,
          `reported ${formatDate(forecast.timestamp)}`,
        ],
      });
      const ai = forecast.aiInference;
      dependencies.push({
        name: "ai-inference",
        target: "reported by forecast-service",
        status: ai.status,
        tone: toneForStatus(ai.status),
        detail: [
          ai.modelsAvailable !== undefined ? `${ai.modelsAvailable} servable models` : "model count unavailable",
          ai.version ? `version ${ai.version}` : "",
          ai.error ?? "",
        ].filter(Boolean),
      });
      dependencies.push({
        name: "measurement (via forecast)",
        target: "forecast-service → measurement-service",
        status: forecast.measurement.status,
        tone: toneForStatus(forecast.measurement.status),
        detail: [forecast.measurement.seriesCount !== undefined ? `${forecast.measurement.seriesCount} series visible` : forecast.measurement.error ?? ""].filter(Boolean),
      });
    } else {
      dependencies.push({ name: "forecast-service", target: "GET /forecast/api/health", status: "unavailable", tone: "danger", detail: [describeError(health.data.forecast.reason)] });
    }
    const alert = health.data.alert;
    dependencies.push({
      name: "alert-service",
      target: "GET /alert/actuator/health",
      status: alert.status === "fulfilled" ? (alert.value?.status ?? "unknown") : "unavailable",
      tone: alert.status === "fulfilled" ? toneForStatus(alert.value?.status ?? "") : "danger",
      detail: alert.status === "rejected" ? [describeError(alert.reason)] : ["Actuator health probe"],
    });
  }

  return (
    <div className="space-y-4">
      <PageHeader
        title="System health"
        description="Dependency status as reported by each service. ai-inference is not exposed through the gateway; its status is reported by the forecast-service health endpoint."
        actions={
          <Button variant="secondary" onClick={() => void health.refetch()} busy={health.isFetching}>
            Refresh
          </Button>
        }
      />

      <Card title="Dependencies" description={health.dataUpdatedAt ? `Probed ${formatRelative(health.dataUpdatedAt)}` : undefined}>
        <div className="px-5 py-4">
          {health.isLoading ? (
            <SkeletonCard rows={5} />
          ) : health.error ? (
            <p className="text-sm text-[var(--danger)]">{describeError(health.error)}</p>
          ) : (
            <DataTable caption="Dependency health">
              <THead>
                <tr>
                  <Th>Service</Th>
                  <Th>Probe</Th>
                  <Th>Status</Th>
                  <Th>Details</Th>
                </tr>
              </THead>
              <TBody>
                {dependencies.map((dependency) => (
                  <tr key={dependency.name}>
                    <Td className="font-medium">{dependency.name}</Td>
                    <Td className="font-mono text-xs text-[var(--text-muted)]">{dependency.target}</Td>
                    <Td>
                      <Badge tone={dependency.tone}>{dependency.status.toUpperCase()}</Badge>
                    </Td>
                    <Td className="text-xs text-[var(--text-muted)]">{dependency.detail.join(" · ")}</Td>
                  </tr>
                ))}
              </TBody>
            </DataTable>
          )}
        </div>
      </Card>

      <div className="grid gap-4 xl:grid-cols-2">
        <Card title="Model registry" description="Deployable versions reported by the forecast service" actions={<Link className="link text-xs" to="/models">Open registry</Link>}>
          <div className="px-5 py-4">
            {models.isLoading ? (
              <SkeletonCard rows={3} />
            ) : models.error ? (
              <p className="text-sm text-[var(--danger)]">{describeError(models.error)}</p>
            ) : (
              <p className="text-sm text-[var(--text-muted)]">
                <span className="text-2xl font-semibold text-[var(--text)]">{models.data?.length ?? 0}</span> model versions across{" "}
                {new Set((models.data ?? []).map((model) => model.datasetKey)).size} dataset keys ·{" "}
                {new Set((models.data ?? []).map((model) => model.name)).size} architectures.
              </p>
            )}
          </div>
        </Card>

        <Card title="Reference coverage" description="Snapshot series bundled with ai-inference">
          <div className="space-y-3 px-5 py-4">
            {[instructor, usgs, jena].map((query, index) => {
              const dataset = ["instructor", "usgs", "jena"][index];
              return (
                <div key={dataset} className="rounded-lg border border-[var(--border)] px-3 py-2 text-sm">
                  <div className="flex flex-wrap items-center gap-2">
                    <span className="font-medium">{dataset}</span>
                    {query.isLoading ? (
                      <Badge tone="neutral">checking</Badge>
                    ) : query.error ? (
                      <Badge tone="neutral">unavailable</Badge>
                    ) : query.data?.available ? (
                      <Badge tone="success">{formatNumber(query.data.rows)} rows</Badge>
                    ) : (
                      <Badge tone="warning">not available</Badge>
                    )}
                    <span className="ml-auto text-xs text-[var(--text-muted)]">
                      {query.data ? `${formatDate(query.data.start)} → ${formatDate(query.data.end)}` : query.error ? describeError(query.error) : ""}
                    </span>
                  </div>
                  {query.data ? (
                    <p className="mt-1 text-xs text-[var(--text-subtle)]">
                      live source: {query.data.live_source.available ? query.data.live_source.kind ?? "available" : "none"} · target {query.data.target} ({query.data.target_unit})
                    </p>
                  ) : null}
                </div>
              );
            })}
            <p className="text-xs text-[var(--text-subtle)]">
              Reference metadata is proxied by the forecast service; if the proxy is unavailable the coverage shows unavailable rather than a guess.
            </p>
          </div>
        </Card>
      </div>
    </div>
  );
}
