import type { ReactNode } from "react";

type Tag = "article" | "section" | "div" | "aside";

export interface CardProps {
  children: ReactNode;
  as?: Tag;
  className?: string;
  /** Adds an accessible heading level when `title` is given. */
  title?: ReactNode;
  description?: ReactNode;
  actions?: ReactNode;
  id?: string;
  "aria-label"?: string;
}

export function Card({ children, as: Tag = "section", className = "", title, description, actions, id, ...rest }: CardProps) {
  return (
    <Tag id={id} aria-label={rest["aria-label"]} className={`surface ${className}`}>
      {title || actions || description ? (
        <header className="flex flex-wrap items-start justify-between gap-3 border-b border-[var(--border)] px-5 py-4">
          <div className="min-w-0">
            {title ? <h2 className="text-sm font-semibold tracking-wide text-[var(--text)]">{title}</h2> : null}
            {description ? <p className="mt-0.5 text-xs text-[var(--text-muted)]">{description}</p> : null}
          </div>
          {actions ? <div className="flex shrink-0 items-center gap-2">{actions}</div> : null}
        </header>
      ) : null}
      {children}
    </Tag>
  );
}
