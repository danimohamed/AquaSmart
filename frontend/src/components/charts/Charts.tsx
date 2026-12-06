import {
  Area,
  AreaChart,
  CartesianGrid,
  Line,
  LineChart,
  ReferenceLine,
  ResponsiveContainer,
  Tooltip,
  XAxis,
  YAxis,
} from "recharts";

import { formatDate, formatDay, formatTime } from "../../lib/datetime";
import { formatExact, formatNumber } from "../../lib/format";
import { ChartFrame, useChartTheme } from "./chart-theme";

export interface SeriesPointLike {
  timestamp: string;
  value: number;
}

interface TooltipPayloadItem {
  value?: number | string;
  name?: string;
  color?: string;
  payload?: Record<string, unknown>;
}

interface ChartTooltipProps {
  active?: boolean;
  label?: string | number;
  payload?: TooltipPayloadItem[];
  unit?: string;
}

function ChartTooltip({ active, label, payload, unit }: ChartTooltipProps) {
  if (!active || !payload || payload.length === 0) return null;
  return (
    <div className="chart-tooltip">
      <p className="font-semibold">{formatDate(label as string)}</p>
      <ul className="mt-1 space-y-0.5">
        {payload.map((item, index) => (
          <li key={index} className="flex items-center justify-between gap-3">
            <span className="flex items-center gap-1.5">
              <span aria-hidden="true" className="inline-block h-2 w-2 rounded-full" style={{ background: item.color }} />
              {item.name}
            </span>
            <span className="tabular font-medium">
              {formatNumber(Number(item.value))}
              {unit ? ` ${unit}` : ""}
            </span>
          </li>
        ))}
      </ul>
    </div>
  );
}

export interface ObservationsChartProps {
  title: string;
  caption: string;
  points: SeriesPointLike[];
  unit: string;
  height?: number;
  /** Draw a reference line (e.g. a rule threshold). */
  threshold?: { value: number; label: string } | null;
}

/** Area chart of observations over time (time axis, UTC). */
export function ObservationsChart({ title, caption, points, unit, height = 260, threshold }: ObservationsChartProps) {
  const theme = useChartTheme();
  const data = points.map((point) => ({ ...point, ts: point.timestamp }));
  return (
    <ChartFrame
      title={title}
      caption={caption}
      tableAlternative={
        <table>
          <caption>{title}</caption>
          <thead>
            <tr>
              <th scope="col">Timestamp (UTC)</th>
              <th scope="col">Value ({unit})</th>
            </tr>
          </thead>
          <tbody>
            {points.map((point) => (
              <tr key={`${point.timestamp}-${point.value}`}>
                <td>{formatDate(point.timestamp)}</td>
                <td>{formatExact(point.value)}</td>
              </tr>
            ))}
          </tbody>
        </table>
      }
    >
      <ResponsiveContainer width="100%" height={height}>
        <AreaChart data={data} margin={{ top: 8, right: 12, bottom: 4, left: 0 }}>
          <defs>
            <linearGradient id="observation-fill" x1="0" y1="0" x2="0" y2="1">
              <stop offset="0%" stopColor={theme.series1} stopOpacity={0.35} />
              <stop offset="100%" stopColor={theme.series1} stopOpacity={0.02} />
            </linearGradient>
          </defs>
          <CartesianGrid stroke={theme.grid} strokeDasharray="3 4" vertical={false} />
          <XAxis
            dataKey="ts"
            tickFormatter={(value: string) => formatDay(value)}
            stroke={theme.axis}
            tick={{ fontSize: 11, fill: theme.axis }}
            minTickGap={42}
          />
          <YAxis
            stroke={theme.axis}
            tick={{ fontSize: 11, fill: theme.axis }}
            width={64}
            tickFormatter={(value: number) => formatNumber(value)}
            label={{ value: unit, angle: -90, position: "insideLeft", fill: theme.axis, fontSize: 11 }}
          />
          <Tooltip content={<ChartTooltip unit={unit} />} labelFormatter={(value) => formatTime(value as string)} />
          {threshold ? (
            <ReferenceLine
              y={threshold.value}
              stroke={theme.series2}
              strokeDasharray="4 4"
              label={{ value: threshold.label, fill: theme.axis, fontSize: 11, position: "insideTopRight" }}
            />
          ) : null}
          <Area
            type="monotone"
            dataKey="value"
            name="Observed"
            stroke={theme.series1}
            strokeWidth={2}
            fill="url(#observation-fill)"
            dot={false}
            isAnimationActive={false}
          />
        </AreaChart>
      </ResponsiveContainer>
    </ChartFrame>
  );
}

export interface ComparisonPointLike {
  forecastAt: string;
  predicted: number | null;
  actual: number | null;
  error: number | null;
}

/** Predicted vs actual at the forecast instant. */
export function ActualVsPredictedChart({
  title, caption, points, unit, height = 260,
}: { title: string; caption: string; points: ComparisonPointLike[]; unit: string; height?: number }) {
  const theme = useChartTheme();
  const data = points.map((point) => ({ ...point, ts: point.forecastAt }));
  return (
    <ChartFrame
      title={title}
      caption={caption}
      tableAlternative={
        <table>
          <caption>{title}</caption>
          <thead>
            <tr>
              <th scope="col">Forecast instant (UTC)</th>
              <th scope="col">Predicted ({unit})</th>
              <th scope="col">Actual ({unit})</th>
            </tr>
          </thead>
          <tbody>
            {points.map((point) => (
              <tr key={point.forecastAt}>
                <td>{formatDate(point.forecastAt)}</td>
                <td>{point.predicted === null ? "missing" : formatExact(point.predicted)}</td>
                <td>{point.actual === null ? "missing" : formatExact(point.actual)}</td>
              </tr>
            ))}
          </tbody>
        </table>
      }
    >
      <ResponsiveContainer width="100%" height={height}>
        <LineChart data={data} margin={{ top: 8, right: 12, bottom: 4, left: 0 }}>
          <CartesianGrid stroke={theme.grid} strokeDasharray="3 4" vertical={false} />
          <XAxis dataKey="ts" tickFormatter={(value: string) => formatDay(value)} stroke={theme.axis} tick={{ fontSize: 11, fill: theme.axis }} minTickGap={32} />
          <YAxis
            stroke={theme.axis}
            tick={{ fontSize: 11, fill: theme.axis }}
            width={64}
            tickFormatter={(value: number) => formatNumber(value)}
            label={{ value: unit, angle: -90, position: "insideLeft", fill: theme.axis, fontSize: 11 }}
          />
          <Tooltip content={<ChartTooltip unit={unit} />} />
          <Line type="monotone" dataKey="actual" name="Actual" stroke={theme.actual} strokeWidth={2.5} dot={{ r: 3 }} connectNulls={false} isAnimationActive={false} />
          <Line type="monotone" dataKey="predicted" name="Predicted" stroke={theme.predicted} strokeWidth={2.5} strokeDasharray="6 4" dot={{ r: 3 }} connectNulls={false} isAnimationActive={false} />
        </LineChart>
      </ResponsiveContainer>
    </ChartFrame>
  );
}

/** Residual error per forecast instant (predicted − actual). */
export function ErrorChart({ points, unit, height = 180 }: { points: ComparisonPointLike[]; unit: string; height?: number }) {
  const theme = useChartTheme();
  const data = points.filter((point) => point.error !== null).map((point) => ({ ts: point.forecastAt, error: point.error }));
  return (
    <ChartFrame
      title="Residual error by forecast instant"
      caption={`Predicted minus actual, in ${unit} (UTC instants). Points without a measurement are omitted.`}
      tableAlternative={
        <table>
          <caption>Residual errors</caption>
          <tbody>
            {data.map((point) => (
              <tr key={point.ts}>
                <td>{formatDate(point.ts)}</td>
                <td>{formatExact(point.error)}</td>
              </tr>
            ))}
          </tbody>
        </table>
      }
    >
      <ResponsiveContainer width="100%" height={height}>
        <LineChart data={data} margin={{ top: 8, right: 12, bottom: 4, left: 0 }}>
          <CartesianGrid stroke={theme.grid} strokeDasharray="3 4" vertical={false} />
          <XAxis dataKey="ts" tickFormatter={(value: string) => formatDay(value)} stroke={theme.axis} tick={{ fontSize: 11, fill: theme.axis }} minTickGap={32} />
          <YAxis stroke={theme.axis} tick={{ fontSize: 11, fill: theme.axis }} width={64} tickFormatter={(value: number) => formatNumber(value)} />
          <Tooltip content={<ChartTooltip unit={unit} />} />
          <ReferenceLine y={0} stroke={theme.axis} />
          <Line type="linear" dataKey="error" name="Error" stroke={theme.errorPositive} strokeWidth={2} dot={{ r: 3 }} isAnimationActive={false} />
        </LineChart>
      </ResponsiveContainer>
    </ChartFrame>
  );
}

/** Tiny inline trend line for KPI cards (no axes, no interaction). */
export function Sparkline({ points, color, width = 160, height = 40 }: { points: SeriesPointLike[]; color: string; width?: number; height?: number }) {
  if (points.length < 2) return null;
  const gradientId = `spark-${color.replace("#", "")}`;
  return (
    <div role="img" aria-label={`Trend of the last ${points.length} observations`}>
      <ResponsiveContainer width={width} height={height}>
        <AreaChart data={points} margin={{ top: 2, right: 0, bottom: 0, left: 0 }}>
          <defs>
            <linearGradient id={gradientId} x1="0" y1="0" x2="0" y2="1">
              <stop offset="0%" stopColor={color} stopOpacity={0.35} />
              <stop offset="100%" stopColor={color} stopOpacity={0} />
            </linearGradient>
          </defs>
          <Area type="monotone" dataKey="value" stroke={color} strokeWidth={1.5} fill={`url(#${gradientId})`} dot={false} isAnimationActive={false} />
          <YAxis hide domain={["dataMin", "dataMax"]} />
          <XAxis hide dataKey="timestamp" />
        </AreaChart>
      </ResponsiveContainer>
    </div>
  );
}
