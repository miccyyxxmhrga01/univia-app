"""Validate and package UNIVIA Auth emails locally; never deploy or send mail."""

from html.parser import HTMLParser
from pathlib import Path
import hashlib
import html
import json
import re
import tomllib
import zipfile


ROOT = Path(__file__).resolve().parents[2]
TEMPLATES = ROOT / "supabase/templates"
OUTPUT = ROOT / "build/supabase-email-templates"
FLOWS = {
    "confirmation": "Confirm signup",
    "invite": "Invite user",
    "magic_link": "Magic link or OTP",
    "email_change": "Change email address",
    "recovery": "Reset password",
    "reauthentication": "Reauthentication",
}
CODE_FLOWS = {"confirmation", "reauthentication"}
PLACEHOLDER = re.compile(r"{{\s*\.(\w+)\s*}}")
VOID_ELEMENTS = {"area", "base", "br", "col", "embed", "hr", "img", "input", "link", "meta", "param", "source", "track", "wbr"}


class EmailStructure(HTMLParser):
    def __init__(self):
        super().__init__(convert_charrefs=True)
        self.stack = []
        self.links = []

    def handle_starttag(self, tag, attrs):
        if tag in {"script", "form", "iframe", "object", "embed"}:
            raise ValueError(f"Unsupported email element: {tag}")
        attrs = dict(attrs)
        if any(name.startswith("on") for name in attrs):
            raise ValueError("Email templates cannot contain event handlers.")
        if tag == "a":
            self.links.append(attrs.get("href"))
        if tag not in VOID_ELEMENTS:
            self.stack.append(tag)

    def handle_endtag(self, tag):
        if not self.stack or self.stack.pop() != tag:
            raise ValueError(f"Unbalanced closing element: {tag}")


def validate(flow, source):
    parser = EmailStructure()
    parser.feed(source)
    parser.close()
    if parser.stack:
        raise ValueError(f"Unclosed HTML elements: {parser.stack}")
    required = {"Token"} if flow in CODE_FLOWS else {"ConfirmationURL"}
    if flow == "email_change":
        required.add("NewEmail")
    found = set(PLACEHOLDER.findall(source))
    if found != required:
        raise ValueError(f"{flow}: expected {required}, found {found}")
    if "{{" in PLACEHOLDER.sub("", source) or "}}" in PLACEHOLDER.sub("", source):
        raise ValueError(f"{flow}: malformed or unsupported template expression")
    if flow in CODE_FLOWS:
        if parser.links or source.count("{{ .Token }}") != 1:
            raise ValueError(f"{flow}: show the code once as text, without a link")
    elif parser.links != ["{{ .ConfirmationURL }}", "{{ .ConfirmationURL }}"]:
        raise ValueError(f"{flow}: button and fallback must use the unchanged confirmation URL")
    if "expires" not in source or "@media" not in source:
        raise ValueError(f"{flow}: expiration guidance and mobile styles are required")
    return parser


def main():
    config = tomllib.loads((ROOT / "supabase/config.toml").read_text(encoding="utf-8-sig"))
    configured = config["auth"]["email"]["template"]
    if set(configured) != set(FLOWS):
        raise ValueError("Local config must map exactly the six authentication templates.")
    OUTPUT.mkdir(parents=True, exist_ok=True)
    previews = OUTPUT / "preview"
    previews.mkdir(exist_ok=True)
    payload = {}
    manifest = {"hosted_settings_changed": False, "emails_sent": 0, "templates": {}}
    subjects = []
    preview_links = []
    fixtures = {
        "Token": "0123456789",
        "ConfirmationURL": "https://example.invalid/auth/v1/verify?token=" + "a" * 80 + "&type=recovery&redirect_to=univia%3A%2F%2Fauth%2Fcallback%3Fstate%3Dfixture",
        "NewEmail": "long.email.address." + "campus" * 16 + "@example.invalid",
    }
    for flow, label in FLOWS.items():
        entry = configured[flow]
        source_file = (ROOT / entry["content_path"]).resolve()
        if not source_file.is_relative_to(TEMPLATES.resolve()) or not entry["subject"].strip():
            raise ValueError(f"{flow}: invalid template path or subject")
        source = source_file.read_text(encoding="utf-8")
        validate(flow, source)
        payload[f"mailer_subjects_{flow}"] = entry["subject"]
        payload[f"mailer_templates_{flow}_content"] = source
        manifest["templates"][flow] = {
            "file": source_file.relative_to(ROOT).as_posix(),
            "subject": entry["subject"],
            "sha256": hashlib.sha256(source_file.read_bytes()).hexdigest(),
            "mode": "code" if flow in CODE_FLOWS else "link",
        }
        preview = PLACEHOLDER.sub(lambda match: html.escape(fixtures[match.group(1)], quote=True), source)
        (previews / source_file.name).write_text(preview, encoding="utf-8")
        preview_links.append(f'<li><a href="{source_file.name}">{html.escape(label)}</a></li>')
        subjects.append(f"{label}: {entry['subject']}\nFile: {source_file.name}\n")
        print(f"PASS {label}: HTML, placeholders, action and local config")
    (OUTPUT / "auth-email-templates.json").write_text(json.dumps(payload, indent=2) + "\n", encoding="utf-8")
    (OUTPUT / "manifest.json").write_text(json.dumps(manifest, indent=2) + "\n", encoding="utf-8")
    (OUTPUT / "subjects.txt").write_text("\n".join(subjects), encoding="utf-8")
    index = '<!DOCTYPE html><html lang="en"><meta charset="UTF-8"><meta name="viewport" content="width=device-width,initial-scale=1"><title>UNIVIA email previews</title><body style="font-family:Arial,sans-serif;padding:24px"><h1>UNIVIA email previews</h1><p>Fixture data only. No emails were sent.</p><ul>' + "".join(preview_links) + '</ul></body></html>'
    (previews / "index.html").write_text(index, encoding="utf-8")
    bundle = OUTPUT / "univia-auth-email-templates.zip"
    with zipfile.ZipFile(bundle, "w", compression=zipfile.ZIP_DEFLATED) as archive:
        for entry in configured.values():
            source_file = ROOT / entry["content_path"]
            archive.write(source_file, source_file.name)
        archive.write(TEMPLATES / "README.md", "README.md")
        for name in ("subjects.txt", "auth-email-templates.json", "manifest.json"):
            archive.write(OUTPUT / name, name)
    print(f"Prepared {bundle.relative_to(ROOT)}")
    print("No hosted settings changed. No emails sent.")


if __name__ == "__main__":
    main()
