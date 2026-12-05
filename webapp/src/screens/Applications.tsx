import { useState } from "react";
import { useSession } from "../lib/session";
import { query } from "../lib/db";
import { useLive } from "../lib/hooks";
import { dateLabel, text } from "../lib/format";
import { Avatar, Empty, Problem, Skeleton, TopBar, statusPill } from "../ui/ui";

type Row = { id: string; title: string; kind: string; status: string; at: number; reason: string; orgId: string };
const FILTERS = ["All", "Pending", "Approved", "Denied"] as const;
const bucket = (s: string) => (s === "approved" || s === "active" ? "Approved" : ["rejected", "denied", "declined"].includes(s) ? "Denied" : "Pending");

/** Membership applications and new-organization requests, like the Android Applications tab. */
export function Applications() {
  const { uid, memberships, orgs } = useSession();
  const [filter, setFilter] = useState<(typeof FILTERS)[number]>("All");
  const requests = useLive(() => query("adminApplications", { where: { uid } }), [uid]);
  const rows: Row[] = [
    ...memberships.map((m) => ({ id: m.id, title: orgs.get(m.organizationId)?.name || m.organizationName || "Organization", kind: "Membership",
      status: m.status, at: m.at, reason: m.reason, orgId: m.organizationId })),
    ...(requests.data ?? []).map((d) => ({ id: d.id, title: text(d.data.organizationName) || "New organization", kind: "New organization request",
      status: text(d.data.status).toLowerCase() || "pending", at: Number(d.data.createdAt ?? 0) || 0, reason: text(d.data.rejectionReason), orgId: "" })),
  ].sort((a, b) => b.at - a.at);
  const count = (f: string) => (f === "All" ? rows.length : rows.filter((r) => bucket(r.status) === f).length);
  const shown = rows.filter((r) => filter === "All" || bucket(r.status) === filter);
  return (
    <div className="page">
      <TopBar title="Applications" sub="Your memberships and requests" />
      <div className="chips" role="tablist">
        {FILTERS.map((f) => (
          <button key={f} role="tab" aria-selected={filter === f} className={filter === f ? "chip on" : "chip"} onClick={() => setFilter(f)}>
            {f}<span className="count">{count(f)}</span>
          </button>
        ))}
      </div>
      {requests.error && !requests.data ? <Problem message={requests.error} retry={requests.reload} /> :
        !requests.data ? <Skeleton rows={3} /> :
        shown.length === 0 ? <Empty icon="apps" title={filter === "All" ? "No applications yet" : `No ${filter.toLowerCase()} applications`} body="Applications you send to organizations appear here." /> :
        <div className="list card">
          {shown.map((r) => (
            <div key={r.kind + r.id} className="row static">
              <Avatar name={r.title} url={orgs.get(r.orgId)?.avatarUrl} color={orgs.get(r.orgId)?.color} size={44} round />
              <span className="row-body"><strong>{r.title}</strong><span>{[r.kind, dateLabel(r.at)].filter(Boolean).join(" · ")}</span>
                {r.reason && bucket(r.status) === "Denied" && <span className="reason">{r.reason}</span>}</span>
              {statusPill(r.status)}
            </div>
          ))}
        </div>}
    </div>
  );
}
