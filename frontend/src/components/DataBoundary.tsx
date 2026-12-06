import type { ReactNode } from "react";

import { EmptyState, ErrorState } from "./States";

export interface DataBoundaryProps {
  /** True while a query is loading without usable data yet. */
  loading: boolean;
  /** The error thrown by the query (any type). */
  error: unknown;
  /** True when the successful response has no items. */
  isEmpty?: boolean;
  /** Skeleton shown while loading (kept structural, not a spinner). */
  skeleton: ReactNode;
  empty?: { title: string; description?: ReactNode; action?: ReactNode };
  onRetry?: () => void;
  errorTitle?: string;
  children: ReactNode;
}

/**
 * The single rendering contract for asynchronous regions:
 * loading → skeleton, error → reason + retry, empty → explanation, else content.
 *
 * Screens that keep previous data while refetching pass `loading={false}` so a
 * background refresh never replaces visible content with a skeleton.
 */
export function DataBoundary({
  loading, error, isEmpty = false, skeleton, empty, onRetry, errorTitle, children,
}: DataBoundaryProps) {
  if (loading) {
    return <div role="status" aria-live="polite" aria-busy="true" aria-label="Loading data">{skeleton}</div>;
  }
  if (error) {
    return <ErrorState error={error} onRetry={onRetry} title={errorTitle} />;
  }
  if (isEmpty) {
    return (
      <EmptyState
        title={empty?.title ?? "Nothing to show yet"}
        description={empty?.description}
        action={empty?.action}
      />
    );
  }
  return <>{children}</>;
}
