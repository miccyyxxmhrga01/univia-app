"""Check the student's read-only library. All data, file downloads and denied requests are fixtures."""
import os
import re
from pathlib import Path
from urllib.parse import urlsplit
from playwright.sync_api import expect, sync_playwright
from mobile_fixture import CORS, ORIGIN, doc, mobile_context, serve_asset

ORG = {"orgName": "Campus Arts Society", "documentsFolderName": "Documents 2026–2027", "applicationId": "packet"}
FOLDERS = [doc("organizationFolders/reports", {"name": "Annual reports"}),
           doc("organizationFolders/may", {"name": "May / June", "parentId": "reports"})]
FILES = [doc("organizationDocuments/older", {"fileName": "Budget.csv", "createdAt": 1000, "fileSize": "Unknown size"}),
         doc("organizationDocuments/new", {"fileName": "Minutes.pdf", "createdAt": 2000, "fileSize": "135 KB",
             "fileUrl": "storage://univia-documents/fixture/minutes.pdf", "signing": {"required": [{"userId": "tester", "status": "pending"}]}}),
         doc("organizationDocuments/legacy", {"folderName": "Archive / 2025", "fileName": "Poster.png", "documentUrl": "https://files.example.test/poster.png"}),
         doc("organizationDocuments/copy", {"folderId": "reports", "fileName": "Annual report.docx"})]
RENEWALS = [doc("renewalRequirements/" + str(n), {"academicYear": "2026–2027", "requirementName": title, "requirementNumber": n,
            "status": "approved", "fileName": "form.pdf"}) for n, title in [(2, "Officers"), (1, "Constitution")]]
APP = {"status": "approved", "documentUrl": "https://files.example.test/original.pdf"}

def run(browser, engine):
    context = mobile_context(browser)
    state = {"approved": True, "offline": False, "deny_packet": False, "empty": False}
    reads, downloads, writes, errors = [], [], [], []
    def route(r):
        url = urlsplit(r.request.url)
        if serve_asset(r, url):
            return
        if url.hostname == "files.example.test" or url.path.startswith("/storage/v1/object/sign/fixture/"):
            r.fulfill(content_type="text/html", body="Fixture document")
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
            reads.append(key)
            org = {"orgName": ORG["orgName"]} if state["empty"] else ORG
            data = {"organizations": [doc("organizations/arts", org)], "organizations/arts": [doc("organizations/arts", org)],
                    "memberships": [doc("memberships/tester_arts", {"organizationId": "arts", "status": "approved" if state["approved"] else "pending"})],
                    "adminApplications/packet": [doc("adminApplications/packet", APP)],
                    "organizationFolders": FOLDERS, "organizationDocuments": FILES, "renewalRequirements": RENEWALS}
            if key == "organizationFolders" and state["offline"]:
                result, status = {"error": "Offline"}, 503
            elif key == "adminApplications/packet" and state["deny_packet"]:
                result, status = {"error": "Permission denied"}, 403
            else:
                rows = data.get(key, [])
                if key in ("organizationFolders", "organizationDocuments", "renewalRequirements"):
                    assert req["filters"] == {"organizationId": "arts"}
                    if state["empty"]:
                        rows = []
                result = {"documents": rows}
        elif action == "storage" and req.get("command") == "download":
            downloads.append(req["ref"])
            result = {"url": "https://" + url.netloc + "/storage/v1/object/sign/fixture/minutes.pdf"}
        elif action != "registration_config":
            writes.append(action)
            status = 403
        r.fulfill(json=result, status=status, headers=CORS)
    context.route("**/*", route)
    page = context.new_page()
    page.on("pageerror", lambda e: errors.append(str(e)))
    page.set_default_timeout(6000)
    org_url = ORIGIN + "/app/#/orgs/arts"
    def button(name):
        return page.get_by_role("button", name=name)
    def heading(name):
        return page.get_by_role("heading", name=name, exact=True)
    def refresh():
        page.evaluate("document.dispatchEvent(new Event('visibilitychange'))")
    def open_file(name, url):
        with context.expect_page() as opened:
            button(name).click()
        popup = opened.value
        expect(popup).to_have_url(url)
        popup.close()
        page.bring_to_front()
    page.goto(org_url)
    button("Forms and requirements").click()
    expect(heading("Documents")).to_be_visible()
    expect(page.get_by_text("4 folders · 2 files")).to_be_visible()
    expect(page.get_by_text("Your signature", exact=True)).to_be_visible()
    expect(page.locator(".sh-dock, .k-decision")).to_have_count(0)
    assert [s.splitlines()[0] for s in page.locator(".k-row-body").all_inner_texts()] == [
        "Annual reports", "Archive / 2025", "Documents 2026–2027", "Organization Requirements", "Minutes.pdf", "Budget.csv"]
    assert page.locator(".k-row").first.bounding_box()["height"] == 64
    assert page.evaluate("document.documentElement.scrollWidth <= innerWidth")
    if folder := os.getenv("LIBRARY_SCREENSHOTS"):
        page.screenshot(path=Path(folder) / (engine + "-documents.png"))
    button("Annual reports").click()
    expect(page.get_by_text("Documents › Annual reports")).to_be_visible()
    button("May / June").click()
    expect(heading("This folder is empty")).to_be_visible()
    expect(page.get_by_text("Documents › Annual reports › May / June")).to_be_visible()
    page.reload()
    button("Back").click()
    expect(heading("Annual reports")).to_be_visible()
    page.go_back()
    expect(heading("Documents")).to_be_visible()
    button("Organization Requirements").click()
    open_file("Submitted document", "https://files.example.test/original.pdf")
    button("Back").click()
    button("Documents 2026–2027").click()
    expect(page.get_by_text("Reviewed", exact=True)).to_have_count(2)
    assert page.locator(".k-row-body strong").all_text_contents() == ["1. Constitution", "2. Officers"]
    button("Back").click()
    button("Archive / 2025").click()
    open_file("Poster.png", "https://files.example.test/poster.png")
    button("Back").click()
    open_file("Minutes.pdf", re.compile("/storage/v1/object/sign/fixture/minutes.pdf$"))
    assert downloads == ["storage://univia-documents/fixture/minutes.pdf"]
    button("Budget.csv").click()
    expect(page.get_by_text("This document doesn't have a file link.")).to_be_visible()
    state["offline"] = True
    page.reload()
    expect(page.get_by_text("Couldn't refresh (Offline). Showing the last saved list.")).to_be_visible()
    expect(button("Annual reports")).to_be_visible()
    state.update(offline=False, deny_packet=True)
    button("Try again").click()
    expect(page.get_by_text("3 folders · 2 files")).to_be_visible()
    expect(button("Organization Requirements")).to_have_count(0)
    state["empty"] = True
    refresh()
    expect(heading("No documents yet")).to_be_visible()
    button("Back").click()
    expect(page).to_have_url(org_url)
    page.wait_for_load_state("networkidle")
    state["approved"] = False
    reads.clear()
    page.goto("about:blank")
    page.goto(org_url + "/forms/reports")
    expect(page).to_have_url(org_url)
    expect(button("Forms and requirements")).to_have_count(0)
    assert "organizationFolders" not in reads
    assert not writes and not errors, (writes, errors)
    context.close()
    print(engine + ": student folders, downloads, cache, permissions and navigation passed", flush=True)

if __name__ == "__main__":
    with sync_playwright() as driver:
        for engine in ("chromium", "webkit"):
            browser = driver.chromium.launch(channel="chrome") if engine == "chromium" else driver.webkit.launch()
            try:
                run(browser, engine)
            finally:
                browser.close()
