import { useEffect, useRef, useState, type FormEvent } from "react";
import { useSession } from "../lib/session";
import { commit, getDoc, serverTimestamp } from "../lib/db";
import { uploadCloudinary } from "../lib/files";
import { go } from "../lib/hooks";
import { text } from "../lib/format";
import { AndroidIcon as I } from "../ui/androidIcons";
import { toast } from "./StudentHome";
import { KGroup, KHeader, KRow, KSection, KTile } from "./StudentTabs";
import "../orgRequest.css";

/*
 * Exact copy of Android OrganizationApplicationActivity + OrganizationApplicationModel.
 * Route: #/orgs/new (new request) or #/orgs/new/<id> (edit & resubmit a rejected request).
 */

const DOC_KEYS = [
  "police_clearance_lead_organizer",
  "proposed_constitution_bylaws",
  "list_of_members",
  "adviser_nominees",
  "annual_work_plan",
] as const;

const DOC_LABELS = [
  "Police Clearance of Lead Organizer",
  "Proposed Constitution and By-Laws",
  "List of Members (Minimum of 30 Members)",
  "Names of Two (2) Nominees for Organization Adviser",
  "Annual Work Plan of Activities",
] as const;

type UploadedDoc = { key: string; label: string; fileName: string; url: string; publicId: string };

export function OrgRequestPage({ resubmitId = "" }: { resubmitId?: string }) {
  const { uid, user, orgs } = useSession();
  const editing = !!resubmitId;
  const applicationId = useRef(resubmitId || crypto.randomUUID());

  const [orgName, setOrgName] = useState("");
  const [description, setDescription] = useState("");
  const [files, setFiles] = useState<(File | null)[]>([null, null, null, null, null]);
  const [names, setNames] = useState<string[]>(["", "", "", "", ""]);
  const [uploaded, setUploaded] = useState<(UploadedDoc | null)[]>([null, null, null, null, null]);
  const [errors, setErrors] = useState<{ name?: string; description?: string }>({});
  const [status, setStatus] = useState<{ busy: boolean; message: string; failed: boolean }>({ busy: false, message: "", failed: false });
  const [slot, setSlot] = useState(0);
  const picker = useRef<HTMLInputElement>(null);

  // Hydrate name/description when editing & resubmitting a rejected request.
  useEffect(() => {
    if (!resubmitId) return;
    applicationId.current = resubmitId;
    let live = true;
    void getDoc(`adminApplications/${resubmitId}`).then((d) => {
      if (!live || !d) return;
      setOrgName((prev) => prev || text(d.data.organizationName));
      setDescription((prev) => prev || text(d.data.organizationDescription));
    }).catch(() => undefined);
    return () => { live = false; };
  }, [resubmitId]);

  const existingNames = new Set([...orgs.values()].map((o) => o.name.trim().toLowerCase()).filter(Boolean));
  const attachedCount = names.reduce((n, label, i) => n + (label || uploaded[i] ? 1 : 0), 0);
  const back = () => (history.length > 1 ? history.back() : go("applications"));

  function pickFor(index: number) {
    if (status.busy) return;
    setSlot(index);
    picker.current?.click();
  }

  function onFilePicked(list: FileList | null) {
    const picked = list?.[0];
    if (!picked) return;
    setFiles((prev) => prev.map((f, i) => (i === slot ? picked : f)));
    setNames((prev) => prev.map((n, i) => (i === slot ? picked.name : n)));
    setUploaded((prev) => prev.map((u, i) => (i === slot ? null : u)));
    setStatus((s) => (s.failed ? { busy: false, message: "", failed: false } : s));
  }

  async function submit(e: FormEvent) {
    e.preventDefault();
    if (status.busy) return;
    const n = orgName.trim();
    const d = description.trim();
    const nextErr: { name?: string; description?: string } = {};
    if (!n) nextErr.name = "Enter the organization's name.";
    else if (existingNames.has(n.toLowerCase())) nextErr.name = "An organization already uses this name. Choose another name.";
    if (!d) nextErr.description = "Describe the organization.";
    setErrors(nextErr);
    if (nextErr.name || nextErr.description) return;

    const missing = DOC_LABELS.findIndex((_, i) => !uploaded[i] && !files[i]);
    if (missing >= 0) {
      setStatus({ busy: false, message: `Attach ${DOC_LABELS[missing]}.`, failed: true });
      return;
    }
    if (!uid) {
      setStatus({ busy: false, message: "Please sign in again.", failed: true });
      return;
    }

    setStatus({ busy: true, message: "Checking your account…", failed: false });
    try {
      const profileDoc = await getDoc(`users/${uid}`);
      const role = text(profileDoc?.data.role);
      if (!profileDoc || !["student", "admin"].includes(role)) {
        setStatus({ busy: false, message: "A registered Student account is required.", failed: true });
        return;
      }

      const docs = uploaded.slice();
      for (let i = 0; i < 5; i++) {
        if (docs[i]) continue;
        const file = files[i];
        if (!file) {
          setStatus({ busy: false, message: `Attach ${DOC_LABELS[i]}.`, failed: true });
          return;
        }
        setStatus({ busy: true, message: `Uploading document ${i + 1} of 5…`, failed: false });
        const publicId = `${applicationId.current}_${DOC_KEYS[i]}_${crypto.randomUUID()}`;
        let url = "";
        try {
          url = await uploadCloudinary(file, "kayara/admin_applications", publicId);
        } catch {
          setUploaded(docs);
          setStatus({ busy: false, message: `${DOC_LABELS[i]} could not upload. Check your connection and retry.`, failed: true });
          return;
        }
        if (!url) {
          setUploaded(docs);
          setStatus({ busy: false, message: "The upload did not return a document URL. Try again.", failed: true });
          return;
        }
        docs[i] = { key: DOC_KEYS[i], label: DOC_LABELS[i], fileName: names[i] || file.name, url, publicId };
        setUploaded(docs.slice());
      }

      setStatus({ busy: true, message: "Saving application…", failed: false });
      const path = `adminApplications/${applicationId.current}`;
      const previous = await getDoc(path);
      if (previous && !(text(previous.data.uid) === uid && text(previous.data.status) === "rejected")) {
        setStatus({ busy: false, message: "This application has already been submitted or reviewed. Return to your applications.", failed: true });
        return;
      }
      const completed = docs.filter((x): x is UploadedDoc => !!x);
      const payload: Record<string, unknown> = {
        applicationId: applicationId.current,
        uid,
        fullName: text(profileDoc.data.fullName),
        username: text(profileDoc.data.username),
        email: user?.email ?? text(profileDoc.data.email),
        organizationName: n,
        organizationDescription: d,
        organizationId: "",
        documents: completed,
        documentUrl: completed[0]?.url ?? "",
        documentPublicId: completed[0]?.publicId ?? "",
        role: "admin",
        status: "pending",
        rejectionReason: "",
        updatedAt: serverTimestamp(),
        createdAt: previous?.data.createdAt ?? serverTimestamp(),
      };
      await commit(
        [{ op: "set", path, data: payload }],
        [{ path, version: previous?.version ?? 0 }],
      );
      toast("Request sent. The Coordinator will review it; if approved, you become its President.");
      back();
    } catch (err) {
      setStatus({ busy: false, message: err instanceof Error && err.message ? err.message : "Unable to save the application. Try again.", failed: true });
    }
  }

  return (
    <div className="orq-shell">
      <div className="orq-page">
        <KHeader title={editing ? "Resubmit request" : "New organization"}
          subtitle="Request a new campus organization. The Coordinator reviews it. If approved, you become its President."
          back={back} detail />

        <div className="k-card orq-steps">
          <div className="orq-step">
            <span className="orq-step-dot now" aria-hidden="true"><I.clock /></span>
            <span className="orq-step-copy"><strong>You send the details</strong><span>Name, description and five required documents</span></span>
          </div>
          <div className="orq-step">
            <span className="orq-step-dot todo" aria-hidden="true"><I.dashed /></span>
            <span className="orq-step-copy"><strong>The Coordinator reviews</strong><span>You&apos;re notified of the decision in Requests</span></span>
          </div>
          <div className="orq-step">
            <span className="orq-step-dot todo" aria-hidden="true"><I.dashed /></span>
            <span className="orq-step-copy"><strong>You become its President</strong><span>The President workspace opens from your Profile</span></span>
          </div>
        </div>

        <form onSubmit={(e) => void submit(e)} noValidate>
          <div className="k-card orq-card">
            <div className="pe-field-wrap">
              <label className="pe-field-label" htmlFor="orq-name">Organization name</label>
              <input id="orq-name" className={errors.name ? "pe-input pe-invalid" : "pe-input"} value={orgName}
                maxLength={150} placeholder="e.g. Robotics and Automation Club"
                onChange={(e) => { setOrgName(e.target.value); if (errors.name) setErrors((x) => ({ ...x, name: undefined })); }} />
              {errors.name && <p className="pe-field-err" role="alert">{errors.name}</p>}
            </div>

            <div className="pe-field-wrap" style={{ marginBottom: 0 }}>
              <label className="pe-field-label" htmlFor="orq-desc">Description</label>
              <textarea id="orq-desc" className={errors.description ? "pe-input orq-textarea pe-invalid" : "pe-input orq-textarea"} value={description}
                maxLength={2000} placeholder="What it does and who it's for"
                onChange={(e) => { setDescription(e.target.value); if (errors.description) setErrors((x) => ({ ...x, description: undefined })); }} />
              {errors.description && <p className="pe-field-err" role="alert">{errors.description}</p>}
              <p className="orq-field-note">Shown on the organization&apos;s profile.</p>
            </div>
          </div>

          <KSection title="Required documents" trailing={<span className="orq-counter">{attachedCount} of {DOC_LABELS.length} attached</span>} />
          <input ref={picker} type="file" accept="application/pdf,image/*,.doc,.docx,application/msword,application/vnd.openxmlformats-officedocument.wordprocessingml.document"
            className="pe-file-input" onChange={(e) => { onFilePicked(e.target.files); e.target.value = ""; }} />
          <KGroup gap={12}>
            {DOC_LABELS.map((label, i) => {
              const attached = !!(names[i] || uploaded[i]);
              return (
                <KRow key={DOC_KEYS[i]} chevron={false}
                  lead={attached ? <KTile icon={I.coCheck} tone="green" /> : <KTile icon={I.paperclip} tone="slate" />}
                  title={label}
                  meta={attached ? (names[i] || "Attached") : "PDF, image or Word file · Required"}
                  trail={
                    <button type="button" className="k-button orq-attach-btn" disabled={status.busy}
                      aria-label={`${attached ? "Replace" : "Attach"} ${label}`} onClick={() => pickFor(i)}>
                      {attached ? "Replace" : "Attach"}
                    </button>
                  } />
              );
            })}
          </KGroup>

          {status.message && <p className={status.failed ? "orq-status bad" : "orq-status"} role="status">{status.message}</p>}

          <button type="submit" className="k-button primary orq-submit" disabled={status.busy}>
            <I.coCheck />{status.busy ? (status.message || "Sending…") : "Send to Coordinator"}
          </button>
          <p className="orq-fine">Files upload when you send. If one fails, you can retry without losing the others.</p>
        </form>
      </div>
    </div>
  );
}
