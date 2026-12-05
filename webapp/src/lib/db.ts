import { SUPABASE_KEY, SUPABASE_URL } from "./config";
import { supabase } from "./supabase";

/** A stored record, as the bbco-data function returns it (timestamps decoded to epoch milliseconds). */
export type Doc = { id: string; path: string; version: number; data: Record<string, any> };

export class DbError extends Error {
  readonly status: number;
  readonly code: string;
  constructor(message: string, status: number, code = "") { super(message); this.status = status; this.code = code; }
}

/** Timestamps arrive as {__type:"timestamp", seconds, nanoseconds} (or milliseconds); they become plain numbers. */
export function decode(value: any): any {
  if (value === null || value === undefined) return null;
  if (Array.isArray(value)) return value.map(decode);
  if (typeof value === "object") {
    if (value.__type === "timestamp") return "seconds" in value ? value.seconds * 1000 + Math.floor((value.nanoseconds ?? 0) / 1e6) : value.milliseconds;
    const out: Record<string, any> = {};
    for (const key of Object.keys(value)) out[key] = decode(value[key]);
    return out;
  }
  return value;
}

/** Write-side values the server understands, matching the Android FieldValue transforms. */
export const serverTimestamp = () => ({ __op: "timestamp" });
export const increment = (amount: number) => ({ __op: "increment", amount });

/** One call to the bbco-data function (the same endpoint and payload as the Android app). */
export async function call(action: string, body: Record<string, unknown>): Promise<any> {
  const { data } = await supabase.auth.getSession();
  const token = data.session?.access_token;
  let response: Response;
  try {
    response = await fetch(`${SUPABASE_URL}/functions/v1/bbco-data`, {
      method: "POST",
      headers: { "Content-Type": "application/json", apikey: SUPABASE_KEY, ...(token ? { Authorization: `Bearer ${token}` } : {}) },
      body: JSON.stringify({ action, request: body }),
    });
  } catch {
    throw new DbError("Unable to reach Univia. Check your connection.", 0);
  }
  const text = await response.text();
  let result: any = {};
  try { result = text ? JSON.parse(text) : {}; } catch { /* non-JSON error page */ }
  if (!response.ok) throw new DbError(result.error || `Request failed (${response.status}).`, response.status, result.code ?? "");
  return result;
}

function documents(result: any): Doc[] {
  return (result.documents ?? []).map((row: any) => ({
    id: String(row.path).split("/").pop() ?? "", path: String(row.path), version: Number(row.version ?? 0), data: decode(row.data) ?? {},
  }));
}

export type QueryOptions = { where?: Record<string, unknown>; orderBy?: string; desc?: boolean; limit?: number; group?: boolean };

/** A collection query with equality filters, one order field and an optional limit (pages of 500). */
export async function query(collection: string, options: QueryOptions = {}): Promise<Doc[]> {
  const rows: Doc[] = [];
  const max = options.limit ?? Number.POSITIVE_INFINITY;
  while (rows.length < max) {
    const pageSize = Math.min(500, max - rows.length);
    const page = documents(await call("read", {
      collection, group: options.group ?? false, filters: options.where ?? {},
      order_by: options.orderBy ?? null, descending: options.desc ?? false, limit: pageSize, offset: rows.length,
    }));
    rows.push(...page);
    if (page.length < pageSize) break;
  }
  return rows;
}

export async function getDoc(path: string): Promise<Doc | null> {
  return documents(await call("read", { path }))[0] ?? null;
}

export type Write = { op: "set" | "update" | "delete"; path: string; data?: Record<string, unknown>; merge?: boolean };
/** A record version the commit depends on (0 = must not exist yet), like an Android transaction read. */
export type Read = { path: string; version: number };

export async function commit(writes: Write[], reads: Read[] = []) {
  await call("commit", {
    request_id: crypto.randomUUID(),
    writes: writes.map((w) => ({ op: w.op, path: w.path, data: w.data ?? {}, merge: w.merge ?? false })),
    reads,
  });
}

/** Adds a record with a new id (the Android `collection.add`); returns its id. */
export async function addDoc(collection: string, data: Record<string, unknown>) {
  const id = crypto.randomUUID();
  await commit([{ op: "set", path: `${collection}/${id}`, data }]);
  return id;
}
export const updateDoc = (path: string, data: Record<string, unknown>) => commit([{ op: "update", path, data }]);

export type Access = {
  coordinator: boolean; hasProfile: boolean; emailVerified: boolean; profileComplete: boolean; onboardingComplete: boolean;
  organizations: { id: string; name: string }[]; officerOrganizations: { id: string; name: string }[];
};
function toAccess(value: any): Access {
  const orgs = (rows: any) => (Array.isArray(rows) ? rows : []).map((r: any) => ({ id: String(r.id ?? r.organizationId ?? ""), name: String(r.name ?? r.orgName ?? "") }));
  return {
    coordinator: !!value.coordinator, hasProfile: !!value.hasProfile, emailVerified: !!value.emailVerified,
    profileComplete: !!value.profileComplete, onboardingComplete: !!value.onboardingComplete,
    organizations: orgs(value.organizations), officerOrganizations: orgs(value.officerOrganizations),
  };
}

/** The server's view of this account (roles and registration progress), same as the Android AccountAccess. */
export const accountAccess = async () => toAccess(await call("access", {}));
/** Finishes sign-up: the server checks the saved profile and records interests and notification choices. */
export const completeRegistration = async (preferences: Record<string, unknown>) => toAccess(await call("complete_registration", preferences));
export const registrationConfig = () => call("registration_config", {});
/** Forms & Requirements commands (membership_form, submit_membership, ...). */
export const forms = (body: Record<string, unknown>) => call("process", body);
/** Private file links: upload and five-minute download links for refs the account may use. */
export const storage = (body: Record<string, unknown>) => call("storage", body);

/** Organization workflow commands (review_application, message_applicant, assign_officer, ...). */
export const orgWorkflow = (body: Record<string, unknown>) => call("org_workflow", body);

/** Coordinator President assignment (audited and notified by the server). */
export const orgAccess = (body: Record<string, unknown>) => call("organization_access", body);
