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
      roles.push({
        key: `p:${o.id}`,
        workspace: "president",
        organizationId: o.id,
        organizationName: o.name,
        label: `President · ${o.name || "Organization"}`,
        path: `manage/${encodeURIComponent(o.id)}`,
      });
    });
  currentOfficerAssignments(memberships, orgs)
    .filter(({ org }) => !led.has(org.id))
    .sort((a, b) => a.org.name.toLowerCase().localeCompare(b.org.name.toLowerCase()))
    .forEach(({ org, membership }) => {
      roles.push({
        key: `o:${org.id}`,
        workspace: "officer",
        organizationId: org.id,
        organizationName: org.name,
        label: `${membership.position.trim() || "Officer"} · ${org.name}`,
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
      path: "coord",
    });
  }
  return roles;
}

export function isCurrentRole(role: WorkspaceRole, current: WorkspaceKind, currentOrgId = "") {
  if (role.workspace !== current) return false;
  return current === "student" || current === "coordinator" || role.organizationId === currentOrgId;
}
