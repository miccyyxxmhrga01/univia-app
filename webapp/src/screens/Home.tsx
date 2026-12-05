import { useState } from "react";
import { useSession } from "../lib/session";
import { query } from "../lib/db";
import { useLive, go } from "../lib/hooks";
import { greeting, text } from "../lib/format";
import { Avatar, Empty, Problem, Section, Skeleton } from "../ui/ui";
import { Feed, toPost } from "./Posts";

export function Home() {
  const { profile, memberships, orgs } = useSession();
  const first = text(profile?.firstName) || text(profile?.fullName).split(/\s+/)[0] || "there";
  const joined = memberships.filter((m) => m.status === "approved").map((m) => ({ m, org: orgs.get(m.organizationId) })).filter((x) => x.org);
  const posts = useLive(() => query("posts", { orderBy: "createdAt", desc: true, limit: 20 }), [], 30000);
  const today = new Date().toLocaleDateString(undefined, { weekday: "long", month: "long", day: "numeric" });
  const [welcome, setWelcome] = useState(() => sessionStorage.getItem("univia-welcome") === "1");

  return (
    <div className="page">
      {welcome ? (
        <div className="hello card welcome">
          <h2>Welcome to Univia, {first}!</h2>
          <p>Your account is ready. Explore organizations and apply to the ones you like.</p>
          <button className="primary" onClick={() => { sessionStorage.removeItem("univia-welcome"); setWelcome(false); go("orgs"); }}>Explore organizations</button>
        </div>
      ) : (
        <div className="hello card">
          <p className="eyebrow-date">{today}</p>
          <h2>{greeting()}, {first}</h2>
          <p>{joined.length ? `You're in ${joined.length} organization${joined.length === 1 ? "" : "s"}.` : "Join an organization to see its chats and updates."}</p>
        </div>
      )}

      <Section title="My organizations" action={<button className="link" onClick={() => go("orgs")}>Explore</button>}>
        {joined.length === 0 ? (
          <Empty icon="orgs" title="No organizations yet" body="Find one that fits you and apply to join." action={<button className="secondary" onClick={() => go("orgs")}>Explore organizations</button>} />
        ) : (
          <div className="strip">
            {joined.map(({ m, org }) => (
              <button key={m.id} className="strip-item" onClick={() => go(`orgs/${org!.id}`)}>
                <Avatar name={org!.name} url={org!.avatarUrl} color={org!.color} size={56} round />
                <span>{org!.code || org!.name}</span>
              </button>
            ))}
          </div>
        )}
      </Section>

      <Section title="Campus updates">
        {posts.error && !posts.data ? <Problem message={posts.error} retry={posts.reload} /> :
          !posts.data ? <Skeleton rows={2} /> :
          posts.data.length === 0 ? <Empty icon="chat" title="No updates yet" body="Posts from campus organizations will show up here." /> :
          <Feed posts={posts.data.map(toPost).filter((p) => p.visible(memberships))} orgs={orgs} />}
      </Section>
    </div>
  );
}
