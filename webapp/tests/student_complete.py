"""Verify all remaining Student UI flows on Chrome and WebKit at 360x710 DPR 2:
Home (Coming up, Forms, Memberships, Campus feed chips), Smart Match, Start/Resubmit Org,
Student ID & details, My QR, and Settings (+ Change password)."""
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
    state = {"commits": [], "uploads": [], "joined_count": 2}
    errors = []

    profile = {
        "fullName": "Alex Rivera",
        "firstName": "Alex",
        "studentId": "2026-0142",
        "email": "bal_2026-0142@bisu.edu.ph",
        "course": "BSCS",
        "yearLevel": "3rd Year",
        "gender": "Female",
        "contactNumber": "09171234567",
        "role": "student",
    }
    orgs = [
        doc("organizations/tech", {
            "orgName": "Computer Science Society",
            "shortCode": "CSS",
            "organizationCategory": "Academic",
            "description": "Programming, coding, software projects and technology workshops.",
            "recruitmentOpen": True,
            "memberCount": 58,
        }),
        doc("organizations/arts", {
            "orgName": "Campus Arts Guild",
            "shortCode": "CAG",
            "organizationCategory": "Culture",
            "description": "Creative arts, dance and music events.",
            "recruitmentOpen": False,
            "memberCount": 24,
        }),
    ]
    rejected_req = doc("adminApplications/rej-1", {
        "uid": "tester",
        "organizationName": "Robotics Club",
        "organizationDescription": "Hands-on robotics projects.",
        "status": "rejected",
        "rejectionReason": "Please clarify adviser nominee.",
        "createdAt": 1_795_000_000_000,
    })

    def route(r):
        url = urlsplit(r.request.url)
        if serve_asset(r, url):
            return
        if url.hostname == "api.cloudinary.com":
            state["uploads"].append(r.request.url)
            r.fulfill(json={"secure_url": "https://res.cloudinary.com/hq6hiqhq/raw/upload/v1/doc.pdf"}, headers=CORS)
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
            memberships = [
                doc("memberships/m1", {"studentId": "tester", "organizationId": "tech", "organizationName": "Computer Science Society", "status": "approved"}),
                doc("memberships/m2", {"studentId": "tester", "organizationId": "arts", "organizationName": "Campus Arts Guild", "status": "approved"}),
            ][: state["joined_count"]]
            events = [
                doc("events/e1", {
                    "organizationId": "tech", "title": "Hackathon Orientation",
                    "date": "December 20, 2026", "time": "9:00 AM", "venue": "IT Lab 1", "createdAt": 2000,
                })
            ] if req.get("filters", {}).get("organizationId") == "tech" else []
            data = {
                "users/tester": [doc("users/tester", profile)],
                "organizations": orgs,
                "organizations/tech": [orgs[0]],
                "organizations/arts": [orgs[1]],
                "memberships": memberships,
                "events": events,
                "posts": [
                    doc("posts/p1", {"organizationId": "tech", "organizationName": "Computer Science Society", "posterName": "CSS", "posterRole": "ADMIN", "textContent": "Hackathon registration is open!", "createdAt": 2000}),
                    doc("posts/p2", {"organizationId": "", "organizationName": "", "posterName": "Coordinator", "posterRole": "coordinator", "textContent": "Campus assembly on Friday.", "createdAt": 3000}),
                ],
                "adminApplications": [rejected_req],
                "adminApplications/rej-1": [rejected_req],
                "notifications": [],
                "organizationFolders": [],
                "organizationDocuments": [],
                "renewalRequirements": [],
            }
            result = {"documents": data.get(key, [])}
        elif action == "commit":
            state["commits"].append(req)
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

    # 1. Student Home: Coming up, Forms chooser, Memberships, Campus feed chips
    page.goto(ORIGIN + "/app/#/home")
    expect(page.get_by_role("heading", name="Coming up")).to_be_visible()
    expect(page.get_by_text("Hackathon Orientation")).to_be_visible()
    snap("home-coming-up")

    page.get_by_role("button", name="Forms").click()
    expect(page.get_by_role("dialog", name="Choose an organization")).to_be_visible()
    page.get_by_role("dialog", name="Choose an organization").get_by_role("button", name="Computer Science Society").click()
    expect(page.get_by_role("heading", name="Documents", exact=True)).to_be_visible()

    page.goto(ORIGIN + "/app/#/home")
    page.get_by_role("button", name="See All →").first.click()
    expect(page.get_by_role("heading", name="Memberships")).to_be_visible()
    expect(page.get_by_text("Computer Science Society")).to_be_visible()

    page.goto(ORIGIN + "/app/#/feed")
    expect(page.get_by_role("tab", name="Campus")).to_be_visible()
    page.get_by_role("tab", name="Campus").click()
    expect(page.get_by_text("Campus assembly on Friday.")).to_be_visible()
    expect(page.get_by_text("Hackathon registration is open!")).to_have_count(0)

    # 2. Orgs -> Smart Match ("Find an organization for me")
    page.goto(ORIGIN + "/app/#/orgs")
    page.get_by_role("button", name="Find an organization for me. AI picks based on your interests.").click()
    expect(page.get_by_role("dialog", name="Find my organization")).to_be_visible()
    expect(page.get_by_text("Powered by Univia AI")).to_be_visible()
    expect(page.get_by_text("1 selected")).to_be_visible()
    page.get_by_role("button", name="Find my matches").click()
    expect(page.get_by_text("Top matches for you")).to_be_visible()
    expect(page.get_by_text("Keyword matches")).to_be_visible()
    expect(page.get_by_role("button", name="View organization, Computer Science Society")).to_be_visible()
    snap("smart-match")
    page.get_by_role("button", name="View organization, Computer Science Society").click()
    expect(page.get_by_role("heading", name="Organization")).to_be_visible()

    # 3. Start a new organization + validation + 5 file uploads + Resubmit rejected request
    page.goto(ORIGIN + "/app/#/orgs/new")
    expect(page.get_by_role("heading", name="New organization")).to_be_visible()
    expect(page.get_by_text("0 of 5 attached")).to_be_visible()
    snap("org-request")
    page.get_by_label("Organization name").fill("Computer Science Society")
    page.get_by_label("Description").fill("Duplicate check.")
    page.get_by_role("button", name="Send to Coordinator").click()
    expect(page.get_by_text("An organization already uses this name. Choose another name.")).to_be_visible()

    page.get_by_label("Organization name").fill("AI Builders Club")
    page.get_by_label("Description").fill("Student AI study group.")
    page.get_by_role("button", name="Send to Coordinator").click()
    expect(page.get_by_text("Attach Police Clearance of Lead Organizer.")).to_be_visible()

    doc_labels = [
        "Police Clearance of Lead Organizer",
        "Proposed Constitution and By-Laws",
        "List of Members (Minimum of 30 Members)",
        "Names of Two (2) Nominees for Organization Adviser",
        "Annual Work Plan of Activities",
    ]
    for idx, lbl in enumerate(doc_labels):
        page.get_by_role("button", name=f"Attach {lbl}").click()
        page.locator("input[type='file']").set_input_files({"name": f"doc{idx + 1}.pdf", "mimeType": "application/pdf", "buffer": b"%PDF-1.4"})
    expect(page.get_by_text("5 of 5 attached")).to_be_visible()
    page.get_by_role("button", name="Send to Coordinator").click()
    expect(page.get_by_text("Request sent.")).to_be_visible()
    assert len(state["uploads"]) == 5
    assert state["commits"][-1]["writes"][0]["data"]["organizationName"] == "AI Builders Club"

    # Rejected org request -> Edit and resubmit
    page.goto(ORIGIN + "/app/#/applications")
    page.get_by_role("button", name="Robotics Club").click()
    page.get_by_role("button", name="Edit and resubmit").click()
    expect(page.get_by_role("heading", name="Resubmit request")).to_be_visible()
    expect(page.get_by_label("Organization name")).to_have_value("Robotics Club")

    # 4. Profile -> Student ID & details -> Student ID popup -> My QR -> Settings -> Change password
    page.goto(ORIGIN + "/app/#/profile")
    page.get_by_role("button", name="Student ID & details").click()
    expect(page.get_by_role("heading", name="Student ID & details")).to_be_visible()
    expect(page.get_by_text("bal_2026-0142@bisu.edu.ph")).to_be_visible()
    snap("profile-details")

    page.get_by_role("button", name="Student ID", exact=True).click()
    expect(page.get_by_role("dialog", name="Student ID")).to_be_visible()
    expect(page.get_by_text("Student ID: 2026-0142")).to_be_visible()
    page.get_by_role("button", name="OK").click()

    page.get_by_role("button", name="My QR").click()
    expect(page.get_by_role("heading", name="My QR")).to_be_visible()
    expect(page.get_by_text("Generated from your student details")).to_be_visible()
    expect(page.locator(".pe-qr-box img")).to_have_attribute("src", "data:image/png;base64," + page.locator(".pe-qr-box img").get_attribute("src").split("base64,")[1])
    snap("profile-qr")

    page.locator("input[type='file']").set_input_files({"name": "qr.png", "mimeType": "image/png", "buffer": TINY_PNG})
    expect(page.get_by_text("Your QR image is saved")).to_be_visible()
    page.get_by_role("button", name="Generate my QR").click()
    expect(page.get_by_text("Generated from your student details")).to_be_visible()

    page.goto(ORIGIN + "/app/#/profile")
    page.get_by_role("button", name="Settings").click()
    expect(page.get_by_role("heading", name="Settings", exact=True)).to_be_visible()
    expect(page.get_by_text("We'll email a reset link to bal_2026-0142@bisu.edu.ph")).to_be_visible()
    snap("profile-settings")

    page.get_by_role("button", name="Change password").click()
    expect(page.get_by_role("heading", name="Change password")).to_be_visible()
    expect(page.get_by_label("Account email")).to_have_value("bal_2026-0142@bisu.edu.ph")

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
            print(f"{engine}: complete student UI flows passed", flush=True)

if __name__ == "__main__":
    main()
