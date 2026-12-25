import { defineConfig } from 'vite';
import react from '@vitejs/plugin-react';
import tailwindcss from '@tailwindcss/vite';

/*
 * The dashboard talks to the three Spring services through gateway prefixes.
 * Vite's dev server proxies them locally; nginx performs the same routing in
 * Docker (nginx/default.conf). No service URL is hard-coded in UI code.
 *
 * The proxy patterns end with `/api`: the SPA has routes named `/forecast`,
 * `/alert` and `/series`, so a bare-prefix rule would send the page itself to
 * the backend instead of serving index.html (deep links must survive a reload).
 * Unit tests use vitest.config.ts (Vite 8 no longer types a `test` field here).
 */
const serviceUrl = (name: string, fallback: string) => process.env[name] ?? fallback;

export default defineConfig({
  plugins: [react(), tailwindcss()],
  server: {
    host: '0.0.0.0',
    port: 5173,
    proxy: {
      '/auth/api': {
        target: serviceUrl('AUTH_SERVICE_URL', 'http://localhost:8084'),
        changeOrigin: true,
        rewrite: (path: string) => path.slice(5),
      },
      '/activity/api': {
        target: serviceUrl('ACTIVITY_SERVICE_URL', 'http://localhost:8085'),
        changeOrigin: true,
        rewrite: (path: string) => path.slice(9),
      },
      '/measurement/api': {
        target: serviceUrl('MEASUREMENT_SERVICE_URL', 'http://localhost:8081'),
        changeOrigin: true,
        rewrite: (path: string) => path.replace(/^\/measurement/, ''),
      },
      '/measurement/actuator': {
        target: serviceUrl('MEASUREMENT_SERVICE_URL', 'http://localhost:8081'),
        changeOrigin: true,
        rewrite: (path: string) => path.replace(/^\/measurement/, ''),
      },
      '/forecast/api': {
        target: serviceUrl('FORECAST_SERVICE_URL', 'http://localhost:8082'),
        changeOrigin: true,
        rewrite: (path: string) => path.replace(/^\/forecast/, ''),
      },
      '/forecast/actuator': {
        target: serviceUrl('FORECAST_SERVICE_URL', 'http://localhost:8082'),
        changeOrigin: true,
        rewrite: (path: string) => path.replace(/^\/forecast/, ''),
      },
      '/alert/api': {
        target: serviceUrl('ALERT_SERVICE_URL', 'http://localhost:8083'),
        changeOrigin: true,
        rewrite: (path: string) => path.replace(/^\/alert/, ''),
      },
      '/alert/actuator': {
        target: serviceUrl('ALERT_SERVICE_URL', 'http://localhost:8083'),
        changeOrigin: true,
        rewrite: (path: string) => path.replace(/^\/alert/, ''),
      },
    },
  },
});
