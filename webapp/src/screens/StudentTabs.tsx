import { useEffect, useRef, useState, type ReactNode } from "react";
import { useSession, type Org } from "../lib/session";
import { query } from "../lib/db";
import { useLive, go } from "../lib/hooks";
import { colorFor, text } from "../lib/format";
import { isCurrentRole, workspaceRoles } from "../lib/roles";
import { AndroidIcon as I } from "../ui/androidIcons";
import { Face, FeedCard, toast, useFeed, useSaved } from "./StudentHome";
import { SmartMatchSheet } from "./SmartMatch";

/*
 * Copies of the Android student tabs: Orgs (BrowseOrgsFragment + BrowseOrgAdapter), Requests
 * (StudentApplicationsFragment), Messages (StudentChatsFragment) and Profile (StudentProfileFragment + AccountScreens),
 * built from the same CoordinatorKit pieces: header, chips with counts, glass groups of rows, tiles and pills.
 */

// ---- CoordinatorKit pieces ---------------------------------------------------------------------------------------

type Tone = "violet" | "blue" | "orange" | "green" | "rose" | "slate";
type PillTone = "ok" | "warn" | "bad" | "muted" | "violet" | "outline";
type Glyph = (p: { className?: string }) => ReactNode;

export function KHeader({ title, subtitle, back, actions, detail }: { title: string; subtitle?: ReactNode; back?: () => void; actions?: ReactNode; detail?: boolean }) {
  return (<>
    <div className={subtitle ? "k-header tight" : "k-header"}>
      {back && <button type="button" className="k-back" onClick={back} aria-label="Back"><I.coBack /></button>}
      <h1 className={detail ? "detail" : ""}>{title}</h1>
      {actions}
    </div>
    {subtitle && <p className="k-subtitle">{subtitle}</p>}
  </>);
}
export const KTile = ({ icon: G, tone, size = 40 }: { icon: Glyph; tone: Tone; size?: number }) =>
  <span className={`k-tile ${tone}`} style={{ width: size, height: size, borderRadius: size * 0.3 }} aria-hidden="true"><G /></span>;
export const KPill = ({ label, tone, dot = true }: { label: string; tone: PillTone; dot?: boolean }) =>
  <span className={`k-pill ${tone}`}>{dot && <i aria-hidden="true" />}{label}</span>;
export function KGroup({ children, gap = 14 }: { children: ReactNode; gap?: number }) {
  return <div className="k-group" style={{ marginBottom: gap + 5 }}>{children}</div>;
}
export function KRow({ lead, title, meta, trail, below, onClick, danger, chevron = true }: {
  lead?: ReactNode; title: ReactNode; meta?: ReactNode; trail?: ReactNode; below?: boolean; onClick?: () => void; danger?: boolean; chevron?: boolean;
}) {
  const body = (<>
    {lead}
    <span className="k-row-body">
      <strong className={danger ? "danger" : ""}>{title}</strong>
      {meta && <span className="k-row-meta">{meta}</span>}
      {trail && below && <span className="k-row-trail-below">{trail}</span>}
    </span>
    {trail && !below && <span className="k-row-trail">{trail}</span>}
    {onClick && chevron && <I.chevron className="k-chevron" />}
  </>);
  const cls = lead ? "k-row" : "k-row no-lead";
  return onClick ? <button type="button" className={cls} onClick={onClick}>{body}</button> : <div className={cls}>{body}</div>;
}
export function KSection({ title, trailing }: { title: string; trailing?: ReactNode }) {
  return <div className="k-section"><h2>{title}</h2>{trailing}</div>;
}
/** Filter chips with counts in their own badges; the row scrolls sideways when it doesn't fit. */
export function KChips({ items, selected, onChoose }: { items: [string, number | null][]; selected: number; onChoose: (i: number) => void }) {
  const strip = useRef<HTMLDivElement>(null);
  const [edges, setEdges] = useState("");
  const measure = () => { const el = strip.current; if (!el) return;
    const next = [el.scrollLeft > 1 ? "more-start" : "", el.scrollLeft + el.clientWidth < el.scrollWidth - 1 ? "more-end" : ""].filter(Boolean).join(" ");
    setEdges((e) => (e === next ? e : next)); };
  useEffect(() => { measure(); window.addEventListener("resize", measure); return () => window.removeEventListener("resize", measure); });
  return (
    <div ref={strip} className={edges ? `k-chips ${edges}` : "k-chips"} role="tablist" onScroll={measure}>
      {items.map(([label, n], i) => (
        <button key={label} type="button" role="tab" aria-selected={i === selected} className={i === selected ? "k-chip on" : "k-chip"} onClick={() => onChoose(i)}
          aria-label={n == null ? label : `${label}, ${n}`}>
          <span>{label}</span>{n != null && <span className="k-chip-count">{n}</span>}
        </button>
      ))}
    </div>
  );
}
export function KState({ icon: G, title, body, action }: { icon: Glyph; title: string; body: string; action?: [string, () => void] }) {
  return (
    <div className="k-state">
      <span className="k-state-icon"><G /></span>
      <h3>{title}</h3><p>{body}</p>
      {action && <button type="button" className="k-button" onClick={action[1]}>{action[0]}</button>}
    </div>
  );
}
/** CoordinatorKit.infoSheet: a bottom sheet with a title, body, Close and an optional main action. */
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
const initialsOf = (name: string) => name.split(/\s+/).filter((w) => w && !["of", "and", "the", "&"].includes(w.toLowerCase())).slice(0, 3).map((w) => w.charAt(0)).join("").toUpperCase();
/** CoordinatorKit.orgAvatar without a photo: the organization's monogram in its colour. */
const Monogram = ({ name, id, size = 40 }: { name: string; id: string; size?: number }) => {
  const label = initialsOf(name).slice(0, 3) || "O";
  return <span className="sh-face" style={{ width: size, height: size, background: colorFor(id || name), fontSize: size * (label.length >= 3 ? 0.28 : 0.34) }} aria-hidden="true">{label}</span>;
};

/** The bell on a raised white disc (the directory header on Android). */
function RaisedBell() {
  return <button type="button" className="k-raised-bell" onClick={() => go("notifications")} aria-label="Notifications"><I.bell /></button>;
}

// ---- Orgs (fragment_browse_orgs.xml) -------------------------------------------------------------------------------

export function OrgsTab() {
  const { memberships, orgs } = useSession();
  const [search, setSearch] = useState("");
  const [filter, setFilter] = useState(0);
  const [smartOpen, setSmartOpen] = useState(false);
  const status = (o: Org) => {
    const m = memberships.find((x) => x.organizationId === o.id && ["approved", "pending"].includes(x.status));
    return m?.status === "approved" ? "joined" : m?.status === "pending" ? "pending" : "available";
  };
  const recruitment = (o: Org) => text(o.data.recruitmentStatus).toLowerCase();
  const open = (o: Org) => !["joined", "pending"].includes(status(o)) && !["closed", "full"].includes(recruitment(o));
  const all = [...orgs.values()].filter((o) => o.name).sort((a, b) => a.name.localeCompare(b.name));
  const lists = [all, all.filter(open), all.filter((o) => status(o) === "joined"), all.filter((o) => status(o) === "pending")];
  const q = search.trim().toLowerCase();
  const shown = (lists[filter] ?? all)
    .filter((o) => !q || [o.name, o.code, text(o.data.organizationCategory), text(o.data.category), text(o.data.interests), text(o.description)].some((f) => f.toLowerCase().includes(q)));
  return (
    <div className="sh-page tab-orgs">
      <div className="k-title-row"><h1 className="k-tab-title">Organizations</h1><RaisedBell /></div>
      <p className="k-intro">Find an organization and apply to join.</p>
      <input className="k-search" type="search" placeholder="Search name, code or interest" value={search} onChange={(e) => setSearch(e.target.value)} aria-label="Search organizations" />
      <div className="k-chip-gap" />
      <KChips items={[["All", lists[0]!.length], ["Open to join", lists[1]!.length], ["My organizations", lists[2]!.length], ["Under review", lists[3]!.length]]} selected={filter} onChoose={setFilter} />
      {/* Android btnSmartMatch (2026-11-21): glossy violet AI button with the sparkle, title, caption and arrow. */}
      <button type="button" className="k-smart" aria-label="Find an organization for me. AI picks based on your interests." onClick={() => setSmartOpen(true)}>
        <span className="k-smart-icon"><I.aiSparkle /></span>
        <span className="k-smart-copy"><strong>Find an organization for me</strong><small>AI picks based on your interests</small></span>
        <span className="k-smart-arrow"><I.chevron /></span>
      </button>
      <p className="k-count">{shown.length} {shown.length === 1 ? "organization" : "organizations"} · A to Z</p>
      {shown.length === 0 && <p className="k-empty-line">No organizations found.</p>}
      {shown.map((o) => {
        const s = status(o), r = recruitment(o);
        const category = [text(o.data.organizationCategory)].filter((c) => c && !["normal", "available", "joined", "pending"].includes(c.toLowerCase()))[0] ?? "";
        const meta = [category, o.memberCount === 1 ? "1 member" : `${o.memberCount} members`].filter(Boolean).join(" · ");
        const code = (o.code || initialsOf(o.name)).slice(0, 4).toUpperCase();
        const label = s === "joined" ? "Member" : s === "pending" ? "Under review" : r === "full" ? "Full" : r === "closed" ? "Closed" : "";
        const tone: PillTone = s === "joined" ? "ok" : s === "pending" ? "warn" : "muted";
        return (
          <button type="button" key={o.id} className="k-org sh-glass" onClick={() => go(`orgs/${o.id}`)} aria-label={[o.name, meta, label].filter(Boolean).join(", ")}>
            <span className="k-org-face" style={{ background: o.color || "#7C3AED", fontSize: code.length >= 4 ? 10 : 13 }}>
              {code}{o.avatarUrl && <img src={o.avatarUrl} alt="" />}
            </span>
            <span className="k-org-body"><strong>{o.name}</strong><span>{meta}</span></span>
            {label && <KPill label={label} tone={tone} dot={false} />}
          </button>
        );
      })}
      <div className="k-after-list">
        <KGroup gap={14}>
          <KRow lead={<KTile icon={I.plus} tone="blue" />} title="Start a new organization" meta="Send a request to the Coordinator. If approved, you become its President."
            onClick={() => go("orgs/new")} />
        </KGroup>
      </div>
      {smartOpen && <SmartMatchSheet onClose={() => setSmartOpen(false)} />}
    </div>
  );
}

// ---- Requests (StudentApplicationsFragment) ---------------------------------------------------------------------------

type RequestRecord = { id: string; organizationId: string; organizationName: string; status: string; at: number; organizationRequest: boolean; stage: string; reason: string };
const filterOf = (status: string) => ({ pending: 1, revision: 1, approved: 2, rejected: 3, denied: 3 } as Record<string, number>)[status.toLowerCase()] ?? -1;
const statusLabel = (r: RequestRecord) => {
  switch (r.status.toLowerCase()) {
    case "approved": return r.organizationRequest ? "Approved" : "Member";
    case "pending": return r.stage === "coordinator" ? "Awaiting Coordinator" : "Under review";
    case "revision": return "Needs revision";
    case "rejected": case "denied": return "Not approved";
    default: return "Check status";
  }
};
const sent = (ms: number) => (ms ? `Sent ${new Date(ms).toLocaleDateString("en-US", { month: "short", day: "numeric" })}` : "");

export function RequestsTab() {
  const { uid, memberships, orgs } = useSession();
  const [filter, setFilter] = useState(0);
  const [sheet, setSheet] = useState<RequestRecord | null>(null);
  const orgRequests = useLive(() => query("adminApplications", { where: { uid } }), [uid]);
  const records: RequestRecord[] = [
    ...memberships.map((m) => ({ id: m.id, organizationId: m.organizationId, organizationName: m.organizationName, status: m.status, at: m.at, organizationRequest: false,
      stage: text(m.data.approvalStage), reason: "" })),
    ...(orgRequests.data ?? []).map((d) => ({ id: d.id, organizationId: text(d.data.organizationId), organizationName: text(d.data.organizationName), status: text(d.data.status) || "pending",
      at: Number(d.data.createdAt ?? 0) || 0, organizationRequest: true, stage: "", reason: text(d.data.rejectionReason) })),
  ];
  const name = (r: RequestRecord) => r.organizationName || orgs.get(r.organizationId)?.name || (r.organizationRequest ? "New organization" : "Organization");
  const visible = (f: number) => records.filter((r) => f === 0 || filterOf(r.status) === f).sort((a, b) => b.at - a.at || a.id.localeCompare(b.id));
  const loading = !orgRequests.data && !orgRequests.error;
  const counts = loading ? [] : [0, 1, 2, 3].map((f) => visible(f).length);
  const shown = visible(filter);
  const tone = (r: RequestRecord): PillTone => (filterOf(r.status) === 2 ? "ok" : filterOf(r.status) === 3 ? "bad" : "warn");
  const open = (r: RequestRecord) => { if (!r.organizationRequest) { if (r.organizationId) go(`orgs/${r.organizationId}`); } else setSheet(r); };
  return (
    <div className="sh-page tab-requests">
      <KHeader title="Requests" subtitle={<>Your membership applications and <span className="k-nowrap">new-organization</span> requests.</>} />
      <KGroup gap={16}>
        <KRow lead={<KTile icon={I.plus} tone="blue" />} title="Start a new organization" meta="Send a request to the Coordinator. If approved, you become its President."
          onClick={() => go("orgs/new")} />
      </KGroup>
      <KChips items={[["All", counts[0] ?? null], ["Under review", counts[1] ?? null], ["Member", counts[2] ?? null], ["Not approved", counts[3] ?? null]]} selected={filter} onChoose={setFilter} />
      {loading ? <p className="k-loading">Loading your requests…</p>
        : orgRequests.error && !orgRequests.data ? <KState icon={I.wifiOff} title="Your requests couldn't load" body="Check your connection, then try again." action={["Try again", () => void orgRequests.reload()]} />
        : shown.length === 0 ? (filter === 0
          ? <KState icon={I.inbox} title="No requests yet" body="Apply to an organization from Orgs, or request a new one above." action={["Explore organizations", () => go("orgs")]} />
          : <KState icon={I.inbox} title="Nothing in this view" body="Try another filter." action={["Show all", () => setFilter(0)]} />)
        : (<>
          <p className="k-count">{shown.length} {shown.length === 1 ? "request" : "requests"} · newest first</p>
          <KGroup gap={12}>
            {shown.map((r) => (
              <KRow key={(r.organizationRequest ? "a:" : "m:") + r.id} onClick={() => open(r)}
                lead={r.organizationRequest ? <KTile icon={I.flag} tone="orange" /> : <Monogram name={name(r)} id={r.organizationId} />}
                title={name(r)} meta={[r.organizationRequest ? "New organization" : "Membership", sent(r.at)].filter(Boolean).join("  ·  ")}
                trail={<KPill label={statusLabel(r)} tone={tone(r)} />} />
            ))}
          </KGroup>
        </>)}
      {sheet && (
        <InfoSheet title={name(sheet)} onClose={() => setSheet(null)}
          body={filterOf(sheet.status) === 3 ? `Not approved by the Coordinator.${sheet.reason ? `\n\nReason: ${sheet.reason}` : ""}\n\nYou can edit the request, attach the documents again and send it back.`
            : filterOf(sheet.status) === 2 ? "Approved. The organization was created and you are its President. Open the President workspace from your Profile."
            : `${statusLabel(sheet)}. The Coordinator reviews your name, description and five documents. If approved, the organization is created and you become its President; the President workspace then opens from your Profile.`}
          primary={filterOf(sheet.status) === 3 ? ["Edit and resubmit", () => go(`orgs/new/${encodeURIComponent(sheet.id)}`)]
            : filterOf(sheet.status) === 2 && sheet.organizationId ? ["Open President workspace", () => go(`manage/${sheet.organizationId}`)] : undefined} />
      )}
    </div>
  );
}

// ---- Messages (fragment_student_chats.xml + item_student_chat_room.xml) ----------------------------------------------

const chatTime = (ms: number) => {
  if (!ms) return "";
  const d = new Date(ms), now = new Date();
  return d.toDateString() === now.toDateString() ? d.toLocaleTimeString("en-US", { hour: "numeric", minute: "2-digit" }) : d.toLocaleDateString("en-US", { month: "short", day: "numeric" });
};

export function MessagesTab() {
  const { memberships, orgs } = useSession();
  const [search, setSearch] = useState("");
  const rooms = memberships.filter((m) => m.status === "approved").map((m) => orgs.get(m.organizationId)).filter((o): o is Org => !!o);
  const key = rooms.map((o) => o.id).join(",");
  const latest = useLive(async () => Promise.all(rooms.map(async (o) => {
    const [last] = await query(`chats/${o.id}/messages`, { orderBy: "createdAt", desc: true, limit: 1 });
    return { org: o, last: last?.data ?? null };
  })), [key], 10000);
  const q = search.trim().toLowerCase();
  const list = (latest.data ?? []).slice().sort((a, b) => Number(b.last?.createdAt ?? 0) - Number(a.last?.createdAt ?? 0))
    .filter((r) => !q || r.org.name.toLowerCase().includes(q) || text(r.last?.text).toLowerCase().includes(q));
  return (
    <div className="sh-page tab-messages">
      <KHeader title="Messages" subtitle="Group chats of the organizations you joined." />
      <label className="k-search with-icon"><I.search /><input type="search" placeholder="Search conversations" value={search} onChange={(e) => setSearch(e.target.value)} aria-label="Search conversations" /></label>
      <div className="k-chat-list">
        {rooms.length === 0 ? <KState icon={I.message} title="Your campus conversations start here" body="Chats appear after your organization membership is approved." action={["Explore organizations", () => go("orgs")]} />
          : latest.error && !latest.data ? <KState icon={I.wifiOff} title="Your chats couldn't load" body="Check your connection, then try again." action={["Try again", () => void latest.reload()]} />
          : !latest.data ? <p className="k-loading">Loading your organization chats…</p>
          : list.length === 0 ? <p className="k-empty-line">No matching chats</p>
          : list.map(({ org, last }) => {
            const preview = last ? `${text(last.senderName) ? `${text(last.senderName)}: ` : ""}${text(last.text) || (Array.isArray(last.imageUrls) || text(last.imageUrl) ? "Photo" : "")}` : "No messages yet. Start the conversation.";
            return (
              <button type="button" key={org.id} className="k-chat sh-glass" onClick={() => go(`messages/${org.id}`)}>
                <Face name={org.name} id={org.id} url={org.avatarUrl} size={40} code={org.code} />
                <span className="k-chat-body">
                  <span className="k-chat-top"><strong>{org.name}</strong><span>{chatTime(Number(last?.createdAt ?? 0))}</span></span>
                  <span className="k-chat-preview">{preview}</span>
                </span>
              </button>
            );
          })}
      </div>
      {rooms.length > 0 && <p className="k-note">Only the organizations you&apos;ve joined are shown here.</p>}
    </div>
  );
}

// ---- Profile (StudentProfileFragment + AccountScreens) -----------------------------------------------------------------

export function ProfileTab() {
  const { user, profile, memberships, orgs, access, signOut } = useSession();
  const [help, setHelp] = useState(false);
  const [switchOpen, setSwitchOpen] = useState(false);
  const [leaving, setLeaving] = useState(false);
  const value = (k: string) => text(profile?.[k]);
  const name = value("fullName") || [value("firstName"), value("lastName")].filter(Boolean).join(" ") || "Student";
  const email = user?.email ?? value("email");
  const photo = value("profileImageUrl") || value("avatarUrl");
  const approved = memberships.filter((m) => m.status === "approved");
  const roles = workspaceRoles(access, memberships, orgs);
  const otherRoles = roles.filter((r) => !isCurrentRole(r, "student"));
  const initials = name.split(/\s+/).filter(Boolean).slice(0, 2).map((w) => w.charAt(0)).join("").toUpperCase() || "?";
  const facts: [Glyph, Tone, string, string][] = [
    [I.calendar, "violet", "Year level", value("yearLevel") || "Not set"],
    [I.users, "blue", "Organizations", approved.length === 0 ? "None yet" : approved.length === 1 ? "1 joined" : `${approved.length} joined`],
  ];
  const copyId = async () => { try { await navigator.clipboard.writeText(value("studentId")); toast("School ID copied"); } catch { /* clipboard unavailable */ } };
  return (
    <div className="sh-page tab-profile">
      <KHeader title="My profile" back={() => go("home")}
        actions={<button type="button" className="k-button k-edit" onClick={() => go("profile/edit")} aria-label="Edit profile"><I.pen />Edit</button>} />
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
              <KPill label="Student" tone="violet" dot={false} />
              {value("course") && <KPill label={value("course")} tone="outline" dot={false} />}
            </div>
          </div>
        </div>
        <hr />
        <div className="k-facts">
          {facts.map(([G, tone, label, v]) => (
            <div key={label} className={`k-fact ${tone}`} aria-label={`${label}: ${v}`}><G /><span><small>{label}</small><strong>{v}</strong></span></div>
          ))}
        </div>
      </div>

      <KSection title="My organizations" />
      <KGroup gap={20}>
        {approved.length === 0
          ? <KRow lead={<KTile icon={I.users} tone="violet" />} title="No organizations yet" meta="Browse organizations and request to join" onClick={() => go("orgs")} />
          : approved.slice(0, 3).map((m) => {
            const org = orgs.get(m.organizationId);
            return <KRow key={m.id} lead={<Face name={org?.name ?? m.organizationName} id={m.organizationId} url={org?.avatarUrl} size={40} code={org?.code} />}
              title={org?.name || m.organizationName || "Organization"} meta={m.position || "Member"} onClick={() => go(`orgs/${m.organizationId}`)} />;
          })}
      </KGroup>

      <KSection title="Workspace" />
      <KGroup gap={20}>
        {otherRoles.length > 0 && <KRow lead={<KTile icon={I.building} tone="violet" />} title={<span className="k-title-with-pill">Switch workspace<KPill label="Active" tone="ok" dot={false} /></span>}
          meta="Student Home  ·  Student" onClick={() => setSwitchOpen(true)} />}
        <KRow lead={<KTile icon={I.idCard} tone="blue" />} title="Student ID & details" meta="ID card, QR code and personal information" onClick={() => go("profile/details")} />
        <KRow lead={<KTile icon={I.heartLine} tone="orange" />} title="Saved posts" meta="Posts you saved from the campus feed" onClick={() => go("saved")} />
      </KGroup>

      <KSection title="Account & app" />
      <KGroup gap={20}>
        <KRow lead={<KTile icon={I.sliders} tone="slate" />} title="Settings" meta="App settings, notifications and password" onClick={() => go("profile/settings")} />
        <KRow lead={<KTile icon={I.help} tone="slate" />} title="Help & support" onClick={() => setHelp(true)} />
      </KGroup>

      <KSection title="Login" />
      <KGroup gap={8}>
        <KRow lead={<KTile icon={I.logout} tone="rose" />} title="Sign out" danger chevron={false} meta={email ? `Signed in as ${email}` : undefined} onClick={() => setLeaving(true)} />
      </KGroup>

      {help && <InfoSheet title="Help & support" onClose={() => setHelp(false)}
        body="Join organizations from Organizations, follow your membership requests in Requests, and chat with your organizations in Messages. Edit profile updates your name, course, year level, gender and contact number." />}
      {switchOpen && (
        <div className="k-sheet-scrim" role="presentation" onClick={() => setSwitchOpen(false)}>
          <div className="k-sheet" role="dialog" aria-modal="true" aria-label="Switch workspace" onClick={(e) => e.stopPropagation()}>
            <span className="k-sheet-handle" aria-hidden="true" />
            <h2>Switch workspace</h2>
            <div className="k-menu-list">
              {otherRoles.map((r) => (
                <button key={r.key} type="button" className="k-menu-item" onClick={() => { setSwitchOpen(false); go(r.path); }}>
                  {r.workspace === "president" ? <I.building /> : r.workspace === "officer" ? <I.idCard /> : <I.shieldLine />}<span>{r.label}</span>
                </button>
              ))}
            </div>
          </div>
        </div>
      )}
      {leaving && (
        <div className="sh-scrim" role="presentation" onClick={() => setLeaving(false)}>
          <div className="sh-dialog" role="dialog" aria-modal="true" aria-label="Sign out of Univia?" onClick={(e) => e.stopPropagation()}>
            <h2>Sign out of Univia?</h2><p>You can sign back in with your existing account.</p>
            <div className="sh-dialog-actions"><button type="button" className="muted" onClick={() => setLeaving(false)}>Cancel</button>
              <button type="button" onClick={() => { setLeaving(false); void signOut(); }}>Sign out</button></div>
          </div>
        </div>
      )}
    </div>
  );
}

/** Profile → Saved posts: the posts this student saved, in the campus feed's cards. */
export function SavedPosts() {
  const { uid } = useSession();
  const [saved] = useSaved(uid);
  const feed = useFeed(60, (p) => saved.has(p.id));
  return (
    <div className="sh-page">
      <KHeader title="Saved posts" back={() => go("profile")} detail />
      {!feed.posts.data && !feed.posts.error ? <p className="k-loading">Loading saved posts…</p>
        : feed.visible.length === 0 ? <KState icon={I.heartLine} title="No saved posts" body="Tap the bookmark on a campus post to keep it here." action={["Open the campus feed", () => go("feed")]} />
        : feed.visible.map((p) => <FeedCard key={p.id} post={p} org={feed.orgs.get(p.organizationId)} preview={false} a={feed.actions(p)} onPhoto={(i) => feed.open(p, i)} />)}
      {feed.viewerNode}
    </div>
  );
}
