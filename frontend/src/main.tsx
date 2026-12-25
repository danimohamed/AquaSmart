import { QueryClient, QueryClientProvider } from "@tanstack/react-query";
import { StrictMode, useState } from "react";
import { createRoot } from "react-dom/client";
import { BrowserRouter } from "react-router-dom";

import { Login } from "./Login";
import { App } from "./App";
import { ThemeProvider } from "./theme/ThemeProvider";
import "./styles/index.css";

function Root({ children }: { children: React.ReactNode }) {
  const [client] = useState(
    () =>
      new QueryClient({
        defaultOptions: {
          queries: {
            retry: 1,
            refetchOnWindowFocus: false,
            staleTime: 15_000,
          },
        },
      }),
  );
  return <QueryClientProvider client={client}>{children}</QueryClientProvider>;
}

const container = document.getElementById("root");
if (!container) throw new Error("Root element #root is missing from index.html");

createRoot(container).render(
  <StrictMode>
    <ThemeProvider>
      <Root>
        <BrowserRouter>
          <Login><App /></Login>
        </BrowserRouter>
      </Root>
    </ThemeProvider>
  </StrictMode>,
);
