"""Verify Edit profile and Profile photo flows on Chrome and WebKit at 360x710 DPR 2."""
import base64
import os
from pathlib import Path
from urllib.parse import urlsplit
from playwright.sync_api import expect, sync_playwright
from mobile_fixture import CORS, ORIGIN, doc, mobile_context, serve_asset

TINY_PNG = base64.b64decode(
    "iVBORw0KGgoAAAANSUhEUgAAAAEAAAABCAYAAAAfFcSJAAAADUlEQVR42mP8z8BQDwAEhQGAhKmMIQAAAABJRU5ErkJggg=="
)

def run(browser, engine):
    context = mobile_context(browser)
    profile = {
        "fullName": "Alex Rivera",
        "studentId": "2026-0142",
        "email": "bal_2026-0142@bisu.edu.ph",
        "course": "BSCS",
        "yearLevel": "3rd Year",
        "gender": "Female",
        "contactNumber": "09171234567",
        "interest": "Robotics, Design",
        "profileImageUrl": "",
    }
    commits, uploads, errors = [], [], []

    def route(r):
        url = urlsplit(r.request.url)
        if serve_asset(r, url):
            return
        if url.hostname == "api.cloudinary.com":
            uploads.append(r.request.url)
            r.fulfill(json={"secure_url": "https://res.cloudinary.com/hq6hiqhq/image/upload/v1/kayara/profiles/tester/avatar.png"}, headers=CORS)
            return
        if url.hostname == "res.cloudinary.com":
            r.fulfill(content_type="image/png", body=TINY_PNG)
            return
        if url.path != "/functions/v1/bbco-data":
            r.abort()
            return
        payload = r.request.post_data_json
        action, req = payload["action"], payload["request"]
        result, status = {}, 200
        if action == "access":
            result = {"hasProfile": True, "emailVerified": True, "profileComplete": True, "onboardingComplete": True}
        elif action == "read":
            key = req.get("collection") or req.get("path")
            data = {
                "users/tester": [doc("users/tester", dict(profile))],
                "organizations": [],
                "memberships": [],
                "notifications": [],
            }
            result = {"documents": data.get(key, [])}
        elif action == "commit":
            commits.append(req)
            for w in req.get("writes", []):
                if w["path"] == "users/tester":
                    profile.update(w.get("data", {}))
            result = {"ok": True}
        r.fulfill(json=result, status=status, headers=CORS)

    context.route("**/*", route)
    page = context.new_page()
    page.on("pageerror", lambda e: errors.append(str(e)))
    page.set_default_timeout(6000)
    shots = Path(os.getenv("TEST_SCREENSHOTS", "")) if os.getenv("TEST_SCREENSHOTS") else None

    def snap(name):
        if shots:
            shots.mkdir(parents=True, exist_ok=True)
            page.screenshot(path=shots / f"{engine}-{name}.png")

    # 1. Profile -> Edit profile
    page.goto(ORIGIN + "/app/#/profile")
    expect(page.get_by_role("heading", name="My profile")).to_be_visible()
    page.get_by_role("button", name="Edit profile").click()
    expect(page.get_by_role("heading", name="Edit profile")).to_be_visible()
    expect(page.get_by_text("Changes are saved only when you tap Save changes.")).to_be_visible()
    expect(page.get_by_label("Full name")).to_have_value("Alex Rivera")
    expect(page.get_by_label("Course")).to_have_value("BSCS")
    expect(page.get_by_label("Year level")).to_have_value("3rd Year")
    expect(page.get_by_label("Contact number")).to_have_value("09171234567")
    expect(page.get_by_label("Interests (optional)")).to_have_value("Robotics, Design")
    assert page.evaluate("document.documentElement.scrollWidth <= innerWidth")
    snap("profile-edit")

    # 2. Required field validation
    page.get_by_label("Full name").fill("   ")
    page.get_by_role("button", name="Save changes").click()
    expect(page.get_by_text("This field is required")).to_be_visible()
    assert len(commits) == 0

    # 3. Gender dialog + save edits
    page.get_by_label("Full name").fill("Alex M. Rivera")
    page.get_by_label("Course").fill("BSIT")
    page.get_by_label("Gender").click()
    expect(page.get_by_role("dialog", name="Gender")).to_be_visible()
    snap("profile-edit-gender")
    page.get_by_role("radio", name="Male", exact=True).click()
    expect(page.get_by_label("Gender")).to_have_text("Male")

    page.get_by_role("button", name="Save changes").click()
    expect(page.get_by_role("heading", name="My profile")).to_be_visible()
    expect(page.get_by_text("Alex M. Rivera")).to_be_visible()
    expect(page.get_by_text("BSIT")).to_be_visible()
    saved = commits[-1]["writes"][0]["data"]
    assert saved == {
        "fullName": "Alex M. Rivera",
        "course": "BSIT",
        "yearLevel": "3rd Year",
        "gender": "Male",
        "contactNumber": "09171234567",
        "interest": "Robotics, Design",
    }
    assert "studentId" not in saved and "email" not in saved

    # 4. Profile avatar -> Profile photo
    page.get_by_role("button", name="Change profile photo").click()
    expect(page.get_by_role("heading", name="Profile photo")).to_be_visible()
    expect(page.get_by_role("button", name="Save photo")).to_be_disabled()
    snap("profile-photo")

    page.locator("input[type='file']").set_input_files({"name": "me.png", "mimeType": "image/png", "buffer": TINY_PNG})
    expect(page.get_by_role("button", name="Save photo")).to_be_enabled()
    page.get_by_role("button", name="Save photo").click()
    expect(page.get_by_role("heading", name="My profile")).to_be_visible()
    assert len(uploads) == 1
    assert profile["profileImageUrl"].startswith("https://res.cloudinary.com/")
    assert not errors, f"Page errors: {errors}"
    context.close()

def main():
    with sync_playwright() as p:
        for engine in ("chromium", "webkit"):
            browser = p.chromium.launch(channel="chrome") if engine == "chromium" else p.webkit.launch()
            try:
                run(browser, engine)
            finally:
                browser.close()
            print(f"{engine}: edit profile and profile photo passed", flush=True)

if __name__ == "__main__":
    main()
