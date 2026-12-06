import { PageHeader } from "../components/PageHeader";
import { LinkButton } from "../components/Button";

export function NotFoundPage() {
  return (
    <div className="space-y-4">
      <PageHeader title="Page not found" description="The address does not match any dashboard page." />
      <div className="surface px-5 py-10 text-center">
        <p className="text-3xl font-semibold text-[var(--accent)]">404</p>
        <p className="mt-2 text-sm text-[var(--text-muted)]">
          Check the link, or start again from the operational overview.
        </p>
        <div className="mt-5 flex justify-center">
          <LinkButton to="/" variant="primary">
            Go to overview
          </LinkButton>
        </div>
      </div>
    </div>
  );
}
