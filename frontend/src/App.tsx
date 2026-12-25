import { ActivityPage } from "./pages/ActivityPage";
import { Suspense, lazy } from "react";
import { Route, Routes } from "react-router-dom";

import { AppShell } from "./app/AppShell";
import { RouteFallback } from "./app/RouteFallback";

/**
 * Route-level code splitting: the overview ships in the entry chunk, the heavier
 * pages (charts, registry, alert editor) load on first visit.
 */
const DashboardPage = lazy(() => import("./pages/DashboardPage").then((module) => ({ default: module.DashboardPage })));
const SeriesPage = lazy(() => import("./pages/SeriesPage").then((module) => ({ default: module.SeriesPage })));
const SeriesDetailPage = lazy(() => import("./pages/SeriesDetailPage").then((module) => ({ default: module.SeriesDetailPage })));
const ImportPage = lazy(() => import("./pages/ImportPage").then((module) => ({ default: module.ImportPage })));
const ForecastPage = lazy(() => import("./pages/ForecastPage").then((module) => ({ default: module.ForecastPage })));
const PredictionsPage = lazy(() => import("./pages/PredictionsPage").then((module) => ({ default: module.PredictionsPage })));
const PredictionDetailPage = lazy(() => import("./pages/PredictionDetailPage").then((module) => ({ default: module.PredictionDetailPage })));
const ModelsPage = lazy(() => import("./pages/ModelsPage").then((module) => ({ default: module.ModelsPage })));
const AlertsPage = lazy(() => import("./pages/AlertsPage").then((module) => ({ default: module.AlertsPage })));
const HealthPage = lazy(() => import("./pages/HealthPage").then((module) => ({ default: module.HealthPage })));
const NotFoundPage = lazy(() => import("./pages/NotFoundPage").then((module) => ({ default: module.NotFoundPage })));

export function App() {
  return (
    <Suspense fallback={<RouteFallback />}>
      <Routes>
        <Route element={<AppShell />}>
          <Route path="activity" element={<ActivityPage />} />
          <Route index element={<DashboardPage />} />
          <Route path="series" element={<SeriesPage />} />
          <Route path="series/:id" element={<SeriesDetailPage />} />
          <Route path="import" element={<ImportPage />} />
          <Route path="forecast" element={<ForecastPage />} />
          <Route path="predictions" element={<PredictionsPage />} />
          <Route path="predictions/:id" element={<PredictionDetailPage />} />
          <Route path="models" element={<ModelsPage />} />
          <Route path="alerts" element={<AlertsPage />} />
          <Route path="health" element={<HealthPage />} />
          <Route path="*" element={<NotFoundPage />} />
        </Route>
      </Routes>
    </Suspense>
  );
}
