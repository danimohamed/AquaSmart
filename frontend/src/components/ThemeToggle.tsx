import { useTheme } from "../theme/ThemeProvider";

/** Dark/light toggle. The label states the current theme in text (not colour only). */
export function ThemeToggle() {
  const { resolved, toggle } = useTheme();
  const next = resolved === "dark" ? "light" : "dark";
  return (
    <button
      type="button"
      onClick={toggle}
      aria-label={`Switch to ${next} theme`}
      title={`Switch to ${next} theme`}
      className="inline-flex h-9 items-center gap-2 rounded-lg border border-[var(--border-strong)] bg-[var(--bg-elevated)] px-2.5 text-xs font-medium text-[var(--text-muted)] hover:bg-[var(--bg-subtle)] hover:text-[var(--text)]"
    >
      <span aria-hidden="true" className="text-base leading-none">
        {resolved === "dark" ? "☾" : "☀"}
      </span>
      <span className="hidden sm:inline">{resolved === "dark" ? "Dark" : "Light"}</span>
    </button>
  );
}
