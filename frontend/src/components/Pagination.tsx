import { useId } from "react";

import { Button } from "./Button";

export interface PaginationProps {
  page: number;
  size: number;
  totalElements: number;
  totalPages: number;
  onPage: (page: number) => void;
  onSize?: (size: number) => void;
  sizeOptions?: number[];
  itemLabel?: string;
  /** Shown when the current page is empty (e.g. deep-link beyond the data). */
  minimal?: boolean;
}

export function Pagination({
  page, size, totalElements, totalPages, onPage, onSize, sizeOptions = [20, 50, 100], itemLabel = "items", minimal,
}: PaginationProps) {
  const sizeId = useId();
  const from = totalElements === 0 ? 0 : page * size + 1;
  const to = Math.min(totalElements, (page + 1) * size);
  const canPrev = page > 0;
  const canNext = page + 1 < totalPages;

  if (minimal) return null;

  return (
    <nav aria-label="Pagination" className="flex flex-wrap items-center justify-between gap-3 border-t border-[var(--border)] px-4 py-3 text-sm">
      <p className="tabular text-[var(--text-muted)]" aria-live="polite">
        {totalElements === 0 ? `0 ${itemLabel}` : `${from}–${to} of ${totalElements.toLocaleString("en-US")} ${itemLabel}`}
      </p>
      <div className="flex flex-wrap items-center gap-3">
        {onSize ? (
          <label htmlFor={sizeId} className="flex items-center gap-1.5 text-xs text-[var(--text-muted)]">
            Rows
            <select
              id={sizeId}
              value={size}
              onChange={(event) => onSize(Number(event.target.value))}
              className="rounded-md border border-[var(--border-strong)] bg-[var(--bg-elevated)] px-2 py-1 text-xs text-[var(--text)]"
            >
              {sizeOptions.map((option) => (
                <option key={option} value={option}>
                  {option}
                </option>
              ))}
            </select>
          </label>
        ) : null}
        <div className="flex items-center gap-1.5">
          <Button variant="secondary" size="sm" onClick={() => onPage(0)} disabled={!canPrev} aria-label="First page">
            «
          </Button>
          <Button variant="secondary" size="sm" onClick={() => onPage(page - 1)} disabled={!canPrev}>
            Previous
          </Button>
          <span className="tabular px-1 text-xs text-[var(--text-muted)]">
            Page {totalPages === 0 ? 0 : page + 1} / {Math.max(totalPages, 1)}
          </span>
          <Button variant="secondary" size="sm" onClick={() => onPage(page + 1)} disabled={!canNext}>
            Next
          </Button>
          <Button variant="secondary" size="sm" onClick={() => onPage(totalPages - 1)} disabled={!canNext} aria-label="Last page">
            »
          </Button>
        </div>
      </div>
    </nav>
  );
}
