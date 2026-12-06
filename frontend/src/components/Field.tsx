import { useId, type ReactNode } from "react";

/**
 * Accessible form controls. Every control renders a visible <label>, optional
 * hint (aria-describedby) and inline error (role="alert"). Errors are shown in
 * text, never by colour alone.
 */

const CONTROL =
  "w-full rounded-lg border bg-[var(--bg-elevated)] px-3 py-2 text-sm text-[var(--text)] placeholder:text-[var(--text-subtle)] focus:border-[var(--accent)] disabled:cursor-not-allowed disabled:opacity-60";

function borderFor(invalid: boolean): string {
  return invalid ? "border-[var(--danger)]" : "border-[var(--border-strong)]";
}

interface FieldShellProps {
  id: string;
  label: ReactNode;
  hint?: ReactNode;
  error?: string | null;
  required?: boolean;
  optionalHint?: string;
  children: (ids: { id: string; "aria-describedby"?: string; "aria-invalid"?: boolean }) => ReactNode;
  className?: string;
}

export function FieldShell({ id, label, hint, error, required, optionalHint, children, className = "" }: FieldShellProps) {
  const hintId = hint ? `${id}-hint` : undefined;
  const errorId = error ? `${id}-error` : undefined;
  const describedBy = [hintId, errorId].filter(Boolean).join(" ") || undefined;
  return (
    <div className={`space-y-1.5 ${className}`}>
      <label htmlFor={id} className="block text-xs font-semibold tracking-wide text-[var(--text-muted)]">
        {label}
        {required ? <span className="ml-1 text-[var(--danger)]" aria-hidden="true">*</span> : null}
        {required ? <span className="sr-only"> (required)</span> : null}
        {optionalHint ? <span className="ml-1 font-normal subtle">({optionalHint})</span> : null}
      </label>
      {children({ id, "aria-describedby": describedBy, "aria-invalid": error ? true : undefined })}
      {hint ? (
        <p id={hintId} className="text-xs subtle">
          {hint}
        </p>
      ) : null}
      {error ? (
        <p id={errorId} role="alert" className="flex items-start gap-1 text-xs font-medium text-[var(--danger)]">
          <span aria-hidden="true">✕</span>
          {error}
        </p>
      ) : null}
    </div>
  );
}

export interface TextFieldProps {
  label: ReactNode;
  value: string;
  onChange: (value: string) => void;
  id?: string;
  hint?: ReactNode;
  error?: string | null;
  required?: boolean;
  optionalHint?: string;
  placeholder?: string;
  type?: "text" | "number" | "url" | "email" | "search" | "date" | "datetime-local";
  step?: string;
  min?: string;
  className?: string;
  inputClassName?: string;
  disabled?: boolean;
  maxLength?: number;
  name?: string;
}

export function TextField({
  label, value, onChange, id, hint, error, required, optionalHint, placeholder, type = "text",
  step, min, className, inputClassName, disabled, maxLength, name,
}: TextFieldProps) {
  const autoId = useId();
  const fieldId = id ?? autoId;
  return (
    <FieldShell id={fieldId} label={label} hint={hint} error={error} required={required} optionalHint={optionalHint} className={className}>
      {(ids) => (
        <input
          {...ids}
          name={name}
          type={type}
          step={step}
          min={min}
          maxLength={maxLength}
          value={value}
          disabled={disabled}
          placeholder={placeholder}
          onChange={(event) => onChange(event.target.value)}
          className={`${CONTROL} ${borderFor(Boolean(error))} ${inputClassName ?? ""}`}
        />
      )}
    </FieldShell>
  );
}

export interface SelectFieldProps {
  label: ReactNode;
  value: string;
  onChange: (value: string) => void;
  options: { value: string; label: string; disabled?: boolean }[];
  placeholder?: string;
  id?: string;
  hint?: ReactNode;
  error?: string | null;
  required?: boolean;
  optionalHint?: string;
  disabled?: boolean;
  className?: string;
  name?: string;
}

export function SelectField({
  label, value, onChange, options, placeholder, id, hint, error, required, optionalHint, disabled, className, name,
}: SelectFieldProps) {
  const autoId = useId();
  const fieldId = id ?? autoId;
  return (
    <FieldShell id={fieldId} label={label} hint={hint} error={error} required={required} optionalHint={optionalHint} className={className}>
      {(ids) => (
        <select
          {...ids}
          name={name}
          value={value}
          disabled={disabled}
          onChange={(event) => onChange(event.target.value)}
          className={`${CONTROL} ${borderFor(Boolean(error))} cursor-pointer`}
        >
          {placeholder ? (
            <option value="" disabled={required}>
              {placeholder}
            </option>
          ) : null}
          {options.map((option) => (
            <option key={option.value} value={option.value} disabled={option.disabled}>
              {option.label}
            </option>
          ))}
        </select>
      )}
    </FieldShell>
  );
}

export interface ToggleFieldProps {
  label: ReactNode;
  checked: boolean;
  onChange: (checked: boolean) => void;
  hint?: ReactNode;
  id?: string;
  disabled?: boolean;
}

export function ToggleField({ label, checked, onChange, hint, id, disabled }: ToggleFieldProps) {
  const autoId = useId();
  const fieldId = id ?? autoId;
  const hintId = hint ? `${fieldId}-hint` : undefined;
  return (
    <div className="flex items-start gap-3">
      <input
        id={fieldId}
        type="checkbox"
        checked={checked}
        disabled={disabled}
        aria-describedby={hintId}
        onChange={(event) => onChange(event.target.checked)}
        className="mt-0.5 h-4 w-4 cursor-pointer rounded border-[var(--border-strong)] accent-[var(--accent)]"
      />
      <div className="min-w-0">
        <label htmlFor={fieldId} className="cursor-pointer text-sm font-medium text-[var(--text)]">
          {label}
        </label>
        {hint ? (
          <p id={hintId} className="text-xs subtle">
            {hint}
          </p>
        ) : null}
      </div>
    </div>
  );
}

export interface RadioCardsProps {
  legend: ReactNode;
  value: string;
  onChange: (value: string) => void;
  options: { value: string; title: string; description?: string; disabled?: boolean; badge?: string }[];
  columns?: 2 | 3;
  error?: string | null;
}

/** Segmented choice rendered as radio cards (window size, model, input source). */
export function RadioCards({ legend, value, onChange, options, columns = 3, error }: RadioCardsProps) {
  const name = useId();
  return (
    <fieldset className="min-w-0">
      <legend className="mb-2 block text-xs font-semibold tracking-wide text-[var(--text-muted)]">{legend}</legend>
      <div className={`grid gap-2 ${columns === 2 ? "grid-cols-2" : "grid-cols-1 sm:grid-cols-3"}`}>
        {options.map((option) => {
          const selected = option.value === value;
          return (
            <label
              key={option.value}
              className={`flex cursor-pointer flex-col gap-0.5 rounded-xl border px-3 py-2.5 text-left transition-colors ${
                selected
                  ? "border-[var(--accent)] bg-[var(--accent-soft)] text-[var(--accent-soft-text)] ring-1 ring-[var(--accent)]"
                  : "border-[var(--border-strong)] bg-[var(--bg-elevated)] hover:bg-[var(--bg-subtle)]"
              } ${option.disabled ? "cursor-not-allowed opacity-60" : ""}`}
            >
              <span className="flex items-center gap-2 text-sm font-semibold">
                <input
                  type="radio"
                  className="h-4 w-4 accent-[var(--accent)]"
                  name={name}
                  value={option.value}
                  checked={selected}
                  disabled={option.disabled}
                  onChange={() => onChange(option.value)}
                />
                {option.title}
              </span>
              {option.description ? <span className="pl-6 text-xs leading-snug opacity-90">{option.description}</span> : null}
              {option.badge ? <span className="pl-6 text-[11px] font-medium uppercase tracking-wide opacity-80">{option.badge}</span> : null}
            </label>
          );
        })}
      </div>
      {error ? (
        <p role="alert" className="mt-1.5 text-xs font-medium text-[var(--danger)]">
          {error}
        </p>
      ) : null}
    </fieldset>
  );
}
