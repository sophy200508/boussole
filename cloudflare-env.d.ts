declare namespace Cloudflare {
  interface Env {
    DB?: D1Database;
    BUCKET?: R2Bucket;
  }
}

/** Hébergement visé, fixé à la compilation par vite.config.ts (variable BOUSSOLE_HOSTING). */
declare const __BOUSSOLE_HOSTING__: "sites" | "cloudflare";
