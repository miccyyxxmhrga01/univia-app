/** No Supabase secrets or caller-supplied roles are accepted from the Android app. */
export type Actor = { uid: string; email: string; email_verified: boolean; auth_id?: string };
type JsonObject = Record<string, unknown>;
type Fetch = typeof globalThis.fetch;

export class AuthenticationError extends Error {}
class DatabaseRpcError extends Error {
  readonly status: number;
  readonly code: string;
  constructor(message: string, status: number, code: string) { super(message); this.status = status; this.code = code; }
}

/** Supabase Auth validates the token, signature and current user against this project. */
export function supabaseVerifier(supabaseUrl: string, serviceKey: string, transport: Fetch = fetch) {
  return async (token: string): Promise<Actor> => {
    if (!token || token.length > 16_384 || /\s/.test(token)) throw new AuthenticationError("Invalid sign-in token.");
    const response = await transport(`${supabaseUrl}/auth/v1/user`, {
      method: "GET", signal: AbortSignal.timeout(10_000),
      headers: { apikey: serviceKey, Authorization: `Bearer ${token}` },
    });
    if (response.status === 401 || response.status === 403) throw new AuthenticationError("Your sign-in is invalid or expired. Please sign in again.");
    if (!response.ok) throw new Error("Authentication is temporarily unavailable.");
    const user = await response.json();
    if (typeof user.id !== "string" || !/^[0-9a-f]{8}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{12}$/i.test(user.id) ||
        typeof user.email !== "string" || !user.email.includes("@")) throw new AuthenticationError("Invalid authentication identity.");
    if (typeof user.email_confirmed_at !== "string" || !Number.isFinite(Date.parse(user.email_confirmed_at))) {
      throw new AuthenticationError("Verify your email before using the app.");
    }
    // This field is set only by the migration administrator. user_metadata never grants identity or role.
    const legacy = user.app_metadata?.univia_uid;
    if (legacy !== undefined && (typeof legacy !== "string" || !/^[A-Za-z0-9_-]{1,128}$/.test(legacy))) {
      throw new AuthenticationError("Invalid migrated account identity.");
    }
    return { uid: legacy || user.id, email: user.email.toLowerCase(), email_verified: true, auth_id: user.id };
  };
}

const cors = {
  "Access-Control-Allow-Origin": "*",
  "Access-Control-Allow-Headers": "authorization, apikey, content-type, x-client-info",
  "Access-Control-Allow-Methods": "POST, OPTIONS",
  "Content-Type": "application/json; charset=utf-8",
  "Cache-Control": "no-store",
  "X-Univia-Auth-Provider": "supabase",
};
function reply(status: number, data: unknown) {
  return new Response(JSON.stringify(data), { status, headers: cors });
}
export function createHandler(options: {
  supabaseUrl: string;
  serviceKey: string;
  transport?: Fetch;
}) {
  const transport = options.transport ?? fetch;
  const verify = supabaseVerifier(options.supabaseUrl, options.serviceKey, transport);
  async function rpc(action: string, actor: Actor | null, request: JsonObject): Promise<JsonObject> {
    const response = await transport(`${options.supabaseUrl}/rest/v1/rpc/bbco_${action}`, {
      method: "POST", signal: AbortSignal.timeout(25_000),
      headers: { "Content-Type": "application/json", apikey: options.serviceKey, Authorization: `Bearer ${options.serviceKey}` },
      body: JSON.stringify({ p_actor: actor, p_request: request }),
    });
    const result = await response.json();
    if (!response.ok) {
      const status = result.code === "42501" ? 403 : result.code === "40001" || result.code === "23505" ? 409
        : result.code === "P0002" ? 404 : /^(22|23)/.test(result.code ?? "") ? 400 : 500;
      throw new DatabaseRpcError(status === 500 ? "The database is temporarily unavailable." : result.message, status, result.code);
    }
    return result;
  }
  // Signs a short-lived link for a path bbco_storage has just authorized. The bucket stays private.
  const storagePath = /^[a-z_]+\/[A-Za-z0-9_-]{1,128}\/[A-Za-z0-9_-]{1,128}\/[0-9a-f-]{36}\.[a-z0-9]{1,8}$/;
  async function storageLink(result: JsonObject): Promise<JsonObject> {
    const path = String(result.path ?? "");
    if (!storagePath.test(path) || (result.command !== "upload" && result.command !== "download")) {
      throw new Error("Invalid storage authorization.");
    }
    const upload = result.command === "upload";
    const encoded = path.split("/").map(encodeURIComponent).join("/");
    const response = await transport(`${options.supabaseUrl}/storage/v1/object/${upload ? "upload/sign" : "sign"}/univia-documents/${encoded}`, {
      method: "POST", signal: AbortSignal.timeout(15_000),
      headers: { "Content-Type": "application/json", apikey: options.serviceKey, Authorization: `Bearer ${options.serviceKey}` },
      body: JSON.stringify(upload ? {} : { expiresIn: 300 }),
    });
    if (!response.ok) throw new Error("Document storage is temporarily unavailable.");
    const signed = await response.json();
    const relative = String((upload ? signed.url : signed.signedURL ?? signed.signedUrl) ?? "");
    if (!relative.startsWith("/object/")) throw new Error("Document storage returned an invalid link.");
    const link = `${options.supabaseUrl}/storage/v1${relative}`;
    return upload ? { uploadUrl: link, ref: result.ref, contentType: result.contentType }
      : { url: link, fileName: result.fileName, expiresInSeconds: 300 };
  }
  return async (request: Request): Promise<Response> => {
    if (request.method === "OPTIONS") return new Response(null, { status: 204, headers: cors });
    if (request.method !== "POST") return reply(405, { error: "Use POST to access the database." });
    try {
      const text = await request.text();
      if (text.length > 1_048_576) return reply(413, { error: "The database request is too large." });
      let body: JsonObject;
      try { body = JSON.parse(text); } catch { return reply(400, { error: "Invalid JSON request." }); }
      if (!body || typeof body !== "object" || Array.isArray(body) ||
        !body.request || typeof body.request !== "object" || Array.isArray(body.request) ||
        !["read", "commit", "access", "registration_config", "complete_registration", "org_workflow", "process", "organization_access", "storage"].includes(body.action as string)) {
        return reply(400, { error: "Invalid database request." });
      }
      let actor: Actor | null = null;
      const authorization = request.headers.get("Authorization");
      if (authorization) {
        if (!authorization.startsWith("Bearer ")) throw new AuthenticationError("Invalid authorization header.");
        actor = await verify(authorization.slice(7));
      }
      if (!actor && !["read", "registration_config"].includes(body.action as string)) return reply(401, { error: "Sign in to access the database." });
      // Actor identity comes exclusively from this project's Supabase Auth response.
      const result = await rpc(body.action as string, actor, body.request as JsonObject);
      return reply(200, body.action === "storage" ? await storageLink(result) : result);
    } catch (error) {
      if (error instanceof DatabaseRpcError) return reply(error.status, { error: error.message, code: error.code });
      if (error instanceof AuthenticationError) return reply(401, { error: error.message });
      // Log only the error class; request payloads and access tokens contain private data.
      console.error("bbco-data request failed:", error instanceof Error ? error.name : "unknown");
      return reply(503, { error: "Unable to reach the database. Please try again." });
    }
  };
}
