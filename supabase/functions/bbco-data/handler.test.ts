import test from "node:test";
import assert from "node:assert/strict";
import { AuthenticationError, createHandler, supabaseVerifier } from "./handler.ts";

const url = "https://example.supabase.co";
const serviceKey = "server-only-secret";
const id = "11111111-1111-4111-8111-111111111111";
const nativeUser = (extra: Record<string, unknown> = {}) => ({ id, email: "STUDENT@BISU.EDU.PH",
  email_confirmed_at: "2026-11-03T00:00:00Z", app_metadata: {}, user_metadata: {}, ...extra });
const request = (body: unknown, bearer?: string) => new Request(`${url}/functions/v1/bbco-data`, {
  method: "POST", headers: { "Content-Type": "application/json", ...(bearer ? { Authorization: `Bearer ${bearer}` } : {}) },
  body: JSON.stringify(body),
});

test("Supabase validates the session against the configured project's Auth endpoint", async () => {
  const verify = supabaseVerifier(url, serviceKey, async (input, init) => {
    assert.equal(String(input), `${url}/auth/v1/user`);
    assert.equal(new Headers(init?.headers).get("Authorization"), "Bearer supabase-token");
    assert.equal(new Headers(init?.headers).get("apikey"), serviceKey);
    return Response.json(nativeUser());
  });
  assert.deepEqual(await verify("supabase-token"), { uid: id, email: "student@bisu.edu.ph", email_verified: true, auth_id: id });
});

test("only server-owned migration metadata can preserve an existing application's UID", async () => {
  const verify = supabaseVerifier(url, serviceKey, async () => Response.json(nativeUser({
    app_metadata: { univia_uid: "legacy-firebase-uid" }, user_metadata: { univia_uid: "forged", role: "superadmin" },
  })));
  assert.equal((await verify("valid-token")).uid, "legacy-firebase-uid");
  const untrusted = supabaseVerifier(url, serviceKey, async () => Response.json(nativeUser({
    user_metadata: { univia_uid: "forged", role: "superadmin", email_verified: true },
  })));
  assert.equal((await untrusted("valid-token")).uid, id);
});

test("unverified users and client verification flags cannot construct an actor", async () => {
  for (const confirmed of [null, false, true, "", "invalid-date"]) {
    const verify = supabaseVerifier(url, serviceKey, async () => Response.json(nativeUser({
      email_confirmed_at: confirmed, user_metadata: { email_verified: true },
    })));
    await assert.rejects(() => verify("valid-token"), AuthenticationError);
  }
});

test("malformed server-owned identity mappings fail closed", async () => {
  for (const uid of ["", "users/another-user", "../coordinator", 123, null]) {
    const verify = supabaseVerifier(url, serviceKey, async () => Response.json(nativeUser({ app_metadata: { univia_uid: uid } })));
    await assert.rejects(() => verify("valid-token"), AuthenticationError);
  }
});

test("Firebase and revoked tokens rejected by Supabase never reach the database", async () => {
  let rpcCalls = 0;
  const handle = createHandler({ supabaseUrl: url, serviceKey, transport: async input => {
    if (String(input).endsWith("/auth/v1/user")) return Response.json({ error: "invalid JWT" }, { status: 401 });
    rpcCalls++; return Response.json({});
  } });
  assert.equal((await handle(request({ action: "access", request: {} }, "old-firebase-token"))).status, 401);
  assert.equal(rpcCalls, 0);
});

test("every request rechecks Auth so deleted users cannot use a cached actor", async () => {
  let active = true;
  const verify = supabaseVerifier(url, serviceKey, async () => active ? Response.json(nativeUser())
    : Response.json({ error: "user not found" }, { status: 401 }));
  await verify("same-token");
  active = false;
  await assert.rejects(() => verify("same-token"), AuthenticationError);
});

test("writes and account access require authentication before any server request", async () => {
  const handle = createHandler({ supabaseUrl: url, serviceKey, transport: async () => { throw new Error("Unexpected call"); } });
  for (const action of ["commit", "access", "org_workflow", "process", "organization_access", "storage"]) assert.equal((await handle(request({ action, request: {} }))).status, 401);
});

test("client-supplied actors are ignored and the service key stays on the server", async () => {
  const handle = createHandler({ supabaseUrl: url, serviceKey, transport: async (input, init) => {
    if (String(input).endsWith("/auth/v1/user")) return Response.json(nativeUser());
    assert.equal(String(input), `${url}/rest/v1/rpc/bbco_read`);
    const body = JSON.parse(String(init?.body));
    assert.deepEqual(body.p_actor, { uid: id, email: "student@bisu.edu.ph", email_verified: true, auth_id: id });
    assert.equal(new Headers(init?.headers).get("apikey"), serviceKey);
    return Response.json({ documents: [] });
  } });
  const result = await handle(request({ action: "read", actor: { uid: "forged-coordinator" }, request: { collection: "users" } }, "valid-token"));
  assert.equal(result.status, 200);
  assert.equal((await result.text()).includes(serviceKey), false);
});

test("pre-auth username lookup retains its restricted null-actor RPC contract", async () => {
  const handle = createHandler({ supabaseUrl: url, serviceKey, transport: async (input, init) => {
    assert.equal(String(input), `${url}/rest/v1/rpc/bbco_read`);
    assert.equal(JSON.parse(String(init?.body)).p_actor, null);
    return Response.json({ documents: [] });
  } });
  assert.equal((await handle(request({ action: "read", request: { collection: "users", filters: { username: "test" } } }))).status, 200);
});

test("authorization and transaction errors preserve their database SQLSTATE", async () => {
  for (const [code, status] of [["42501", 403], ["40001", 409]] as const) {
    const handle = createHandler({ supabaseUrl: url, serviceKey, transport: async input =>
      String(input).endsWith("/auth/v1/user") ? Response.json(nativeUser())
        : Response.json({ code, message: "Rejected" }, { status: 400 }) });
    const response = await handle(request({ action: "commit", request: { writes: [] } }, "valid-token"));
    assert.equal(response.status, status);
    assert.deepEqual(await response.json(), { error: "Rejected", code });
  }
});

test("method validation and preflights require no authentication", async () => {
  const handle = createHandler({ supabaseUrl: url, serviceKey });
  assert.equal((await handle(new Request(url, { method: "OPTIONS" }))).status, 204);
  assert.equal((await handle(new Request(url))).status, 405);
  assert.equal((await handle(request({ action: "otp_configure", request: {} }))).status, 400);
  assert.equal((await handle(request({ action: "read", request: [] }))).status, 400);
});

test("registration settings are public but completion requires verified Auth", async () => {
  const handle = createHandler({ supabaseUrl: url, serviceKey, transport: async (input, init) => {
    if (String(input).endsWith("/auth/v1/user")) return Response.json(nativeUser());
    assert.equal(String(input), `${url}/rest/v1/rpc/bbco_registration_config`);
    assert.equal(JSON.parse(String(init?.body)).p_actor, null);
    return Response.json({ emailDomains: ["bisu.edu.ph"] });
  } });
  assert.equal((await handle(request({ action: "registration_config", request: {} }))).status, 200);
  assert.equal((await handle(request({ action: "complete_registration", request: { onboardingComplete: true } }))).status, 401);
});


test("organization workflow binds the verified actor and preserves command authorization", async () => {
  const handle = createHandler({ supabaseUrl: url, serviceKey, transport: async (input, init) => {
    if (String(input).endsWith("/auth/v1/user")) return Response.json(nativeUser());
    assert.equal(String(input), `${url}/rest/v1/rpc/bbco_org_workflow`);
    const body = JSON.parse(String(init?.body));
    assert.equal(body.p_actor.uid, id);
    assert.equal(body.p_actor.email_verified, true);
    assert.equal(body.p_request.command, "assign_officer");
    return Response.json({ code: "42501", message: "Organization manager access required." }, { status: 400 });
  } });
  const result = await handle(request({ action: "org_workflow", actor: { uid: "forged-manager" }, request: { command: "assign_officer" } }, "valid-token"));
  assert.equal(result.status, 403);
});

test("forms and requirements bind the verified actor and surface scope denials", async () => {
  const handle = createHandler({ supabaseUrl: url, serviceKey, transport: async (input, init) => {
    if (String(input).endsWith("/auth/v1/user")) return Response.json(nativeUser());
    assert.equal(String(input), `${url}/rest/v1/rpc/bbco_process`);
    const body = JSON.parse(String(init?.body));
    assert.equal(body.p_actor.uid, id);
    assert.equal(body.p_request.command, "publish");
    return Response.json({ code: "42501", message: "You cannot change this form." }, { status: 400 });
  } });
  const result = await handle(request({ action: "process", actor: { uid: "forged-coordinator" }, request: { command: "publish" } }, "valid-token"));
  assert.equal(result.status, 403);
});

test("organization access binds the verified actor and never trusts a client role", async () => {
  const handle = createHandler({ supabaseUrl: url, serviceKey, transport: async (input, init) => {
    if (String(input).endsWith("/auth/v1/user")) return Response.json(nativeUser());
    assert.equal(String(input), `${url}/rest/v1/rpc/bbco_organization_access`);
    const body = JSON.parse(String(init?.body));
    assert.equal(body.p_actor.uid, id);
    assert.equal(body.p_request.command, "assign");
    return Response.json({ code: "42501", message: "Coordinator access is required." }, { status: 400 });
  } });
  const result = await handle(request({ action: "organization_access", actor: { uid: "forged-coordinator" }, request: { command: "assign" } }, "valid-token"));
  assert.equal(result.status, 403);
});

test("private document links are signed only for paths the database authorized", async () => {
  const path = `membership/org_1/${id}/0f8fad5b-d9cb-469f-a165-70867728950e.pdf`;
  const handle = createHandler({ supabaseUrl: url, serviceKey, transport: async (input, init) => {
    const target = String(input);
    if (target.endsWith("/auth/v1/user")) return Response.json(nativeUser());
    if (target.endsWith("/rest/v1/rpc/bbco_storage")) {
      const body = JSON.parse(String(init?.body));
      assert.equal(body.p_actor.uid, id);
      return Response.json(body.p_request.command === "upload"
        ? { command: "upload", path, ref: `storage://univia-documents/${path}`, contentType: "application/pdf" }
        : { command: "download", path, fileName: "cor.pdf" });
    }
    if (target === `${url}/storage/v1/object/upload/sign/univia-documents/${path}`) return Response.json({ url: `/object/upload/sign/univia-documents/${path}?token=up` });
    if (target === `${url}/storage/v1/object/sign/univia-documents/${path}`) {
      assert.equal(JSON.parse(String(init?.body)).expiresIn, 300);
      return Response.json({ signedURL: `/object/sign/univia-documents/${path}?token=down` });
    }
    throw new Error(`Unexpected request ${target}`);
  } });
  const upload = await (await handle(request({ action: "storage", request: { command: "upload" } }, "valid-token"))).json();
  assert.equal(upload.uploadUrl, `${url}/storage/v1/object/upload/sign/univia-documents/${path}?token=up`);
  assert.equal(upload.ref, `storage://univia-documents/${path}`);
  assert.equal(JSON.stringify(upload).includes(serviceKey), false);
  const download = await (await handle(request({ action: "storage", request: { command: "download" } }, "valid-token"))).json();
  assert.equal(download.url, `${url}/storage/v1/object/sign/univia-documents/${path}?token=down`);
  assert.equal(download.expiresInSeconds, 300);
});

test("a malformed storage authorization is never signed", async () => {
  let signed = false;
  const handle = createHandler({ supabaseUrl: url, serviceKey, transport: async (input) => {
    const target = String(input);
    if (target.endsWith("/auth/v1/user")) return Response.json(nativeUser());
    if (target.endsWith("/rest/v1/rpc/bbco_storage")) return Response.json({ command: "download", path: "../../other-bucket/secret.pdf" });
    signed = true;
    return Response.json({});
  } });
  const result = await handle(request({ action: "storage", request: { command: "download" } }, "valid-token"));
  assert.equal(result.status, 503);
  assert.equal(signed, false);
});
