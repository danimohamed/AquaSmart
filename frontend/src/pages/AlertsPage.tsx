import { useEffect, useRef, useState } from "react";
import { Link } from "react-router-dom";

import { ApiClientError } from "../api/client";
import {
  useAcknowledgeAlert,
  useAlertNotifications,
  useAlertRules,
  useAlertSummary,
  useAlerts,
  useAllSeries,
  useSaveAlertRule,
  useToggleAlertRule,
} from "../api/hooks";
import type { AlertRule, AlertStatusSlug, EventSourceSlug, MetricSlug, SeveritySlug } from "../api/types";
import { AlertRow } from "../components/AlertRow";
import { Badge } from "../components/Badge";
import { Button } from "../components/Button";
import { Callout } from "../components/Callout";
import { Card } from "../components/Card";
import { DataBoundary } from "../components/DataBoundary";
import { SelectField, TextField, ToggleField } from "../components/Field";
import { PageHeader } from "../components/PageHeader";
import { Pagination } from "../components/Pagination";
import { FilterSelect } from "../components/SearchField";
import { SkeletonCard, SkeletonTable } from "../components/Skeleton";
import { StatTile } from "../components/StatTile";
import { formatDate } from "../lib/datetime";
import { formatExact } from "../lib/format";
import { SEVERITY_STYLE, severityClass } from "../lib/alert-style";
import { datasetKindInfo } from "../lib/dataset";
import { draftFromRule, EMPTY_RULE, toRuleRequest, validateRule, type RuleDraft } from "../lib/rule-form";

const SEVERITY_OPTIONS = [
  { value: "", label: "All severities" },
  { value: "CRITICAL", label: "Critical" },
  { value: "WARNING", label: "Warning" },
  { value: "INFO", label: "Info" },
];

const STATUS_OPTIONS = [
  { value: "", label: "All statuses" },
  { value: "ACTIVE", label: "Active" },
  { value: "ACKNOWLEDGED", label: "Acknowledged" },
  { value: "RESOLVED", label: "Resolved" },
];

const SOURCE_OPTIONS = [
  { value: "", label: "Measurement + forecast" },
  { value: "MEASUREMENT", label: "Measurement (real violation)" },
  { value: "FORECAST", label: "Forecast (predicted warning)" },
];

export function AlertsPage() {
  const summary = useAlertSummary();
  const rules = useAlertRules();
  const [status, setStatus] = useState("ACTIVE");
  const [severity, setSeverity] = useState("");
  const [source, setSource] = useState("");
  const [page, setPage] = useState(0);
  const [size, setSize] = useState(20);
  const alerts = useAlerts({ status: status as AlertStatusSlug | "", severity: severity as SeveritySlug | "", source: source as EventSourceSlug | "", page, size });
  const acknowledge = useAcknowledgeAlert();
  const [drawerAlertId, setDrawerAlertId] = useState<string | null>(null);
  const [editing, setEditing] = useState<AlertRule | null>(null);

  return (
    <div className="space-y-4">
      <PageHeader
        title="Alerts"
        description="Threshold rules over measured values and forecasts. A measurement alert is a real violation; a forecast alert is a warning that the model predicts one next step."
      />

      <section aria-label="Alert counters" className="grid gap-3 sm:grid-cols-2 xl:grid-cols-4">
        <StatTile
          label="Active"
          tone="danger"
          value={summary.data ? summary.data.active : summary.error ? "unavailable" : "…"}
          hint={summary.data ? `${summary.data.criticalActive} critical · ${summary.data.warningActive} warning` : undefined}
        />
        <StatTile label="Acknowledged" tone="warning" value={summary.data ? summary.data.acknowledged : summary.error ? "unavailable" : "…"} hint="flagged as seen by an operator" />
        <StatTile label="Resolved" tone="success" value={summary.data ? summary.data.resolved : summary.error ? "unavailable" : "…"} hint="value returned inside the thresholds" />
        <StatTile
          label="Last alert"
          value={<span className="text-base text-[var(--text)]">{summary.data?.lastAlertAt ? formatDate(summary.data.lastAlertAt) : "—"}</span>}
          hint="event instant, UTC"
        />
      </section>

      <div className="grid gap-4 xl:grid-cols-[minmax(0,1fr)_minmax(0,1.1fr)]">
        <Card
          title="History"
          description="Newest events first"
          actions={
            <div className="flex flex-wrap gap-2">
              <FilterSelect label="" value={status} onChange={(value) => { setStatus(value); setPage(0); }} options={STATUS_OPTIONS} />
              <FilterSelect label="" value={severity} onChange={(value) => { setSeverity(value); setPage(0); }} options={SEVERITY_OPTIONS} />
              <FilterSelect label="" value={source} onChange={(value) => { setSource(value); setPage(0); }} options={SOURCE_OPTIONS} />
            </div>
          }
        >
          <div className="px-5 py-4">
            <DataBoundary
              loading={alerts.isLoading}
              error={alerts.error}
              isEmpty={(alerts.data?.content.length ?? 0) === 0}
              skeleton={<SkeletonCard rows={5} />}
              empty={{ title: "No alert matches these filters", description: "Rules raise alerts when a value crosses a threshold." }}
              onRetry={() => void alerts.refetch()}
            >
              <ul className="space-y-2">
                {(alerts.data?.content ?? []).map((alert) => (
                  <li key={alert.id}>
                    <ul>
                      <AlertRow alert={alert} dense />
                    </ul>
                    <div className="mt-1 flex flex-wrap gap-2 pl-1">
                      <Button size="sm" variant="secondary" onClick={() => setDrawerAlertId(alert.id)}>
                        Notifications
                      </Button>
                      {alert.status === "ACTIVE" ? (
                        <Button
                          size="sm"
                          onClick={() => acknowledge.mutate(alert.id)}
                          busy={acknowledge.isPending}
                        >
                          Acknowledge
                        </Button>
                      ) : (
                        <span className="self-center text-xs text-[var(--text-muted)]">
                          {alert.status === "ACKNOWLEDGED" ? `Acknowledged by ${alert.acknowledgedBy ?? "unknown"} ${alert.acknowledgedAt ? `· ${formatDate(alert.acknowledgedAt)}` : ""}` : `Resolved ${alert.resolvedAt ? formatDate(alert.resolvedAt) : ""}`}
                        </span>
                      )}
                    </div>
                  </li>
                ))}
              </ul>
              {acknowledge.error ? (
                <div className="mt-3">
                  <Callout tone="danger" role="alert" title="Could not acknowledge">
                    {acknowledge.error instanceof ApiClientError ? acknowledge.error.friendlyMessage : "Unknown error"}
                  </Callout>
                </div>
              ) : null}
              {alerts.data ? (
                <Pagination
                  page={alerts.data.page}
                  size={alerts.data.size}
                  totalElements={alerts.data.totalElements}
                  totalPages={alerts.data.totalPages}
                  onPage={setPage}
                  onSize={(next) => { setSize(next); setPage(0); }}
                  itemLabel="alerts"
                />
              ) : null}
            </DataBoundary>
          </div>
        </Card>

        <div className="space-y-4">
          <RuleEditor editing={editing} onSaved={() => setEditing(null)} onCancel={() => setEditing(null)} />
          <Card title="Rules" description="One rule per series and metric (measurement or forecast)">
            <div className="px-5 py-4">
              <DataBoundary loading={rules.isLoading} error={rules.error} isEmpty={(rules.data?.length ?? 0) === 0} skeleton={<SkeletonTable rows={4} columns={4} />} empty={{ title: "No rule yet", description: "Create one above to start monitoring a series." }} onRetry={() => void rules.refetch()}>
                <ul className="divide-y divide-[var(--border)]">
                  {(rules.data ?? []).map((rule) => (
                    <RuleItem key={rule.id} rule={rule} onEdit={() => setEditing(rule)} />
                  ))}
                </ul>
              </DataBoundary>
            </div>
          </Card>
        </div>
      </div>

      {drawerAlertId ? <NotificationDrawer alertId={drawerAlertId} onClose={() => setDrawerAlertId(null)} /> : null}
    </div>
  );
}

function RuleItem({ rule, onEdit }: { rule: AlertRule; onEdit: () => void }) {
  const toggle = useToggleAlertRule();
  const info = datasetKindInfo(rule.datasetKind);
  return (
    <li className="py-3 first:pt-0 last:pb-0">
      <div className="flex flex-wrap items-center gap-2">
        <Badge tone={rule.metric === "FORECAST" ? "warning" : "danger"}>{rule.metric}</Badge>
        <span className="text-sm font-semibold text-[var(--text)]">{rule.seriesLabel ?? rule.seriesId.slice(0, 8)}</span>
        <Badge tone="neutral">{info.short}</Badge>
        <Badge tone="neutral">{rule.unit}</Badge>
        <span className={`ml-auto inline-flex items-center gap-1 rounded-full border px-2 py-0.5 text-[11px] ${SEVERITY_STYLE[severityClass(rule.severity)]}`}>{rule.severity}</span>
      </div>
      <p className="mt-1 text-xs text-[var(--text-muted)]">
        upper {formatExact(rule.upperWarning)} / {formatExact(rule.upperCritical)} · lower {formatExact(rule.lowerWarning)} / {formatExact(rule.lowerCritical)} {rule.unit} · sustained {rule.sustainedPoints}
      </p>
      <p className="mt-0.5 text-xs text-[var(--text-subtle)]">
        notify: {[rule.notifyConsole && "console", rule.notifyWebhook && "webhook", rule.notifyEmail && "e-mail"].filter(Boolean).join(", ") || "none"}
        {rule.enabled ? "" : " · disabled"}
      </p>
      <div className="mt-1.5 flex flex-wrap gap-2">
        <Button size="sm" variant="secondary" onClick={onEdit}>
          Edit
        </Button>
        <Button size="sm" variant="ghost" onClick={() => toggle.mutate({ id: rule.id, enabled: !rule.enabled })} busy={toggle.isPending}>
          {rule.enabled ? "Disable" : "Enable"}
        </Button>
        <Link className="link self-center text-xs" to={`/series/${rule.seriesId}`}>
          Open series
        </Link>
      </div>
      {toggle.error ? (
        <p className="mt-1 text-xs text-[var(--danger)]">
          {toggle.error instanceof ApiClientError ? toggle.error.friendlyMessage : "Could not update the rule"}
        </p>
      ) : null}
    </li>
  );
}

function RuleEditor({ editing, onSaved, onCancel }: { editing: AlertRule | null; onSaved: () => void; onCancel: () => void }) {
  const series = useAllSeries();
  const save = useSaveAlertRule();
  const [draft, setDraft] = useState<RuleDraft>(() => (editing ? draftFromRule(editing) : EMPTY_RULE));
  const [errors, setErrors] = useState<Partial<Record<keyof RuleDraft, string>>>({});

  useEffect(() => {
    setDraft(editing ? draftFromRule(editing) : EMPTY_RULE);
    setErrors({});
  }, [editing]);

  const seriesOptions = [
    { value: "", label: "Choose a series…" },
    ...(series.data ?? []).map((item) => ({ value: item.id, label: `${item.variable} — ${item.datasetName} (${item.unit})` })),
  ];

  const update = (patch: Partial<RuleDraft>) => {
    let next = { ...draft, ...patch };
    if (patch.seriesId) {
      const chosen = (series.data ?? []).find((item) => item.id === patch.seriesId);
      if (chosen) next = { ...next, datasetKind: chosen.datasetKind, unit: next.unit || chosen.unit, seriesLabel: next.seriesLabel || `${chosen.variable} — ${chosen.datasetName}` };
    }
    setDraft(next);
  };

  const submit = (event: React.FormEvent) => {
    event.preventDefault();
    const found = validateRule(draft);
    setErrors(found);
    if (Object.keys(found).length > 0) return;
    save.mutate({ id: editing?.id, body: toRuleRequest(draft) }, { onSuccess: onSaved });
  };

  const serverError = save.error instanceof ApiClientError ? save.error : null;

  return (
    <Card title={editing ? "Edit rule" : "Create a threshold rule"} description="Upper and lower bounds have their own warning and critical levels.">
      <form className="space-y-3 px-5 py-4" onSubmit={submit} noValidate>
        <SelectField label="Series" required value={draft.seriesId} onChange={(seriesId) => update({ seriesId })} options={seriesOptions} disabled={Boolean(editing)} error={errors.seriesId} />
        <div className="grid gap-3 sm:grid-cols-2">
          <SelectField
            label="Metric"
            required
            value={draft.metric}
            onChange={(metric) => update({ metric: metric as MetricSlug })}
            options={[
              { value: "MEASUREMENT", label: "MEASUREMENT — a real violation" },
              { value: "FORECAST", label: "FORECAST — a predicted warning" },
            ]}
            disabled={Boolean(editing)}
          />
          <SelectField
            label="Severity"
            value={draft.severity}
            onChange={(severity) => update({ severity: severity as SeveritySlug })}
            options={[
              { value: "INFO", label: "Info" },
              { value: "WARNING", label: "Warning" },
              { value: "CRITICAL", label: "Critical" },
            ]}
          />
        </div>
        <div className="grid gap-3 sm:grid-cols-2">
          <TextField label="Upper warning" type="number" step="any" optionalHint="optional" value={draft.upperWarning} onChange={(upperWarning) => update({ upperWarning })} error={errors.upperWarning} />
          <TextField label="Upper critical" type="number" step="any" optionalHint="optional" value={draft.upperCritical} onChange={(upperCritical) => update({ upperCritical })} error={errors.upperCritical} />
          <TextField label="Lower warning" type="number" step="any" optionalHint="optional" value={draft.lowerWarning} onChange={(lowerWarning) => update({ lowerWarning })} error={errors.lowerWarning} />
          <TextField label="Lower critical" type="number" step="any" optionalHint="optional" value={draft.lowerCritical} onChange={(lowerCritical) => update({ lowerCritical })} error={errors.lowerCritical} />
          <TextField label="Sustained points" type="number" step="1" min="1" value={draft.sustainedPoints} onChange={(sustainedPoints) => update({ sustainedPoints })} error={errors.sustainedPoints} hint="Consecutive evaluations required (1–100)." />
          <TextField label="Unit" required value={draft.unit} onChange={(unit) => update({ unit })} error={errors.unit} />
        </div>
        <fieldset className="space-y-2 rounded-xl bg-[var(--bg-subtle)] p-3">
          <legend className="px-1 text-xs font-semibold uppercase tracking-wide text-[var(--text-muted)]">Notifications</legend>
          <ToggleField label="Console (service log)" checked={draft.notifyConsole} onChange={(notifyConsole) => update({ notifyConsole })} />
          <TextField label="Webhook URL" type="url" optionalHint="optional" value={draft.notifyWebhook} onChange={(notifyWebhook) => update({ notifyWebhook })} error={errors.notifyWebhook} placeholder="https://example.internal/hooks/aquasmart" />
          <TextField label="E-mail" type="email" optionalHint="optional" value={draft.notifyEmail} onChange={(notifyEmail) => update({ notifyEmail })} error={errors.notifyEmail} placeholder="ops@example.org" />
        </fieldset>
        {serverError ? (
          <Callout tone="danger" role="alert" title={`The alert service rejected the rule (${serverError.code ?? serverError.status})`}>
            <p>{serverError.friendlyMessage}</p>
            {Object.entries(serverError.fieldErrors()).map(([field, message]) => (
              <p key={field} className="mt-1 text-xs">
                {field}: {message}
              </p>
            ))}
          </Callout>
        ) : null}
        <div className="flex flex-wrap gap-2">
          <Button type="submit" busy={save.isPending}>
            {editing ? "Save changes" : "Create rule"}
          </Button>
          {editing ? (
            <Button variant="secondary" onClick={onCancel}>
              Cancel
            </Button>
          ) : null}
        </div>
      </form>
    </Card>
  );
}

function NotificationDrawer({ alertId, onClose }: { alertId: string; onClose: () => void }) {
  const notifications = useAlertNotifications(alertId);
  const closeRef = useRef<HTMLButtonElement>(null);
  useEffect(() => {
    closeRef.current?.focus();
    const onKey = (event: KeyboardEvent) => {
      if (event.key === "Escape") onClose();
    };
    window.addEventListener("keydown", onKey);
    return () => window.removeEventListener("keydown", onKey);
  }, [onClose]);

  return (
    <div className="fixed inset-0 z-40 flex justify-end bg-black/40" role="dialog" aria-modal="true" aria-labelledby="notifications-title" onClick={onClose}>
      <div className="h-full w-full max-w-md overflow-y-auto bg-[var(--bg-elevated)] p-5 shadow-xl" onClick={(event) => event.stopPropagation()}>
        <div className="flex items-start justify-between gap-3">
          <div>
            <h2 id="notifications-title" className="text-base font-semibold">
              Notification attempts
            </h2>
            <p className="text-xs text-[var(--text-muted)]">Alert {alertId.slice(0, 8)}</p>
          </div>
          <button ref={closeRef} type="button" onClick={onClose} className="rounded-lg border border-[var(--border-strong)] px-2 py-1 text-sm" aria-label="Close notifications">
            ×
          </button>
        </div>
        <div className="mt-4">
          <DataBoundary
            loading={notifications.isLoading}
            error={notifications.error}
            isEmpty={(notifications.data?.length ?? 0) === 0}
            skeleton={<SkeletonCard rows={3} />}
            empty={{ title: "No notification attempt", description: "Channels are only recorded when a rule asks for them." }}
            onRetry={() => void notifications.refetch()}
          >
            <ul className="divide-y divide-[var(--border)]">
              {(notifications.data ?? []).map((record) => (
                <li key={record.id} className="py-2.5">
                  <div className="flex items-center gap-2">
                    <Badge tone={record.status === "DELIVERED" || record.status === "SENT" ? "success" : record.status === "FAILED" ? "danger" : "neutral"}>{record.status}</Badge>
                    <span className="text-sm font-medium">{record.channel}</span>
                    <span className="ml-auto text-xs text-[var(--text-muted)]">{formatDate(record.createdAt)}</span>
                  </div>
                  {record.recipient ? <p className="text-xs text-[var(--text-muted)]">to {record.recipient}</p> : null}
                  {record.detail ? <p className="text-xs text-[var(--text-subtle)]">{record.detail}</p> : null}
                </li>
              ))}
            </ul>
          </DataBoundary>
        </div>
      </div>
    </div>
  );
}
