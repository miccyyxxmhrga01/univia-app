import { useEffect, useMemo, useState, type ReactNode } from "react";
import { useSession, type Membership, type Org } from "../lib/session";
import { orgWorkflow, query, type Doc } from "../lib/db";
import { useLive, go } from "../lib/hooks";
import { greeting, text } from "../lib/format";
import { currentOfficerAssignments, isCurrentRole, normalizedTerm, workspaceRoles, type WorkspaceRole } from "../lib/roles";
import { AndroidIcon as I } from "../ui/androidIcons";
import { BellGem, Face, Gem, toast } from "./StudentHome";
import { KChips, KGroup, KHeader, KPill, KRow, KSection, KState, KTile } from "./StudentTabs";
import { KNote } from "./StudentDetails";
import "../officer.css";

/*
 * Exact copy of Android OfficerWorkspaceActivity + OfficerWorkspaceFragment + OfficerWorkspaceModel +
 * OfficerWorkspaceScreens + OfficerWorkspaceNavigation + AccountScreens.
 * Route: #/officer/<orgId>[/home|/tasks|/documents|/messages|/profile|/history|/settings|/task/<source>/<id>]
 */

type Glyph = (p: { className?: string }) => ReactNode;
type PillTone = "ok" | "warn" | "bad" | "muted" | "violet" | "outline";
type OfficerFile = { source: "organizationDocuments" | "renewalRequirements"; doc: Doc };
type Signer = { kind: string; userId: string; position: string; term: string; status: string; signedAt: number };
type Reviewer = { userId: string; position: string; term: string; status: string; respondedAt: number; remarks: string };

const DAY = 86_400_000;
const plural = (n: number, one: string, many = `${one}s`) => `${n} ${n === 1 ? one : many}`;

function mediumDate(ms: number) {
  if (!ms || ms <= 0) return "";
  return new Date(ms).toLocaleDateString("en-US", { month: "short", day: "numeric", year: "numeric" });
}
function shortDate(ms: number) {
  if (!ms || ms <= 0) return "";
  return new Date(ms).toLocaleDateString("en-US", { month: "short", day: "numeric" });
}
function daysUntil(due: number) {
  const start = new Date();
  start.setHours(0, 0, 0, 0);
  return Math.floor((due - start.getTime()) / DAY);
}
function eyebrow(term: string) {
  const today = new Date().toLocaleDateString("en-US", { weekday: "long", month: "long", day: "numeric" });
  return term.trim() ? `${today} · AY\u00A0${term.trim().replace(/[-–]/g, "\u2011")}` : today;
}
const joinMeta = (...parts: (string | null | undefined)[]) => parts.filter((p) => p && p.trim()).join("  ·  ");

// ---- DocumentReviews / DocumentSigning (exact port of OrganizationWorkspaceModel.kt & OfficerWorkspaceModel.kt) ----

function signingOf(d: Record<string, any>): Record<string, any> | null {
  return d.signing && typeof d.signing === "object" ? d.signing : null;
}
function reviewingOf(d: Record<string, any>): Record<string, any> | null {
  return d.reviewing && typeof d.reviewing === "object" ? d.reviewing : null;
}
function signingCancelled(d: Record<string, any>) { return signingOf(d)?.cancelled === true; }
function reviewCancelled(d: Record<string, any>) { return reviewingOf(d)?.cancelled === true; }
function requiredSigners(d: Record<string, any>): Signer[] {
  const req = signingOf(d)?.required;
  if (!Array.isArray(req)) return [];
  return req.filter((r) => r && typeof r === "object").map((r: any) => ({
    kind: text(r.kind), userId: text(r.userId), position: text(r.position), term: text(r.term),
    status: text(r.status), signedAt: Number(r.signedAt ?? 0) || 0,
  }));
}
function requiredReviews(d: Record<string, any>): Reviewer[] {
  const req = reviewingOf(d)?.required;
  if (!Array.isArray(req)) return [];
  return req.filter((r) => r && typeof r === "object").map((r: any) => ({
    userId: text(r.userId), position: text(r.position), term: text(r.term),
    status: text(r.status), respondedAt: Number(r.respondedAt ?? 0) || 0, remarks: text(r.remarks),
  }));
}
function documentSigned(d: Record<string, any>) {
  const req = requiredSigners(d);
  return !signingCancelled(d) && req.length > 0 && req.every((s) => s.status === "signed");
}
function documentNeedsSign(d: Record<string, any>, uid: string) {
  return d.archived !== true && !signingCancelled(d) && requiredSigners(d).some((s) => s.status !== "signed" && uid && s.userId === uid);
}
function signingLabel(d: Record<string, any>, uid: string) {
  if (d.archived === true) return "Archived";
  if (signingCancelled(d)) return "Request Cancelled";
  const revs = requiredReviews(d);
  if (!reviewCancelled(d) && revs.some((r) => r.status === "rejected")) return "Review Rejected";
  if (!reviewCancelled(d) && revs.some((r) => uid && r.userId === uid && r.status === "pending")) return "For Review";
  if (documentSigned(d)) return "Signed";
  if (documentNeedsSign(d, uid)) return "For Your Signature";
  if (requiredSigners(d).length > 0) return "Awaiting Signatures";
  if (!reviewCancelled(d) && revs.some((r) => r.status === "pending")) return "For Review";
  if (!reviewCancelled(d) && revs.length > 0 && revs.every((r) => r.status === "reviewed")) return "Reviewed";
  if (text(d.status).toLowerCase() === "approved" && (text(d.requirementId) || d.requirementNumber != null)) return "Reviewed";
  return "Uploaded";
}
function statusTone(label: string): PillTone {
  const l = label.toLowerCase();
  if (l.includes("unavailable")) return "outline";
  if (l.includes("reject") || l === "missing") return "bad";
  if (["active", "approved", "signed", "reviewed", "uploaded", "verified", "current officer"].includes(l)) return "ok";
  if (l.includes("renewal") || l.includes("pending") || l.includes(" of ") || l.includes("revision")) return "warn";
  if (l.includes("inactive") || l === "draft" || l === "archived") return "muted";
  return "violet";
}
const docDate = (d: Doc) => Number(d.data.updatedAt ?? d.data.submittedAt ?? d.data.createdAt ?? d.data.uploadedAt ?? 0) || 0;

type OfficerTask = {
  file: OfficerFile;
  title: string;
  mine: Signer | undefined;
  review: Reviewer | undefined;
  toSign: boolean;
  forReview: boolean;
  completed: boolean;
  blocked: boolean;
  awaiting: boolean;
  label: string;
  dueAt: number;
  description: string;
  signatureAssignedAt: number;
  reviewAssignedAt: number;
  assignedAt: number;
};

function buildTask(file: OfficerFile, uid: string, membership: Membership, manager: boolean): OfficerTask {
  const d = file.doc.data;
  const mine = requiredSigners(d).find((s) => s.userId === uid);
  const review = requiredReviews(d).find((r) => r.userId === uid);
  const active = (position: string, term: string) =>
    position === membership.position && normalizedTerm(term) === normalizedTerm(text(membership.data.officerTerm));
  const archived = d.archived === true;
  const toSign = !archived && !signingCancelled(d) && !!mine && mine.status !== "signed"
    && ((mine.kind === "manager" && manager) || (mine.kind === "officer" && active(mine.position, mine.term)));
  const forReview = !archived && !reviewCancelled(d) && !!review && review.status === "pending" && active(review.position, review.term);
  const completed = mine?.status === "signed" || review?.status === "reviewed" || review?.status === "rejected";
  const blocked = toSign && !reviewCancelled(d) && requiredReviews(d).some((r) => r.status !== "reviewed");
  const awaiting = completed && !signingCancelled(d) && requiredSigners(d).some((s) => s.status !== "signed");
  const label = forReview ? "For Review" : toSign ? "To Sign" : review?.status === "rejected" ? "Review Rejected"
    : awaiting ? "Awaiting Others" : completed ? "Done" : "Assignment Ended";
  const title = text(d.fileName) || text(d.requirementName) || "Organization document";
  const meta = review && (forReview || !mine) ? reviewingOf(d) : signingOf(d);
  const dueAt = Number(meta?.dueAt ?? 0) || 0;
  const description = text(meta?.description);
  const signatureAssignedAt = mine ? Number(signingOf(d)?.requestedAt ?? 0) || 0 : 0;
  const reviewAssignedAt = review ? Number(reviewingOf(d)?.requestedAt ?? 0) || 0 : 0;
  return {
    file, title, mine, review, toSign, forReview, completed, blocked, awaiting, label,
    dueAt, description, signatureAssignedAt, reviewAssignedAt, assignedAt: Math.max(signatureAssignedAt, reviewAssignedAt),
  };
}

function matchesTask(t: OfficerTask, position: string, q: string) {
  const words = q.trim().toLowerCase().split(/\s+/).filter(Boolean);
  if (words.length === 0) return true;
  const hay = [t.title, t.description, text(t.file.doc.data.academicYear), position].join(" ").toLowerCase();
  return words.every((w) => hay.includes(w));
}

function taskLead(t: OfficerTask) {
  if (t.completed && !t.toSign && !t.forReview) return <KTile icon={I.coCheck} tone="green" />;
  if (t.forReview) return <KTile icon={I.clipboard} tone="blue" />;
  if (t.toSign) return <KTile icon={I.pen} tone="violet" />;
  return <KTile icon={I.file} tone="slate" />;
}
function duePill(t: OfficerTask) {
  if (!(t.toSign || t.forReview)) {
    const lbl = t.label === "Done" ? (t.mine?.status === "signed" ? "Signed" : "Reviewed") : t.label;
    return <KPill label={lbl} tone={statusTone(lbl)} />;
  }
  if (t.blocked) return <KPill label="After reviews" tone="warn" />;
  if (t.dueAt <= 0) return <KPill label={t.forReview ? "For review" : "To sign"} tone="violet" />;
  const n = daysUntil(t.dueAt);
  if (n < 0) return <KPill label="Overdue" tone="bad" />;
  if (n === 0) return <KPill label="Due today" tone="warn" />;
  if (n === 1) return <KPill label="Due tomorrow" tone="warn" />;
  return <KPill label={`Due ${shortDate(t.dueAt)}`} tone="outline" />;
}
function taskResult(t: OfficerTask) {
  const quoted = (r: Reviewer) => r.remarks.trim() ? ` “${r.remarks.trim()}”` : "";
  if (t.mine?.status === "signed") return `You signed on ${mediumDate(t.mine.signedAt) || "a recorded date"}.`;
  if (t.review?.status === "reviewed") return `You marked this reviewed on ${mediumDate(t.review.respondedAt) || "a recorded date"}.${quoted(t.review)}`;
  if (t.review?.status === "rejected") return `You requested changes on ${mediumDate(t.review.respondedAt) || "a recorded date"}.${quoted(t.review)}`;
  return "";
}

type HistoryEvent = { at: number; title: string; file: OfficerFile; detail: string; status: string };
function buildHistory(tasks: OfficerTask[]): HistoryEvent[] {
  const out: HistoryEvent[] = [];
  for (const t of tasks) {
    if (t.signatureAssignedAt > 0) out.push({ at: t.signatureAssignedAt, title: "Signature requested", file: t.file, detail: t.title, status: "Assigned" });
    if (t.reviewAssignedAt > 0) out.push({ at: t.reviewAssignedAt, title: "Assigned for review", file: t.file, detail: t.title, status: "Assigned" });
    if (t.mine?.status === "signed" && t.mine.signedAt > 0) out.push({ at: t.mine.signedAt, title: "You signed a document", file: t.file, detail: t.title, status: "Signed" });
    if (t.review && t.review.respondedAt > 0) {
      const rej = t.review.status === "rejected";
      out.push({
        at: t.review.respondedAt,
        title: rej ? "You rejected a review" : "You reviewed a document",
        file: t.file,
        detail: [t.title, t.review.remarks].filter((s) => s.trim()).join("\n"),
        status: rej ? "Rejected" : "Reviewed",
      });
    }
  }
  return out.sort((a, b) => b.at - a.at);
}

// ---- Shared Sheets & Dock -----------------------------------------------------------------------------------------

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

function ReasonSheet({ onCancel, onConfirm }: { onCancel: () => void; onConfirm: (remarks: string) => void }) {
  const [value, setValue] = useState("");
  const [missing, setMissing] = useState(false);
  return (
    <div className="k-sheet-scrim" role="presentation" onClick={onCancel}>
      <div className="k-sheet" role="dialog" aria-modal="true" aria-label="Request changes?" onClick={(e) => e.stopPropagation()}>
        <span className="k-sheet-handle" aria-hidden="true" />
        <h2>Request changes?</h2>
        <p>The President sees your remarks. Signing stays closed until a new version is uploaded.</p>
        <label className="k-reason-label" htmlFor="off-reason">What needs to change (required)</label>
        <textarea id="off-reason" className="k-reason-field" value={value} maxLength={500} placeholder="Explain what to fix"
          onChange={(e) => { setValue(e.target.value); if (missing && e.target.value.trim()) setMissing(false); }} />
        <div className="k-reason-foot"><span>Visible to everyone on this document.</span><span>{value.length}/500</span></div>
        {missing && <p className="k-reason-err" role="alert"><I.alert /><span>Add a reason before continuing.</span></p>}
        <div className="k-sheet-actions">
          <button type="button" className="k-button" onClick={onCancel}>Cancel</button>
          <button type="button" className="k-button danger-solid" onClick={() => {
            const clean = value.trim();
            if (!clean) { setMissing(true); return; }
            onConfirm(clean);
          }}>Request changes</button>
        </div>
      </div>
    </div>
  );
}

function SwitchWorkspaceSheet({ roles, currentOrgId, onClose }: { roles: WorkspaceRole[]; currentOrgId: string; onClose: () => void }) {
  const others = roles.filter((r) => !isCurrentRole(r, "officer", currentOrgId));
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

const OFFICER_TABS: { key: string; label: string; icon: Glyph }[] = [
  { key: "home", label: "Home", icon: I.navHome },
  { key: "tasks", label: "Tasks", icon: I.navTasks },
  { key: "documents", label: "Documents", icon: I.navDocument },
  { key: "messages", label: "Messages", icon: I.navMessages },
  { key: "profile", label: "Profile", icon: I.navProfile },
];

function OfficerDock({ orgId, tab }: { orgId: string; tab: string }) {
  const base = `officer/${encodeURIComponent(orgId)}`;
  return (
    <nav className="sh-dock" aria-label="Officer navigation">
      {OFFICER_TABS.map(({ key, label, icon: Icon }) => {
        const on = tab === key;
        return (
          <a key={key} href={`#/${base}/${key}`} className={on ? "on" : ""} aria-current={on ? "page" : undefined}>
            <span className="dock-icon"><Icon /></span>
            <span className="dock-label">{label}</span>
          </a>
        );
      })}
    </nav>
  );
}

function OfficerRoleChip({ label, roles, orgId }: { label: string; roles: WorkspaceRole[]; orgId: string }) {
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
            const on = isCurrentRole(r, "officer", orgId);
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

// ---- Main Workspace Component -------------------------------------------------------------------------------------

export function OfficerWorkspace({ route }: { route: string[] }) {
  const { uid, user, profile, memberships, orgs, access, signOut } = useSession();
  const requestedOrg = route[1] ?? "";
  const section = route[2] || "home";
  const taskSource = route[3] || "";
  const taskId = route[4] || "";

  const assignments = useMemo(() => currentOfficerAssignments(memberships, orgs), [memberships, orgs]);
  const selected = useMemo(
    () => assignments.find((a) => a.org.id === requestedOrg) ?? assignments[0] ?? null,
    [assignments, requestedOrg],
  );
  const org: Org | null = selected?.org ?? null;
  const membership: Membership | null = selected?.membership ?? null;
  const orgId = org?.id ?? "";
  const base = orgId ? `officer/${encodeURIComponent(orgId)}` : "officer";

  const filesFeed = useLive(async () => {
    if (!orgId) return [] as OfficerFile[];
    const [orgDocs, renewals] = await Promise.all([
      query("organizationDocuments", { where: { organizationId: orgId } }),
      query("renewalRequirements", { where: { organizationId: orgId } }),
    ]);
    return [
      ...orgDocs.map((doc): OfficerFile => ({ source: "organizationDocuments", doc })),
      ...renewals.map((doc): OfficerFile => ({ source: "renewalRequirements", doc })),
    ];
  }, [orgId], 15000);

  const [filter, setFilter] = useState(0);
  const [search, setSearch] = useState("");
  const [reviewing, setReviewing] = useState(false);
  const [approveSheet, setApproveSheet] = useState<OfficerTask | null>(null);
  const [rejectSheet, setRejectSheet] = useState<OfficerTask | null>(null);
  const [switchOpen, setSwitchOpen] = useState(false);
  const [helpOpen, setHelpOpen] = useState(false);
  const [leaving, setLeaving] = useState(false);

  useEffect(() => { setFilter(0); setSearch(""); }, [section, orgId]);

  const roles = useMemo(() => workspaceRoles(access, memberships, orgs), [access, memberships, orgs]);
  const files = useMemo(() => filesFeed.data ?? [], [filesFeed.data]);
  const isManager = org ? text(org.data.adminUid) === uid : false;

  const tasks = useMemo(() => {
    if (!membership) return [] as OfficerTask[];
    return files.map((f) => buildTask(f, uid, membership, isManager)).filter((t) => t.mine || t.review);
  }, [files, uid, membership, isManager]);

  const allHistory = useMemo(() => buildHistory(tasks), [tasks]);

  const term = membership ? text(membership.data.officerTerm) || text(org?.data.currentAcademicYear) : "";
  const orgCode = org ? (org.code || org.name.split(/\s+/).filter((w) => w && !["of", "and", "the", "&"].includes(w.toLowerCase())).slice(0, 4).map((w) => w[0]).join("").toUpperCase()) : "";
  const position = membership?.position || "Officer";
  const brandLabel = membership && org ? [membership.position, org.code || org.name].filter(Boolean).join(" · ") : "Officer workspace";

  const filterTasks = (f: number, q: string) =>
    tasks.filter((t) => matchesTask(t, position, q) && (f === 1 ? t.toSign : f === 2 ? t.forReview : f === 3 ? t.completed && !t.toSign && !t.forReview : true))
      .sort((a, b) => ((a.toSign || a.forReview ? 0 : 1) - (b.toSign || b.forReview ? 0 : 1))
        || ((a.dueAt > 0 ? a.dueAt : Number.MAX_SAFE_INTEGER) - (b.dueAt > 0 ? b.dueAt : Number.MAX_SAFE_INTEGER))
        || (b.assignedAt - a.assignedAt));

  const filterDocs = (f: number, q: string) =>
    files.filter((file) => {
      const d = file.doc.data;
      if (d.archived === true) return false;
      const cat = text(d.documentCategory).toLowerCase();
      if (f === 1 && !(file.source === "renewalRequirements" || cat === "renewal")) return false;
      if (f === 2 && cat !== "activity") return false;
      if (f === 3 && cat !== "reports") return false;
      const t = membership ? buildTask(file, uid, membership, isManager) : null;
      return t ? matchesTask(t, position, q) : true;
    }).sort((a, b) => docDate(b.doc) - docDate(a.doc));

  const filterHistory = (f: number, q: string) => {
    const statusKey = ["", "Signed", "Reviewed", "Rejected"][f] || "";
    const needle = q.trim().toLowerCase();
    return allHistory.filter((e) => (!statusKey || e.status === statusKey) && (!needle || (e.title + " " + e.detail).toLowerCase().includes(needle)));
  };

  async function submitReview(t: OfficerTask, decision: "reviewed" | "rejected", remarks: string) {
    if (reviewing) return;
    const requestId = text(reviewingOf(t.file.doc.data)?.requestId);
    if (!requestId) { toast("This review request is no longer active."); return; }
    if (decision === "rejected" && !remarks.trim()) return;
    setReviewing(true);
    toast("Saving your review…");
    try {
      await orgWorkflow({ command: "review_document", path: t.file.doc.path, requestId, decision, remarks });
      toast(decision === "reviewed" ? "Review recorded." : "Changes requested. The President is notified.");
      void filesFeed.reload();
    } catch (e) {
      toast(e instanceof Error && e.message ? e.message : "Could not save your review. Please try again.");
    } finally {
      setReviewing(false);
    }
  }

  const openTask = (f: OfficerFile) => go(`${base}/task/${f.source}/${encodeURIComponent(f.doc.id)}`);
  const openDoc = (f: OfficerFile) => go(`doc/${f.source}/${encodeURIComponent(f.doc.id)}`);

  const activeTask = section === "task" ? tasks.find((t) => t.file.source === taskSource && t.file.doc.id === taskId) ?? null : null;
  const hasDecisionBar = section === "task" && !!activeTask && (activeTask.forReview || activeTask.toSign);
  const hideDock = !org || !membership || section === "profile" || section === "settings" || section === "history" || section === "task" || hasDecisionBar;
  const activeDockTab = section === "task" ? "tasks" : section === "history" ? "documents" : section === "settings" ? "profile" : section;

  const back = (fallback: string) => () => (history.length > 1 ? history.back() : go(fallback));

  // ---- Missing assignment state ----
  if (!org || !membership) {
    return (
      <div className="officer-shell no-dock">
        <div className="sh-page">
          <div className="off-brand">
            <img src="/assets/univia-logo.png" alt="" />
            <div className="off-brand-copy"><h1>Univia</h1><span className="off-brand-sub">Officer workspace</span></div>
            <BellGem />
          </div>
          <KState icon={I.idCard} title="No current officer assignment"
            body="Your organization's President can assign you a position and academic year. Your Student access is unchanged."
            action={["Go to Student Home", () => go("home")]} />
        </div>
      </div>
    );
  }

  const failed = !!filesFeed.error && !filesFeed.data;
  const loading = !filesFeed.data && !filesFeed.error;
  const ready = !failed && !loading;

  function renderTaskRow(t: OfficerTask) {
    const ay = text(t.file.doc.data.academicYear);
    return (
      <KRow key={t.file.doc.path} lead={taskLead(t)} title={t.title}
        meta={joinMeta(t.forReview ? "Review" : t.toSign ? "Sign" : t.label, ay ? `AY ${ay}` : "")}
        trail={duePill(t)} below onClick={() => openTask(t.file)} />
    );
  }

  let body: ReactNode = null;
  if (failed) {
    body = <KState icon={I.wifiOff} title="Officer data couldn't load"
      body="Check your connection, then try again. Counts stay hidden until the data loads, so nothing shows a false zero."
      action={["Try again", () => void filesFeed.reload()]} />;
  } else if (loading) {
    body = <p className="k-loading">Loading officer workspace…</p>;
  } else if (section === "home") {
    const pending = tasks.filter((t) => t.toSign || t.forReview)
      .sort((a, b) => (a.dueAt > 0 ? a.dueAt : Number.MAX_SAFE_INTEGER) - (b.dueAt > 0 ? b.dueAt : Number.MAX_SAFE_INTEGER));
    const first = text(profile?.firstName) || text(profile?.fullName).trim().split(/\s+/)[0] || "Officer";
    const nearest = pending.find((t) => t.dueAt > 0);
    const nearestWhen = nearest ? (daysUntil(nearest.dueAt) === 0 ? "today" : daysUntil(nearest.dueAt) === 1 ? "tomorrow" : shortDate(nearest.dueAt)) : "";
    const recent = allHistory.slice(0, 3);
    body = (<>
      <div className="sh-hero">
        <img className="sh-hero-soft" src="/assets/campus-entrance.jpg" alt="" />
        <img className="sh-hero-photo" src="/assets/campus-entrance.jpg" alt="" />
        <div className="sh-hero-copy">
          <p className="sh-hero-eyebrow">{eyebrow(term)}</p>
          <h2>{greeting()}, {first}</h2>
          <p>{pending.length === 0 ? "You're all caught up on reviews and signatures."
            : <><strong>{plural(pending.length, "task")}</strong>{pending.length === 1 ? " needs you." : " need you."}{nearestWhen ? ` The nearest is due ${nearestWhen}.` : ""}</>}</p>
        </div>
      </div>

      <KSection title="Your assignment" />
      <KGroup gap={20}>
        <KRow lead={<Face name={org.name} id={org.id} url={org.avatarUrl} size={40} code={org.code} />}
          title={org.name} meta={joinMeta(position, term ? `AY ${term}` : "")}
          trail={<KPill label="Current" tone="ok" />} onClick={() => go(`orgs/${encodeURIComponent(org.id)}`)} />
      </KGroup>

      <KSection title="Needs your action" trailing={pending.length > 0 ? <span className="k-count-badge">{pending.length}</span> : undefined} />
      {pending.length === 0
        ? <KState icon={I.checkCircleLine} title="You're all caught up" body="Reviews and signatures assigned to you appear here." />
        : <KGroup gap={20}>{pending.map(renderTaskRow)}</KGroup>}

      <KSection title="Tools" />
      <div className="sh-tools off-tools">
        <button type="button" className="sh-tool sh-glass" onClick={() => go(`${base}/documents`)}><Gem tone="violet"><I.file /></Gem><span>Documents</span></button>
        <button type="button" className="sh-tool sh-glass" onClick={() => go(`messages/officers_${encodeURIComponent(org.id)}`)}><Gem tone="blue"><I.message /></Gem><span>Officers chat</span></button>
        <button type="button" className="sh-tool sh-glass" onClick={() => go("home")}><Gem tone="green"><I.home /></Gem><span>Student Home</span></button>
      </div>

      <KSection title="Recent activity" trailing={<button type="button" className="k-section-link" onClick={() => go(`${base}/history`)}>Document history</button>} />
      {recent.length === 0
        ? <p className="k-prose">Your recorded reviews and signatures appear here.</p>
        : (
          <KGroup gap={8}>
            {recent.map((e, i) => (
              <KRow key={`${e.file.doc.path}-${e.status}-${i}`}
                lead={<KTile icon={e.status === "Signed" ? I.pen : e.status === "Assigned" ? I.clock : e.status === "Rejected" ? I.alert : I.coCheck}
                  tone={e.status === "Rejected" ? "rose" : e.status === "Assigned" ? "slate" : "green"} />}
                title={e.title} meta={joinMeta(e.detail.split("\n")[0], shortDate(e.at))}
                onClick={() => openDoc(e.file)} />
            ))}
          </KGroup>
        )}
    </>);
  } else if (section === "tasks") {
    const shown = filterTasks(filter, search);
    const narrowed = filter !== 0 || !!search.trim();
    if (shown.length === 0) {
      body = <KState icon={I.clipboard} title={narrowed ? "No tasks match" : "No tasks yet"}
        body={narrowed ? "No tasks match this view." : "Reviews and signatures assigned to you appear here."}
        action={narrowed ? ["Show all tasks", () => { setFilter(0); setSearch(""); }] : undefined} />;
    } else if (filter === 0) {
      const todo = shown.filter((t) => t.toSign || t.forReview);
      const done = shown.filter((t) => !(t.toSign || t.forReview));
      body = (<>
        {todo.length > 0 && (<><KSection title="To do" trailing={<span className="k-count-badge">{todo.length}</span>} /><KGroup gap={20}>{todo.map(renderTaskRow)}</KGroup></>)}
        {done.length > 0 && (<><KSection title="Done" /><KGroup gap={20}>{done.map(renderTaskRow)}</KGroup></>)}
      </>);
    } else {
      body = (<><p className="off-list-count">{plural(shown.length, "task")}</p><KGroup gap={20}>{shown.map(renderTaskRow)}</KGroup></>);
    }
  } else if (section === "task") {
    if (!activeTask) {
      body = <KState icon={I.info} title="This task is unavailable" body="It may have been cancelled or reassigned. Go back to My tasks to check your assignments." />;
    } else {
      const t = activeTask;
      const ay = text(t.file.doc.data.academicYear) || term;
      const doneNote = taskResult(t);
      body = (<>
        <div className="k-card">
          <div className="k-identity-row">
            {taskLead(t)}
            <span><strong>{t.title}</strong><small>{joinMeta(orgCode, ay ? `AY ${ay}` : "", position)}</small></span>
          </div>
          <div className="k-meta-flow">
            {duePill(t)}
            {t.dueAt > 0 && <span className="k-meta-fact"><I.calendar />Due {mediumDate(t.dueAt)}</span>}
          </div>
          <p className="off-task-desc">{t.description || `Your organization requested your ${t.forReview ? "review of this document." : "signature on this document."}`}</p>
        </div>

        {doneNote && !t.toSign && !t.forReview ? <KNote>{doneNote}</KNote>
          : t.blocked ? <KNote warn>You can sign after the required reviews are recorded. Signatures can then be added in any order.</KNote> : null}

        <KSection title="Document" />
        <KGroup gap={20}>
          <KRow lead={<KTile icon={I.file} tone="violet" />} title="Open document"
            meta={`Preview the pages${t.toSign && !t.blocked ? ", then draw your signature" : ""}`} onClick={() => openDoc(t.file)} />
          <KRow lead={<KTile icon={I.users} tone="blue" />} title="Signature flow"
            meta="Reviewers, signers and their status" onClick={() => openDoc(t.file)} />
        </KGroup>

        <KSection title="Details" />
        <KGroup gap={20}>
          <div className="k-kv-row"><span>Organization</span><strong>{org.name}</strong></div>
          <div className="k-kv-row"><span>Academic year</span><strong>{ay || "Not set"}</strong></div>
          <div className="k-kv-row"><span>Your position</span><strong>{position}</strong></div>
          <div className="k-kv-row"><span>Due date</span><strong>{mediumDate(t.dueAt) || "No due date"}</strong></div>
        </KGroup>

        {t.review?.remarks.trim() && (<><KSection title="Your review remarks" /><p className="k-prose">{t.review.remarks}</p></>)}
        <p className="off-fine">Reviews come first. After that, signatures can be added in any order. Decisions are recorded against your verified account.</p>
      </>);
    }
  } else if (section === "documents") {
    const shown = filterDocs(filter, search);
    const narrowed = filter !== 0 || !!search.trim();
    body = (<>
      {shown.length === 0 ? (
        <KState icon={I.file} title={narrowed ? "No documents match" : "No documents yet"}
          body={narrowed ? "No organization documents match this filter or search." : "No organization documents are shared with officers yet."}
          action={narrowed ? ["Show all documents", () => { setFilter(0); setSearch(""); }] : undefined} />
      ) : (<>
        <p className="off-list-count">{plural(shown.length, "document")}</p>
        <KGroup gap={20}>
          {shown.map((f) => {
            const d = f.doc.data;
            const rev = requiredReviews(d).find((r) => r.userId === uid);
            const rawLabel = rev?.status === "pending" && !reviewCancelled(d) ? "Your review"
              : rev?.status === "rejected" ? "Review rejected"
              : signingLabel(d, uid).replace(/^For Your Signature$/, "Your signature");
            const ay = text(d.academicYear);
            return (
              <KRow key={f.doc.path} lead={<KTile icon={I.file} tone="violet" />}
                title={text(d.fileName) || text(d.requirementName) || "Organization document"}
                meta={joinMeta(f.source === "renewalRequirements" ? "Renewal" : text(d.documentCategory), ay ? `AY ${ay}` : "")}
                trail={<KPill label={rawLabel} tone={statusTone(rawLabel)} />} below onClick={() => openDoc(f)} />
            );
          })}
        </KGroup>
      </>)}
      <KGroup gap={8}>
        <KRow lead={<KTile icon={I.clock} tone="slate" />} title="Document history" meta="Your recorded reviews and signatures"
          onClick={() => go(`${base}/history`)} />
      </KGroup>
    </>);
  } else if (section === "history") {
    const events = filterHistory(filter, search);
    const narrowed = filter !== 0 || !!search.trim();
    body = events.length === 0
      ? <KState icon={I.clock} title="No activity in this view" body="Your recorded reviews and signatures appear here."
          action={narrowed ? ["Show all", () => { setFilter(0); setSearch(""); }] : undefined} />
      : (
        <KGroup gap={20}>
          {events.map((e, i) => (
            <KRow key={`${e.file.doc.path}-${e.status}-${i}`}
              lead={<KTile icon={e.status === "Signed" ? I.pen : e.status === "Assigned" ? I.clock : e.status === "Rejected" ? I.alert : I.coCheck}
                tone={e.status === "Rejected" ? "rose" : e.status === "Assigned" ? "slate" : "green"} />}
              title={e.title} meta={joinMeta(e.detail.replace(/\n/g, " "), mediumDate(e.at))}
              trail={<KPill label={e.status} tone={statusTone(e.status)} />} below onClick={() => openDoc(e.file)} />
          ))}
        </KGroup>
      );
  } else if (section === "messages") {
    const q = search.trim().toLowerCase();
    const rows = [
      { title: "Officers & management", sub: `${org.name} · current officers and the President`, officers: true },
      { title: "Members", sub: `${org.name} · all approved members`, officers: false },
    ].filter((r) => (filter === 0 || (filter === 1) === r.officers) && (!q || `${r.title} ${r.sub}`.toLowerCase().includes(q)));
    body = (<>
      {rows.length === 0
        ? <KState icon={I.message} title="No conversations match" body="Try another name." />
        : (
          <KGroup gap={12}>
            {rows.map((r) => (
              <KRow key={r.title}
                lead={r.officers ? <KTile icon={I.idCard} tone="blue" /> : <Face name={org.name} id={org.id} url={org.avatarUrl} size={40} code={org.code} />}
                title={r.title} meta={r.sub}
                onClick={() => go(r.officers ? `messages/officers_${encodeURIComponent(org.id)}` : `messages/${encodeURIComponent(org.id)}`)} />
            ))}
          </KGroup>
        )}
      <p className="off-fine">These are organization group conversations. Everyone authorized for the group can read its messages.</p>
    </>);
  } else if (section === "profile") {
    const value = (k: string) => text(profile?.[k]);
    const name = value("fullName") || [value("firstName"), value("lastName")].filter(Boolean).join(" ") || "Organization officer";
    const email = user?.email ?? value("email");
    const photo = value("profileImageUrl") || value("avatarUrl");
    const initials = name.split(/\s+/).filter(Boolean).slice(0, 2).map((w) => w.charAt(0)).join("").toUpperCase() || "?";
    const copyId = async () => { try { await navigator.clipboard.writeText(value("studentId")); toast("School ID copied"); } catch { /* unavailable */ } };
    body = (<>
      <div className="k-card k-identity">
        <div className="k-identity-top">
          <button type="button" className="k-avatar" onClick={() => go("profile/photo")} aria-label="Change profile photo">
            <span className="k-avatar-ring" /><span className="k-avatar-gap" />
            <span className="k-avatar-face">{initials}{photo && <img src={photo} alt="" />}</span>
            <span className="k-avatar-badge"><I.camera /></span>
          </button>
          <div className="k-identity-copy">
            <h2>{name}</h2>
            <div className="k-flow">
              {value("studentId") && <button type="button" className="k-id-chip" onClick={() => void copyId()} aria-label={`School ID ${value("studentId")}. Copy`}>{value("studentId")}<I.copy /></button>}
              {email && <span className="k-email">{email}</span>}
            </div>
            <div className="k-flow tags">
              <KPill label={position} tone="violet" dot={false} />
              <KPill label={orgCode || org.name} tone="outline" dot={false} />
            </div>
          </div>
        </div>
        <hr />
        <div className="k-facts">
          <div className="k-fact violet" aria-label={`Active term: ${term || "Not set"}`}><I.calendar /><span><small>Active term</small><strong>{term || "Not set"}</strong></span></div>
          <div className="k-fact blue" aria-label="Access level: Officer"><I.shieldLine /><span><small>Access level</small><strong>Officer</strong></span></div>
        </div>
      </div>

      <KSection title="Workspace" />
      <KGroup gap={20}>
        <KRow lead={<KTile icon={I.building} tone="violet" />}
          title={<span className="k-title-with-pill">Switch workspace<KPill label="Active" tone="ok" dot={false} /></span>}
          meta={joinMeta(org.name, position)} onClick={() => setSwitchOpen(true)} />
        <KRow lead={<KTile icon={I.home} tone="blue" />} title="Student Home" meta="Your own memberships and applications" onClick={() => go("home")} />
        <KRow lead={<KTile icon={I.clock} tone="green" />} title="Document history" meta="Your recorded reviews and signatures" onClick={() => go(`${base}/history`)} />
      </KGroup>

      <KSection title="Account & app" />
      <KGroup gap={20}>
        <KRow lead={<KTile icon={I.sliders} tone="slate" />} title="Settings" meta="App settings, notifications and password" onClick={() => go(`${base}/settings`)} />
        <KRow lead={<KTile icon={I.help} tone="slate" />} title="Help & support" onClick={() => setHelpOpen(true)} />
      </KGroup>

      <KSection title="Login" />
      <KGroup gap={8}>
        <KRow lead={<KTile icon={I.logout} tone="rose" />} title="Sign out" danger chevron={false}
          meta={email ? `Signed in as ${email}` : undefined} onClick={() => setLeaving(true)} />
      </KGroup>
    </>);
  } else if (section === "settings") {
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
  }

  const showSearch = ["tasks", "documents", "history", "messages"].includes(section);
  const searchHint = section === "tasks" ? "Search tasks" : section === "history" ? "Search history" : section === "messages" ? "Search conversations" : "Search documents";
  const chipItems: [string, number | null][] = section === "tasks"
    ? (["All", "To sign", "For review", "Done"].map((l, i) => [l, ready ? filterTasks(i, "").length : null]))
    : section === "documents"
    ? (["All", "Renewal", "Activity", "Reports"].map((l, i) => [l, ready ? filterDocs(i, "").length : null]))
    : section === "history"
    ? (["All", "Signed", "Reviewed", "Rejected"].map((l, i) => [l, ready ? filterHistory(i, "").length : null]))
    : section === "messages"
    ? [["All", null], ["Officers", null], ["Members", null]]
    : [];

  return (
    <div className={hideDock ? "officer-shell no-dock" : "officer-shell"}>
      <div className={hasDecisionBar ? "sh-page with-bar" : "sh-page"}>
        {section === "home" && (
          <div className="off-brand">
            <img src="/assets/univia-logo.png" alt="" />
            <div className="off-brand-copy">
              <h1>Univia</h1>
              <OfficerRoleChip label={brandLabel} roles={roles} orgId={orgId} />
            </div>
            <BellGem />
          </div>
        )}
        {section === "tasks" && <KHeader title="My tasks" subtitle="Reviews and signatures assigned to you." actions={<BellGem />} />}
        {section === "documents" && <KHeader title="Documents" subtitle="Files your organization shares with officers." actions={<BellGem />} />}
        {section === "messages" && <KHeader title="Messages" subtitle="Group chats for officers and members." actions={<BellGem />} />}
        {section === "profile" && (
          <KHeader title="My profile" back={back(`${base}/home`)}
            actions={<button type="button" className="k-button k-edit" onClick={() => go("profile/edit")} aria-label="Edit profile"><I.pen />Edit</button>} />
        )}
        {section === "task" && <KHeader title="Task" back={back(`${base}/tasks`)} detail />}
        {section === "history" && <KHeader title="Document history" subtitle="Your recorded reviews and signatures." back={back(`${base}/documents`)} detail />}
        {section === "settings" && <KHeader title="Settings" back={back(`${base}/profile`)} detail />}

        {showSearch && (<>
          <div className="off-search-wrap">
            <div className="k-search with-icon">
              <I.search />
              <input value={search} onChange={(e) => setSearch(e.target.value)} placeholder={searchHint} aria-label={searchHint} />
            </div>
          </div>
          <KChips items={chipItems} selected={filter} onChoose={setFilter} />
        </>)}

        {body}
      </div>

      {hasDecisionBar && activeTask && (
        <div className="k-decision">
          <div className="k-decision-row">
            {activeTask.forReview ? (<>
              <button type="button" className="k-button danger wide-btn" disabled={reviewing} onClick={() => setRejectSheet(activeTask)}>Request changes</button>
              <button type="button" className="k-button primary" disabled={reviewing} onClick={() => setApproveSheet(activeTask)}><I.coCheck />Approve</button>
            </>) : activeTask.toSign ? (
              <button type="button" className="k-button primary" disabled={activeTask.blocked} onClick={() => openDoc(activeTask.file)}><I.pen />Sign document</button>
            ) : null}
          </div>
        </div>
      )}

      {!hideDock && <OfficerDock orgId={orgId} tab={activeDockTab} />}

      {approveSheet && (
        <InfoSheet title="Mark this document reviewed?"
          body="Your review is recorded against your account. Signing opens once every review is recorded."
          primary={["Mark reviewed", () => void submitReview(approveSheet, "reviewed", "")]}
          onClose={() => setApproveSheet(null)} />
      )}
      {rejectSheet && (
        <ReasonSheet onCancel={() => setRejectSheet(null)}
          onConfirm={(remarks) => { const target = rejectSheet; setRejectSheet(null); void submitReview(target, "rejected", remarks); }} />
      )}
      {switchOpen && <SwitchWorkspaceSheet roles={roles} currentOrgId={orgId} onClose={() => setSwitchOpen(false)} />}
      {helpOpen && (
        <InfoSheet title="Help & support" onClose={() => setHelpOpen(false)}
          body="Your position and academic year are assigned by your organization's President. Reviews and signatures are recorded against your verified account; signatures are drawn and can be added in any order after the required reviews." />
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
