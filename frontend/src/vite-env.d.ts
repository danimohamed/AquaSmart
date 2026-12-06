/// <reference types="vite/client" />

interface ImportMetaEnv {
  /** HTTP Basic username for the Spring services (default `viewer`). */
  readonly VITE_API_USER?: string;
  /** HTTP Basic password for the Spring services (no default; never committed). */
  readonly VITE_API_PASSWORD?: string;
}

interface ImportMeta {
  readonly env: ImportMetaEnv;
}
