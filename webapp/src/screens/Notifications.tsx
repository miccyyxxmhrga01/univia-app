import { useSession } from "../lib/session";
import { query, updateDoc, type Doc } from "../lib/db";
import { useLive, go } from "../lib/hooks";
import { text, timeAgo } from "../lib/format";
import { Empty, Problem, Skeleton, TopBar } from "../ui/ui";
import { Icon } from "../ui/icons";

export function useNotifications() {
  const { uid } = useSession();
  return useLive(() => query("notifications", { where: { userId: uid }, orderBy: "createdAt", desc: true, limit: 60 }), [uid], 20000);
}

export function Notifications() {
  const feed = useNotifications();
  async function open(n: Doc) {
    if (n.data.read !== true) { try { await updateDoc(n.path, { read: true }); void feed.reload(); } catch { /* opening still works */ } }
    const org = text(n.data.organizationId);
    const ref = text(n.data.referenceId);
    if (/^(organizationDocuments|renewalRequirements)\/[^/]+$/.test(ref)) go(`doc/${ref}`);
    else if (text(n.data.type) === "chat" && org) go(`messages/${org}`);
    else if (org) go(`orgs/${org}`);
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
