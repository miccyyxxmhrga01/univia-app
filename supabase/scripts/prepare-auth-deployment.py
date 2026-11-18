"""Prepare the Supabase Auth deployment and an optional reviewed, one-time account import.

This script makes no network requests and never changes the live project.
"""
from pathlib import Path
import argparse
import hashlib
import json
import re
import secrets
import shutil

ROOT = Path(__file__).resolve().parents[2]
PROJECT = "cwruxuwcoxldpyseavbb"
OUTPUT = ROOT / "build/supabase-auth-migration/deployment"

EXPORT_SQL = """-- Read-only. Export these rows through the authenticated Supabase SQL tool.
select lower(data->>'email') as email, id as legacy_uid, 'profile' as source
from public.bbco_documents
where collection_path = 'users' and coalesce(data->>'email', '') <> ''
union all
select email, firebase_uid, 'coordinator' from bbco_private.coordinators
order by email, source;
"""


def accounts_from_rows(rows):
    if not isinstance(rows, list):
        raise ValueError("Account export must be an array of rows.")
    accounts = {}
    for row in rows:
        email = row["email"].strip().lower()
        uid = row.get("legacy_uid")
        if not re.fullmatch(r"[^\s@<>]+@[^\s@<>]+\.[^\s@<>]+", email):
            raise ValueError("Invalid account email in export.")
        if uid is not None and (not isinstance(uid, str) or not re.fullmatch(r"[A-Za-z0-9_-]{1,128}", uid)):
            raise ValueError("Invalid legacy identity in export.")
        previous = accounts.get(email)
        if previous is not None and uid is not None and previous != uid:
            raise ValueError("One email maps to several application identities. Review manually.")
        accounts[email] = uid if uid is not None else previous
    assigned = [uid for uid in accounts.values() if uid is not None]
    if len(assigned) != len(set(assigned)):
        raise ValueError("One application identity maps to several email addresses. Review manually.")
    return [{"email": email, "legacy_uid": uid} for email, uid in sorted(accounts.items())]


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--legacy-accounts", type=Path, help="Read-only SQL export of existing profiles and coordinators.")
    args = parser.parse_args()
    OUTPUT.mkdir(parents=True, exist_ok=True)
    function = OUTPUT / "bbco-data"
    function.mkdir(exist_ok=True)
    files = ("index.ts", "handler.ts", "deno.json")
    hashes = {}
    for name in files:
        source = ROOT / "supabase/functions/bbco-data" / name
        shutil.copyfile(source, function / name)
        hashes[name] = hashlib.sha256(source.read_bytes()).hexdigest()
    (OUTPUT / "export-existing-accounts.sql").write_text(EXPORT_SQL, encoding="utf-8")
    manifest = {"project_ref": PROJECT, "auth_provider": "supabase", "edge_function": "bbco-data",
                "function_files": hashes, "verify_jwt": False, "redirect_allowlist": ["univia://auth/callback**"],
                "requires_custom_smtp": True, "requires_email_confirmation": True,
                "signup_verification": "email_otp", "confirmation_template": "supabase/templates/confirmation-code.html",
                "legacy_accounts_prepared": args.legacy_accounts is not None}
    if args.legacy_accounts:
        accounts = accounts_from_rows(json.loads(args.legacy_accounts.read_text(encoding="utf-8-sig")))
        token = secrets.token_urlsafe(32)
        slug = "univia-auth-import-" + secrets.token_hex(4)
        directory = OUTPUT / slug
        directory.mkdir()
        shutil.copyfile(ROOT / "supabase/migration-tools/auth-import/handler.ts", directory / "handler.ts")
        (directory / "deno.json").write_text('{"compilerOptions":{"strict":true,"lib":["deno.ns","dom","esnext"]}}\n', encoding="utf-8")
        index = (
            'import { createAuthImportHandler } from "./handler.ts";\n'
            f'const accounts = {json.dumps(accounts)};\n'
            f'const migrationToken = {json.dumps(token)};\n'
            'const supabaseUrl = Deno.env.get("SUPABASE_URL");\n'
            'const serviceKey = Deno.env.get("SUPABASE_SERVICE_ROLE_KEY");\n'
            f'if (supabaseUrl !== "https://{PROJECT}.supabase.co" || !serviceKey) throw new Error("Wrong migration project.");\n'
            'Deno.serve(createAuthImportHandler({supabaseUrl, serviceKey, accounts, migrationToken}));\n'
        )
        (directory / "index.ts").write_text(index, encoding="utf-8")
        (OUTPUT / "bootstrap-token.txt").write_text(token, encoding="utf-8")
        (OUTPUT / "account-link-plan.json").write_text(json.dumps(accounts, indent=2), encoding="utf-8")
        (OUTPUT / "disable-import.ts").write_text('Deno.serve(() => new Response("Migration closed.", {status:410}));\n', encoding="utf-8")
        manifest.update({"bootstrap_function": slug, "account_count": len(accounts)})
    (OUTPUT / "manifest.json").write_text(json.dumps(manifest, indent=2) + "\n", encoding="utf-8")
    (OUTPUT / "README.md").write_text("""# Supabase Auth deployment

Target: cwruxuwcoxldpyseavbb. Generating these files does not deploy them.

1. Confirm the live project and take the read-only account export in export-existing-accounts.sql.
   Save the result as a JSON array, then rerun with --legacy-accounts PATH. Review account-link-plan.json.
2. In Auth settings, keep email/password and Confirm email enabled. Configure a custom SMTP sender
   that can send to BISU mailboxes. Add univia://auth/callback** to the redirect allowlist.
   Confirm signup must use templates/confirmation-code.html with {{ .Token }}.
   Password Recovery must retain {{ .ConfirmationURL }} for the native PKCE reset flow.
3. Deploy the generated univia-auth-import-* function with gateway JWT verification disabled.
   It accepts only the private bootstrap-token.txt bearer and only its embedded reviewed account list.
   POST {"dry_run":true} first; review counts, then POST {"dry_run":false}.
   No passwords are chosen or copied, and imported emails are not auto-confirmed. Existing users
   establish a Supabase password through their own recovery email; new students register normally.
   Never put bootstrap-token.txt or any service key in the APK or a public repository.
4. Close the temporary import immediately by redeploying that same function with disable-import.ts
   as its index.ts, or delete it. Confirm the closed function returns 410.
5. Deploy bbco-data/index.ts, handler.ts and deno.json together with gateway JWT verification disabled.
   The handler verifies every session with this project's Supabase Auth API. Existing SQL authorization
   remains in force. No application database migration is required for this provider switch.
6. Run supabase/tests/smoke.py, install the matching Android APK and verify a controlled BISU
   mailbox: signup, enter the emailed code, sign-in, same-phone reset link and new-password sign-in.

Do not distribute the new client before the matching server, account mappings and email sender
are ready. Firebase AI/App Check and Cloudinary remain; Firebase Authentication is removed.
""", encoding="utf-8")
    print(f"Prepared local Supabase Auth deployment: {OUTPUT}")
    print("Legacy account import prepared:", bool(args.legacy_accounts))


if __name__ == "__main__":
    main()
