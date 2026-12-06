import { QueryClient, QueryClientProvider } from "@tanstack/react-query";
import { render, type RenderOptions } from "@testing-library/react";
import React, { type ReactElement } from "react";
import { MemoryRouter } from "react-router-dom";

/**
 * Test helpers: render a component inside the providers the app uses.
 * Queries never retry and never reach the network (callers mock the API).
 */
export function createTestQueryClient(): QueryClient {
  return new QueryClient({
    defaultOptions: {
      queries: { retry: false, staleTime: Infinity, gcTime: Infinity },
      mutations: { retry: false },
    },
  });
}

export function renderWithProviders(
  ui: ReactElement,
  options: { route?: string; renderOptions?: Omit<RenderOptions, "wrapper"> } = {},
) {
  const client = createTestQueryClient();
  const wrapper = ({ children }: { children?: React.ReactNode }) => (
    <QueryClientProvider client={client}>
      <MemoryRouter initialEntries={[options.route ?? "/"]}>{children}</MemoryRouter>
    </QueryClientProvider>
  );
  return { client, ...render(ui, { wrapper, ...options.renderOptions }) };
}
