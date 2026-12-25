import { useEffect, useState, type FormEvent, type ReactNode } from "react";
import { saveSession, session, signOut, type Session } from "./session";

export function Login({ children }: { children: ReactNode }) {
  const [account, setAccount] = useState(session);
  const [error, setError] = useState("");
  const [busy, setBusy] = useState(false);

  useEffect(() => {
    if (!account) return;
    const timer = window.setTimeout(signOut, Math.max(0, account.expiresAt - Date.now()));
    return () => window.clearTimeout(timer);
  }, [account]);

  async function submit(e: FormEvent<HTMLFormElement>) {
    e.preventDefault();
    const fields = new FormData(e.currentTarget);
    setBusy(true);
    setError("");
    try {
      const res = await fetch("/auth/api/auth/login", {
        method: "POST", headers: { "Content-Type": "application/json" },
        body: JSON.stringify(Object.fromEntries(fields)), signal: AbortSignal.timeout(12000),
      });
      if (res.status === 401) return setError("Check your username and password.");
      if (!res.ok) throw new Error();
      const data: Session = await res.json();
      saveSession(data);
      setAccount(data);
    } catch {
      setError("The sign-in service is unavailable. Please try again.");
    } finally { setBusy(false); }
  }

  if (account) return children;
  const field = "mt-2 block w-full rounded-lg border border-slate-300 bg-white p-3 text-base text-slate-950 focus:outline-teal-600";
  return <main className="grid min-h-dvh place-items-center bg-[#082f36] p-5">
    <div className="w-full max-w-md">
      <div className="mb-7 flex items-center gap-3 text-3xl font-bold tracking-tight text-white">
        <svg width="36" height="44" viewBox="0 0 36 44" aria-hidden="true">
          <path fill="#5eead4" d="M18 1C14 9 2 19 2 27a16 16 0 0 0 32 0C34 19 22 9 18 1Z"/>
          <path d="M8 27q5-4 10 0t10 0" stroke="#083740" fill="none" strokeWidth="3"/>
        </svg>AquaSmart
      </div>
      <form onSubmit={submit} className="space-y-5 rounded-2xl bg-white p-8 text-sm font-medium text-slate-800 shadow-xl">
        <h1 className="text-2xl font-semibold tracking-tight">Sign in</h1>
        <p className="text-slate-600">Access your measurements, forecasts and alerts.</p>
        <label className="block">Username<input className={field} required name="username" autoComplete="username" /></label>
        <label className="block">Password<input className={field} required name="password" type="password" autoComplete="current-password" /></label>
        {error && <p role="alert" className="text-red-700">{error}</p>}
        <button type="submit" disabled={busy} className="w-full cursor-pointer rounded-lg bg-teal-700 p-3 font-semibold text-white hover:bg-teal-800 disabled:opacity-60">{busy ? "Signing in…" : "Sign in"}</button>
      </form>
    </div>
  </main>;
}
