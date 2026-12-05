"""Run against the built web/app with Python Playwright. Every browser request is served from disk or a fixture."""
import os
from pathlib import Path
from urllib.parse import urlsplit
from playwright.sync_api import expect, sync_playwright
from mobile_fixture import CORS, ORIGIN, doc, mobile_context, serve_asset

NAME = "Campus Arts Society"
ORG = {"orgName": NAME, "shortCode": "CAS", "recruitmentInfo": "Include a sample of your work.",
       "recruitmentRequirements": [{"id": "work", "title": "Work sample", "required": True}]}
GOOGLE = "google_form_submitted"
FORM = {"definitionId": "arts", "version": 2, "title": "Artist application", "description": "Tell us about your work.",
        "schema": {"fields": [{"id": "why", "label": "Why would you like to join?", "type": "paragraph"},
                              {"id": "year", "label": "Year", "type": "number", "min": 1, "max": 5},
                              {"id": "medium", "label": "Medium", "type": "dropdown", "options": ["Paint", "Clay"], "required": False},
                              {"id": GOOGLE, "label": "I have submitted the Google Form for this application.", "type": "consent"}],
                   "documents": [{"id": "work", "title": "Work sample", "formats": ["pdf"], "signatories": ["Adviser"]}],
                   "googleFormUrl": "https://forms.gle/example"}}
ATTACHMENT = {"requirementId": "work", "fileName": "sample.pdf", "url": "storage://univia-documents/old/sample.pdf"}
EXISTING = {"status": "revision", "feedback": "Update your answer.", "form": {"definitionId": "arts"},
            "answers": {"why": "Painting", "year": 2, GOOGLE: True}, "documents": [ATTACHMENT], "note": "Previous note"}

def run(browser, engine):
    context = mobile_context(browser)
    state = {"mode": "revision", "version": 2}
    calls, errors = [], []
    page = context.new_page()
    page.set_default_timeout(7000)
    page.on("pageerror", lambda e: errors.append(str(e)))
    def route(r):
        url = urlsplit(r.request.url)
        if serve_asset(r, url):
            return
        if url.path != "/functions/v1/bbco-data":
            if url.path.startswith("/storage/v1/object/upload/sign/") and r.request.method == "PUT":
                calls.append(("put", {})); r.fulfill(json={}, headers=CORS); return
            if url.hostname == "api.cloudinary.com":
                calls.append(("upload_legacy", {})); r.fulfill(json={"secure_url":"https://example.org/sample.pdf"}, headers=CORS); return
            r.abort(); return
        data = r.request.post_data_json
        action, req = data["action"], data["request"]
        calls.append((req.get("command", action), req))
        result, status = {}, 200
        if action == "access":
            result = {"hasProfile": True, "emailVerified": True, "profileComplete": True, "onboardingComplete": True}
        elif action == "read":
            m = state["mode"]
            org = dict(ORG, recruitmentOpen=(m != "closed"))
            rows = []
            if req.get("path") == "organizations/arts" or req.get("collection") == "organizations":
                rows = [doc("organizations/arts", org)]
            elif req.get("path") == "users/tester":
                rows = [doc("users/tester", {"fullName":"Sample Student"})]
            elif req.get("collection") == "memberships":
                if m == "limit":
                    rows = [doc("memberships/tester_" + str(i), {"organizationId":str(i),"status":"pending"}) for i in range(3)]
                elif m in ("revision", "approved", "pending"):
                    rows = [doc("memberships/tester_arts", {"organizationId":"arts","status":m})]
            result = {"documents": rows}
        elif req.get("command") == "membership_form":
            result = {"organizationName":NAME, "form":None if state["mode"] in ("legacy", "closed") else dict(FORM, version=state["version"]),
                      "existing":EXISTING if state["mode"] == "revision" else None}
        elif req.get("command") == "submit_membership" and state.pop("conflict", False):
            state["version"] += 1
            result, status = {"error":"Review the updated form.", "code":"40001"}, 409
        elif req.get("command") == "submit_membership" and state.pop("retry", False):
            result, status = {"error":"Please try again."}, 503
        elif req.get("command") == "upload":
            result = {"ref":"storage://univia-documents/new/sample.pdf",
                      "uploadUrl":"https://" + url.netloc + "/storage/v1/object/upload/sign/fake"}
        r.fulfill(status=status, json=result, headers=CORS)
    context.route("**/*", route)
    def open_apply(mode, direct=False):
        state["mode"] = mode
        page.goto("about:blank")
        page.goto(ORIGIN + "/app/#/orgs/arts" + ("/apply" if direct else ""))
        if not direct:
            page.get_by_role("button", name="Update application" if mode == "revision" else "Apply to join", exact=True).click()
    def button(label):
        return page.get_by_role("button", name=label, exact=True)
    def screenshot(label):
        if folder := os.getenv("APPLY_SCREENSHOTS"):
            page.screenshot(path=Path(folder) / (engine + "-" + label + ".png"))
    open_apply("revision")
    expect(page.get_by_text("Requested changes: Update your answer.")).to_be_visible()
    expect(page.get_by_label("Why would you like to join? (required)")).to_have_value("Painting")
    expect(page.get_by_text("Current file: sample.pdf.", exact=False)).to_be_visible()
    google = page.get_by_role("checkbox")
    expect(google).not_to_be_checked()
    screenshot("published")
    button("Resubmit application").click()
    expect(page.get_by_role("dialog", name="Complete the application")).to_be_visible()
    button("Review").click()
    google.check()
    page.get_by_label("Message to the organization", exact=True).fill("Changed note")
    state["conflict"] = True
    button("Resubmit application").click(); button("Submit").click()
    expect(page.get_by_role("dialog", name="The form changed")).to_be_visible()
    button("Reload Form").click()
    expect(page.get_by_text("Membership application · version 3")).to_be_visible()
    expect(google).not_to_be_checked()
    expect(page.get_by_label("Message to the organization", exact=True)).to_have_value("Changed note")
    google.check(); button("Resubmit application").click(); button("Submit").click()
    expect(page).to_have_url(ORIGIN + "/app/#/orgs/arts")
    sent = [req for action, req in calls if action == "submit_membership"][-1]
    assert sent["version"] == 3 and sent["answers"]["year"] == 2 and sent["documents"] == [ATTACHMENT]
    assert not any(k == "upload" for k, _ in calls)

    # Dismiss, reload and replace an attachment, then verify the draft and its removal.
    open_apply("published")
    page.get_by_label("Why would you like to join? (required)").fill("Sculpture")
    page.get_by_label("Choose a file for Work sample").set_input_files({"name":"sample.pdf","mimeType":"application/pdf","buffer":b"sample"})
    expect(page.get_by_text("Selected: sample.pdf")).to_be_visible()
    page.go_back()
    expect(page.get_by_role("dialog", name="Leave this application?")).to_be_visible()
    button("Stay").click()
    page.reload()
    expect(page.get_by_label("Why would you like to join? (required)")).to_have_value("Sculpture")
    expect(page.get_by_text("Selected: sample.pdf")).to_be_visible()
    button("Back").click(); button("Leave").click()
    expect(page).to_have_url(ORIGIN + "/app/#/orgs/arts")

    open_apply("published")
    why = page.get_by_label("Why would you like to join? (required)")
    expect(why).to_have_value("")
    why.fill("Printmaking")
    year = page.get_by_label("Year (required)", exact=True)
    year.fill("7"); button("Submit application").click()
    expect(page.get_by_role("dialog").get_by_text("Year (at most 5)", exact=False)).to_be_visible()
    button("Review").click(); year.fill("3")
    button("Medium (optional)").click()
    page.get_by_role("radio", name="Clay").click()
    expect(button("Medium (optional)")).to_have_text("Clay")
    google.check()
    page.get_by_label("Choose a file for Work sample").set_input_files({"name":"sample.pdf","mimeType":"application/pdf","buffer":b"sample"})
    state["retry"] = True
    button("Submit application").click(); button("Submit").click()
    expect(page.get_by_text("Please try again.", exact=True)).to_be_visible()
    button("Submit application").click(); button("Submit").click()
    expect(page).to_have_url(ORIGIN + "/app/#/orgs/arts")
    assert sum(k == "put" for k, _ in calls) == 1
    sent = [req for k, req in calls if k == "submit_membership"][-1]
    assert sent["answers"]["medium"] == "Clay" and sent["documents"][0]["url"] == "storage://univia-documents/new/sample.pdf"

    for mode, message in [("approved", "You're already a member"), ("pending", "is still under review"), ("limit", "Organization limit reached")]:
        calls.clear()
        open_apply(mode, direct=True)
        expect(page.get_by_role("dialog").get_by_text(message, exact=False)).to_be_visible()
        assert not any(k == "membership_form" for k, _ in calls)
        page.get_by_role("dialog").get_by_role("button", name="OK" if mode == "approved" else "View my requests").click()
        expect(page).to_have_url(ORIGIN + "/app/#/" + ("orgs/arts" if mode == "approved" else "applications"))

    open_apply("closed", direct=True)
    expect(button("Not available")).to_be_disabled()
    expect(page.get_by_text("Recruitment is closed")).to_be_visible()
    button("Close").click()
    expect(page).to_have_url(ORIGIN + "/app/#/orgs/arts")
    open_apply("legacy")
    sheet = page.get_by_role("dialog", name="Join " + NAME)
    expect(sheet).to_be_visible()
    screenshot("legacy")
    button("Send Request").click()
    expect(sheet.get_by_text("Required — choose a file")).to_be_visible()
    page.get_by_label("MESSAGE (OPTIONAL)", exact=True).fill("Sample note")
    button("Cancel").click()
    expect(page.get_by_role("dialog", name="Discard this application?")).to_be_visible()
    button("Keep editing").click()
    page.get_by_label("Upload: Work sample").set_input_files({"name":"sample.pdf","mimeType":"application/pdf","buffer":b"sample"})
    button("Send Request").click()
    expect(page).to_have_url(ORIGIN + "/app/#/orgs/arts")
    button("View my requests").click()
    expect(page).to_have_url(ORIGIN + "/app/#/applications")
    writes = [w for k, req in calls if k == "commit" for w in req["writes"]]
    assert [w["data"]["applicationNote"] for w in writes if w["path"] == "memberships/tester_arts"] == ["Sample note"]
    assert sum(w["path"].startswith("notifications/") for w in writes) == 1
    assert not errors, errors
    context.close()
    print(engine + ": published, revision, conflict, draft, eligibility, closed and legacy flows passed", flush=True)

if __name__ == "__main__":
    with sync_playwright() as driver:
        for engine in ("chromium", "webkit"):
            browser = driver.chromium.launch(channel="chrome") if engine == "chromium" else driver.webkit.launch()
            try:
                run(browser, engine)
            finally:
                browser.close()
