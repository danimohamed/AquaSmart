import type { ReactNode } from "react";

export interface PageHeaderProps {
  title: string;
  description?: ReactNode;
  actions?: ReactNode;
  /** Small line above the title (breadcrumb-like context). */
  eyebrow?: ReactNode;
  /**
   * Heading level of the visible title. Use `2` when a page renders its own
   * accessible <h1> (e.g. the dashboard keeps one <h1> for the whole page).
   */
  level?: 1 | 2;
}

/** Page-level heading pair. Exactly one <h1> is rendered per page. */
export function PageHeader({ title, description, actions, eyebrow, level = 1 }: PageHeaderProps) {
  const Heading = level === 1 ? "h1" : "h2";
  return (
    <header className="mb-5 flex flex-wrap items-end justify-between gap-3">
      <div className="min-w-0">
        {eyebrow ? <div className="mb-1 text-xs font-medium text-[var(--text-muted)]">{eyebrow}</div> : null}
        <Heading
          className={
            level === 1
              ? "text-xl font-semibold tracking-tight text-[var(--text)] sm:text-2xl"
              : "text-lg font-semibold tracking-tight text-[var(--text)] sm:text-xl"
          }
        >
          {title}
        </Heading>
        {description ? <p className="mt-1 max-w-3xl text-sm text-[var(--text-muted)]">{description}</p> : null}
      </div>
      {actions ? <div className="flex flex-wrap items-center gap-2">{actions}</div> : null}
    </header>
  );
}
