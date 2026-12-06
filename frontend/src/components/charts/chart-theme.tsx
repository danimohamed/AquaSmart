import { useMemo, type ReactNode } from "react";

import { useTheme } from "../../theme/ThemeProvider";

/**
 * Recharts styling hooks. Colours are read from CSS custom properties so the
 * charts follow the light/dark theme; every chart is wrapped in a figure with a
 * caption and a verbatim data table alternative (see `ChartFrame`).
 */
export function useChartTheme() {
  const { resolved } = useTheme();
  // The variables are resolved by the browser; recharts needs concrete strings,
  // so we map semantic tokens to hex values per theme.
  return useMemo(
    () =>
      resolved === "dark"
        ? {
            grid: "#163a3f",
            axis: "#86a3a1",
            series1: "#5ee0d2",
            series2: "#f08a3c",
            series3: "#9aa8f0",
            areaFill: "rgba(94, 224, 210, 0.18)",
            errorPositive: "#ff8a8a",
            errorNegative: "#9aa8f0",
            predicted: "#f08a3c",
            actual: "#5ee0d2",
            tooltipBg: "#082c31",
            tooltipBorder: "#2a6067",
          }
        : {
            grid: "#e2d9c9",
            axis: "#6b5843",
            series1: "#0c6a67",
            series2: "#b3591b",
            series3: "#4f5ea8",
            areaFill: "rgba(12, 106, 103, 0.14)",
            errorPositive: "#a31515",
            errorNegative: "#4f5ea8",
            predicted: "#b3591b",
            actual: "#0c6a67",
            tooltipBg: "#ffffff",
            tooltipBorder: "#d9cbb4",
          },
    [resolved],
  );
}

export interface ChartFrameProps {
  /** Chart title (also the accessible name). */
  title: string;
  /** Longer explanation, always visible: units and what is plotted. */
  caption: string;
  children: ReactNode;
  /** Data table (visually hidden) giving the same information without colour. */
  tableAlternative?: ReactNode;
  className?: string;
  actions?: ReactNode;
}

export function ChartFrame({ title, caption, children, tableAlternative, className = "", actions }: ChartFrameProps) {
  return (
    <figure className={`min-w-0 ${className}`}>
      <figcaption className="mb-2 flex flex-wrap items-start justify-between gap-2">
        <div>
          <p className="text-sm font-semibold text-[var(--text)]">{title}</p>
          <p className="text-xs text-[var(--text-muted)]">{caption}</p>
        </div>
        {actions}
      </figcaption>
      <div role="img" aria-label={`${title}. ${caption}`}>
        {children}
      </div>
      {tableAlternative ? <div className="sr-only">{tableAlternative}</div> : null}
    </figure>
  );
}
