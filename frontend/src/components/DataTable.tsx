import type { ReactNode, TableHTMLAttributes, ThHTMLAttributes } from "react";

/** Semantic data table: caption (screen readers), scoped headers, horizontal scroll. */
export function DataTable({ caption, children, className = "", ...rest }: TableHTMLAttributes<HTMLTableElement> & { caption: string }) {
  return (
    <div className="w-full overflow-x-auto">
      <table className={`w-full border-collapse text-left text-sm ${className}`} {...rest}>
        <caption className="sr-only">{caption}</caption>
        {children}
      </table>
    </div>
  );
}

export function THead({ children }: { children: ReactNode }) {
  return <thead className="border-b border-[var(--border)] text-[11px] uppercase tracking-[0.06em] text-[var(--text-muted)]">{children}</thead>;
}

export function Th({ children, numeric, className = "", ...rest }: ThHTMLAttributes<HTMLTableCellElement> & { numeric?: boolean }) {
  return (
    <th scope="col" className={`px-3 py-2.5 font-semibold ${numeric ? "text-right" : "text-left"} ${className}`} {...rest}>
      {children}
    </th>
  );
}

export function TBody({ children }: { children: ReactNode }) {
  return <tbody className="divide-y divide-[var(--border)]">{children}</tbody>;
}

export interface TdProps {
  children?: ReactNode;
  numeric?: boolean;
  className?: string;
  title?: string;
}

export function Td({ children, numeric, className = "", title }: TdProps) {
  return (
    <td title={title} className={`px-3 py-2.5 align-middle ${numeric ? "tabular text-right whitespace-nowrap" : ""} ${className}`}>
      {children}
    </td>
  );
}
