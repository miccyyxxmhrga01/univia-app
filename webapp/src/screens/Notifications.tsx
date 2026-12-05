import { useSession } from "../lib/session";
import { query, updateDoc, type Doc } from "../lib/db";
import { useLive, go } from "../lib/hooks";
import { text, timeAgo } from "../lib/format";
import { Empty, Problem, Skeleton, TopBar } from "../ui/ui";
import { Icon } from "../ui/icons";

const SYNTH_PREFIX = "synthetic_post/";
const POST_STATE_KEY = "univia-post-notif-state";
type LocalPostState = { watermark: number; read: string[]; hidden: string[] };

function readPostState(uid: string): LocalPostState {
  if (!uid) return { watermark: Date.now(), read: [], hidden: [] };
  try {
    const all = JSON.parse(localStorage.getItem(POST_STATE_KEY) || "{}");
    const cur = all?.[uid];
    if (cur && typeof cur === "object") {
      return {
        watermark: Number(cur.watermark) || Date.now(),
        read: Array.isArray(cur.read) ? cur.read : [],
        hidden: Array.isArray(cur.hidden) ? cur.hidden : [],
      };
    }
    const init: LocalPostState = { watermark: Date.now(), read: [], hidden: [] };
    localStorage.setItem(POST_STATE_KEY, JSON.stringify({ ...all, [uid]: init }));
    return init;
  } catch {
    return { watermark: Date.now(), read: [], hidden: [] };
  }
}

function writePostState(uid: string, patch: (s: LocalPostState) => LocalPostState) {
  if (!uid) return;
  try {
    const all = JSON.parse(localStorage.getItem(POST_STATE_KEY) || "{}");
    const next = patch(readPostState(uid));
    localStorage.setItem(POST_STATE_KEY, JSON.stringify({ ...all, [uid]: {
      watermark: next.watermark,
      read: next.read.slice(-400),
      hidden: next.hidden.slice(-400),
    } }));
  } catch { /* private mode */ }
}

export const isSyntheticNotice = (n: Doc) => n.path.startsWith(SYNTH_PREFIX);

export function markPostNoticesRead(uid: string, ids: string[]) {
  if (!uid || ids.length === 0) return;
  writePostState(uid, (s) => ({ ...s, read: [...new Set([...s.read, ...ids])] }));
}

export function hidePostNotices(uid: string, ids: string[]) {
  if (!uid || ids.length === 0) return;
  writePostState(uid, (s) => ({ ...s, hidden: [...new Set([...s.hidden, ...ids])] }));
}

export function useNotifications() {
  const { uid, memberships } = useSession();
  const approvedOrgs = memberships
    .filter((m) => m.status === "approved" && m.organizationId)
    .map((m) => m.organizationId)
    .sort()
    .join(",");

  return useLive(async () => {
    const orgSet = new Set(approvedOrgs ? approvedOrgs.split(",") : []);
    const [records, posts] = await Promise.all([
      query("notifications", { where: { userId: uid }, orderBy: "createdAt", desc: true, limit: 60 }),
      orgSet.size > 0
        ? query("posts", { orderBy: "createdAt", desc: true, limit: 25 }).catch(() => [] as Doc[])
        : Promise.resolve([] as Doc[]),
    ]);
    const legacyPostIds = new Set(
      records
        .filter((n) => ["organization_post", "post"].includes(text(n.data.type).toLowerCase()))
        .map((n) => text(n.data.postId) || text(n.data.referenceId))
        .filter(Boolean),
    );
    const local = readPostState(uid);
    const readSet = new Set(local.read);
    const hiddenSet = new Set(local.hidden);
    const synthetic: Doc[] = [];
    for (const p of posts) {
      const orgId = text(p.data.organizationId);
      if (!orgId || !orgSet.has(orgId) || text(p.data.createdBy) === uid || legacyPostIds.has(p.id) || hiddenSet.has(p.id)) continue;
      const createdAt = Number(p.data.createdAt ?? 0) || 0;
      const orgName = text(p.data.organizationName) || "Organization";
      const content = text(p.data.textContent) || text(p.data.caption);
      const preview = content.length > 80 ? content.slice(0, 80) + "..." : content;
      const isRead = readSet.has(p.id) || (createdAt > 0 && createdAt <= local.watermark);
      synthetic.push({
        id: `post_${p.id}`,
        path: `${SYNTH_PREFIX}${p.id}`,
        version: p.version,
        data: {
          userId: uid,
          title: `${orgName} posted`,
          message: preview || `${orgName} shared a new post.`,
          type: "organization_post",
          organizationId: orgId,
          organizationName: orgName,
          postId: p.id,
          referenceId: p.id,
          read: isRead,
          createdAt,
        },
      });
    }
    return [...records, ...synthetic].sort(
      (a, b) => (Number(b.data.createdAt ?? 0) || 0) - (Number(a.data.createdAt ?? 0) || 0) || a.id.localeCompare(b.id),
    );
  }, [uid, approvedOrgs], 30_000);
}

export function Notifications() {
  const { uid } = useSession();
  const feed = useNotifications();
  async function open(n: Doc) {
    if (n.data.read !== true) {
      try {
        if (isSyntheticNotice(n)) markPostNoticesRead(uid, [text(n.data.postId) || text(n.data.referenceId)]);
        else await updateDoc(n.path, { read: true });
        void feed.reload();
      } catch { /* opening still works */ }
    }
    const org = text(n.data.organizationId);
    const ref = text(n.data.referenceId);
    if (/^(organizationDocuments|renewalRequirements)\/[^/]+$/.test(ref)) go(`doc/${ref.split("/").map(encodeURIComponent).join("/")}`);
    else if (text(n.data.type) === "chat" && org) go(`messages/${org}`);
    else if (["comment", "announcement", "organization_post", "post"].includes(text(n.data.type).toLowerCase()) && (text(n.data.postId) || ref)) {
      go(`post/${text(n.data.postId) || ref}`);
    } else if (org) go(`orgs/${org}`);
  }
  return (
    <div className="page">
      <TopBar title="Notifications" back={() => (history.length > 1 ? history.back() : go("home"))} />
      {feed.error && !feed.data ? <Problem message={feed.error} retry={feed.reload} /> :
        !feed.data ? <Skeleton rows={4} /> :
        feed.data.length === 0 ? <Empty icon="bell" title="You're all caught up" body="Updates about your applications and organizations appear here." /> :
        <div className="list card">
          {feed.data.map((n) => (
            <button key={n.id} className={`row note ${n.data.read === true ? "" : "unread"}`} onClick={() => void open(n)}>
              <span className="note-icon"><Icon name="bell" size={18} /></span>
              <span className="row-body"><strong>{text(n.data.title) || "Univia"}</strong><span>{text(n.data.message)}</span></span>
              <span className="row-time">{timeAgo(Number(n.data.createdAt ?? 0))}</span>
            </button>
          ))}
        </div>}
    </div>
  );
}
