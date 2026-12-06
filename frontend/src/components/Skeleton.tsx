/** Layout-preserving loading placeholders (no spinners for page structure). */

export function Skeleton({ className = "", width }: { className?: string; width?: number | string }) {
  return <span aria-hidden="true" className={`skeleton block h-4 ${className}`} style={width ? { width } : undefined} />;
}

export function SkeletonText({ lines = 3, className = "" }: { lines?: number; className?: string }) {
  return (
    <div className={`space-y-2 ${className}`} aria-hidden="true">
      {Array.from({ length: lines }).map((_, index) => (
        <span key={index} className="skeleton block h-3.5" style={{ width: `${100 - index * 12}%` }} />
      ))}
    </div>
  );
}

export function SkeletonCard({ rows = 3 }: { rows?: number }) {
  return (
    <div className="surface space-y-3 p-5" aria-hidden="true">
      <span className="skeleton block h-4 w-1/3" />
      {Array.from({ length: rows }).map((_, index) => (
        <span key={index} className="skeleton block h-3" style={{ width: `${92 - index * 8}%` }} />
      ))}
    </div>
  );
}

export function SkeletonTiles({ count = 4 }: { count?: number }) {
  return (
    <div className="grid gap-3 sm:grid-cols-2 xl:grid-cols-4" aria-hidden="true">
      {Array.from({ length: count }).map((_, index) => (
        <div key={index} className="surface space-y-3 p-4">
          <span className="skeleton block h-2.5 w-1/2" />
          <span className="skeleton block h-7 w-2/3" />
          <span className="skeleton block h-2.5 w-3/4" />
        </div>
      ))}
    </div>
  );
}

export function SkeletonTable({ rows = 6, columns = 5 }: { rows?: number; columns?: number }) {
  return (
    <div className="surface overflow-hidden" aria-hidden="true">
      <div className="grid gap-4 border-b border-[var(--border)] px-4 py-3" style={{ gridTemplateColumns: `repeat(${columns}, 1fr)` }}>
        {Array.from({ length: columns }).map((_, index) => (
          <span key={index} className="skeleton block h-3" />
        ))}
      </div>
      {Array.from({ length: rows }).map((_, row) => (
        <div key={row} className="grid gap-4 border-b border-[var(--border)] px-4 py-3 last:border-0" style={{ gridTemplateColumns: `repeat(${columns}, 1fr)` }}>
          {Array.from({ length: columns }).map((_, col) => (
            <span key={col} className="skeleton block h-3" style={{ width: `${70 + ((row + col) % 3) * 10}%` }} />
          ))}
        </div>
      ))}
    </div>
  );
}

export function SkeletonChart({ height = 240 }: { height?: number }) {
  return <span className="skeleton block w-full" style={{ height }} aria-hidden="true" />;
}
