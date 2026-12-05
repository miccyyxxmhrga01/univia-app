import type { Access } from "./db";
import type { Membership, Org } from "./session";
import { text } from "./format";

/** OrganizationWorkspaceData.normalizedTerm: collapses dashes and spaces for academic-year comparison. */
export const normalizedTerm = (value: string) => value.trim().replace(/[–—]/g, "-").replace(/\s+/g, "");

export type OfficerAssignment = { org: Org; membership: Membership };

/** OfficerWorkspaceData.currentAssignments: current approved officer memberships whose term matches the org's active AY. */
export function currentOfficerAssignments(memberships: Membership[], orgs: Map<string, Org>): OfficerAssignment[] {
  const out: OfficerAssignment[] = [];
  for (const m of memberships) {
    if (m.status !== "approved" || m.role !== "officer" || !m.position.trim()) continue;
    const org = orgs.get(m.organizationId);
    if (!org) continue;
    const mTerm = text(m.data.officerTerm);
    const oTerm = text(org.data.currentAcademicYear);
    if (mTerm && oTerm && normalizedTerm(mTerm) !== normalizedTerm(oTerm)) continue;
    out.push({ org, membership: m });
  }
  return out.sort((a, b) => a.org.name.localeCompare(b.org.name));
}

export type WorkspaceKind = "student" | "president" | "officer" | "coordinator";
export type WorkspaceRole = {
  key: string;
  workspace: WorkspaceKind;
  organizationId: string;
  organizationName: string;
  label: string;
  title: string;
  subtitle: string;
  roleName: string;
  avatarUrl?: string;
  path: string;
};

/** WorkspaceRoleSwitcher.load: President roles, officer positions (not already led), Student Home, Coordinator. */
export function workspaceRoles(access: Access | null, memberships: Membership[], orgs: Map<string, Org>): WorkspaceRole[] {
  if (!access) return [];
  const led = new Set(access.organizations.map((o) => o.id));
  const roles: WorkspaceRole[] = [];
  access.organizations
    .slice()
    .sort((a, b) => a.name.toLowerCase().localeCompare(b.name.toLowerCase()))
    .forEach((o) => {
      const org = orgs.get(o.id);
      const name = o.name || org?.name || "Organization";
      const ay = text(org?.data.currentAcademicYear);
      roles.push({
        key: `p:${o.id}`,
        workspace: "president",
        organizationId: o.id,
        organizationName: name,
        label: `President · ${name}`,
        title: name,
        subtitle: ay ? `President · AY ${ay}` : "President",
        roleName: "President",
        avatarUrl: org?.avatarUrl || undefined,
        path: `manage/${encodeURIComponent(o.id)}`,
      });
    });
  currentOfficerAssignments(memberships, orgs)
    .filter(({ org }) => !led.has(org.id))
    .sort((a, b) => a.org.name.toLowerCase().localeCompare(b.org.name.toLowerCase()))
    .forEach(({ org, membership }) => {
      const pos = membership.position.trim() || "Officer";
      const term = text(membership.data.officerTerm) || text(org.data.currentAcademicYear);
      roles.push({
        key: `o:${org.id}`,
        workspace: "officer",
        organizationId: org.id,
        organizationName: org.name,
        label: `${pos} · ${org.name}`,
        title: org.name || "Organization",
        subtitle: term ? `${pos} · AY ${term}` : pos,
        roleName: pos,
        avatarUrl: org.avatarUrl || undefined,
        path: `officer/${encodeURIComponent(org.id)}`,
      });
    });
  if (access.hasProfile) {
    roles.push({
      key: "student",
      workspace: "student",
      organizationId: "",
      organizationName: "",
      label: "Student · Student Home",
      title: "Student Home",
      subtitle: "Explore orgs, campus feed & requests",
      roleName: "Student",
      path: "home",
    });
  }
  if (access.coordinator) {
    roles.push({
      key: "coord",
      workspace: "coordinator",
      organizationId: "",
      organizationName: "",
      label: "Coordinator · Campus workspace",
      title: "Coordinator Workspace",
      subtitle: "Campus oversight & approvals",
      roleName: "Coordinator",
      path: "coord",
    });
  }
  return roles;
}

export function isCurrentRole(role: WorkspaceRole, current: WorkspaceKind, currentOrgId = "") {
  if (role.workspace !== current) return false;
  return current === "student" || current === "coordinator" || role.organizationId === currentOrgId;
}
