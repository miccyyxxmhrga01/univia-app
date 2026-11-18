"""Read-only checks of the deployed API and its anonymous access boundary."""
import json
import base64
from pathlib import Path
import time
import urllib.error
import urllib.request

root = Path(__file__).resolve().parents[2]
gradle = (root / "app/build.gradle.kts").read_text(encoding="utf-8")


def config(name):
    line = next(line for line in gradle.splitlines() if f'"{name}"' in line)
    return line.split('\\"')[1]


url = config("SUPABASE_URL")
key = config("SUPABASE_PUBLISHABLE_KEY")


def check(label, path, expected, body=None, bearer=None):
    headers = {"apikey": key, "Content-Type": "application/json"}
    if bearer:
        headers["Authorization"] = f"Bearer {bearer}"
    request = urllib.request.Request(url + path, headers=headers,
                                    data=None if body is None else json.dumps(body).encode())
    try:
        with urllib.request.urlopen(request, timeout=40) as response:
            status, data = response.status, response.read()
            provider = response.headers.get("X-Univia-Auth-Provider")
    except urllib.error.HTTPError as error:
        status, data = error.code, error.read()
        provider = error.headers.get("X-Univia-Auth-Provider")
    if path == "/functions/v1/bbco-data":
        assert provider == "supabase", "The live data API has not been updated to Supabase Auth."
    assert status in expected, f"{label}: expected {expected}, got {status}: {data[:300]!r}"
    print(f"PASS {label} ({status})")
    return json.loads(data) if data else None


endpoint = "/functions/v1/bbco-data"
result = check("Exact pre-auth username lookup", endpoint, {200},
               {"action": "read", "request": {"collection": "users", "filters": {"username": "__migration_smoke_test__"}, "limit": 1}})
assert result == {"documents": []}
check("Anonymous collection browsing is denied", endpoint, {403}, {"action": "read", "request": {"collection": "users"}})
check("Anonymous writes are denied", endpoint, {401}, {"action": "commit", "request": {"writes": []}})
check("Anonymous account access is denied", endpoint, {401}, {"action": "access", "request": {}})
check("Anonymous organization actions are denied", endpoint, {401}, {"action": "org_workflow", "request": {"command": "assign_officer"}})
check("Anonymous form changes are denied", endpoint, {401}, {"action": "process", "request": {"command": "save_draft"}})
check("Anonymous template uploads are denied", endpoint, {401}, {"action": "storage", "request": {"command": "upload", "purpose": "campus_template"}})
check("Forged manager actor is denied", endpoint, {401}, {"action": "org_workflow", "actor": {"uid": "forged-manager"}, "request": {"command": "review_application"}})
registration = check("Registration configuration is available", endpoint, {200},
                     {"action": "registration_config", "request": {}})
assert isinstance(registration.get("programs"), list)
assert registration.get("minimumPasswordLength", 0) >= 8
check("Anonymous onboarding completion is denied", endpoint, {401},
      {"action": "complete_registration", "request": {}})
check("Forged Supabase sessions are denied", endpoint, {401}, {"action": "read", "request": {"collection": "users"}}, "forged.token.signature")

# Firebase-era bearer tokens are no longer accepted by the native Supabase Auth API.
legacy_header = base64.urlsafe_b64encode(json.dumps({"alg": "RS256", "kid": "legacy"}).encode()).rstrip(b"=").decode()
legacy_claims = base64.urlsafe_b64encode(json.dumps({"iss": "https://securetoken.google.com/bbco-3c6ca", "sub": "legacy-probe"}).encode()).rstrip(b"=").decode()
check("Legacy Firebase bearer tokens are denied", endpoint, {401},
      {"action": "access", "request": {}}, legacy_header + "." + legacy_claims + ".invalid")
settings = check("Supabase email authentication is available", "/auth/v1/settings", {200})
assert settings["external"]["email"] is True
assert settings["mailer_autoconfirm"] is False, "Enable email confirmation before distributing the new app."
check("Direct table access is denied", "/rest/v1/bbco_documents?select=path&limit=1", {401, 403})
check("Direct RPC actor forgery is denied", "/rest/v1/rpc/bbco_read", {401, 403},
      {"p_actor": {"uid": "forged", "email": "superadmin@gmail.com"}, "p_request": {"collection": "users"}})
check("Direct account-access actor forgery is denied", "/rest/v1/rpc/bbco_access", {401, 403},
      {"p_actor": {"uid": "forged", "email": "superadmin@gmail.com"}, "p_request": {}})
check("Direct onboarding actor forgery is denied", "/rest/v1/rpc/bbco_complete_registration", {401, 403},
      {"p_actor": {"uid": "forged", "email_verified": True}, "p_request": {}})
check("Direct private chat view access is denied", "/rest/v1/chat_messages?select=id&limit=1", {401, 403})
check("Direct form RPC actor forgery is denied", "/rest/v1/rpc/bbco_process", {401, 403},
      {"p_actor": {"uid": "forged", "email_verified": True}, "p_request": {"command": "save_draft"}})
check("Direct storage RPC actor forgery is denied", "/rest/v1/rpc/bbco_storage", {401, 403},
      {"p_actor": {"uid": "forged", "email_verified": True}, "p_request": {"command": "upload", "purpose": "campus_template"}})
