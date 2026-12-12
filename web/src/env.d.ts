/// <reference types="vite/client" />

interface ImportMetaEnv {
  /**
   * The OAuth client id ("Web application") from the Google Cloud project the
   * Android app uses, set when the site is built. Without it the site cannot sync.
   */
  readonly VITE_GOOGLE_CLIENT_ID?: string;
}

interface ImportMeta {
  readonly env: ImportMetaEnv;
}
