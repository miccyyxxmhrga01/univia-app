import { useEffect, useRef, useState, type FormEvent } from "react";
import { useSession } from "../lib/session";
import { addDoc, query, serverTimestamp } from "../lib/db";
import { signedLink, toJpeg, uploadPrivate } from "../lib/files";
import { useLive, go } from "../lib/hooks";
import { clock, dateLabel, text, timeAgo } from "../lib/format";
import { Avatar, Empty, Problem, Skeleton, TopBar } from "../ui/ui";
import { Icon } from "../ui/icons";

const fallbackText = (n: number) => (n === 1 ? "Sent a photo" : `Sent ${n} photos`);

/** Group chats of the organizations this student belongs to, newest message first. */
export function Messages() {
  const { memberships, orgs } = useSession();
  const rooms = memberships.filter((m) => m.status === "approved").map((m) => orgs.get(m.organizationId)).filter((o) => !!o);
  const key = rooms.map((o) => o!.id).join(",");
  const latest = useLive(async () => Promise.all(rooms.map(async (o) => {
    const [last] = await query(`chats/${o!.id}/messages`, { orderBy: "createdAt", desc: true, limit: 1 });
    return { org: o!, last: last?.data ?? null };
  })), [key], 10000);
  const list = (latest.data ?? []).slice().sort((a, b) => (Number(b.last?.createdAt ?? 0) - Number(a.last?.createdAt ?? 0)));
  return (
    <div className="page">
      <TopBar title="Messages" sub="Your organization chats" />
      {rooms.length === 0 ? <Empty icon="chat" title="No chats yet" body="Once an organization approves you, its group chat appears here." action={<button className="secondary" onClick={() => go("orgs")}>Explore organizations</button>} /> :
        latest.error && !latest.data ? <Problem message={latest.error} retry={latest.reload} /> :
        !latest.data ? <Skeleton rows={rooms.length} /> :
        <div className="list card">
          {list.map(({ org, last }) => (
            <button key={org.id} className="row" onClick={() => go(`messages/${org.id}`)}>
              <Avatar name={org.name} url={org.avatarUrl} color={org.color} size={48} round />
              <span className="row-body"><strong>{org.name}</strong>
                <span className="one-line">{last ? `${text(last.senderName) || "Member"}: ${text(last.text)}` : "No messages yet"}</span></span>
              <span className="row-time">{timeAgo(Number(last?.createdAt ?? 0))}</span>
            </button>
          ))}
        </div>}
    </div>
  );
}

/** A chat photo: private photos load through a five-minute signed link; tapping opens it full size. */
function Photo({ source }: { source: string }) {
  const [url, setUrl] = useState<string | null>(null);
  const [failed, setFailed] = useState(false);
  useEffect(() => { let alive = true; signedLink(source).then((u) => { if (alive) { setUrl(u); setFailed(!u); } }); return () => { alive = false; }; }, [source]);
  if (failed) return <span className="photo ph">Photo unavailable</span>;
  if (!url) return <span className="photo ph" aria-label="Loading photo" />;
  return <a className="photo" href={url} target="_blank" rel="noreferrer"><img src={url} alt="Photo" loading="lazy" /></a>;
}

type Msg = { id: string; senderId: string; name: string; role: string; text: string; at: number; photos: string[]; photoOnly: boolean };

export function Chat({ orgId, manager }: { orgId: string; manager?: { name: string; back: () => void } }) {
  const { uid, orgs, profile, memberships } = useSession();
  const org = orgs.get(orgId);
  const membership = memberships.find((m) => m.organizationId === orgId && m.status === "approved");
  // Managers post as the organization (Android ChatActivity: the org name and the ADMIN role).
  const canSend = !!manager || !!membership;
  const [draft, setDraft] = useState("");
  const [picked, setPicked] = useState<{ file: File; preview: string }[]>([]);
  const [sending, setSending] = useState("");
  const [failed, setFailed] = useState("");
  const end = useRef<HTMLDivElement>(null);
  const messages = useLive(async () => (await query(`chats/${orgId}/messages`, { orderBy: "createdAt", desc: true, limit: 80 })).reverse().map((d): Msg => ({
    id: d.id, senderId: text(d.data.senderId), name: text(d.data.senderName) || "Member", role: text(d.data.senderRole), text: text(d.data.text),
    at: Number(d.data.createdAt ?? 0) || 0, photos: Array.isArray(d.data.imageRefs) ? d.data.imageRefs.filter((r: unknown) => typeof r === "string") : [],
    photoOnly: d.data.photoOnly === true,
  })), [orgId], 3000);
  const lastId = messages.data?.at(-1)?.id;
  useEffect(() => { end.current?.scrollIntoView({ block: "end" }); }, [lastId]);
  useEffect(() => () => picked.forEach((p) => URL.revokeObjectURL(p.preview)), [picked]);

  function choose(list: FileList | null) {
    if (!list) return;
    const room = 6 - picked.length;
    const next = [...list].filter((f) => f.type.startsWith("image/")).slice(0, room).map((file) => ({ file, preview: URL.createObjectURL(file) }));
    if (list.length > room) setFailed("You can send up to 6 photos at a time.");
    setPicked((p) => [...p, ...next]);
  }
  async function send(e: FormEvent) {
    e.preventDefault();
    const caption = draft.trim();
    if ((!caption && picked.length === 0) || sending || !canSend) return;
    setFailed("");
    const senderName = manager ? manager.name : text(profile?.fullName) || "Student";
    try {
      const refs: string[] = [];
      for (const [i, p] of picked.entries()) {
        setSending(`Sending photo ${i + 1} of ${picked.length}…`);
        refs.push(await uploadPrivate(await toJpeg(p.file), { purpose: "chat_photo", room: orgId, extension: "jpg" }));
      }
      setSending("Sending…");
      const body = caption || fallbackText(refs.length);
      const data: Record<string, unknown> = {
        senderId: uid, senderName, senderRole: manager ? "ADMIN" : membership?.role === "officer" ? membership.position : "",
        senderPhotoUrl: manager ? "" : text(profile?.profileImageUrl), text: body, createdAt: serverTimestamp(),
      };
      if (refs.length) { data.imageRefs = refs; if (!caption) data.photoOnly = true; }
      const id = await addDoc(`chats/${orgId}/messages`, data);
      setDraft(""); setPicked([]);
      void messages.reload();
      // As in the Android app, a member's message notifies the organization's managers.
      if (!manager) void addDoc("notifications", {
        organizationId: orgId, organizationName: org?.name ?? "", title: "New Group Chat Message",
        message: `${senderName}: ${body.length > 70 ? body.slice(0, 70) + "..." : body}`, type: "chat", recipientRole: "admin",
        read: false, createdAt: serverTimestamp(), referenceId: id, studentId: uid,
      }).catch(() => {});
    } catch (err) {
      setFailed(err instanceof Error ? `Message not sent. ${err.message}` : "Message not sent.");
    } finally { setSending(""); }
  }

  let lastDay = "";
  return (
    <div className="chat">
      <TopBar title={org?.name ?? manager?.name ?? "Group chat"} sub={manager ? "Group chat · posting as the organization" : "Group chat"} back={manager ? manager.back : () => go("messages")}
        right={org ? <Avatar name={org.name} url={org.avatarUrl} color={org.color} size={38} round /> : undefined} />
      <div className="chat-scroll">
        {messages.error && !messages.data ? <Problem message={messages.error} retry={messages.reload} /> :
          !messages.data ? <Skeleton rows={4} /> :
          messages.data.length === 0 ? <Empty icon="chat" title="Say hello" body="Messages here are shared with everyone in the organization." /> :
          messages.data.map((m, i) => {
            const mine = m.senderId === uid;
            const prev = messages.data![i - 1];
            const day = dateLabel(m.at);
            const showDay = day && day !== lastDay;
            if (day) lastDay = day;
            const grouped = prev && prev.senderId === m.senderId && m.at - prev.at < 5 * 60_000 && !showDay;
            return (
              <div key={m.id}>
                {showDay && <div className="day">{day}</div>}
                <div className={`msg ${mine ? "mine" : ""} ${grouped ? "grouped" : ""}`}>
                  {!mine && !grouped && <span className="who">{m.name}{m.role && <em>{m.role}</em>}</span>}
                  <div className="bubble">
                    {m.photos.length > 0 && <div className={`photos n${Math.min(m.photos.length, 4)}`}>{m.photos.slice(0, 4).map((r) => <Photo key={r} source={r} />)}</div>}
                    {!m.photoOnly && m.text && <span>{m.text}</span>}
                    <time>{clock(m.at)}</time>
                  </div>
                </div>
              </div>
            );
          })}
        <div ref={end} />
      </div>
      {canSend ? (
        <form className="composer" onSubmit={send}>
          {failed && <p className="form-error" role="alert">{failed}</p>}
          {picked.length > 0 && (
            <div className="picked">
              {picked.map((p, i) => (
                <span key={p.preview} className="picked-item"><img src={p.preview} alt="" />
                  <button type="button" aria-label="Remove photo" onClick={() => setPicked((all) => all.filter((_, j) => j !== i))}><Icon name="close" size={14} stroke={2.6} /></button></span>
              ))}
            </div>
          )}
          <label className="attach" aria-label="Add photos">
            <Icon name="photo" size={22} />
            <input type="file" accept="image/*" multiple onChange={(e) => { choose(e.target.files); e.target.value = ""; }} />
          </label>
          <textarea rows={1} value={draft} placeholder={picked.length ? "Add a caption" : "Message"} aria-label="Message" maxLength={2000}
            onChange={(e) => setDraft(e.target.value)}
            onKeyDown={(e) => { if (e.key === "Enter" && !e.shiftKey && !e.nativeEvent.isComposing) { e.preventDefault(); void send(e); } }} />
          <button className="send" type="submit" disabled={(!draft.trim() && picked.length === 0) || !!sending} aria-label="Send"><Icon name="send" size={20} /></button>
          {sending && <p className="fine sending">{sending}</p>}
        </form>
      ) : <p className="fine center">Only approved members can send messages here.</p>}
    </div>
  );
}
