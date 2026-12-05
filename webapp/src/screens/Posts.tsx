import { useEffect, useState } from "react";
import { DbError, commit, getDoc, serverTimestamp, type Doc } from "../lib/db";
import { useSession, type Membership, type Org } from "../lib/session";
import { go } from "../lib/hooks";
import { text, timeAgo } from "../lib/format";
import { Avatar, Pill } from "../ui/ui";
import { Icon } from "../ui/icons";

export type Post = ReturnType<typeof toPost>;
export function toPost(d: Doc) {
  const v = d.data;
  const images: string[] = Array.isArray(v.imageUrls) ? v.imageUrls.filter((u: unknown) => typeof u === "string" && u) : [];
  const audience = text(v.audience).toLowerCase() || "everyone";
  return {
    id: d.id, organizationId: text(v.organizationId), organizationName: text(v.organizationName), body: text(v.caption) || text(v.textContent),
    images, at: Number(v.createdAt ?? 0) || 0, likes: Number(v.likeCount ?? 0) || 0, comments: Number(v.commentCount ?? 0) || 0,
    category: text(v.category) || text(v.postType), pinned: v.pinned === true, role: text(v.posterRole), posterName: text(v.posterName), title: text(v.title),
    /** Members-only posts stay within their organization. */
    visible: (memberships: Membership[]) => audience === "everyone" || audience === "public" ||
      memberships.some((m) => m.status === "approved" && m.organizationId === text(v.organizationId)),
  };
}
const label = (c: string) => (c ? c.charAt(0).toUpperCase() + c.slice(1) : "");

/** The Android like toggle: read the like and the post, then write both against those versions (retry on conflict). */
export async function toggleLike(postId: string, uid: string) {
  const likePath = `posts/${postId}/likes/${uid}`;
  const postPath = `posts/${postId}`;
  for (let attempt = 0; attempt < 4; attempt++) {
    const [like, post] = await Promise.all([getDoc(likePath), getDoc(postPath)]);
    if (!post) throw new Error("This post is no longer available.");
    const count = Math.max(0, Number(post.data.likeCount ?? 0) || 0);
    const adding = !like;
    const next = adding ? count + 1 : Math.max(0, count - 1);
    try {
      await commit([
        adding ? { op: "set", path: likePath, data: { userId: uid, createdAt: serverTimestamp() } } : { op: "delete", path: likePath },
        { op: "update", path: postPath, data: { likeCount: next } },
      ], [{ path: likePath, version: like?.version ?? 0 }, { path: postPath, version: post.version }]);
      return { liked: adding, count: next };
    } catch (e) {
      if (e instanceof DbError && e.status === 409 && attempt < 3) continue;
      throw e;
    }
  }
  throw new Error("Couldn't update the like. Try again.");
}

/** Posts with working likes; the comment button opens the post's comments. */
export function Feed({ posts, orgs, open = true }: { posts: Post[]; orgs: Map<string, Org>; open?: boolean }) {
  const { uid } = useSession();
  const [liked, setLiked] = useState<Set<string>>(new Set());
  const [counts, setCounts] = useState<Record<string, number>>({});
  const [busy, setBusy] = useState<Set<string>>(new Set());
  const ids = posts.map((p) => p.id).join(",");
  useEffect(() => {
    let alive = true;
    Promise.all(posts.map(async (p) => [p.id, !!(await getDoc(`posts/${p.id}/likes/${uid}`).catch(() => null))] as const))
      .then((rows) => { if (alive) setLiked(new Set(rows.filter((r) => r[1]).map((r) => r[0]))); });
    return () => { alive = false; };
    // eslint-disable-next-line react-hooks/exhaustive-deps
  }, [ids, uid]);
  async function like(p: Post) {
    if (busy.has(p.id)) return;
    const was = liked.has(p.id);
    const before = counts[p.id] ?? p.likes;
    setBusy((s) => new Set(s).add(p.id));
    setLiked((s) => { const n = new Set(s); if (was) n.delete(p.id); else n.add(p.id); return n; });
    setCounts((c) => ({ ...c, [p.id]: Math.max(0, before + (was ? -1 : 1)) }));
    try {
      const result = await toggleLike(p.id, uid);
      setLiked((s) => { const n = new Set(s); if (result.liked) n.add(p.id); else n.delete(p.id); return n; });
      setCounts((c) => ({ ...c, [p.id]: result.count }));
    } catch {
      setLiked((s) => { const n = new Set(s); if (was) n.add(p.id); else n.delete(p.id); return n; });
      setCounts((c) => ({ ...c, [p.id]: before }));
    } finally { setBusy((s) => { const n = new Set(s); n.delete(p.id); return n; }); }
  }
  return (
    <div className="feed">
      {posts.map((p) => <PostCard key={p.id} post={p} org={orgs.get(p.organizationId)} liked={liked.has(p.id)} likes={counts[p.id] ?? p.likes}
        onLike={() => void like(p)} onComments={open ? () => go(`post/${p.id}`) : undefined} />)}
    </div>
  );
}

export function PostCard({ post, org, liked, likes, onLike, onComments }: { post: Post; org?: Org; liked: boolean; likes: number; onLike: () => void; onComments?: () => void }) {
  const name = org?.name || post.organizationName || "Organization";
  return (
    <article className="post card">
      <header>
        <Avatar name={name} url={org?.avatarUrl} color={org?.color} size={40} round />
        <div><strong>{name}</strong><span>{[timeAgo(post.at), label(post.category)].filter(Boolean).join(" · ")}</span></div>
        {post.pinned && <Pill tone="violet">Pinned</Pill>}
      </header>
      {post.body && <p className="post-body">{post.body}</p>}
      {post.images.length > 0 && (
        <div className={`post-photos n${Math.min(post.images.length, 4)}`}>
          {post.images.slice(0, 4).map((u, i) => <a key={u + i} href={u} target="_blank" rel="noreferrer"><img src={u} alt="" loading="lazy" /></a>)}
          {post.images.length > 4 && <span className="more">+{post.images.length - 4}</span>}
        </div>
      )}
      <footer>
        <button className={liked ? "act on" : "act"} onClick={onLike} aria-pressed={liked} aria-label={liked ? "Unlike" : "Like"}>
          <Icon name="heart" size={19} className={liked ? "filled" : ""} /> {likes} {likes === 1 ? "like" : "likes"}
        </button>
        {onComments ? <button className="act" onClick={onComments}><Icon name="comment" size={19} /> {post.comments} comment{post.comments === 1 ? "" : "s"}</button>
          : <span className="act static"><Icon name="comment" size={19} /> {post.comments} comment{post.comments === 1 ? "" : "s"}</span>}
      </footer>
    </article>
  );
}
