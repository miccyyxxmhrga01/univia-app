import { useEffect, useRef, useState, type ReactNode } from "react";
import { useSession, type Org } from "../lib/session";
import { getDoc, query } from "../lib/db";
import { useLive, go } from "../lib/hooks";
import { ago, colorFor, greeting, text } from "../lib/format";
import { isCurrentRole, workspaceRoles } from "../lib/roles";
import { AndroidIcon as I } from "../ui/androidIcons";
import { toPost, toggleLike, type Post } from "./Posts";
import { useNotifications } from "./Notifications";
import { CommentsSheet } from "./StudentDetails";
import "../student.css";

/*
 * Copy of the Android Student Home (activity_student_dashboard.xml header, view_student_home_header.xml,
 * StudentHomeContent, StudentCampusCard, UniviaGlass gems/dock, item_student_home_feed_post + FacebookFeed,
 * StudentExplorePhotoViewer + FacebookPhotoBar). Sizes are Android dp as CSS px.
 */

// ---- Shared pieces --------------------------------------------------------------------------------------------

type Tone = "violet" | "orange" | "blue" | "green" | "rose" | "teal" | "slate";
/** UniviaGlass.gem: a glossy rounded-square icon tile with its own glow. */
export function Gem({ tone, size = 50, children }: { tone: Tone; size?: number; children: ReactNode }) {
  return <span className={`gem ${tone}`} style={{ width: size, height: size }} aria-hidden="true">{children}</span>;
}
const monogram = (name: string, code = "") =>
  (code || name.split(/\s+/).filter((w) => w && !["of", "and", "the"].includes(w.toLowerCase())).slice(0, 3).map((w) => w.charAt(0)).join("")).slice(0, 3).toUpperCase();

export function Face({ name, id, url, size, code = "" }: { name: string; id: string; url?: string; size: number; code?: string }) {
  const [broken, setBroken] = useState(false);
  const label = monogram(name, code);
  return (
    <span className="sh-face" style={{ width: size, height: size, background: colorFor(id || name), fontSize: size * (label.length >= 3 ? 0.28 : 0.34) }} aria-hidden="true">
      {label}{url && !broken && <img src={url} alt="" onError={() => setBroken(true)} />}
    </span>
  );
}

const SAVED = (uid: string) => `univia-saved-posts:${uid}`;
export function useSaved(uid: string) {
  const [saved, setSaved] = useState<Set<string>>(() => { try { return new Set(JSON.parse(localStorage.getItem(SAVED(uid)) ?? "[]") as string[]); } catch { return new Set(); } });
  const toggle = (id: string) => setSaved((s) => {
    const next = new Set(s); if (next.has(id)) next.delete(id); else next.add(id);
    localStorage.setItem(SAVED(uid), JSON.stringify([...next])); return next;
  });
  return [saved, toggle] as const;
}

/** A short message in the app's themed pop-up (dialog_styles.xml). */
export function Notice({ title, message, onClose }: { title: string; message: string; onClose: () => void }) {
  return (
    <div className="sh-scrim" role="presentation" onClick={onClose}>
      <div className="sh-dialog" role="dialog" aria-modal="true" aria-label={title} onClick={(e) => e.stopPropagation()}>
        <h2>{title}</h2><p>{message}</p>
        <div className="sh-dialog-actions"><button type="button" className="confirm" onClick={onClose}>OK</button></div>
      </div>
    </div>
  );
}

let toastTimer = 0;
export function toast(message: string, action?: [string, () => void]) {
  let el = document.getElementById("sh-toast");
  if (!el) { el = document.createElement("div"); el.id = "sh-toast"; el.className = "sh-toast"; el.setAttribute("role", "status"); document.body.appendChild(el); }
  el.textContent = message; el.classList.add("on");
  if (action) {
    const button = document.createElement("button");
    button.textContent = action[0]; button.onclick = () => { el?.classList.remove("on"); action[1](); };
    el.appendChild(button);
  }
  window.clearTimeout(toastTimer); toastTimer = window.setTimeout(() => { el?.classList.remove("on"); el?.querySelector("button")?.remove(); }, action ? 5000 : 2200);
}
async function sharePost(shareText: string) {
  try {
    if (navigator.share) { await navigator.share({ text: shareText }); return; }
    await navigator.clipboard.writeText(shareText); toast("Copied");
  } catch { /* the share sheet was dismissed */ }
}

// ---- Header (activity_student_dashboard.xml headerLayout) --------------------------------------------------------

/** WorkspaceRoleSwitcher: the "Student ▾" chip and its "Switch workspace role" list. */
function RoleChip() {
  const { access, memberships, orgs } = useSession();
  const [open, setOpen] = useState(false);
  const roles = workspaceRoles(access, memberships, orgs);
  return (<>
    <button type="button" className="sh-chip" aria-haspopup="menu" aria-expanded={open} onClick={() => setOpen(!open)} aria-label="Workspace role: Student. Switch workspace role">
      Student<I.chevronDown />
    </button>
    {open && (
      <div className="sh-role-scrim" role="presentation" onClick={() => setOpen(false)}>
        <div className="sh-role-menu" role="menu" aria-label="Switch workspace role" onClick={(e) => e.stopPropagation()}>
          <p className="sh-role-title">SWITCH WORKSPACE ROLE</p>
          {roles.map((r) => {
            const current = isCurrentRole(r, "student");
            return (
              <button key={r.key} type="button" role="menuitemradio" aria-checked={current} className={current ? "on" : ""}
                onClick={() => { setOpen(false); if (!current) go(r.path); }}>
                <span>{r.label}</span>{current && <I.check />}
              </button>
            );
          })}
        </div>
      </div>
    )}
  </>);
}

/** The notification bell on a tool icon's violet gem, with the rose unread badge (UniviaGlass.bell / badge). */
export function BellGem() {
  const feed = useNotifications();
  const unread = (feed.data ?? []).filter((n) => n.data.read !== true).length;
  return (
    <button type="button" className="sh-bell" onClick={() => go("notifications")} aria-label={unread ? `Notifications, ${unread} unread` : "Notifications"}>
      <Gem tone="violet" size={48}><I.bell /></Gem>
      {unread > 0 && <span className="sh-badge">{unread > 99 ? "99+" : unread}</span>}
    </button>
  );
}

export function StudentHeader() {
  return (
    <header className="sh-header">
      <img src="/assets/univia-logo-200.png" alt="Univia app logo" width={32} height={32} />
      <div className="sh-header-title"><h1>Univia</h1><RoleChip /></div>
      <BellGem />
    </header>
  );
}

// ---- Dock (view_student_floating_navigation.xml + UniviaGlass.dock) -----------------------------------------------

const DOCK: [string, string, (p: { className?: string }) => ReactNode][] = [
  ["home", "Home", I.navHome], ["orgs", "Orgs", I.navOrgs], ["applications", "Requests", I.navRequests], ["messages", "Messages", I.navMessages], ["profile", "Profile", I.navProfile],
];
export function StudentDock({ tab }: { tab: string }) {
  return (
    <nav className="sh-dock" aria-label="Main">
      {DOCK.map(([path, label, Glyph]) => {
        const on = tab === path;
        return (
          <a key={path} href={`#/${path}`} className={on ? "on" : ""} aria-current={on ? "page" : undefined}>
            <span className="dock-icon"><Glyph /></span><span className="dock-label">{label}</span>
          </a>
        );
      })}
    </nav>
  );
}

// ---- Feed card (item_student_home_feed_post.xml in the Facebook layout) ------------------------------------------

const roleLabel = (role: string) => {
  const r = role.trim().toLowerCase();
  if (["superadmin", "super_admin", "coordinator"].includes(r)) return "Official campus announcement";
  if (["admin", "org_manager", "organization manager"].includes(r)) return "Organization announcement";
  return role;
};
/** StudentHomeFeedPreview.item: a first short line becomes the title, the rest the body. */
function split(post: Post) {
  const copy = post.body.trim();
  const firstLine = copy.split("\n")[0] ?? "";
  const title = post.title.trim() || (copy.includes("\n") && firstLine.length <= 160 ? firstLine : "");
  const body = title && copy.startsWith(title) ? copy.slice(title.length).trim() : copy;
  return { title, body };
}

type CardActions = { liked: boolean; likes: number; saved: boolean; onLike: () => void; onComment: () => void; onSave: () => void; onShare: () => void; onOpen: () => void };

export function FeedCard({ post, org, preview, a, onPhoto }: { post: Post; org?: Org; preview: boolean; a: CardActions; onPhoto: (index: number) => void }) {
  const author = org?.name || post.organizationName || post.posterName || "UNIVIA";
  const { title, body } = split(post);
  const meta = [roleLabel(post.role), ago(post.at)].filter(Boolean).join(" · ");
  const [page, setPage] = useState(0);
  const [menu, setMenu] = useState(false);
  const comments = post.comments;
  return (
    <article className={preview ? "sh-post preview" : "sh-post"}>
      <div className="sh-post-head">
        <Face name={author} id={post.organizationId || author} url={org?.avatarUrl} size={preview ? 32 : 40} code={org?.code} />
        <button type="button" className="sh-post-author" onClick={() => post.organizationId && go(`orgs/${post.organizationId}`)}>
          <strong>{author}</strong><span>{meta}</span>
        </button>
        <button type="button" className="sh-more" aria-label="More options" aria-haspopup="menu" onClick={() => setMenu(true)}><I.more /></button>
        {menu && (
          <div className="sh-menu-scrim" role="presentation" onClick={() => setMenu(false)}>
            <div className="sh-menu" role="menu" onClick={(e) => e.stopPropagation()}>
              <button type="button" role="menuitem" onClick={() => { setMenu(false); a.onSave(); }}>{a.saved ? "Remove from saved" : "Save"}</button>
              <button type="button" role="menuitem" onClick={() => { setMenu(false); a.onShare(); }}>Share</button>
              {preview && <button type="button" role="menuitem" onClick={() => { setMenu(false); a.onOpen(); }}>Read more</button>}
            </div>
          </div>
        )}
      </div>
      {title && <h3 className="sh-post-title">{title}</h3>}
      {(body || preview) && (
        <div className="sh-post-body-row">
          <p className={preview ? "sh-post-body clamp" : "sh-post-body"} onClick={preview ? a.onOpen : undefined}>{body}</p>
          {preview && <button type="button" className="sh-read-more" onClick={a.onOpen}>Read more</button>}
        </div>
      )}
      {post.images.length > 0 && (<>
        <div className="sh-photos" onScroll={(e) => { const el = e.currentTarget; setPage(Math.round(el.scrollLeft / Math.max(1, el.clientWidth))); }}>
          {post.images.map((url, i) => (
            <button type="button" key={url + i} className="sh-photo" onClick={() => onPhoto(i)} aria-label={`Photo ${i + 1} of ${post.images.length}. Open full screen`}>
              <img src={url} alt="" loading="lazy" />
            </button>
          ))}
        </div>
        {post.images.length > 1 && <div className="sh-dots" aria-hidden="true">{post.images.map((_, i) => <i key={i} className={i === page ? "on" : ""} />)}</div>}
      </>)}
      {(a.likes > 0 || comments > 0) && (
        <div className="sh-summary">
          <span className="sh-summary-likes">{a.likes > 0 && <><span className="sh-heart-badge"><I.heartFill /></span>{a.likes.toLocaleString()}</>}</span>
          <span>{comments <= 0 ? "" : comments === 1 ? "1 comment" : `${comments.toLocaleString()} comments`}</span>
        </div>
      )}
      <div className="sh-actions">
        <button type="button" className={a.liked ? "on" : ""} aria-pressed={a.liked} aria-label={`Like. ${a.likes} likes`} onClick={a.onLike}>
          {a.liked ? <I.heartFilled /> : <I.heart />}<span>Like</span>
        </button>
        <button type="button" aria-label={`Comment. ${comments} comments`} onClick={a.onComment}><I.comment /><span>Comment</span></button>
        {!preview && <button type="button" aria-label="Share" onClick={a.onShare}><I.share /><span>Share</span></button>}
        <button type="button" className={a.saved ? "sh-save on" : "sh-save"} aria-pressed={a.saved} aria-label={a.saved ? "Remove from saved" : "Save"} onClick={a.onSave}>
          {a.saved ? <I.bookmarkFilled /> : <I.bookmark />}
        </button>
      </div>
    </article>
  );
}

// ---- Full-screen photos (StudentExplorePhotoViewer + FacebookPhotoBar) ---------------------------------------------

type ViewerPost = { author: string; time: string; caption: string; liked: boolean; likes: number; comments: number; onLike: () => void; onComment: () => void; onShare: () => void };

export function PhotoViewer({ images, start, post, onClose }: { images: string[]; start: number; post: ViewerPost | null; onClose: () => void }) {
  const [page, setPage] = useState(start);
  const [chrome, setChrome] = useState(true);
  const [liked, setLiked] = useState(post?.liked ?? false);
  const [likes, setLikes] = useState(post?.likes ?? 0);
  const [expanded, setExpanded] = useState(false);
  const pager = useRef<HTMLDivElement>(null);
  useEffect(() => {
    pager.current?.scrollTo({ left: start * (pager.current?.clientWidth ?? 0) });
    const key = (e: KeyboardEvent) => { if (e.key === "Escape") onClose(); };
    document.addEventListener("keydown", key);
    const overflow = document.body.style.overflow; document.body.style.overflow = "hidden";
    return () => { document.removeEventListener("keydown", key); document.body.style.overflow = overflow; };
  }, [start, onClose]);
  const comments = post?.comments ?? 0;
  return (
    <div className="fbv" role="dialog" aria-modal="true" aria-label="Photos">
      <div className={chrome ? "fbv-top" : "fbv-top hidden"}>
        <span aria-live="polite">Photo {page + 1} of {images.length}</span>
        <button type="button" onClick={onClose} aria-label="Close"><I.close /></button>
      </div>
      <div className="fbv-pager" ref={pager} onScroll={(e) => { const el = e.currentTarget; setPage(Math.round(el.scrollLeft / Math.max(1, el.clientWidth))); }}>
        {images.map((url, i) => <div key={url + i} className="fbv-page" onClick={() => setChrome(!chrome)}><img src={url} alt={`Post photo ${i + 1} of ${images.length}`} /></div>)}
      </div>
      {post && (
        <div className={chrome ? "fbv-bar" : "fbv-bar hidden"}>
          <p className="fbv-author">{post.author}<span className="fbv-verified" aria-label="Verified"><I.check /></span></p>
          {post.time && <p className="fbv-time">{post.time}</p>}
          {post.caption && <p className={expanded ? "fbv-caption open" : "fbv-caption"} onClick={() => setExpanded(!expanded)}>{post.caption}</p>}
          {(likes > 0 || comments > 0) && (
            <div className="fbv-summary">
              <span>{likes > 0 && <><I.heartFill />{likes.toLocaleString()}</>}</span>
              <span>{comments <= 0 ? "" : comments === 1 ? "1 comment" : `${comments.toLocaleString()} comments`}</span>
            </div>
          )}
          <div className="fbv-actions">
            <button type="button" className={liked ? "on" : ""} aria-pressed={liked} aria-label={`${liked ? "Unlike" : "Like"}. ${likes} likes`}
              onClick={() => { const next = !liked; setLiked(next); setLikes((n) => Math.max(0, n + (next ? 1 : -1))); post.onLike(); }}>
              {liked ? <I.heartFill /> : <I.heartLine />}<span>Like</span>
            </button>
            <button type="button" onClick={post.onComment}><I.message /><span>Comment</span></button>
            <button type="button" onClick={post.onShare}><I.share /><span>Share</span></button>
          </div>
        </div>
      )}
    </div>
  );
}

// ---- Feed state shared by Home and Campus feed --------------------------------------------------------------

export function useFeed(limit: number, only?: (p: Post) => boolean) {
  const { uid, memberships, orgs } = useSession();
  const posts = useLive(() => query("posts", { orderBy: "createdAt", desc: true, limit: 30 }), [], 30000);
  const visible = (posts.data ?? []).map(toPost).filter((p) => p.visible(memberships) && (!only || only(p))).slice(0, limit);
  const [liked, setLiked] = useState<Set<string>>(new Set());
  const [counts, setCounts] = useState<Record<string, number>>({});
  const busy = useRef(new Set<string>());
  const [saved, toggleSaved] = useSaved(uid);
  const [viewer, setViewer] = useState<{ post: Post; index: number } | null>(null);
  const [commentsFor, setCommentsFor] = useState<string | null>(null);
  const ids = visible.map((p) => p.id).join(",");
  useEffect(() => {
    let alive = true;
    Promise.all(visible.map(async (p) => [p.id, !!(await getDoc(`posts/${p.id}/likes/${uid}`).catch(() => null))] as const))
      .then((rows) => { if (alive) setLiked(new Set(rows.filter((r) => r[1]).map((r) => r[0]))); });
    return () => { alive = false; };
    // eslint-disable-next-line react-hooks/exhaustive-deps
  }, [ids, uid]);
  async function like(p: Post) {
    if (busy.current.has(p.id)) return;
    busy.current.add(p.id);
    const was = liked.has(p.id), before = counts[p.id] ?? p.likes;
    setLiked((s) => { const n = new Set(s); if (was) n.delete(p.id); else n.add(p.id); return n; });
    setCounts((c) => ({ ...c, [p.id]: Math.max(0, before + (was ? -1 : 1)) }));
    try {
      const result = await toggleLike(p.id, uid);
      setLiked((s) => { const n = new Set(s); if (result.liked) n.add(p.id); else n.delete(p.id); return n; });
      setCounts((c) => ({ ...c, [p.id]: result.count }));
    } catch {
      setLiked((s) => { const n = new Set(s); if (was) n.add(p.id); else n.delete(p.id); return n; });
      setCounts((c) => ({ ...c, [p.id]: before }));
      toast("Couldn't update the like. Try again.");
    } finally { busy.current.delete(p.id); }
  }
  const author = (p: Post) => orgs.get(p.organizationId)?.name || p.organizationName || p.posterName || "UNIVIA";
  const shareText = (p: Post) => { const { title, body } = split(p); return [author(p), title, body].filter(Boolean).join("\n\n"); };
  const actions = (p: Post): CardActions => ({
    liked: liked.has(p.id), likes: counts[p.id] ?? p.likes, saved: saved.has(p.id),
    onLike: () => void like(p), onComment: () => setCommentsFor(p.id), onSave: () => { toggleSaved(p.id); toast(saved.has(p.id) ? "Removed from saved" : "Saved"); },
    onShare: () => void sharePost(shareText(p)), onOpen: () => go(`post/${p.id}`),
  });
  const viewerPost = viewer && ((): ViewerPost => {
    const p = viewer.post, a = actions(p), { title, body } = split(p);
    return { author: author(p), time: ago(p.at), caption: [title, body].filter(Boolean).join("\n"), liked: a.liked, likes: a.likes, comments: p.comments,
      onLike: a.onLike, onComment: a.onComment, onShare: a.onShare };
  })();
  const viewerNode = (<>
    {viewer && viewerPost && <PhotoViewer images={viewer.post.images} start={viewer.index} post={viewerPost} onClose={() => setViewer(null)} />}
    {commentsFor && <CommentsSheet postId={commentsFor} onClose={() => setCommentsFor(null)} />}
  </>);
  return { posts, visible, orgs, actions, open: (post: Post, index: number) => setViewer({ post, index }), viewerNode };
}

// ---- Home (view_student_home_header.xml + campus feed) -----------------------------------------------------------

function eventStartsAt(date: string, time: string) {
  const at = Date.parse(`${date} ${time}`);
  return Number.isFinite(at) ? at : null;
}

export function StudentHome() {
  const { profile, memberships, orgs } = useSession();
  const [formsDialog, setFormsDialog] = useState<"join" | "choose" | null>(null);
  const first = text(profile?.firstName) || text(profile?.fullName).split(/\s+/)[0] || "Student";
  const joined = memberships.filter((m) => m.status === "approved").map((m) => ({ m, org: orgs.get(m.organizationId) })).filter((x) => x.org);
  const joinedIds = joined.map((x) => x.org!.id).join(",");
  const waiting = memberships.filter((m) => m.status === "pending").length;
  const lead = joined.length === 0 ? "Find an organization to join, or request a new one." : `You're a member of ${joined.length} ${joined.length === 1 ? "organization" : "organizations"}.`;
  const summary = waiting === 0 ? lead : `${lead} ${waiting} ${waiting === 1 ? "request is" : "requests are"} waiting for a decision.`;
  const feed = useFeed(3);
  const date = new Date().toLocaleDateString("en-US", { weekday: "long", month: "long", day: "numeric" });

  // Coming up (StudentDashboardFragment.syncComingUp): next published activity per joined org, up to 3.
  const comingUp = useLive(async () => {
    if (!joinedIds) return [];
    const ids = joinedIds.split(",");
    const now = Date.now();
    const lists = await Promise.all(ids.map(async (orgId) => {
      try {
        const docs = await query("events", { where: { organizationId: orgId } });
        const next = docs.map((e) => ({
          id: e.id, orgId, title: text(e.data.title), date: text(e.data.date), time: text(e.data.time),
          place: text(e.data.venue) || text(e.data.location), at: eventStartsAt(text(e.data.date), text(e.data.time)),
        })).filter((e) => e.at != null && e.at >= now).sort((a, b) => a.at! - b.at!)[0];
        return next ?? null;
      } catch { return null; }
    }));
    return lists.filter((x): x is NonNullable<typeof x> => !!x).sort((a, b) => a.at! - b.at!).slice(0, 3);
  }, [joinedIds], 30000);

  function openForms() {
    if (joined.length === 0) setFormsDialog("join");
    else if (joined.length === 1) go(`orgs/${encodeURIComponent(joined[0]!.org!.id)}/forms`);
    else setFormsDialog("choose");
  }

  return (
    <div className="sh-page">
      <section className="sh-hero" aria-label="Today">
        <img className="sh-hero-soft" src="/assets/campus-entrance.jpg" alt="" />
        <img className="sh-hero-photo" src="/assets/campus-entrance.jpg" alt="" />
        <div className="sh-hero-copy">
          <p className="sh-hero-eyebrow">{date}</p>
          <h2>{greeting()}, {first}</h2>
          <p>{summary}</p>
        </div>
      </section>

      <div className="sh-section">
        <I.layers /><h2>My organizations</h2>
        <button type="button" className="sh-action" onClick={() => go("profile/memberships")}>See All →</button>
      </div>
      <div className="sh-orgs">
        {joined.map(({ m, org }) => (
          <button type="button" key={m.id} className="sh-org sh-raised" onClick={() => go(`orgs/${org!.id}`)}
            aria-label={`Open ${org!.name}, ${m.position || "Member"}`}>
            <Face name={org!.name} id={org!.id} url={org!.avatarUrl} size={40} code={org!.code} />
            <strong>{org!.name}</strong>
            <span>{m.position || "Member"}</span>
          </button>
        ))}
        <button type="button" className="sh-explore" onClick={() => go("orgs")}>
          <span className="sh-explore-face"><I.search /></span>
          <span>Explore organizations</span>
        </button>
      </div>

      <div className="sh-section tools"><I.navOrgs /><h2>Tools</h2></div>
      <div className="sh-tools">
        <button type="button" className="sh-tool sh-glass" onClick={openForms}><Gem tone="violet"><I.clipboard /></Gem><span>Forms</span></button>
        <button type="button" className="sh-tool sh-glass" onClick={() => go("feed")}><Gem tone="orange"><I.megaphone /></Gem><span>Campus feed</span></button>
        <button type="button" className="sh-tool sh-glass" onClick={() => go("orgs/new")}><Gem tone="blue"><I.plus /></Gem><span>Start an organization</span></button>
      </div>

      {(comingUp.data ?? []).length > 0 && (<>
        <div className="sh-section updates"><I.calendar /><h2>Coming up</h2></div>
        <div className="k-group" style={{ marginBottom: 14 }}>
          {(comingUp.data ?? []).map((ev) => {
            const orgName = orgs.get(ev.orgId)?.name || "";
            const meta = [[ev.date, ev.time].filter(Boolean).join(" · "), ev.place, orgName].filter(Boolean).join("  ·  ");
            return (
              <button key={ev.id} type="button" className="k-row" onClick={() => go(`orgs/${encodeURIComponent(ev.orgId)}/events`)}>
                <span className="k-tile rose" style={{ width: 40, height: 40, borderRadius: 12 }} aria-hidden="true"><I.calendar /></span>
                <span className="k-row-body"><strong>{ev.title || "Organization activity"}</strong>{meta && <span className="k-row-meta">{meta}</span>}</span>
                <I.chevron className="k-chevron" />
              </button>
            );
          })}
        </div>
      </>)}

      <div className="sh-section updates">
        <I.megaphoneLine /><h2>Campus updates</h2>
        <button type="button" className="sh-action" onClick={() => go("feed")}>See All →</button>
      </div>
      {feed.posts.error && !feed.posts.data ? (
        <p className="sh-feed-state sh-glass">Campus posts couldn't load. <button type="button" onClick={() => void feed.posts.reload()}>Try again</button></p>
      ) : !feed.posts.data ? (
        <div className="sh-post preview skeleton" aria-label="Loading campus posts"><span /><span /><span /></div>
      ) : feed.visible.length === 0 ? (
        <p className="sh-feed-state sh-glass">No campus posts yet. New announcements and organization posts will appear here.</p>
      ) : feed.visible.map((p) => <FeedCard key={p.id} post={p} org={feed.orgs.get(p.organizationId)} preview a={feed.actions(p)} onPhoto={(i) => feed.open(p, i)} />)}
      <button type="button" className="sh-feed-open sh-raised" onClick={() => go("feed")}>Explore Campus Feed</button>

      {feed.viewerNode}
      {formsDialog === "join" && (
        <div className="sh-scrim" role="presentation" onClick={() => setFormsDialog(null)}>
          <div className="sh-dialog" role="dialog" aria-modal="true" aria-label="Forms" onClick={(e) => e.stopPropagation()}>
            <h2>Forms</h2>
            <p>Explore organizations to access their events and forms.</p>
            <div className="sh-dialog-actions">
              <button type="button" className="muted" onClick={() => setFormsDialog(null)}>Cancel</button>
              <button type="button" onClick={() => { setFormsDialog(null); go("orgs"); }}>Explore</button>
            </div>
          </div>
        </div>
      )}
      {formsDialog === "choose" && (
        <div className="sh-scrim" role="presentation" onClick={() => setFormsDialog(null)}>
          <div className="sh-dialog" role="dialog" aria-modal="true" aria-label="Choose an organization" onClick={(e) => e.stopPropagation()}>
            <h2>Choose an organization</h2>
            <div className="k-menu-list">
              {joined.map(({ org }) => (
                <button key={org!.id} type="button" className="k-menu-item"
                  onClick={() => { setFormsDialog(null); go(`orgs/${encodeURIComponent(org!.id)}/forms`); }}>
                  <span>{org!.name}</span>
                </button>
              ))}
            </div>
            <div className="sh-dialog-actions">
              <button type="button" className="muted" onClick={() => setFormsDialog(null)}>Cancel</button>
            </div>
          </div>
        </div>
      )}
    </div>
  );
}

/** Campus feed (the Home "Campus feed" tool and "See All"): All / Campus / Organizations chips + Facebook cards. */
export function CampusFeed() {
  const [source, setSource] = useState(0);
  const feed = useFeed(30, (p) => {
    if (source === 1) return !p.organizationId || /coordinator|super_admin|campus/i.test(p.role);
    if (source === 2) return !!p.organizationId && !/coordinator|super_admin/i.test(p.role);
    return true;
  });
  return (
    <div className="sh-page feed">
      <div className="sh-page-title">
        <button type="button" className="sh-back" onClick={() => go("home")} aria-label="Back"><I.back /></button>
        <h1>Campus feed</h1>
        <BellGem />
      </div>
      <div className="k-chips" role="tablist">
        {["All", "Campus", "Organizations"].map((label, i) => (
          <button key={label} type="button" role="tab" aria-selected={source === i} className={source === i ? "k-chip on" : "k-chip"}
            onClick={() => setSource(i)}><span>{label}</span></button>
        ))}
      </div>
      {feed.posts.error && !feed.posts.data ? (
        <p className="sh-feed-state sh-glass">Campus posts couldn't load. <button type="button" onClick={() => void feed.posts.reload()}>Try again</button></p>
      ) : !feed.posts.data ? (
        <div className="sh-post skeleton" aria-label="Loading campus posts"><span /><span /><span /></div>
      ) : feed.visible.length === 0 ? (
        <p className="sh-feed-state sh-glass">No campus posts yet. New announcements and organization posts will appear here.</p>
      ) : feed.visible.map((p) => <FeedCard key={p.id} post={p} org={feed.orgs.get(p.organizationId)} preview={false} a={feed.actions(p)} onPhoto={(i) => feed.open(p, i)} />)}
      {feed.viewerNode}
    </div>
  );
}
