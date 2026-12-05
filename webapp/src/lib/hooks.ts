import { useCallback, useEffect, useRef, useState } from "react";

const liveCache = new Map<string, unknown>();

export function clearLiveCache() {
  liveCache.clear();
}

/**
 * Delays showing a boolean UI flag (such as a loading skeleton) so fast or cached
 * transitions (<200ms) never flash a placeholder on screen.
 */
export function useDelayedFlag(active: boolean, delayMs = 200): boolean {
  const [shown, setShown] = useState(false);
  useEffect(() => {
    if (!active) { setShown(false); return; }
    const id = window.setTimeout(() => setShown(true), delayMs);
    return () => window.clearTimeout(id);
  }, [active, delayMs]);
  return shown;
}

/**
 * Loads data and refreshes it while the page is visible (the Android listeners poll every 3 seconds; pages here
 * pass their own interval). Optional [cacheKey] hydrates immediately from memory and revalidates quietly.
 */
export function useLive<T>(load: () => Promise<T>, deps: unknown[], intervalMs = 0, cacheKey?: string) {
  const cached = cacheKey && liveCache.has(cacheKey) ? (liveCache.get(cacheKey) as T) : null;
  const [data, setData] = useState<T | null>(cached);
  const [error, setError] = useState<string | null>(null);
  const [loading, setLoading] = useState(cached === null);
  const loader = useRef(load);
  loader.current = load;
  const run = useCallback(async (quiet: boolean) => {
    if (!quiet) setLoading(true);
    try {
      const next = await loader.current();
      if (cacheKey) liveCache.set(cacheKey, next);
      setData(next);
      setError(null);
    } catch (e) {
      setError(e instanceof Error ? e.message : "Something went wrong.");
    } finally {
      setLoading(false);
    }
  }, [cacheKey]);
  useEffect(() => {
    const initial = cacheKey && liveCache.has(cacheKey) ? (liveCache.get(cacheKey) as T) : null;
    setData(initial);
    void run(initial !== null);
    const wake = () => { if (document.visibilityState === "visible") void run(true); };
    document.addEventListener("visibilitychange", wake);
    const timer = intervalMs ? window.setInterval(wake, intervalMs) : 0;
    return () => { if (timer) window.clearInterval(timer); document.removeEventListener("visibilitychange", wake); };
    // eslint-disable-next-line react-hooks/exhaustive-deps
  }, deps);
  return { data, error, loading, reload: () => run(true) };
}

function safeDecode(segment: string) {
  try {
    return decodeURIComponent(segment);
  } catch {
    return segment;
  }
}

/** Hash routes (#/orgs/123): they work from the Home Screen icon without any server rewrites. */
function readRoute() {
  const clean = window.location.hash.replace(/^#\/?/, "").split("?")[0] || "home";
  return clean.split("/").filter(Boolean).map(safeDecode);
}
export function useRoute(): string[] {
  const [route, setRoute] = useState(readRoute);
  useEffect(() => {
    const change = () => { setRoute(readRoute()); window.scrollTo(0, 0); };
    window.addEventListener("hashchange", change);
    return () => window.removeEventListener("hashchange", change);
  }, []);
  return route;
}
export const go = (path: string) => { window.location.hash = `#/${path}`; };
