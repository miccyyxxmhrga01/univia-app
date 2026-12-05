import { defineConfig } from "vite";
import react from "@vitejs/plugin-react";

// The web app is served from /app on the download site (web/), next to the Android download page.
export default defineConfig({
  base: "/app/",
  plugins: [react()],
  build: { outDir: "../web/app", emptyOutDir: true, sourcemap: false },
});
