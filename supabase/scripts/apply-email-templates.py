"""Save UNIVIA's six hosted email templates and read them back for verification.

Uses SUPABASE_ACCESS_TOKEN, or a hidden local prompt in an interactive terminal.
Only the twelve subject/content fields are written. No messages are sent.
"""

from datetime import datetime, timezone
from pathlib import Path
import argparse
import getpass
import hashlib
import importlib.util
import json
import os
import sys
import tomllib
from urllib.error import HTTPError, URLError
from urllib.request import HTTPRedirectHandler, Request, build_opener


ROOT = Path(__file__).resolve().parents[2]
PROJECT = "cwruxuwcoxldpyseavbb"
ENDPOINT = f"https://api.supabase.com/v1/projects/{PROJECT}/config/auth"
OUTPUT = ROOT / "build/supabase-email-templates/hosted"
PREPARER = Path(__file__).with_name("prepare-email-templates.py")
SPEC = importlib.util.spec_from_file_location("univia_email_preparer", PREPARER)
preparer = importlib.util.module_from_spec(SPEC)
SPEC.loader.exec_module(preparer)


class DeploymentError(Exception):
    pass


class NoRedirects(HTTPRedirectHandler):
    def redirect_request(self, req, fp, code, msg, headers, newurl):
        # Never forward the management credential to another URL.
        raise DeploymentError("The Management API returned a redirect; nothing was retried.")


def desired_settings():
    config = tomllib.loads((ROOT / "supabase/config.toml").read_text(encoding="utf-8-sig"))
    configured = config["auth"]["email"]["template"]
    if set(configured) != set(preparer.FLOWS):
        raise DeploymentError("Local config must contain exactly the six Auth email templates.")
    desired = {}
    for flow, entry in configured.items():
        source = (ROOT / entry["content_path"]).resolve()
        if not source.is_relative_to(preparer.TEMPLATES.resolve()) or not entry["subject"].strip():
            raise DeploymentError(f"Invalid local template path or subject: {flow}")
        content = source.read_text(encoding="utf-8")
        preparer.validate(flow, content)
        desired[f"mailer_subjects_{flow}"] = entry["subject"]
        desired[f"mailer_templates_{flow}_content"] = content
    return desired


def request_config(token, method="GET", payload=None):
    request = Request(ENDPOINT, method=method, headers={
        "Authorization": f"Bearer {token}",
        "Content-Type": "application/json",
        "Accept": "application/json",
    }, data=json.dumps(payload).encode("utf-8") if payload is not None else None)
    try:
        with build_opener(NoRedirects()).open(request, timeout=30) as response:
            data = response.read()
    except HTTPError as error:
        # Do not print an API error body: it could echo configuration or credentials.
        raise DeploymentError(f"Management API returned HTTP {error.code}; request was not retried.") from None
    except (URLError, TimeoutError, OSError):
        raise DeploymentError("Management API connection failed; request was not retried.") from None
    if not data:
        return {}
    try:
        result = json.loads(data)
    except (ValueError, UnicodeError):
        raise DeploymentError("Management API returned an unreadable response; verify hosted state before retrying.") from None
    if not isinstance(result, dict):
        raise DeploymentError("Management API returned an unexpected response; verify hosted state before retrying.")
    return result


def save_json(path, data):
    # Exclusive creation preserves earlier deployment evidence.
    with path.open("x", encoding="utf-8") as output:
        json.dump(data, output, indent=2)
        output.write("\n")


def deploy(desired, token, apply=False, request=request_config, output=OUTPUT):
    allowed = {key for flow in preparer.FLOWS for key in
               (f"mailer_subjects_{flow}", f"mailer_templates_{flow}_content")}
    if set(desired) != allowed or any(not isinstance(value, str) or not value for value in desired.values()):
        raise DeploymentError("Only the twelve nonempty template subject/content fields may be deployed.")
    before = request(token)
    changed = [key for key, value in desired.items() if before.get(key) != value]
    print(f"Project {PROJECT}: {len(changed)} of twelve template fields differ.")
    if changed and not apply:
        print("Check only. No hosted changes made.")
        return {"project_ref": PROJECT, "verified": False, "write_attempted": False}
    stamp = datetime.now(timezone.utc).strftime("%Y%m%dT%H%M%S%fZ")
    output.mkdir(parents=True, exist_ok=True)
    backup = output / f"before-{stamp}.json"
    if changed:
        # Save only email template fields, never SMTP passwords or other Auth config.
        save_json(backup, {key: before[key] for key in desired if key in before})
        request(token, "PATCH", desired)
    after = request(token) if changed else before
    unmatched = [key for key, value in desired.items() if after.get(key) != value]
    receipt = {
        "project_ref": PROJECT, "verified": not unmatched,
        "write_attempted": bool(changed), "emails_sent": 0,
        "unmatched_fields": unmatched,
        "email_otp_expiration_seconds": after.get("mailer_otp_exp"),
        "field_sha256": {key: hashlib.sha256(value.encode("utf-8")).hexdigest()
                         for key, value in desired.items()},
    }
    save_json(output / f"receipt-{stamp}.json", receipt)
    if unmatched:
        raise DeploymentError("Hosted read-back did not match: " + ", ".join(unmatched)
                              + ". Check hosted state before retrying; a template-only backup was saved.")
    print("Verified all six hosted subjects and HTML bodies. No emails sent.")
    expiry = receipt["email_otp_expiration_seconds"]
    if isinstance(expiry, int) and not isinstance(expiry, bool):
        print(f"Current hosted Email OTP expiration: {expiry} seconds (unchanged).")
    return receipt


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--apply", action="store_true", help="Save the templates, then verify by reading them back.")
    parser.add_argument("--local-check", action="store_true", help="Validate local settings without credentials or network access.")
    args = parser.parse_args()
    if args.local_check and args.apply:
        parser.error("Choose either --local-check or --apply.")
    desired = desired_settings()
    if args.local_check:
        print(f"Validated twelve subject/content fields for six templates targeting {PROJECT}.")
        print("No network requests, hosted changes or emails.")
        return
    token = os.environ.get("SUPABASE_ACCESS_TOKEN", "").strip()
    if not token and sys.stdin.isatty():
        token = getpass.getpass("Supabase scoped Management API token (hidden): ").strip()
    if not token:
        raise DeploymentError("Authenticated access is missing. Configure SUPABASE_ACCESS_TOKEN locally; do not paste it into chat.")
    if not token.startswith("sbp_") or any(character.isspace() for character in token):
        raise DeploymentError("Use a Supabase Management API personal access token, not a project API key.")
    deploy(desired, token, apply=args.apply)


if __name__ == "__main__":
    try:
        main()
    except (DeploymentError, ValueError) as error:
        print(f"Email template update stopped: {error}", file=sys.stderr)
        sys.exit(1)
