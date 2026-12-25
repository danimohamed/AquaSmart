import { useQuery } from "@tanstack/react-query";
import { Link } from "react-router-dom";
import { http } from "../api/client";

type Event = { predictionId: string; receivedAt: string };

export function ActivityPage() {
  const events = useQuery({
    queryKey: ["forecast-events"],
    queryFn: () => http.get<Event[]>("/activity/api/activity"),
    refetchInterval: 10000,
  });
  return <section className="mx-auto max-w-4xl">
    <h1 className="text-2xl font-semibold">Forecast activity</h1>
    <p className="my-4 text-sm text-[var(--text-muted)]">Last 50 events received from RabbitMQ · Times shown in your local time zone</p>
    {events.isPending && <p>Loading events…</p>}
    {events.isError && <p role="alert">Activity is unavailable. Check the activity service.</p>}
    {events.data?.length === 0 && <p>No events received yet. <Link to="/forecast" className="underline">Run a forecast</Link></p>}
    {events.data?.map(e => <Link key={e.predictionId} to={"/predictions/" + e.predictionId}
      className="mb-2 flex flex-wrap justify-between gap-3 rounded-xl border border-[var(--border)] bg-[var(--bg-elevated)] p-5 text-sm">
      <div><strong className="text-[var(--accent)]">Forecast completed</strong>
        <p className="mt-1 break-all font-mono text-xs">{e.predictionId}</p></div>
      <time dateTime={e.receivedAt}>{new Date(e.receivedAt).toLocaleString()} →</time>
    </Link>)}
  </section>;
}
