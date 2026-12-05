import type { ReactNode } from "react";
import { colorFor, initials } from "../lib/format";
import { Icon } from "./icons";

export function Avatar({ name, url, size = 44, color, round = false }: { name: string; url?: string; size?: number; color?: string; round?: boolean }) {
  const style = { width: size, height: size, borderRadius: round ? "50%" : size * 0.3, fontSize: Math.round(size * 0.36) };
  if (url) return <img className="avatar" src={url} alt="" style={style} loading="lazy" />;
  return <span className="avatar mono" style={{ ...style, background: color || colorFor(name) }} aria-hidden="true">{initials(name)}</span>;
}

export type Tone = "ok" | "warn" | "bad" | "violet" | "muted";
export const Pill = ({ tone, children }: { tone: Tone; children: ReactNode }) => <span className={`pill ${tone}`}>{children}</span>;

/** Membership and request status in words; colour only supports the label. */
export function statusPill(status: string) {
  const s = status.toLowerCase();
  if (s === "approved" || s === "active") return <Pill tone="ok">Approved</Pill>;
  if (s === "rejected" || s === "denied" || s === "declined") return <Pill tone="bad">Not approved</Pill>;
  if (s === "revision" || s === "changes_requested") return <Pill tone="warn">Changes requested</Pill>;
  return <Pill tone="warn">Under review</Pill>;
}

export function TopBar({ title, sub, back, right }: { title: string; sub?: string; back?: () => void; right?: ReactNode }) {
  return (
    <header className="topbar">
      {back && <button className="icon-btn" onClick={back} aria-label="Back"><Icon name="back" /></button>}
      <div className="topbar-title"><h1>{title}</h1>{sub && <p>{sub}</p>}</div>
      {right}
    </header>
  );
}

export const Section = ({ title, action, children }: { title: string; action?: ReactNode; children: ReactNode }) => (
  <section className="section">
    <div className="section-head"><h2>{title}</h2>{action}</div>
    {children}
  </section>
);

export function Empty({ icon, title, body, action }: { icon: string; title: string; body?: string; action?: ReactNode }) {
  return (
    <div className="empty">
      <span className="empty-icon"><Icon name={icon} size={26} /></span>
      <h3>{title}</h3>{body && <p>{body}</p>}{action}
    </div>
  );
}

export function Skeleton({ rows = 3 }: { rows?: number }) {
  return <div className="skeleton" aria-label="Loading">{Array.from({ length: rows }, (_, i) => <div key={i} className="sk-row"><span className="sk-dot" /><span className="sk-lines"><i /><i /></span></div>)}</div>;
}

export const Problem = ({ message, retry }: { message: string; retry?: () => void }) => (
  <div className="problem" role="alert"><p>{message}</p>{retry && <button className="link" onClick={retry}>Try again</button>}</div>
);
