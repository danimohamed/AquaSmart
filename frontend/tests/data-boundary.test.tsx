import { render, screen } from "@testing-library/react";
import React from "react";
import { describe, expect, it, vi } from "vitest";

import { ApiClientError } from "../src/api/client";
import { DataBoundary } from "../src/components/DataBoundary";

function renderBoundary(props: Partial<React.ComponentProps<typeof DataBoundary>>) {
  return render(
    <DataBoundary
      loading={false}
      error={null}
      skeleton={<div>skeleton-content</div>}
      empty={{ title: "Nothing here", description: "Import some data first." }}
      {...props}
    >
      <p>real-content</p>
    </DataBoundary>,
  );
}

describe("DataBoundary", () => {
  it("shows the skeleton in a polite live region while loading", () => {
    renderBoundary({ loading: true });
    expect(screen.getByText("skeleton-content")).toBeInTheDocument();
    expect(screen.queryByText("real-content")).not.toBeInTheDocument();
    const status = screen.getByRole("status");
    expect(status).toHaveAttribute("aria-busy", "true");
    expect(status).toHaveAttribute("aria-label", "Loading data");
  });

  it("renders the content when the request succeeded", () => {
    renderBoundary({});
    expect(screen.getByText("real-content")).toBeInTheDocument();
  });

  it("renders the empty state instead of an empty table", () => {
    renderBoundary({ isEmpty: true });
    expect(screen.getByText("Nothing here")).toBeInTheDocument();
    expect(screen.getByText("Import some data first.")).toBeInTheDocument();
    expect(screen.queryByText("real-content")).not.toBeInTheDocument();
  });

  it("shows the API reason and a retry action on failure", async () => {
    const onRetry = vi.fn();
    const error = new ApiClientError({
      kind: "http",
      status: 400,
      code: "INVALID_QUERY",
      message: "page must be >= 0",
      url: "/measurement/api/series",
    });
    renderBoundary({ error, onRetry });
    const alert = screen.getByRole("alert");
    expect(alert).toHaveTextContent("Could not load this data");
    expect(alert).toHaveTextContent("page must be >= 0");
    expect(alert).toHaveTextContent("INVALID_QUERY");
    expect(alert).toHaveTextContent("HTTP 400");
    const retry = screen.getByRole("button", { name: "Retry" });
    retry.click();
    expect(onRetry).toHaveBeenCalledOnce();
  });

  it("explains a network outage instead of showing a raw TypeError", () => {
    renderBoundary({ error: new ApiClientError({ kind: "network", message: "Failed to fetch", url: "/x", code: "NETWORK" }) });
    expect(screen.getByRole("alert")).toHaveTextContent(/unreachable/);
  });

  it("never shows stale content when an error is present", () => {
    renderBoundary({ error: new Error("boom") });
    expect(screen.queryByText("real-content")).not.toBeInTheDocument();
    expect(screen.getByRole("alert")).toHaveTextContent("boom");
  });
});
