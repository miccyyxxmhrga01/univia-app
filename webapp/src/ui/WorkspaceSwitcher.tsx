import { useContext, useEffect, useRef, useState, type CSSProperties } from "react";
import { createPortal } from "react-dom";
import { go } from "../lib/hooks";
import { initials, text } from "../lib/format";
import { isCurrentRole, type WorkspaceKind, type WorkspaceRole } from "../lib/roles";
import { SessionContext } from "../lib/session";
import { AndroidIcon as I } from "./androidIcons";
import "../workspaceSwitcher.css";

let switchToastTimer = 0;
function notifySwitch(message: string) {
  let el = document.getElementById("sh-toast");
  if (!el) {
    el = document.createElement("div");
    el.id = "sh-toast";
    el.className = "sh-toast";
    el.setAttribute("role", "status");
    document.body.appendChild(el);
  }
  el.textContent = message;
  el.classList.add("on");
  window.clearTimeout(switchToastTimer);
  switchToastTimer = window.setTimeout(() => {
    el?.classList.remove("on");
  }, 2200);
}

function splitRoleLabel(label: string): [string, string] | null {
  const idx = label.indexOf("·");
  if (idx <= 0) return null;
  const left = label.slice(0, idx).trim();
  const right = label.slice(idx + 1).trim();
  return left && right ? [left, right] : null;
}

function WorkspaceGlyph({ workspace }: { workspace: WorkspaceKind }) {
  if (workspace === "president") return <I.building />;
  if (workspace === "officer") return <I.idCard />;
  if (workspace === "coordinator") return <I.shieldLine />;
  return <I.home />;
}

function ChevronsUpDown({ className }: { className?: string }) {
  return (
    <svg className={className} viewBox="0 0 24 24" fill="none" stroke="currentColor" strokeWidth="2.1" strokeLinecap="round" strokeLinejoin="round" aria-hidden="true">
      <path d="m7 15 5 5 5-5" />
      <path d="m7 9 5-5 5 5" />
    </svg>
  );
}

function WorkspaceTile({ role }: { role: WorkspaceRole }) {
  const [broken, setBroken] = useState(false);
  if (role.avatarUrl && !broken) {
    return (
      <span className="ws-item-tile photo" aria-hidden="true">
        <img src={role.avatarUrl} alt="" onError={() => setBroken(true)} />
      </span>
    );
  }
  return (
    <span className={`ws-item-tile gem-tile ${role.workspace}`} aria-hidden="true">
      <WorkspaceGlyph workspace={role.workspace} />
    </span>
  );
}

function ChipLead({ active, current }: { active?: WorkspaceRole; current: WorkspaceKind }) {
  const [broken, setBroken] = useState(false);
  if (active?.avatarUrl && !broken) {
    return <img className="ws-chip-avatar" src={active.avatarUrl} alt="" onError={() => setBroken(true)} />;
  }
  return (
    <span className="ws-chip-gem" aria-hidden="true">
      <WorkspaceGlyph workspace={current} />
    </span>
  );
}

export type SwitcherAccount = { name?: string; email?: string; photoUrl?: string };
type PopoverAnchor = { left: number; top: number };

export function WorkspaceRoleChip({
  label,
  roles,
  current,
  orgId = "",
  plainClassName = "off-brand-sub",
  account,
}: {
  label: string;
  roles: WorkspaceRole[];
  current: WorkspaceKind;
  orgId?: string;
  plainClassName?: string;
  account?: SwitcherAccount;
}) {
  const [open, setOpen] = useState(false);
  const [anchor, setAnchor] = useState<PopoverAnchor | undefined>(undefined);
  const chipRef = useRef<HTMLButtonElement>(null);

  if (roles.length <= 1) return <span className={plainClassName}>{label}</span>;

  const active = roles.find((r) => isCurrentRole(r, current, orgId));
  const parts = splitRoleLabel(label);

  const toggleOpen = () => {
    setOpen((prev) => {
      const next = !prev;
      if (next && chipRef.current) {
        const r = chipRef.current.getBoundingClientRect();
        const maxLeft = Math.max(16, window.innerWidth - 360 - 16);
        setAnchor({
          left: Math.min(Math.max(16, Math.round(r.left)), maxLeft),
          top: Math.max(16, Math.round(r.bottom + 8)),
        });
      }
      return next;
    });
  };

  return (
    <>
      <button
        ref={chipRef}
        type="button"
        className={`sh-chip ws-chip ws-tone-${current}${open ? " open" : ""}`}
        aria-haspopup="menu"
        aria-expanded={open}
        aria-label={`Workspace role: ${label}. Switch workspace role`}
        onClick={toggleOpen}
      >
        <ChipLead active={active} current={current} />
        <span className="ws-chip-text">
          {parts ? (
            <>
              <span className="ws-chip-role">{parts[0]}</span>
              <span className="ws-chip-div" aria-hidden="true" />
              <strong className="ws-chip-org">{parts[1]}</strong>
            </>
          ) : (
            <strong className="ws-chip-org">{label}</strong>
          )}
        </span>
        <span className="ws-chip-cap" aria-hidden="true">
          <ChevronsUpDown className="ws-chip-caret" />
        </span>
      </button>
      {open && (
        <WorkspaceSwitcherPanel
          roles={roles}
          current={current}
          orgId={orgId}
          anchor={anchor}
          account={account}
          onClose={() => setOpen(false)}
        />
      )}
    </>
  );
}

export function WorkspaceSwitcherPanel({
  roles,
  current,
  orgId = "",
  anchor,
  account,
  onClose,
}: {
  roles: WorkspaceRole[];
  current: WorkspaceKind;
  orgId?: string;
  anchor?: PopoverAnchor;
  account?: SwitcherAccount;
  onClose: () => void;
}) {
  const session = useContext(SessionContext);
  const [photoBroken, setPhotoBroken] = useState(false);

  const accountName = account?.name
    ?? (text(session?.profile?.fullName) || text(session?.user?.user_metadata?.full_name));
  const accountEmail = account?.email ?? (text(session?.profile?.email) || session?.user?.email || "");
  const accountPhoto = account?.photoUrl ?? text(session?.profile?.profileImageUrl);
  const accountPrimary = accountName || accountEmail;

  useEffect(() => {
    const prevOverflow = document.body.style.overflow;
    document.body.style.overflow = "hidden";
    const onKey = (e: KeyboardEvent) => {
      if (e.key === "Escape") onClose();
    };
    window.addEventListener("keydown", onKey);
    return () => {
      document.body.style.overflow = prevOverflow;
      window.removeEventListener("keydown", onKey);
    };
  }, [onClose]);

  const orgRoles = roles.filter((r) => r.workspace === "president" || r.workspace === "officer");
  const campusRoles = roles.filter((r) => r.workspace === "student" || r.workspace === "coordinator");
  const grouped = orgRoles.length > 0 && campusRoles.length > 0;

  let rowIdx = 0;
  const renderRows = (items: WorkspaceRole[]) => (
    <div className="ws-list">
      {items.map((r) => {
        const on = isCurrentRole(r, current, orgId);
        const idx = rowIdx++;
        return (
          <button
            key={r.key}
            type="button"
            role="menuitemradio"
            aria-checked={on}
            className={on ? "ws-item on" : "ws-item"}
            style={{ "--ws-i": idx } as CSSProperties}
            onClick={() => {
              onClose();
              if (!on) {
                notifySwitch(`Switched to ${r.label}`);
                go(r.path);
              }
            }}
          >
            <WorkspaceTile role={r} />
            <span className="ws-item-copy">
              <strong>{r.title}</strong>
              <small>{r.subtitle}</small>
            </span>
            {on ? (
              <span className="ws-active-pill"><I.coCheck />Active</span>
            ) : (
              <I.chevron className="ws-item-chev" />
            )}
          </button>
        );
      })}
    </div>
  );

  const menuStyle = anchor
    ? ({ "--ws-pop-left": `${anchor.left}px`, "--ws-pop-top": `${anchor.top}px` } as CSSProperties)
    : undefined;

  return createPortal(
    <div className="sh-role-scrim" role="presentation" onClick={onClose}>
      <div
        className="sh-role-menu"
        role="menu"
        aria-label="Switch workspace role"
        style={menuStyle}
        onClick={(e) => e.stopPropagation()}
      >
        <span className="ws-handle" aria-hidden="true" />
        <div className="ws-menu-head">
          <div style={{ minWidth: 0 }}>
            <div className="ws-menu-title-row">
              <h2>Switch workspace</h2>
              <span className="ws-count-pill">
                {roles.length > 1 ? `${roles.length} available` : "Active"}
              </span>
            </div>
            {accountPrimary ? (
              <div className="ws-account-strip">
                <span className="ws-account-avatar" aria-hidden="true">
                  {accountPhoto && !photoBroken
                    ? <img src={accountPhoto} alt="" onError={() => setPhotoBroken(true)} />
                    : initials(accountPrimary)}
                </span>
                <span className="ws-account-meta">
                  {accountName && accountEmail ? `${accountName} · ${accountEmail}` : accountPrimary}
                </span>
              </div>
            ) : (
              <p className="ws-account-meta" style={{ marginTop: 4 }}>
                {roles.length > 1 ? "Choose a campus or organization view" : "Your active workspace"}
              </p>
            )}
          </div>
          <button type="button" className="ws-close-btn" aria-label="Close workspace switcher" onClick={onClose}>
            <I.close />
          </button>
        </div>
        {roles.length <= 1 ? (
          <p className="ws-empty">
            This account has no other workspace. President and officer workspaces appear here once they&apos;re assigned.
          </p>
        ) : grouped ? (
          <>
            <div className="ws-group">
              <p className="ws-group-label">Organizations</p>
              {renderRows(orgRoles)}
            </div>
            <div className="ws-group">
              <p className="ws-group-label">Personal &amp; campus</p>
              {renderRows(campusRoles)}
            </div>
          </>
        ) : (
          renderRows(roles)
        )}
      </div>
    </div>,
    document.body,
  );
}
