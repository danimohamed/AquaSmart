/** Page-level fallback while a lazily loaded route chunk is fetched. */
export function RouteFallback() {
  return (
    <div className="mx-auto w-full max-w-[1600px] px-4 py-10 sm:px-6" role="status" aria-live="polite" aria-label="Loading page">
      <span className="skeleton block h-6 w-56" />
      <span className="skeleton mt-3 block h-3.5 w-80 max-w-full" />
      <div className="mt-6 grid gap-3 sm:grid-cols-2 xl:grid-cols-4">
        {Array.from({ length: 4 }).map((_, index) => (
          <span key={index} className="skeleton block h-24 rounded-xl" />
        ))}
      </div>
    </div>
  );
}
