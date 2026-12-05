import { useSession } from "../lib/session";
import { go } from "../lib/hooks";
import { text } from "../lib/format";
import { Avatar, Section, TopBar } from "../ui/ui";
import { Icon } from "../ui/icons";

export function Profile() {
  const { profile, user, memberships, orgs, signOut, access } = useSession();
  const name = text(profile?.fullName) || "Student";
  const facts: [string, string][] = ([
    ["Student ID", text(profile?.studentId)], ["Email", text(profile?.email) || user?.email || ""],
    ["Course", text(profile?.course)], ["Year", text(profile?.yearLevel)],
  ] as [string, string][]).filter((f) => !!f[1]);
  const joined = memberships.filter((m) => m.status === "approved");
  const manages = (access?.organizations.length ?? 0) > 0 || (access?.officerOrganizations.length ?? 0) > 0 || access?.coordinator;
  return (
    <div className="page">
      <TopBar title="Profile" />
      <div className="identity card">
        <Avatar name={name} url={text(profile?.profileImageUrl) || text(profile?.avatarUrl)} size={72} round />
        <div><h2>{name}</h2><p className="muted">Student</p></div>
      </div>
      {facts.length > 0 && <dl className="kv card">{facts.map(([k, v]) => <div key={k}><dt>{k}</dt><dd>{v}</dd></div>)}</dl>}
      <Section title="My organizations">
        {joined.length === 0 ? <p className="muted">You haven't joined an organization yet.</p> :
          <div className="list card">
            {joined.map((m) => { const o = orgs.get(m.organizationId); return (
              <button key={m.id} className="row" onClick={() => go(`orgs/${m.organizationId}`)}>
                <Avatar name={o?.name || m.organizationName} url={o?.avatarUrl} color={o?.color} size={42} round />
                <span className="row-body"><strong>{o?.name || m.organizationName}</strong><span>{m.role === "officer" && m.position ? m.position : "Member"}</span></span>
                <Icon name="chevron" size={18} className="chev" />
              </button>); })}
          </div>}
      </Section>
      {manages && <div className="list card"><button className="row" onClick={() => go("documents")}><span className="note-icon"><Icon name="apps" size={18} /></span><span className="row-body"><strong>Documents to sign or review</strong><span>Signature and review requests for you</span></span><Icon name="chevron" size={18} className="chev" /></button></div>}
      <div className="stack">
        <a className="secondary" href="/">Get the Android app</a>
        <button className="danger" onClick={() => { if (confirm("Sign out of Univia?")) void signOut(); }}><Icon name="logout" size={19} /> Sign out</button>
      </div>
    </div>
  );
}
