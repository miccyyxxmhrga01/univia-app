"""Verify Events & Activities, Officers chat, and Officer workspace on the built mobile web app."""
import os
from pathlib import Path
from urllib.parse import urlsplit
from playwright.sync_api import expect, sync_playwright
from mobile_fixture import CORS, ORIGIN, doc, mobile_context, serve_asset

ORG = {
    "orgName": "Campus Student Government",
    "shortCode": "CSG",
    "organizationCategory": "Governance",
    "currentAcademicYear": "2026-2027",
    "adminUid": "pres-1",
    "memberCount": 42,
    "description": "Official student government of BISU Balilihan.",
}
PROFILE = {
    "fullName": "Alex Rivera",
    "firstName": "Alex",
    "studentId": "2026-0142",
    "email": "bal_2026-0142@bisu.edu.ph",
    "course": "BSCS",
    "yearLevel": "3rd Year",
}
EVENTS = [
    doc("events/ev-1", {
        "eventId": "ev-1", "organizationId": "csg", "organizationName": "Campus Student Government",
        "title": "General Assembly", "date": "December 10, 2026", "time": "2:00 PM",
        "venue": "BISU Audio-Visual Hall", "description": "Semester kickoff and budget briefing.",
        "createdBy": "pres-1", "status": "upcoming", "createdAt": 2000,
    }),
]
NOW_MS = 1_796_000_000_000
DOCS = [
    doc("organizationDocuments/doc-review", {
        "organizationId": "csg", "fileName": "Budget Proposal.pdf", "documentCategory": "Reports",
        "academicYear": "2026-2027", "updatedAt": NOW_MS - 3_600_000,
        "reviewing": {
            "requestId": "req-1", "requestedAt": NOW_MS - 7_200_000, "dueAt": NOW_MS + 86_400_000,
            "description": "Please check line items for Q1 activities.",
            "required": [{"userId": "tester", "position": "Senator", "term": "2026-2027", "status": "pending"}],
        },
    }),
    doc("renewalRequirements/doc-sign", {
        "organizationId": "csg", "requirementName": "Annual Renewal Packet.pdf",
        "academicYear": "2026-2027", "updatedAt": NOW_MS - 7_200_000,
        "reviewing": {
            "requestId": "req-2", "requestedAt": NOW_MS - 10_000_000,
            "required": [{"userId": "other", "position": "Secretary", "term": "2026-2027", "status": "pending"}],
        },
        "signing": {
            "requestedAt": NOW_MS - 5_000_000, "dueAt": NOW_MS + 172_800_000,
            "required": [{"kind": "officer", "userId": "tester", "position": "Senator", "term": "2026-2027", "status": "pending"}],
        },
    }),
    doc("organizationDocuments/doc-done", {
        "organizationId": "csg", "fileName": "Minutes Nov 2026.pdf", "documentCategory": "Activity",
        "academicYear": "2026-2027", "updatedAt": NOW_MS - 86_400_000,
        "signing": {
            "requestedAt": NOW_MS - 172_800_000,
            "required": [{"kind": "officer", "userId": "tester", "position": "Senator", "term": "2026-2027", "status": "signed", "signedAt": NOW_MS - 86_400_000}],
        },
    }),
]

def run(browser, engine):
    context = mobile_context(browser)
    state = {"president": False, "events": list(EVENTS), "workflow": [], "commits": []}
    errors = []

    def route(r):
        url = urlsplit(r.request.url)
        if serve_asset(r, url):
            return
        if url.path != "/functions/v1/bbco-data":
            r.abort()
            return
        payload = r.request.post_data_json
        action, req = payload["action"], payload["request"]
        result, status = {}, 200
        if action == "access":
            result = {
                "hasProfile": True, "emailVerified": True, "profileComplete": True, "onboardingComplete": True,
                "organizations": [{"id": "csg", "name": ORG["orgName"]}] if state["president"] else [],
                "officerOrganizations": [{"id": "csg", "name": ORG["orgName"]}],
            }
        elif action == "read":
            key = req.get("collection") or req.get("path")
            members = [
                doc("memberships/tester_csg", {
                    "studentId": "tester", "organizationId": "csg", "organizationName": ORG["orgName"],
                    "fullName": PROFILE["fullName"], "status": "approved", "role": "officer",
                    "position": "Senator", "officerTerm": "2026-2027",
                }),
                doc("memberships/member2_csg", {
                    "studentId": "member2", "organizationId": "csg", "organizationName": ORG["orgName"],
                    "fullName": "Jamie Cruz", "status": "approved", "role": "member",
                }),
            ]
            data = {
                "users/tester": [doc("users/tester", PROFILE)],
                "organizations": [doc("organizations/csg", ORG)],
                "organizations/csg": [doc("organizations/csg", ORG)],
                "memberships": members,
                "events": state["events"],
                "organizationDocuments": [d for d in DOCS if d["path"].startswith("organizationDocuments/")],
                "renewalRequirements": [d for d in DOCS if d["path"].startswith("renewalRequirements/")],
                "notifications": [],
                "chats/officers_csg/messages": [
                    doc("chats/officers_csg/messages/m1", {
                        "senderId": "pres-1", "senderName": "CSG President", "senderRole": "ADMIN",
                        "text": "Welcome officers! Agenda is ready.", "createdAt": NOW_MS - 60_000,
                    })
                ],
                "chats/officers_csg/readers": [],
            }
            result = {"documents": data.get(key, [])}
        elif action == "commit":
            state["commits"].append(req)
            for w in req.get("writes", []):
                if w["op"] == "set" and w["path"].startswith("events/"):
                    state["events"].append(doc(w["path"], w["data"]))
                elif w["op"] == "delete" and w["path"].startswith("events/"):
                    state["events"] = [e for e in state["events"] if e["path"] != w["path"]]
            result = {"ok": True}
        elif action == "org_workflow":
            state["workflow"].append(req)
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

    # 1. Org page -> Events and activities
    page.goto(ORIGIN + "/app/#/orgs/csg")
    expect(page.get_by_role("button", name="Officer workspace")).to_be_visible()
    expect(page.get_by_role("button", name="Officers chat")).to_be_visible()
    page.get_by_role("button", name="General Assembly").click()
    expect(page.get_by_text("Activities", exact=True)).to_be_visible()
    expect(page.get_by_text("General Assembly")).to_be_visible()
    expect(page.get_by_text("December 10, 2026 · 2:00 PM")).to_be_visible()
    expect(page.get_by_role("button", name="Create event")).to_have_count(0)
    assert page.evaluate("document.documentElement.scrollWidth <= innerWidth")
    snap("events")

    # 2. Org page -> Officers chat
    page.goto(ORIGIN + "/app/#/orgs/csg")
    page.get_by_role("button", name="Officers chat").click()
    expect(page.get_by_text("Officers only", exact=True)).to_be_visible()
    expect(page.get_by_placeholder("Message officers…")).to_be_visible()
    expect(page.get_by_text("2 officers")).to_be_visible()
    expect(page.get_by_text("Welcome officers! Agenda is ready.")).to_be_visible()
    snap("officers-chat")

    # 3. Officer workspace -> Home, Tasks, Task detail + review_document, Documents, History, Messages, Profile, Settings
    page.goto(ORIGIN + "/app/#/orgs/csg")
    page.get_by_role("button", name="Officer workspace").click()
    expect(page.get_by_text("Your assignment")).to_be_visible()
    expect(page.get_by_text("Needs your action")).to_be_visible()
    expect(page.get_by_text("Budget Proposal.pdf", exact=True)).to_be_visible()
    expect(page.locator(".sh-dock")).to_be_visible()
    assert page.evaluate("document.documentElement.scrollWidth <= innerWidth")
    snap("officer-home")

    # Role switcher chip on Officer Home
    page.get_by_role("button", name="Workspace role: Senator · CSG. Switch workspace role").click()
    expect(page.get_by_role("menuitemradio", name="Student · Student Home")).to_be_visible()
    page.locator(".sh-role-scrim").click(position={"x": 10, "y": 10})

    # Tasks tab
    page.locator(".sh-dock").get_by_role("link", name="Tasks").click()
    expect(page.get_by_role("heading", name="My tasks")).to_be_visible()
    expect(page.get_by_role("tab", name="All, 3")).to_be_visible()
    expect(page.get_by_role("tab", name="To sign, 1")).to_be_visible()
    expect(page.get_by_role("tab", name="For review, 1")).to_be_visible()
    expect(page.get_by_role("tab", name="Done, 1")).to_be_visible()
    snap("officer-tasks")

    # Task detail (forReview) -> dock hidden, decision bar shown, Request changes validation + Approve workflow
    page.get_by_role("button", name="Budget Proposal.pdf").click()
    expect(page.get_by_role("heading", name="Task")).to_be_visible()
    expect(page.locator(".sh-dock")).to_have_count(0)
    expect(page.locator(".k-decision")).to_be_visible()
    snap("officer-task-review")

    page.get_by_role("button", name="Request changes").click()
    page.locator(".k-sheet").get_by_role("button", name="Request changes").click()
    expect(page.get_by_text("Add a reason before continuing.")).to_be_visible()
    page.get_by_placeholder("Explain what to fix").fill("Update line 4 total.")
    page.locator(".k-sheet").get_by_role("button", name="Request changes").click()
    assert state["workflow"][-1] == {
        "command": "review_document", "path": "organizationDocuments/doc-review",
        "requestId": "req-1", "decision": "rejected", "remarks": "Update line 4 total.",
    }

    page.get_by_role("button", name="Approve").click()
    page.get_by_role("button", name="Mark reviewed").click()
    assert state["workflow"][-1] == {
        "command": "review_document", "path": "organizationDocuments/doc-review",
        "requestId": "req-1", "decision": "reviewed", "remarks": "",
    }

    # Blocked Sign task -> button disabled & warning note visible
    page.goto(ORIGIN + "/app/#/officer/csg/task/renewalRequirements/doc-sign")
    expect(page.get_by_text("You can sign after the required reviews are recorded.")).to_be_visible()
    expect(page.get_by_role("button", name="Sign document")).to_be_disabled()

    # Documents & History
    page.goto(ORIGIN + "/app/#/officer/csg/documents")
    expect(page.get_by_role("heading", name="Documents")).to_be_visible()
    expect(page.get_by_text("Your review", exact=True)).to_be_visible()
    snap("officer-documents")
    page.get_by_role("button", name="Document history").click()
    expect(page.get_by_role("heading", name="Document history")).to_be_visible()
    expect(page.get_by_text("You signed a document")).to_be_visible()

    # Messages tab
    page.goto(ORIGIN + "/app/#/officer/csg/messages")
    expect(page.get_by_role("button", name="Officers & management")).to_be_visible()
    expect(page.get_by_role("button", name="Members")).to_be_visible()

    # Profile & Settings (dock hidden)
    page.goto(ORIGIN + "/app/#/officer/csg/profile")
    expect(page.get_by_role("heading", name="My profile")).to_be_visible()
    expect(page.locator(".sh-dock")).to_have_count(0)
    expect(page.get_by_text("Access level")).to_be_visible()
    snap("officer-profile")
    page.get_by_role("button", name="Settings").click()
    expect(page.get_by_role("heading", name="Settings", exact=True)).to_be_visible()
    expect(page.get_by_text("BISU Balilihan Campus")).to_be_visible()

    # 4. President Create Event flow + validation
    state["president"] = True
    page.goto(ORIGIN + "/app/#/orgs/csg/events")
    # Refresh session access by reloading
    page.reload()
    expect(page.get_by_role("button", name="Create event")).to_be_visible()
    page.get_by_role("button", name="Create event").click()
    expect(page.get_by_role("heading", name="Create Event")).to_be_visible()
    page.get_by_role("button", name="Create Event").click()
    expect(page.get_by_text("Enter an event title.")).to_be_visible()
    expect(page.get_by_text("Select a date.")).to_be_visible()
    expect(page.get_by_text("Select a time.")).to_be_visible()
    expect(page.get_by_text("Enter the venue.")).to_be_visible()
    page.evaluate("window.scrollTo(0, 0)")
    snap("create-event")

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
            print(f"{engine}: events, officers chat, and officer workspace passed", flush=True)

if __name__ == "__main__":
    main()
