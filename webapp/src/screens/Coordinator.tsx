import { useEffect, useMemo, useRef, useState, type FormEvent, type ReactNode } from "react";
import { useSession } from "../lib/session";
import { addDoc, commit, DbError, getDoc, orgAccess, orgWorkflow, query, serverTimestamp, updateDoc, type Doc } from "../lib/db";
import { openFile } from "../lib/files";
import { useLive, go } from "../lib/hooks";
import { greeting, text } from "../lib/format";
import { isCurrentRole, normalizedTerm, workspaceRoles, type WorkspaceRole } from "../lib/roles";
import { documentLabel, signers } from "../lib/signing";
import { AndroidIcon as I } from "../ui/androidIcons";
import { Face, Gem, toast } from "./StudentHome";
import { KChips, KGroup, KHeader, KPill, KRow, KSection, KState, KTile } from "./StudentTabs";
import { KNote } from "./StudentDetails";
import { DocumentBrowser } from "./DocumentBrowser";
import "../officer.css";
import "../coordinator.css";

/*
 * Exact copy of Android SuperAdminDashboardActivity + CoordinatorWorkspaceFragment + CoordinatorScreens +
 * CoordinatorModel + CoordinatorNavigation + CoordinatorRepository + CoordinatorChart + CoordinatorReviewUi +
 * RenewalReviewActivity + SuperAdminApplicationReviewFragment + ManageAdminsActivity + NotificationsFragment.
 * Route: #/coord[/orgs|/org/<id>|/requests[/application|renewal|activity|membership]|/requests/org/<id>|
 *   /requests/renewal/<id>|/membership/<id>|/officers|/documents|/messages|/reports|/access[/<orgId>]|
 *   /files/<orgId>/...|/notifications|/profile|/settings]
 */

type Glyph = (p: { className?: string }) => ReactNode;
type Tone = "violet" | "blue" | "orange" | "green" | "rose" | "slate";
type PillTone = "ok" | "warn" | "bad" | "muted" | "violet" | "outline";
type OrgStatus = "active" | "renewal" | "inactive" | "unknown";
type SourceKey =
  | "organizations"
  | "memberships"
  | "organizationRenewals"
  | "adminApplications"
  | "organizationDocuments"
  | "renewalRequirements"
  | "events";

type RichDoc = Doc & { person?: Record<string, any> };
type CoordData = {
  rows: Record<SourceKey, RichDoc[]>;
  ready: Set<SourceKey>;
  failed: Set<SourceKey>;
  previews: Record<string, { text: string; senderName: string; createdAt: number }>;
};

const SOURCES: SourceKey[] = [
  "organizations",
  "memberships",
  "organizationRenewals",
  "adminApplications",
  "organizationDocuments",
  "renewalRequirements",
  "events",
];
const RENEWAL_DEFAULTS = [
  "Student Organization Accreditation Form",
  "Accomplishment Report",
  "Copy of Constitutional and By Laws",
  "Updated List of Members",
  "Annual Work Plan of Activities",
  "Financial Statement",
];
const PENDING_STATUSES = new Set(["pending", "submitted", "for_review", "for review", "under_review", "for_validation"]);
const WORKFLOW_TYPES = new Set(["membership_application", "organization_application", "document_signature", "document_review", "document_review_result"]);
const DOCUMENT_TYPES = new Set(["document", "document_signature", "document_review", "document_review_result"]);
const DOCUMENT_PATH = /^(organizationDocuments|renewalRequirements)\/[^/]+$/;
const DONUT_COLORS = ["#2F8F6B", "#D97706", "#8B7FA0", "#BCB0CE"] as const;
const STATUS_LABELS: Record<OrgStatus, string> = {
  active: "Active",
  renewal: "For renewal",
  inactive: "Inactive",
  unknown: "Status unavailable",
};
const DAY = 86_400_000;

const statusOf = (d: Doc) => text(d.data.status).toLowerCase();
const isPendingStatus = (s: string) => PENDING_STATUSES.has(s.trim().toLowerCase());
const docDate = (d: Doc) => Number(d.data.submittedAt ?? d.data.createdAt ?? d.data.dateApplied ?? d.data.updatedAt ?? 0) || 0;
const entryName = (d: Doc) => text(d.data.orgName) || text(d.data.organizationName) || text(d.data.name) || "Organization";
const plural = (n: number, one: string, many = `${one}s`) => `${n} ${n === 1 ? one : many}`;
const joinMeta = (...parts: (string | null | undefined | false)[]) => parts.filter((p): p is string => typeof p === "string" && p.trim().length > 0).join("  ·  ");

function mediumDate(ms: number) {
  if (!ms || ms <= 0) return "";
  return new Date(ms).toLocaleDateString("en-US", { month: "short", day: "numeric", year: "numeric" });
}
function monthYear(ms: number) {
  if (!ms || ms <= 0) return "";
  return new Date(ms).toLocaleDateString("en-US", { month: "short", year: "numeric" });
}
function daysAgo(ms: number) {
  if (!ms || ms <= 0) return -1;
  return Math.max(0, Math.floor((Date.now() - ms) / DAY));
}
function agoLabel(ms: number) {
  const d = daysAgo(ms);
  return d < 0 ? "" : d === 0 ? "Today" : d === 1 ? "Yesterday" : `${d} days ago`;
}
function eyebrow(term: string) {
  const today = new Date().toLocaleDateString("en-US", { weekday: "long", month: "long", day: "numeric" });
  return term.trim() ? `${today} · AY\u00A0${term.trim().replace(/[-–]/g, "\u2011")}` : today;
}
function shortCode(name: string) {
  const words = name.trim().split(/\s+/).filter(Boolean);
  if (words.length === 0) return "ORG";
  return words.length === 1 ? words[0]!.slice(0, 3).toUpperCase() : words.slice(0, 3).map((w) => w.charAt(0).toUpperCase()).join("");
}
function matchesEntry(row: RichDoc, q: string, extraFields: string[] = []) {
  const words = q.trim().toLowerCase().split(/\s+/).filter(Boolean);
  if (words.length === 0) return true;
  const p = row.person ?? {};
  const fields = [
    entryName(row), text(row.data.organizationName), text(row.data.shortCode), text(row.data.fullName), text(p.fullName),
    text(row.data.studentName), text(row.data.fileName), text(row.data.requirementName), text(row.data.title), ...extraFields,
  ].map((s) => s.toLowerCase());
  return words.every((w) => fields.some((f) => f.includes(w)));
}
function orgStatusOf(org: Doc, pendingRenewalOrgIds: Set<string>): OrgStatus {
  const s = (text(org.data.renewalStatus) || statusOf(org)).toLowerCase();
  if (["inactive", "suspended", "disabled", "expired"].includes(s) || org.data.active === false) return "inactive";
  if (pendingRenewalOrgIds.has(org.id) || ["renewal_due", "for_renewal", "due", "pending"].includes(s) || text(org.data.category) === "renewal_due") return "renewal";
  if (["active", "approved", "renewed"].includes(s) || text(org.data.category) === "normal" || org.data.active === true) return "active";
  return "unknown";
}
function orgPill(status: OrgStatus): [string, PillTone] {
  if (status === "active") return ["Active", "ok"];
  if (status === "renewal") return ["For renewal", "warn"];
  if (status === "inactive") return ["Inactive", "muted"];
  return ["Status unavailable", "outline"];
}
function officerFilesOf(docs: Doc[]) {
  return docs.filter((f) => {
    const purpose = text(f.data.documentPurpose);
    if (purpose === "officer_list") return true;
    if (!purpose) return `${text(f.data.fileName)} ${text(f.data.requirementName)}`.toLowerCase().includes("officer");
    return false;
  });
}
function renewalDocsOf(renewal: Doc | null): { id: string; title: string; required: boolean }[] {
  const docs = renewal?.data.form?.schema?.documents;
  if (Array.isArray(docs) && docs.length > 0) {
    return docs.map((d: any, i: number) => ({ id: text(d.id) || String(i + 1), title: text(d.title) || `Requirement ${i + 1}`, required: d.required !== false }));
  }
  return RENEWAL_DEFAULTS.map((title, i) => ({ id: String(i + 1), title, required: true }));
}
function packetFilesFor(data: CoordData, renewal: Doc) {
  const orgId = text(renewal.data.organizationId);
  const yr = normalizedTerm(text(renewal.data.academicYear) || text(renewal.data.renewingAcademicYear));
  return data.rows.renewalRequirements
    .filter((f) => f.data.archived !== true && text(f.data.organizationId) === orgId && (!yr || normalizedTerm(text(f.data.academicYear)) === yr))
    .sort((a, b) => (Number(a.data.requirementNumber ?? Number.MAX_SAFE_INTEGER) || Number.MAX_SAFE_INTEGER) - (Number(b.data.requirementNumber ?? Number.MAX_SAFE_INTEGER) || Number.MAX_SAFE_INTEGER));
}
function submittedCountOf(files: Doc[]) {
  const nums = new Set<number>();
  for (const f of files) {
    if (!text(f.data.fileUrl)) continue;
    const n = Number(f.data.requirementNumber ?? 0);
    if (n >= 1 && n <= RENEWAL_DEFAULTS.length) nums.add(n);
  }
  return nums.size;
}
function packetProgressOf(data: CoordData, renewal: Doc): [number, number] {
  const files = packetFilesFor(data, renewal);
  const schema = renewal.data.form?.schema?.documents;
  const total = Math.max(1, renewalDocsOf(renewal).length);
  const done = Array.isArray(schema) && schema.length > 0 ? files.filter((f) => text(f.data.fileUrl)).length : submittedCountOf(files);
  return [Math.min(done, total), total];
}
function memberCountOf(data: CoordData, org: Doc) {
  const stored = Number(org.data.memberCount ?? 0) || 0;
  const approved = data.rows.memberships.filter((m) => text(m.data.organizationId) === org.id && statusOf(m) === "approved").length;
  return Math.max(stored, approved);
}
function monthlyCounts(rows: Doc[]) {
  const now = new Date();
  const baseYear = now.getFullYear(), baseMonth = now.getMonth();
  const nowMs = Date.now();
  return [5, 4, 3, 2, 1, 0].map((back) => {
    const start = new Date(baseYear, baseMonth - back, 1).getTime();
    const end = new Date(baseYear, baseMonth - back + 1, 1).getTime();
    return {
      label: new Date(start).toLocaleDateString("en-US", { month: "short" }),
      count: rows.filter((r) => { const t = docDate(r); return t > 0 && t <= nowMs && t >= start && t < end; }).length,
    };
  });
}
function buildCsv(data: CoordData, pendingRenewalOrgIds: Set<string>) {
  const quote = (value: string) => {
    const escaped = value.replace(/"/g, "\"\"");
    const safe = ["=", "+", "-", "@"].includes(escaped.trimStart().charAt(0)) || ["\t", "\r"].includes(escaped.charAt(0)) ? `'${escaped}` : escaped;
    return `"${safe}"`;
  };
  const header = "Organization,Code,Status,Members,Academic Year\r\n";
  const body = data.rows.organizations
    .slice()
    .sort((a, b) => entryName(a).localeCompare(entryName(b)))
    .map((org) => [
      entryName(org),
      text(org.data.shortCode),
      STATUS_LABELS[orgStatusOf(org, pendingRenewalOrgIds)],
      String(memberCountOf(data, org)),
      text(org.data.currentAcademicYear),
    ].map(quote).join(","))
    .join("\r\n");
  return header + body;
}
function parseAnswers(raw: unknown): { label: string; answer: string }[] {
  if (!Array.isArray(raw)) return [];
  return raw.filter((x) => x && typeof x === "object").map((x: any) => ({ label: text(x.label), answer: text(x.answer) || "No answer" }));
}
function parseSubmittedDocs(raw: unknown): { requirementId: string; title: string; fileName: string; url: string }[] {
  if (!Array.isArray(raw)) return [];
  return raw.filter((x) => x && typeof x === "object").map((x: any) => ({
    requirementId: text(x.requirementId), title: text(x.title) || text(x.requirementName) || "Attachment",
    fileName: text(x.fileName), url: text(x.url) || text(x.fileUrl),
  }));
}
function parseRequirements(raw: unknown): { id: string; title: string }[] {
  if (!Array.isArray(raw)) return [];
  return raw.filter((x) => x && typeof x === "object").map((x: any) => ({ id: text(x.id), title: text(x.title) || "Requirement" }));
}

// ---- Data Hooks (CoordinatorRepository + NotificationScope.Coordinator) ----------------------------------------

const studentCache = new Map<string, Record<string, any>>();

function useCoordinatorData(uid: string, loadPreviews: boolean) {
  const [data, setData] = useState<CoordData>({
    rows: { organizations: [], memberships: [], organizationRenewals: [], adminApplications: [], organizationDocuments: [], renewalRequirements: [], events: [] },
    ready: new Set(),
    failed: new Set(),
    previews: {},
  });
  const [tick, setTick] = useState(0);
  const previewsAt = useRef(0);

  useEffect(() => {
    let alive = true;
    const loadAll = async () => {
      const nextRows: Record<SourceKey, RichDoc[]> = {
        organizations: [], memberships: [], organizationRenewals: [], adminApplications: [], organizationDocuments: [], renewalRequirements: [], events: [],
      };
      const ready = new Set<SourceKey>();
      const failed = new Set<SourceKey>();
      await Promise.all(SOURCES.map(async (src) => {
        try {
          const docs = await query(src);
          nextRows[src] = docs;
          ready.add(src);
        } catch {
          failed.add(src);
        }
      }));
      if (!alive) return;
      const missingIds = [...new Set(nextRows.memberships
        .filter((m) => statusOf(m) === "approved" && text(m.data.role).toLowerCase() === "officer")
        .map((m) => text(m.data.studentId))
        .filter((id) => id && !studentCache.has(id)))];
      if (missingIds.length > 0) {
        await Promise.all(missingIds.map(async (id) => {
          try {
            const p = await getDoc(`users/${id}`);
            if (p) studentCache.set(id, p.data);
          } catch { /* ignore */ }
        }));
      }
      if (!alive) return;
      nextRows.memberships = nextRows.memberships.map((m) => {
        const sid = text(m.data.studentId);
        const person = sid ? studentCache.get(sid) : undefined;
        return person ? { ...m, person } : m;
      });
      setData((prev) => ({ ...prev, rows: nextRows, ready, failed }));
    };
    void loadAll();
    const timer = window.setInterval(() => { if (!document.hidden) void loadAll(); }, 20_000);
    return () => { alive = false; window.clearInterval(timer); };
  }, [uid, tick]);

  useEffect(() => {
    if (!loadPreviews || !data.ready.has("organizations")) return;
    if (Date.now() - previewsAt.current < 60_000) return;
    previewsAt.current = Date.now();
    const rooms = [...new Set([...data.rows.organizations.map((o) => o.id), "admins_all"])];
    let alive = true;
    void Promise.all(rooms.map(async (room) => {
      try {
        const latest = await query(`chats/${room}/messages`, { orderBy: "createdAt", desc: true, limit: 1 });
        const last = latest[0];
        if (!last || !alive) return null;
        return [room, { text: text(last.data.text), senderName: text(last.data.senderName), createdAt: Number(last.data.createdAt ?? 0) || 0 }] as const;
      } catch {
        return null;
      }
    })).then((res) => {
      if (!alive) return;
      const next: CoordData["previews"] = {};
      for (const item of res) if (item) next[item[0]] = item[1];
      setData((prev) => ({ ...prev, previews: { ...prev.previews, ...next } }));
    });
    return () => { alive = false; };
  }, [loadPreviews, data.ready, data.rows.organizations]);

  return { data, reload: () => { previewsAt.current = 0; setTick((t) => t + 1); } };
}

type LocalReads = { watermark: number; ids: string[] };
function readLocalCoordReads(uid: string): LocalReads {
  const key = `univia-coord-reads:${uid}`;
  try {
    const raw = JSON.parse(localStorage.getItem(key) || "null");
    if (raw && typeof raw === "object") return { watermark: Number(raw.watermark ?? 0) || 0, ids: Array.isArray(raw.ids) ? raw.ids : [] };
  } catch { /* ignore */ }
  const init = { watermark: Date.now(), ids: [] };
  try { localStorage.setItem(key, JSON.stringify(init)); } catch { /* ignore */ }
  return init;
}
function saveLocalCoordReads(uid: string, nextIds: string[]) {
  const key = `univia-coord-reads:${uid}`;
  const cur = readLocalCoordReads(uid);
  const merged = [...new Set([...cur.ids, ...nextIds])].slice(-800);
  try { localStorage.setItem(key, JSON.stringify({ watermark: cur.watermark, ids: merged })); } catch { /* ignore */ }
  return { watermark: cur.watermark, ids: merged };
}

function useCoordNotifications(uid: string) {
  return useLive(async () => {
    if (!uid) return [] as Doc[];
    const [wfDocs, postDocs, renDocs, dismissedDocs] = await Promise.all([
      query("notifications", { where: { recipientRole: "superadmin" } }),
      query("posts", { orderBy: "createdAt", desc: true, limit: 50 }).catch(() => [] as Doc[]),
      query("organizationRenewals", { where: { status: "pending" } }).catch(() => [] as Doc[]),
      query(`notificationDismissals/${uid}/items`).catch(() => [] as Doc[]),
    ]);
    const dismissed = new Set(dismissedDocs.map((d) => d.id));
    const reads = readLocalCoordReads(uid);
    const readSet = new Set(reads.ids);
    const items: Doc[] = [];
    for (const d of wfDocs) {
      if (!WORKFLOW_TYPES.has(text(d.data.type))) continue;
      const nid = `workflow_${d.id}`;
      if (dismissed.has(nid)) continue;
      items.push({
        id: nid,
        path: d.path,
        version: d.version,
        data: { ...d.data, read: d.data.read === true || readSet.has(nid) },
      });
    }
    for (const p of postDocs) {
      if (text(p.data.createdBy) === uid) continue;
      const nid = `post_${p.id}`;
      if (dismissed.has(nid)) continue;
      const org = text(p.data.organizationName) || "Organization";
      const preview = text(p.data.caption) || text(p.data.textContent) || (text(p.data.postType) === "photo" ? "Shared new photos." : "Published a new post.");
      const at = Number(p.data.createdAt ?? 0) || 0;
      items.push({
        id: nid,
        path: `local/${nid}`,
        version: 0,
        data: {
          title: `${org} posted`, message: preview, type: "post", organizationId: text(p.data.organizationId), organizationName: org,
          referenceId: p.id, postId: p.id, createdAt: at, read: readSet.has(nid) || (at > 0 && at <= reads.watermark),
        },
      });
    }
    for (const r of renDocs) {
      if (dismissed.has(r.id)) continue;
      const org = text(r.data.organizationName) || "Organization";
      const yr = text(r.data.academicYear);
      items.push({
        id: r.id,
        path: r.path,
        version: r.version,
        data: {
          title: "Renewal request",
          message: yr ? `${org} submitted a renewal request for ${yr}.` : `${org} submitted a renewal request.`,
          type: "renewal", organizationId: text(r.data.organizationId), organizationName: org, referenceId: r.id,
          createdAt: Number(r.data.submittedAt ?? r.data.createdAt ?? 0) || 0, read: readSet.has(r.id),
        },
      });
    }
    return items.sort((a, b) => (Number(b.data.createdAt ?? 0) || 0) - (Number(a.data.createdAt ?? 0) || 0) || a.id.localeCompare(b.id));
  }, [uid], 20_000);
}

// ---- Shared CoordinatorKit Chrome & Modals ----------------------------------------------------------------------

function CoordBell({ unread }: { unread: number }) {
  return (
    <button type="button" className="sh-bell" onClick={() => go("coord/notifications")}
      aria-label={unread ? `Notifications, ${unread} unread` : "Notifications"}>
      <Gem tone="violet" size={48}><I.bell /></Gem>
      {unread > 0 && <span className="sh-badge" aria-hidden="true">{unread > 99 ? "99+" : unread}</span>}
    </button>
  );
}

function MoreButton({ onClick }: { onClick: () => void }) {
  return <button type="button" className="k-icon-button" onClick={onClick} aria-label="More actions"><I.more /></button>;
}

function CoordinatorDock({ tab, requestBadge }: { tab: string; requestBadge: number }) {
  const items: [string, string, Glyph, number][] = [
    ["home", "Home", I.navHome, 0],
    ["orgs", "Orgs", I.navOrgs, 0],
    ["requests", "Requests", I.inbox, requestBadge],
    ["reports", "Reports", I.navReports, 0],
    ["profile", "Profile", I.navProfile, 0],
  ];
  return (
    <nav className="sh-dock" aria-label="Coordinator sections">
      {items.map(([key, label, Icon, badge]) => {
        const on = tab === key;
        const href = key === "home" ? "#/coord" : `#/coord/${key}`;
        return (
          <a key={key} href={href} className={on ? "sh-dock-item on" : "sh-dock-item"} aria-current={on ? "page" : undefined}>
            {on && <span className="sh-dock-orb" aria-hidden="true" />}
            <span className="coord-dock-icon">
              <Icon />
              {badge > 0 && <span className="coord-dock-badge" aria-hidden="true">{badge > 99 ? "99+" : badge}</span>}
            </span>
            <span>{label}</span>
          </a>
        );
      })}
    </nav>
  );
}

function MetricCard({ label, value, sub, icon: G, tone, onClick }: {
  label: string; value: string; sub: string; icon: Glyph; tone: Tone; onClick: () => void;
}) {
  return (
    <button type="button" className="coord-metric sh-surface" onClick={onClick}>
      <span className="coord-metric-top">
        <span>{label}</span>
        <KTile icon={G} tone={tone} size={32} />
      </span>
      <strong className="coord-metric-val">{value}</strong>
      <small className="coord-metric-sub">{sub}</small>
    </button>
  );
}

function ToolCard({ title, caption, icon: G, tone, onClick }: {
  title: string; caption: string; icon: Glyph; tone: Tone; onClick: () => void;
}) {
  return (
    <button type="button" className="coord-tool sh-glass" onClick={onClick}>
      <Gem tone={tone} size={46}><G /></Gem>
      <strong>{title}</strong>
      <small>{caption}</small>
    </button>
  );
}

function StepsCard({ items }: { items: { kind: "done" | "now" | "todo" | "bad" | "warn"; title: string; detail?: string }[] }) {
  const glyphs = { done: I.coCheck, now: I.clock, todo: I.dashed, bad: I.close, warn: I.pen } as const;
  return (
    <div className="sh-glass sh-card k-steps">
      {items.map((step, i) => {
        const G = glyphs[step.kind];
        return (
          <div className="k-step" key={i}>
            <span className={`k-step-icon ${step.kind}`} aria-hidden="true"><G /></span>
            <span className="k-step-copy"><strong>{step.title}</strong>{step.detail && <small>{step.detail}</small>}</span>
          </div>
        );
      })}
    </div>
  );
}

function Segmented({ labels, selected, onChoose, small }: { labels: string[]; selected: number; onChoose: (i: number) => void; small?: boolean }) {
  return (
    <div className={small ? "k-segmented small" : "k-segmented"} role="tablist">
      {labels.map((label, i) => (
        <button key={label} type="button" role="tab" aria-selected={i === selected}
          className={i === selected ? "k-seg-btn on" : "k-seg-btn"} onClick={() => onChoose(i)}>
          {label}
        </button>
      ))}
    </div>
  );
}

function InfoSheet({ title, body, primary, onClose }: { title: string; body: string; primary?: [string, () => void]; onClose: () => void }) {
  return (
    <div className="k-sheet-scrim" role="presentation" onClick={onClose}>
      <div className="k-sheet" role="dialog" aria-modal="true" aria-label={title} onClick={(e) => e.stopPropagation()}>
        <span className="k-sheet-handle" aria-hidden="true" />
        <h2>{title}</h2>
        <p>{body}</p>
        <div className="k-sheet-actions">
          <button type="button" className="k-button" onClick={onClose}>Close</button>
          {primary && <button type="button" className="k-button primary" onClick={() => { onClose(); primary[1](); }}>{primary[0]}</button>}
        </div>
      </div>
    </div>
  );
}

function MenuSheet({ title, items, onClose }: {
  title: string; items: { icon: Glyph; tone: Tone; label: string; onClick: () => void }[]; onClose: () => void;
}) {
  return (
    <div className="k-sheet-scrim" role="presentation" onClick={onClose}>
      <div className="k-sheet" role="dialog" aria-modal="true" aria-label={title} onClick={(e) => e.stopPropagation()}>
        <span className="k-sheet-handle" aria-hidden="true" />
        <h2>{title}</h2>
        <div className="k-menu-list">
          {items.map((item) => (
            <button key={item.label} type="button" className="k-menu-item" onClick={() => { onClose(); item.onClick(); }}>
              <KTile icon={item.icon} tone={item.tone} />
              <span>{item.label}</span>
            </button>
          ))}
        </div>
        <button type="button" className="k-button k-sheet-close-btn" onClick={onClose}>Close</button>
      </div>
    </div>
  );
}

function ReasonSheet({ title, body, label, hint, shared, confirmLabel, destructive, busy, onCancel, onConfirm }: {
  title: string; body: string; label: string; hint: string; shared: string; confirmLabel: string;
  destructive?: boolean; busy?: boolean; onCancel: () => void; onConfirm: (reason: string) => void;
}) {
  const [reason, setReason] = useState("");
  const [err, setErr] = useState(false);
  const submit = () => {
    const trimmed = reason.trim();
    if (!trimmed) { setErr(true); return; }
    onConfirm(trimmed);
  };
  return (
    <div className="k-sheet-scrim" role="presentation" onClick={() => { if (!busy) onCancel(); }}>
      <div className="k-sheet" role="dialog" aria-modal="true" aria-label={title} onClick={(e) => e.stopPropagation()}>
        <span className="k-sheet-handle" aria-hidden="true" />
        <h2>{title}</h2>
        {body && <p>{body}</p>}
        <label className="k-reason-label" htmlFor="coord-reason-input">{label} (required)</label>
        <textarea id="coord-reason-input" className="k-reason-field" maxLength={500} placeholder={hint}
          value={reason} onChange={(e) => { setReason(e.target.value); if (e.target.value.trim()) setErr(false); }} autoFocus />
        <div className="k-reason-foot"><span>{shared}</span><span>{reason.length}/500</span></div>
        {err && <p className="k-reason-err" role="alert"><I.alert />Add a reason before continuing.</p>}
        <div className="k-sheet-actions">
          <button type="button" className="k-button" disabled={busy} onClick={onCancel}>Cancel</button>
          <button type="button" className={`k-button ${destructive ? "danger-solid" : "primary"}`} disabled={busy} onClick={submit}>
            {busy ? "Saving…" : confirmLabel}
          </button>
        </div>
      </div>
    </div>
  );
}

function ConfirmDialog({ title, body, confirmLabel, destructive, busy, onCancel, onConfirm }: {
  title: string; body: string; confirmLabel: string; destructive?: boolean; busy?: boolean; onCancel: () => void; onConfirm: () => void;
}) {
  return (
    <div className="sh-dialog-scrim" role="presentation" onClick={() => { if (!busy) onCancel(); }}>
      <div className="sh-dialog" role="dialog" aria-modal="true" aria-label={title} onClick={(e) => e.stopPropagation()}>
        <h2>{title}</h2>
        <p>{body}</p>
        <div className="sh-dialog-actions">
          <button type="button" className="muted" disabled={busy} onClick={onCancel}>Cancel</button>
          <button type="button" style={destructive ? { color: "#AC3C4E" } : undefined} disabled={busy} onClick={onConfirm}>
            {busy ? "Saving…" : confirmLabel}
          </button>
        </div>
      </div>
    </div>
  );
}

function RoleSwitcherDialog({ roles, currentRoleKey, onClose }: { roles: WorkspaceRole[]; currentRoleKey: string; onClose: () => void }) {
  return (
    <div className="sh-dialog-scrim" role="presentation" onClick={onClose}>
      <div className="sh-dialog" role="dialog" aria-modal="true" aria-label="Switch view" onClick={(e) => e.stopPropagation()}>
        <h2>Switch view</h2>
        <div className="k-menu-list" style={{ marginTop: 8, marginBottom: 4 }}>
          {roles.map((r) => (
            <button key={r.key} type="button" className="k-menu-item"
              onClick={() => { onClose(); if (r.key !== currentRoleKey) go(r.path); }}>
              <span>{r.label}{r.key === currentRoleKey ? " (current)" : ""}</span>
            </button>
          ))}
        </div>
        <div className="sh-dialog-actions"><button type="button" onClick={onClose}>Close</button></div>
      </div>
    </div>
  );
}

// ---- Entry Point ------------------------------------------------------------------------------------------------

export function Coordinator({ route }: { route: string[] }) {
  const parts = route[0] === "coord" ? route.slice(1) : route[0] === "notifications" ? ["notifications"] : [];
  const [section = "", id = ""] = parts;
  // Delegate org file browser before hooks so Rules of Hooks stay intact.
  if (section === "files" && id) {
    return (
      <DocumentBrowser orgId={decodeURIComponent(id)} path={parts.slice(2).map(decodeURIComponent)}
        canAdd={false} canDelete staff basePath={`coord/files/${encodeURIComponent(id)}`}
        backFallback={`coord/org/${encodeURIComponent(id)}`} />
    );
  }
  return <CoordinatorWorkspace parts={parts} />;
}

// ---- Workspace Controller ---------------------------------------------------------------------------------------

function CoordinatorWorkspace({ parts }: { parts: string[] }) {
  const { uid, user, profile, access, memberships, orgs, signOut } = useSession();
  const [section = "", kind = "", id = ""] = parts;

  const pageKey = (() => {
    if (section === "orgs") return "organizations";
    if (section === "org" && kind) return "organization";
    if (section === "requests" && kind === "org" && id) return "application";
    if (section === "requests" && kind === "renewal" && id) return "renewal";
    if (section === "requests") return "requests";
    if (section === "membership" && kind) return "membership";
    if (section === "officers") return "officers";
    if (section === "documents") return "documents";
    if (section === "messages") return "messages";
    if (section === "reports") return "reports";
    if (section === "access") return "access";
    if (section === "notifications") return "notifications";
    if (section === "profile") return "profile";
    if (section === "settings") return "settings";
    return "home";
  })();

  const { data, reload } = useCoordinatorData(uid, pageKey === "messages");
  const notifFeed = useCoordNotifications(uid);
  const unreadNotifs = (notifFeed.data ?? []).filter((n) => n.data.read !== true).length;

  const [filter, setFilter] = useState(0);
  const [queryText, setQueryText] = useState("");
  const [oldestFirst, setOldestFirst] = useState(false);
  const [sheetInfo, setSheetInfo] = useState<{ title: string; body: string; primary?: [string, () => void] } | null>(null);
  const [orgMenuOpen, setOrgMenuOpen] = useState(false);
  const [switchOpen, setSwitchOpen] = useState(false);
  const [signOutOpen, setSignOutOpen] = useState(false);
  const [busy, setBusy] = useState(false);

  useEffect(() => {
    setQueryText("");
    setOldestFirst(false);
    setOrgMenuOpen(false);
    if (section === "requests") {
      setFilter(kind === "application" ? 1 : kind === "renewal" || kind === "renewals" ? 2 : kind === "activity" ? 3 : kind === "membership" || kind === "memberships" ? 4 : 0);
    } else {
      setFilter(0);
    }
  }, [pageKey, section, kind, id]);

  const roles = useMemo(() => workspaceRoles(access, memberships, orgs), [access, memberships, orgs]);
  const currentRoleKey = roles.find((r) => isCurrentRole(r, "coordinator"))?.key ?? "";
  const back = (fallback: string) => () => (history.length > 1 ? history.back() : go(fallback));

  const pendingRenewals = useMemo(() => data.rows.organizationRenewals.filter((r) => isPendingStatus(statusOf(r))), [data.rows.organizationRenewals]);
  const pendingRenewalOrgIds = useMemo(() => new Set(pendingRenewals.map((r) => text(r.data.organizationId))), [pendingRenewals]);
  const pendingApps = useMemo(() => data.rows.adminApplications.filter((a) => isPendingStatus(statusOf(a))), [data.rows.adminApplications]);
  const pendingMemberships = useMemo(() => data.rows.memberships.filter((m) => statusOf(m) === "pending" && text(m.data.approvalStage) === "coordinator"), [data.rows.memberships]);
  const activityRequests = useMemo(() => data.rows.events.filter((e) => isPendingStatus(statusOf(e))), [data.rows.events]);
  const officers = useMemo(() => data.rows.memberships.filter((m) => statusOf(m) === "approved" && text(m.data.role).toLowerCase() === "officer"), [data.rows.memberships]);
  const officerFiles = useMemo(() => officerFilesOf(data.rows.organizationDocuments), [data.rows.organizationDocuments]);

  const requestBadge = ["adminApplications", "organizationRenewals", "events", "memberships"].every((s) => data.ready.has(s as SourceKey) && !data.failed.has(s as SourceKey))
    ? pendingApps.length + pendingRenewals.length + activityRequests.length + pendingMemberships.length
    : 0;

  const findOrg = (orgId: string) => data.rows.organizations.find((o) => o.id === orgId) ?? null;
  const orgNameFor = (row: Doc) => {
    const oid = text(row.data.organizationId);
    const o = oid ? findOrg(oid) : null;
    return o ? entryName(o) : entryName(row);
  };
  const academicYear = useMemo(() => {
    const counts = new Map<string, number>();
    for (const o of data.rows.organizations) {
      const yr = text(o.data.currentAcademicYear);
      if (yr) counts.set(yr, (counts.get(yr) ?? 0) + 1);
    }
    let best = "", bestCount = 0;
    for (const [k, c] of counts) if (c > bestCount) { best = k; bestCount = c; }
    return best;
  }, [data.rows.organizations]);

  const requiredSources = useMemo((): SourceKey[] => {
    switch (pageKey) {
      case "organizations": return ["organizations", "memberships", "organizationRenewals"];
      case "organization":
        return ["organizations", "memberships", "organizationRenewals", ...(filter === 1 ? (["organizationDocuments", "renewalRequirements"] as SourceKey[]) : filter === 3 ? (["events"] as SourceKey[]) : [])];
      case "home": return ["organizations", "organizationRenewals", "adminApplications", "memberships", "events", "organizationDocuments", "renewalRequirements"];
      case "requests": return ["adminApplications", "organizationRenewals", "events", "memberships", "renewalRequirements"];
      case "membership": return ["memberships", "organizations"];
      case "application": return ["adminApplications", "organizations"];
      case "renewal": return ["organizationRenewals", "organizations", "renewalRequirements"];
      case "officers": return ["organizationDocuments", "memberships"];
      case "documents": return ["organizationDocuments", "renewalRequirements"];
      case "messages": return ["organizations"];
      case "access": return ["organizations"];
      case "profile":
      case "settings":
      case "notifications":
        return [];
      default: return ["organizations", "organizationRenewals", "adminApplications", "memberships", "events"];
    }
  }, [pageKey, filter]);

  const dataFailed = requiredSources.some((s) => data.failed.has(s));
  const dataLoading = !dataFailed && requiredSources.some((s) => !data.ready.has(s));

  const isDecisionDetail = pageKey === "membership" || pageKey === "application" || pageKey === "renewal";
  const hideDock = isDecisionDetail || pageKey === "profile" || pageKey === "settings" || pageKey === "notifications" || pageKey === "access";
  const dockTab = pageKey === "home" ? "home"
    : pageKey === "organizations" || pageKey === "organization" || pageKey === "documents" ? "orgs"
    : pageKey === "requests" || pageKey === "officers" ? "requests"
    : pageKey === "reports" ? "reports"
    : pageKey === "messages" ? ""
    : "profile";

  // Header helper per page (CoordinatorWorkspaceFragment.header)
  const renderHeader = () => {
    if (pageKey === "home") {
      return (
        <div className="coord-brand">
          <img src="/assets/univia-logo.png" alt="" />
          <div className="coord-brand-copy">
            <h1>Univia</h1>
            <small>Coordinator workspace</small>
          </div>
          <CoordBell unread={unreadNotifs} />
        </div>
      );
    }
    if (pageKey === "organizations") return <KHeader title="Organizations" subtitle="Manage, review and monitor campus organizations." actions={<CoordBell unread={unreadNotifs} />} />;
    if (pageKey === "requests") return <KHeader title="Requests" subtitle="Review and act on organization, membership and activity requests." actions={<CoordBell unread={unreadNotifs} />} />;
    if (pageKey === "reports") return <KHeader title="Reports" subtitle="Monitor organizations, submissions and renewal status." actions={<CoordBell unread={unreadNotifs} />} />;
    if (pageKey === "organization") return <KHeader title="Organization" detail back={back("coord/orgs")} actions={<MoreButton onClick={() => setOrgMenuOpen(true)} />} />;
    if (pageKey === "membership") return <KHeader title="Membership decision" detail back={back("coord/requests")} />;
    if (pageKey === "application") return <KHeader title="Organization application" detail back={back("coord/requests")} />;
    if (pageKey === "renewal") return <KHeader title="Renewal review" detail back={back("coord/requests")} />;
    if (pageKey === "officers") return <KHeader title="Officer documents" detail subtitle="Review uploaded officer lists. An assigned position alone is not a submission." back={back("coord")} />;
    if (pageKey === "messages") return <KHeader title="Messages" detail subtitle="Communicate with organization managers and officers." back={back("coord")} />;
    if (pageKey === "documents") return <KHeader title="Documents" detail subtitle="Preview submissions, check signatures and export signed copies." back={back("coord")} />;
    if (pageKey === "access") return <KHeader title="President access" detail subtitle="Choose an organization, then assign an existing account. Student features stay available." back={back(kind ? `coord/org/${encodeURIComponent(kind)}` : "coord")} />;
    if (pageKey === "settings") return <KHeader title="Settings" detail back={back("coord/profile")} />;
    if (pageKey === "profile") {
      return (
        <KHeader title="Profile" actions={
          <button type="button" className="k-button k-edit" onClick={() => go("profile/edit")}><I.pen />Edit</button>
        } />
      );
    }
    return null;
  };

  // Search box helper
  const searchHint = pageKey === "organizations" ? "Search name or code"
    : pageKey === "requests" ? "Search organization or applicant"
    : pageKey === "messages" ? "Search conversations"
    : pageKey === "officers" ? "Search organization or file"
    : "Search file, organization or requirement";
  const hasSearch = ["organizations", "requests", "messages", "officers", "documents"].includes(pageKey);

  // Filter chips per page
  const filterChoices: [string, number | null][] | null = (() => {
    if (pageKey === "organizations") {
      const ready = data.ready.has("organizations") && data.ready.has("organizationRenewals");
      return [
        ["All", ready ? data.rows.organizations.length : null],
        ["Active", ready ? data.rows.organizations.filter((o) => orgStatusOf(o, pendingRenewalOrgIds) === "active").length : null],
        ["For renewal", ready ? data.rows.organizations.filter((o) => orgStatusOf(o, pendingRenewalOrgIds) === "renewal").length : null],
        ["Inactive", ready ? data.rows.organizations.filter((o) => orgStatusOf(o, pendingRenewalOrgIds) === "inactive").length : null],
      ];
    }
    if (pageKey === "requests") {
      const ready = ["adminApplications", "organizationRenewals", "events", "memberships"].every((s) => data.ready.has(s as SourceKey));
      return [
        ["All", ready ? requestBadge : null],
        ["Applications", ready ? pendingApps.length : null],
        ["Renewals", ready ? pendingRenewals.length : null],
        ["Activities", ready ? activityRequests.length : null],
        ["Memberships", ready ? pendingMemberships.length : null],
      ];
    }
    if (pageKey === "officers") {
      const ready = data.ready.has("organizationDocuments");
      return [
        ["For review", ready ? officerFiles.filter((f) => isPendingStatus(statusOf(f))).length : null],
        ["Approved", ready ? officerFiles.filter((f) => statusOf(f) === "approved").length : null],
        ["History", ready ? officerFiles.filter((f) => !isPendingStatus(statusOf(f)) && statusOf(f) !== "approved").length : null],
      ];
    }
    if (pageKey === "messages") {
      return [["All", null], ["Organizations", null], ["Managers", null]];
    }
    return null;
  })();

  return (
    <div className={`coord-shell${hideDock ? " no-dock" : ""}`}>
      <main className={`sh-page${isDecisionDetail ? " with-bar" : ""}`}>
        {renderHeader()}

        {hasSearch && !dataFailed && !dataLoading && (
          <div className="coord-search-wrap">
            <label className="k-search with-icon">
              <I.search />
              <input type="search" placeholder={searchHint} value={queryText} onChange={(e) => setQueryText(e.target.value)} aria-label={searchHint} />
              {queryText && (
                <button type="button" className="k-search-clear" aria-label="Clear search" onClick={() => setQueryText("")}>
                  <I.close />
                </button>
              )}
            </label>
          </div>
        )}

        {filterChoices && !dataFailed && !dataLoading && (
          <KChips items={filterChoices} selected={filter} onChoose={setFilter} />
        )}

        {pageKey === "notifications" ? (
          <CoordNotificationsView uid={uid} feed={notifFeed} />
        ) : dataFailed ? (
          <KState icon={I.wifiOff} title="Workspace data couldn't load"
            body="Check your connection, then try again. Totals stay hidden until the data loads, so nothing shows a false zero."
            action={["Try again", reload]} />
        ) : dataLoading ? (
          <p className="k-loading">Loading workspace…</p>
        ) : (
          <>
            {pageKey === "home" && (
              <CoordHomeView data={data} pendingApps={pendingApps} pendingRenewals={pendingRenewals}
                pendingMemberships={pendingMemberships} activityRequests={activityRequests}
                officerFiles={officerFiles} officers={officers} pendingRenewalOrgIds={pendingRenewalOrgIds}
                academicYear={academicYear} fullName={text(profile?.fullName)}
                onAndroidOnly={(title, body) => setSheetInfo({ title, body })} />
            )}

            {pageKey === "organizations" && (
              <CoordOrganizationsView data={data} pendingRenewalOrgIds={pendingRenewalOrgIds} filter={filter} query={queryText}
                onReset={() => { setFilter(0); setQueryText(""); }}
                onForms={() => setSheetInfo({ title: "Forms & requirements", body: "Configure registration, renewal and submission forms in the Android app." })} />
            )}

            {pageKey === "organization" && (
              <CoordOrgDetailView data={data} org={findOrg(decodeURIComponent(kind))} officers={officers}
                pendingRenewalOrgIds={pendingRenewalOrgIds} tab={filter} onTab={setFilter}
                onOpenStudent={(m) => setSheetInfo({
                  title: text(m.person?.fullName) || text(m.data.fullName) || text(m.data.studentName) || "Officer",
                  body: [
                    text(m.data.position) || "Assigned officer",
                    text(m.person?.studentId) || text(m.data.studentSchoolId),
                    text(m.person?.course) || text(m.data.course),
                    text(m.person?.email) || text(m.data.email),
                  ].filter(Boolean).join("\n") || "Assigned organization officer.",
                })}
                onOrgTools={(orgId) => setSheetInfo({
                  title: "Organization profile",
                  body: "Open the organization's President workspace to edit its profile details, posts, and members.",
                  primary: ["Open workspace", () => go(`manage/${encodeURIComponent(orgId)}`)],
                })} />
            )}

            {pageKey === "requests" && (
              <CoordRequestsView data={data} pendingApps={pendingApps} pendingRenewals={pendingRenewals}
                pendingMemberships={pendingMemberships} activityRequests={activityRequests}
                officerFiles={officerFiles} orgNameFor={orgNameFor} filter={filter} query={queryText}
                oldestFirst={oldestFirst} onToggleSort={() => setOldestFirst((v) => !v)}
                onReset={() => { setFilter(0); setQueryText(""); }} />
            )}

            {pageKey === "membership" && (
              <CoordMembershipView data={data} id={decodeURIComponent(kind)} busy={busy} setBusy={setBusy} reload={reload} />
            )}

            {pageKey === "application" && (
              <CoordApplicationView data={data} id={decodeURIComponent(id)} busy={busy} setBusy={setBusy} reload={reload} />
            )}

            {pageKey === "renewal" && (
              <CoordRenewalView uid={uid} data={data} id={decodeURIComponent(id)} busy={busy} setBusy={setBusy} reload={reload} />
            )}

            {pageKey === "officers" && (
              <CoordOfficersView officerFiles={officerFiles} officers={officers} findOrg={findOrg}
                filter={filter} query={queryText}
                onStudent={(m) => setSheetInfo({
                  title: text(m.person?.fullName) || text(m.data.fullName) || text(m.data.studentName) || "Officer",
                  body: [
                    text(m.data.position) || "Assigned officer",
                    text(m.person?.studentId) || text(m.data.studentSchoolId),
                    text(m.person?.course) || text(m.data.course),
                  ].filter(Boolean).join("\n") || "Assigned organization officer.",
                })} />
            )}

            {pageKey === "documents" && (
              <CoordDocumentsView uid={uid} data={data} filterOrgId={text(kind)} query={queryText} orgNameFor={orgNameFor} />
            )}

            {pageKey === "messages" && (
              <CoordMessagesView data={data} filter={filter} query={queryText} />
            )}

            {pageKey === "reports" && (
              <CoordReportsView data={data} pendingRenewalOrgIds={pendingRenewalOrgIds} filter={filter} onFilter={setFilter} />
            )}

            {pageKey === "access" && (
              <CoordAccessView organizations={data.rows.organizations} initialOrgId={decodeURIComponent(kind)} onReload={reload} />
            )}

            {pageKey === "profile" && (
              <CoordProfileView fullName={text(profile?.fullName) || "Coordinator"} photoUrl={text(profile?.profileImageUrl)}
                email={text(profile?.email) || user?.email || ""} roles={roles}
                onSwitch={() => setSwitchOpen(true)}
                onHelp={() => setSheetInfo({
                  title: "Help & about",
                  body: "Organization applications and renewals are reviewed in Requests. Use Documents to preview submissions and export signed PDF copies. Organization access is assigned by authorized administrators.",
                })}
                onSignOut={() => setSignOutOpen(true)} />
            )}

            {pageKey === "settings" && (
              <CoordSettingsView email={text(profile?.email) || user?.email || ""}
                onSecurity={() => setSheetInfo({
                  title: "Signature & security",
                  body: "Open a submitted PDF in Documents to review required signers, record your requested signature, or export a signed copy. Account signatures are authenticated application attestations. Review decisions are saved separately.",
                  primary: ["Open documents", () => go("coord/documents")],
                })} />
            )}
          </>
        )}
      </main>

      {!hideDock && <CoordinatorDock tab={dockTab} requestBadge={requestBadge} />}

      {orgMenuOpen && pageKey === "organization" && (
        <MenuSheet title={entryName(findOrg(decodeURIComponent(kind)) ?? { id: kind, path: "", version: 0, data: {} })}
          onClose={() => setOrgMenuOpen(false)} items={[
            { icon: I.shieldLine, tone: "violet", label: "Manage President access", onClick: () => go(`coord/access/${encodeURIComponent(kind)}`) },
            { icon: I.sliders, tone: "violet", label: "Organization profile", onClick: () => go(`manage/${encodeURIComponent(kind)}`) },
            { icon: I.message, tone: "violet", label: "Officers & management chat", onClick: () => go(`messages/${encodeURIComponent(`officers_${decodeURIComponent(kind)}`)}`) },
            { icon: I.folder, tone: "violet", label: "Organization folders", onClick: () => go(`coord/files/${encodeURIComponent(kind)}`) },
          ]} />
      )}

      {sheetInfo && <InfoSheet title={sheetInfo.title} body={sheetInfo.body} primary={sheetInfo.primary} onClose={() => setSheetInfo(null)} />}
      {switchOpen && <RoleSwitcherDialog roles={roles} currentRoleKey={currentRoleKey} onClose={() => setSwitchOpen(false)} />}
      {signOutOpen && (
        <ConfirmDialog title="Sign out of Univia?" body="You can sign back in at any time with your campus account." confirmLabel="Sign out" destructive
          onCancel={() => setSignOutOpen(false)} onConfirm={() => { setSignOutOpen(false); void signOut(); }} />
      )}
    </div>
  );
}

// ---- Home -------------------------------------------------------------------------------------------------------

function CoordHomeView({ data, pendingApps, pendingRenewals, pendingMemberships, activityRequests, officerFiles, officers, pendingRenewalOrgIds, academicYear, fullName, onAndroidOnly }: {
  data: CoordData; pendingApps: Doc[]; pendingRenewals: Doc[]; pendingMemberships: Doc[]; activityRequests: Doc[];
  officerFiles: Doc[]; officers: Doc[]; pendingRenewalOrgIds: Set<string>; academicYear: string; fullName: string;
  onAndroidOnly: (title: string, body: string) => void;
}) {
  const first = fullName.trim().split(/\s+/)[0] || "Coordinator";
  const pendingOfficerFiles = officerFiles.filter((f) => isPendingStatus(statusOf(f)));
  const queueDefs: { title: string; dates: number[]; icon: Glyph; tone: Tone; meta: string; onClick: () => void }[] = [
    { title: "Renewal packets", dates: pendingRenewals.map(docDate), icon: I.refresh, tone: "violet", meta: "", onClick: () => go("coord/requests/renewal") },
    { title: "Membership decisions", dates: pendingMemberships.map(docDate), icon: I.userCheck, tone: "green", meta: "Approved by Presidents, waiting for you", onClick: () => go("coord/requests/membership") },
    { title: "Officer lists", dates: pendingOfficerFiles.map(docDate), icon: I.idCard, tone: "blue", meta: "", onClick: () => go("coord/officers") },
    { title: "Organization applications", dates: pendingApps.map(docDate), icon: I.flag, tone: "orange", meta: "", onClick: () => go("coord/requests/application") },
    { title: "Activity proposals", dates: activityRequests.map(docDate), icon: I.calendar, tone: "rose", meta: "", onClick: () => go("coord/requests/activity") },
  ];
  const queues = queueDefs.filter((q) => q.dates.length > 0);

  const total = queues.reduce((s, q) => s + q.dates.length, 0);
  const allDates = queues.flatMap((q) => q.dates).filter((d) => d > 0);
  const oldest = allDates.length ? Math.min(...allDates) : 0;

  const orgs = data.rows.organizations;
  const activeCount = orgs.filter((o) => orgStatusOf(o, pendingRenewalOrgIds) === "active").length;
  const renewalCount = orgs.filter((o) => orgStatusOf(o, pendingRenewalOrgIds) === "renewal").length;
  const pending = [...pendingApps, ...pendingRenewals, ...activityRequests, ...pendingMemberships];
  const aged = pending.filter((r) => daysAgo(docDate(r)) >= 7).length;
  const complete = pendingRenewals.filter((r) => { const [up, all] = packetProgressOf(data, r); return up >= all; }).length;
  const officerOrgsCount = new Set(officers.map((o) => text(o.data.organizationId)).filter(Boolean)).size;

  return (<>
    <div className="sh-hero">
      <img className="sh-hero-soft" src="/assets/campus-entrance.jpg" alt="" />
      <img className="sh-hero-photo" src="/assets/campus-entrance.jpg" alt="" />
      <div className="sh-hero-copy">
        <p className="sh-hero-eyebrow">{eyebrow(academicYear)}</p>
        <h2>{greeting()}, {first}</h2>
        <p>
          {total === 0 ? "Nothing is waiting for you right now." : (
            <><strong>{plural(total, "item")}</strong>{total === 1 ? " needs your decision." : " need your decision."}
              {oldest > 0 ? ` The oldest has waited ${plural(daysAgo(oldest), "day")}.` : ""}</>
          )}
        </p>
      </div>
    </div>

    <KSection title="Needs your action" trailing={total > 0 ? <span className="k-count-badge">{total}</span> : undefined} />
    {queues.length === 0 ? (
      <KState icon={I.checkCircleLine} title="You're all caught up" body="New renewals, applications and officer lists will appear here." />
    ) : (
      <KGroup gap={20}>
        {queues.map((q) => {
          const dts = q.dates.filter((x) => x > 0);
          const waited = dts.length ? daysAgo(Math.min(...dts)) : -1;
          const waitText = waited < 0 ? "" : waited === 0 ? "Arrived today" : `Oldest waiting ${plural(waited, "day")}`;
          const metaNode = waited >= 7 ? <span className="k-warn-inline"><I.clock />{waitText}</span> : (q.meta || waitText);
          return <KRow key={q.title} lead={<KTile icon={q.icon} tone={q.tone} />} title={q.title} meta={metaNode}
            trail={<span className="k-count-badge">{q.dates.length}</span>} onClick={q.onClick} />;
        })}
      </KGroup>
    )}

    <KSection title="Overview" trailing={
      <button type="button" className="k-section-link" onClick={() => go("coord/reports")}>Reports<I.chevron /></button>
    } />
    <div className="coord-metrics">
      <MetricCard label="Organizations" value={String(orgs.length)} sub={`${activeCount} active · ${renewalCount} for renewal`}
        icon={I.building} tone="violet" onClick={() => go("coord/orgs")} />
      <MetricCard label="Pending requests" value={String(pending.length)} sub={aged > 0 ? `${aged} waiting 7+ days` : "None older than a week"}
        icon={I.inbox} tone="orange" onClick={() => go("coord/requests")} />
      <MetricCard label="Renewals in review" value={String(pendingRenewals.length)}
        sub={pendingRenewals.length === 0 ? "No packets waiting" : `${complete} complete · ${pendingRenewals.length - complete} incomplete`}
        icon={I.refresh} tone="blue" onClick={() => go("coord/requests/renewal")} />
      <MetricCard label="Active officers" value={String(officers.length)} sub={`Across ${plural(officerOrgsCount, "organization")}`}
        icon={I.users} tone="green" onClick={() => go("coord/officers")} />
    </div>

    <KSection title="Tools" />
    <div className="coord-tools">
      <ToolCard title="Forms & requirements" caption="Registration, renewal and submissions" icon={I.clipboard} tone="violet"
        onClick={() => onAndroidOnly("Forms & requirements", "Configure registration, renewal and submission forms in the Android app.")} />
      <ToolCard title="President access" caption="Assign or replace Presidents" icon={I.shieldLine} tone="blue" onClick={() => go("coord/access")} />
      <ToolCard title="Officer documents" caption="Review officer lists" icon={I.idCard} tone="green" onClick={() => go("coord/officers")} />
      <ToolCard title="Announcements" caption="Post to the campus feed" icon={I.megaphone} tone="orange" onClick={() => go("feed")} />
      <ToolCard title="Messages" caption="Managers and officers" icon={I.message} tone="violet" onClick={() => go("coord/messages")} />
      <ToolCard title="Documents" caption="Submitted files and signatures" icon={I.file} tone="blue" onClick={() => go("coord/documents")} />
    </div>
  </>);
}

// ---- Organizations ----------------------------------------------------------------------------------------------

function CoordOrganizationsView({ data, pendingRenewalOrgIds, filter, query, onReset, onForms }: {
  data: CoordData; pendingRenewalOrgIds: Set<string>; filter: number; query: string; onReset: () => void; onForms: () => void;
}) {
  const wanted: (OrgStatus | null)[] = [null, "active", "renewal", "inactive"];
  const target = wanted[filter] ?? null;
  const rows = data.rows.organizations
    .filter((o) => matchesEntry(o, query) && (target === null || orgStatusOf(o, pendingRenewalOrgIds) === target))
    .slice()
    .sort((a, b) => entryName(a).toLowerCase().localeCompare(entryName(b).toLowerCase()));

  return (<>
    {rows.length === 0 ? (
      <KState icon={I.search} title="No organizations match"
        body={query.trim() ? `Nothing matches “${query.trim()}” in this view.` : "There are no organizations in this view yet. Students request new organizations, and you approve them in Requests."}
        action={filter !== 0 || query.trim() ? ["Clear search and filter", onReset] : ["Open requests", () => go("coord/requests/application")]} />
    ) : (<>
      <p className="coord-list-count">{plural(rows.length, "organization")} · A to Z</p>
      <KGroup>
        {rows.map((org) => {
          const count = memberCountOf(data, org);
          const [pillText, pillTone] = orgPill(orgStatusOf(org, pendingRenewalOrgIds));
          const meta = [text(org.data.shortCode), plural(count, "member")].filter(Boolean).join("  ·  ");
          return <KRow key={org.id} lead={<Face name={entryName(org)} id={org.id} url={text(org.data.avatarUrl)} code={text(org.data.shortCode)} size={40} />}
            title={entryName(org)} meta={meta} trail={<KPill label={pillText} tone={pillTone} />}
            below={pillText.length > 12}
            onClick={() => go(`coord/org/${encodeURIComponent(org.id)}`)} />;
        })}
      </KGroup>
    </>)}
    <KGroup gap={0}>
      <KRow lead={<KTile icon={I.clipboard} tone="slate" />} title="Forms & requirements"
        meta="Configure registration, renewal and submission requirements." onClick={onForms} />
    </KGroup>
  </>);
}

function CoordOrgDetailView({ data, org, officers, pendingRenewalOrgIds, tab, onTab, onOpenStudent, onOrgTools }: {
  data: CoordData; org: Doc | null; officers: RichDoc[]; pendingRenewalOrgIds: Set<string>; tab: number; onTab: (i: number) => void;
  onOpenStudent: (m: RichDoc) => void; onOrgTools: (orgId: string) => void;
}) {
  if (!org) return <KState icon={I.info} title="This organization is unavailable" body="It may have been removed. Go back to the list." />;
  const orgOfficers = officers.filter((m) => text(m.data.organizationId) === org.id);
  const pres = orgOfficers.find((o) => text(o.data.position).toLowerCase() === "president");
  const head = pres ? (text(pres.person?.fullName) || text(pres.data.fullName) || text(pres.data.studentName)) : "";
  const [pillText, pillTone] = orgPill(orgStatusOf(org, pendingRenewalOrgIds));
  const lastRenewal = data.rows.organizationRenewals
    .filter((r) => text(r.data.organizationId) === org.id && statusOf(r) === "approved")
    .sort((a, b) => docDate(b) - docDate(a))[0];
  const registered = monthYear(Number(org.data.createdAt ?? 0) || 0) || "—";
  const renewed = monthYear(Number(lastRenewal?.data.approvedAt ?? docDate(lastRenewal ?? { id: "", path: "", version: 0, data: {} })) || 0) || "None";
  const subtitle = [text(org.data.shortCode), text(org.data.currentAcademicYear) ? `AY ${text(org.data.currentAcademicYear)}` : ""].filter(Boolean).join(" · ");
  const desc = text(org.data.description) || text(org.data.organizationDescription) || text(org.data.recruitmentInfo);
  const yr = text(org.data.currentAcademicYear);

  const renderOfficers = (rows: RichDoc[], gap: number) => rows.length === 0 ? (
    <KState icon={I.users} title="No assigned officers" body="Officers appear here after the President assigns them." />
  ) : (
    <KGroup gap={gap}>
      {rows.map((m) => {
        const name = text(m.person?.fullName) || text(m.data.fullName) || text(m.data.studentName) || "Officer";
        return <KRow key={m.id} lead={<Face name={name} id={text(m.data.studentId) || m.id} url={text(m.person?.profileImageUrl) || text(m.data.profileImageUrl)} size={40} />}
          title={name} meta={text(m.data.position) || "Assigned officer"} onClick={() => onOpenStudent(m)} />;
      })}
    </KGroup>
  );

  return (<>
    <div className="sh-glass sh-card" style={{ marginBottom: 14 }}>
      <div className="k-identity-row">
        <Face name={entryName(org)} id={org.id} url={text(org.data.avatarUrl)} code={text(org.data.shortCode)} size={56} />
        <span className="k-identity-body">
          <strong>{entryName(org)}</strong>
          {subtitle && <small>{subtitle}</small>}
        </span>
      </div>
      <div className="k-meta-flow">
        <KPill label={pillText} tone={pillTone} />
        {head ? <span className="k-meta-fact"><I.shieldLine />President: {head}</span>
          : text(org.data.adminUid) ? <span className="k-meta-fact"><I.shieldLine />President assigned</span>
          : <span className="k-warn-inline"><I.alert />No President assigned</span>}
      </div>
      <div className="k-facts-strip">
        <span><strong>{memberCountOf(data, org)}</strong><small>Members</small></span>
        <span><strong>{orgOfficers.length}</strong><small>Officers</small></span>
        <span><strong>{registered}</strong><small>Registered</small></span>
        <span><strong>{renewed}</strong><small>Last renewal</small></span>
      </div>
    </div>

    <Segmented labels={["Overview", "Documents", "Officers", "Activity"]} selected={tab} onChoose={onTab} />

    {tab === 0 && (<>
      {desc && <><KSection title="About" /><p className="k-prose">{desc}</p></>}
      <KSection title={yr ? `Officer council · AY ${yr}` : "Officer council"}
        trailing={orgOfficers.length > 3 ? <button type="button" className="k-section-link" onClick={() => onTab(2)}>See all {orgOfficers.length}<I.chevron /></button> : undefined} />
      {renderOfficers(orgOfficers.slice(0, 3), 20)}
      <KSection title="Management" />
      <KGroup gap={0}>
        <KRow lead={<KTile icon={I.shieldLine} tone="blue" />} title="Manage President access" meta="Assign, replace or remove this organization's President."
          onClick={() => go(`coord/access/${encodeURIComponent(org.id)}`)} />
        <KRow lead={<KTile icon={I.sliders} tone="violet" />} title="Organization profile" meta="Edit the name, logo and cover photo; view posts and members."
          onClick={() => onOrgTools(org.id)} />
        <KRow lead={<KTile icon={I.message} tone="green" />} title="Officers & management chat" meta="Open the current officers' group conversation."
          onClick={() => go(`messages/${encodeURIComponent(`officers_${org.id}`)}`)} />
      </KGroup>
    </>)}

    {tab === 1 && <CoordDocumentsView uid="" data={data} filterOrgId={org.id} query="" orgNameFor={(r) => entryName(r)} />}
    {tab === 2 && renderOfficers(orgOfficers, 0)}
    {tab === 3 && (() => {
      const events = data.rows.events.filter((e) => text(e.data.organizationId) === org.id);
      return events.length === 0 ? (
        <KState icon={I.calendar} title="No published activities yet" body="Activities this organization publishes will appear here." />
      ) : (
        <KGroup gap={0}>
          {events.map((e) => <KRow key={e.id} lead={<KTile icon={I.calendar} tone="rose" />} title={text(e.data.title) || "Activity"}
            meta={[text(e.data.date), text(e.data.time), text(e.data.location) || text(e.data.venue)].filter(Boolean).join(" · ")}
            onClick={() => go(`orgs/${encodeURIComponent(org.id)}/events`)} />)}
        </KGroup>
      );
    })()}
  </>);
}

// ---- Requests ---------------------------------------------------------------------------------------------------

function CoordRequestsView({ data, pendingApps, pendingRenewals, pendingMemberships, activityRequests, officerFiles, orgNameFor, filter, query, oldestFirst, onToggleSort, onReset }: {
  data: CoordData; pendingApps: Doc[]; pendingRenewals: Doc[]; pendingMemberships: Doc[]; activityRequests: Doc[];
  officerFiles: Doc[]; orgNameFor: (r: Doc) => string; filter: number; query: string; oldestFirst: boolean;
  onToggleSort: () => void; onReset: () => void;
}) {
  const rows: { row: Doc; title: string; icon: Glyph; tone: Tone; detail: string; extra: string; onClick: () => void }[] = [];
  if (filter === 0 || filter === 1) pendingApps.forEach((it) => {
    const by = text(it.data.fullName) || text(it.data.applicantName);
    rows.push({ row: it, title: entryName(it), icon: I.flag, tone: "orange", detail: "New organization application",
      extra: by ? `By ${by}` : "", onClick: () => go(`coord/requests/org/${encodeURIComponent(it.id)}`) });
  });
  if (filter === 0 || filter === 2) pendingRenewals.forEach((it) => {
    const [up, total] = packetProgressOf(data, it);
    const yr = text(it.data.academicYear);
    rows.push({ row: it, title: entryName(it), icon: I.refresh, tone: "violet",
      detail: ["Renewal", yr ? `AY ${yr}` : ""].filter(Boolean).join(" · "),
      extra: `${up}/${total} files`, onClick: () => go(`coord/requests/renewal/${encodeURIComponent(it.id)}`) });
  });
  if (filter === 0 || filter === 3) activityRequests.forEach((it) => {
    const orgId = text(it.data.organizationId);
    rows.push({ row: it, title: orgNameFor(it), icon: I.calendar, tone: "rose",
      detail: `Activity · ${text(it.data.title) || "Proposal"}`, extra: text(it.data.date),
      onClick: () => go(`orgs/${encodeURIComponent(orgId)}/events`) });
  });
  if (filter === 0 || filter === 4) pendingMemberships.forEach((it) => {
    rows.push({ row: it, title: text(it.data.fullName) || text(it.data.studentName) || "Student applicant", icon: I.userCheck, tone: "green",
      detail: `Membership · ${orgNameFor(it)}`, extra: "President approved",
      onClick: () => go(`coord/membership/${encodeURIComponent(it.id)}`) });
  });

  const shown = rows
    .filter((r) => matchesEntry(r.row, query, [r.title, r.detail]))
    .sort((a, b) => oldestFirst ? docDate(a.row) - docDate(b.row) : docDate(b.row) - docDate(a.row));
  const pendingOff = officerFiles.filter((f) => isPendingStatus(statusOf(f))).length;

  return (<>
    {shown.length === 0 ? (
      <KState icon={I.inbox}
        title={filter === 0 && !query.trim() ? "No requests are waiting for you" : "No requests match"}
        body={filter === 0 && !query.trim() ? "New applications, renewals and proposals will appear here." : "No requests match this filter or search."}
        action={filter === 0 && !query.trim() ? undefined : ["Show all requests", onReset]} />
    ) : (<>
      <div className="coord-tools-row">
        <span>{plural(shown.length, "request")}</span>
        <button type="button" className="k-button coord-sort-btn" onClick={onToggleSort}>
          <I.sort />{oldestFirst ? "Oldest first" : "Newest first"}
        </button>
      </div>
      <KGroup gap={20}>
        {shown.map((r) => {
          const d = daysAgo(docDate(r.row));
          const ageNode = d >= 7 ? <span className="k-warn-inline"><I.clock />Waiting {d} days</span> : agoLabel(docDate(r.row));
          return (
            <KRow key={`${r.row.path}:${r.title}`} lead={<KTile icon={r.icon} tone={r.tone} />} title={r.title}
              meta={<>{r.detail}<br />{ageNode}{ageNode && r.extra ? "  ·  " : ""}{r.extra}</>}
              onClick={r.onClick} />
          );
        })}
      </KGroup>
    </>)}
    <KSection title="Related queue" />
    <KGroup gap={0}>
      <KRow lead={<KTile icon={I.idCard} tone="blue" />} title="Officer documents"
        meta={pendingOff > 0 ? `${plural(pendingOff, "officer list")} waiting for review` : "No officer lists waiting"}
        trail={pendingOff > 0 ? <span className="k-count-badge">{pendingOff}</span> : undefined}
        onClick={() => go("coord/officers")} />
    </KGroup>
  </>);
}

// ---- Membership Decision ----------------------------------------------------------------------------------------

function CoordMembershipView({ data, id, busy, setBusy, reload }: {
  data: CoordData; id: string; busy: boolean; setBusy: (b: boolean) => void; reload: () => void;
}) {
  const [sheet, setSheet] = useState<"rejected" | "revision" | "approved" | null>(null);
  const m = data.rows.memberships.find((x) => x.id === id);
  if (!m) return <KState icon={I.info} title="This application is unavailable" body="It may have been withdrawn or already decided." />;

  const org = data.rows.organizations.find((o) => o.id === text(m.data.organizationId)) ?? null;
  const name = text(m.person?.fullName) || text(m.data.fullName) || text(m.data.studentName) || "Student applicant";
  const st = statusOf(m);
  const awaiting = text(m.data.approvalStage) === "coordinator" && st === "pending";
  const form = m.data.form;
  const formTitle = [text(form?.title) || "Membership Application", typeof form?.version === "number" ? `version ${Math.trunc(form.version)}` : ""].filter(Boolean).join(" · ");
  const code = text(org?.data.shortCode) || "This organization";
  const answers = parseAnswers(m.data.answerSummary);
  const files = parseSubmittedDocs(m.data.submittedDocuments);
  const required = form ? [] : parseRequirements(org?.data.recruitmentRequirements);
  const earlier = text(m.data.managerMessage) || text(m.data.rejectionReason);
  const googleFormUrl = text(form?.googleFormUrl);
  const canDecide = ["pending", "revision"].includes(st) && text(m.data.approvalStage) !== "president";
  const allowRevisions = form?.settings?.allowRevisions !== false;

  async function decide(decision: "approved" | "rejected" | "revision", remarks: string) {
    setBusy(true);
    try {
      await orgWorkflow({ command: "review_application", membershipId: id, decision, remarks });
      toast("Membership decision saved.");
      setSheet(null);
      reload();
      go("coord/requests/membership");
    } catch {
      toast("The decision wasn't saved. Check your connection and try again — your remarks are still here.");
    } finally {
      setBusy(false);
    }
  }

  return (<>
    <div className="sh-glass sh-card" style={{ marginBottom: 20 }}>
      <div className="k-identity-row">
        <Face name={name} id={text(m.data.studentId) || id} url={text(m.person?.profileImageUrl) || text(m.data.profileImageUrl)} size={48} />
        <span className="k-identity-body">
          <strong>{name}</strong>
          {(text(m.data.studentSchoolId) || text(m.data.course)) && <small>{[text(m.data.studentSchoolId), text(m.data.course)].filter(Boolean).join(" · ")}</small>}
        </span>
      </div>
      <div className="k-meta-flow" style={{ marginBottom: 0 }}>
        <KPill label={awaiting ? "Your decision" : (st.charAt(0).toUpperCase() + st.slice(1))} tone={awaiting ? "violet" : st === "approved" ? "ok" : st === "rejected" ? "bad" : "warn"} />
        <span className="k-meta-fact"><I.building />{org ? entryName(org) : entryName(m)}</span>
      </div>
    </div>

    <KSection title="Progress" />
    <StepsCard items={[
      { kind: "done", title: "Submitted", detail: [mediumDate(Number(m.data.dateApplied ?? docDate(m))), formTitle].filter(Boolean).join(" · ") },
      ...(text(m.data.approvalStage) === "coordinator" ? [{ kind: "done" as const, title: "Approved by the President" }] : []),
      { kind: "now", title: awaiting ? "Your decision" : "Decision", detail: awaiting ? `${code}'s membership form requires Coordinator approval after the President.` : `Status: ${st}` },
    ]} />

    {/^https:\/\//i.test(googleFormUrl) && (<>
      <KSection title="Google Form application" />
      <KNote>The applicant reports submitting the Google Form. Check their response and match their university email or Student ID before approving.</KNote>
      <KGroup gap={20}>
        <KRow lead={<KTile icon={I.external} tone="blue" />} title="Open application form" meta="The published form used for this request."
          onClick={() => window.open(googleFormUrl, "_blank", "noopener,noreferrer")} />
      </KGroup>
    </>)}

    {text(m.data.applicationNote) && <><KSection title="Applicant's note" /><p className="k-prose">{text(m.data.applicationNote)}</p></>}

    {answers.length > 0 && (<>
      <KSection title="Answers" trailing={typeof form?.version === "number" ? <span className="k-section-sub">Version {Math.trunc(form.version)}</span> : undefined} />
      <KGroup gap={20}>
        {answers.map((a, i) => (
          <div className="k-answer-row" key={i}><small>{a.label}</small><p>{a.answer}</p></div>
        ))}
      </KGroup>
    </>)}

    <KSection title="Attachments" />
    {files.length === 0 && required.length === 0 ? (
      <KState icon={I.paperclip} title="No attachments" body="No uploaded requirements are attached to this application." />
    ) : (
      <KGroup gap={20}>
        {required.length > 0 ? required.map((req) => {
          const f = files.find((x) => x.requirementId === req.id && x.url);
          return <KRow key={req.id} lead={<KTile icon={I.paperclip} tone="slate" />} title={req.title} meta={f?.fileName}
            trail={<KPill label={f ? "Uploaded" : "Missing"} tone={f ? "ok" : "bad"} />}
            onClick={f ? () => void openFile(f.url) : undefined} />;
        }) : files.map((f, i) => (
          <KRow key={i} lead={<KTile icon={I.paperclip} tone="slate" />} title={f.title} meta={f.fileName}
            onClick={f.url ? () => void openFile(f.url) : undefined} />
        ))}
      </KGroup>
    )}

    {earlier && <><KSection title="Earlier remarks" /><p className="k-prose">{earlier}</p></>}

    {canDecide && (
      <div className="coord-decision">
        <div className="coord-decision-row">
          <button type="button" className="k-button danger" disabled={busy} onClick={() => setSheet("rejected")}>Reject</button>
          {allowRevisions && <button type="button" className="k-button wide-btn" disabled={busy} onClick={() => setSheet("revision")}>Request revision</button>}
          <button type="button" className="k-button primary" disabled={busy} onClick={() => setSheet("approved")}><I.coCheck />Approve</button>
        </div>
      </div>
    )}

    {sheet === "rejected" && (
      <ReasonSheet title={`Reject ${name}?`} body="The applicant is notified with your reason." label="Reason for rejection"
        hint="Explain why this application is rejected" shared="Shared with the applicant." confirmLabel="Continue"
        destructive busy={busy} onCancel={() => setSheet(null)} onConfirm={(r) => void decide("rejected", r)} />
    )}
    {sheet === "revision" && (
      <ReasonSheet title="Request changes?" body={`${name} can resubmit the form with your requested changes and their earlier answers.`}
        label="Requested changes" hint="List what needs to change" shared="Shared with the applicant." confirmLabel="Continue"
        busy={busy} onCancel={() => setSheet(null)} onConfirm={(r) => void decide("revision", r)} />
    )}
    {sheet === "approved" && (
      <ConfirmDialog title="Approve membership?" body={`Approve ${name} as a member of ${org ? entryName(org) : "this organization"}? They will see an in-app notification.`}
        confirmLabel="Approve" busy={busy} onCancel={() => setSheet(null)} onConfirm={() => void decide("approved", "")} />
    )}
  </>);
}

// ---- Organization Application Review (SuperAdminApplicationReviewFragment) --------------------------------------

function CoordApplicationView({ data, id, busy, setBusy, reload }: {
  data: CoordData; id: string; busy: boolean; setBusy: (b: boolean) => void; reload: () => void;
}) {
  const [sheet, setSheet] = useState<"reject" | "approve" | null>(null);
  const app = data.rows.adminApplications.find((a) => a.id === id);
  if (!app) return <KState icon={I.info} title="This application is unavailable" body="It may have been removed. Go back to Requests." />;

  const orgName = text(app.data.organizationName) || "Unnamed Organization";
  const applicant = text(app.data.fullName) || text(app.data.applicantName) || "Unknown Applicant";
  const pending = isPendingStatus(statusOf(app));
  const form = app.data.form;
  const answers = parseAnswers(app.data.answerSummary);
  const submittedFiles = parseSubmittedDocs(app.data.submittedDocuments);
  const legacyFiles: { label: string; url: string }[] = Array.isArray(app.data.documents)
    ? app.data.documents.map((f: any) => ({ label: text(f?.label) || text(f?.key) || "Document", url: text(f?.url) })).filter((x: { url: string }) => x.url)
    : text(app.data.documentUrl) ? [{ label: "Submitted Document", url: text(app.data.documentUrl) }] : [];

  async function approve() {
    setBusy(true);
    const appPath = `adminApplications/${id}`, orgId = `org_${id}`, orgPath = `organizations/${orgId}`;
    try {
      const [freshApp, existingOrg] = await Promise.all([getDoc(appPath), getDoc(orgPath)]);
      if (!freshApp || text(freshApp.data.status) !== "pending") throw new Error("This application has already been processed.");
      const applicantUid = text(freshApp.data.uid);
      if (!applicantUid) throw new Error("Applicant user ID is missing.");
      if (existingOrg) throw new Error("An organization already exists for this application. Reload before reviewing.");
      const name = text(freshApp.data.organizationName);
      await commit([
        { op: "update", path: appPath, data: { status: "approved", organizationId: orgId, rejectionReason: "", updatedAt: serverTimestamp() } },
        { op: "set", path: orgPath, data: {
          organizationId: orgId, orgName: name, shortCode: shortCode(name), memberCount: 0,
          adviserName: text(freshApp.data.fullName), category: "normal", colorStart: "#7C3AED", colorEnd: "#7C3AED",
          recruitmentInfo: "", adminUid: "", applicationId: id, createdAt: serverTimestamp(), updatedAt: serverTimestamp(),
        } },
      ], [{ path: appPath, version: freshApp.version }, { path: orgPath, version: 0 }]);
      try {
        await orgAccess({ command: "assign", organizationId: orgId, userId: applicantUid, expectedCurrent: "" });
        toast("Organization approved. The applicant is now its President.");
      } catch (e) {
        toast(`Organization approved, but the President couldn't be assigned (${e instanceof Error ? e.message : "try again"}). Assign them in President access.`);
      }
      setSheet(null);
      reload();
      go("coord/requests/application");
    } catch (e) {
      toast(e instanceof Error ? e.message : "Unable to approve the application. Try again.");
    } finally {
      setBusy(false);
    }
  }

  async function reject(reason: string) {
    setBusy(true);
    const appPath = `adminApplications/${id}`;
    try {
      const fresh = await getDoc(appPath);
      if (!fresh || text(fresh.data.status) !== "pending") throw new Error("This application has already been processed.");
      await commit([{ op: "update", path: appPath, data: { status: "rejected", rejectionReason: reason, updatedAt: serverTimestamp() } }], [{ path: appPath, version: fresh.version }]);
      toast("Application rejected.");
      setSheet(null);
      reload();
      go("coord/requests/application");
    } catch (e) {
      toast(e instanceof Error ? e.message : "Unable to reject the application. Try again.");
    } finally {
      setBusy(false);
    }
  }

  return (<>
    <div className="sh-glass sh-card" style={{ marginBottom: 20 }}>
      <div className="k-identity-row">
        <KTile icon={I.flag} tone="orange" size={48} />
        <span className="k-identity-body">
          <strong>{orgName}</strong>
          <small>Requested by {applicant}{text(app.data.email) ? ` · ${text(app.data.email)}` : ""}</small>
        </span>
      </div>
      <div className="k-meta-flow" style={{ marginBottom: 0 }}>
        <KPill label={pending ? "Pending review" : statusOf(app).charAt(0).toUpperCase() + statusOf(app).slice(1)} tone={pending ? "violet" : statusOf(app) === "approved" ? "ok" : "bad"} />
        {docDate(app) > 0 && <span className="k-meta-fact"><I.calendar />{mediumDate(docDate(app))}</span>}
      </div>
    </div>

    {text(app.data.organizationDescription) && <><KSection title="About the organization" /><p className="k-prose">{text(app.data.organizationDescription)}</p></>}
    {text(app.data.rejectionReason) && statusOf(app) === "rejected" && <><KSection title="Rejection reason" /><p className="k-prose">{text(app.data.rejectionReason)}</p></>}

    {answers.length > 0 && (<>
      <KSection title={form?.title ? `${text(form.title)} · Version ${form.version ?? 1}` : "Answers"} />
      <KGroup gap={20}>
        {answers.map((a, i) => <div className="k-answer-row" key={i}><small>{a.label}</small><p>{a.answer}</p></div>)}
      </KGroup>
    </>)}

    <KSection title="Submitted documents" />
    {form?.schema?.documents && Array.isArray(form.schema.documents) ? (
      <KGroup gap={20}>
        {form.schema.documents.map((req: any) => {
          const f = submittedFiles.find((x) => x.requirementId === text(req.id));
          return <KRow key={text(req.id) || text(req.title)} lead={<KTile icon={I.file} tone={f ? "green" : "slate"} />}
            title={`${text(req.title)}${req.required === false ? " (optional)" : " (required)"}`}
            meta={f?.fileName || "Not attached"} trail={<KPill label={f ? "Uploaded" : "Missing"} tone={f ? "ok" : "bad"} />}
            onClick={f?.url ? () => void openFile(f.url) : undefined} />;
        })}
      </KGroup>
    ) : legacyFiles.length === 0 ? (
      <KState icon={I.file} title="No documents attached" body="No uploaded documents are attached to this application." />
    ) : (
      <KGroup gap={20}>
        {legacyFiles.map((f) => <KRow key={f.url} lead={<KTile icon={I.file} tone="blue" />} title={f.label} meta="Open document"
          onClick={() => void openFile(f.url)} />)}
      </KGroup>
    )}

    {pending && (
      <div className="coord-decision">
        <div className="coord-decision-row">
          <button type="button" className="k-button danger" disabled={busy} onClick={() => setSheet("reject")}>Reject</button>
          <button type="button" className="k-button primary" disabled={busy} onClick={() => setSheet("approve")}><I.coCheck />Approve</button>
        </div>
      </div>
    )}

    {sheet === "reject" && (
      <ReasonSheet title={`Reject ${orgName}?`} body="The applicant is notified with your reason." label="Reason for rejection"
        hint="Explain why this application is rejected" shared="Shared with the applicant." confirmLabel="Reject"
        destructive busy={busy} onCancel={() => setSheet(null)} onConfirm={(r) => void reject(r)} />
    )}
    {sheet === "approve" && (
      <ConfirmDialog title={`Approve ${orgName}?`} body={`This creates the organization and makes ${applicant} its President.`}
        confirmLabel="Approve" busy={busy} onCancel={() => setSheet(null)} onConfirm={() => void approve()} />
    )}
  </>);
}

// ---- Renewal Review (CoordinatorReviewUi + RenewalReviewActivity) -----------------------------------------------

function CoordRenewalView({ uid, data, id, busy, setBusy, reload }: {
  uid: string; data: CoordData; id: string; busy: boolean; setBusy: (b: boolean) => void; reload: () => void;
}) {
  const [sheet, setSheet] = useState<"rejected" | "revision" | "approved" | null>(null);
  const renewal = data.rows.organizationRenewals.find((r) => r.id === id);
  if (!renewal) return <KState icon={I.info} title="This renewal is unavailable" body="Renewal request not found." />;

  const orgId = text(renewal.data.organizationId);
  const org = data.rows.organizations.find((o) => o.id === orgId) ?? null;
  const orgName = text(renewal.data.organizationName) || (org ? entryName(org) : "Unknown Organization");
  const orgCode = text(renewal.data.organizationShortCode) || text(org?.data.shortCode) || "No organization code";
  const renewingYear = text(renewal.data.academicYear) || text(renewal.data.renewingAcademicYear);
  const st = statusOf(renewal) || "pending";
  const schema = renewal.data.form?.schema;
  const allowRevisions = schema?.settings?.allowRevisions !== false;
  const files = packetFilesFor(data, renewal);
  const [doneCount, totalCount] = packetProgressOf(data, renewal);

  const [pillText, pillTone]: [string, PillTone] = st === "pending" ? ["For review", "violet"]
    : st === "approved" ? ["Approved", "ok"]
    : st === "rejected" ? ["Rejected", "bad"]
    : st === "revision" ? ["Revision requested", "warn"]
    : [st.charAt(0).toUpperCase() + st.slice(1), "muted"];

  const sigFiles = files.filter((f) => signers(f.data).length > 0);
  const allSigners = sigFiles.flatMap((f) => signers(f.data));
  const signedTotal = allSigners.filter((s) => s.status === "signed").length;

  async function decideRevisionOrReject(next: "revision" | "rejected", reason: string) {
    setBusy(true);
    const path = `organizationRenewals/${id}`;
    try {
      const fresh = await getDoc(path);
      if (!fresh || !["pending", "revision"].includes(text(fresh.data.status).toLowerCase() || "pending")) {
        throw new Error("This renewal has already been reviewed.");
      }
      await commit([{
        op: "update", path,
        data: { status: next, rejectionReason: reason, reviewedBy: uid, reviewedAt: serverTimestamp(), ...(next === "rejected" ? { updatedAt: serverTimestamp() } : {}) },
      }], [{ path, version: fresh.version }]);
      if (next === "rejected") {
        void addDoc("notifications", {
          organizationId: orgId, organizationName: orgName, title: "Renewal Needs Attention",
          message: `Your renewal was not approved. Reason: ${reason}`, type: "renewal", recipientRole: "admin",
          read: false, createdAt: serverTimestamp(), referenceId: id,
        }).catch(() => undefined);
      }
      toast(next === "revision" ? "Revision requested." : "Renewal rejected.");
      setSheet(null);
      reload();
    } catch (e) {
      toast(e instanceof Error ? e.message : "Could not save the request. Your reason is kept; try again.");
    } finally {
      setBusy(false);
    }
  }

  async function approveRenewal() {
    setBusy(true);
    try {
      const [freshRenewal, freshOrg] = await Promise.all([getDoc(`organizationRenewals/${id}`), getDoc(`organizations/${orgId}`)]);
      if (!freshRenewal) throw new Error("Renewal request not found.");
      if ((text(freshRenewal.data.status) || "pending").toLowerCase() !== "pending") throw new Error("This renewal has already been reviewed.");
      if (!freshOrg) throw new Error("Organization not found.");
      const currentAcademicYear = text(freshOrg.data.currentAcademicYear) || text(freshOrg.data.academicYear);
      if (!currentAcademicYear) throw new Error("Current academic year is missing.");
      if (files.length === 0 && (!schema?.documents || schema.documents.some((d: any) => d.required !== false))) {
        throw new Error("No renewal requirements were found.");
      }
      const folderId = `${orgId}_${currentAcademicYear}`;
      const writes: Parameters<typeof commit>[0] = [
        {
          op: "update", path: `organizationRenewals/${id}`,
          data: { status: "approved", reviewedBy: uid, reviewedAt: serverTimestamp(), rejectionReason: "", documentFolderName: `Documents ${currentAcademicYear}`, updatedAt: serverTimestamp() },
        },
        {
          op: "update", path: `organizations/${orgId}`,
          data: { renewalStatus: "approved", category: "normal", documentsFolderName: `Documents ${currentAcademicYear}`, updatedAt: serverTimestamp() },
        },
        {
          op: "set", path: `organizationFolders/${folderId}`,
          data: { folderId, organizationId: orgId, organizationName: orgName, folderName: `Documents ${currentAcademicYear}`, academicYear: currentAcademicYear, type: "renewal", createdAt: serverTimestamp(), updatedAt: serverTimestamp() },
        },
        ...files.map((req) => {
          const reqId = text(req.data.requirementId) || req.id;
          const reqName = text(req.data.requirementName) || "Renewal Requirement";
          return {
            op: "set" as const,
            path: `organizationDocuments/${orgId}_${currentAcademicYear}_${reqId}`,
            data: {
              organizationId: orgId, organizationName: orgName, folderName: `Documents ${currentAcademicYear}`,
              fileName: reqName, fileSize: "Renewal Requirement", fileUrl: text(req.data.fileUrl),
              publicId: text(req.data.cloudinaryPublicId), uploadedBy: text(req.data.uploadedBy),
              status: "approved", source: "renewal", renewalId: id, requirementId: reqId, requirementName: reqName,
              academicYear: currentAcademicYear, createdAt: serverTimestamp(),
            },
          };
        }),
      ];
      await commit(writes, [{ path: `organizationRenewals/${id}`, version: freshRenewal.version }]);
      void addDoc("notifications", {
        organizationId: orgId, organizationName: orgName, title: "Renewal Approved",
        message: `Your organization renewal for AY ${renewingYear} has been approved.`, type: "renewal",
        recipientRole: "admin", read: false, createdAt: serverTimestamp(), referenceId: id,
      }).catch(() => undefined);
      toast("Renewal approved successfully.");
      setSheet(null);
      reload();
      go("coord/requests/renewal");
    } catch (e) {
      toast(e instanceof Error ? e.message : "Failed to approve renewal.");
    } finally {
      setBusy(false);
    }
  }

  return (<>
    <div className="sh-glass sh-card" style={{ marginBottom: 20 }}>
      <div className="k-identity-row">
        <KTile icon={I.refresh} tone="violet" size={48} />
        <span className="k-identity-body">
          <strong>{orgName}</strong>
          <small>{orgCode} · Renewing for AY {renewingYear || "—"}</small>
        </span>
      </div>
      <div style={{ marginBottom: 14 }}><KPill label={pillText} tone={pillTone} /></div>
      <div className="coord-renewal-head">
        <span>Requirements uploaded</span>
        <strong>{doneCount} of {totalCount}</strong>
      </div>
      <div className="k-segments" aria-label={`${doneCount} of ${totalCount} requirements uploaded`}>
        {Array.from({ length: totalCount }, (_, i) => <span key={i} className={i < doneCount ? "k-segment on" : "k-segment"} />)}
      </div>
      {doneCount < totalCount && (
        <div className="coord-missing-note">
          <KNote warn>{`${totalCount - doneCount} of ${totalCount} requirements are not uploaded yet. You can request a revision.`}</KNote>
        </div>
      )}
    </div>

    <KSection title="Submitted documents" />
    {files.length === 0 ? (
      <KState icon={I.file} title="No renewal files uploaded yet." body="Requirements uploaded by the organization for this academic year will appear here." />
    ) : (
      <KGroup gap={20}>
        {files.map((f) => {
          const uploaded = !!text(f.data.fileUrl);
          const reqTitle = text(f.data.requirementName) || `Requirement ${f.data.requirementNumber ?? ""}`.trim();
          return uploaded ? (
            <KRow key={f.id} lead={<KTile icon={I.coCheck} tone="green" />} title={reqTitle} meta="Submitted document"
              onClick={() => go(`doc/renewalRequirements/${encodeURIComponent(f.id)}`)} />
          ) : (
            <KRow key={f.id} lead={<KTile icon={I.dashed} tone="slate" />} title={reqTitle} meta="Not uploaded yet"
              trail={<KPill label="Missing" tone="warn" />} />
          );
        })}
      </KGroup>
    )}

    <KSection title="Organization signatures" trailing={allSigners.length > 0 ? <span className="k-section-sub">{signedTotal} of {allSigners.length} signed</span> : undefined} />
    {sigFiles.length === 0 ? (
      <p className="k-prose">No signature requests are attached. Open a submitted PDF to request or record signatures.</p>
    ) : (
      sigFiles.map((file) => {
        const signList = signers(file.data);
        const name = text(file.data.requirementName) || text(file.data.fileName) || "Document";
        return (
          <div className="sh-glass coord-sig-card" key={file.id}>
            <button type="button" className="coord-sig-head" onClick={() => go(`doc/renewalRequirements/${encodeURIComponent(file.id)}`)}>
              <span>{name}</span><I.chevron />
            </button>
            <div className="coord-sig-grid">
              {signList.map((s, i) => {
                const mine = s.kind === "coordinator";
                const signed = s.status === "signed";
                const cls = signed ? "signed" : mine ? "mine" : "wait";
                const Icon = signed ? I.checkCircleLine : mine ? I.pen : I.clock;
                return (
                  <div key={i} className={`coord-sig-chip ${cls}`}>
                    <Icon />
                    <span>
                      <strong>{s.position}{mine ? " (You)" : ""}</strong>
                      <small>{signed ? "Signed" : mine ? "Waiting for you" : "Not signed yet"}</small>
                    </span>
                  </div>
                );
              })}
            </div>
          </div>
        );
      })
    )}
    <p className="coord-fine">Signatures are drawn and can be added in any order. Your decision is saved separately from signatures.</p>

    {st === "pending" && (
      <div className="coord-decision">
        <div className="coord-decision-row">
          <button type="button" className="k-button danger" disabled={busy} onClick={() => setSheet("rejected")}>Reject</button>
          {allowRevisions && <button type="button" className="k-button wide-btn" disabled={busy} onClick={() => setSheet("revision")}>Request revision</button>}
          <button type="button" className="k-button primary" disabled={busy} onClick={() => setSheet("approved")}><I.coCheck />Approve</button>
        </div>
      </div>
    )}

    {sheet === "rejected" && (
      <ReasonSheet title="Reject this renewal?" body={`${orgName} is notified with your reason and stays For renewal.`}
        label="Reason for rejection" hint="Explain why this renewal is rejected" shared="Shared with the organization."
        confirmLabel="Reject renewal" destructive busy={busy} onCancel={() => setSheet(null)} onConfirm={(r) => void decideRevisionOrReject("rejected", r)} />
    )}
    {sheet === "revision" && (
      <ReasonSheet title="Request a revision?" body="The President receives your requested changes and can resubmit the packet."
        label="Requested changes" hint="List what needs to change" shared="Shared with the organization."
        confirmLabel="Send revision request" busy={busy} onCancel={() => setSheet(null)} onConfirm={(r) => void decideRevisionOrReject("revision", r)} />
    )}
    {sheet === "approved" && (
      <ConfirmDialog title="Approve this renewal?"
        body="The renewal decision and document archive will be saved. Confirm that the submitted documents and requested signatures are complete."
        confirmLabel="Approve" busy={busy} onCancel={() => setSheet(null)} onConfirm={() => void approveRenewal()} />
    )}
  </>);
}

// ---- Officer Documents ------------------------------------------------------------------------------------------

function CoordOfficersView({ officerFiles, officers, findOrg, filter, query, onStudent }: {
  officerFiles: Doc[]; officers: RichDoc[]; findOrg: (id: string) => Doc | null;
  filter: number; query: string; onStudent: (m: RichDoc) => void;
}) {
  const rows = officerFiles.filter((f) => matchesEntry(f, query) && (
    filter === 0 ? isPendingStatus(statusOf(f)) : filter === 1 ? statusOf(f) === "approved" : !isPendingStatus(statusOf(f)) && statusOf(f) !== "approved"
  ));
  const assigned = officers.filter((m) => matchesEntry(m, query)).slice(0, 40);

  return (<>
    {rows.length === 0 ? (
      <KState icon={I.idCard} title="Nothing in this view"
        body="No officer-list documents in this view. Reviews use uploaded organization documents; an assigned position alone is not a validation submission." />
    ) : (
      <KGroup gap={20}>
        {rows.map((file) => {
          const org = findOrg(text(file.data.organizationId));
          const classified = !!text(file.data.documentPurpose);
          const st = statusOf(file);
          const pill: [string, PillTone] = isPendingStatus(st) ? ["For review", "violet"]
            : st === "approved" ? ["Approved", "ok"]
            : [st ? st.charAt(0).toUpperCase() + st.slice(1) : "Reviewed", "muted"];
          return (
            <KRow key={file.id} lead={<Face name={org ? entryName(org) : entryName(file)} id={org?.id || file.id} url={text(org?.data.avatarUrl)} code={text(org?.data.shortCode)} size={40} />}
              title={org ? entryName(org) : entryName(file)}
              meta={<>{[text(file.data.fileName) || "Officer list", mediumDate(docDate(file))].filter(Boolean).join(" · ")}<br />
                {classified ? "Classified as an officer list" : <span className="k-warn-inline"><I.alert />Matched by filename. Confirm the purpose in details.</span>}</>}
              trail={<KPill label={pill[0]} tone={pill[1]} />} below
              onClick={() => go(`doc/organizationDocuments/${encodeURIComponent(file.id)}`)} />
          );
        })}
      </KGroup>
    )}

    <KSection title="Assigned officers" trailing={<span className="k-section-sub">{assigned.length}</span>} />
    {assigned.length === 0 ? (
      <KState icon={I.users} title="No assigned officers" body="Officers appear after Presidents assign them." />
    ) : (
      <KGroup gap={0}>
        {assigned.map((m) => {
          const name = text(m.person?.fullName) || text(m.data.fullName) || text(m.data.studentName) || "Officer";
          const orgCode = text(findOrg(text(m.data.organizationId))?.data.shortCode);
          return <KRow key={m.id} lead={<Face name={name} id={text(m.data.studentId) || m.id} url={text(m.person?.profileImageUrl) || text(m.data.profileImageUrl)} size={40} />}
            title={name} meta={[text(m.data.position) || "Assigned officer", orgCode].filter(Boolean).join(" · ")}
            onClick={() => onStudent(m)} />;
        })}
      </KGroup>
    )}
  </>);
}

// ---- Documents --------------------------------------------------------------------------------------------------

function CoordDocumentsView({ uid, data, filterOrgId, query, orgNameFor }: {
  uid: string; data: CoordData; filterOrgId: string; query: string; orgNameFor: (r: Doc) => string;
}) {
  const combined = [
    ...data.rows.organizationDocuments.map((d) => ({ doc: d, source: "organizationDocuments" as const })),
    ...data.rows.renewalRequirements.map((d) => ({ doc: d, source: "renewalRequirements" as const })),
  ].filter(({ doc }) => (!filterOrgId || text(doc.data.organizationId) === filterOrgId) && matchesEntry(doc, query));

  return (<>
    {combined.length === 0 ? (
      <KState icon={I.file} title="No documents here"
        body={!query.trim() ? "Files organizations upload will appear here." : "No submitted documents match this search."} />
    ) : (<>
      {!filterOrgId && <p className="coord-list-count">{plural(combined.length, "document")}</p>}
      <KGroup gap={16}>
        {combined.map(({ doc: file, source }) => {
          const lbl = documentLabel(file.data, uid, true);
          const tone: PillTone = lbl === "Signed" ? "ok" : lbl.includes("rejected") || lbl.includes("cancelled") ? "bad" : lbl.startsWith("For") ? "violet" : lbl === "Uploaded" || lbl === "Archived" ? "muted" : "warn";
          return (
            <KRow key={`${source}:${file.id}`} lead={<KTile icon={I.file} tone="violet" />}
              title={text(file.data.fileName) || text(file.data.requirementName) || "Document"}
              meta={[filterOrgId ? text(file.data.requirementName) : orgNameFor(file), text(file.data.academicYear)].filter(Boolean).join(" · ")}
              trail={lbl ? <KPill label={lbl} tone={tone} /> : undefined} below
              onClick={() => go(`doc/${source}/${encodeURIComponent(file.id)}`)} />
          );
        })}
      </KGroup>
    </>)}
    {filterOrgId && (
      <button type="button" className="k-button coord-open-folders" onClick={() => go(`coord/files/${encodeURIComponent(filterOrgId)}`)}>
        <I.folder />Open organization folders
      </button>
    )}
  </>);
}

// ---- Messages ---------------------------------------------------------------------------------------------------

function previewTimeLabel(ms: number) {
  if (!ms || ms <= 0) return "";
  const then = new Date(ms), today = new Date();
  if (then.getFullYear() === today.getFullYear() && then.getMonth() === today.getMonth() && then.getDate() === today.getDate()) {
    return then.toLocaleTimeString([], { hour: "numeric", minute: "2-digit" });
  }
  if (daysAgo(ms) <= 1) return "Yesterday";
  return then.toLocaleDateString("en-US", { month: "short", day: "numeric" });
}
function previewLine(entry: { text: string; senderName: string } | undefined, fallback: string) {
  if (!entry || !entry.text.trim()) return fallback;
  const first = entry.senderName.trim().split(/\s+/)[0] || "";
  return first ? `${first}: ${entry.text}` : entry.text;
}

function CoordMessagesView({ data, filter, query }: { data: CoordData; filter: number; query: string }) {
  const showManagers = filter !== 1 && matchesEntry({ id: "admins_all", path: "", version: 0, data: {} }, query, ["Organization Managers"]);
  const orgs = filter !== 2
    ? data.rows.organizations
      .filter((o) => matchesEntry(o, query))
      .slice()
      .sort((a, b) => (data.previews[b.id]?.createdAt ?? 0) - (data.previews[a.id]?.createdAt ?? 0) || entryName(a).toLowerCase().localeCompare(entryName(b).toLowerCase()))
    : [];

  return (<>
    {showManagers && (<>
      <KSection title="Pinned" />
      <KGroup gap={20}>
        <KRow lead={<KTile icon={I.users} tone="violet" />} title="Organization Managers"
          meta={previewLine(data.previews.admins_all, "Existing Coordinator and organization-manager group.")}
          trail={data.previews.admins_all?.createdAt ? <span className="k-section-sub">{previewTimeLabel(data.previews.admins_all.createdAt)}</span> : undefined}
          onClick={() => go("messages/admins_all")} />
      </KGroup>
    </>)}
    {filter !== 2 && (orgs.length === 0 ? (
      (filter === 1 || query.trim()) && <KState icon={I.message} title="No conversations match" body="Try another name or code." />
    ) : (<>
      <KSection title="Organizations" />
      <KGroup gap={0}>
        {orgs.map((org) => {
          const last = data.previews[org.id];
          return <KRow key={org.id} lead={<Face name={entryName(org)} id={org.id} url={text(org.data.avatarUrl)} code={text(org.data.shortCode)} size={40} />}
            title={entryName(org)} meta={previewLine(last, "Organization conversation")}
            trail={last?.createdAt ? <span className="k-section-sub">{previewTimeLabel(last.createdAt)}</span> : undefined}
            onClick={() => go(`messages/${encodeURIComponent(org.id)}`)} />;
        })}
      </KGroup>
    </>))}
  </>);
}

// ---- Reports (CoordinatorChart.kt + CSV Export) -----------------------------------------------------------------

function CoordReportsView({ data, pendingRenewalOrgIds, filter, onFilter }: {
  data: CoordData; pendingRenewalOrgIds: Set<string>; filter: number; onFilter: (i: number) => void;
}) {
  const orgs = data.rows.organizations;
  const n = orgs.length;
  const pct = (c: number) => (n === 0 ? 0 : Math.round((c * 100) / n));
  const counts: Record<OrgStatus, number> = {
    active: orgs.filter((o) => orgStatusOf(o, pendingRenewalOrgIds) === "active").length,
    renewal: orgs.filter((o) => orgStatusOf(o, pendingRenewalOrgIds) === "renewal").length,
    inactive: orgs.filter((o) => orgStatusOf(o, pendingRenewalOrgIds) === "inactive").length,
    unknown: orgs.filter((o) => orgStatusOf(o, pendingRenewalOrgIds) === "unknown").length,
  };
  const donutValues = [counts.active, counts.renewal, counts.inactive, counts.unknown];
  const donutLabels = ["Active", "For renewal", "Inactive", "Status unavailable"];

  // Donut SVG geometry (132×132 canvas, radius = 57.5, strokeWidth = 15 -> 361.28 circumference)
  const r = 57.5;
  const circ = 2 * Math.PI * r;
  const nonZero = donutValues.filter((v) => v > 0).length;
  let offset = 0;
  const arcs = n > 0 ? donutValues.map((v, i) => {
    if (v <= 0) return null;
    const len = (v / n) * circ;
    const gapPx = nonZero > 1 ? 2.5 : 0;
    const dash = Math.max(0.5, len - gapPx);
    const dashoffset = -offset - gapPx / 2;
    offset += len;
    return <circle key={i} cx="66" cy="66" r={r} fill="none" stroke={DONUT_COLORS[i]} strokeWidth="15"
      strokeDasharray={`${dash} ${circ - dash}`} strokeDashoffset={dashoffset} transform="rotate(-90 66 66)" />;
  }) : null;

  // Line chart geometry (width 300 viewBox, height 160)
  const trendDocs = filter === 1 ? data.rows.adminApplications
    : filter === 2 ? data.rows.organizationRenewals
    : filter === 3 ? data.rows.events
    : [...data.rows.adminApplications, ...data.rows.organizationRenewals];
  const months = monthlyCounts(trendDocs);
  const peak = Math.max(...months.map((m) => m.count), 0);
  const maxY = Math.max(4, Math.ceil(peak / 4) * 4);
  const vbW = 300, vbH = 160, left = 28, right = vbW - 14, top = 22, bottom = vbH - 28;
  const px = (i: number) => left + ((right - left) * i) / Math.max(1, months.length - 1);
  const py = (v: number) => bottom - ((bottom - top) * v) / maxY;
  const linePts = months.map((m, i) => `${px(i).toFixed(1)},${py(m.count).toFixed(1)}`).join(" ");
  const areaPts = `${linePts} ${px(months.length - 1).toFixed(1)},${py(0).toFixed(1)} ${px(0).toFixed(1)},${py(0).toFixed(1)}`;
  const trendTotal = months.reduce((s, m) => s + m.count, 0);
  const peakIdx = months.findIndex((m) => m.count === peak);
  const what = ["applications and renewals", "organization applications", "renewal packets", "activity proposals"][filter] ?? "submissions";
  const trendSentence = trendTotal === 0
    ? "No submissions in the last 6 months."
    : `${trendTotal} ${what} since ${months[0]!.label}. Peak: ${months[peakIdx]!.label} (${peak}).${filter === 0 ? " Overview counts applications and renewals." : ""}`;

  function downloadCsv() {
    if (!data.ready.has("organizations") || data.failed.has("organizations") || data.failed.has("memberships")) {
      toast("Load the organization data before exporting.");
      return;
    }
    const csv = buildCsv(data, pendingRenewalOrgIds);
    const blob = new Blob(["\uFEFF", csv], { type: "text/csv;charset=utf-8" });
    const url = URL.createObjectURL(blob);
    const a = document.createElement("a");
    a.href = url;
    a.download = "UNIVIA-organizations.csv";
    document.body.appendChild(a);
    a.click();
    a.remove();
    window.setTimeout(() => URL.revokeObjectURL(url), 1000);
    toast("Exported UNIVIA-organizations.csv");
  }

  return (<>
    <div className="coord-kpi-grid">
      <div className="coord-kpi"><strong className="coord-kpi-val">{n}</strong><span className="coord-kpi-label">Total organizations</span><small className="coord-kpi-sub">All statuses</small></div>
      <div className="coord-kpi"><strong className="coord-kpi-val">{counts.active}</strong><span className="coord-kpi-label">Active</span><small className="coord-kpi-sub">{pct(counts.active)}% of total</small></div>
      <div className="coord-kpi"><strong className="coord-kpi-val">{counts.renewal}</strong><span className="coord-kpi-label">For renewal</span><small className="coord-kpi-sub">{pct(counts.renewal)}% of total</small></div>
      <div className="coord-kpi"><strong className="coord-kpi-val">{counts.inactive}</strong><span className="coord-kpi-label">Inactive</span><small className="coord-kpi-sub">{pct(counts.inactive)}% of total</small></div>
    </div>

    <div className="sh-glass coord-card">
      <div className="coord-card-head">
        <h2>Renewal status</h2>
        <span>{plural(n, "organization")}</span>
      </div>
      <div className="coord-donut-body">
        <svg className="coord-donut-svg" viewBox="0 0 132 132" role="img"
          aria-label={donutLabels.map((l, i) => `${l}: ${donutValues[i]}`).join(". ") + `. ${n} organizations in total.`}>
          <circle cx="66" cy="66" r={r} fill="none" stroke="#ECE5F5" strokeWidth="15" />
          {arcs}
          <text x="66" y="70" textAnchor="middle" fill="#3B176A" fontSize="24" fontWeight="600" fontFamily="Poppins, sans-serif">{n}</text>
          <text x="66" y="86" textAnchor="middle" fill="#665672" fontSize="10" fontFamily="Poppins, sans-serif">organizations</text>
        </svg>
        <div className="coord-legend">
          {donutLabels.map((label, i) => (
            <div className="coord-legend-row" key={label}>
              <span className={i === 3 ? "coord-swatch outline" : "coord-swatch"} style={{ background: DONUT_COLORS[i] }} aria-hidden="true" />
              <span className="coord-legend-label">{label}</span>
              <span className="coord-legend-val">{donutValues[i]}</span>
              <span className="coord-legend-pct">{pct(donutValues[i]!)}%</span>
            </div>
          ))}
        </div>
      </div>
    </div>

    <div className="sh-glass coord-card">
      <div className="coord-card-head" style={{ marginBottom: 10 }}>
        <h2>Submissions, last 6 months</h2>
      </div>
      <Segmented small labels={["Overview", "Applications", "Renewals", "Activities"]} selected={filter} onChoose={onFilter} />
      <svg className="coord-line-svg" viewBox={`0 0 ${vbW} ${vbH}`} role="img"
        aria-label={"Submissions per month. " + months.map((m) => `${m.label}: ${m.count}`).join(", ")}>
        <defs>
          <linearGradient id="coordTrendGrad" x1="0" y1={top} x2="0" y2={bottom} gradientUnits="userSpaceOnUse">
            <stop offset="0%" stopColor="#7C3AED" stopOpacity="0.26" />
            <stop offset="100%" stopColor="#7C3AED" stopOpacity="0" />
          </linearGradient>
        </defs>
        {[0, maxY / 2, maxY].map((g) => (
          <g key={g}>
            <line x1={left} y1={py(g)} x2={right} y2={py(g)} stroke="#E3D9F0" strokeWidth="1" />
            <text x={left - 7} y={py(g) + 3.5} textAnchor="end" fill="#665672" fontSize="10" fontFamily="Poppins, sans-serif">{g}</text>
          </g>
        ))}
        <polygon points={areaPts} fill="url(#coordTrendGrad)" />
        <polyline points={linePts} fill="none" stroke="#6D28D9" strokeWidth="2.2" strokeLinecap="round" strokeLinejoin="round" />
        {months.map((m, i) => {
          const last = i === months.length - 1;
          return (
            <g key={m.label}>
              <circle cx={px(i)} cy={py(m.count)} r={last ? 4.6 : 2.8} fill={last ? "#6D28D9" : "#FFFFFF"} stroke={last ? "#FFFFFF" : "#6D28D9"} strokeWidth={last ? 2 : 1.6} />
              <text x={px(i)} y={vbH - 8} textAnchor="middle" fill="#665672" fontSize="10" fontFamily="Poppins, sans-serif">{m.label}</text>
            </g>
          );
        })}
        <text x={px(months.length - 1)} y={py(months[months.length - 1]!.count) - 10} textAnchor="middle" fill="#3B176A" fontSize="11" fontWeight="600" fontFamily="Poppins, sans-serif">
          {months[months.length - 1]!.count}
        </text>
      </svg>
      <p className="coord-trend-foot">{trendSentence}</p>
    </div>

    <div className="sh-glass coord-card" style={{ marginBottom: 8 }}>
      <div className="k-identity-row">
        <KTile icon={I.download} tone="blue" />
        <span className="k-identity-body">
          <strong>Organization report</strong>
          <small>CSV · {plural(n, "organization")} · name, code, status, members, academic year</small>
        </span>
      </div>
      <button type="button" className="k-button primary coord-export-btn"
        disabled={!data.ready.has("organizations") || data.failed.has("organizations") || data.failed.has("memberships")}
        onClick={downloadCsv}>
        Generate report
      </button>
    </div>
  </>);
}

// ---- President Access (ManageAdminsActivity.kt) -----------------------------------------------------------------

function CoordAccessView({ organizations, initialOrgId, onReload }: { organizations: Doc[]; initialOrgId: string; onReload: () => void }) {
  const sortedOrgs = useMemo(() => organizations.slice().sort((a, b) => entryName(a).toLowerCase().localeCompare(entryName(b).toLowerCase())), [organizations]);
  const [selectedId, setSelectedId] = useState(() => (initialOrgId && sortedOrgs.some((o) => o.id === initialOrgId) ? initialOrgId : sortedOrgs[0]?.id ?? ""));
  const [currentPres, setCurrentPres] = useState<{ name: string; detail: string } | null>(null);
  const [search, setSearch] = useState("");
  const [candidate, setCandidate] = useState<Doc | null>(null);
  const [historyRows, setHistoryRows] = useState<any[] | null>(null);
  const [historyErr, setHistoryErr] = useState(false);
  const [error, setError] = useState("");
  const [busy, setBusy] = useState(false);
  const [confirm, setConfirm] = useState<"assign" | "remove" | null>(null);

  useEffect(() => {
    if (!selectedId && sortedOrgs[0]) setSelectedId(sortedOrgs[0].id);
  }, [sortedOrgs, selectedId]);

  const org = sortedOrgs.find((o) => o.id === selectedId) ?? null;
  const adminUid = text(org?.data.adminUid);

  useEffect(() => {
    setCandidate(null);
    setError("");
    if (!org) { setCurrentPres(null); setHistoryRows([]); return; }
    let alive = true;
    if (!adminUid) {
      setCurrentPres({ name: "No President assigned", detail: "Find a student below to assign one." });
    } else {
      setCurrentPres({ name: "Loading…", detail: "" });
      void getDoc(`users/${adminUid}`).then((u) => {
        if (!alive) return;
        setCurrentPres({ name: text(u?.data.fullName) || text(u?.data.email) || adminUid, detail: text(u?.data.email) });
      }).catch(() => {
        if (alive) setCurrentPres({ name: adminUid, detail: "" });
      });
    }
    setHistoryRows(null);
    setHistoryErr(false);
    void orgAccess({ command: "history", organizationId: org.id }).then((res) => {
      if (alive) setHistoryRows(Array.isArray(res?.history) ? res.history : []);
    }).catch(() => {
      if (alive) { setHistoryRows([]); setHistoryErr(true); }
    });
    return () => { alive = false; };
  }, [org?.id ?? "", adminUid]);

  async function findAccount(e?: FormEvent) {
    e?.preventDefault();
    if (busy || !org) return;
    setError("");
    setCandidate(null);
    const val = search.trim().toLowerCase();
    if (!val) { setError("Enter the student's school ID or email."); return; }
    setBusy(true);
    try {
      const docs = await query("users", { where: { [val.includes("@") ? "email" : "studentId"]: val } });
      const matches = docs.filter((d) => ["student", "admin"].includes(text(d.data.role)));
      if (matches.length !== 1) {
        setError(matches.length === 0 ? "No registered account matches. Ask the student to register first." : "More than one account matches this school ID. Search by the exact email instead.");
        return;
      }
      setCandidate(matches[0]!);
      if (matches[0]!.id === adminUid) setError("This account already manages the selected organization.");
    } catch (err) {
      setError(err instanceof Error ? err.message : "Unable to load access. Check your connection and try again.");
    } finally {
      setBusy(false);
    }
  }

  async function saveAssignment(remove: boolean) {
    if (!org || (!remove && !candidate)) return;
    setBusy(true);
    try {
      await orgAccess({ command: remove ? "remove" : "assign", organizationId: org.id, expectedCurrent: adminUid, ...(remove ? {} : { userId: candidate!.id }) });
      toast(remove ? "President access removed." : "President access assigned.");
      setCandidate(null);
      setConfirm(null);
      onReload();
    } catch (err) {
      setError(err instanceof Error ? err.message : "Access could not be saved. Try again.");
      setConfirm(null);
      if (err instanceof DbError && err.code === "CONFLICT") onReload();
    } finally {
      setBusy(false);
    }
  }

  if (sortedOrgs.length === 0) {
    return <KState icon={I.building} title="No organizations yet" body="No organizations yet. Create an organization first." />;
  }

  const candidateText = candidate ? [
    text(candidate.data.fullName) || [text(candidate.data.firstName), text(candidate.data.lastName)].filter(Boolean).join(" "),
    text(candidate.data.studentId),
    text(candidate.data.email),
    [text(candidate.data.course), text(candidate.data.yearLevel)].filter(Boolean).join(" · "),
  ].filter(Boolean).join("\n") : "";
  const alreadyAssigned = !!candidate && candidate.id === adminUid;
  const candidateName = text(candidate?.data.fullName) || text(candidate?.data.email) || "";

  return (<>
    <label className="coord-field-label" htmlFor="coord-access-org">Organization</label>
    <div className="coord-select-wrap">
      <div className="coord-select-display" aria-hidden="true">
        <span>{org ? entryName(org) : ""}</span>
        <I.chevronDown className="coord-select-icon" />
      </div>
      <select id="coord-access-org" className="coord-select-native" disabled={busy} value={selectedId} onChange={(e) => setSelectedId(e.target.value)}>
        {sortedOrgs.map((o) => <option key={o.id} value={o.id}>{entryName(o)}</option>)}
      </select>
    </div>

    <div className="sh-glass coord-pres-card">
      <span className="coord-pres-eyebrow">CURRENT PRESIDENT</span>
      <strong className="coord-pres-name">{currentPres?.name ?? "No President assigned"}</strong>
      {currentPres?.detail && currentPres.detail !== currentPres.name && <span className="coord-pres-detail">{currentPres.detail}</span>}
    </div>

    {adminUid && (
      <button type="button" className="k-button danger coord-access-btn" disabled={busy} onClick={() => setConfirm("remove")}>
        Remove access
      </button>
    )}

    <form onSubmit={(e) => void findAccount(e)}>
      <label className="coord-field-label" htmlFor="coord-access-search">Student school ID or email</label>
      <input id="coord-access-search" className="coord-input" type="text" placeholder="Student school ID or email" disabled={busy}
        value={search} onChange={(e) => { setSearch(e.target.value); setCandidate(null); setError(""); }} />
      <button type="submit" className="k-button primary coord-access-btn" disabled={busy}>
        <I.search />Find student
      </button>
    </form>

    {candidate && (
      <div className="sh-glass coord-result-card">{candidateText}</div>
    )}

    {candidate && (
      <button type="button" className="k-button primary coord-access-btn" disabled={busy || alreadyAssigned} onClick={() => setConfirm("assign")}>
        <I.shieldLine />{adminUid ? "Replace President" : "Assign as President"}
      </button>
    )}

    {error && <p className="coord-access-err" role="alert">{error}</p>}

    <KSection title="President history" />
    {historyErr ? (
      <KNote warn>President history couldn't load.</KNote>
    ) : historyRows === null ? (
      <p className="coord-fine">Loading history…</p>
    ) : historyRows.length === 0 ? (
      <p className="coord-fine">No President changes recorded yet.</p>
    ) : (
      <KGroup gap={0}>
        {historyRows.map((row: any, i: number) => {
          const act = text(row.action);
          const change = act === "organization.president_assigned" ? `Assigned ${text(row.next)}`
            : act === "organization.president_replaced" ? `${text(row.previous)} replaced by ${text(row.next)}`
            : `Removed ${text(row.previous)}`;
          const icon: Glyph = act === "organization.president_assigned" ? I.userCheck : act === "organization.president_replaced" ? I.refresh : I.close;
          const tone: Tone = act === "organization.president_assigned" ? "green" : act === "organization.president_replaced" ? "violet" : "rose";
          const reasonQuote = text(row.reason) ? `“${text(row.reason)}”` : "";
          return <KRow key={i} lead={<KTile icon={icon} tone={tone} />} title={change}
            meta={joinMeta(mediumDate(Number(row.at ?? 0) || 0), text(row.by) ? `by ${text(row.by)}` : "", reasonQuote)} />;
        })}
      </KGroup>
    )}

    {confirm === "remove" && org && (
      <ConfirmDialog title="Remove access" body={`Remove President access for ${entryName(org)}? The account keeps its Student features and is notified.`}
        confirmLabel="Remove access" destructive busy={busy} onCancel={() => setConfirm(null)} onConfirm={() => void saveAssignment(true)} />
    )}
    {confirm === "assign" && org && candidate && (
      <ConfirmDialog title="Assign as President"
        body={`Make ${candidateName} the President of ${entryName(org)}? Any current President loses management access to this organization. Both accounts are notified.`}
        confirmLabel="Assign as President" busy={busy} onCancel={() => setConfirm(null)} onConfirm={() => void saveAssignment(false)} />
    )}
  </>);
}

// ---- Profile & Settings (AccountScreens layout) -----------------------------------------------------------------

function CoordProfileView({ fullName, photoUrl, email, roles, onSwitch, onHelp, onSignOut }: {
  fullName: string; photoUrl: string; email: string; roles: WorkspaceRole[]; onSwitch: () => void; onHelp: () => void; onSignOut: () => void;
}) {
  return (<>
    <div className="sh-glass sh-card k-identity">
      <div className="k-identity-top">
        <button type="button" className="k-avatar" onClick={() => go("profile/photo")} aria-label="Change profile photo">
          <span className="k-avatar-ring" aria-hidden="true" /><span className="k-avatar-gap" aria-hidden="true" />
          <span className="k-avatar-face">
            {fullName.slice(0, 2).toUpperCase()}
            {photoUrl && <img src={photoUrl} alt="" />}
          </span>
          <span className="k-avatar-badge" aria-hidden="true"><I.camera /></span>
        </button>
        <span className="k-identity-copy">
          <h2>{fullName}</h2>
          <div className="k-flow"><KPill label="Coordinator" tone="violet" /></div>
          {email && <div className="k-flow"><span className="k-email">{email}</span></div>}
        </span>
      </div>
      <hr />
      <div className="k-facts">
        <div className="k-fact violet"><I.building /><span><small>Campus</small><strong>BISU Balilihan Campus</strong></span></div>
        <div className="k-fact blue"><I.shieldLine /><span><small>Access level</small><strong>All organizations</strong></span></div>
      </div>
    </div>

    <KSection title="Workspace" />
    <KGroup>
      <KRow lead={<KTile icon={I.file} tone="blue" />} title="Documents" meta="Search submitted files and their signatures." onClick={() => go("coord/documents")} />
      <KRow lead={<KTile icon={I.message} tone="violet" />} title="Messages" meta="Organization managers and officer conversations." onClick={() => go("coord/messages")} />
    </KGroup>

    <KSection title="Account" />
    <KGroup gap={0}>
      {roles.length > 1 && <KRow lead={<KTile icon={I.layers} tone="violet" />} title="Switch view" meta="Switch between your campus roles." onClick={onSwitch} />}
      <KRow lead={<KTile icon={I.sliders} tone="slate" />} title="Settings" meta="Edit profile, password and signature help." onClick={() => go("coord/settings")} />
      <KRow lead={<KTile icon={I.help} tone="slate" />} title="Help & about" meta="How coordinator reviews and signing work." onClick={onHelp} />
      <KRow lead={<KTile icon={I.logout} tone="rose" />} title="Sign out" meta={email} danger chevron={false} onClick={onSignOut} />
    </KGroup>
  </>);
}

function CoordSettingsView({ email, onSecurity }: { email: string; onSecurity: () => void }) {
  return (<>
    <KSection title="Account" />
    <KGroup>
      <KRow lead={<KTile icon={I.user} tone="violet" />} title="Edit profile" meta="Name, contact number and photo" onClick={() => go("profile/edit")} />
      <KRow lead={<KTile icon={I.lock} tone="blue" />} title="Change password" meta={email} onClick={() => go("profile/password")} />
      <KRow lead={<KTile icon={I.pen} tone="slate" />} title="Signature & security" meta="How signing and signed copies work" onClick={onSecurity} />
    </KGroup>
  </>);
}

// ---- Notifications (NotificationsFragment + NotificationScreens) ------------------------------------------------

const notifAt = (n: Doc) => Number(n.data.createdAt ?? n.data.updatedAt ?? 0) || 0;
function notifGroupLabel(ms: number) {
  if (!ms) return "Earlier";
  const now = new Date(), then = new Date(ms);
  const startOfToday = new Date(now.getFullYear(), now.getMonth(), now.getDate()).getTime();
  if (ms >= startOfToday) return "Today";
  if (startOfToday - new Date(then.getFullYear(), then.getMonth(), then.getDate()).getTime() < 7 * DAY) return "This week";
  return "Earlier";
}
function notifTime(ms: number) {
  if (!ms) return "";
  const diff = Math.max(0, Date.now() - ms);
  if (diff < 60_000) return "Just now";
  if (diff < 3_600_000) return `${Math.floor(diff / 60_000)}m`;
  if (diff < DAY) return `${Math.floor(diff / 3_600_000)}h`;
  return new Date(ms).toLocaleDateString("en-US", { month: "short", day: "numeric" });
}
function notifKind(raw: string): "REQUESTS" | "DOCUMENTS" | "POSTS" | "GENERAL" {
  const t = raw.trim().toLowerCase();
  if (DOCUMENT_TYPES.has(t)) return "DOCUMENTS";
  if (["membership", "membership_application", "signup", "organization_application", "renewal", "admin_application", "role_update", "organization_access"].includes(t)) return "REQUESTS";
  if (["post", "comment", "organization_post", "announcement"].includes(t)) return "POSTS";
  return "GENERAL";
}
function notifIconOf(raw: string): [Glyph, Tone] {
  const k = notifKind(raw);
  if (k === "REQUESTS") return [I.flag, "violet"];
  if (k === "DOCUMENTS") return [I.file, "violet"];
  if (k === "POSTS") return [I.megaphone, "blue"];
  return [I.bell, "violet"];
}

function CoordNotificationsView({ uid, feed }: { uid: string; feed: ReturnType<typeof useCoordNotifications> }) {
  const [filter, setFilter] = useState("ALL");
  const [readLocal, setReadLocal] = useState<Set<string>>(() => new Set());
  const [hidden, setHidden] = useState<Set<string>>(() => new Set());
  const [busy, setBusy] = useState(false);
  const [options, setOptions] = useState<Doc | null>(null);
  const [info, setInfo] = useState<Doc | null>(null);
  const press = useRef(0);

  const items = (feed.data ?? []).filter((n) => !hidden.has(n.id));
  const isRead = (n: Doc) => n.data.read === true || readLocal.has(n.id);
  const unread = items.filter((n) => !isRead(n)).length;

  const kinds = ([["REQUESTS", "Requests"], ["DOCUMENTS", "Documents"], ["POSTS", "Posts"], ["GENERAL", "General"]] as [string, string][])
    .filter(([k]) => items.some((n) => notifKind(text(n.data.type)) === k));
  const keys = ["ALL", "UNREAD", ...kinds.map(([k]) => k)];
  const selected = Math.max(0, keys.indexOf(filter));
  const shown = items.filter((n) => filter === "ALL" || (filter === "UNREAD" ? !isRead(n) : notifKind(text(n.data.type)) === filter));

  const groups: [string, Doc[]][] = [];
  shown.forEach((n) => {
    const label = notifGroupLabel(notifAt(n));
    const g = groups.find(([k]) => k === label);
    if (g) g[1].push(n); else groups.push([label, [n]]);
  });

  async function markRead(list: Doc[]) {
    const todo = list.filter((n) => !isRead(n));
    if (todo.length === 0) return;
    setReadLocal((s) => new Set([...s, ...todo.map((n) => n.id)]));
    saveLocalCoordReads(uid, todo.map((n) => n.id));
    await Promise.all(todo.filter((n) => n.id.startsWith("workflow_")).map((n) => updateDoc(n.path, { read: true }).catch(() => undefined)));
  }
  async function markAll() { setBusy(true); await markRead(items); setBusy(false); void feed.reload(); }

  function openNotif(n: Doc) {
    void markRead([n]);
    const type = text(n.data.type).toLowerCase();
    const ref = text(n.data.referenceId) || text(n.data.membershipId) || text(n.data.renewalId) || text(n.data.postId);
    const orgId = text(n.data.organizationId);
    if (type === "membership_application" && ref) go(`coord/membership/${encodeURIComponent(ref)}`);
    else if (type === "organization_application" && ref) go(`coord/requests/org/${encodeURIComponent(ref)}`);
    else if (DOCUMENT_TYPES.has(type) && DOCUMENT_PATH.test(ref)) go(`doc/${ref}`);
    else if (type === "renewal") go(`coord/requests/renewal/${encodeURIComponent(ref || n.id)}`);
    else if (type === "post" && orgId && orgId !== "SUPER_ADMIN") go(`orgs/${encodeURIComponent(orgId)}`);
    else setInfo(n);
  }

  async function remove(list: Doc[]) {
    setOptions(null);
    setHidden((s) => new Set([...s, ...list.map((n) => n.id)]));
    try {
      await commit(list.map((n) => ({ op: "set" as const, path: `notificationDismissals/${uid}/items/${n.id}`, data: { notificationId: n.id, dismissedAt: serverTimestamp() }, merge: true })));
    } catch { toast("Couldn't delete. Try again."); setHidden(new Set()); }
    void feed.reload();
  }

  return (<>
    <div className="k-header n-header">
      <button type="button" className="k-back" onClick={() => (history.length > 1 ? history.back() : go("coord"))} aria-label="Back"><I.coBack /></button>
      <span className="n-titles"><h1>Notifications</h1>{unread > 0 && <span className="n-unread">{unread} unread</span>}</span>
      <button type="button" className="k-button n-mark" disabled={busy || unread === 0} onClick={() => void markAll()}>
        <I.checkDouble />{busy ? "Marking…" : "Mark all read"}
      </button>
    </div>
    {feed.error && !feed.data ? (
      <KState icon={I.wifiOff} title="Notifications couldn't load" body="Check your connection and try again." action={["Try again", () => void feed.reload()]} />
    ) : !feed.data ? (
      <p className="k-loading">Loading notifications…</p>
    ) : (<>
      {items.length > 0 && <KChips items={[["All", items.length], ["Unread", unread], ...kinds.map(([, l]) => [l, null] as [string, null])]} selected={selected} onChoose={(i) => setFilter(keys[i]!)} />}
      {items.length === 0 ? <KState icon={I.bell} title="You're all caught up" body="Workflow alerts, organization posts and pending renewals appear here." />
        : shown.length === 0 && keys[selected] === "UNREAD" ? <KState icon={I.checkDouble} title="No unread notifications" body="You've read everything. Choose All to see earlier notifications." />
        : shown.length === 0 ? <KState icon={I.inbox} title="Nothing here" body="No notifications match this filter." />
        : (<>
          {groups.map(([label, list], gi) => (
            <section key={label} className={gi > 0 ? "n-group spaced" : "n-group"}>
              <p className="n-group-label"><span>{label.toUpperCase()}</span><span>{list.length === 1 ? "1 item" : `${list.length} items`}</span></p>
              {list.map((n) => {
                const [G, tone] = notifIconOf(text(n.data.type)), fresh = !isRead(n), time = notifTime(notifAt(n));
                const showReview = fresh && ["membership_application", "organization_application", "renewal"].includes(text(n.data.type).toLowerCase());
                return (
                  <div key={n.id} className="n-card-wrap">
                    <div role="button" tabIndex={0} className={fresh ? "n-card unread" : "n-card"}
                      onClick={() => openNotif(n)}
                      onKeyDown={(e) => { if (e.key === "Enter" || e.key === " ") { e.preventDefault(); openNotif(n); } }}
                      onContextMenu={(e) => { e.preventDefault(); setOptions(n); }}
                      onTouchStart={() => { press.current = window.setTimeout(() => setOptions(n), 550); }}
                      onTouchEnd={() => window.clearTimeout(press.current)} onTouchMove={() => window.clearTimeout(press.current)}>
                      <KTile icon={G} tone={tone} size={44} />
                      <span className="n-body">
                        <span className="n-top"><strong>{text(n.data.title) || "Notification"}</strong>{time && <span className="n-time">{time}</span>}{fresh && <i className="n-dot" aria-hidden="true" />}</span>
                        {text(n.data.message) && <span className="n-message">{text(n.data.message)}</span>}
                        {showReview && (
                          <span className="n-inline" onClick={(e) => e.stopPropagation()}>
                            <button type="button" className="k-button primary" onClick={() => openNotif(n)}>Review</button>
                          </span>
                        )}
                      </span>
                    </div>
                  </div>
                );
              })}
            </section>
          ))}
          <p className="n-fine">Press and hold a notification to delete it or clear all.</p>
        </>)}
    </>)}
    {options && (
      <div className="k-sheet-scrim" role="presentation" onClick={() => setOptions(null)}>
        <div className="k-sheet" role="dialog" aria-modal="true" aria-label="Notification options" onClick={(e) => e.stopPropagation()}>
          <span className="k-sheet-handle" aria-hidden="true" />
          <h2>{text(options.data.title) || "Notification"}</h2>
          <div className="n-options">
            <button type="button" onClick={() => void remove([options])}><I.trash />Delete</button>
            <button type="button" className="danger" onClick={() => void remove(items)}><I.trash />Clear all</button>
          </div>
        </div>
      </div>
    )}
    {info && <InfoSheet title={text(info.data.title) || "Notification"} body={text(info.data.message)} onClose={() => setInfo(null)} />}
  </>);
}
