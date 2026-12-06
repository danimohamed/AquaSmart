import type { ReactNode } from "react";

import { ApiClientError } from "../api/client";
import { Button } from "./Button";
import { Callout } from "./Callout";

export interface EmptyStateProps {
  title: string;
  description?: ReactNode;
  icon?: ReactNode;
  action?: ReactNode;
}

/** A successful but empty response: explain what would populate it. */
export function EmptyState({ title, description, icon = "◇", action }: EmptyStateProps) {
  return (
    <div className="flex flex-col items-center justify-center gap-3 px-6 py-12 text-center">
      <span aria-hidden="true" className="inline-flex h-12 w-12 items-center justify-center rounded-full bg-[var(--bg-subtle)] text-2xl text-[var(--accent)]">
        {icon}
      </span>
      <p className="text-sm font-semibold text-[var(--text)]">{title}</p>
      {description ? <div className="max-w-md text-sm text-[var(--text-muted)]">{description}</div> : null}
      {action ? <div className="mt-1">{action}</div> : null}
    </div>
  );
}

export interface ErrorStateProps {
  error: unknown;
  onRetry?: () => void;
  title?: string;
}

/** Failed request: the reason from the API body, and a retry affordance. */
export function ErrorState({ error, onRetry, title = "Could not load this data" }: ErrorStateProps) {
  const apiError = error instanceof ApiClientError ? error : null;
  const message = apiError?.friendlyMessage ?? (error instanceof Error ? error.message : "Unexpected error");
  const technical = apiError?.code ?? null;
  const variant: "danger" | "warning" = apiError?.kind === "network" || apiError?.kind === "timeout" ? "warning" : "danger";
  return (
    <div className="px-5 py-6">
      <Callout tone={variant} role="alert" title={title}>
        <p>{message}</p>
        {technical ? (
          <p className="mt-1 font-mono text-xs opacity-80">
            {technical}
            {apiError?.status ? ` · HTTP ${apiError.status}` : ""}
          </p>
        ) : null}
        {onRetry ? (
          <div className="mt-3">
            <Button variant="secondary" size="sm" onClick={onRetry}>
              Retry
            </Button>
          </div>
        ) : null}
      </Callout>
    </div>
  );
}
