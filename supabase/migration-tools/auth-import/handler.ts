export type LegacyAccount = { email: string; legacy_uid: string | null };
type AuthUser = { id: string; email: string; app_metadata?: Record<string, unknown> };
type Options = { supabaseUrl: string; serviceKey: string; migrationToken: string;
  accounts: readonly LegacyAccount[]; transport?: typeof fetch };

/** Temporary, secret-protected, fixed-account migration. No request can choose users, roles or passwords. */
export function createAuthImportHandler(options: Options) {
  const emails = new Set<string>(), identities = new Set<string>();
  for (const account of options.accounts) {
    if (account.email !== account.email.toLowerCase() || emails.has(account.email) ||
        !/^[^\s@<>]+@[^\s@<>]+\.[^\s@<>]+$/.test(account.email)) throw new Error("Invalid reviewed account list.");
    emails.add(account.email);
    if (account.legacy_uid !== null) {
      if (!/^[A-Za-z0-9_-]{1,128}$/.test(account.legacy_uid) || identities.has(account.legacy_uid)) throw new Error("Invalid reviewed identity list.");
      identities.add(account.legacy_uid);
    }
  }
  const transport = options.transport ?? fetch;
  const reply = (status: number, value: unknown) => Response.json(value, { status, headers: { "Cache-Control": "no-store" } });
  const authorized = (value: string) => {
    if (value.length !== options.migrationToken.length || value.length < 32) return false;
    let difference = 0;
    for (let index = 0; index < value.length; index++) difference |= value.charCodeAt(index) ^ options.migrationToken.charCodeAt(index);
    return difference === 0;
  };
  async function admin(path: string, method = "GET", body?: unknown) {
    const response = await transport(`${options.supabaseUrl}/auth/v1/admin${path}`, {
      method, signal: AbortSignal.timeout(25_000),
      headers: { apikey: options.serviceKey, Authorization: `Bearer ${options.serviceKey}`, "Content-Type": "application/json" },
      body: body === undefined ? undefined : JSON.stringify(body),
    });
    if (!response.ok) throw new Error("Auth administration failed.");
    return await response.json();
  }
  return async (request: Request): Promise<Response> => {
    if (request.method !== "POST") return reply(405, { error: "Use POST." });
    const authorization = request.headers.get("Authorization") ?? "";
    if (!authorization.startsWith("Bearer ") || !authorized(authorization.slice(7))) return reply(401, { error: "Unauthorized." });
    try {
      const body = await request.json();
      if (!body || typeof body.dry_run !== "boolean" || Object.keys(body).some(key => key !== "dry_run")) {
        return reply(400, { error: "Specify dry_run only." });
      }
      const users: AuthUser[] = [];
      for (let page = 1; page <= 100; page++) {
        const result = await admin(`/users?page=${page}&per_page=1000`);
        if (!Array.isArray(result.users)) throw new Error("Invalid Auth response.");
        users.push(...result.users);
        if (result.users.length < 1000) break;
        if (page === 100) throw new Error("Migration requires a larger reviewed batch.");
      }
      // Validate all mappings before making the first change.
      const plan = options.accounts.map(account => {
        const existing = users.filter(user => user.email?.toLowerCase() === account.email);
        if (existing.length > 1) throw new Error("Ambiguous account mapping.");
        const user = existing[0];
        const uid = account.legacy_uid ?? user?.id;
        if (user?.app_metadata?.univia_uid !== undefined && user.app_metadata.univia_uid !== uid) throw new Error("Conflicting account mapping.");
        if (uid && users.some(other => other.id !== user?.id && other.app_metadata?.univia_uid === uid)) throw new Error("Identity is already assigned.");
        return { account, user, uid };
      });
      let created = 0, linked = 0;
      for (const item of plan) {
        if (!item.user) {
          created++;
          if (!body.dry_run) await admin("/users", "POST", {
            email: item.account.email, email_confirm: false,
            app_metadata: item.account.legacy_uid ? { univia_uid: item.account.legacy_uid } : {},
          });
        } else if (item.user.app_metadata?.univia_uid !== item.uid) {
          linked++;
          if (!body.dry_run) await admin(`/users/${encodeURIComponent(item.user.id)}`, "PUT", {
            app_metadata: { ...item.user.app_metadata, univia_uid: item.uid },
          });
        }
      }
      return reply(200, { dry_run: body.dry_run, accounts: plan.length, created, linked });
    } catch {
      // Do not return emails, credentials, upstream user objects or provider diagnostics.
      return reply(409, { error: "Migration could not complete. Review account mappings and Auth logs before retrying." });
    }
  };
}
