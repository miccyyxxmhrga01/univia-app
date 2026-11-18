import test from "node:test";
import assert from "node:assert/strict";
import { createAuthImportHandler } from "./handler.ts";

const migrationToken = "migration-test-token-with-at-least-32-characters";
const options = { supabaseUrl: "https://example.supabase.co", serviceKey: "server-secret", migrationToken,
  accounts: [{ email: "student@bisu.edu.ph", legacy_uid: "legacy-student" }] };
const request = (dry_run: boolean, token = migrationToken) => new Request("https://example.test", {
  method: "POST", headers: { Authorization: `Bearer ${token}`, "Content-Type": "application/json" }, body: JSON.stringify({ dry_run }),
});

test("the migration token is required before reading any Auth users", async () => {
  const handle = createAuthImportHandler({ ...options, transport: async () => { throw new Error("Unexpected access"); } });
  assert.equal((await handle(request(true, "wrong-token"))).status, 401);
});

test("dry runs never create users or change existing metadata", async () => {
  let writes = 0;
  const handle = createAuthImportHandler({ ...options, transport: async (_input, init) => {
    if (init?.method !== "GET") writes++;
    return Response.json({ users: [] });
  } });
  assert.deepEqual(await (await handle(request(true))).json(), { dry_run: true, accounts: 1, created: 1, linked: 0 });
  assert.equal(writes, 0);
});

test("new legacy accounts are unconfirmed and no password is assigned", async () => {
  const bodies: Record<string, unknown>[] = [];
  const handle = createAuthImportHandler({ ...options, transport: async (_input, init) => {
    if (init?.method === "GET") return Response.json({ users: [] });
    bodies.push(JSON.parse(String(init?.body)));
    return Response.json({ id: "new-auth-id" });
  } });
  assert.equal((await handle(request(false))).status, 200);
  assert.deepEqual(bodies, [{ email: "student@bisu.edu.ph", email_confirm: false, app_metadata: { univia_uid: "legacy-student" } }]);
});

test("existing metadata is retained while the application ID is linked", async () => {
  let body: Record<string, unknown> | undefined;
  const handle = createAuthImportHandler({ ...options, transport: async (_input, init) => {
    if (init?.method === "GET") return Response.json({ users: [{ id: "native-id", email: "student@bisu.edu.ph", app_metadata: { provider: "email" } }] });
    body = JSON.parse(String(init?.body)); return Response.json({});
  } });
  assert.equal((await handle(request(false))).status, 200);
  assert.deepEqual(body, { app_metadata: { provider: "email", univia_uid: "legacy-student" } });
});

test("conflicting mappings abort before the first write", async () => {
  let writes = 0;
  const handle = createAuthImportHandler({ ...options, transport: async (_input, init) => {
    if (init?.method !== "GET") writes++;
    return Response.json({ users: [{ id: "native-id", email: "student@bisu.edu.ph", app_metadata: { univia_uid: "different-owner" } }] });
  } });
  assert.equal((await handle(request(false))).status, 409);
  assert.equal(writes, 0);
});

test("a duplicate identity in the reviewed input is rejected", () => {
  assert.throws(() => createAuthImportHandler({ ...options, accounts: [
    ...options.accounts, { email: "another@bisu.edu.ph", legacy_uid: "legacy-student" },
  ] }));
});
