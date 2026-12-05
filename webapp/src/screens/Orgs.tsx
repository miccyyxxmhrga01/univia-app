import { useMemo, useState } from "react";
import { useSession, type Org } from "../lib/session";
import { query } from "../lib/db";
import { useLive, go } from "../lib/hooks";
import { Avatar, Empty, Pill, Problem, Section, Skeleton, TopBar, statusPill } from "../ui/ui";
import { Icon } from "../ui/icons";
import { Feed, toPost } from "./Posts";

export function Orgs() {
  const { orgs, memberships, accessError, refresh } = useSession();
  const [search, setSearch] = useState("");
  const list = useMemo(() => {
    const q = search.trim().toLowerCase();
    return [...orgs.values()].filter((o) => !q || [o.name, o.code, o.category].some((f) => f.toLowerCase().includes(q)))
      .sort((a, b) => a.name.localeCompare(b.name));
  }, [orgs, search]);
  const status = (o: Org) => memberships.find((m) => m.organizationId === o.id)?.status;
  return (
    <div className="page">
      <TopBar title="Organizations" sub="Find and join campus organizations" />
      <label className="search">
        <Icon name="search" size={20} />
        <input type="search" placeholder="Search organizations" value={search} onChange={(e) => setSearch(e.target.value)} aria-label="Search organizations" />
      </label>
      {accessError && orgs.size === 0 ? <Problem message={accessError} retry={() => void refresh()} /> :
        orgs.size === 0 ? <Skeleton rows={5} /> :
        list.length === 0 ? <Empty icon="search" title="No matches" body="Try another name or short code." /> :
        <div className="list card">
          {list.map((o) => (
            <button key={o.id} className="row" onClick={() => go(`orgs/${o.id}`)}>
              <Avatar name={o.name} url={o.avatarUrl} color={o.color} size={46} round />
              <span className="row-body"><strong>{o.name}</strong><span>{[o.code, o.category, o.memberCount ? `${o.memberCount} member${o.memberCount === 1 ? "" : "s"}` : ""].filter(Boolean).join(" · ")}</span></span>
              {status(o) === "approved" ? <Pill tone="ok">Member</Pill> : status(o) ? statusPill(status(o)!) : <Icon name="chevron" size={18} className="chev" />}
            </button>
          ))}
        </div>}
    </div>
  );
}

export function OrgDetail({ id }: { id: string }) {
  const { orgs, memberships } = useSession();
  const org = orgs.get(id);
  const membership = memberships.find((m) => m.organizationId === id);
  const posts = useLive(() => query("posts", { where: { organizationId: id }, orderBy: "createdAt", desc: true, limit: 10 }), [id]);
  if (!org) return <div className="page"><TopBar title="Organization" back={() => go("orgs")} /><Skeleton rows={3} /></div>;
  const member = membership?.status === "approved";
  const canApply = !membership || ["rejected", "denied", "declined", "cancelled", "left", "removed"].includes(membership.status);
  return (
    <div className="page">
      <TopBar title={org.code || "Organization"} back={() => go("orgs")} />
      <div className="org-hero card">
        <Avatar name={org.name} url={org.avatarUrl} color={org.color} size={76} round />
        <h2>{org.name}</h2>
        <p className="muted">{[org.category, org.memberCount ? `${org.memberCount} members` : ""].filter(Boolean).join(" · ")}</p>
        {org.description && <p className="org-about">{org.description}</p>}
        <dl className="facts">
          {org.adviser && <><dt>Adviser</dt><dd>{org.adviser}</dd></>}
          <dt>Recruitment</dt><dd>{org.recruitmentOpen ? "Open" : "Closed"}{org.recruitmentInfo ? ` · ${org.recruitmentInfo}` : ""}</dd>
        </dl>
        {member ? <button className="primary" onClick={() => go(`messages/${org.id}`)}><Icon name="chat" size={19} /> Open group chat</button> :
          membership && !canApply ? <div className="state-note">{statusPill(membership.status)}<span>Your application is with the organization.</span></div> :
          <>
            {membership && <div className="state-note">{statusPill(membership.status)}<span>{membership.reason || "Your last application wasn't approved. You can apply again."}</span></div>}
            {org.recruitmentOpen ? <button className="primary" onClick={() => go(`orgs/${org.id}/apply`)}>{membership ? "Apply again" : "Apply to join"}</button>
              : <div className="state-note"><Pill tone="muted">Recruitment closed</Pill><span>This organization isn't accepting new members right now.</span></div>}
          </>}
      </div>
      <Section title="Recent posts">
        {posts.error && !posts.data ? <Problem message={posts.error} retry={posts.reload} /> : !posts.data ? <Skeleton rows={2} /> :
          posts.data.length === 0 ? <Empty icon="chat" title="No posts yet" /> :
          <Feed posts={posts.data.map(toPost).filter((p) => p.visible(memberships))} orgs={orgs} />}
      </Section>
    </div>
  );
}
