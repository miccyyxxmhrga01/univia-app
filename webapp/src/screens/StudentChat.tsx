import { useEffect, useLayoutEffect, useMemo, useRef, useState, type FormEvent, type ReactNode } from "react";
import "../chat.css";
import { useSession } from "../lib/session";
import { addDoc, commit, getDoc, query, serverTimestamp, updateDoc } from "../lib/db";
import { signedLink, toJpeg, uploadPrivate } from "../lib/files";
import { colorFor, text } from "../lib/format";
import { useLive, go } from "../lib/hooks";
import { AndroidIcon as I } from "../ui/androidIcons";
import { PhotoViewer, toast } from "./StudentHome";

/*
 * The group chat, copied from the Android ChatActivity (user's design, 2026-11-17): full screen with no dock; back,
 * the organization with an online dot, "Group chat · N members · N active" and Chat settings; a pinned notice; a
 * welcome card, day dividers and runs of messages with read receipts; photos; a recessed composer.
 * Read receipts and active members use chats/{room}/readers/{uid}, each member choosing what to share.
 */

const MAX_MESSAGES = 200;
const HEARTBEAT_MS = 30_000;
const READERS_POLL_MS = 8_000;
const ACTIVE_WINDOW_MS = 75_000;
const GROUP_GAP_MS = 5 * 60_000;
const MAX_PHOTOS = 6;

type Message = { id: string; senderId: string; senderName: string; senderRole: string; senderPhotoUrl: string; text: string; at: number;
  pinned: boolean; pinnedAt: number; imageRefs: string[]; photoOnly: boolean };
type Reader = { uid: string; readAt: number; activeAt: number };
type Member = { uid: string; name: string; role: string; staff: boolean };
type Row = { kind: "day"; label: string } | { kind: "message"; message: Message; mine: boolean; first: boolean; last: boolean; seen: Reader[]; showSeen: boolean };

// ---- ChatPrivacy: this device's choices per account (Android keeps them in SharedPreferences) ----------------------
const PRIVACY = "univia-chat-privacy";
const prefs = (): Record<string, unknown> => { try { return JSON.parse(localStorage.getItem(PRIVACY) || "{}"); } catch { return {}; } };
const setPref = (key: string, value: unknown) => { try { localStorage.setItem(PRIVACY, JSON.stringify({ ...prefs(), [key]: value })); } catch { /* private mode */ } };
const sharesReceipts = (uid: string) => prefs()[`${uid}/receipts`] !== false;
const sharesActive = (uid: string) => prefs()[`${uid}/active`] !== false;

// ---- ChatTimeline / ChatReceipts ----------------------------------------------------------------------------------
const dayKey = (ms: number) => { const d = new Date(ms); return d.getFullYear() * 10_000 + d.getMonth() * 100 + d.getDate(); };
function dayLabel(ms: number) {
  const now = new Date(), y = new Date(); y.setDate(now.getDate() - 1);
  if (dayKey(ms) === dayKey(now.getTime())) return "Today";
  if (dayKey(ms) === dayKey(y.getTime())) return "Yesterday";
  const d = new Date(ms), month = d.toLocaleDateString("en-US", { month: "short" });
  return d.getFullYear() === now.getFullYear() ? `${month} ${d.getDate()}` : `${month} ${d.getDate()}, ${d.getFullYear()}`;
}
const clock = (ms: number) => new Date(ms).toLocaleTimeString("en-US", { hour: "numeric", minute: "2-digit" });
const sameGroup = (a: Message, b: Message) => a.senderId === b.senderId && b.at - a.at >= 0 && b.at - a.at <= GROUP_GAP_MS && dayKey(a.at) === dayKey(b.at);
const seenBy = (m: Message, readers: Reader[], me: string) =>
  readers.filter((r) => r.uid !== me && r.uid !== m.senderId && r.readAt > 0 && r.readAt >= m.at).sort((a, b) => b.readAt - a.readAt);
const firstName = (name: string) => name.trim().split(/\s+/)[0] || name.trim();
const seenLabel = (names: string[]) => names.length === 0 ? "" : names.length === 1 ? `Seen by ${names[0]}`
  : names.length === 2 ? `Seen by ${names[0]} and ${names[1]}` : `Seen by ${names[0]}, ${names[1]} +${names.length - 2}`;
function rows(messages: Message[], me: string, readers: Reader[]): Row[] {
  const out: Row[] = [];
  const newestMine = messages.map((m) => m.senderId).lastIndexOf(me);
  let day = -1;
  messages.forEach((m, i) => {
    if (dayKey(m.at) !== day) { out.push({ kind: "day", label: dayLabel(m.at) }); day = dayKey(m.at); }
    const mine = m.senderId === me, prev = messages[i - 1], next = messages[i + 1];
    out.push({ kind: "message", message: m, mine, first: !prev || !sameGroup(prev, m), last: !next || !sameGroup(m, next),
      seen: mine ? seenBy(m, readers, me) : [], showSeen: mine && i === newestMine });
  });
  return out;
}
/** "ADMIN" is how the President's messages are stored; members see the role, not the code. */
const roleLabel = (role: string) => /^(admin|org manager)$/i.test(role.trim()) ? "President" : role.trim();
const initials = (name: string) => name.trim().split(/\s+/).filter(Boolean).slice(0, 2).map((w) => w[0]).join("").toUpperCase() || "M";

/** Web links and univia://post/… links, underlined in the bubble's own colour (PostSharing.bindMessage). */
function Linked({ value }: { value: string }) {
  const parts = value.split(/(https?:\/\/[^\s]+|univia:\/\/post\/[^\s]+)/g);
  return <>{parts.map((p, i) => i % 2 === 0 ? p
    : p.startsWith("univia://post/") ? <a key={i} href={`#/post/${encodeURIComponent(p.slice("univia://post/".length).split(/[?#]/)[0]!)}`}>{p}</a>
    : <a key={i} href={p} target="_blank" rel="noreferrer">{p}</a>)}</>;
}

// Current profile pictures: the member's own photo, or (for a President posting as ADMIN) the organization's.
const avatarCache = new Map<string, string>();
const avatarAsked = new Set<string>();

/** A round avatar (photo or monogram) in a soft violet ring. */
function RingedAvatar({ url, monogram, seed, size }: { url: string; monogram: string; seed: string; size: number }) {
  return (
    <span className="ch-ring" style={{ width: size, height: size }} aria-hidden="true">
      <span className="ch-mono" style={{ background: colorFor(seed || monogram), fontSize: (size - 6) * (monogram.length >= 3 ? 0.28 : 0.34) }}>{(monogram || "ORG").slice(0, 3)}</span>
      {url && <img src={url} alt="" />}
    </span>
  );
}
function Person({ name, url, size = 40, dot }: { name: string; url?: string; size?: number; dot?: boolean }) {
  return (
    <span className="ch-person" style={{ width: size, height: size }} aria-hidden="true">
      <span>{name.split(/\s+/).filter(Boolean).slice(0, 2).map((w) => w[0]).join("").toUpperCase()}</span>
      {url?.startsWith("https://") && <img src={url} alt="" />}
      {dot && <i className="ch-dot" />}
    </span>
  );
}

/** A private chat photo, through a short-lived link. */
function ChatImage({ source, onOpen, more = 0, wide }: { source: string; onOpen: () => void; more?: number; wide?: boolean }) {
  const [url, setUrl] = useState<string | null>(null);
  useEffect(() => { let live = true; void signedLink(source).then((u) => { if (live) setUrl(u); }); return () => { live = false; }; }, [source]);
  return (
    <button type="button" className={wide ? "ch-photo wide" : "ch-photo"} onClick={(e) => { e.stopPropagation(); onOpen(); }}
      aria-label={more > 0 ? `Photo, and ${more} more` : "Photo"}>
      {url && <img src={url} alt="" />}
      {more > 0 && <span className="ch-more">+{more}</span>}
    </button>
  );
}
function Photos({ refs, onOpen }: { refs: string[]; onOpen: (i: number) => void }) {
  if (refs.length === 0) return null;
  if (refs.length === 1) return <div className="ch-photos"><ChatImage source={refs[0]!} wide onOpen={() => onOpen(0)} /></div>;
  const shown = refs.slice(0, 4);
  return <div className="ch-photos grid">{shown.map((r, i) => <ChatImage key={r} source={r} onOpen={() => onOpen(i)} more={i === shown.length - 1 ? refs.length - shown.length : 0} />)}</div>;
}

function Sheet({ children, onClose, label }: { children: ReactNode; onClose: () => void; label: string }) {
  return (
    <div className="k-sheet-scrim ch-sheet-scrim" role="presentation" onClick={onClose}>
      <div className="k-sheet ch-sheet" role="dialog" aria-modal="true" aria-label={label} onClick={(e) => e.stopPropagation()}>
        <span className="k-sheet-handle" aria-hidden="true" />{children}
      </div>
    </div>
  );
}
function Toggle({ icon: G, title, body, on, change }: { icon: (p: { className?: string }) => ReactNode; title: string; body: string; on: boolean; change: (v: boolean) => void }) {
  return (
    <button type="button" className="k-row ch-toggle" role="switch" aria-checked={on} onClick={() => change(!on)}>
      <span className="k-tile violet" style={{ width: 40, height: 40, borderRadius: 12 }} aria-hidden="true"><G /></span>
      <span className="k-row-body"><strong>{title}</strong><span className="k-row-meta">{body}</span></span>
      <span className={on ? "ch-switch on" : "ch-switch"} aria-hidden="true"><i /></span>
    </button>
  );
}

export function StudentChat({ orgId: rawRoom }: { orgId: string }) {
  const { uid, profile, memberships, access } = useSession();
  const adminsRoom = rawRoom === "admins_all";
  const officers = !adminsRoom && rawRoom.startsWith("officers_");
  const orgId = officers ? rawRoom.slice("officers_".length) : rawRoom;
  const room = rawRoom;
  const membership = memberships.find((m) => m.organizationId === orgId && m.status === "approved");
  const president = access?.organizations.some((o) => o.id === orgId) ?? false;
  const coordinator = !!access?.coordinator;
  const isOfficer = membership?.role === "officer" || (access?.officerOrganizations.some((o) => o.id === orgId) ?? false);
  const allowed = adminsRoom ? (coordinator || (access?.organizations.length ?? 0) > 0) : (president || coordinator || (!!membership && (!officers || isOfficer)));
  const senderName = text(profile?.fullName) || (coordinator ? "Coordinator" : adminsRoom ? "Org Manager" : president ? (access?.organizations.find((o) => o.id === orgId)?.name || "Org Manager") : "Student");
  const senderRole = coordinator && (adminsRoom || !membership) ? "Coordinator" : adminsRoom ? "ADMIN" : president && !membership ? "ADMIN" : membership?.role === "officer" ? membership.position || "" : president ? "ADMIN" : "";
  const senderPhotoUrl = text(profile?.profileImageUrl);

  const [org, setOrg] = useState({ name: "", code: "", adminUid: "", avatarUrl: "" });
  const [members, setMembers] = useState<Map<string, Member> | null>(null);
  const [readers, setReaders] = useState<Reader[]>([]);
  const [, setAvatarTick] = useState(0);
  const [draft, setDraft] = useState("");
  const [pending, setPending] = useState<{ file: File; preview: string }[]>([]);
  const [tray, setTray] = useState("");
  const [busy, setBusy] = useState(false);
  const [pinOpen, setPinOpen] = useState(false);
  const [hiddenPin, setHiddenPin] = useState(() => String(prefs()[`${uid}/pin/${room}`] ?? ""));
  const [menu, setMenu] = useState<{ message: Message; x: number; y: number } | null>(null);
  const [settings, setSettings] = useState(false);
  const [seenFor, setSeenFor] = useState<Message | null>(null);
  const [viewer, setViewer] = useState<{ urls: string[]; start: number } | null>(null);
  const [receipts, setReceipts] = useState(() => sharesReceipts(uid));
  const [activeOn, setActiveOn] = useState(() => sharesActive(uid));
  const list = useRef<HTMLDivElement>(null);
  const titleRef = useRef<HTMLElement>(null);
  const press = useRef(0);
  const offset = useRef({ server: 0, sentAt: 0, seen: 0, readMarked: 0 });

  useEffect(() => {
    setDraft("");
    setTray("");
    setMenu(null);
    setPinOpen(false);
    setSeenFor(null);
    setViewer(null);
    setHiddenPin(String(prefs()[`${uid}/pin/${room}`] ?? ""));
    offset.current = { server: 0, sentAt: 0, seen: 0, readMarked: 0 };
  }, [room, uid]);

  // Only approved members can join (ChatActivity.verifyAccessAndStart).
  useEffect(() => { if (!allowed) { toast("Only approved members can join this chat."); go("messages"); } }, [allowed]);

  // ROOM: organization, members and the welcome card.
  useEffect(() => {
    if (adminsRoom) { setOrg({ name: "Org Managers Group Chat", code: "ADM", adminUid: "", avatarUrl: "" }); return; }
    let live = true;
    void getDoc(`organizations/${orgId}`).then((d) => {
      if (!live || !d) return;
      setOrg({ name: text(d.data.orgName).trim(), code: text(d.data.shortCode).trim(), adminUid: text(d.data.adminUid), avatarUrl: text(d.data.avatarUrl) });
    }).catch(() => undefined);
    return () => { live = false; };
  }, [orgId, adminsRoom]);
  const code = () => org.code || (org.name.split(/\s+/).filter((w) => w && !["of", "and", "the", "&"].includes(w.toLowerCase()))
    .slice(0, 3).map((w) => w[0]).join("").toUpperCase() || "ORG");
  useEffect(() => {
    if (adminsRoom) { setMembers(new Map()); return; }
    let live = true;
    void query("memberships", { where: { organizationId: orgId, status: "approved" } }).then((docs) => {
      if (!live) return;
      const next = new Map<string, Member>();
      docs.forEach((d) => {
        const id = text(d.data.studentId); if (!id) return;
        const officer = text(d.data.role) === "officer";
        if (officers && !officer && id !== org.adminUid) return;
        const role = id === org.adminUid ? "President" : officer ? text(d.data.position) || "Officer" : "Member";
        next.set(id, { uid: id, name: text(d.data.fullName) || "Member", role, staff: officer || id === org.adminUid });
      });
      if (org.adminUid && !next.has(org.adminUid)) next.set(org.adminUid, { uid: org.adminUid, name: `${code()} President`, role: "President", staff: true });
      setMembers(next);
    }).catch(() => { if (live) setMembers(new Map()); });
    return () => { live = false; };
    // eslint-disable-next-line react-hooks/exhaustive-deps
  }, [orgId, org.adminUid, officers, adminsRoom]);

  const feed = useLive(async () => (await query(`chats/${room}/messages`, { orderBy: "createdAt", desc: true, limit: MAX_MESSAGES })).reverse().map((d): Message => ({
    id: d.id, senderId: text(d.data.senderId), senderName: text(d.data.senderName) || "Member", senderRole: text(d.data.senderRole),
    senderPhotoUrl: text(d.data.senderPhotoUrl), text: text(d.data.text), at: Number(d.data.createdAt ?? 0) || Date.now(),
    pinned: d.data.pinned === true, pinnedAt: Number(d.data.pinnedAt ?? 0) || 0,
    imageRefs: (Array.isArray(d.data.imageRefs) ? d.data.imageRefs : []).filter((r: unknown): r is string => typeof r === "string"
      && (r.startsWith("storage://") || r.startsWith("https://"))).slice(0, MAX_PHOTOS),
    photoOnly: d.data.photoOnly === true,
  })), [room], 3000);
  const messages = useMemo(() => feed.data ?? [], [feed.data]);

  const nameOf = (id: string) => members?.get(id)?.name ?? [...messages].reverse().find((m) => m.senderId === id)?.senderName ?? "Member";
  const serverNow = () => Date.now() + offset.current.server;
  const activeOthers = readers.filter((r) => r.uid !== uid && r.activeAt > 0 && Math.abs(serverNow() - r.activeAt) <= ACTIVE_WINDOW_MS);
  const memberCount = members?.size ?? 0;
  const noun = memberCount === 1 ? "member" : "members";
  const subtitle = (compact: boolean) => adminsRoom ? "Coordinator & Presidents"
    : officers ? (memberCount === 0 ? "Officers & President" : `${memberCount} officers`)
    : memberCount === 0 ? (compact ? "Members only" : "Group chat · Members only")
    : compact ? `${memberCount} ${noun}` : `Group chat · ${memberCount} ${noun}`;
  const amStaff = adminsRoom || president || coordinator || uid === org.adminUid || members?.get(uid)?.staff === true;
  const title = org.name || "Organization";

  // READ RECEIPTS AND ACTIVE MEMBERS: one record per member, server times only.
  async function fetchReaders() {
    try {
      const docs = await query(`chats/${room}/readers`);
      const next = docs.map((d) => ({ uid: d.id, readAt: Number(d.data.readAt ?? 0) || 0, activeAt: Number(d.data.activeAt ?? 0) || 0 }));
      const own = next.find((r) => r.uid === uid)?.activeAt ?? 0;
      if (own > 0 && own !== offset.current.seen && offset.current.sentAt > 0) { offset.current.server = own - offset.current.sentAt; offset.current.seen = own; }
      setReaders(next);
    } catch { /* receipts stay hidden */ }
  }
  async function writeReader({ read = false, active, clearRead = false }: { read?: boolean; active?: boolean; clearRead?: boolean }) {
    if (!allowed || !uid) return;
    const data: Record<string, unknown> = { uid };
    if (clearRead) data.readAt = null;
    else if (read && sharesReceipts(uid)) data.readAt = serverTimestamp();
    if (active === true && sharesActive(uid)) { data.activeAt = serverTimestamp(); offset.current.sentAt = Date.now(); }
    if (active === false) data.activeAt = null;
    if (Object.keys(data).length === 1) return;
    try { await commit([{ op: "set", path: `chats/${room}/readers/${uid}`, data, merge: true }]); if (document.visibilityState === "visible") void fetchReaders(); }
    catch { /* before the server change or offline: quietly skipped */ }
  }
  function markRead() {
    if (!allowed || document.visibilityState !== "visible") return;
    const newest = [...messages].reverse().find((m) => m.senderId !== uid)?.at;
    if (!newest || newest <= offset.current.readMarked) return;
    offset.current.readMarked = newest;
    void writeReader({ read: true, active: true });
  }
  useEffect(() => {
    if (!allowed) return;
    const start = () => { void writeReader({ active: true }); void fetchReaders(); };
    start();
    const poll = window.setInterval(() => { if (document.visibilityState === "visible") void fetchReaders(); }, READERS_POLL_MS);
    const beat = window.setInterval(() => { if (document.visibilityState === "visible") void writeReader({ active: true }); }, HEARTBEAT_MS);
    const visibility = () => { if (document.visibilityState === "visible") start(); else if (sharesActive(uid)) void writeReader({ active: false }); };
    document.addEventListener("visibilitychange", visibility);
    return () => {
      window.clearInterval(poll); window.clearInterval(beat); document.removeEventListener("visibilitychange", visibility);
      if (sharesActive(uid)) void writeReader({ active: false });
    };
    // eslint-disable-next-line react-hooks/exhaustive-deps
  }, [allowed, room, uid]);
  // eslint-disable-next-line react-hooks/exhaustive-deps
  useEffect(() => { markRead(); }, [messages]);

  // Avatars of other senders.
  useEffect(() => {
    messages.forEach((m) => {
      if (m.senderId === uid || !m.senderId || avatarAsked.has(m.senderId)) return;
      avatarAsked.add(m.senderId);
      void getDoc(`users/${m.senderId}`).then(async (u) => {
        const own = text(u?.data.profileImageUrl) || text(u?.data.avatarUrl);
        if (own) { avatarCache.set(m.senderId, own); setAvatarTick((t) => t + 1); return; }
        if (!/^admin$/i.test(m.senderRole)) return;
        const orgOf = text(u?.data.organizationId);
        if (!orgOf) return;
        const o = await getDoc(`organizations/${orgOf}`);
        const url = text(o?.data.avatarUrl);
        if (url) { avatarCache.set(m.senderId, url); setAvatarTick((t) => t + 1); }
      }).catch(() => avatarAsked.delete(m.senderId));
    });
  }, [messages, uid]);

  // New messages scroll to the end (stackFromEnd).
  const count = messages.length;
  const ready = feed.data !== null;
  useEffect(() => { const el = list.current; if (el) el.scrollTop = el.scrollHeight; }, [count, ready]);

  // Long organization names shrink to 13sp before they are shortened with "…" (autoSize 13–16sp, step 1).
  useLayoutEffect(() => {
    const el = titleRef.current;
    if (!el) return;
    const fit = () => { let size = 16; el.style.fontSize = `${size}px`; while (size > 13 && el.scrollWidth > el.clientWidth) { size -= 1; el.style.fontSize = `${size}px`; } };
    fit(); window.addEventListener("resize", fit);
    return () => window.removeEventListener("resize", fit);
  }, [org.name]);

  // The keyboard: keep the composer above it.
  useEffect(() => {
    const vv = window.visualViewport;
    if (!vv) return;
    const fit = () => { document.documentElement.style.setProperty("--ch-h", `${vv.height}px`); window.scrollTo(0, 0); };
    fit(); vv.addEventListener("resize", fit);
    return () => { vv.removeEventListener("resize", fit); document.documentElement.style.removeProperty("--ch-h"); };
  }, []);

  // The newest notice pinned by the President or an officer.
  const pin = messages.filter((m) => m.pinned && (adminsRoom || m.senderId === org.adminUid || members?.get(m.senderId)?.staff === true))
    .sort((a, b) => (b.pinnedAt || b.at) - (a.pinnedAt || a.at))[0];
  const pinKey = pin ? `${pin.id}/${pin.pinnedAt}` : "";
  const pinRole = pin ? (pin.senderId === org.adminUid ? "President" : members?.get(pin.senderId)?.role ?? roleLabel(pin.senderRole)) || (adminsRoom ? "Manager" : "Officer") : "";

  async function openPhotos(refs: string[], start: number) {
    const urls = (await Promise.all(refs.map((r) => signedLink(r)))).filter((u): u is string => !!u);
    if (urls.length === 0) { toast("This photo couldn't be opened."); return; }
    setViewer({ urls, start: Math.min(start, urls.length - 1) });
  }
  function choose(files: FileList | null) {
    if (!files) return;
    const space = MAX_PHOTOS - pending.length;
    const fresh = [...files].filter((f) => f.type.startsWith("image/"));
    if (fresh.length > space) toast(`You can send up to ${MAX_PHOTOS} photos at a time.`);
    setPending((p) => [...p, ...fresh.slice(0, space).map((file) => ({ file, preview: URL.createObjectURL(file) }))]);
  }
  const previews = useRef<string[]>([]);
  previews.current = pending.map((p) => p.preview);
  useEffect(() => () => previews.current.forEach((u) => URL.revokeObjectURL(u)), []);

  async function post(caption: string, refs: string[]) {
    const body = caption || (refs.length === 1 ? "Sent a photo" : `Sent ${refs.length} photos`);
    const data: Record<string, unknown> = { senderId: uid, senderName, senderRole, senderPhotoUrl, text: body, createdAt: serverTimestamp() };
    if (refs.length) { data.imageRefs = refs; if (!caption) data.photoOnly = true; }
    const id = await addDoc(`chats/${room}/messages`, data);
    void feed.reload();
    // A member's message in the main room notifies the organization's President.
    if (!adminsRoom && !officers && !president && !coordinator) void addDoc("notifications", {
      organizationId: orgId, organizationName: org.name, title: "New Group Chat Message",
      message: `${senderName}: ${body.length > 70 ? body.slice(0, 70) + "..." : body}`, type: "chat", recipientRole: "admin",
      read: false, createdAt: serverTimestamp(), referenceId: id, studentId: uid,
    }).catch(() => {});
  }
  async function send(e?: FormEvent) {
    e?.preventDefault();
    const caption = draft.trim();
    if ((!caption && pending.length === 0) || busy || !allowed) return;
    setBusy(true);
    if (pending.length === 0) {
      try { await post(caption, []); setDraft((d) => (d.trim() === caption ? "" : d)); }
      catch (err) { toast(`Message not sent. Your draft is still here. ${err instanceof Error ? err.message : ""}`); }
      finally { setBusy(false); }
      return;
    }
    const photos = pending.slice();
    const refs: string[] = [];
    try {
      for (const [i, p] of photos.entries()) {
        setTray(`Sending photo ${i + 1} of ${photos.length}…`);
        refs.push(await uploadPrivate(await toJpeg(p.file), { purpose: "chat_photo", room, extension: "jpg" }));
      }
      await post(caption, refs);
      photos.forEach((p) => URL.revokeObjectURL(p.preview));
      setPending((all) => all.filter((p) => !photos.includes(p)));
      setDraft((d) => (d.trim() === caption ? "" : d));
    } catch (err) {
      toast(`Photos not sent. They are still here. ${err instanceof Error ? err.message : ""}`);
    } finally { setTray(""); setBusy(false); }
  }

  async function togglePin(m: Message) {
    try {
      await updateDoc(`chats/${room}/messages/${m.id}`, m.pinned ? { pinned: false, pinnedAt: null } : { pinned: true, pinnedAt: serverTimestamp() });
      toast(m.pinned ? "Notice unpinned" : "Pinned for everyone in this chat");
      void feed.reload();
    } catch (err) { toast(`Couldn't update the notice. ${err instanceof Error ? err.message : ""}`); }
  }
  // PopupWindow.showAsDropDown: under the message, or above it when there is no room below.
  function openMenu(m: Message, el: HTMLElement) {
    const r = el.getBoundingClientRect();
    const items = (m.imageRefs.length ? 1 : 0) + (m.photoOnly ? 0 : 1) + (m.senderId === uid ? 1 + (amStaff ? 1 : 0) : 0);
    if (items === 0) return;
    const height = 14 + items * 48 + (m.senderId === uid && amStaff ? 9 : 0);
    const below = r.bottom - 6;
    setMenu({ message: m, x: Math.max(8, Math.min(window.innerWidth - 240, r.right - 232)),
      y: below + height <= window.innerHeight - 8 ? below : Math.max(8, r.top + 6 - height) });
  }
  const pressHandlers = (m: Message) => ({
    onContextMenu: (e: React.MouseEvent<HTMLElement>) => { e.preventDefault(); openMenu(m, e.currentTarget); },
    onTouchStart: (e: React.TouchEvent<HTMLElement>) => { const el = e.currentTarget; press.current = window.setTimeout(() => openMenu(m, el), 500); },
    onTouchEnd: () => window.clearTimeout(press.current), onTouchMove: () => window.clearTimeout(press.current),
  });

  const timeline = rows(messages, uid, readers);
  const empty = ready && messages.length === 0;
  const active = activeOthers.length;
  const trayText = tray || (pending.length ? `${pending.length === 1 ? "1 photo" : `${pending.length} photos`} ready · add a caption if you like, then Send` : "");
  const back = () => (history.length > 1 ? history.back() : go("messages"));

  return (
    <div className="ch">
      <header className="ch-header">
        <button type="button" className="ch-raised" onClick={back} aria-label="Back"><I.coBack /></button>
        <span className="ch-head-avatar">
          <RingedAvatar url={org.avatarUrl} monogram={code()} seed={orgId} size={46} />
          {active > 0 && <i className="ch-dot" />}
        </span>
        <span className="ch-titles">
          <strong ref={titleRef}>{title}</strong>
          <span className="ch-sub"><span>{subtitle(active > 0)}</span>
            {active > 0 && <b aria-label={`${active} ${active === 1 ? "member" : "members"} active now`}><I.dot />{active} active</b>}</span>
        </span>
        <button type="button" className="ch-raised" onClick={() => setSettings(true)} aria-label="Chat settings"><I.sliders /></button>
      </header>
      <hr className="ch-line" />
      {pin && pinKey !== hiddenPin && (
        <div className="ch-pinned" role="button" tabIndex={0} onClick={() => document.getElementById(`m-${pin.id}`)?.scrollIntoView({ behavior: "smooth", block: "center" })}>
          <span className="ch-pin-icon" aria-hidden="true"><I.pin /></span>
          <span className="ch-pin-copy"><small>PINNED NOTICE · {pinRole}</small><strong className={pinOpen ? "open" : ""}>{pin.text}</strong></span>
          <button type="button" className={pinOpen ? "ch-pin-btn up" : "ch-pin-btn"} onClick={(e) => { e.stopPropagation(); setPinOpen(!pinOpen); }}
            aria-label={pinOpen ? "Show less" : "Show the whole notice"}><I.chevronDown /></button>
          <button type="button" className="ch-pin-btn" onClick={(e) => { e.stopPropagation(); setPref(`${uid}/pin/${room}`, pinKey); setHiddenPin(pinKey); }}
            aria-label="Hide this notice"><I.close /></button>
        </div>
      )}
      <div className="ch-list" ref={list}>
        <div className="ch-intro">
          <RingedAvatar url={org.avatarUrl} monogram={code()} seed={orgId} size={64} />
          <span className="ch-badge"><I.shieldLine />{adminsRoom ? "Managers & Coordinator" : officers ? "Officers only" : `Official ${code()} Channel`}</span>
          <h2>{adminsRoom ? "Org Managers Group Chat" : officers ? `${org.name || "Organization"} officers` : `Welcome to ${org.name || "your organization"}`}</h2>
          <p>{adminsRoom ? "The Coordinator and every organization's President." : officers ? `A private space for ${code()} officers and the President.` : `Official space for BISU Balilihan ${code()} members & officers.`}</p>
          {empty && <p className="ch-empty">No messages yet. Say hello!</p>}
        </div>
        {feed.error && !feed.data && <p className="ch-empty">Failed to load messages: {feed.error}</p>}
        {timeline.map((row, i) => {
          if (row.kind === "day") return <div key={`d${i}`} className="ch-day"><span>{row.label}</span></div>;
          const m = row.message;
          const caption = !(m.photoOnly && m.imageRefs.length > 0);
          const time = <>{m.pinned && <I.pin />}{m.pinned ? `Pinned · ${clock(m.at)}` : clock(m.at)}</>;
          const body = (<>
            {m.imageRefs.length > 0 && <div className={caption ? "ch-photo-wrap" : "ch-photo-wrap tight"}><Photos refs={m.imageRefs} onOpen={(n) => void openPhotos(m.imageRefs, n)} /></div>}
            {caption && <span className="ch-text"><Linked value={m.text} /></span>}
          </>);
          if (row.mine) {
            const seen = row.seen.length > 0;
            return (
              <div key={m.id} id={`m-${m.id}`} className={row.first ? "ch-row mine first" : "ch-row mine"}>
                <div className={`ch-bubble mine${row.first ? " first" : ""}${row.last ? " last" : ""}`} {...pressHandlers(m)}>
                  {body}
                  <span className="ch-meta"><span className="ch-time">{time}</span>
                    <span className={seen ? "ch-receipt seen" : "ch-receipt"} aria-label={seen ? "Seen" : "Sent"}>{seen ? <I.checkDouble /> : <I.coCheck />}</span></span>
                </div>
                {row.showSeen && seen && <button type="button" className="ch-seen" onClick={() => setSeenFor(m)}>{seenLabel(row.seen.map((r) => firstName(nameOf(r.uid))))}</button>}
              </div>
            );
          }
          const role = roleLabel(m.senderRole);
          const url = avatarCache.get(m.senderId) || m.senderPhotoUrl;
          return (
            <div key={m.id} id={`m-${m.id}`} className={row.first ? "ch-row other first" : "ch-row other"}>
              <span className="ch-avatar" style={{ visibility: row.last ? "visible" : "hidden" }} aria-hidden="true">
                <span>{initials(m.senderName)}</span>{url.startsWith("https://") && <img src={url} alt="" />}
              </span>
              <div className="ch-col">
                {row.first && <span className="ch-sender"><strong>{m.senderName}</strong>{role && <em>{role}</em>}</span>}
                <div className={`ch-bubble other${row.first ? " first" : ""}${row.last ? " last" : ""}`} {...pressHandlers(m)}>
                  {body}
                  <span className="ch-time">{time}</span>
                </div>
              </div>
            </div>
          );
        })}
      </div>
      {pending.length > 0 && (
        <div className="ch-tray">
          <p>{trayText}</p>
          <div className="ch-tray-list">
            {pending.map((p, i) => (
              <span key={p.preview} className="ch-tray-item"><img src={p.preview} alt={`Photo ${i + 1}`} />
                {!busy && <button type="button" onClick={() => { URL.revokeObjectURL(p.preview); setPending((all) => all.filter((x) => x !== p)); }}
                  aria-label={`Remove photo ${i + 1}`}><I.close /></button>}</span>
            ))}
          </div>
        </div>
      )}
      <form className="ch-composer" onSubmit={(e) => void send(e)}>
        <label className={busy || !allowed ? "ch-raised ch-attach off" : "ch-raised ch-attach"} aria-label="Add photos">
          <I.plus /><input type="file" accept="image/*" multiple disabled={busy || !allowed}
            onChange={(e) => { if (pending.length >= MAX_PHOTOS) toast(`You can send up to ${MAX_PHOTOS} photos at a time.`); else choose(e.target.files); e.target.value = ""; }} />
        </label>
        <textarea rows={1} value={draft} placeholder={officers ? "Message officers…" : "Write a message…"} aria-label="Message" maxLength={2000}
          onChange={(e) => { setDraft(e.target.value); const t = e.target; t.style.height = "auto"; t.style.height = `${Math.min(t.scrollHeight, 128)}px`; }} />
        <button type="submit" className="ch-send" disabled={busy || !allowed} aria-label="Send"><I.send /></button>
      </form>

      {menu && (
        <div className="ch-menu-scrim" role="presentation" onClick={() => setMenu(null)}>
          <div className="ch-menu" role="menu" style={{ left: menu.x, top: menu.y }} onClick={(e) => e.stopPropagation()}>
            {menu.message.imageRefs.length > 0 && <button type="button" role="menuitem" onClick={() => { setMenu(null); void openPhotos(menu.message.imageRefs, 0); }}>
              <I.zoomIn />{menu.message.imageRefs.length === 1 ? "View photo" : "View photos"}</button>}
            {!menu.message.photoOnly && <button type="button" role="menuitem" onClick={() => {
              setMenu(null); void navigator.clipboard?.writeText(menu.message.text).then(() => toast("Message copied")).catch(() => undefined); }}><I.copy />Copy text</button>}
            {menu.message.senderId === uid && <button type="button" role="menuitem" onClick={() => { setMenu(null); setSeenFor(menu.message); }}><I.checkCircleLine />Seen by</button>}
            {menu.message.senderId === uid && amStaff && (<><hr />
              <button type="button" role="menuitem" onClick={() => { setMenu(null); void togglePin(menu.message); }}><I.pin />{menu.message.pinned ? "Unpin notice" : "Pin as notice"}</button></>)}
          </div>
        </div>
      )}

      {settings && (
        <Sheet label="Chat settings" onClose={() => setSettings(false)}>
          <h2 className="ch-sheet-title">Chat settings</h2>
          <div className="k-card ch-id-card">
            <div className="k-identity-row">
              <RingedAvatar url={org.avatarUrl} monogram={code()} seed={orgId} size={52} />
              <span className="ch-id-copy"><strong>{title}</strong><small>{subtitle(false)}</small></span>
              {active > 0 && <b className="ch-active"><I.dot />{active} active</b>}
            </div>
          </div>
          <div className="k-section"><h2>Privacy</h2></div>
          <div className="k-group" style={{ marginBottom: 21 }}>
            <Toggle icon={I.checkCircleLine} title="Read receipts" body="Members can see when you've read their messages." on={receipts}
              change={(on) => { setPref(`${uid}/receipts`, on); setReceipts(on); if (on) { offset.current.readMarked = 0; markRead(); } else void writeReader({ clearRead: true }); }} />
            <Toggle icon={I.users} title="Active status" body="Members can see when you have this chat open." on={activeOn}
              change={(on) => { setPref(`${uid}/active`, on); setActiveOn(on); void writeReader({ active: on }); }} />
          </div>
          {members === null ? (<><div className="k-section"><h2>Members</h2></div><p className="k-note-box"><I.info /><span>Members are still loading.</span></p></>)
            : members.size > 0 && (<>
              <div className="k-section"><h2>Members ({members.size})</h2></div>
              <div className="k-group" style={{ marginBottom: 13 }}>
                {[...members.values()].sort((a, b) => {
                  const act = (m: Member) => (activeOthers.some((r) => r.uid === m.uid) ? 0 : 1);
                  const rank = (m: Member) => (m.role === "President" ? 0 : m.staff ? 1 : 2);
                  return act(a) - act(b) || rank(a) - rank(b) || a.name.toLowerCase().localeCompare(b.name.toLowerCase());
                }).map((m) => {
                  const on = activeOthers.some((r) => r.uid === m.uid);
                  return (
                    <div key={m.uid} className="k-row">
                      <Person name={m.name} dot={on} />
                      <span className="k-row-body"><strong>{m.uid === uid ? `${m.name} (you)` : m.name}</strong>
                        <span className="k-row-meta">{[m.role || "Member", on ? "Active now" : ""].filter(Boolean).join(" · ")}</span></span>
                    </div>
                  );
                })}
              </div>
              <p className="ch-fine">Active status and read receipts show for members using this version of Univia who share them.</p>
            </>)}
        </Sheet>
      )}

      {seenFor && (() => {
        const readBy = seenBy(seenFor, readers, uid);
        return (
          <Sheet label="Seen by" onClose={() => setSeenFor(null)}>
            <h2 className="ch-sheet-title tight">Seen by</h2>
            <p className="ch-seen-text">{seenFor.text.replace(/\n/g, " ")}</p>
            {readBy.length === 0 ? <p className="k-note-box"><I.info /><span>No one has read this message yet.</span></p> : (
              <div className="k-group" style={{ marginBottom: 17 }}>
                {readBy.map((r) => (
                  <div key={r.uid} className="k-row"><Person name={nameOf(r.uid)} />
                    <span className="k-row-body"><strong>{nameOf(r.uid)}</strong><span className="k-row-meta">Read {dayLabel(r.readAt)}, {clock(r.readAt)}</span></span></div>
                ))}
              </div>
            )}
            <p className="ch-fine">{receipts ? "Only members who share read receipts appear here."
              : "You've turned off read receipts, so others don't see when you read. You can change this in Chat settings."}</p>
          </Sheet>
        );
      })()}

      {viewer && <PhotoViewer images={viewer.urls} start={viewer.start} post={null} onClose={() => setViewer(null)} />}
    </div>
  );
}
