import { useEffect, useMemo, useRef, useState, type FormEvent, type ReactNode } from "react";
import { useSession } from "../lib/session";
import { commit, forms, getDoc, orgWorkflow, query, serverTimestamp, updateDoc, type Doc } from "../lib/db";
import { openFile, PRIVATE_PREFIX, uploadCloudinary } from "../lib/files";
import { useLive, go } from "../lib/hooks";
import { greeting, initials, text } from "../lib/format";
import { isCurrentRole, workspaceRoles, type WorkspaceRole } from "../lib/roles";
import { needsSignature, reviewCancelled, reviewers, signers, signingCancelled } from "../lib/signing";
import { AndroidIcon as I } from "../ui/androidIcons";
import { SmartSkeleton, type SkeletonVariant } from "../ui/Skeleton";
import { Face, FeedCard, Gem, Notice, toast } from "./StudentHome";
import { KChips, KGroup, KHeader, KPill, KRow, KSection, KState, KTile } from "./StudentTabs";
import { KNote } from "./StudentDetails";
import { DocumentBrowser } from "./DocumentBrowser";
import { toPost } from "./Posts";
import "../officer.css";
import "../president.css";

/*
 * Exact copy of Android AdminDashboardActivity + OrganizationWorkspaceFragment + OrganizationWorkspaceModel +
 * OrganizationWorkspaceRepository + OrganizationWorkspaceScreens + OrganizationWorkspaceNavigation +
 * AdminNotificationsFragment + AccountScreens.
 * Route: #/manage/<orgId>[/applications[/<id>]|/documents|/renewal|/officers[/assign[/<id>]|/<id>]|/messages|/profile|/settings|/notifications|/posts|/members]
 */

type Glyph = (p: { className?: string }) => ReactNode;
type Tone = "violet" | "blue" | "orange" | "green" | "rose" | "slate";
type PillTone = "ok" | "warn" | "bad" | "muted" | "violet" | "outline";
type StepKind = "done" | "now" | "todo" | "bad" | "warn";
type SourceKey = "memberships" | "organizationDocuments" | "renewalRequirements" | "organizationRenewals";
type OrgFile = { source: "organizationDocuments" | "renewalRequirements"; doc: Doc };
type Member = Doc & { person: Record<string, any> };
type RenewalReq = { id: string; title: string; required: boolean };

const DAY = 86_400_000;
const SINGLE_HOLDER = ["president", "vice president", "secretary", "treasurer", "auditor", "public information officer", "business manager"];
const RENEWAL_DEFAULTS = [
  "Student Organization Accreditation Form",
  "Accomplishment Report",
  "Copy of Constitutional and By Laws",
  "Updated List of Members",
  "Annual Work Plan of Activities",
  "Financial Statement",
];
const REQUEST_ORDER = [1, 3, 2, 4, 0] as const;
const STATUS_FILTER_KEYS = ["", "pending", "approved", "revision", "rejected"] as const;
const POST_KINDS = [
  {
    key: "announcement",
    label: "Announcement",
    tip: "Lead with what changed and who it's for.",
    hint: "Share an announcement, deadline, or campus-wide notice…",
    template: "What: \nFor: \nWhen: ",
  },
  {
    key: "event",
    label: "Event",
    tip: "Include the date, time and venue.",
    hint: "Share the event highlights, schedule, and who can join…",
    template: "Event: \nDate and time: \nVenue: \nWho can join: ",
  },
  {
    key: "update",
    label: "Update",
    tip: "Share news, results or reminders.",
    hint: "Share recent progress, results, or a quick reminder…",
    template: "Update: \nDetails: ",
  },
] as const;
const APPLICATION_TYPES = new Set(["membership", "membership_application", "signup", "document", "resubmission"]);
const DOCUMENT_TYPES = new Set(["document", "document_signature", "document_review", "document_review_result"]);
const DOCUMENT_PATH = /^(organizationDocuments|renewalRequirements)\/[^/]+$/;

const normPos = (v: string) => v.trim().toLowerCase().replace(/-/g, " ").replace(/\s+/g, " ");
export const normalizedTerm = (v: string) => v.trim().replace(/[–—]/g, "-").replace(/\s/g, "");
export const validTerm = (v: string) => /^\d{4}-\d{4}$/.test(v) && Number(v.slice(5)) === Number(v.slice(0, 4)) + 1;
const plural = (n: number, one: string, many = `${one}s`) => `${n} ${n === 1 ? one : many}`;
const joinMeta = (...parts: (string | null | undefined | false)[]) => parts.filter((p): p is string => typeof p === "string" && p.trim().length > 0).join("  ·  ");
const docDate = (d: Doc) => Number(d.data.updatedAt ?? d.data.submittedAt ?? d.data.createdAt ?? d.data.dateApplied ?? d.data.uploadedAt ?? 0) || 0;
const appliedAt = (m: Doc) => Number(m.data.dateApplied ?? m.data.createdAt ?? m.data.submittedAt ?? m.data.updatedAt ?? 0) || 0;
const statusOf = (m: Doc) => text(m.data.status).toLowerCase() || "pending";
const personName = (m: Member) => text(m.data.fullName) || text(m.person.fullName) || text(m.data.studentName) || "Student applicant";
const schoolIdOf = (m: Member) => text(m.data.studentSchoolId) || text(m.person.studentId);
const courseOf = (m: Member) => text(m.data.course) || text(m.person.course);
const yearOf = (m: Member) => text(m.data.yearLevel) || text(m.person.yearLevel);
const emailOf = (m: Member) => text(m.data.email) || text(m.person.email);
const photoOf = (m: Member) => text(m.data.profileImageUrl) || text(m.person.profileImageUrl);

function mediumDate(ms: number) {
  if (!ms || ms <= 0) return "";
  return new Date(ms).toLocaleDateString("en-US", { month: "short", day: "numeric", year: "numeric" });
}
function daysAgo(ms: number) {
  if (!ms || ms <= 0) return -1;
  return Math.max(0, Math.floor((Date.now() - ms) / DAY));
}
function agoText(ms: number) {
  const d = daysAgo(ms);
  return d < 0 ? "" : d === 0 ? "today" : d === 1 ? "yesterday" : `${d} days ago`;
}
function eyebrow(term: string) {
  const today = new Date().toLocaleDateString("en-US", { weekday: "long", month: "long", day: "numeric" });
  return term.trim() ? `${today} · AY\u00A0${term.trim().replace(/[-–]/g, "\u2011")}` : today;
}
function orgCodeOf(orgDoc: Doc | null, fallbackName = "") {
  const short = text(orgDoc?.data.shortCode);
  if (short) return short;
  const name = text(orgDoc?.data.orgName) || fallbackName;
  return name.split(/\s+/).filter((w) => w && !["of", "and", "the", "&"].includes(w.toLowerCase())).slice(0, 4).map((w) => w[0]).join("").toUpperCase();
}
function officerRank(position: string, isOfficer: boolean) {
  if (!isOfficer) return 100;
  const p = position.trim().toLowerCase();
  if (p.includes("vice")) return 1;
  if (p.includes("president")) return 0;
  if (p.includes("secretary")) return 2;
  if (p.includes("treasurer")) return 3;
  if (p.includes("auditor")) return 4;
  if (p.includes("pio") || p.includes("public information")) return 5;
  if (p.includes("business")) return 6;
  if (p.includes("sergeant") || p.includes("peace officer")) return 7;
  return 8;
}
function matchesQuery(row: Member | Doc, q: string) {
  const words = q.trim().toLowerCase().split(/\s+/).filter(Boolean);
  if (words.length === 0) return true;
  const p = "person" in row ? row.person : {};
  const fields = [
    text(row.data.fullName), text(p.fullName), text(row.data.email), text(p.email),
    text(row.data.studentSchoolId), text(p.studentId), text(row.data.fileName),
    text(row.data.requirementName), text(row.data.position), text(row.data.orgName),
  ].map((s) => s.toLowerCase());
  return words.every((w) => fields.some((f) => f.includes(w)));
}
function statusTone(label: string): PillTone {
  const l = label.toLowerCase();
  if (l === "signed" || l === "reviewed" || l === "approved") return "ok";
  if (l.includes("reject") || l === "missing" || l.includes("revision")) return "bad";
  if (l === "archived" || l === "uploaded" || l.includes("coordinator")) return "muted";
  if (l.includes("your signature") || l.includes("for review") || l.includes("changes")) return "violet";
  return "warn";
}
function docStatusLabel(r: Record<string, any>, uid: string) {
  if (r.archived === true) return "Archived";
  if (signingCancelled(r)) return "Request Cancelled";
  const revs = reviewers(r);
  if (!reviewCancelled(r) && revs.some((x) => x.status === "rejected")) return "Review Rejected";
  if (!reviewCancelled(r) && revs.some((x) => uid && x.userId === uid && x.status === "pending")) return "For Review";
  const req = signers(r);
  if (req.length > 0 && req.every((s) => s.status === "signed")) return "Signed";
  if (needsSignature(r, uid, false)) return "Your signature";
  if (req.length > 0) return "Awaiting Signatures";
  if (!reviewCancelled(r) && revs.some((x) => x.status === "pending")) return "For Review";
  if (!reviewCancelled(r) && revs.length > 0 && revs.every((x) => x.status === "reviewed")) return "Reviewed";
  if (text(r.status).toLowerCase() === "approved" && (text(r.requirementId) || r.requirementNumber != null)) return "Reviewed";
  return "Uploaded";
}
function renewalDocs(renewal: Doc | null): RenewalReq[] {
  const docs = renewal?.data.form?.schema?.documents;
  if (Array.isArray(docs) && docs.length > 0) {
    return docs.map((d: any, i: number) => ({
      id: text(d?.id) || String(i + 1),
      title: text(d?.title) || text(d?.label) || `Requirement ${i + 1}`,
      required: d?.required !== false,
    }));
  }
  return RENEWAL_DEFAULTS.map((title, i) => ({ id: String(i + 1), title, required: true }));
}
function isPendingRenewalStatus(status: string) {
  return ["pending", "submitted", "for_review", "for review", "under_review", "for_validation"].includes(status.trim().toLowerCase());
}
function renewalStateOf(renewal: Doc | null): [string, PillTone] {
  if (!renewal) return ["Not submitted", "warn"];
  const s = statusOf(renewal);
  if (s === "approved") return ["Approved", "ok"];
  if (isPendingRenewalStatus(s)) return ["In Coordinator review", "violet"];
  if (["rejected", "revision", "returned"].includes(s)) return ["Needs revision", "bad"];
  return ["Not submitted", "warn"];
}
function applicationPill(m: Doc) {
  const s = statusOf(m);
  if (s === "approved") return <KPill label="Approved" tone="ok" />;
  if (s === "rejected") return <KPill label="Rejected" tone="bad" />;
  if (s === "revision") return <KPill label="Needs changes" tone="violet" />;
  if (text(m.data.approvalStage) === "coordinator") return <KPill label="With the Coordinator" tone="muted" />;
  return <KPill label="Pending" tone="warn" />;
}
function parseSubmittedDocuments(raw: unknown): { requirementId: string; title: string; fileName: string; url: string }[] {
  if (!Array.isArray(raw)) return [];
  return raw.filter((item) => item && typeof item === "object").map((item: any) => ({
    requirementId: text(item.requirementId),
    title: text(item.title) || "Attachment",
    fileName: text(item.fileName),
    url: text(item.url),
  }));
}
function parseRecruitmentRequirements(raw: unknown): { id: string; title: string }[] {
  if (!Array.isArray(raw)) return [];
  return raw.map((item, i) => {
    if (typeof item === "string") return { id: String(i + 1), title: item };
    if (item && typeof item === "object") return { id: text((item as any).id) || String(i + 1), title: text((item as any).title) || text((item as any).name) || `Requirement ${i + 1}` };
    return null;
  }).filter((x): x is { id: string; title: string } => !!x && !!x.title);
}
function validateUrl(url: string) {
  try {
    const parsed = new URL(url);
    return parsed.protocol === "https:" || parsed.protocol === "http:";
  } catch { return false; }
}
async function openAttachment(ref: string) {
  if (!ref) return toast("This document doesn't have a file link.");
  if (!ref.startsWith("https://") && !ref.startsWith(PRIVATE_PREFIX)) return toast("This file link is unavailable.");
  if (!await openFile(ref)) toast("This document couldn't be opened.");
}

// ---- Data Hooks (OrganizationWorkspaceRepository + NotificationScope.Organization) --------------------------------

const peopleCache = new Map<string, Record<string, any>>();
const workspaceCache = new Map<string, WorkspaceState>();

type WorkspaceState = {
  org: Doc | null;
  members: Member[];
  orgDocs: Doc[];
  renewalReqs: Doc[];
  renewals: Doc[];
  ready: Set<string>;
  failed: Set<string>;
};

const EMPTY_WS: WorkspaceState = {
  org: null, members: [], orgDocs: [], renewalReqs: [], renewals: [], ready: new Set(), failed: new Set(),
};

function usePresidentWorkspace(orgId: string) {
  const [state, setState] = useState<WorkspaceState>(() => (orgId && workspaceCache.get(orgId)) || EMPTY_WS);
  const [tick, setTick] = useState(0);

  useEffect(() => {
    if (!orgId) return;
    setState(workspaceCache.get(orgId) ?? EMPTY_WS);
    let alive = true;
    const ready = new Set<string>();
    const failed = new Set<string>();
    let org: Doc | null = null;
    let rawMembers: Doc[] = [];
    let orgDocs: Doc[] = [];
    let renewalReqs: Doc[] = [];
    let renewals: Doc[] = [];

    const emit = () => {
      if (!alive) return;
      const members: Member[] = rawMembers.map((m) => ({ ...m, person: peopleCache.get(text(m.data.studentId)) ?? {} }));
      const next = { org, members, orgDocs, renewalReqs, renewals, ready: new Set(ready), failed: new Set(failed) };
      workspaceCache.set(orgId, next);
      setState(next);
    };

    const loadAll = async () => {
      await Promise.all([
        getDoc(`organizations/${orgId}`).then((d) => {
          ready.add("organization");
          if (d) { org = d; failed.delete("organization"); } else failed.add("organization");
          emit();
        }).catch(() => { ready.add("organization"); failed.add("organization"); emit(); }),

        query("memberships", { where: { organizationId: orgId } }).then(async (rows) => {
          rawMembers = rows;
          ready.add("memberships"); failed.delete("memberships");
          emit();
          const missing = [...new Set(rows.map((r) => text(r.data.studentId)).filter((id) => id && !peopleCache.has(id)))];
          await Promise.all(missing.map(async (id) => {
            const p = await getDoc(`users/${id}`).catch(() => null);
            if (p) peopleCache.set(id, p.data);
          }));
          if (missing.length > 0) emit();
        }).catch(() => { ready.add("memberships"); failed.add("memberships"); emit(); }),

        query("organizationDocuments", { where: { organizationId: orgId } }).then((rows) => {
          orgDocs = rows; ready.add("organizationDocuments"); failed.delete("organizationDocuments"); emit();
        }).catch(() => { ready.add("organizationDocuments"); failed.add("organizationDocuments"); emit(); }),

        query("renewalRequirements", { where: { organizationId: orgId } }).then((rows) => {
          renewalReqs = rows; ready.add("renewalRequirements"); failed.delete("renewalRequirements"); emit();
        }).catch(() => { ready.add("renewalRequirements"); failed.add("renewalRequirements"); emit(); }),

        query("organizationRenewals", { where: { organizationId: orgId } }).then((rows) => {
          renewals = rows; ready.add("organizationRenewals"); failed.delete("organizationRenewals"); emit();
        }).catch(() => { ready.add("organizationRenewals"); failed.add("organizationRenewals"); emit(); }),
      ]);
    };

    void loadAll();
    const timer = window.setInterval(() => { if (document.visibilityState === "visible") void loadAll(); }, 20000);
    return () => { alive = false; window.clearInterval(timer); };
  }, [orgId, tick]);

  const reload = (hard = false) => {
    if (hard) {
      if (orgId) workspaceCache.delete(orgId);
      setState(EMPTY_WS);
    }
    setTick((t) => t + 1);
  };
  const retry = () => reload(!workspaceCache.has(orgId));

  const term = text(state.org?.data.currentAcademicYear);
  const officers = useMemo(() => state.members.filter((m) =>
    statusOf(m) === "approved" && text(m.data.role) === "officer" &&
    (!text(m.data.officerTerm) || !term || normalizedTerm(text(m.data.officerTerm)) === normalizedTerm(term))
  ), [state.members, term]);

  const files: OrgFile[] = useMemo(() => [
    ...state.orgDocs.map((doc): OrgFile => ({ source: "organizationDocuments", doc })),
    ...state.renewalReqs.map((doc): OrgFile => ({ source: "renewalRequirements", doc })),
  ], [state.orgDocs, state.renewalReqs]);

  const renewal = useMemo(() =>
    state.renewals.slice().sort((a, b) => docDate(b) - docDate(a))[0] ?? null,
    [state.renewals]);

  const renewalTerm = useMemo(() => {
    const activeTerm = renewal && statusOf(renewal) !== "approved" ? text(renewal.data.academicYear) : "";
    if (activeTerm) return activeTerm;
    const norm = normalizedTerm(term);
    if (/^\d{4}-\d{4}$/.test(norm)) {
      const start = Number(norm.slice(0, 4)) + 1;
      const end = Number(norm.slice(5)) + 1;
      return `${start}-${end}`;
    }
    return "";
  }, [renewal, term]);

  const packet = useMemo(() => {
    const activeFiles = state.renewalReqs.filter((d) => d.data.archived !== true && text(d.data.academicYear) === renewalTerm);
    return renewalDocs(renewal).map((req, index) => {
      const match = activeFiles
        .filter((d) => (text(d.data.requirementId) === req.id || Number(d.data.requirementNumber) === index + 1) && text(d.data.fileUrl).length > 0)
        .sort((a, b) => docDate(b) - docDate(a))[0] ?? null;
      return { req, file: match };
    });
  }, [state.renewalReqs, renewalTerm, renewal]);

  return { ...state, term, officers, files, renewal, renewalTerm, packet, reload, retry };
}
type Workspace = ReturnType<typeof usePresidentWorkspace>;

function visibleToPresident(d: Doc, uid: string) {
  const type = text(d.data.type).toLowerCase();
  if (type === "organization_access") return false;
  const userId = text(d.data.userId), recipientId = text(d.data.recipientId);
  if (userId && userId !== uid) return false;
  if (recipientId && recipientId !== uid) return false;
  const role = (text(d.data.targetRole) || text(d.data.recipientRole)).toLowerCase();
  return !["student", "member"].includes(role);
}

function useOrgNotifications(orgId: string, uid: string) {
  return useLive(async () => {
    if (!orgId || !uid) return [] as Doc[];
    const [records, dismissedDocs] = await Promise.all([
      query("notifications", { where: { organizationId: orgId } }),
      query(`notificationDismissals/${uid}/items`).catch(() => [] as Doc[]),
    ]);
    const dismissed = new Set(dismissedDocs.map((d) => d.id));
    return records
      .filter((d) => !dismissed.has(d.id) && visibleToPresident(d, uid))
      .filter((d) => !["chat", "message", "messages", "group_message", "direct_message"].includes(text(d.data.type).toLowerCase()))
      .sort((a, b) => (Number(b.data.createdAt ?? 0) || 0) - (Number(a.data.createdAt ?? 0) || 0) || a.id.localeCompare(b.id));
  }, [orgId, uid], 15000);
}

// ---- Shared President UI Chrome -----------------------------------------------------------------------------------

const PRES_TABS: { key: string; label: string; icon: Glyph }[] = [
  { key: "home", label: "Home", icon: I.navHome },
  { key: "applications", label: "Requests", icon: I.navTasks },
  { key: "documents", label: "Documents", icon: I.navDocument },
  { key: "officers", label: "Officers", icon: I.navOfficers },
  { key: "messages", label: "Messages", icon: I.navMessages },
];

function PresidentDock({ orgId, tab }: { orgId: string; tab: string }) {
  const base = `manage/${encodeURIComponent(orgId)}`;
  return (
    <nav className="sh-dock" aria-label="Organization workspace">
      {PRES_TABS.map(({ key, label, icon: Icon }) => {
        const on = tab === key;
        const dest = key === "home" ? base : `${base}/${key}`;
        return (
          <a key={key} href={`#/${dest}`} className={on ? "on" : ""} aria-current={on ? "page" : undefined}>
            <span className="dock-icon"><Icon /></span>
            <span className="dock-label">{label}</span>
          </a>
        );
      })}
    </nav>
  );
}

function PresidentRoleChip({ label, roles, orgId }: { label: string; roles: WorkspaceRole[]; orgId: string }) {
  const [open, setOpen] = useState(false);
  if (roles.length <= 1) return <span className="off-brand-sub">{label}</span>;
  return (<>
    <button type="button" className="sh-chip" aria-haspopup="menu" aria-expanded={open}
      aria-label={`Workspace role: ${label}. Switch workspace role`} onClick={() => setOpen(!open)}>
      <span>{label}</span><I.chevronDown />
    </button>
    {open && (
      <div className="sh-role-scrim" role="presentation" onClick={() => setOpen(false)}>
        <div className="sh-role-menu" role="menu" aria-label="Switch workspace role" onClick={(e) => e.stopPropagation()}>
          <p className="sh-role-title">SWITCH WORKSPACE ROLE</p>
          {roles.map((r) => {
            const on = isCurrentRole(r, "president", orgId);
            return (
              <button key={r.key} type="button" role="menuitemradio" aria-checked={on} className={on ? "on" : ""}
                onClick={() => { setOpen(false); if (!on) go(r.path); }}>
                <span>{r.label}</span>{on && <I.coCheck />}
              </button>
            );
          })}
        </div>
      </div>
    )}
  </>);
}

function OrgBellGem({ orgId, unread }: { orgId: string; unread: number }) {
  return (
    <button type="button" className="sh-bell" onClick={() => go(`manage/${encodeURIComponent(orgId)}/notifications`)}
      aria-label={unread ? `Notifications, ${unread} unread` : "Notifications"}>
      <Gem tone="violet" size={48}><I.bell /></Gem>
      {unread > 0 && <span className="sh-badge" aria-hidden="true">{unread > 99 ? "99+" : unread}</span>}
    </button>
  );
}

function PresidentAvatarButton({ orgId, name, url }: { orgId: string; name: string; url: string }) {
  return (
    <button type="button" className="pres-avatar-btn" onClick={() => go(`manage/${encodeURIComponent(orgId)}/profile`)} aria-label="My profile">
      <span className="pres-avatar-ring">
        <span className="pres-avatar-inner">
          <Face name={name || "President"} id={orgId} url={url} size={36} />
        </span>
      </span>
    </button>
  );
}

function SegmentBar({ filled, total }: { filled: number; total: number }) {
  const count = Math.max(1, total);
  return (
    <div className="k-segments" role="img" aria-label={`${filled} of ${count} requirements uploaded`}>
      {Array.from({ length: count }, (_, i) => <span key={i} className={i < filled ? "k-segment on" : "k-segment"} />)}
    </div>
  );
}

function InfoSheet({ title, body, primary, onClose }: { title: string; body: string; primary?: [string, () => void]; onClose: () => void }) {
  return (
    <div className="k-sheet-scrim" role="presentation" onClick={onClose}>
      <div className="k-sheet" role="dialog" aria-modal="true" aria-label={title} onClick={(e) => e.stopPropagation()}>
        <span className="k-sheet-handle" aria-hidden="true" />
        <h2>{title}</h2><p>{body}</p>
        <div className="k-sheet-actions">
          <button type="button" className="k-button" onClick={onClose}>Close</button>
          {primary && <button type="button" className="k-button primary" onClick={() => { onClose(); primary[1](); }}>{primary[0]}</button>}
        </div>
      </div>
    </div>
  );
}

function ReasonSheet({ title, body, label, hint, shared, confirm, destructive, onCancel, onConfirm }: {
  title: string; body: string; label: string; hint: string; shared: string; confirm: string; destructive: boolean;
  onCancel: () => void; onConfirm: (remarks: string) => void;
}) {
  const [value, setValue] = useState("");
  const [missing, setMissing] = useState(false);
  return (
    <div className="k-sheet-scrim" role="presentation" onClick={onCancel}>
      <div className="k-sheet" role="dialog" aria-modal="true" aria-label={title} onClick={(e) => e.stopPropagation()}>
        <span className="k-sheet-handle" aria-hidden="true" />
        <h2>{title}</h2>
        <p>{body}</p>
        <label className="k-reason-label" htmlFor="pres-reason">{label} (required)</label>
        <textarea id="pres-reason" className="k-reason-field" value={value} maxLength={500} placeholder={hint}
          onChange={(e) => { setValue(e.target.value); if (missing && e.target.value.trim()) setMissing(false); }} />
        <div className="k-reason-foot"><span>{shared}</span><span>{value.length}/500</span></div>
        {missing && <p className="k-reason-err" role="alert"><I.alert /><span>Add a reason before continuing.</span></p>}
        <div className="k-sheet-actions">
          <button type="button" className="k-button" onClick={onCancel}>Cancel</button>
          <button type="button" className={destructive ? "k-button danger-solid" : "k-button primary"} onClick={() => {
            const clean = value.trim();
            if (!clean) { setMissing(true); return; }
            onConfirm(clean);
          }}>{confirm}</button>
        </div>
      </div>
    </div>
  );
}

type ConfirmDecision = {
  command: "approve" | "reject" | "revision" | "message";
  membershipId: string;
  applicant: string;
  remarks: string;
};

function DecisionConfirmDialog({ pending, busy, onCancel, onConfirm }: {
  pending: ConfirmDecision; busy: boolean; onCancel: () => void; onConfirm: () => void;
}) {
  const name = pending.applicant.trim() || "this student";
  const title = pending.command === "approve" ? `Approve ${name}'s application?`
    : pending.command === "reject" ? `Reject ${name}'s application?`
    : pending.command === "revision" ? `Ask ${name} to revise the application?`
    : `Send these remarks to ${name}?`;
  const action = pending.command === "approve" ? "Approve"
    : pending.command === "reject" ? "Reject"
    : pending.command === "revision" ? "Request revision"
    : "Send remarks";
  const remarks = pending.remarks.trim().slice(0, 280);
  return (
    <div className="sh-scrim" role="presentation" onClick={busy ? undefined : onCancel}>
      <div className="sh-dialog" role="dialog" aria-modal="true" aria-label={title} onClick={(e) => e.stopPropagation()}>
        <h2>{title}</h2>
        <p>The student will see this decision and an in-app notification.{remarks ? `\n\nRemarks: "${remarks}"` : ""}</p>
        <div className="sh-dialog-actions">
          <button type="button" className="muted" disabled={busy} onClick={onCancel}>Cancel</button>
          <button type="button" style={pending.command === "reject" ? { color: "#AC3C4E" } : undefined} disabled={busy} onClick={onConfirm}>
            {busy ? "Saving…" : action}
          </button>
        </div>
      </div>
    </div>
  );
}

function SwitchWorkspaceSheet({ roles, currentOrgId, onClose }: { roles: WorkspaceRole[]; currentOrgId: string; onClose: () => void }) {
  const others = roles.filter((r) => !isCurrentRole(r, "president", currentOrgId));
  if (others.length === 0) {
    return <InfoSheet title="Switch workspace" body="This account has no other workspace. President and officer workspaces appear here once they're assigned." onClose={onClose} />;
  }
  const iconOf = (r: WorkspaceRole) => r.workspace === "president" ? <I.building /> : r.workspace === "officer" ? <I.idCard /> : r.workspace === "coordinator" ? <I.shieldLine /> : <I.home />;
  return (
    <div className="k-sheet-scrim" role="presentation" onClick={onClose}>
      <div className="k-sheet" role="dialog" aria-modal="true" aria-label="Switch workspace" onClick={(e) => e.stopPropagation()}>
        <span className="k-sheet-handle" aria-hidden="true" />
        <h2>Switch workspace</h2>
        <div className="k-menu-list">
          {others.map((r) => (
            <button key={r.key} type="button" className="k-menu-item" onClick={() => { onClose(); go(r.path); }}>
              {iconOf(r)}<span>{r.label}</span>
            </button>
          ))}
        </div>
      </div>
    </div>
  );
}

function KSteps({ items }: { items: { kind: StepKind; title: string; detail?: string }[] }) {
  const iconFor = (k: StepKind) => k === "done" ? <I.coCheck /> : k === "now" ? <I.clock /> : k === "todo" ? <I.dashed /> : k === "bad" ? <I.close /> : <I.pen />;
  return (
    <div className="k-card">
      <div className="k-steps">
        {items.map((item, i) => (
          <div key={i} className="k-step">
            <span className={`k-step-icon ${item.kind}`} aria-hidden="true">{iconFor(item.kind)}</span>
            <div className="k-step-copy">
              <strong>{item.title}</strong>
              {item.detail && <small>{item.detail}</small>}
            </div>
          </div>
        ))}
      </div>
    </div>
  );
}

// ---- Main Entry ---------------------------------------------------------------------------------------------------

/** President workspace (#/manage or #/manage/<orgId>/...). */
export function Manage({ route }: { route: string[] }) {
  const { access } = useSession();
  const managed = access?.organizations ?? [];
  const [, rawOrgId, rawSection = "", rawItem = "", rawSub = ""] = route;
  const orgId = rawOrgId ? decodeURIComponent(rawOrgId) : "";
  const section = rawSection || "home";
  const item = rawItem ? decodeURIComponent(rawItem) : "";
  const subItem = rawSub ? decodeURIComponent(rawSub) : "";

  useEffect(() => {
    if (!orgId && managed.length === 1) go(`manage/${encodeURIComponent(managed[0]!.id)}`);
  }, [orgId, managed]);

  if (!orgId) {
    return (
      <div className="president-shell no-dock">
        <div className="sh-page">
          <KHeader title="Your organizations" subtitle="Choose one to manage" back={() => go("home")} />
          {managed.length === 0
            ? <KState icon={I.building} title="No organizations to manage" body="Organization tools appear here when you're a President." action={["Go to Student Home", () => go("home")]} />
            : (
              <KGroup>
                {managed.map((o) => (
                  <KRow key={o.id} lead={<Face name={o.name} id={o.id} size={44} />} title={o.name} meta="President"
                    onClick={() => go(`manage/${encodeURIComponent(o.id)}`)} />
                ))}
              </KGroup>
            )}
        </div>
      </div>
    );
  }

  const allowed = !!access?.coordinator || managed.some((o) => o.id === orgId);
  if (!allowed) {
    return (
      <div className="president-shell no-dock">
        <div className="sh-page">
          <KHeader title="Organization" back={() => go("home")} />
          <KState icon={I.shieldLine} title="You don't manage this organization" body="Only its President can open these tools."
            action={["Go to Student Home", () => go("home")]} />
        </div>
      </div>
    );
  }

  if (section === "files") {
    const base = `manage/${encodeURIComponent(orgId)}`;
    return (
      <DocumentBrowser orgId={orgId} path={route.slice(3).map(decodeURIComponent)} canAdd canDelete staff
        basePath={`${base}/files`} backFallback={`${base}/documents`} />
    );
  }

  return <ManageWorkspace orgId={orgId} section={section} item={item} subItem={subItem} />;
}

// ---- Workspace Shell & Screens ------------------------------------------------------------------------------------

const REQUIRED_SOURCES: Record<string, SourceKey[]> = {
  home: ["memberships", "organizationDocuments", "renewalRequirements", "organizationRenewals"],
  applications: ["memberships"],
  documents: ["organizationDocuments", "renewalRequirements"],
  renewal: ["organizationRenewals", "renewalRequirements"],
  officers: ["memberships"],
  members: ["memberships"],
};

function ManageWorkspace({ orgId, section, item, subItem }: { orgId: string; section: string; item: string; subItem: string }) {
  const { uid, user, profile, memberships, orgs, access, signOut } = useSession();
  const ws = usePresidentWorkspace(orgId);
  const notifFeed = useOrgNotifications(orgId, uid);
  const base = `manage/${encodeURIComponent(orgId)}`;

  const [filter, setFilter] = useState(section === "applications" ? 1 : 0);
  const [search, setSearch] = useState("");
  const [notice, setNotice] = useState<{ title: string; message: string } | null>(null);
  const [reasonSheet, setReasonSheet] = useState<{ command: "reject" | "revision" | "message"; id: string; name: string; first: string } | null>(null);
  const [confirmDecision, setConfirmDecision] = useState<ConfirmDecision | null>(null);
  const [busy, setBusy] = useState(false);
  const [switchOpen, setSwitchOpen] = useState(false);
  const [helpOpen, setHelpOpen] = useState(false);
  const [leaving, setLeaving] = useState(false);

  // Assign officer form state
  const [position, setPosition] = useState("");
  const [officerTerm, setOfficerTerm] = useState("");
  const [posErr, setPosErr] = useState("");
  const [termErr, setTermErr] = useState("");
  const [confirmOfficer, setConfirmOfficer] = useState<{ id: string; position: string; term: string; remove: boolean } | null>(null);
  const renewalInputRef = useRef<HTMLInputElement | null>(null);
  const [pendingReq, setPendingReq] = useState<{ id: string; title: string; index: number } | null>(null);
  const [renewalBusy, setRenewalBusy] = useState("");

  useEffect(() => {
    setFilter(section === "applications" ? 1 : 0);
    setSearch("");
  }, [section, orgId]);

  useEffect(() => {
    if (section === "chat") go(`messages/${encodeURIComponent(orgId)}`);
  }, [section, orgId]);

  const isAppDetail = section === "applications" && !!item;
  const isAssign = section === "officers" && !!item;
  const assignMemberId = section === "officers" ? (item === "assign" ? subItem : item) : "";

  const selectedAssignMember = useMemo(
    () => (isAssign && assignMemberId ? ws.members.find((m) => m.id === assignMemberId && statusOf(m) === "approved") ?? null : null),
    [isAssign, assignMemberId, ws.members],
  );

  useEffect(() => {
    if (!selectedAssignMember) return;
    setPosition(text(selectedAssignMember.data.position));
    setOfficerTerm(text(selectedAssignMember.data.officerTerm) || ws.term);
    setPosErr("");
    setTermErr("");
  }, [selectedAssignMember?.id, ws.term]); // eslint-disable-line react-hooks/exhaustive-deps

  const orgName = text(ws.org?.data.orgName) || orgs.get(orgId)?.name || access?.organizations.find((o) => o.id === orgId)?.name || "Organization";
  const orgCode = orgCodeOf(ws.org, orgName);
  const roles = useMemo(() => workspaceRoles(access, memberships, orgs), [access, memberships, orgs]);
  const brandLabel = ws.org ? `President · ${orgCode || orgName}` : "President workspace";
  const myName = text(profile?.fullName) || "President";
  const myPhoto = text(profile?.profileImageUrl) || text(profile?.avatarUrl);
  const unreadNotifs = (notifFeed.data ?? []).filter((n) => n.data.read !== true).length;

  const back = (fallback: string) => () => (history.length > 1 ? history.back() : go(fallback));

  // Derived collections matching OrganizationWorkspaceModel.kt
  const pendingReview = useMemo(
    () => ws.members.filter((m) => statusOf(m) === "pending" && text(m.data.approvalStage) !== "coordinator"),
    [ws.members],
  );
  const toSign = useMemo(() => ws.files.filter((f) => needsSignature(f.doc.data, uid, false)), [ws.files, uid]);
  const [renLabel, renTone] = renewalStateOf(ws.renewal);
  const renOpen = !!ws.renewalTerm && (renLabel === "Not submitted" || renLabel === "Needs revision");
  const uploadedReqs = ws.packet.filter((x) => !!x.file).length;

  function applicants(f: number, q: string) {
    const key = STATUS_FILTER_KEYS[f] ?? "";
    return ws.members
      .filter((m) => (f === 0 || statusOf(m) === key) && matchesQuery(m, q))
      .sort((a, b) => appliedAt(b) - appliedAt(a));
  }
  function documents(f: number, q: string) {
    return ws.files.filter((file) => {
      const r = file.doc.data;
      return (f === 3 ? r.archived === true : r.archived !== true)
        && (f !== 1 || needsSignature(r, uid, false))
        && (f !== 2 || (!signingCancelled(r) && signers(r).length > 0 && signers(r).every((s) => s.status === "signed")))
        && matchesQuery(file.doc, q);
    }).sort((a, b) => docDate(b.doc) - docDate(a.doc));
  }

  async function submitDecision(pending: ConfirmDecision) {
    if (busy) return;
    setBusy(true);
    toast("Saving changes…");
    try {
      const command = pending.command === "message" ? "message_applicant" : "review_application";
      const decision = pending.command === "approve" ? "approved" : pending.command === "reject" ? "rejected" : "revision";
      await orgWorkflow({
        command,
        organizationId: orgId,
        membershipId: pending.membershipId,
        remarks: pending.command === "approve" ? "" : pending.remarks,
        decision,
      });
      setConfirmDecision(null);
      toast("Saved successfully.");
      ws.retry();
      void notifFeed.reload();
    } catch (e) {
      toast(e instanceof Error && e.message ? e.message : "Could not save. Please try again.");
    } finally {
      setBusy(false);
    }
  }

  function requestOfficerSave(m: Member, remove: boolean) {
    const pos = remove ? "" : position.trim();
    const t = normalizedTerm(officerTerm);
    setPosErr(""); setTermErr("");
    if (!remove && (!pos || pos.length > 80)) { setPosErr("Enter an officer position (up to 80 characters)."); return; }
    if (pos && !validTerm(t)) { setTermErr("Enter an academic year such as 2026-2027."); return; }
    if (pos && SINGLE_HOLDER.includes(normPos(pos))) {
      const holder = ws.officers.find((o) => o.id !== m.id && normPos(text(o.data.position)) === normPos(pos));
      if (holder) { setPosErr(`${personName(holder) || "Another member"} already holds this position. End their term first.`); return; }
    }
    setConfirmOfficer({ id: m.id, position: pos, term: t, remove });
  }

  async function submitOfficerChange() {
    if (!confirmOfficer || busy) return;
    setBusy(true);
    toast("Saving changes…");
    try {
      await orgWorkflow({
        command: "assign_officer",
        organizationId: orgId,
        membershipId: confirmOfficer.id,
        position: confirmOfficer.position,
        term: confirmOfficer.term,
      });
      setConfirmOfficer(null);
      toast("Saved successfully.");
      ws.retry();
      go(`${base}/officers`);
    } catch (e) {
      toast(e instanceof Error && e.message ? e.message : "Could not save. Please try again.");
    } finally {
      setBusy(false);
    }
  }

  const pageKey = isAppDetail ? "application" : isAssign ? "assign" : section === "post" ? "posts" : section === "org-profile" ? "orgProfile" : section;
  const skipWsLoad = ["profile", "settings", "notifications", "posts", "forms"].includes(pageKey);
  const requiredSources = [...(REQUIRED_SOURCES[pageKey] ?? (pageKey === "application" ? ["memberships"] : pageKey === "assign" ? ["memberships"] : [])), "organization"];
  const ready = ws.failed.size === 0 && requiredSources.every((s) => ws.ready.has(s));
  const dataFailed = !skipWsLoad && requiredSources.some((s) => ws.failed.has(s));
  const dataLoading = !skipWsLoad && !dataFailed && requiredSources.some((s) => !ws.ready.has(s));
  const skeletonKind: SkeletonVariant = pageKey === "home" ? "home"
    : pageKey === "orgProfile" ? "org"
    : pageKey === "forms" ? "form"
    : ["application", "assign", "renewal"].includes(pageKey) ? "detail"
    : "list";

  const activeApp = isAppDetail ? ws.members.find((m) => m.id === item) ?? null : null;
  const hasDecisionBar = isAppDetail && !!activeApp && ["pending", "revision"].includes(statusOf(activeApp)) && text(activeApp.data.approvalStage) !== "coordinator";
  const hideDock = ["profile", "settings", "renewal", "notifications", "posts", "members", "orgProfile", "forms"].includes(pageKey) || isAppDetail || isAssign;
  const dockTab = pageKey === "application" ? "applications" : pageKey === "assign" ? "officers" : pageKey === "renewal" ? "documents" : pageKey;

  async function handleRenewalUpload(file: File | undefined, req: { id: string; title: string; index: number } | null) {
    if (!file || !req || !ws.renewalTerm || renewalBusy) return;
    setRenewalBusy(`Uploading ${req.title}…`);
    try {
      const url = await uploadCloudinary(file, `kayara/renewal/${orgId}/${ws.renewalTerm}`);
      const docId = crypto.randomUUID();
      await commit([{
        op: "set",
        path: `renewalRequirements/${docId}`,
        data: {
          organizationId: orgId,
          organizationName: orgName,
          academicYear: ws.renewalTerm,
          requirementId: req.id,
          requirementNumber: req.index + 1,
          requirementName: req.title,
          fileName: file.name,
          fileUrl: url,
          uploadedBy: uid,
          uploadedAt: serverTimestamp(),
          archived: false,
        },
      }]);
      toast(`${req.title} uploaded.`);
      ws.reload();
    } catch (e) {
      toast(e instanceof Error && e.message ? e.message : "Upload failed. Try again.");
    } finally {
      setRenewalBusy("");
      setPendingReq(null);
    }
  }

  async function submitRenewalPacket() {
    if (!ws.renewalTerm || renewalBusy) return;
    setRenewalBusy("Submitting renewal packet…");
    try {
      const renPath = ws.renewal ? ws.renewal.path : `organizationRenewals/${orgId}_${ws.renewalTerm}`;
      await commit([{
        op: "set",
        path: renPath,
        merge: true,
        data: {
          organizationId: orgId,
          organizationName: orgName,
          academicYear: ws.renewalTerm,
          status: "pending",
          submittedBy: uid,
          submittedAt: serverTimestamp(),
          updatedAt: serverTimestamp(),
        },
      }]);
      toast("Renewal packet submitted for Coordinator review.");
      ws.reload();
    } catch (e) {
      toast(e instanceof Error && e.message ? e.message : "Could not submit renewal. Try again.");
    } finally {
      setRenewalBusy("");
    }
  }

  // ---- Screen Body ----
  let body: ReactNode = null;

  if (dataFailed) {
    body = (
      <KState icon={I.wifiOff} title="Organization data couldn't load"
        body="Check your connection, then try again. Counts stay hidden until the data loads, so nothing shows a false zero."
        action={["Try again", ws.retry]} />
    );
  } else if (dataLoading) {
    body = <SmartSkeleton loading variant={skeletonKind} />;
  } else if (pageKey === "home") {
    const first = text(profile?.firstName) || myName.trim().split(/\s+/)[0] || "President";
    const oldestPending = pendingReview.reduce((max, m) => Math.max(max, daysAgo(appliedAt(m))), 0);
    const approvedCount = ws.members.filter((m) => statusOf(m) === "approved").length;
    const actionItems: { key: string; bold: boolean; text: string }[] = [];
    if (pendingReview.length > 0) actionItems.push({ key: "app", bold: true, text: plural(pendingReview.length, "application") });
    if (toSign.length > 0) actionItems.push({ key: "sig", bold: true, text: plural(toSign.length, "signature") });
    if (renOpen) actionItems.push({ key: "ren", bold: false, text: "your renewal packet" });

    body = (<>
      <div className="sh-hero">
        <img className="sh-hero-soft" src="/assets/campus-entrance.jpg" alt="" />
        <img className="sh-hero-photo" src="/assets/campus-entrance.jpg" alt="" />
        <div className="sh-hero-copy">
          <p className="sh-hero-eyebrow">{eyebrow(ws.term)}</p>
          <h2>{greeting()}, {first}</h2>
          <p>{actionItems.length === 0 ? "Nothing needs you right now." : <>Waiting for you: {actionItems.map((it, i) => (
            <span key={it.key}>{i > 0 && (i === actionItems.length - 1 ? " and " : ", ")}{it.bold ? <strong>{it.text}</strong> : it.text}</span>
          ))}.</>}</p>
        </div>
      </div>

      <KSection title="Needs your action" />
      {actionItems.length === 0 ? (
        <KState icon={I.checkCircleLine} title="You're all caught up" body="New applications, signature requests and renewal reminders appear here." />
      ) : (
        <KGroup gap={20}>
          {pendingReview.length > 0 && (() => {
            const oldestMs = pendingReview.reduce((min, m) => {
              const t = appliedAt(m);
              return t > 0 && (min === 0 || t < min) ? t : min;
            }, 0);
            const waited = daysAgo(oldestMs);
            const waitText = waited < 0 ? "" : waited === 0 ? "Arrived today" : `Oldest waiting ${plural(waited, "day")}`;
            return (
              <KRow lead={<Gem tone="green" size={42}><I.userCheck /></Gem>}
                title="Membership applications"
                meta={waited >= 7 ? <span className="k-warn-inline"><I.clock />{waitText}</span> : waitText}
                trail={<span className="k-count-badge">{pendingReview.length}</span>}
                onClick={() => go(`${base}/applications`)} />
            );
          })()}
          {toSign.length > 0 && (
            <KRow lead={<Gem tone="violet" size={42}><I.pen /></Gem>}
              title="Documents to sign"
              meta={toSign.map((f) => text(f.doc.data.fileName) || text(f.doc.data.requirementName)).filter(Boolean).join(", ")}
              trail={<span className="k-count-badge">{toSign.length}</span>}
              onClick={() => {
                const one = toSign.length === 1 ? toSign[0]! : null;
                if (one) go(`doc/${one.source}/${encodeURIComponent(one.doc.id)}`);
                else go(`${base}/documents`);
              }} />
          )}
          {renOpen && (
            <KRow lead={<Gem tone="orange" size={42}><I.refresh /></Gem>}
              title="Renewal packet"
              meta={`AY ${ws.renewalTerm} · ${renLabel}`}
              trail={<KPill label={`${uploadedReqs} of ${ws.packet.length}`} tone="warn" />}
              onClick={() => go(`${base}/renewal`)} />
          )}
        </KGroup>
      )}

      <KSection title="Tools" trailing={<span className="k-section-sub">Run your organization</span>} />
      <div className="pres-tools">
        <button type="button" className="pres-tool sh-glass" onClick={() => go(`${base}/posts`)}>
          <Gem tone="orange" size={50}><I.megaphone /></Gem>
          <strong>Posts</strong><small>Share updates</small>
        </button>
        <button type="button" className="pres-tool sh-glass" onClick={() => go(`orgs/${encodeURIComponent(orgId)}/events`)}>
          <Gem tone="rose" size={50}><I.calendar /></Gem>
          <strong>Activities</strong><small>Plan events</small>
        </button>
        <button type="button" className="pres-tool sh-glass" onClick={() => go(`${base}/forms`)}>
          <Gem tone="violet" size={50}><I.clipboard /></Gem>
          <strong>Membership form</strong><small>Questions &amp; files</small>
        </button>
        <button type="button" className="pres-tool sh-glass" onClick={() => go(`${base}/org-profile`)}>
          <Gem tone="blue" size={50}><I.sliders /></Gem>
          <strong>Org profile</strong><small>Name, logo, cover</small>
        </button>
        <button type="button" className="pres-tool sh-glass" onClick={() => go(`${base}/files`)}>
          <Gem tone="green" size={50}><I.folder /></Gem>
          <strong>Files</strong><small>Upload &amp; sign</small>
        </button>
        <button type="button" className="pres-tool sh-glass" onClick={() => go("home")}>
          <Gem tone="teal" size={50}><I.home /></Gem>
          <strong>Student Home</strong><small>Your student view</small>
        </button>
      </div>

      <KSection title="This term" trailing={ws.term ? <span className="k-section-sub">AY {ws.term}</span> : undefined} />
      <div className="pres-metrics">
        <button type="button" className="pres-metric sh-raised" onClick={() => go(`${base}/members`)}>
          <div className="pres-metric-top"><span>Members</span><KTile icon={I.users} tone="violet" size={32} /></div>
          <span className="pres-metric-val">{approvedCount}</span>
          <span className="pres-metric-sub">Approved members</span>
        </button>
        <button type="button" className="pres-metric sh-raised" onClick={() => go(`${base}/officers`)}>
          <div className="pres-metric-top"><span>Officers</span><KTile icon={I.idCard} tone="blue" size={32} /></div>
          <span className="pres-metric-val">{ws.officers.length}</span>
          <span className="pres-metric-sub">{ws.term ? `AY ${ws.term}` : "Current term"}</span>
        </button>
        <button type="button" className="pres-metric sh-raised" onClick={() => go(`${base}/applications`)}>
          <div className="pres-metric-top"><span>Pending applications</span><KTile icon={I.inbox} tone="orange" size={32} /></div>
          <span className="pres-metric-val">{pendingReview.length}</span>
          <span className="pres-metric-sub">
            {pendingReview.length === 0 ? "None waiting" : oldestPending >= 7 ? `Oldest waiting ${oldestPending} days` : "None older than a week"}
          </span>
        </button>
        <button type="button" className="pres-metric sh-raised" onClick={() => go(`${base}/renewal`)}>
          <div className="pres-metric-top"><span>Renewal</span><KTile icon={I.refresh} tone="green" size={32} /></div>
          <span className="pres-metric-val">{ws.renewalTerm ? `${uploadedReqs}/${ws.packet.length}` : "—"}</span>
          <span className="pres-metric-sub">{ws.renewalTerm ? renLabel : "No renewal open"}</span>
        </button>
      </div>
    </>);
  } else if (pageKey === "applications") {
    const pendingView = filter === 1;
    const rows = applicants(filter, search).slice().sort((a, b) => pendingView ? appliedAt(a) - appliedAt(b) : appliedAt(b) - appliedAt(a));
    const narrowed = !!search.trim() || !pendingView;
    body = (<>
      {rows.length === 0 ? (
        <KState icon={I.userCheck} title={narrowed ? "No requests match" : "No applications waiting"}
          body={search.trim() ? `Nothing matches “${search.trim()}” in this view.` : narrowed ? "No requests match this filter or search." : "New membership applications from students appear here."}
          action={narrowed ? ["Show pending", () => { setFilter(1); setSearch(""); }] : undefined} />
      ) : (<>
        <p className="off-list-count">{plural(rows.length, "application")}{pendingView ? " · oldest first" : ""}</p>
        <KGroup gap={20}>
          {rows.map((m) => {
            const name = personName(m), at = appliedAt(m), waited = daysAgo(at), age = agoText(at);
            const isWarn = statusOf(m) === "pending" && waited >= 7;
            const infoLine = [schoolIdOf(m), courseOf(m)].filter(Boolean).join(" · ");
            const hasFiles = parseSubmittedDocuments(m.data.submittedDocuments).length > 0;
            return (
              <KRow key={m.id} lead={<Face name={name} id={m.id} url={photoOf(m)} size={40} />} title={name}
                meta={<>
                  {infoLine && <>{infoLine}<br /></>}
                  {isWarn ? <span className="k-warn-inline"><I.clock />Waiting {waited} days</span> : age ? `Applied ${age}` : ""}
                  {hasFiles && (infoLine || age ? " · Files attached" : "Files attached")}
                </>}
                trail={applicationPill(m)} below
                onClick={() => go(`${base}/applications/${encodeURIComponent(m.id)}`)} />
            );
          })}
        </KGroup>
      </>)}
      <KSection title="Application setup" />
      <KGroup gap={8}>
        <KRow lead={<KTile icon={I.clipboard} tone="slate" />} title="Membership form" meta="Questions and files applicants see"
          onClick={() => go(`${base}/forms`)} />
        <KRow lead={<KTile icon={I.file} tone="slate" />} title="Campus forms & documents" meta="Published campus forms and templates"
          onClick={() => go(`${base}/forms?campus=1`)} />
      </KGroup>
    </>);
  } else if (pageKey === "application") {
    if (!activeApp) {
      body = <KState icon={I.info} title="This application is unavailable" body="It may have been withdrawn or already decided. Go back to Requests." />;
    } else {
      const m = activeApp;
      const name = personName(m), first = name.split(/\s+/)[0] || "Student";
      const s = statusOf(m);
      const form = (m.data.form && typeof m.data.form === "object" ? m.data.form : null) as Record<string, any> | null;
      const settings = (form?.settings && typeof form.settings === "object" ? form.settings : null) as Record<string, any> | null;
      const versionNum = typeof form?.version === "number" ? Math.trunc(form.version) : null;
      const formTitle = [text(form?.title) || (form ? "Membership Application" : ""), versionNum != null ? `version ${versionNum}` : ""].filter(Boolean).join(" · ");
      const awaitingCoordinator = text(m.data.approvalStage) === "coordinator";
      const needsCoordinator = settings?.requiresCoordinatorApproval === true;
      const at = appliedAt(m), appliedLabel = mediumDate(at);
      const reason = text(m.data.managerMessage) || text(m.data.rejectionReason);

      const steps: { kind: StepKind; title: string; detail?: string }[] = [
        { kind: "done", title: "Application sent", detail: [appliedLabel, formTitle].filter(Boolean).join(" · ") },
      ];
      if (awaitingCoordinator) {
        steps.push({ kind: "done", title: "Approved by the President" });
        steps.push({ kind: "now", title: "Coordinator decision", detail: "This form needs the Coordinator after the President." });
      } else if (s === "pending") {
        steps.push({ kind: "now", title: "Your review", detail: "Approve, reject or ask for changes below." });
      } else if (s === "revision") {
        steps.push({ kind: "warn", title: "Sent back for changes", detail: `Waiting for ${first} to resubmit.` });
      } else if (s === "approved") {
        steps.push({ kind: "done", title: "Approved" });
      } else {
        steps.push({ kind: "bad", title: "Rejected" });
      }
      if (needsCoordinator && !awaitingCoordinator && (s === "pending" || s === "revision")) {
        steps.push({ kind: "todo", title: "Coordinator decision", detail: "This form needs the Coordinator after your approval." });
      }
      steps.push(s === "approved"
        ? { kind: "done", title: "Member", detail: `${first} can use the members chat and activities.` }
        : { kind: "todo", title: "Becomes a member", detail: needsCoordinator ? "After the Coordinator approves." : "After your approval." });

      const googleFormUrl = text(form?.googleFormUrl);
      const answers = Array.isArray(m.data.answerSummary) ? m.data.answerSummary.filter((a: any) => a && typeof a === "object") : [];
      const files = parseSubmittedDocuments(m.data.submittedDocuments);
      const required = form ? [] : parseRecruitmentRequirements(ws.org?.data.recruitmentRequirements);

      body = (<>
        <div className="k-card">
          <div className="k-identity-row">
            <Face name={name} id={m.id} url={photoOf(m)} size={48} />
            <span>
              <strong>{name}</strong>
              <small>{[schoolIdOf(m), courseOf(m), yearOf(m), emailOf(m)].filter(Boolean).join(" · ")}</small>
            </span>
          </div>
          <div className="k-meta-flow">
            {applicationPill(m)}
            <span className="k-meta-fact"><I.clock />{appliedLabel ? `Applied ${appliedLabel}` : "Applied"}</span>
          </div>
        </div>

        {reason && (s === "revision" || s === "rejected") && (
          <KNote warn>{`${s === "rejected" ? "Reason: " : "Requested changes: "}${reason}`}</KNote>
        )}

        {text(m.data.applicationNote) && (<>
          <KSection title="Applicant's note" />
          <p className="k-prose">{text(m.data.applicationNote)}</p>
        </>)}

        {answers.length > 0 && (<>
          <KSection title="Answers" trailing={versionNum != null ? <span className="k-section-sub">Version {versionNum}</span> : undefined} />
          <KGroup gap={20}>
            {answers.map((ans: any, i: number) => (
              <div key={i} className="k-answer-row">
                <small>{text(ans.label)}</small>
                <p>{text(ans.answer) || "No answer"}</p>
              </div>
            ))}
          </KGroup>
        </>)}

        <KSection title="Attachments" />
        {files.length === 0 && required.length === 0 ? (
          <KNote warn>No files are attached to this application.</KNote>
        ) : (
          <KGroup gap={20}>
            {required.length > 0 ? required.map((req) => {
              const file = files.find((f) => f.requirementId === req.id && !!f.url);
              return (
                <KRow key={req.id} lead={<KTile icon={I.paperclip} tone="slate" />} title={req.title} meta={file?.fileName}
                  trail={<KPill label={file ? "Uploaded" : "Missing"} tone={file ? "ok" : "warn"} />}
                  onClick={file ? () => void openAttachment(file.url) : undefined} />
              );
            }) : files.map((file, i) => (
              <KRow key={`${file.url}-${i}`} lead={<KTile icon={I.paperclip} tone="slate" />} title={file.title} meta={file.fileName}
                onClick={() => void openAttachment(file.url)} />
            ))}
          </KGroup>
        )}

        {googleFormUrl && validateUrl(googleFormUrl) && (<>
          <KSection title="Google Form application" />
          <KNote>The applicant reports submitting the Google Form. Check their response and match their university email or Student ID before approving.</KNote>
          <KGroup gap={20}>
            <KRow lead={<KTile icon={I.external} tone="blue" />} title="Open application form" meta="The published form used for this request."
              onClick={() => window.open(googleFormUrl, "_blank", "noopener,noreferrer")} />
            <KRow lead={<KTile icon={I.clipboard} tone="slate" />} title="Manage Google Forms" meta="Open your form's Responses tab to review the submission."
              onClick={() => window.open("https://docs.google.com/forms", "_blank", "noopener,noreferrer")} />
          </KGroup>
        </>)}

        <KSection title="Progress" />
        <KSteps items={steps} />

        <button type="button" className="k-button pres-full-btn"
          onClick={() => setReasonSheet({ command: "message", id: m.id, name, first })}>
          <I.message />Message applicant
        </button>
        <p className="off-fine">Messages go to the student&apos;s private notifications.</p>
      </>);
    }
  } else if (pageKey === "documents") {
    const docs = documents(filter, search);
    const narrowed = filter !== 0 || !!search.trim();
    body = (<>
      {filter === 0 && !search.trim() && !!ws.renewalTerm && (
        <div className="k-card">
          <div className="k-identity-row">
            <KTile icon={I.refresh} tone="orange" />
            <span className="k-identity-body"><strong>AY {ws.renewalTerm} renewal</strong><small>{uploadedReqs} of {ws.packet.length} uploaded</small></span>
            <span className="k-identity-trail"><KPill label={renLabel} tone={renTone} /></span>
          </div>
          <div style={{ margin: "2px 0 14px" }}><SegmentBar filled={uploadedReqs} total={ws.packet.length} /></div>
          <div className="pres-card-action">
            <button type="button" className="k-button" onClick={() => go(`${base}/renewal`)}>Open renewal packet</button>
          </div>
        </div>
      )}

      {docs.length === 0 ? (
        <KState icon={I.file} title={narrowed ? "No documents match" : "No documents yet"}
          body={narrowed ? "Try another filter or search." : "Use Upload & manage files to add one."}
          action={narrowed ? ["Show all documents", () => { setFilter(0); setSearch(""); }] : undefined} />
      ) : (<>
        <p className="off-list-count">{plural(docs.length, "document")}</p>
        <KGroup gap={20}>
          {docs.map((f) => {
            const r = f.doc.data;
            const label = docStatusLabel(r, uid);
            return (
              <KRow key={f.doc.path} lead={<KTile icon={I.file} tone="violet" />}
                title={text(r.fileName) || text(r.requirementName) || "Submitted document"}
                meta={joinMeta(f.source === "renewalRequirements" ? "Renewal" : text(r.documentCategory) || "Organization document", text(r.academicYear))}
                trail={<KPill label={label} tone={statusTone(label)} />} below
                onClick={() => go(`doc/${f.source}/${encodeURIComponent(f.doc.id)}`)} />
            );
          })}
        </KGroup>
      </>)}

      <KGroup gap={8}>
        <KRow lead={<KTile icon={I.folder} tone="slate" />} title="Browse folders &amp; upload" meta="Organize folders, upload files, and request signatures"
          onClick={() => go(`${base}/files`)} />
        {narrowed && !!ws.renewalTerm && (
          <KRow lead={<KTile icon={I.refresh} tone="slate" />} title="Renewal packet" meta={`AY ${ws.renewalTerm}`}
            onClick={() => go(`${base}/renewal`)} />
        )}
      </KGroup>
    </>);
  } else if (pageKey === "renewal") {
    if (!ws.renewalTerm) {
      body = <KState icon={I.refresh} title="No renewal is open" body="The Coordinator opens renewals for each academic year." />;
    } else {
      const uploadedFiles = ws.packet.map((x) => x.file).filter((f): f is Doc => !!f);
      const missing = ws.packet.filter((x) => !x.file && x.req.required);
      const unsigned = uploadedFiles.filter((f) => !signingCancelled(f.data) && signers(f.data).some((s) => s.status !== "signed"));
      const signedCount = uploadedFiles.length - unsigned.length;
      const feedback = text(ws.renewal?.data.rejectionReason);
      const warnParts = [
        missing.length > 0 ? `upload ${plural(missing.length, "requirement")}` : "",
        unsigned.length > 0 ? `collect signatures on ${plural(unsigned.length, "document")}` : "",
      ].filter(Boolean);
      const triggerUpload = (req: { id: string; title: string }, index: number) => {
        if (renewalBusy) return;
        setPendingReq({ id: req.id, title: req.title, index });
        renewalInputRef.current?.click();
      };

      body = (<>
        <div className="k-card">
          <div className="k-identity-row">
            <Face name={orgName} id={orgId} url={text(ws.org?.data.avatarUrl)} size={48} code={orgCode} />
            <span><strong>{orgName}</strong><small>Renewing for AY {ws.renewalTerm}</small></span>
          </div>
          <div className="k-meta-flow">
            <KPill label={renLabel} tone={renTone} />
            {uploadedFiles.length > 0 && (
              <KPill label={`${signedCount}/${uploadedFiles.length} signed`} tone={unsigned.length === 0 ? "ok" : "violet"} dot={false} />
            )}
          </div>
          <div className="pres-renewal-head">
            <span>Requirements uploaded</span>
            <strong>{uploadedReqs} of {ws.packet.length}</strong>
          </div>
          <SegmentBar filled={uploadedReqs} total={ws.packet.length} />
        </div>

        {feedback && <KNote warn>{`Review feedback: ${feedback}`}</KNote>}

        <KSection title="Requirements" trailing={renOpen && missing.length > 0 ? <span className="k-section-sub">Tap a row to upload</span> : undefined} />
        <KGroup gap={20}>
          {ws.packet.map(({ req, file }, index) => !file ? (
            <KRow key={req.id} lead={<KTile icon={I.dashed} tone="slate" />} title={req.title}
              meta={req.required ? "Not uploaded yet · tap to upload" : "Optional · tap to upload"}
              trail={<KPill label={renOpen ? "Upload" : "Missing"} tone={req.required ? "warn" : "muted"} />} below
              onClick={renOpen ? () => triggerUpload(req, index) : undefined} />
          ) : (
            <KRow key={req.id} lead={<KTile icon={I.coCheck} tone="green" />} title={req.title}
              meta={text(file.data.fileName)}
              trail={<KPill label={docStatusLabel(file.data, uid)} tone={statusTone(docStatusLabel(file.data, uid))} />} below
              onClick={() => go(`doc/renewalRequirements/${encodeURIComponent(file.id)}`)} />
          ))}
        </KGroup>

        {renOpen && warnParts.length > 0 && (
          <KNote warn>{`Before submitting, ${warnParts.join(" and ")}.`}</KNote>
        )}

        {renOpen ? (
          <button type="button" className="k-button primary pres-full-btn" disabled={!!renewalBusy}
            onClick={() => {
              if (missing.length > 0) {
                const firstIdx = ws.packet.findIndex((x) => !x.file && x.req.required);
                triggerUpload(missing[0]!.req, Math.max(0, firstIdx));
              } else {
                void submitRenewalPacket();
              }
            }}>
            <I.coCheck />{renewalBusy || (missing.length === 0 ? "Submit renewal" : `Upload ${missing[0]!.req.title}`)}
          </button>
        ) : (
          <KNote>{renLabel === "Approved" ? "This renewal was approved." : "Submitted. The Coordinator reviews the packet and can ask for a revision."}</KNote>
        )}
        <p className="off-fine">Submitting needs every required file and every requested organization signature. Signatures can be added in any order.</p>
      </>);
    }
  } else if (pageKey === "officers") {
    const list = ws.officers.slice().sort((a, b) => officerRank(text(a.data.position), true) - officerRank(text(b.data.position), true));
    const history = ws.members.flatMap((m) => {
      const h = m.data.officerHistory;
      return Array.isArray(h) ? h.filter((x) => x && typeof x === "object").map((x: any) => ({ m, h: x })) : [];
    }).sort((a, b) => (Number(b.h.assignedAt ?? 0) || 0) - (Number(a.h.assignedAt ?? 0) || 0)).slice(0, 12);

    body = (<>
      <KSection title="Current officers"
        trailing={(
          <button type="button" className="pres-inline-btn" onClick={() => go(`${base}/officers/assign`)}>
            <I.plus />Assign officer
          </button>
        )} />
      {list.length === 0 ? (
        <KState icon={I.users} title="No officers yet" body="Assign approved members to positions for this academic year."
          action={["Assign officer", () => go(`${base}/officers/assign`)]} />
      ) : (
        <KGroup gap={12}>
          {list.map((m) => {
            const name = personName(m), isSelf = text(m.data.studentId) === uid;
            const pos = text(m.data.position) || "Officer";
            const t = text(m.data.officerTerm);
            return (
              <KRow key={m.id} lead={<Face name={name} id={m.id} url={photoOf(m)} size={40} />}
                title={`${name}${isSelf ? " (You)" : ""}`}
                meta={t ? `AY ${t}` : "Current term"}
                trail={<KPill label={pos} tone="violet" dot={false} />}
                onClick={() => go(`${base}/officers/${encodeURIComponent(m.id)}`)} />
            );
          })}
        </KGroup>
      )}
      <p className="off-fine" style={{ marginBottom: 20 }}>
        The Coordinator assigns the President. Officers must be approved members; ending a term removes access to officer documents and the officers chat.
      </p>

      <KSection title="Change history" />
      {history.length === 0 ? (
        <p className="k-prose">No officer changes recorded yet.</p>
      ) : (
        <KGroup gap={20}>
          {history.map(({ m, h }, i) => {
            const pos = text(h.position), termVal = text(h.term);
            const at = Number(h.assignedAt ?? 0) || 0;
            return (
              <KRow key={`${m.id}-${i}`} lead={<KTile icon={I.clock} tone={pos ? "violet" : "slate"} />}
                title={`${personName(m)}${pos ? ` · ${pos}` : " · position ended"}`}
                meta={joinMeta(termVal && termVal !== "null" ? `AY ${termVal}` : "", mediumDate(at))}
                trail={<KPill label={pos ? "Assigned" : "Ended"} tone={pos ? "ok" : "muted"} dot={false} />} />
            );
          })}
        </KGroup>
      )}

      <KGroup gap={8}>
        <KRow lead={<KTile icon={I.users} tone="slate" />} title="Members" meta="Approved members and membership requests"
          onClick={() => go(`${base}/members`)} />
      </KGroup>
    </>);
  } else if (pageKey === "assign") {
    if (!selectedAssignMember) {
      const approved = ws.members.filter((m) => statusOf(m) === "approved" && matchesQuery(m, search))
        .sort((a, b) => personName(a).toLowerCase().localeCompare(personName(b).toLowerCase()));
      body = approved.length === 0 ? (
        <KState icon={I.search} title="No approved members match" body="Only approved members can be officers. Try another name, school ID or email." />
      ) : (<>
        <p className="off-list-count">Choose an approved member · {plural(approved.length, "member")}</p>
        <KGroup gap={20}>
          {approved.map((m) => {
            const name = personName(m);
            const pos = text(m.data.role) === "officer" ? text(m.data.position) : "";
            return (
              <KRow key={m.id} lead={<Face name={name} id={m.id} url={photoOf(m)} size={40} />} title={name}
                meta={joinMeta(schoolIdOf(m), courseOf(m))}
                trail={pos ? <KPill label={pos} tone="violet" dot={false} /> : undefined}
                onClick={() => go(`${base}/officers/${encodeURIComponent(m.id)}`)} />
            );
          })}
        </KGroup>
      </>);
    } else {
      const m = selectedAssignMember;
      const name = personName(m), officer = text(m.data.role) === "officer";
      const positionChoices = [
        "Vice President",
        "Secretary",
        "Treasurer",
        "Auditor",
        "Public Information Officer",
        "Business Manager",
        "Representative",
        "Committee Member",
      ];
      const termChoices = [...new Set([ws.term, ws.renewalTerm].filter((x) => !!x && validTerm(normalizedTerm(x))))];
      body = (<>
        <div className="k-card">
          <div className="k-identity-row" style={{ marginBottom: 0 }}>
            <Face name={name} id={m.id} url={photoOf(m)} size={48} />
            <span className="k-identity-body"><strong>{name}</strong><small>{joinMeta(schoolIdOf(m), courseOf(m))}</small></span>
            <span className="k-identity-trail"><KPill label={officer ? text(m.data.position) || "Officer" : "Approved member"} tone={officer ? "violet" : "ok"} /></span>
          </div>
        </div>

        <div className="k-field">
          <label className="k-field-label" htmlFor="pres-pos">Position</label>
          <div className="pres-quick-chips" role="group" aria-label="Suggested officer positions">
            {positionChoices.map((opt) => {
              const takenBy = SINGLE_HOLDER.includes(normPos(opt))
                ? ws.officers.find((o) => o.id !== m.id && normPos(text(o.data.position)) === normPos(opt))
                : undefined;
              const on = normPos(position) === normPos(opt);
              return (
                <button key={opt} type="button"
                  className={`pres-quick-chip${on ? " on" : ""}${takenBy ? " taken" : ""}`}
                  onClick={() => { setPosition(opt); if (posErr) setPosErr(""); }}>
                  {opt}{takenBy ? " · taken" : ""}
                </button>
              );
            })}
          </div>
          <input id="pres-pos" className="k-input" value={position} maxLength={80} placeholder="Or enter custom position"
            onChange={(e) => { setPosition(e.target.value); if (posErr) setPosErr(""); }} />
          {posErr && <p className="k-field-err" role="alert"><I.alert /><span>{posErr}</span></p>}
          <p className="k-field-note">One person per position, except representatives and committee members.</p>
        </div>

        <div className="k-field">
          <label className="k-field-label" htmlFor="pres-term">Academic year</label>
          {termChoices.length > 0 && (
            <div className="pres-quick-chips" role="group" aria-label="Academic year suggestions">
              {termChoices.map((tOpt) => (
                <button key={tOpt} type="button"
                  className={`pres-quick-chip${normalizedTerm(officerTerm) === normalizedTerm(tOpt) ? " on" : ""}`}
                  onClick={() => { setOfficerTerm(tOpt); if (termErr) setTermErr(""); }}>
                  AY {tOpt}
                </button>
              ))}
            </div>
          )}
          <input id="pres-term" className="k-input" value={officerTerm} placeholder="YYYY-YYYY" inputMode="numeric"
            onChange={(e) => { setOfficerTerm(e.target.value); if (termErr) setTermErr(""); }} />
          {termErr && <p className="k-field-err" role="alert"><I.alert /><span>{termErr}</span></p>}
          <p className="k-field-note">{ws.term ? `The current academic year is ${ws.term}.` : "Use the format 2026-2027."}</p>
        </div>

        <KNote>The position applies to this organization and academic year. The member is notified and can open the Officer workspace. President access is assigned separately by the Coordinator.</KNote>

        <div className="pres-form-actions">
          <button type="button" className="k-button primary" disabled={busy} onClick={() => requestOfficerSave(m, false)}>
            <I.coCheck />{officer ? "Save position" : "Assign officer"}
          </button>
          {officer && (
            <button type="button" className="k-button danger" disabled={busy} onClick={() => requestOfficerSave(m, true)}>
              End term
            </button>
          )}
        </div>
      </>);
    }
  } else if (pageKey === "messages") {
    body = (<>
      <KGroup gap={12}>
        {(filter === 0 || filter === 1) && (
          <KRow lead={<Face name={orgName} id={orgId} url={text(ws.org?.data.avatarUrl)} size={40} code={orgCode} />}
            title="Members" meta={[orgName, "All approved members"].filter(Boolean).join(" · ")}
            onClick={() => go(`messages/${encodeURIComponent(orgId)}`)} />
        )}
        {(filter === 0 || filter === 2) && (
          <KRow lead={<KTile icon={I.idCard} tone="blue" />}
            title="Officers & management" meta="Current officers and the President"
            onClick={() => go(`messages/officers_${encodeURIComponent(orgId)}`)} />
        )}
        {(filter === 0 || filter === 3) && (
          <KRow lead={<KTile icon={I.users} tone="violet" />}
            title="Coordinator & Organization Managers" meta="The Coordinator and every organization's President"
            onClick={() => go("messages/admins_all")} />
        )}
      </KGroup>
      <p className="off-fine">Univia uses group conversations only: members, officers, and the Coordinator with organization managers.</p>
    </>);
  } else if (pageKey === "profile") {
    const studentSchoolId = text(profile?.studentId);
    const email = user?.email ?? text(profile?.email);
    const copyId = async () => { try { await navigator.clipboard.writeText(studentSchoolId); toast("School ID copied"); } catch { /* unavailable */ } };
    body = (<>
      <div className="k-card k-identity">
        <div className="k-identity-top">
          <button type="button" className="k-avatar" onClick={() => go("profile/photo")} aria-label="Change profile photo">
            <span className="k-avatar-ring" /><span className="k-avatar-gap" />
            <span className="k-avatar-face">{initials(myName)}{myPhoto && <img src={myPhoto} alt="" />}</span>
            <span className="k-avatar-badge"><I.camera /></span>
          </button>
          <div className="k-identity-copy">
            <h2>{myName}</h2>
            <div className="k-flow">
              {studentSchoolId && <button type="button" className="k-id-chip" onClick={() => void copyId()} aria-label={`School ID ${studentSchoolId}. Copy`}>{studentSchoolId}<I.copy /></button>}
              {email && <span className="k-email">{email}</span>}
            </div>
            <div className="k-flow tags">
              <KPill label="President" tone="violet" dot={false} />
              <KPill label={orgCode || orgName} tone="outline" dot={false} />
            </div>
          </div>
        </div>
        <hr />
        <div className="k-facts">
          <div className="k-fact violet" aria-label={`Active term: ${ws.term || "Not set"}`}><I.calendar /><span><small>Active term</small><strong>{ws.term || "Not set"}</strong></span></div>
          <div className="k-fact blue" aria-label="Access level: Org manager"><I.shieldLine /><span><small>Access level</small><strong>Org manager</strong></span></div>
        </div>
      </div>

      <KSection title="Workspace" />
      <KGroup gap={20}>
        <KRow lead={<KTile icon={I.building} tone="violet" />}
          title={<span className="k-title-with-pill">Switch workspace<KPill label="Active" tone="ok" dot={false} /></span>}
          meta={joinMeta(orgName, "President")} onClick={() => setSwitchOpen(true)} />
        <KRow lead={<KTile icon={I.home} tone="blue" />} title="Student Home" meta="Your own memberships and applications" onClick={() => go("home")} />
        <KRow lead={<KTile icon={I.shieldLine} tone="green" />} title="Organization profile" meta="Name, logo, cover photo and recruitment"
          onClick={() => go(`${base}/org-profile`)} />
      </KGroup>

      <KSection title="Account & app" />
      <KGroup gap={20}>
        <KRow lead={<KTile icon={I.sliders} tone="slate" />} title="Settings" meta="App settings, notifications and password"
          onClick={() => go(`${base}/settings`)} />
        <KRow lead={<KTile icon={I.help} tone="slate" />} title="Help & support" onClick={() => setHelpOpen(true)} />
      </KGroup>

      <KSection title="Login" />
      <KGroup gap={8}>
        <KRow lead={<KTile icon={I.logout} tone="rose" />} title="Sign out" danger chevron={false}
          meta={email ? `Signed in as ${email}` : undefined} onClick={() => setLeaving(true)} />
      </KGroup>
    </>);
  } else if (pageKey === "settings") {
    const email = user?.email ?? text(profile?.email);
    body = (<>
      <KSection title="App settings" />
      <KGroup gap={14}>
        <KRow lead={<KTile icon={I.bell} tone="violet" />} title="Notifications" meta="Choose which alerts Univia can send"
          onClick={() => toast("This device cannot open that settings page.")} />
        <KRow lead={<KTile icon={I.sliders} tone="blue" />} title="Permissions & storage" meta="Camera, photos and storage for Univia"
          onClick={() => toast("This device cannot open that settings page.")} />
      </KGroup>
      <p className="off-fine" style={{ marginBottom: 20 }}>Both open your phone&apos;s settings for Univia. Essential account security emails are sent either way.</p>
      {email && (<>
        <KSection title="Account" />
        <KGroup gap={20}>
          <KRow lead={<KTile icon={I.shieldLine} tone="slate" />} title="Change password" meta={`We'll email a reset link to ${email}`}
            onClick={() => go("profile/password")} />
        </KGroup>
      </>)}
      <KSection title="About" />
      <KGroup gap={0}>
        <div className="k-kv-row"><span>App</span><strong>Univia</strong></div>
        <div className="k-kv-row"><span>Version</span><strong>1.1</strong></div>
        <div className="k-kv-row"><span>Campus</span><strong>BISU Balilihan Campus</strong></div>
      </KGroup>
    </>);
  } else if (pageKey === "notifications") {
    body = <PresidentNotifications orgId={orgId} orgName={orgName} ws={ws} feed={notifFeed}
      onApprove={(appId, applicantName) => setConfirmDecision({ command: "approve", membershipId: appId, applicant: applicantName, remarks: "" })} />;
  } else if (pageKey === "posts") {
    body = <PresidentPosts orgId={orgId} orgName={orgName} ws={ws} onBack={back(base)} />;
  } else if (pageKey === "members") {
    body = <PresidentMembers orgId={orgId} ws={ws} search={search} filter={filter} onReset={() => { setFilter(0); setSearch(""); }} />;
  } else if (pageKey === "orgProfile") {
    body = <PresidentOrgProfile orgId={orgId} ws={ws} />;
  } else if (pageKey === "forms") {
    body = <PresidentForms orgId={orgId} orgName={orgName} />;
  }

  const showSearch = !dataLoading && !dataFailed && ["applications", "documents", "assign", "members"].includes(pageKey) && !selectedAssignMember;
  const searchHint = pageKey === "documents" ? "Search documents" : "Search name, school ID or email";

  const chipItems: [string, number | null][] = (dataLoading || dataFailed) ? [] : pageKey === "applications"
    ? (["Pending", "Needs changes", "Approved", "Rejected", "All"].map((l, i) => [l, ready ? applicants(REQUEST_ORDER[i]!, "").length : null]))
    : pageKey === "documents"
    ? (["All", "To sign", "Signed", "Archived"].map((l, i) => [l, ready ? documents(i, "").length : null]))
    : pageKey === "messages"
    ? [["All", null], ["Members", null], ["Officers", null], ["Coordinator", null]]
    : pageKey === "members"
    ? (["All", "Officers", "Pending"].map((l, i) => [
        l,
        ready ? ws.members.filter((m) => i === 0 ? statusOf(m) === "approved" : i === 1 ? ws.officers.includes(m) : statusOf(m) === "pending").length : null,
      ]))
    : [];

  const chipSelected = pageKey === "applications" ? Math.max(0, REQUEST_ORDER.indexOf(filter as typeof REQUEST_ORDER[number])) : filter;
  const chooseChip = (i: number) => setFilter(pageKey === "applications" ? REQUEST_ORDER[i]! : i);

  const headerActions = (
    <span className="pres-hdr-actions">
      {pageKey === "documents" && (
        <button type="button" className="pres-icon-btn" aria-label="Upload & manage files"
          onClick={() => go(`${base}/files`)}>
          <I.plus />
        </button>
      )}
      {pageKey === "officers" && (
        <button type="button" className="pres-icon-btn" aria-label="Assign officer" onClick={() => go(`${base}/officers/assign`)}>
          <I.plus />
        </button>
      )}
      <OrgBellGem orgId={orgId} unread={unreadNotifs} />
      <PresidentAvatarButton orgId={orgId} name={myName} url={myPhoto} />
    </span>
  );

  return (
    <div className={hideDock ? "president-shell no-dock" : "president-shell"}>
      <div className={pageKey === "posts" ? "sh-page pres-posts-page" : hasDecisionBar ? "sh-page with-bar" : "sh-page"}>
        {pageKey === "home" && (
          <div className="off-brand">
            <img src="/assets/univia-logo.png" alt="" />
            <div className="off-brand-copy">
              <h1>Univia</h1>
              <PresidentRoleChip label={brandLabel} roles={roles} orgId={orgId} />
            </div>
            <OrgBellGem orgId={orgId} unread={unreadNotifs} />
            <PresidentAvatarButton orgId={orgId} name={myName} url={myPhoto} />
          </div>
        )}
        {pageKey === "applications" && <KHeader title="Requests" subtitle="Review membership applications from students." actions={headerActions} />}
        {pageKey === "documents" && <KHeader title="Documents" subtitle="Files, signature requests and the renewal packet." actions={headerActions} />}
        {pageKey === "officers" && <KHeader title="Officers" subtitle="Assign approved members to positions for the academic year." actions={headerActions} />}
        {pageKey === "messages" && <KHeader title="Messages" subtitle="Members, officers, and the Coordinator with organization managers." actions={headerActions} />}
        {pageKey === "application" && <KHeader title="Application" back={back(`${base}/applications`)} detail />}
        {pageKey === "assign" && <KHeader title="Assign officer" subtitle={selectedAssignMember ? undefined : "Choose an approved member, then a position and academic year."} back={back(`${base}/officers`)} detail />}
        {pageKey === "renewal" && <KHeader title="Renewal packet" back={back(`${base}/documents`)} detail />}
        {pageKey === "profile" && (
          <KHeader title="My profile" back={back(base)}
            actions={<button type="button" className="k-button k-edit" onClick={() => go("profile/edit")} aria-label="Edit profile"><I.pen />Edit</button>} />
        )}
        {pageKey === "settings" && <KHeader title="Settings" back={back(`${base}/profile`)} detail />}
        {pageKey === "members" && <KHeader title="Members" subtitle={`${orgName} · Approved members and requests`} back={back(base)} detail />}
        {pageKey === "orgProfile" && (
          <KHeader title="Org profile" subtitle={orgName} back={back(base)} detail
            actions={<button type="button" className="pres-inline-btn" onClick={() => go(`orgs/${encodeURIComponent(orgId)}`)}>Public view</button>} />
        )}
        {pageKey === "forms" && <KHeader title="Membership form" subtitle={orgName} back={back(base)} detail />}

        <input ref={renewalInputRef} type="file" accept=".pdf,.doc,.docx,.xls,.xlsx,.ppt,.pptx,.jpg,.jpeg,.png,.txt" hidden
          onChange={(e) => { const f = e.target.files?.[0]; e.target.value = ""; void handleRenewalUpload(f, pendingReq); }} />

        {showSearch && (
          <div className="off-search-wrap">
            <div className="k-search with-icon">
              <I.search />
              <input value={search} onChange={(e) => setSearch(e.target.value)} placeholder={searchHint} aria-label={searchHint} />
            </div>
          </div>
        )}
        {chipItems.length > 0 && <KChips items={chipItems} selected={chipSelected} onChoose={chooseChip} />}

        <div key={pageKey} className="k-reveal">{body}</div>
      </div>

      {hasDecisionBar && activeApp && (() => {
        const name = personName(activeApp), first = name.split(/\s+/)[0] || "Student";
        const form = (activeApp.data.form && typeof activeApp.data.form === "object" ? activeApp.data.form : null) as Record<string, any> | null;
        const allowRevisions = form?.settings?.allowRevisions !== false;
        return (
          <div className="k-decision">
            <div className="k-decision-row">
              <button type="button" className="k-button danger" disabled={busy}
                onClick={() => setReasonSheet({ command: "reject", id: activeApp.id, name, first })}>Reject</button>
              {allowRevisions && (
                <button type="button" className="k-button wide-btn" disabled={busy}
                  onClick={() => setReasonSheet({ command: "revision", id: activeApp.id, name, first })}>Request changes</button>
              )}
              <button type="button" className="k-button primary" disabled={busy}
                onClick={() => setConfirmDecision({ command: "approve", membershipId: activeApp.id, applicant: name, remarks: "" })}>
                <I.coCheck />Approve
              </button>
            </div>
          </div>
        );
      })()}

      {!hideDock && <PresidentDock orgId={orgId} tab={dockTab} />}

      {notice && <Notice title={notice.title} message={notice.message} onClose={() => setNotice(null)} />}
      {reasonSheet && (
        <ReasonSheet
          title={reasonSheet.command === "reject" ? `Reject ${reasonSheet.name}?` : reasonSheet.command === "revision" ? "Request changes?" : `Message ${reasonSheet.name}`}
          body={reasonSheet.command === "reject" ? `${reasonSheet.first} is notified with your reason.` : reasonSheet.command === "revision" ? `${reasonSheet.first} can fix the form and resubmit with their earlier answers.` : `Your message goes to ${reasonSheet.first}'s private notifications.`}
          label={reasonSheet.command === "reject" ? "Reason for rejection" : reasonSheet.command === "revision" ? "Requested changes" : "Message"}
          hint={reasonSheet.command === "reject" ? "Explain why this application is rejected" : reasonSheet.command === "revision" ? "List what needs to change" : "Write your remarks"}
          shared={reasonSheet.command === "message" ? "Only this applicant sees it." : "Shared with the applicant."}
          confirm={reasonSheet.command === "message" ? "Send message" : "Continue"}
          destructive={reasonSheet.command === "reject"}
          onCancel={() => setReasonSheet(null)}
          onConfirm={(remarks) => {
            const target = reasonSheet;
            setReasonSheet(null);
            setConfirmDecision({ command: target.command, membershipId: target.id, applicant: target.name, remarks });
          }} />
      )}
      {confirmDecision && (
        <DecisionConfirmDialog pending={confirmDecision} busy={busy} onCancel={() => setConfirmDecision(null)}
          onConfirm={() => void submitDecision(confirmDecision)} />
      )}
      {confirmOfficer && (
        <div className="sh-scrim" role="presentation" onClick={busy ? undefined : () => setConfirmOfficer(null)}>
          <div className="sh-dialog" role="dialog" aria-modal="true"
            aria-label={confirmOfficer.remove ? "Remove this officer position?" : `Assign ${confirmOfficer.position}?`}
            onClick={(e) => e.stopPropagation()}>
            <h2>{confirmOfficer.remove ? "Remove this officer position?" : `Assign ${confirmOfficer.position}?`}</h2>
            <p>This changes the member&apos;s officer position for this organization. Manager permissions are unchanged.</p>
            <div className="sh-dialog-actions">
              <button type="button" className="muted" disabled={busy} onClick={() => setConfirmOfficer(null)}>Cancel</button>
              <button type="button" disabled={busy} onClick={() => void submitOfficerChange()}>{busy ? "Saving…" : "Confirm"}</button>
            </div>
          </div>
        </div>
      )}
      {switchOpen && <SwitchWorkspaceSheet roles={roles} currentOrgId={orgId} onClose={() => setSwitchOpen(false)} />}
      {helpOpen && (
        <InfoSheet title="Help & support" onClose={() => setHelpOpen(false)}
          body="Review membership applications in Requests, request and record signatures in Documents, assign officers in Officers, and submit the renewal packet from Documents. Organization access is assigned by the Coordinator." />
      )}
      {leaving && (
        <div className="sh-scrim" role="presentation" onClick={() => setLeaving(false)}>
          <div className="sh-dialog" role="dialog" aria-modal="true" aria-label="Sign out of Univia?" onClick={(e) => e.stopPropagation()}>
            <h2>Sign out of Univia?</h2><p>You can sign back in with your existing account.</p>
            <div className="sh-dialog-actions">
              <button type="button" className="muted" onClick={() => setLeaving(false)}>Cancel</button>
              <button type="button" onClick={() => { setLeaving(false); void signOut(); }}>Sign out</button>
            </div>
          </div>
        </div>
      )}
    </div>
  );
}

// ---- President Notifications (AdminNotificationsFragment + NotificationScreens) ---------------------------------

type NotifKind = "POSTS" | "APPROVALS" | "DOCUMENTS" | "UPDATES";
const NOTIF_KINDS: [NotifKind, string, Glyph, Tone][] = [
  ["POSTS", "Posts", I.megaphone, "violet"],
  ["APPROVALS", "Roles & approvals", I.userCheck, "green"],
  ["DOCUMENTS", "Documents", I.file, "orange"],
  ["UPDATES", "Updates", I.bell, "slate"],
];
function notifKindOf(type: string): NotifKind {
  const t = type.trim().toLowerCase();
  if (["announcement", "announcements", "announcement_reminder", "organization_post", "post", "comment"].includes(t)) return "POSTS";
  if (["membership_application", "membership", "signup", "resubmission", "organization_access", "position", "membership_removed", "organization_application", "renewal", "application", "officer"].includes(t)) return "APPROVALS";
  if (["document", "document_signature", "document_review", "document_review_result"].includes(t)) return "DOCUMENTS";
  return "UPDATES";
}
function notifIconOf(n: Doc, uid: string): [Glyph, Tone] {
  const t = text(n.data.type).toLowerCase();
  if (["organization_access", "position", "officer"].includes(t)) return [I.shieldLine, "orange"];
  if (["membership_removed", "warning"].includes(t)) return [I.alert, "rose"];
  if (t === "renewal") return [I.refresh, "green"];
  if (t === "document_signature") return [I.pen, "orange"];
  if (t === "success") return [I.checkCircleLine, "green"];
  if (t === "membership_application" && text(n.data.userId) !== uid && text(n.data.studentId) !== uid) return [I.userCheck, "blue"];
  const k = NOTIF_KINDS.find(([key]) => key === notifKindOf(t))!;
  return [k[2], k[3]];
}
const startOfDay = (ms: number) => { const d = new Date(ms); d.setHours(0, 0, 0, 0); return d.getTime(); };
const daysBetween = (at: number, now: number) => Math.round((startOfDay(now) - startOfDay(at)) / DAY);
function shortNotifDate(at: number) {
  const d = new Date(at);
  const md = `${d.toLocaleDateString("en-US", { month: "short" })} ${String(d.getDate()).padStart(2, "0")}`;
  return d.getFullYear() === new Date().getFullYear() ? md : `${md}, ${d.getFullYear()}`;
}
function noticeTime(at: number) {
  if (at <= 0) return "";
  const mins = Math.floor((Date.now() - at) / 60000), days = daysBetween(at, Date.now());
  if (mins < 1) return "Just now";
  if (mins < 60 && days === 0) return `${mins}m ago`;
  if (days === 0) return `${Math.floor(mins / 60)}h ago`;
  if (days === 1) return "Yesterday";
  if (days < 7) return `${days}d ago`;
  return shortNotifDate(at);
}
const notifGroupLabel = (at: number) => at <= 0 ? "Earlier" : daysBetween(at, Date.now()) < 7 ? "Recent"
  : `Earlier · ${(() => { const s = shortNotifDate(at); return s.includes(",") ? s : `${s}, ${new Date(at).getFullYear()}`; })()}`;

function PresidentNotifications({ orgId, orgName, ws, feed, onApprove }: {
  orgId: string; orgName: string; ws: Workspace; feed: ReturnType<typeof useOrgNotifications>;
  onApprove: (appId: string, applicantName: string) => void;
}) {
  const { uid } = useSession();
  const base = `manage/${encodeURIComponent(orgId)}`;
  const [filter, setFilter] = useState("ALL");
  const [busy, setBusy] = useState(false);
  const [options, setOptions] = useState<Doc | null>(null);
  const [info, setInfo] = useState<Doc | null>(null);
  const [hidden, setHidden] = useState<Set<string>>(new Set());
  const [readLocal, setReadLocal] = useState<Set<string>>(new Set());
  const press = useRef(0);

  const items = (feed.data ?? []).filter((n) => !hidden.has(n.path));
  const isRead = (n: Doc) => n.data.read === true || readLocal.has(n.path);
  const unread = items.filter((n) => !isRead(n)).length;
  const kinds = NOTIF_KINDS.filter(([k]) => items.some((n) => notifKindOf(text(n.data.type)) === k));
  const keys = ["ALL", "UNREAD", ...kinds.map(([k]) => k)];
  const selected = Math.max(0, keys.indexOf(filter));
  const shown = items.filter((n) => keys[selected] === "ALL" ? true : keys[selected] === "UNREAD" ? !isRead(n) : notifKindOf(text(n.data.type)) === keys[selected]);
  const at = (n: Doc) => Number(n.data.createdAt ?? 0) || 0;
  const groups: [string, Doc[]][] = [];
  shown.slice().sort((a, b) => at(b) - at(a) || a.id.localeCompare(b.id)).forEach((n) => {
    const label = notifGroupLabel(at(n));
    const g = groups.find((x) => x[0] === label);
    if (g) g[1].push(n); else groups.push([label, [n]]);
  });

  const pendingMap = useMemo(() => {
    const map = new Map<string, Member>();
    ws.members.filter((m) => statusOf(m) === "pending").forEach((m) => map.set(m.id, m));
    return map;
  }, [ws.members]);

  async function markRead(list: Doc[]) {
    const todo = list.filter((n) => !isRead(n));
    if (todo.length === 0) return;
    setReadLocal((s) => new Set([...s, ...todo.map((n) => n.path)]));
    await Promise.all(todo.map((n) => updateDoc(n.path, { read: true }).catch(() => undefined)));
  }
  async function markAll() { setBusy(true); await markRead(items); setBusy(false); void feed.reload(); }
  function open(n: Doc) {
    void markRead([n]);
    const type = text(n.data.type).toLowerCase();
    const ref = text(n.data.referenceId) || text(n.data.membershipId) || text(n.data.renewalId) || text(n.data.postId);
    const org = text(n.data.organizationId) || orgId;
    if (DOCUMENT_TYPES.has(type) && DOCUMENT_PATH.test(ref)) go(`doc/${ref}`);
    else if (APPLICATION_TYPES.has(type) && text(n.data.userId) !== uid && text(n.data.studentId) !== uid) {
      if (ref) go(`${base}/applications/${encodeURIComponent(ref)}`); else go(`${base}/applications`);
    } else if (type === "renewal") go(`${base}/renewal`);
    else if (type === "comment" || type === "post") go(`orgs/${encodeURIComponent(org)}`);
    else if (type === "announcement") go(`${base}/posts`);
    else setInfo(n);
  }
  async function remove(list: Doc[]) {
    setOptions(null);
    setHidden((s) => new Set([...s, ...list.map((n) => n.path)]));
    try {
      await commit(list.map((n) => ({ op: "set" as const, path: `notificationDismissals/${uid}/items/${n.id}`, data: { dismissedAt: serverTimestamp() }, merge: true })));
    } catch { toast("Couldn't delete. Try again."); setHidden(new Set()); }
    void feed.reload();
  }

  return (<>
    <div className="k-header n-header">
      <button type="button" className="k-back" onClick={() => (history.length > 1 ? history.back() : go(base))} aria-label="Back"><I.coBack /></button>
      <span className="n-titles"><h1>Notifications</h1>{unread > 0 && <span className="n-unread">{unread} unread</span>}</span>
      <button type="button" className="k-button n-mark" disabled={busy || unread === 0} onClick={() => void markAll()}><I.checkDouble />{busy ? "Marking…" : "Mark all read"}</button>
    </div>
    {feed.error && !feed.data ? (
      <KState icon={I.wifiOff} title="Notifications couldn't load" body="Check your connection and try again." action={["Try again", () => void feed.reload()]} />
    ) : !feed.data ? (
      <p className="k-loading">Loading notifications…</p>
    ) : (<>
      {items.length > 0 && <KChips items={[["All", items.length], ["Unread", unread], ...kinds.map(([, l]) => [l, null] as [string, null])]} selected={selected} onChoose={(i) => setFilter(keys[i]!)} />}
      {items.length === 0 ? <KState icon={I.bell} title="You're all caught up" body={`Updates for ${orgName} appear here.`} />
        : shown.length === 0 && keys[selected] === "UNREAD" ? <KState icon={I.checkDouble} title="No unread notifications" body="You've read everything. Choose All to see earlier notifications." />
        : shown.length === 0 ? <KState icon={I.inbox} title="Nothing here" body="No notifications match this filter." />
        : (<>
          {groups.map(([label, list], gi) => (
            <section key={label} className={gi > 0 ? "n-group spaced" : "n-group"}>
              <p className="n-group-label"><span>{label.toUpperCase()}</span><span>{list.length === 1 ? "1 item" : `${list.length} items`}</span></p>
              {list.map((n) => {
                const [G, tone] = notifIconOf(n, uid), fresh = !isRead(n), time = noticeTime(at(n));
                const type = text(n.data.type).toLowerCase();
                const ref = text(n.data.referenceId) || text(n.data.membershipId);
                const isPersonal = text(n.data.userId) === uid || text(n.data.studentId) === uid;
                const pendingMember = APPLICATION_TYPES.has(type) && !isPersonal ? pendingMap.get(ref) : undefined;
                return (
                  <div key={n.path} className="n-card-wrap">
                    <div role="button" tabIndex={0} className={fresh ? "n-card unread" : "n-card"}
                      onClick={() => open(n)}
                      onKeyDown={(e) => { if (e.key === "Enter" || e.key === " ") { e.preventDefault(); open(n); } }}
                      onContextMenu={(e) => { e.preventDefault(); setOptions(n); }}
                      onTouchStart={() => { press.current = window.setTimeout(() => setOptions(n), 550); }}
                      onTouchEnd={() => window.clearTimeout(press.current)} onTouchMove={() => window.clearTimeout(press.current)}>
                      <KTile icon={G} tone={tone} size={44} />
                      <span className="n-body">
                        <span className="n-top"><strong>{text(n.data.title) || "Notification"}</strong>{time && <span className="n-time">{time}</span>}{fresh && <i className="n-dot" aria-hidden="true" />}</span>
                        {text(n.data.message) && <span className="n-message">{text(n.data.message)}</span>}
                        {pendingMember && (
                          <span className="n-inline" onClick={(e) => e.stopPropagation()}>
                            <button type="button" className="k-button primary" onClick={() => { void markRead([n]); onApprove(ref, personName(pendingMember)); }}>Approve</button>
                            <button type="button" className="k-button" onClick={() => { void markRead([n]); go(`${base}/applications/${encodeURIComponent(ref)}`); }}>Review</button>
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

// ---- Posts & Composer ---------------------------------------------------------------------------------------------

function PresidentPosts({ orgId, orgName, ws, onBack }: { orgId: string; orgName: string; ws: Workspace; onBack: () => void }) {
  const { uid, profile, orgs, memberships } = useSession();
  const [mode, setMode] = useState<"compose" | "published">("compose");
  const [kind, setKind] = useState<(typeof POST_KINDS)[number]>(POST_KINDS[0]);
  const [filterIdx, setFilterIdx] = useState(0);
  const [body, setBody] = useState("");
  const [photos, setPhotos] = useState<{ file: File; preview: string }[]>([]);
  const [busy, setBusy] = useState("");
  const [problem, setProblem] = useState("");
  const [publishedOk, setPublishedOk] = useState(false);
  const [sheet, setSheet] = useState<"audience" | "preview" | null>(null);
  const fileRef = useRef<HTMLInputElement | null>(null);
  const textareaRef = useRef<HTMLTextAreaElement | null>(null);
  const posts = useLive(() => query("posts", { where: { organizationId: orgId }, orderBy: "createdAt", desc: true, limit: 30 }), [orgId]);

  useEffect(() => () => photos.forEach((p) => URL.revokeObjectURL(p.preview)), [photos]);
  useEffect(() => {
    if (!sheet) return;
    const onKey = (e: KeyboardEvent) => { if (e.key === "Escape") setSheet(null); };
    window.addEventListener("keydown", onKey);
    return () => window.removeEventListener("keydown", onKey);
  }, [sheet]);

  const orgPhoto = orgs.get(orgId)?.avatarUrl || text(ws.org?.data.avatarUrl) || text(ws.org?.data.logoUrl) || text(ws.org?.data.profileImageUrl);
  const authorName = text(profile?.fullName);
  const readyToPublish = !busy && (body.trim().length > 0 || photos.length > 0);
  const mappedPosts = useMemo(() => (posts.data ?? []).map(toPost), [posts.data]);
  const filterKeys = ["all", "announcement", "event", "update"] as const;
  const counts = useMemo(() => {
    const c = { announcement: 0, event: 0, update: 0 };
    mappedPosts.forEach((p) => {
      const k = p.category.trim().toLowerCase();
      if (k === "announcement" || k === "event" || k === "update") c[k] += 1;
    });
    return c;
  }, [mappedPosts]);
  const filteredPosts = useMemo(() => {
    const key = filterKeys[filterIdx] ?? "all";
    if (key === "all") return mappedPosts;
    return mappedPosts.filter((p) => p.category.trim().toLowerCase() === key);
  }, [mappedPosts, filterIdx]);

  function addFiles(fileList: FileList | null) {
    const incoming = [...(fileList ?? [])].filter((f) => f.type.startsWith("image/")).slice(0, Math.max(0, 10 - photos.length));
    if (!incoming.length) return;
    setPhotos((prev) => [...prev, ...incoming.map((file) => ({ file, preview: URL.createObjectURL(file) }))]);
  }

  function insertTemplate() {
    if (busy) return;
    const skeleton = kind.template;
    setBody((prev) => {
      if (!prev.trim()) return skeleton;
      if (prev.length + skeleton.length + 2 > 2000) return prev;
      return `${prev}\n\n${skeleton}`;
    });
    requestAnimationFrame(() => textareaRef.current?.focus());
  }

  async function publish(e?: FormEvent) {
    e?.preventDefault();
    const content = body.trim();
    if (!content && photos.length === 0) { setProblem("Write something or add a photo."); return; }
    setProblem("");
    setSheet(null);
    const postId = crypto.randomUUID();
    try {
      const urls: string[] = [];
      for (const [i, p] of photos.entries()) {
        setBusy(`Uploading photo ${i + 1} of ${photos.length}…`);
        urls.push(await uploadCloudinary(p.file, `kayara/posts/${postId}`));
      }
      setBusy("Publishing…");
      const fullName = text(profile?.fullName) || "Admin";
      await commit([{
        op: "set",
        path: `posts/${postId}`,
        data: {
          postType: urls.length ? "photo" : "text", posterName: fullName, posterRole: "admin", organizationId: orgId, organizationName: orgName,
          avatarInitials: initials(fullName), avatarColorStart: "#3B176A", avatarColorEnd: "#7C3AED", audience: "everyone", category: kind.key,
          textContent: urls.length ? "" : content, caption: urls.length ? content : "", imageUrls: urls, likeCount: 0, createdBy: uid, createdAt: serverTimestamp(),
        },
      }]);
      const preview = content.length > 80 ? content.slice(0, 80) + "..." : content;
      const ids = [...new Set(ws.members.filter((m) => statusOf(m) === "approved").map((m) => text(m.data.studentId)).filter(Boolean))];
      for (let i = 0; i < ids.length; i += 400) {
        await commit(ids.slice(i, i + 400).map((sid) => ({
          op: "set" as const,
          path: `notifications/${crypto.randomUUID()}`,
          data: {
            userId: sid, title: `${orgName} posted`, message: preview || `${orgName} shared a new post.`, type: "organization_post",
            organizationId: orgId, organizationName: orgName, referenceId: postId, read: false, createdAt: serverTimestamp(),
          },
        }))).catch(() => undefined);
      }
      setBody(""); setPhotos([]);
      setPublishedOk(true);
      setMode("published");
      setFilterIdx(0);
      toast("Post published.");
      void posts.reload();
    } catch (err) {
      setProblem(err instanceof Error ? err.message : "Couldn't publish. Try again.");
    } finally { setBusy(""); }
  }

  function KindIcon({ k }: { k: (typeof POST_KINDS)[number]["key"] }) {
    if (k === "event") return <I.calendar />;
    if (k === "update") return <I.layers />;
    return <I.megaphone />;
  }

  return (<>
    <header className="pres-post-header">
      <button type="button" className="pres-post-back" onClick={() => (mode === "compose" ? setMode("published") : onBack())} aria-label="Back">
        <I.coBack />
      </button>
      <h1 className="pres-post-title">{mode === "compose" ? "Create post" : "Organization posts"}</h1>
      {mode === "compose" ? (
        <button type="button" className={readyToPublish ? "k-button primary pres-publish-btn ready" : "k-button pres-publish-btn idle"}
          disabled={!readyToPublish} onClick={() => void publish()}>
          <span>{busy || "Publish"}</span>
          <I.send />
        </button>
      ) : (
        <button type="button" className="k-button primary pres-newpost-btn" onClick={() => { setPublishedOk(false); setMode("compose"); }}>
          <I.plus />
          <span>New post</span>
        </button>
      )}
    </header>

    <div className="pres-mode-switch" role="tablist" aria-label="Posting view">
      <button type="button" role="tab" aria-selected={mode === "compose"} className={mode === "compose" ? "pres-mode-tab on" : "pres-mode-tab"}
        onClick={() => { setPublishedOk(false); setMode("compose"); }}>Create post</button>
      <button type="button" role="tab" aria-selected={mode === "published"} className={mode === "published" ? "pres-mode-tab on" : "pres-mode-tab"}
        onClick={() => setMode("published")}>
        {mappedPosts.length > 0 ? `Published (${mappedPosts.length})` : "Published"}
      </button>
    </div>

    <input ref={fileRef} type="file" accept="image/*" multiple hidden onChange={(e) => { addFiles(e.target.files); e.target.value = ""; }} />

    {mode === "compose" ? (
      <form onSubmit={(e) => void publish(e)}>
        <div className="pres-composer-id">
          <div className="pres-ringed-wrap" aria-label={`${orgName}, official organization`}>
            <div className="pres-ringed-avatar">
              <div className="pres-ringed-inner">
                <Face name={orgName} id={orgId} url={orgPhoto} size={50} />
              </div>
            </div>
            <span className="pres-ring-check" aria-hidden="true"><I.coCheck /></span>
          </div>
          <div className="pres-id-meta">
            <p className="pres-id-org">{orgName}</p>
            <p className="pres-id-role">{authorName ? `${authorName} · President` : "President"}</p>
            <button type="button" className="pres-audience-pill" onClick={() => setSheet("audience")}>
              <I.globe />
              <span>Campus feed · Everyone on Univia</span>
              <I.chevronDown className="pres-chev" />
            </button>
          </div>
        </div>

        <div className="pres-kind-row" role="radiogroup" aria-label="Post type">
          {POST_KINDS.map((k) => {
            const on = k.key === kind.key;
            return (
              <button key={k.key} type="button" role="radio" aria-checked={on}
                className={on ? "pres-kind-pill on" : "pres-kind-pill"} onClick={() => setKind(k)}>
                <KindIcon k={k.key} />
                <span>{k.label}</span>
              </button>
            );
          })}
        </div>

        <div className="pres-write-card">
          <textarea ref={textareaRef} className="pres-write-input" rows={4} maxLength={2000} value={body}
            disabled={!!busy} onChange={(e) => setBody(e.target.value)}
            placeholder={kind.hint} aria-label="Post text" />
          <div className="pres-write-foot">
            <I.sparkle />
            <span className="pres-write-tip">{kind.tip}</span>
            <button type="button" className="pres-template-pill" disabled={!!busy} onClick={insertTemplate}>Template</button>
            <span className={body.length >= 1800 ? "pres-char-count warn" : "pres-char-count"}>{body.length}/2000</span>
          </div>
        </div>

        <button type="button" className={photos.length >= 10 || busy ? "pres-dropzone disabled" : "pres-dropzone"}
          disabled={photos.length >= 10 || !!busy} onClick={() => fileRef.current?.click()}>
          <span className="pres-drop-icon"><I.photo /></span>
          <span className="pres-drop-copy">
            <strong>Add photos or flyers</strong>
            <span>Up to 10 photos · Flyers, posters or highlights</span>
            <span>{photos.length === 0 ? "Photos are optional" : `${photos.length} of 10 selected`}</span>
          </span>
          <span className="pres-drop-pill">+ Add</span>
        </button>

        {photos.length > 0 && (
          <div className="pres-media-wrap">
            <div className="pres-cover-frame">
              <img src={photos[0]!.preview} alt="Selected cover photo" />
              <span className="pres-cover-badge">Cover</span>
              <button type="button" className="pres-media-remove" aria-label="Remove cover photo"
                disabled={!!busy} onClick={() => setPhotos((all) => all.filter((_, j) => j !== 0))}>
                <I.close />
              </button>
            </div>
            {(photos.length > 1 || photos.length < 10) && (
              <div className="pres-thumb-strip">
                {photos.slice(1).map((p, idx) => (
                  <div key={p.preview} className="pres-thumb-tile">
                    <img src={p.preview} alt={`Selected photo ${idx + 2}`} />
                    <button type="button" className="pres-media-remove" aria-label={`Remove photo ${idx + 2}`}
                      disabled={!!busy} onClick={() => setPhotos((all) => all.filter((_, j) => j !== idx + 1))}>
                      <I.close />
                    </button>
                  </div>
                ))}
                {photos.length < 10 && !busy && (
                  <button type="button" className="pres-thumb-add" onClick={() => fileRef.current?.click()}>+ Add</button>
                )}
              </div>
            )}
            <button type="button" className="pres-remove-all" disabled={!!busy} onClick={() => setPhotos([])}>
              Remove all photos
            </button>
          </div>
        )}

        {problem && <p className="k-field-err" role="alert"><I.alert /><span>{problem}</span></p>}
        <p className="pres-publish-note">Your post will appear on the public Campus Feed. Approved members of {orgName} also get a notification.</p>

        <div className="pres-composer-bar">
          <button type="button" disabled={photos.length >= 10 || !!busy} onClick={() => fileRef.current?.click()}>
            <span style={{ color: "#15803D", display: "inline-flex" }}><I.photo /></span>
            <span>Photo</span>
          </button>
          <button type="button" disabled={!!busy} onClick={insertTemplate}>
            <span style={{ color: "#C2410C", display: "inline-flex" }}><I.clipboard /></span>
            <span>Template</span>
          </button>
          <button type="button" disabled={!!busy} onClick={() => setSheet("preview")}>
            <span style={{ color: "#6D28D9", display: "inline-flex" }}><I.eye /></span>
            <span>Preview</span>
          </button>
        </div>
      </form>
    ) : (
      <>
        <div className="pres-org-summary">
          <div className="pres-ringed-wrap sm">
            <div className="pres-ringed-avatar">
              <div className="pres-ringed-inner">
                <Face name={orgName} id={orgId} url={orgPhoto} size={40} />
              </div>
            </div>
          </div>
          <div className="pres-summary-copy">
            <div className="pres-summary-name">
              <span>{orgName}</span>
              <span className="pres-verified-check" aria-hidden="true"><I.coCheck /></span>
            </div>
            <p className="pres-summary-sub">
              BISU Balilihan · {mappedPosts.length === 0 ? "No posts yet" : `${mappedPosts.length} post${mappedPosts.length === 1 ? "" : "s"}`}
            </p>
            <button type="button" className="pres-public-pill" onClick={() => setSheet("audience")}>
              <I.globe />
              <span>Public Feed</span>
            </button>
          </div>
        </div>

        {publishedOk && (
          <div className="pres-published-ok" role="status">
            <I.checkCircle />
            <span>Post published · Visible on the Campus Feed</span>
          </div>
        )}

        <KChips
          items={[
            ["All", mappedPosts.length],
            ["Announcements", counts.announcement],
            ["Events", counts.event],
            ["Updates", counts.update],
          ]}
          selected={filterIdx}
          onChoose={setFilterIdx}
        />

        {posts.error && !posts.data ? (
          <KState icon={I.wifiOff} title="Posts couldn't load" body={posts.error} action={["Try again", () => void posts.reload()]} />
        ) : !posts.data ? (
          <p className="k-loading">Loading posts…</p>
        ) : filteredPosts.length === 0 ? (
          filterIdx === 0 ? (
            <KState icon={I.megaphone} title="No posts yet" body="Share your first update with the campus."
              action={["Create post", () => setMode("compose")]} />
          ) : (
            <KState icon={I.search} title="No posts in this view" body="Try another filter."
              action={["Show all", () => setFilterIdx(0)]} />
          )
        ) : (
          filteredPosts.filter((p) => p.visible(memberships) || true).map((p) => (
            <FeedCard key={p.id} post={p} org={orgs.get(orgId)} preview={false}
              a={{ liked: false, likes: p.likes, saved: false, onLike: () => undefined, onComment: () => go(`post/${p.id}`), onSave: () => undefined, onShare: () => undefined, onOpen: () => go(`post/${p.id}`) }}
              onPhoto={() => go(`post/${p.id}`)} />
          ))
        )}
      </>
    )}

    {sheet === "audience" && (
      <div className="pres-sheet-backdrop" role="dialog" aria-modal="true" aria-label="Who sees these posts"
        onClick={(e) => { if (e.target === e.currentTarget) setSheet(null); }}>
        <div className="pres-sheet">
          <div className="pres-sheet-grab" />
          <h2>Who sees this post</h2>
          <p className="pres-sheet-sub">
            Posts from {orgName} appear on the public Campus feed for everyone on Univia. Approved members of {orgName} also get a notification when you publish.
          </p>
          <button type="button" className="k-button secondary" onClick={() => setSheet(null)}>Got it</button>
        </div>
      </div>
    )}

    {sheet === "preview" && (
      <div className="pres-sheet-backdrop" role="dialog" aria-modal="true" aria-label="Post preview"
        onClick={(e) => { if (e.target === e.currentTarget) setSheet(null); }}>
        <div className="pres-sheet">
          <div className="pres-sheet-grab" />
          <h2>Preview</h2>
          <p className="pres-sheet-sub">How your post will look on the Campus feed.</p>
          <div className="pres-preview-card">
            <div className="pres-preview-head">
              <Face name={orgName} id={orgId} url={orgPhoto} size={40} />
              <div className="pres-summary-copy">
                <div className="pres-summary-name">
                  <span>{orgName}</span>
                  <span className="pres-verified-check" aria-hidden="true"><I.coCheck /></span>
                </div>
                <p className="pres-summary-sub">{kind.label} · Campus feed · Just now</p>
              </div>
            </div>
            <p className={body.trim() ? "pres-preview-body" : "pres-preview-body muted"}>
              {body.trim() || "Your text appears here."}
            </p>
            {photos.length > 0 && (
              <div className="pres-preview-photo">
                <img src={photos[0]!.preview} alt="Post preview photo" />
                <span className="pres-cover-badge">Cover</span>
                {photos.length > 1 && <span className="pres-preview-more">+{photos.length - 1} more</span>}
              </div>
            )}
          </div>
          <div className="pres-sheet-actions">
            <button type="button" className="k-button secondary" onClick={() => setSheet(null)}>Keep editing</button>
            <button type="button" className="k-button primary" disabled={!readyToPublish} onClick={() => void publish()}>
              {busy || "Publish now"}
            </button>
          </div>
        </div>
      </div>
    )}
  </>);
}

// ---- Members List (MembersFragment) -------------------------------------------------------------------------------

function PresidentMembers({
  orgId,
  ws,
  search,
  filter,
  onReset,
}: {
  orgId: string;
  ws: Workspace;
  search: string;
  filter: number;
  onReset: () => void;
}) {
  const base = `manage/${encodeURIComponent(orgId)}`;
  const approvedCount = ws.members.filter((m) => statusOf(m) === "approved").length;
  const pendingCount = ws.members.filter((m) => statusOf(m) === "pending").length;
  const rows = ws.members.filter((m) => {
    const s = statusOf(m);
    if (filter === 0 && s !== "approved") return false;
    if (filter === 1 && !ws.officers.includes(m)) return false;
    if (filter === 2 && s !== "pending") return false;
    return matchesQuery(m, search);
  }).sort((a, b) => officerRank(text(a.data.position), ws.officers.includes(a)) - officerRank(text(b.data.position), ws.officers.includes(b))
    || personName(a).toLowerCase().localeCompare(personName(b).toLowerCase()));

  const narrowed = !!search.trim() || filter !== 0;

  return (<>
    <div className="pres-mini-stats" aria-label="Membership summary">
      <div className="pres-mini-stat"><strong>{approvedCount}</strong><span>Approved</span></div>
      <div className="pres-mini-stat"><strong>{ws.officers.length}</strong><span>Officers</span></div>
      <div className="pres-mini-stat"><strong>{pendingCount}</strong><span>Pending</span></div>
    </div>
    {rows.length === 0 ? (
      <KState icon={I.users} title="No members match"
        body={narrowed ? "No members match the selected filter or search." : "Approved members appear here."}
        action={narrowed ? ["Reset filters", onReset] : undefined} />
    ) : (<>
      <p className="off-list-count">{plural(rows.length, "member")}</p>
      <KGroup gap={20}>
        {rows.map((m) => {
          const name = personName(m), officer = ws.officers.includes(m), pending = statusOf(m) === "pending";
          return (
            <KRow key={m.id} lead={<Face name={name} id={m.id} url={photoOf(m)} size={40} />} title={name}
              meta={joinMeta(schoolIdOf(m), courseOf(m))}
              trail={pending ? <KPill label="Review" tone="warn" /> : officer ? <KPill label={text(m.data.position) || "Officer"} tone="violet" /> : <KPill label="Member" tone="ok" />}
              below
              onClick={() => go(pending ? `${base}/applications/${encodeURIComponent(m.id)}` : `${base}/officers/${encodeURIComponent(m.id)}`)} />
          );
        })}
      </KGroup>
    </>)}
  </>);
}

// ---- Organization Profile Editor (EditOrgProfileActivity parity) --------------------------------------------------

const ORG_CATEGORIES = [
  "Academic",
  "Civic & Service",
  "Cultural & Arts",
  "Religious",
  "Sports & Wellness",
  "Student Government",
  "Tech & Innovation",
];

function PresidentOrgProfile({ orgId, ws }: { orgId: string; ws: Workspace }) {
  const { uid } = useSession();
  const data = ws.org?.data ?? {};
  const [tab, setTab] = useState<"basic" | "recruitment">("basic");
  const [orgName, setOrgName] = useState(text(data.orgName) || text(data.organizationName));
  const [category, setCategory] = useState(text(data.profileCategory) || text(data.organizationCategory) || text(data.category));
  const [description, setDescription] = useState(text(data.description) || text(data.organizationDescription));
  const [founded, setFounded] = useState(text(data.founded));
  const [adviser1, setAdviser1] = useState(text(data.adviserName1) || text(data.adviserName));
  const [adviser2, setAdviser2] = useState(text(data.adviserName2));
  const [recruitOpen, setRecruitOpen] = useState(data.recruitmentOpen !== false && text(data.recruitmentStatus) !== "closed");
  const [recruitLimit, setRecruitLimit] = useState(() => {
    const n = Number(data.recruitmentLimit ?? 0) || 0;
    return n > 0 ? String(n) : "";
  });
  const [recruitInfo, setRecruitInfo] = useState(text(data.recruitmentInfo));
  const [avatarUrl, setAvatarUrl] = useState(text(data.avatarUrl));
  const [coverUrl, setCoverUrl] = useState(text(data.coverUrl));
  const [logoChanged, setLogoChanged] = useState(false);
  const [coverChanged, setCoverChanged] = useState(false);
  const [uploading, setUploading] = useState("");
  const [saving, setSaving] = useState(false);
  const [nameErr, setNameErr] = useState("");
  const logoInputRef = useRef<HTMLInputElement | null>(null);
  const coverInputRef = useRef<HTMLInputElement | null>(null);

  useEffect(() => {
    if (!ws.org) return;
    const d = ws.org.data;
    setOrgName(text(d.orgName) || text(d.organizationName));
    setCategory(text(d.profileCategory) || text(d.organizationCategory) || text(d.category));
    setDescription(text(d.description) || text(d.organizationDescription));
    setFounded(text(d.founded));
    setAdviser1(text(d.adviserName1) || text(d.adviserName));
    setAdviser2(text(d.adviserName2));
    setRecruitOpen(d.recruitmentOpen !== false && text(d.recruitmentStatus) !== "closed");
    const n = Number(d.recruitmentLimit ?? 0) || 0;
    setRecruitLimit(n > 0 ? String(n) : "");
    setRecruitInfo(text(d.recruitmentInfo));
    setAvatarUrl(text(d.avatarUrl));
    setCoverUrl(text(d.coverUrl));
  }, [ws.org]);

  const approvedCount = ws.members.filter((m) => statusOf(m) === "approved").length;

  async function pickPhoto(kind: "logo" | "cover", file: File | undefined) {
    if (!file || uploading || saving) return;
    setUploading(kind === "logo" ? "Uploading logo…" : "Uploading cover…");
    try {
      const url = await uploadCloudinary(file, `kayara/organizations/${orgId}`);
      if (kind === "logo") { setAvatarUrl(url); setLogoChanged(true); }
      else { setCoverUrl(url); setCoverChanged(true); }
      toast(kind === "logo" ? "Logo ready. Tap Save changes to apply." : "Cover ready. Tap Save changes to apply.");
    } catch (e) {
      toast(e instanceof Error ? e.message : "Photo upload failed.");
    } finally {
      setUploading("");
    }
  }

  async function saveOrgProfile() {
    if (saving || uploading) return;
    const trimmedName = orgName.trim();
    if (!trimmedName) { setNameErr("Organization name is required."); setTab("basic"); return; }
    setNameErr("");
    setSaving(true);
    try {
      const payload: Record<string, unknown> = {
        orgName: trimmedName,
        organizationName: trimmedName,
        profileCategory: category.trim(),
        description: description.trim(),
        founded: founded.trim(),
        adviserName: adviser1.trim(),
        adviserName1: adviser1.trim(),
        adviserName2: adviser2.trim(),
        recruitmentOpen: recruitOpen,
        recruitmentInfo: recruitInfo.trim(),
        recruitmentLimit: Number(recruitLimit.trim()) || 0,
        updatedBy: uid,
        updatedAt: serverTimestamp(),
      };
      if (logoChanged) payload.avatarUrl = avatarUrl;
      if (coverChanged) payload.coverUrl = coverUrl;
      await commit([{ op: "set", path: `organizations/${orgId}`, merge: true, data: payload }]);
      setLogoChanged(false);
      setCoverChanged(false);
      toast("Organization profile saved.");
      ws.reload();
    } catch (e) {
      toast(e instanceof Error ? e.message : "Couldn't save profile.");
    } finally {
      setSaving(false);
    }
  }

  return (<>
    <input ref={logoInputRef} type="file" accept="image/*" hidden onChange={(e) => { void pickPhoto("logo", e.target.files?.[0]); e.target.value = ""; }} />
    <input ref={coverInputRef} type="file" accept="image/*" hidden onChange={(e) => { void pickPhoto("cover", e.target.files?.[0]); e.target.value = ""; }} />

    <div className="pres-org-hero-edit">
      <div className="pres-org-cover">
        {coverUrl && <img src={coverUrl} alt={`${orgName || "Organization"} cover`} />}
        <button type="button" className="pres-org-cover-btn" disabled={!!uploading || saving} onClick={() => coverInputRef.current?.click()}>
          <I.camera />{uploading === "Uploading cover…" ? "Uploading…" : "Change cover"}
        </button>
      </div>
      <div className="pres-org-logo-row">
        <div className="pres-org-logo-wrap">
          <Face name={orgName || "Org"} id={orgId} url={avatarUrl} size={60} />
        </div>
        <div style={{ flex: 1, minWidth: 0 }}>
          <strong style={{ display: "block", color: "#3B176A", fontSize: 16 }}>{orgName || "Organization"}</strong>
          <button type="button" className="pres-org-logo-btn" disabled={!!uploading || saving} onClick={() => logoInputRef.current?.click()}>
            {uploading === "Uploading logo…" ? "Uploading…" : "Change logo"}
          </button>
        </div>
      </div>
    </div>

    <div className="pres-mode-switch" role="tablist" aria-label="Organization profile sections">
      <button type="button" role="tab" aria-selected={tab === "basic"} className={tab === "basic" ? "pres-mode-tab on" : "pres-mode-tab"}
        onClick={() => setTab("basic")}>Basic info</button>
      <button type="button" role="tab" aria-selected={tab === "recruitment"} className={tab === "recruitment" ? "pres-mode-tab on" : "pres-mode-tab"}
        onClick={() => setTab("recruitment")}>Recruitment</button>
    </div>

    {tab === "basic" ? (
      <div className="k-card">
        <div className="k-field">
          <label className="k-field-label" htmlFor="org-edit-name">Organization name</label>
          <input id="org-edit-name" className="k-input" value={orgName} maxLength={100}
            onChange={(e) => { setOrgName(e.target.value); if (nameErr) setNameErr(""); }} />
          {nameErr && <p className="k-field-err" role="alert"><I.alert /><span>{nameErr}</span></p>}
        </div>
        <div className="k-field">
          <label className="k-field-label" htmlFor="org-edit-cat">Category</label>
          <div className="pres-quick-chips" role="group" aria-label="Organization category choices">
            {ORG_CATEGORIES.map((c) => (
              <button key={c} type="button" className={category.trim().toLowerCase() === c.toLowerCase() ? "pres-quick-chip on" : "pres-quick-chip"}
                onClick={() => setCategory(c)}>{c}</button>
            ))}
          </div>
          <input id="org-edit-cat" className="k-input" value={category} maxLength={60} placeholder="Select or type category"
            onChange={(e) => setCategory(e.target.value)} />
        </div>
        <div className="k-field">
          <label className="k-field-label" htmlFor="org-edit-desc">Description</label>
          <textarea id="org-edit-desc" className="k-input" rows={4} maxLength={1200} value={description}
            placeholder="Describe your organization's mission and activities"
            onChange={(e) => setDescription(e.target.value)} />
        </div>
        <div className="k-field">
          <label className="k-field-label" htmlFor="org-edit-founded">Year founded (optional)</label>
          <input id="org-edit-founded" className="k-input" value={founded} maxLength={20} placeholder="e.g. 2018"
            onChange={(e) => setFounded(e.target.value)} />
        </div>
        <div className="k-field">
          <label className="k-field-label" htmlFor="org-edit-adv1">Adviser (optional)</label>
          <input id="org-edit-adv1" className="k-input" value={adviser1} maxLength={100} placeholder="Primary adviser name"
            onChange={(e) => setAdviser1(e.target.value)} />
        </div>
        <div className="k-field">
          <label className="k-field-label" htmlFor="org-edit-adv2">Co-adviser (optional)</label>
          <input id="org-edit-adv2" className="k-input" value={adviser2} maxLength={100} placeholder="Second adviser name"
            onChange={(e) => setAdviser2(e.target.value)} />
        </div>
      </div>
    ) : (
      <div className="k-card">
        <div className="pres-toggle-card">
          <span className={recruitOpen ? "pres-toggle-dot open" : "pres-toggle-dot closed"} aria-hidden="true" />
          <div className="pres-toggle-copy">
            <strong>{recruitOpen ? "Recruitment is OPEN" : "Recruitment is CLOSED"}</strong>
            <small>{recruitOpen ? "Students can send membership requests." : "Students see that you aren't accepting new members."}</small>
          </div>
          <button type="button" role="switch" aria-checked={recruitOpen} aria-label="Toggle recruitment open"
            className={recruitOpen ? "pres-switch on" : "pres-switch"} onClick={() => setRecruitOpen((v) => !v)}>
            <span className="pres-switch-thumb" />
          </button>
        </div>
        <div className="k-field">
          <label className="k-field-label" htmlFor="org-edit-limit">Member limit (optional)</label>
          <input id="org-edit-limit" className="k-input" inputMode="numeric" value={recruitLimit}
            placeholder="Leave empty for no limit" onChange={(e) => setRecruitLimit(e.target.value.replace(/[^0-9]/g, ""))} />
          <p className="k-field-note">Current approved members: {approvedCount}.</p>
        </div>
        <div className="k-field">
          <label className="k-field-label" htmlFor="org-edit-info">Recruitment instructions (optional)</label>
          <textarea id="org-edit-info" className="k-input" rows={4} maxLength={1000} value={recruitInfo}
            placeholder="Tell applicants what to expect after submitting."
            onChange={(e) => setRecruitInfo(e.target.value)} />
        </div>
      </div>
    )}

    <button type="button" className="k-button primary pres-full-btn" disabled={saving || !!uploading} onClick={() => void saveOrgProfile()}>
      <I.coCheck />{saving ? "Saving changes…" : "Save organization profile"}
    </button>
  </>);
}

// ---- Membership Form Manager (FormsActivity parity) ---------------------------------------------------------------

type FormFieldDraft = { id: string; type: string; label: string; required: boolean; optionsText: string };
type FormDocDraft = { id: string; title: string; required: boolean };
type FormDef = {
  id: string; title: string; description: string; status: string; kind: string;
  currentVersion: number; updatedAt: number; draft: Record<string, any>;
};

const FIELD_TYPES = [
  { key: "short_text", label: "Short answer" },
  { key: "paragraph", label: "Paragraph" },
  { key: "number", label: "Number" },
  { key: "date", label: "Date" },
  { key: "multiple_choice", label: "Multiple choice" },
  { key: "checkboxes", label: "Checkboxes" },
];

const formCache = new Map<string, FormDef[]>();

function parseFormDef(raw: any): FormDef {
  const d = raw?.draft && typeof raw.draft === "object" ? raw.draft : {};
  return {
    id: text(raw?.id),
    title: text(raw?.title) || "Membership Application",
    description: text(raw?.description),
    status: text(raw?.status) || "draft",
    kind: text(raw?.kind) || "membership",
    currentVersion: Number(raw?.currentVersion ?? 0) || 0,
    updatedAt: Number(raw?.updatedAt ?? 0) || 0,
    draft: d,
  };
}

function PresidentForms({ orgId, orgName }: { orgId: string; orgName: string }) {
  const [list, setList] = useState<FormDef[] | null>(() => formCache.get(orgId) ?? null);
  const [loading, setLoading] = useState(!formCache.has(orgId));
  const [error, setError] = useState("");
  const [statusFilter, setStatusFilter] = useState(0);
  const [editing, setEditing] = useState<FormDef | null>(null);
  const [view, setView] = useState<"list" | "editor">("list");

  // Editor state
  const [title, setTitle] = useState("");
  const [description, setDescription] = useState("");
  const [googleMode, setGoogleMode] = useState(false);
  const [googleUrl, setGoogleUrl] = useState("");
  const [fields, setFields] = useState<FormFieldDraft[]>([]);
  const [docs, setDocs] = useState<FormDocDraft[]>([]);
  const [allowRevisions, setAllowRevisions] = useState(true);
  const [newQLabel, setNewQLabel] = useState("");
  const [newQType, setNewQType] = useState("short_text");
  const [newQOptions, setNewQOptions] = useState("");
  const [newDocTitle, setNewDocTitle] = useState("");
  const [busy, setBusy] = useState("");

  async function loadForms(quiet = false) {
    if (!quiet) setLoading(true);
    setError("");
    try {
      const res = await forms({ command: "list", organizationId: orgId });
      const defs = (Array.isArray(res.definitions) ? res.definitions : []).map(parseFormDef);
      formCache.set(orgId, defs);
      setList(defs);
    } catch (e) {
      setError(e instanceof Error ? e.message : "Forms couldn't load.");
    } finally {
      setLoading(false);
    }
  }

  useEffect(() => {
    void loadForms(formCache.has(orgId));
    // eslint-disable-next-line react-hooks/exhaustive-deps
  }, [orgId]);

  function openEditor(def: FormDef | null) {
    setEditing(def);
    const d = def?.draft ?? {};
    setTitle(def?.title || `${orgName} Membership Form`);
    setDescription(def?.description || "");
    const gUrl = text(d.googleFormUrl);
    setGoogleMode(!!gUrl);
    setGoogleUrl(gUrl);
    setFields((Array.isArray(d.fields) ? d.fields : []).map((f: any) => ({
      id: text(f.id) || crypto.randomUUID(),
      type: text(f.type) || "short_text",
      label: text(f.label),
      required: f.required !== false,
      optionsText: Array.isArray(f.options) ? f.options.join(", ") : "",
    })).filter((f) => f.id !== "google_form_submitted"));
    setDocs((Array.isArray(d.documents) ? d.documents : []).map((doc: any) => ({
      id: text(doc.id) || crypto.randomUUID(),
      title: text(doc.title),
      required: doc.required !== false,
    })));
    setAllowRevisions(d.settings?.allowRevisions !== false);
    setNewQLabel(""); setNewQOptions(""); setNewDocTitle("");
    setView("editor");
  }

  function addQuestion() {
    const label = newQLabel.trim();
    if (!label) { toast("Enter a question label."); return; }
    if ((newQType === "multiple_choice" || newQType === "checkboxes") && newQOptions.split(",").map((s) => s.trim()).filter(Boolean).length < 2) {
      toast("Enter at least two comma-separated choices."); return;
    }
    setFields((prev) => [...prev, { id: crypto.randomUUID(), type: newQType, label, required: true, optionsText: newQOptions }]);
    setNewQLabel(""); setNewQOptions("");
  }

  function addRequirement() {
    const t = newDocTitle.trim();
    if (!t) { toast("Enter a document title."); return; }
    setDocs((prev) => [...prev, { id: crypto.randomUUID(), title: t, required: true }]);
    setNewDocTitle("");
  }

  function buildSchema() {
    const outFields = googleMode
      ? [{ id: "google_form_submitted", type: "consent", label: "I have submitted the Google Form for this application.", required: true }]
      : fields.map((f) => ({
          id: f.id,
          type: f.type,
          label: f.label.trim(),
          required: f.required,
          ...((f.type === "multiple_choice" || f.type === "checkboxes")
            ? { options: f.optionsText.split(",").map((s) => s.trim()).filter(Boolean) }
            : {}),
        }));
    return {
      processLabel: "Apply",
      fields: outFields,
      documents: docs.map((d) => ({ id: d.id, title: d.title.trim(), required: d.required, formats: ["pdf", "jpg", "png"], signatories: [] })),
      settings: { allowRevisions, requiresCoordinatorApproval: false },
      ...(googleMode ? { googleFormUrl: googleUrl.trim() } : {}),
    };
  }

  async function saveDraft(andPublish = false) {
    if (busy) return;
    const t = title.trim();
    if (!t) { toast("Form title is required."); return; }
    if (googleMode && !/^https:\/\/(forms\.gle|docs\.google\.com\/forms)\//i.test(googleUrl.trim())) {
      toast("Paste a valid published Google Form responder link."); return;
    }
    if (!googleMode && fields.length === 0 && docs.length === 0) {
      toast("Add at least one question or required document."); return;
    }
    setBusy(andPublish ? "Publishing…" : "Saving draft…");
    try {
      const res = await forms({
        command: "save_draft",
        organizationId: orgId,
        title: t,
        description: description.trim(),
        kind: "membership",
        draft: buildSchema(),
        ...(editing ? { id: editing.id, updatedAt: editing.updatedAt } : {}),
      });
      let saved = parseFormDef(res.definition);
      if (andPublish) {
        const pub = await forms({ command: "publish", id: saved.id });
        saved = parseFormDef(pub.definition);
        toast(`Version ${saved.currentVersion} published.`);
      } else {
        toast("Draft saved.");
      }
      setEditing(saved);
      void loadForms(true);
    } catch (e) {
      toast(e instanceof Error ? e.message : "Could not save form.");
    } finally {
      setBusy("");
    }
  }

  async function toggleStatus(def: FormDef) {
    if (busy) return;
    const nextStatus = def.status === "active" ? "paused" : "active";
    setBusy("Updating status…");
    try {
      await forms({ command: "set_status", id: def.id, status: nextStatus });
      toast(nextStatus === "active" ? "Form reopened for applicants." : "Form paused.");
      void loadForms(true);
      setView("list");
    } catch (e) {
      toast(e instanceof Error ? e.message : "Couldn't update status.");
    } finally {
      setBusy("");
    }
  }

  if (view === "editor") {
    const typeHasOptions = newQType === "multiple_choice" || newQType === "checkboxes";
    return (<>
      <div style={{ display: "flex", alignItems: "center", justifyContent: "space-between", marginBottom: 12 }}>
        <button type="button" className="pres-inline-btn" onClick={() => setView("list")}>← Back to forms</button>
        {editing && <KPill label={editing.status === "active" ? `v${editing.currentVersion} Published` : "Draft"} tone={editing.status === "active" ? "ok" : "warn"} />}
      </div>

      <div className="pres-mode-switch" role="tablist" aria-label="Form source mode">
        <button type="button" role="tab" aria-selected={!googleMode} className={!googleMode ? "pres-mode-tab on" : "pres-mode-tab"}
          onClick={() => setGoogleMode(false)}>In-app form</button>
        <button type="button" role="tab" aria-selected={googleMode} className={googleMode ? "pres-mode-tab on" : "pres-mode-tab"}
          onClick={() => setGoogleMode(true)}>Google Form</button>
      </div>

      <div className="k-card">
        <div className="k-field">
          <label className="k-field-label" htmlFor="form-title">Form title</label>
          <input id="form-title" className="k-input" value={title} maxLength={120} onChange={(e) => setTitle(e.target.value)} />
        </div>
        <div className="k-field">
          <label className="k-field-label" htmlFor="form-desc">Description (optional)</label>
          <textarea id="form-desc" className="k-input" rows={2} maxLength={400} value={description}
            placeholder="Instructions shown before applicants start" onChange={(e) => setDescription(e.target.value)} />
        </div>
        {googleMode && (
          <div className="k-field">
            <label className="k-field-label" htmlFor="form-gurl">Google Form responder URL</label>
            <input id="form-gurl" className="k-input" value={googleUrl} placeholder="https://docs.google.com/forms/..."
              onChange={(e) => setGoogleUrl(e.target.value)} />
          </div>
        )}
        <label className="pres-check-row">
          <input type="checkbox" checked={allowRevisions} onChange={(e) => setAllowRevisions(e.target.checked)} />
          <span>Allow applicants to resubmit revisions</span>
        </label>
      </div>

      {!googleMode && (<>
        <KSection title="Questions" trailing={<span className="k-section-sub">{fields.length}</span>} />
        {fields.map((f, idx) => (
          <div key={f.id} className="pres-form-item">
            <div className="pres-form-item-head">
              <div className="pres-form-item-copy">
                <strong>{idx + 1}. {f.label}</strong>
                <small>{FIELD_TYPES.find((x) => x.key === f.type)?.label || f.type}{f.required ? " · Required" : " · Optional"}</small>
              </div>
              <button type="button" className="pres-item-rm" aria-label={`Remove ${f.label}`}
                onClick={() => setFields((prev) => prev.filter((x) => x.id !== f.id))}><I.close /></button>
            </div>
          </div>
        ))}
        <div className="k-card">
          <div className="pres-quick-chips" role="group" aria-label="Question type">
            {FIELD_TYPES.map((ft) => (
              <button key={ft.key} type="button" className={newQType === ft.key ? "pres-quick-chip on" : "pres-quick-chip"}
                onClick={() => setNewQType(ft.key)}>{ft.label}</button>
            ))}
          </div>
          <div className="k-field">
            <input className="k-input" value={newQLabel} placeholder="New question prompt" onChange={(e) => setNewQLabel(e.target.value)} />
          </div>
          {typeHasOptions && (
            <div className="k-field">
              <input className="k-input" value={newQOptions} placeholder="Choices separated by commas" onChange={(e) => setNewQOptions(e.target.value)} />
            </div>
          )}
          <button type="button" className="k-button secondary" style={{ marginTop: 8 }} onClick={addQuestion}>
            <I.plus />Add question
          </button>
        </div>
      </>)}

      <KSection title="Required documents" trailing={<span className="k-section-sub">{docs.length}</span>} />
      {docs.map((d) => (
        <div key={d.id} className="pres-form-item">
          <div className="pres-form-item-head">
            <div className="pres-form-item-copy">
              <strong>{d.title}</strong>
              <small>{d.required ? "Required upload" : "Optional upload"}</small>
            </div>
            <button type="button" className="pres-item-rm" aria-label={`Remove ${d.title}`}
              onClick={() => setDocs((prev) => prev.filter((x) => x.id !== d.id))}><I.close /></button>
          </div>
        </div>
      ))}
      <div className="k-card">
        <div className="k-field">
          <input className="k-input" value={newDocTitle} placeholder="e.g. Study Load, ID Copy" onChange={(e) => setNewDocTitle(e.target.value)} />
        </div>
        <button type="button" className="k-button secondary" style={{ marginTop: 8 }} onClick={addRequirement}>
          <I.plus />Add document requirement
        </button>
      </div>

      <div className="pres-form-bar">
        <button type="button" className="k-button secondary" disabled={!!busy} onClick={() => void saveDraft(false)}>
          {busy === "Saving draft…" ? "Saving…" : "Save draft"}
        </button>
        <button type="button" className="k-button primary" disabled={!!busy} onClick={() => void saveDraft(true)}>
          {busy === "Publishing…" ? "Publishing…" : "Publish"}
        </button>
      </div>
      {editing && editing.currentVersion > 0 && (
        <button type="button" className="k-button secondary pres-full-btn" style={{ marginTop: 10 }} disabled={!!busy}
          onClick={() => void toggleStatus(editing)}>
          {editing.status === "active" ? "Pause form" : "Reopen form"}
        </button>
      )}
    </>);
  }

  if (loading && !list) return <SmartSkeleton loading variant="form" />;
  if (error && !list) return <KState icon={I.wifiOff} title="Forms couldn't load" body={error} action={["Try again", () => void loadForms()]} />;

  const defs = list ?? [];
  const filtered = defs.filter((d) => {
    if (statusFilter === 1) return d.status === "active";
    if (statusFilter === 2) return d.status === "draft" || d.status === "paused";
    if (statusFilter === 3) return d.status === "archived";
    return d.status !== "archived";
  });

  return (<>
    <div style={{ display: "flex", alignItems: "center", justifyContent: "space-between", marginBottom: 10 }}>
      <p className="off-list-count" style={{ margin: 0 }}>{plural(filtered.length, "form")}</p>
      <button type="button" className="pres-inline-btn" onClick={() => openEditor(null)}>
        <I.plus />New form
      </button>
    </div>

    <KChips
      items={[
        ["All", defs.filter((d) => d.status !== "archived").length],
        ["Published", defs.filter((d) => d.status === "active").length],
        ["Draft", defs.filter((d) => d.status === "draft" || d.status === "paused").length],
      ]}
      selected={statusFilter}
      onChoose={setStatusFilter}
    />

    {filtered.length === 0 ? (
      <KState icon={I.clipboard} title="No membership form yet" body="Create an in-app form or link a Google Form for new student applications."
        action={["Create membership form", () => openEditor(null)]} />
    ) : (
      <KGroup gap={16}>
        {filtered.map((def) => {
          const isGoogle = !!text(def.draft.googleFormUrl);
          const qCount = Array.isArray(def.draft.fields) ? def.draft.fields.length : 0;
          const dCount = Array.isArray(def.draft.documents) ? def.draft.documents.length : 0;
          return (
            <KRow key={def.id} lead={<KTile icon={I.clipboard} tone="violet" />} title={def.title}
              meta={`${isGoogle ? "Google Form" : `${plural(qCount, "question")} · ${plural(dCount, "file")}`}${def.currentVersion > 0 ? ` · v${def.currentVersion}` : ""}`}
              trail={<KPill label={def.status === "active" ? "Published" : def.status === "paused" ? "Paused" : "Draft"}
                tone={def.status === "active" ? "ok" : def.status === "paused" ? "muted" : "warn"} />}
              below
              onClick={() => openEditor(def)} />
          );
        })}
      </KGroup>
    )}
  </>);
}
