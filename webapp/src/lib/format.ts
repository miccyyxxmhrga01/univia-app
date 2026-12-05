export function timeAgo(ms?: number | null): string {
  if (!ms) return "";
  const s = Math.max(0, (Date.now() - ms) / 1000);
  if (s < 60) return "Just now";
  if (s < 3600) return `${Math.floor(s / 60)}m`;
  if (s < 86400) return `${Math.floor(s / 3600)}h`;
  if (s < 604800) return `${Math.floor(s / 86400)}d`;
  const d = new Date(ms);
  return d.toLocaleDateString(undefined, { month: "short", day: "numeric", year: d.getFullYear() === new Date().getFullYear() ? undefined : "numeric" });
}
export const dateLabel = (ms?: number | null) => (ms ? new Date(ms).toLocaleDateString(undefined, { month: "short", day: "numeric", year: "numeric" }) : "");
export const clock = (ms?: number | null) => (ms ? new Date(ms).toLocaleTimeString(undefined, { hour: "numeric", minute: "2-digit" }) : "");
export function initials(name: string) {
  return name.split(/\s+/).filter((w) => w && !["of", "and", "the", "&"].includes(w.toLowerCase())).slice(0, 2).map((w) => w.charAt(0).toUpperCase()).join("") || "U";
}
export function greeting() {
  const h = new Date().getHours();
  return h < 12 ? "Good morning" : h < 18 ? "Good afternoon" : "Good evening";
}
/** The organization colours the Android app uses for monograms (CoordinatorKit.ORG_COLORS). */
const COLORS = ["#4338CA", "#0E7490", "#7C3AED", "#B45309", "#BE185D", "#15803D", "#1D4ED8", "#9333EA", "#0F766E", "#C2410C", "#A21CAF", "#047857"];
export function colorFor(key: string) {
  let h = 0;
  for (let i = 0; i < key.length; i++) h = (h * 31 + key.charCodeAt(i)) | 0;
  return COLORS[(h & 0x7fffffff) % COLORS.length] ?? "#7C3AED";
}
/** The Android Student Home wording: Just now, 5 minutes ago, 3 hours ago, Yesterday, 5 days ago, then Nov 05, 2026. */
export function ago(ms?: number | null): string {
  if (!ms) return "";
  const diff = Date.now() - ms, minute = 60000, hour = 60 * minute, day = 24 * hour;
  if (diff < minute) return "Just now";
  if (diff < hour) { const m = Math.floor(diff / minute); return m === 1 ? "1 minute ago" : `${m} minutes ago`; }
  if (diff < day) { const h = Math.floor(diff / hour); return h === 1 ? "1 hour ago" : `${h} hours ago`; }
  if (diff < 7 * day) { const d = Math.floor(diff / day); return d === 1 ? "Yesterday" : `${d} days ago`; }
  const d = new Date(ms);
  return `${d.toLocaleDateString("en-US", { month: "short" })} ${String(d.getDate()).padStart(2, "0")}, ${d.getFullYear()}`;
}
export const text = (value: unknown) => (typeof value === "string" ? value.trim() : value == null ? "" : String(value));
