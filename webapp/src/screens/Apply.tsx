import { useEffect, useRef, useState } from "react";
import { useSession } from "../lib/session";
import { addDoc, commit, DbError, forms, getDoc, query, serverTimestamp } from "../lib/db";
import { PRIVATE_PREFIX, uploadCloudinary, uploadPrivate } from "../lib/files";
import { readMembershipDraft, writeMembershipDraft } from "../lib/membershipDraft";
import { go } from "../lib/hooks";
import { text } from "../lib/format";
import { AndroidIcon as I } from "../ui/androidIcons";
import { Face, toast } from "./StudentHome";
import { KHeader, KSection, KState } from "./StudentTabs";
import { KNote, OrgPage } from "./StudentDetails";
import { LegacyJoinSheet, parseLegacy, type Legacy, type Closed } from "./LegacyJoinSheet";
import { accepts, answersJson, fieldError, list, MembershipFields, Modal, normalizedFile, parseForm, restoreAnswers,
  type Answers, type Attachment, type Form, type Prompt, type Requirement } from "./MembershipFields";
import "../apply.css";

const LIMIT = 3;
type Phase = "checking" | "blocked" | "loading" | "form" | "legacy" | "unavailable" | "error";
const reason = (e: unknown, fallback: string) => e instanceof Error && e.message ? e.message : fallback;
const requests = () => go("applications");

export function Apply({ orgId }: { orgId: string }) {
  const { uid, orgs, profile, refresh } = useSession();
  const org = orgs.get(orgId);
  const [name, setName] = useState(org?.name || "Organization");
  const [phase, setPhase] = useState<Phase>("checking");
  const [slow, setSlow] = useState(false);
  const [prompt, setPrompt] = useState<Prompt | null>(null);
  const [form, setForm] = useState<Form | null>(null);
  const [legacy, setLegacy] = useState<Legacy | null>(null);
  const [closed, setClosed] = useState<Closed | null>(null);
  const [detailsFailed, setDetailsFailed] = useState(false);
  const [status, setStatus] = useState("");
  const [feedback, setFeedback] = useState("");
  const [answers, setAnswers] = useState<Answers>({});
  const [files, setFiles] = useState<Record<string, File>>({});
  const [kept, setKept] = useState<Record<string, Attachment>>({});
  const uploaded = useRef(new WeakMap<File, string>());
  const [fileStatus, setFileStatus] = useState<Record<string, string>>({});
  const [note, setNote] = useState("");
  const [errors, setErrors] = useState<Record<string, string>>({});
  const [problem, setProblem] = useState("");
  const [busy, setBusy] = useState("");
  const [edited, setEdited] = useState(false);
  const locked = useRef(false), leaving = useRef(false), generation = useRef(0);
  const fromOrg = useRef(history.state?.joinFromOrg === orgId);
  const entry = useRef({ url: location.href, state: history.state });
  const draftKey = JSON.stringify([uid, orgId]);
  const alive = useRef(true);
  const warnedAboutDraft = useRef(false);

  async function finish(destination?: () => void) {
    if (leaving.current) return;
    leaving.current = true;
    await writeMembershipDraft(draftKey).catch(() => {});
    if (!alive.current) return;
    if (destination) destination();
    else if (fromOrg.current) history.back();
    else location.replace("#/orgs/" + encodeURIComponent(orgId));
  }
  function leave(destination?: () => void) {
    if (locked.current) { toast("Please wait until your application finishes sending."); return; }
    if (!note.trim() && !Object.keys(files).length && !Object.keys(answers).length) { finish(destination); return; }
    setPrompt(phase === "legacy" ? { title: "Discard this application?", message: "Your message and selected files will be removed.",
      cancel: "Keep editing", ok: "Discard", accept: () => finish(destination) } : { title: "Leave this application?", message: "Your answers and chosen files on this screen will be lost.",
      cancel: "Stay", ok: "Leave", accept: () => finish(destination) });
  }
  function dismiss(p: Prompt) { setPrompt(null); p.dismiss?.(); }
  useEffect(() => {
    function navigate() {
      if (leaving.current || location.href === entry.current.url || !alive.current) return;
      if (!prompt && !busy && !edited && !Object.keys(answers).length) return;
      // The router must keep this form mounted while the student decides whether to leave.
      history.pushState(entry.current.state, "", entry.current.url);
      if (prompt) dismiss(prompt); else leave(() => history.back());
    }
    const unload = (e: BeforeUnloadEvent) => { if (!leaving.current && (edited || locked.current)) { e.preventDefault(); e.returnValue = ""; } };
    window.addEventListener("popstate", navigate);
    window.addEventListener("beforeunload", unload);
    return () => { window.removeEventListener("popstate", navigate); window.removeEventListener("beforeunload", unload); };
  });
  useEffect(() => {
    if (phase !== "checking") { setSlow(false); return; }
    const timer = setTimeout(() => setSlow(true), 300);
    return () => clearTimeout(timer);
  }, [phase]);
  useEffect(() => {
    if (phase === "form" && form && edited && !leaving.current) {
      void writeMembershipDraft(draftKey, { definitionId: form.definitionId, version: form.version, googleFormUrl: form.googleFormUrl, answers, files, note }).catch(() => {
        if (!warnedAboutDraft.current && alive.current) toast("Keep this application open. Your browser couldn't save the draft.");
        warnedAboutDraft.current = true;
      });
    }
  }, [phase, form, edited, answers, files, note, draftKey]);

  async function eligibility() {
    const mine = await query("memberships", { where: { studentId: uid } });
    const statuses = new Map(mine.map(d => [text(d.data.organizationId), text(d.data.status).toLowerCase()]));
    const count = [...statuses].filter(([id, s]) => id !== orgId && (s === "approved" || s === "pending")).length;
    const current = mine.find(d => d.path === "memberships/" + uid + "_" + orgId);
    return { status: statuses.get(orgId), count, version: current?.version ?? 0 };
  }
  function blocked(check: Awaited<ReturnType<typeof eligibility>>, inline = false) {
    let message = "", title: string | undefined;
    if (check.status === "approved") message = "You're already a member of " + name + ".";
    else if (check.status === "pending") message = "Your request to " + name + " is still under review.";
    else if (check.count >= LIMIT) {
      if (inline) { setProblem(`You already have ${check.count} active organizations or requests (the limit is ${LIMIT}). Your message and files are still here.`); return true; }
      title = "Organization limit reached";
      message = `You can be a member of, or have requests under review with, up to ${LIMIT} organizations. Withdraw or wait for a decision on an existing request before applying to another.`;
    } else return false;
    setPhase("blocked");
    setPrompt({ title, message, dismiss: () => finish(), ...(check.status === "approved" ? { ok: "OK", accept: () => finish() }
      : { cancel: "Close", ok: "View my requests", accept: () => finish(() => location.replace("#/applications")) }) });
    return true;
  }
  async function availability(v: any, orgName: string): Promise<Closed | null> {
    if (!v) throw new Error("This organization couldn't be found.");
    if (v.recruitmentOpen === false) return { title: "Recruitment is closed", message: orgName + " is not accepting new members right now. Please check again later." };
    const limit = Number(v.recruitmentLimit ?? 0);
    if (limit > 0 && (await query("memberships", { where: { organizationId: orgId, status: "approved" } })).length >= limit)
      return { title: "This organization is full", message: `${orgName} has reached its limit of ${limit} members and is no longer accepting applications.` };
    return null;
  }
  async function loadLegacy(orgName: string, token = generation.current) {
    setDetailsFailed(false); setProblem(""); setPhase("legacy"); setLegacy(null);
    try {
      const doc = await getDoc(`organizations/${orgId}`);
      const currentName = text(doc?.data.orgName) || orgName;
      const unavailable = await availability(doc?.data, currentName);
      if (token !== generation.current) return;
      setName(currentName); setClosed(unavailable); setLegacy(parseLegacy(doc?.data));
    } catch {
      if (token !== generation.current) return;
      setDetailsFailed(true); setProblem("Recruitment details couldn't load, so required documents can't be shown. Try again before applying.");
    }
  }
  async function load(reload = false) {
    const token = ++generation.current;
    setPhase(reload ? "loading" : "checking"); setProblem(""); setErrors({}); setPrompt(null);
    let error = "We couldn't check your current memberships. Check your connection and try again.";
    try {
      if (!reload) {
        const check = await eligibility();
        if (token !== generation.current || blocked(check)) return;
      }
      error = "The application form couldn't load. Check your connection and try again.";
      const reply = await forms({ command: "membership_form", organizationId: orgId });
      if (token !== generation.current) return;
      const orgName = text(reply.organizationName) || name;
      setName(orgName);
      if (!reply.form && !reload) { await loadLegacy(orgName, token); return; }
      if (reply.unavailable || !reply.form) {
        setProblem(text(reply.unavailable) || "This organization no longer uses an online application form. Go back and apply again."); setPhase("unavailable"); return;
      }
      const next = parseForm(reply.form);
      setPhase("loading");
      const previous = reply.existing;
      const reuse = previous?.form?.definitionId === next.definitionId;
      const saved = reload && form ? { ...form, answers, note, files } : await readMembershipDraft(draftKey).catch(() => undefined);
      if (token !== generation.current) return;
      const draft = saved?.definitionId === next.definitionId ? saved : undefined;
      setStatus(text(previous?.status)); setFeedback(text(previous?.feedback));
      setAnswers(restoreAnswers(next, draft?.answers ?? (reuse ? previous.answers : null) ?? {}, draft?.version === next.version && draft.googleFormUrl === next.googleFormUrl));
      setNote(draft?.note ?? (reuse ? text(previous.note) : ""));
      const chosen: Record<string, File> = {}, retained: Record<string, Attachment> = {};
      for (const d of next.documents) {
        const file = draft?.files[d.id];
        if (file && accepts(d, file.name)) chosen[d.id] = file;
        const prior = reuse && list(previous.documents).find(f => f?.requirementId === d.id);
        if (prior && accepts(d, text(prior.fileName)) && (text(prior.url).startsWith(PRIVATE_PREFIX) || text(prior.url).startsWith("https://")))
          retained[d.id] = { requirementId: d.id, fileName: prior.fileName, url: prior.url };
      }
      setFiles(chosen); setKept(retained); setFileStatus({}); setEdited(!!draft); setForm(next); setPhase("form");
    } catch (e) {
      if (token !== generation.current) return;
      if (reload) { setProblem(reason(e, error)); setPhase("error"); }
      else { setPhase("blocked"); setPrompt({ message: error, cancel: "Cancel", dismiss: () => finish(), ok: "Try again", accept: () => void load() }); }
    }
  }
  useEffect(() => {
    alive.current = true; void load();
    return () => { alive.current = false; generation.current++; };
    // The route remounts this component for each account and organization.
  }, []);
  function pick(id: string, file: File) {
    setEdited(true); setFiles(f => ({ ...f, [id]: file })); setFileStatus(s => ({ ...s, [id]: "" }));
    setErrors(e => ({ ...e, [id]: "" }));
    if (legacy?.requirements.every(r => !r.required || r.id === id || files[r.id])) setProblem("");
  }
  function pickPublished(d: Requirement, selected: File) {
    const file = normalizedFile(selected);
    if (!d.formats.length) return toast("This requirement has no accepted file types.");
    if (file.size > 25 * 1024 * 1024) return toast("Choose a file smaller than 25 MB.");
    if (!accepts(d, file.name)) return toast(`"${d.title}" accepts only ${d.formats.join(", ").toUpperCase()} files.`);
    pick(d.id, file);
  }
  const updateNote = (s: string) => { setNote(s); setEdited(true); };
  function review() {
    if (!form || locked.current) return;
    const gaps: Record<string, string> = {}, items: string[] = [];
    for (const f of form.fields) {
      const error = fieldError(f, answers[f.id]);
      if (error) { gaps[f.id] = error; items.push("• Answer: " + error); }
    }
    for (const d of form.documents) if (d.required && !files[d.id] && !kept[d.id]) { gaps[d.id] = d.title; items.push("• Attach: " + d.title); }
    setErrors(gaps);
    if (items.length) {
      const first = Object.keys(gaps)[0];
      setPrompt({ title: "Complete the application", message: items.join("\n"), ok: "Review", accept: () => requestAnimationFrame(() =>
        document.getElementById("item-" + first)?.querySelector<HTMLElement>("input,textarea,button")?.focus()) });
    } else setPrompt({ title: "Submit your application?", cancel: "Cancel", ok: "Submit", accept: () => void submitForm(),
      message: (form.googleFormUrl ? "The President will check your Google Form response before approving membership.\n\n" : "") +
        name + " will review your answers and files. You can't edit them while the application is pending." });
  }
  async function submitForm() {
    if (!form || locked.current) return;
    locked.current = true; setBusy("Submitting…");
    try {
      const queue = form.documents.filter(d => files[d.id] && !uploaded.current.has(files[d.id]));
      for (const [i, d] of queue.entries()) {
        const file = files[d.id];
        setBusy(`Uploading ${i + 1} of ${queue.length}…`); setFileStatus(s => ({ ...s, [d.id]: "Uploading: " + file.name }));
        try { uploaded.current.set(file, await uploadPrivate(file, { purpose: "membership", organizationId: orgId, fileName: file.name })); }
        catch (e) { setFileStatus(s => ({ ...s, [d.id]: "Upload failed. Selected file: " + file.name })); throw new Error("Upload failed: " + reason(e, "Try again.")); }
        if (!alive.current) return;
        setFileStatus(s => ({ ...s, [d.id]: "Uploaded: " + file.name }));
      }
      const documents = form.documents.map(d => files[d.id] ? { requirementId: d.id, fileName: files[d.id].name, url: uploaded.current.get(files[d.id]) } : kept[d.id]).filter(Boolean);
      setBusy("Submitting…");
      await forms({ command: "submit_membership", kind: "", organizationName: "", organizationDescription: "", organizationId: orgId,
        definitionId: form.definitionId, version: form.version, answers: answersJson(form, answers), documents, note: note.trim() });
      if (alive.current) { toast("Application sent to " + name + "."); void refresh(); finish(); }
    } catch (e) {
      if (!alive.current) return;
      if (e instanceof DbError && (e.status === 409 || e.code === "CONFLICT"))
        setPrompt({ title: "The form changed", message: reason(e, "This application form was updated. Review the latest version and submit again."), ok: "Reload Form", accept: () => void load(true), cancel: "Cancel" });
      else toast(reason(e, "Your application couldn't be sent. Try again."));
    } finally { locked.current = false; setBusy(""); }
  }
  async function submitLegacy() {
    if (!legacy || closed || locked.current) return;
    const gaps = legacy.requirements.filter(r => r.required && !files[r.id]);
    if (gaps.length) {
      setErrors(Object.fromEntries(gaps.map(r => [r.id, r.title]))); setProblem("Upload the required documents: " + gaps.map(r => r.title).join(", "));
      document.getElementById("item-" + gaps[0].id)?.querySelector("input")?.focus(); return;
    }
    locked.current = true; setBusy("Send Request"); setProblem("");
    try {
      const unavailable = await availability((await getDoc(`organizations/${orgId}`))?.data, name);
      if (!alive.current) return;
      if (unavailable) { setClosed(unavailable); return; }
      const check = await eligibility();
      if (!alive.current || blocked(check, true)) return;
      const chosen = legacy.requirements.filter(r => files[r.id]);
      const documents = [];
      for (const [i, r] of chosen.entries()) {
        const file = files[r.id]; setBusy(`Uploading ${i}/${chosen.length}`);
        try { documents.push({ requirementId: r.id, title: r.title, fileName: file.name, url: await uploadCloudinary(file, `kayara/applications/${orgId}/${uid}`) }); }
        catch (e) { setProblem("A file couldn't be uploaded (" + reason(e, file.name) + "). Check your connection and send again — your message and files are still selected."); return; }
        if (!alive.current) return;
      }
      const fullName = text(profile?.fullName) || "A student", membershipId = `${uid}_${orgId}`, path = "memberships/" + membershipId;
      await commit([{ op: "set", path, data: { studentId: uid, fullName, organizationId: orgId, organizationName: name,
        shortCode: org?.code ?? "", adviserName: org?.adviser ?? "", status: "pending", applicationNote: note.trim(), submittedDocuments: documents, dateApplied: serverTimestamp() }
      }], [{ path, version: check.version }]);
      void addDoc("notifications", { organizationId: orgId, organizationName: name, title: "New Membership Application", message: `${fullName} applied to join ${name}.`,
        type: "membership_application", recipientRole: "admin", read: false, createdAt: serverTimestamp(), referenceId: membershipId, studentId: uid }).catch(() => {});
      if (alive.current) { toast(`Request sent to ${name}. You'll be notified when it's reviewed.`, ["View my requests", requests]); void refresh(); finish(); }
    } catch { setProblem("Your request wasn't sent. Check your connection and try again — your message and files are still here."); }
    finally { locked.current = false; setBusy(""); }
  }
  const popup = prompt && <Modal title={prompt.title || prompt.message || "Apply to join"} close={() => dismiss(prompt)}>
    {prompt.title && <h2>{prompt.title}</h2>}{prompt.message && <p>{prompt.message}</p>}{prompt.choices}
    <div className="sh-dialog-actions">{prompt.cancel && <button className="muted" onClick={() => dismiss(prompt)}>{prompt.cancel}</button>}
      {prompt.ok && <button onClick={() => { setPrompt(null); prompt.accept?.(); }}>{prompt.ok}</button>}</div></Modal>;
  if (["checking", "blocked", "legacy"].includes(phase)) return <>
    <div inert aria-hidden="true"><OrgPage id={orgId} /></div>
    {phase === "checking" && slow && <p className="join-checking" role="status">Checking whether you can apply…</p>}
    {phase === "legacy" && <LegacyJoinSheet name={name} legacy={legacy} closed={closed} error={problem} busy={busy} note={note} setNote={updateNote}
      retry={detailsFailed ? () => void loadLegacy(name) : undefined} files={files} missing={errors} pick={pick} leave={() => leave()} submit={() => void submitLegacy()} />}
    {popup}</>;
  return <div className="sh-page apply-page">
    <KHeader title="Apply to join" subtitle={name} detail back={() => leave()} />
    {phase === "loading" ? <><p className="apply-loading" role="status">Loading the application form…</p>
      <div className="apply-skeleton" aria-hidden="true"><div className="k-group"><i /><i /><i /></div>
        {[50, 108, 50].map((height, i) => <div key={i}><i style={{ width: i === 1 ? 150 : 120 }} /><i style={{ height }} /></div>)}
        <div className="k-group"><i /><i /></div><i /></div></>
      : phase === "error" ? <KState icon={I.wifiOff} title="This couldn't load" body={problem} action={["Try again", () => void load(true)]} />
      : phase === "unavailable" ? <KState icon={I.info} title="You can't apply right now" body={problem} action={["Back", () => finish()]} />
      : form && <fieldset disabled={!!busy}><div className="k-group apply-identity"><div className="k-identity-row">
        <Face name={name} code={name.split(/\s+/).filter(w => w && !["of", "and", "the", "&"].includes(w.toLowerCase())).slice(0, 3).map(w => w[0]).join("") || "ORG"} id={orgId} size={48} />
        <span><strong>{name}</strong><small>Membership application · version {form.version}</small></span></div>
        <KNote>Your answers and files go to the President of {name}. You're notified when they decide.</KNote></div>
        {feedback && (status === "revision" || status === "rejected") && <KNote warn>{status === "revision" ? "Requested changes" : "Previous decision"}: {feedback}</KNote>}
        <MembershipFields form={form} answers={answers} errors={errors} prompt={setPrompt} pick={pickPublished}
          set={(id, v) => { setEdited(true); setAnswers(a => ({ ...a, [id]: v })); setErrors(e => ({ ...e, [id]: "" })); }}
          fileLabel={id => fileStatus[id] || (files[id] ? "Selected: " + files[id].name : kept[id] ? "Current file: " + kept[id].fileName + ". Choose a new file to replace it." : "No file chosen")} />
        <KSection title="Message to the organization" trailing={<span>Optional</span>} />
        <textarea className="apply-input" rows={3} aria-label="Message to the organization" placeholder="Anything else the reviewer should know" maxLength={2000} value={note} onChange={e => updateNote(e.target.value)} />
        <button className="k-button primary apply-submit" onClick={review}><I.coCheck />{busy || (status === "revision" ? "Resubmit application" : "Submit application")}</button>
        <p className="apply-fine">You can't edit answers after sending. The President can send it back for changes.</p></fieldset>}
    {popup}
  </div>;
}
