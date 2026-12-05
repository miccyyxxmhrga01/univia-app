import { createContext, useCallback, useContext, useEffect, useState, type ReactNode } from "react";
import type { User } from "@supabase/supabase-js";
import { supabase } from "./supabase";
import { accountAccess, getDoc, query, type Access, type Doc } from "./db";
import { text } from "./format";
import { clearDocumentLibraries } from "./documentLibrary";
import { clearLiveCache } from "./hooks";

const signOutHandlers = new Set<() => void>();
export function registerSignOutClear(fn: () => void) {
  signOutHandlers.add(fn);
}

export type Org = { id: string; name: string; code: string; category: string; description: string; avatarUrl: string; color: string;
  memberCount: number; adviser: string; recruitmentOpen: boolean; recruitmentInfo: string; data: Record<string, any> };
export type Membership = { id: string; path: string; organizationId: string; organizationName: string; status: string; role: string;
  position: string; at: number; reason: string; data: Record<string, any> };

export const latestMembership = (memberships: Membership[], id: string) =>
  memberships.filter(m => m.organizationId === id).sort((a, b) => b.at - a.at)[0];

export function toOrg(d: Doc): Org {
  const v = d.data;
  return {
    id: d.id, name: text(v.orgName), code: text(v.shortCode), category: text(v.organizationCategory) || text(v.category),
    description: text(v.description) || text(v.organizationDescription), avatarUrl: text(v.avatarUrl), color: text(v.colorStart),
    memberCount: Number(v.memberCount ?? 0) || 0, adviser: text(v.adviserName), recruitmentOpen: v.recruitmentOpen !== false && text(v.recruitmentStatus) !== "closed",
    recruitmentInfo: text(v.recruitmentInfo), data: v,
  };
}
export function toMembership(d: Doc): Membership {
  const v = d.data;
  return {
    id: d.id, path: d.path, organizationId: text(v.organizationId), organizationName: text(v.organizationName) || text(v.orgName),
    status: text(v.status).toLowerCase() || "pending", role: text(v.role), position: text(v.position),
    at: Number(v.appliedAt ?? v.createdAt ?? v.dateApplied ?? 0) || 0, reason: text(v.rejectionReason), data: v,
  };
}

/** A password-reset link lands here with its session in the hash (#access_token=…&type=recovery). */
const landing = new URLSearchParams(window.location.hash.replace(/^#/, ""));
const recoveryLink = landing.get("type") === "recovery" && landing.get("access_token")
  ? { access_token: landing.get("access_token") ?? "", refresh_token: landing.get("refresh_token") ?? "" } : null;
const linkError = landing.get("error_description") ?? "";
if (recoveryLink || linkError) history.replaceState(null, "", window.location.pathname + "#/home");

type Session = {
  user: User | null; uid: string; ready: boolean; access: Access | null; accessError: string | null;
  profile: Record<string, any> | null; memberships: Membership[]; orgs: Map<string, Org>;
  recovery: boolean; linkProblem: string; endRecovery: () => void;
  refresh: () => Promise<Access | null>; signOut: () => Promise<void>;
};
const Ctx = createContext<Session | null>(null);
/** Exposed for local screen previews that supply a stand-in session. */
export const SessionContext = Ctx;
export const useSession = () => { const s = useContext(Ctx); if (!s) throw new Error("No session"); return s; };

/** Account state shared by every screen: the signed-in user, their server access, profile, memberships and the org list. */
export function SessionProvider({ children }: { children: ReactNode }) {
  const [user, setUser] = useState<User | null>(null);
  const [ready, setReady] = useState(false);
  const [access, setAccess] = useState<Access | null>(null);
  const [accessError, setAccessError] = useState<string | null>(null);
  const [profile, setProfile] = useState<Record<string, any> | null>(null);
  const [memberships, setMemberships] = useState<Membership[]>([]);
  const [orgs, setOrgs] = useState<Map<string, Org>>(new Map());
  const [recovery, setRecovery] = useState(false);
  const [linkProblem, setLinkProblem] = useState(linkError ? "That link has expired or was already used. Request a new one." : "");
  // Records are keyed by the Univia uid: a migrated account keeps its original id in app_metadata.
  const uid = user ? text(user.app_metadata?.univia_uid) || user.id : "";

  const refresh = useCallback(async () => {
    if (!uid) return null;
    try {
      const [a, p, m, o] = await Promise.all([
        accountAccess(), getDoc(`users/${uid}`), query("memberships", { where: { studentId: uid } }), query("organizations"),
      ]);
      setAccess(a); setAccessError(null); setProfile(p?.data ?? null);
      setMemberships(m.map(toMembership));
      setOrgs(new Map(o.map(toOrg).filter((x) => x.name).map((x) => [x.id, x])));
      return a;
    } catch (e) {
      setAccessError(e instanceof Error ? e.message : "Unable to load your account.");
      return null;
    }
  }, [uid]);

  useEffect(() => {
    const start = async () => {
      if (recoveryLink) {
        const { error } = await supabase.auth.setSession(recoveryLink);
        if (error) setLinkProblem("That reset link has expired or was already used. Request a new one.");
        else setRecovery(true);
      }
      const { data } = await supabase.auth.getSession();
      setUser(data.session?.user ?? null); setReady(true);
    };
    void start();
    const { data } = supabase.auth.onAuthStateChange((event, session) => {
      if (event === "SIGNED_OUT") {
        clearDocumentLibraries();
        clearLiveCache();
        signOutHandlers.forEach((fn) => fn());
      }
      setUser(session?.user ?? null);
    });
    return () => data.subscription.unsubscribe();
  }, []);
  useEffect(() => {
    setAccess(null); setAccessError(null); setProfile(null); setMemberships([]);
    if (uid) void refresh();
  }, [uid, refresh]);

  const signOut = async () => { setRecovery(false); await supabase.auth.signOut(); window.location.hash = "#/home"; };
  return (
    <Ctx.Provider value={{ user, uid, ready, access, accessError, profile, memberships, orgs, recovery, linkProblem,
      endRecovery: () => setRecovery(false), refresh, signOut }}>{children}</Ctx.Provider>
  );
}
