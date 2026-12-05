import { useEffect, useRef, useState, type FormEvent, type ReactNode } from "react";
import { latestMembership, useSession } from "../lib/session";
import { addDoc, commit, getDoc, increment, query, serverTimestamp, updateDoc, type Doc } from "../lib/db";
import { useLive, go } from "../lib/hooks";
import { ago, text } from "../lib/format";
import { normalizedTerm } from "../lib/roles";
import { AndroidIcon as I } from "../ui/androidIcons";
import { hidePostNotices, isSyntheticNotice, markPostNoticesRead, useNotifications } from "./Notifications";
import { toPost, type Post } from "./Posts";
import { Face, FeedCard, toast, useFeed } from "./StudentHome";
import { KChips, KGroup, KHeader, KRow, KSection, KState, KTile } from "./StudentTabs";

/*
 * Copies of the Android screens opened from the student tabs: the organization page (StudentOrganizationDetailsFragment),
 * Notifications (NotificationScreens) and the comments sheet (PostInteractions.showComments).
 */

type Glyph = (p: { className?: string }) => ReactNode;
type Tone = "violet" | "blue" | "orange" | "green" | "rose" | "slate";

/** CoordinatorKit.decisionBar: the page's main action fixed at the bottom on a frosted panel. */
function DecisionBar({ children }: { children: ReactNode }) {
  return <div className="k-decision">{children}</div>;
}
/** CoordinatorKit.note: a tinted line with an info (or warning) icon. */
export function KNote({ children, warn }: { children: ReactNode; warn?: boolean }) {
  return <p className={warn ? "k-note-box warn" : "k-note-box"}>{warn ? <I.alert /> : <I.info />}<span>{children}</span></p>;
}

// ---- Organization page -----------------------------------------------------------------------------------------

/** events: "MMMM dd, yyyy" date and "h:mm a" time, like StudentOrganizationActivity.startsAt. */
function startsAt(date: string, time: string) {
  const at = Date.parse(`${date} ${time}`);
  return Number.isFinite(at) ? at : null;
}

export function OrgPage({ id }: { id: string }) {
  const { memberships, access } = useSession();
  const org = useLive(() => getDoc(`organizations/${id}`), [id]);
  const events = useLive(() => query("events", { where: { organizationId: id } }), [id]);
  const back = () => (history.length > 1 ? history.back() : go("orgs"));
  const record = org.data;
  const value = (k: string) => text(record?.data[k]);
  const name = value("orgName") || "Organization";
  const mine = latestMembership(memberships, id);
  const membership = mine?.status ?? "none";
  const share = async () => {
    const shareText = [name, value("description")].filter(Boolean).join("\n\n");
    try { if (navigator.share) await navigator.share({ text: shareText }); else { await navigator.clipboard.writeText(shareText); toast("Copied"); } } catch { /* dismissed */ }
  };
  if (org.error && !record) return (
    <div className="sh-page"><KHeader title="Organization" back={back} />
      <KState icon={I.wifiOff} title="This organization couldn't load" body="Check your connection, then try again." action={["Try again", () => void org.reload()]} /></div>
  );
  if (!record) return <div className="sh-page"><KHeader title="Organization" back={back} /><p className="k-loading">Loading organization…</p></div>;

  const category = [value("organizationCategory") || value("category")].filter((c) => c && !["normal", "available", "joined", "pending"].includes(c.toLowerCase()))[0] ?? "";
  const count = record.data.memberCount;
  const you = ({ approved: "Member", pending: "Applied", revision: "Needs changes" } as Record<string, string>)[membership] ?? "Not joined";
  const facts: [string, string][] = [...(count != null ? [[String(Number(count) || 0), "Members"] as [string, string]] : []), [category || "Campus", "Category"], [you, "You"]];
  const description = value("description") || value("organizationDescription") || value("recruitmentInfo");
  const upcoming = (events.data ?? []).map((e) => ({ title: text(e.data.title), date: text(e.data.date), time: text(e.data.time), place: text(e.data.venue) || text(e.data.location),
    at: startsAt(text(e.data.date), text(e.data.time)) })).filter((e) => e.at != null && e.at >= Date.now()).sort((a, b) => a.at! - b.at!)[0];
  const officerTerm = mine?.status === "approved" && mine.role === "officer" && mine.position.trim() ? text(mine.data.officerTerm) : null;
  const officer = (access?.officerOrganizations.some((o) => o.id === id) ?? false)
    || (officerTerm !== null && (!officerTerm || !value("currentAcademicYear") || normalizedTerm(officerTerm) === normalizedTerm(value("currentAcademicYear"))));
  const manager = value("adminName") || value("adviserName1") || value("adviserName");
  const email = value("email") || value("adviserEmail");
  const cover = value("coverUrl") || value("coverPhotoUrl");
  const feedback = text(mine?.data.remarks) || text(mine?.data.rejectionReason) || mine?.reason || "";
  const apply = () => {
    go(`orgs/${encodeURIComponent(id)}/apply`);
    history.replaceState({ ...history.state, joinFromOrg: id }, "");
  };
  const action = membership === "approved" ? <button type="button" className="k-button primary" onClick={() => go(`messages/${id}`)}><I.message />Open organization chat</button>
    : membership === "pending" ? <button type="button" className="k-button" onClick={() => go("applications")}><I.inbox />View my requests</button>
    : membership === "revision" ? <button type="button" className="k-button primary" onClick={apply}><I.pen />Update application</button>
    : membership === "rejected" ? <button type="button" className="k-button primary" onClick={apply}><I.userCheck />Apply again</button>
    : <button type="button" className="k-button primary" onClick={apply}><I.userCheck />Apply to join</button>;
  return (
    <div className="sh-page with-bar">
      <KHeader title="Organization" back={back} detail
        actions={<button type="button" className="k-icon-button" onClick={() => void share()} aria-label="Share organization"><I.external /></button>} />
      <div className="k-card k-org-card">
        <img className="k-org-cover" src={cover.startsWith("https://") ? cover : "/assets/campus-explore.jpg"} alt="" />
        <div className="k-org-card-body">
          <div className="k-identity-row">
            <Face name={name} id={id} url={value("avatarUrl")} size={56} code={value("shortCode")} />
            <span><strong>{name}</strong>{[value("shortCode"), category].filter(Boolean).join(" · ") && <small>{[value("shortCode"), category].filter(Boolean).join(" · ")}</small>}</span>
          </div>
          <div className="k-facts-strip">{facts.map(([v, l]) => <span key={l}><strong>{v}</strong><small>{l}</small></span>)}</div>
        </div>
      </div>
      {description && (<><KSection title="About" /><p className="k-prose">{description}</p></>)}
      <KSection title="Next activity" />
      <KGroup gap={20}>
        <KRow lead={<KTile icon={I.calendar} tone="rose" />} title={upcoming ? upcoming.title || "Organization activity" : "Events and activities"}
          meta={upcoming ? [upcoming.date, upcoming.time, upcoming.place].filter(Boolean).join(" · ") : "No upcoming activity is published. Open the schedule."}
          onClick={() => go(`orgs/${encodeURIComponent(id)}/events`)} />
      </KGroup>
      {membership === "approved" && (<>
        <KSection title="Membership" />
        <KGroup gap={20}>
          <KRow lead={<KTile icon={I.message} tone="violet" />} title="Organization chat" meta="Group conversation with all members" onClick={() => go(`messages/${id}`)} />
          {officer && <KRow lead={<KTile icon={I.idCard} tone="blue" />} title="Officer workspace" meta="Your tasks, reviews and signatures" onClick={() => go(`officer/${encodeURIComponent(id)}`)} />}
          {officer && <KRow lead={<KTile icon={I.users} tone="blue" />} title="Officers chat" meta="Current officers and the President" onClick={() => go(`messages/officers_${encodeURIComponent(id)}`)} />}
          <KRow lead={<KTile icon={I.clipboard} tone="slate" />} title="Forms and requirements" onClick={() => {
            const parent = location.hash;
            go(`orgs/${encodeURIComponent(id)}/forms`);
            history.replaceState({ ...history.state, documentsParent: parent }, "");
          }} />
        </KGroup>
      </>)}
      {membership === "pending" && <KNote>Your membership application is waiting for a decision. You&apos;re notified when it&apos;s decided.</KNote>}
      {membership === "revision" && <KNote warn>Changes requested: {feedback || "Update the requirements requested by the organization."}</KNote>}
      {membership === "rejected" && <KNote warn>Your last application wasn&apos;t approved.{feedback ? ` Reason: ${feedback}` : ""} You can apply again.</KNote>}
      <KSection title="Contact" />
      <KGroup gap={20}>
        {manager && <KRow lead={<KTile icon={I.user} tone="slate" />} title={manager} meta="Organization contact" />}
        {email && <KRow lead={<KTile icon={I.message} tone="slate" />} title={email} meta="Email" onClick={() => { location.href = `mailto:${email}`; }} />}
        <KRow lead={<KTile icon={I.building} tone="slate" />} title="BISU Balilihan Campus" meta="Campus" />
      </KGroup>
      <KGroup gap={8}>
        <KRow lead={<KTile icon={I.users} tone="violet" />} title="Posts and members" meta="Open the full organization profile" onClick={() => go(`orgs/${id}/posts`)} />
      </KGroup>
      <DecisionBar>{action}</DecisionBar>
    </div>
  );
}

/** "Posts and members": the organization's posts in the campus feed's cards. */
export function OrgPosts({ id }: { id: string }) {
  const { orgs } = useSession();
  const feed = useFeed(60, (p) => p.organizationId === id);
  const name = orgs.get(id)?.name || "Organization";
  return (
    <div className="sh-page">
      <KHeader title={name} back={() => go(`orgs/${id}`)} detail />
      {!feed.posts.data && !feed.posts.error ? <p className="k-loading">Loading posts…</p>
        : feed.visible.length === 0 ? <KState icon={I.megaphone} title="No posts yet" body="Posts from this organization appear here." />
        : feed.visible.map((p) => <FeedCard key={p.id} post={p} org={feed.orgs.get(p.organizationId)} preview={false} a={feed.actions(p)} onPhoto={(i) => feed.open(p, i)} />)}
      {feed.viewerNode}
    </div>
  );
}

// ---- Notifications (NotificationScreens) -----------------------------------------------------------------------------

type Kind = "POSTS" | "CHAT" | "APPROVALS" | "DOCUMENTS" | "UPDATES";
const KINDS: [Kind, string, Glyph, Tone][] = [
  ["POSTS", "Posts", I.megaphone, "violet"], ["CHAT", "Chat", I.message, "blue"], ["APPROVALS", "Roles & approvals", I.userCheck, "green"],
  ["DOCUMENTS", "Documents", I.file, "orange"], ["UPDATES", "Updates", I.bell, "slate"],
];
function kindOf(type: string): Kind {
  const t = type.trim().toLowerCase();
  if (["announcement", "announcements", "announcement_reminder", "organization_post", "post", "comment"].includes(t)) return "POSTS";
  if (["chat", "message", "messages", "group_message", "direct_message"].includes(t)) return "CHAT";
  if (["membership_application", "membership", "signup", "resubmission", "organization_access", "position", "membership_removed", "organization_application", "renewal", "application", "officer"].includes(t)) return "APPROVALS";
  if (["document", "document_signature", "document_review", "document_review_result"].includes(t)) return "DOCUMENTS";
  return "UPDATES";
}
function iconOf(n: Doc, uid: string): [Glyph, Tone] {
  const t = text(n.data.type).toLowerCase();
  if (["organization_access", "position", "officer"].includes(t)) return [I.shieldLine, "orange"];
  if (["membership_removed", "warning"].includes(t)) return [I.alert, "rose"];
  if (t === "renewal") return [I.refresh, "green"];
  if (t === "organization_application") return [I.building, "violet"];
  if (t === "document_signature") return [I.pen, "orange"];
  if (t === "success") return [I.checkCircleLine, "green"];
  if (t === "membership_application") {
    const personal = text(n.data.userId) === uid || text(n.data.studentId) === uid;
    if (!personal) return [I.userCheck, "blue"];
    return /approved/i.test(text(n.data.message)) ? [I.checkCircleLine, "green"] : [I.info, "violet"];
  }
  const k = KINDS.find(([key]) => key === kindOf(t))!;
  return [k[2], k[3]];
}
const startOfDay = (ms: number) => { const d = new Date(ms); d.setHours(0, 0, 0, 0); return d.getTime(); };
const daysBetween = (at: number, now: number) => Math.round((startOfDay(now) - startOfDay(at)) / 86400000);
const shortDate = (at: number) => { const d = new Date(at); const md = `${d.toLocaleDateString("en-US", { month: "short" })} ${String(d.getDate()).padStart(2, "0")}`;
  return d.getFullYear() === new Date().getFullYear() ? md : `${md}, ${d.getFullYear()}`; };
/** "Just now", "5m ago", "3h ago", "Yesterday", "2d ago", then the date. */
function noticeTime(at: number) {
  if (at <= 0) return "";
  const minutes = Math.floor((Date.now() - at) / 60000), days = daysBetween(at, Date.now());
  if (minutes < 1) return "Just now";
  if (minutes < 60 && days === 0) return `${minutes}m ago`;
  if (days === 0) return `${Math.floor(minutes / 60)}h ago`;
  if (days === 1) return "Yesterday";
  if (days < 7) return `${days}d ago`;
  return shortDate(at);
}
const groupLabel = (at: number) => at <= 0 ? "Earlier" : daysBetween(at, Date.now()) < 7 ? "Recent"
  : `Earlier · ${(() => { const s = shortDate(at); return s.includes(",") ? s : `${s}, ${new Date(at).getFullYear()}`; })()}`;

export function NotificationsPage() {
  const { uid } = useSession();
  const feed = useNotifications();
  const [filter, setFilter] = useState<string>("ALL");
  const [busy, setBusy] = useState(false);
  const [options, setOptions] = useState<Doc | null>(null);
  const [hidden, setHidden] = useState<Set<string>>(new Set());
  const [readLocal, setReadLocal] = useState<Set<string>>(new Set());
  const press = useRef<number>(0);
  const items = (feed.data ?? []).filter((n) => !hidden.has(n.path));
  const isRead = (n: Doc) => n.data.read === true || readLocal.has(n.path);
  const unread = items.filter((n) => !isRead(n)).length;
  const kinds = KINDS.filter(([k]) => items.some((n) => kindOf(text(n.data.type)) === k));
  const keys = ["ALL", "UNREAD", ...kinds.map(([k]) => k)];
  const selected = Math.max(0, keys.indexOf(filter));
  const shown = items.filter((n) => keys[selected] === "ALL" ? true : keys[selected] === "UNREAD" ? !isRead(n) : kindOf(text(n.data.type)) === keys[selected]);
  const at = (n: Doc) => Number(n.data.createdAt ?? 0) || 0;
  const groups: [string, Doc[]][] = [];
  shown.slice().sort((a, b) => at(b) - at(a) || a.id.localeCompare(b.id)).forEach((n) => {
    const label = groupLabel(at(n)); const g = groups.find((x) => x[0] === label);
    if (g) g[1].push(n); else groups.push([label, [n]]);
  });
  async function markRead(list: Doc[]) {
    const todo = list.filter((n) => !isRead(n));
    setReadLocal((s) => new Set([...s, ...todo.map((n) => n.path)]));
    const synthIds = todo.filter(isSyntheticNotice).map((n) => text(n.data.postId) || text(n.data.referenceId)).filter(Boolean);
    if (synthIds.length > 0) markPostNoticesRead(uid, synthIds);
    await Promise.all(todo.filter((n) => !isSyntheticNotice(n)).map((n) => updateDoc(n.path, { read: true }).catch(() => undefined)));
  }
  async function markAll() { setBusy(true); await markRead(items); setBusy(false); void feed.reload(); }
  function open(n: Doc) {
    void markRead([n]);
    const org = text(n.data.organizationId), ref = text(n.data.referenceId), type = text(n.data.type).toLowerCase();
    if (/^(organizationDocuments|renewalRequirements)\/[^/]+$/.test(ref)) go(`doc/${ref.split("/").map(encodeURIComponent).join("/")}`);
    else if (type === "chat" && org) go(`messages/${org}`);
    else if (["comment", "announcement", "organization_post", "post"].includes(type) && (text(n.data.postId) || ref)) go(`post/${text(n.data.postId) || ref}`);
    else if (type === "position" && org) go(`officer/${encodeURIComponent(org)}`);
    else if (type === "organization_access" && org) go(`manage/${encodeURIComponent(org)}`);
    else if (org) go(`orgs/${org}`);
  }
  async function remove(list: Doc[]) {
    setOptions(null);
    setHidden((s) => new Set([...s, ...list.map((n) => n.path)]));
    const synthIds = list.filter(isSyntheticNotice).map((n) => text(n.data.postId) || text(n.data.referenceId)).filter(Boolean);
    if (synthIds.length > 0) hidePostNotices(uid, synthIds);
    const real = list.filter((n) => !isSyntheticNotice(n));
    try { if (real.length > 0) await commit(real.map((n) => ({ op: "delete" as const, path: n.path }))); } catch { toast("Couldn't delete. Try again."); setHidden(new Set()); }
    void feed.reload();
  }
  return (
    <div className="sh-page">
      <div className="k-header n-header">
        <button type="button" className="k-back" onClick={() => (history.length > 1 ? history.back() : go("home"))} aria-label="Back"><I.coBack /></button>
        <span className="n-titles"><h1>Notifications</h1>{unread > 0 && <span className="n-unread">{unread} unread</span>}</span>
        <button type="button" className="k-button n-mark" disabled={busy || unread === 0} onClick={() => void markAll()}><I.checkDouble />{busy ? "Marking…" : "Mark all read"}</button>
      </div>
      {feed.error && !feed.data ? <KState icon={I.wifiOff} title="Notifications couldn't load" body="Check your connection and try again." action={["Try again", () => void feed.reload()]} />
        : !feed.data ? <p className="k-loading">Loading notifications…</p>
        : (<>
          {items.length > 0 && <KChips items={[["All", items.length], ["Unread", unread], ...kinds.map(([, l]) => [l, null] as [string, null])]} selected={selected} onChoose={(i) => setFilter(keys[i]!)} />}
          {items.length === 0 ? <KState icon={I.bell} title="You're all caught up" body="New posts, messages and approvals for you appear here." />
            : shown.length === 0 && keys[selected] === "UNREAD" ? <KState icon={I.checkDouble} title="No unread notifications" body="You've read everything. Choose All to see earlier notifications." />
            : shown.length === 0 ? <KState icon={I.inbox} title="Nothing here" body="No notifications match this filter." />
            : (<>
              {groups.map(([label, list], gi) => (
                <section key={label} className={gi > 0 ? "n-group spaced" : "n-group"}>
                  <p className="n-group-label"><span>{label.toUpperCase()}</span><span>{list.length === 1 ? "1 item" : `${list.length} items`}</span></p>
                  {list.map((n) => {
                    const [G, tone] = iconOf(n, uid), fresh = !isRead(n), time = noticeTime(at(n));
                    return (
                      <button type="button" key={n.path} className={fresh ? "n-card unread" : "n-card"} onClick={() => open(n)}
                        onContextMenu={(e) => { e.preventDefault(); setOptions(n); }}
                        onTouchStart={() => { press.current = window.setTimeout(() => setOptions(n), 550); }} onTouchEnd={() => window.clearTimeout(press.current)} onTouchMove={() => window.clearTimeout(press.current)}>
                        <KTile icon={G} tone={tone} size={44} />
                        <span className="n-body">
                          <span className="n-top"><strong>{text(n.data.title) || "Notification"}</strong>{time && <span className="n-time">{time}</span>}{fresh && <i className="n-dot" aria-hidden="true" />}</span>
                          {text(n.data.message) && <span className="n-message">{text(n.data.message)}</span>}
                        </span>
                      </button>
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
    </div>
  );
}

// ---- Comments sheet (PostInteractions.showComments) -------------------------------------------------------------------

const initials = (name: string) => name.split(/\s+/).filter(Boolean).slice(0, 2).map((w) => w.charAt(0)).join("").toUpperCase() || "U";

export function CommentsSheet({ postId, onClose }: { postId: string; onClose: () => void }) {
  const { uid, profile } = useSession();
  const comments = useLive(() => query(`posts/${postId}/comments`, { orderBy: "createdAt" }), [postId], 6000);
  const [post, setPost] = useState<Post | null>(null);
  const [avatars, setAvatars] = useState<Record<string, string>>({});
  const [draft, setDraft] = useState("");
  const [sending, setSending] = useState(false);
  const [confirmDelete, setConfirmDelete] = useState<Doc | null>(null);
  const press = useRef(0);
  useEffect(() => { getDoc(`posts/${postId}`).then((d) => setPost(d ? toPost(d) : null)).catch(() => undefined); }, [postId]);
  // The commenter's current profile photo, or their organization's logo (CommentAdapter.loadAvatar).
  useEffect(() => {
    const ids = [...new Set((comments.data ?? []).map((c) => text(c.data.userId)).filter((u) => u && !(u in avatars)))];
    ids.forEach((u) => {
      setAvatars((a) => ({ ...a, [u]: "" }));
      getDoc(`users/${u}`).then(async (d) => {
        const own = text(d?.data.profileImageUrl) || text(d?.data.avatarUrl);
        if (own) { setAvatars((a) => ({ ...a, [u]: own })); return; }
        const orgId = text(d?.data.organizationId);
        if (orgId) { const o = await getDoc(`organizations/${orgId}`); const url = text(o?.data.avatarUrl); if (url) setAvatars((a) => ({ ...a, [u]: url })); }
      }).catch(() => undefined);
    });
    // eslint-disable-next-line react-hooks/exhaustive-deps
  }, [comments.data]);
  useEffect(() => { const overflow = document.body.style.overflow; document.body.style.overflow = "hidden"; return () => { document.body.style.overflow = overflow; }; }, []);
  async function send(e: FormEvent) {
    e.preventDefault();
    const body = draft.trim();
    if (!body || sending) return;
    setSending(true);
    const name = text(profile?.fullName) || "User";
    try {
      await commit([
        { op: "set", path: `posts/${postId}/comments/${crypto.randomUUID()}`, data: { userId: uid, authorName: name, text: body, createdAt: serverTimestamp() } },
        { op: "update", path: `posts/${postId}`, data: { commentCount: increment(1) } },
      ]);
      setDraft("");
      void comments.reload();
      if (post) void addDoc("notifications", {
        organizationId: post.organizationId, organizationName: post.organizationName, title: "New Comment on Your Post",
        message: `${name} commented: ${body.length > 70 ? body.slice(0, 70) + "..." : body}`, type: "comment", recipientRole: "admin",
        read: false, createdAt: serverTimestamp(), referenceId: postId, postId, studentId: uid,
      }).catch(() => {});
    } catch { toast("Comment not posted. Try again."); }
    finally { setSending(false); }
  }
  async function remove(c: Doc) {
    setConfirmDelete(null);
    try { await commit([{ op: "delete", path: c.path }, { op: "update", path: `posts/${postId}`, data: { commentCount: increment(-1) } }]); void comments.reload(); }
    catch { toast("Couldn't delete the comment."); }
  }
  const list = comments.data ?? [];
  return (
    <div className="c-scrim" role="presentation" onClick={onClose}>
      <form className="c-sheet" role="dialog" aria-modal="true" aria-label="Comments" onClick={(e) => e.stopPropagation()} onSubmit={(e) => void send(e)}>
        <span className="c-handle" aria-hidden="true" />
        <h2 className="c-title">Comments</h2>
        <hr className="c-divider" />
        <div className="c-list">
          {!comments.data && !comments.error ? <p className="c-empty">Loading comments…</p>
            : list.length === 0 ? <p className="c-empty">No comments yet. Be the first to comment!</p>
            : list.map((c) => {
              const author = text(c.data.authorName) || "User", own = text(c.data.userId) === uid, url = avatars[text(c.data.userId)];
              return (
                <div key={c.path} className="c-row" onContextMenu={(e) => { if (own) { e.preventDefault(); setConfirmDelete(c); } }}
                  onTouchStart={() => { if (own) press.current = window.setTimeout(() => setConfirmDelete(c), 550); }} onTouchEnd={() => window.clearTimeout(press.current)} onTouchMove={() => window.clearTimeout(press.current)}>
                  <span className="c-avatar">{initials(author)}{url && <img src={url} alt="" />}</span>
                  <span className="c-column">
                    <span className="c-bubble"><strong>{author}</strong><span>{text(c.data.text)}</span></span>
                    <span className="c-time">{ago(Number(c.data.createdAt ?? 0))}</span>
                  </span>
                </div>
              );
            })}
        </div>
        <div className="c-input-row">
          <input value={draft} onChange={(e) => setDraft(e.target.value)} placeholder="Write a comment..." aria-label="Write a comment" maxLength={1000} />
          <button type="submit" disabled={sending}>Send</button>
        </div>
        {confirmDelete && (
          <div className="sh-scrim" role="presentation" onClick={() => setConfirmDelete(null)}>
            <div className="sh-dialog" role="dialog" aria-modal="true" aria-label="Delete comment?" onClick={(e) => e.stopPropagation()}>
              <h2>Delete comment?</h2>
              <div className="sh-dialog-actions"><button type="button" className="muted" onClick={() => setConfirmDelete(null)}>Cancel</button>
                <button type="button" onClick={() => void remove(confirmDelete)}>Delete</button></div>
            </div>
          </div>
        )}
      </form>
    </div>
  );
}

/** #/post/<id>: the campus feed with that post's comments open (notifications about comments and posts land here). */
export function PostComments({ postId }: { postId: string }) {
  const feed = useFeed(30);
  return (
    <div className="sh-page">
      <KHeader title="Campus feed" back={() => (history.length > 1 ? history.back() : go("home"))} detail />
      {feed.visible.filter((p) => p.id === postId).map((p) => <FeedCard key={p.id} post={p} org={feed.orgs.get(p.organizationId)} preview={false} a={feed.actions(p)} onPhoto={(i) => feed.open(p, i)} />)}
      {feed.viewerNode}
      <CommentsSheet postId={postId} onClose={() => (history.length > 1 ? history.back() : go("home"))} />
    </div>
  );
}
