import { useState, type FormEvent } from "react";
import { useSession } from "../lib/session";
import { addDoc, commit, getDoc, increment, query, serverTimestamp } from "../lib/db";
import { useLive, go } from "../lib/hooks";
import { text, timeAgo } from "../lib/format";
import { Avatar, Empty, Problem, Skeleton, TopBar } from "../ui/ui";
import { Icon } from "../ui/icons";
import { Feed, toPost } from "./Posts";

/** A post with its comments (posts/{id}/comments, oldest first), like the Android comments sheet. */
export function Comments({ postId }: { postId: string }) {
  const { uid, orgs, profile, memberships } = useSession();
  const post = useLive(() => getDoc(`posts/${postId}`), [postId]);
  const comments = useLive(() => query(`posts/${postId}/comments`, { orderBy: "createdAt" }), [postId], 6000);
  const [draft, setDraft] = useState("");
  const [sending, setSending] = useState(false);
  const [failed, setFailed] = useState("");
  const shown = post.data ? toPost(post.data) : null;

  async function send(e: FormEvent) {
    e.preventDefault();
    const body = draft.trim();
    if (!body || sending || !shown) return;
    setSending(true); setFailed("");
    const name = text(profile?.fullName) || "User";
    try {
      await commit([
        { op: "set", path: `posts/${postId}/comments/${crypto.randomUUID()}`, data: { userId: uid, authorName: name, text: body, createdAt: serverTimestamp() } },
        { op: "update", path: `posts/${postId}`, data: { commentCount: increment(1) } },
      ]);
      setDraft("");
      void comments.reload(); void post.reload();
      void addDoc("notifications", {
        organizationId: shown.organizationId, organizationName: shown.organizationName, title: "New Comment on Your Post",
        message: `${name} commented: ${body.length > 70 ? body.slice(0, 70) + "..." : body}`, type: "comment", recipientRole: "admin",
        read: false, createdAt: serverTimestamp(), referenceId: postId, postId, studentId: uid,
      }).catch(() => {});
    } catch (err) {
      setFailed(err instanceof Error ? `Comment not posted. ${err.message}` : "Comment not posted.");
    } finally { setSending(false); }
  }
  async function remove(path: string) {
    if (!confirm("Delete this comment?")) return;
    try {
      await commit([{ op: "delete", path }, { op: "update", path: `posts/${postId}`, data: { commentCount: increment(-1) } }]);
      void comments.reload(); void post.reload();
    } catch (err) { alert(err instanceof Error ? err.message : "Couldn't delete the comment."); }
  }

  return (
    <div className="chat">
      <TopBar title="Comments" back={() => (history.length > 1 ? history.back() : go("home"))} />
      <div className="chat-scroll comments">
        {post.error && !post.data ? <Problem message={post.error} retry={post.reload} /> :
          post.loading && !post.data ? <Skeleton rows={2} /> :
          !shown ? <Empty icon="comment" title="This post is no longer available" /> :
          !shown.visible(memberships) ? <Empty icon="orgs" title="Members only" body="Only members of this organization can see this post." /> :
          <>
            <Feed posts={[shown]} orgs={orgs} open={false} />
            <h2 className="comments-head">Comments</h2>
            {comments.error && !comments.data ? <Problem message={comments.error} retry={comments.reload} /> :
              !comments.data ? <Skeleton rows={2} /> :
              comments.data.length === 0 ? <p className="muted center">No comments yet. Be the first to comment!</p> :
              <ul className="comment-list">
                {comments.data.map((c) => (
                  <li key={c.id}>
                    <Avatar name={text(c.data.authorName) || "User"} size={36} round />
                    <div className="comment-body">
                      <p><strong>{text(c.data.authorName) || "User"}</strong> <span className="muted">{timeAgo(Number(c.data.createdAt ?? 0))}</span></p>
                      <p className="comment-text">{text(c.data.text)}</p>
                    </div>
                    {text(c.data.userId) === uid && <button className="icon-btn small" onClick={() => void remove(c.path)} aria-label="Delete comment"><Icon name="close" size={18} /></button>}
                  </li>
                ))}
              </ul>}
          </>}
      </div>
      {shown && shown.visible(memberships) && (
        <form className="composer" onSubmit={send}>
          {failed && <p className="form-error" role="alert">{failed}</p>}
          <textarea rows={1} value={draft} placeholder="Write a comment" aria-label="Write a comment" maxLength={1000} onChange={(e) => setDraft(e.target.value)} />
          <button className="send" type="submit" disabled={!draft.trim() || sending} aria-label="Post comment"><Icon name="send" size={20} /></button>
        </form>
      )}
    </div>
  );
}
