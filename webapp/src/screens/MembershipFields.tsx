import { useEffect, useRef, type ReactNode } from "react";
import { text } from "../lib/format";
import { openFile } from "../lib/files";
import { AndroidIcon as I } from "../ui/androidIcons";
import { toast } from "./StudentHome";

export const CONFIRMATION = "google_form_submitted";
export type Field = { id: string; label: string; type: string; required: boolean; help: string; options: string[]; min?: number; max?: number; maxLength?: number };
export type Requirement = { id: string; title: string; required: boolean; description: string; formats: string[]; signatories: string[] };
export type Answer = string | string[] | boolean;
export type Answers = Record<string, Answer>;
export type Attachment = { requirementId: string; fileName: string; url: string };
export const list = (v: unknown): any[] => Array.isArray(v) ? v : [];
const strings = (v: unknown) => list(v).map(text).filter(Boolean);
const num = (v: unknown) => typeof v === "number" && Number.isFinite(v) ? v : undefined;

export function parseForm(raw: any) {
  const s = raw.schema ?? {};
  const fields: Field[] = list(s.fields).filter(f => f?.id && ["short_text", "paragraph", "number", "date", "dropdown", "multiple_choice", "checkboxes", "consent"].includes(f.type))
    .map(f => ({ id: text(f.id), type: f.type, label: text(f.label), help: text(f.help), required: f.required !== false,
      options: strings(f.options), min: num(f.min), max: num(f.max), maxLength: num(f.maxLength) }));
  const documents: Requirement[] = list(s.documents).filter(d => d?.id).map(d => ({ id: text(d.id), title: text(d.title), description: text(d.description),
    required: d.required !== false, formats: strings(d.formats), signatories: strings(d.signatories) }));
  return { definitionId: text(raw.definitionId), version: Number(raw.version), title: text(raw.title), description: text(raw.description), instructions: text(s.instructions),
    fields, documents, resources: list(s.resources).filter(r => r?.url).map(r => ({ fileName: text(r.fileName), url: text(r.url) })),
    googleFormUrl: text(s.googleFormUrl), opensAt: text(s.settings?.opensAt), deadline: text(s.settings?.deadline) };
}
export type Form = ReturnType<typeof parseForm>;
const googleResponder = /^https:\/\/(?:forms\.gle\/[A-Za-z0-9_-]+|docs\.google\.com\/forms\/(?:u\/\d+\/)?d\/(?:e\/)?[A-Za-z0-9_-]+\/viewform)\/?(?:\?[^\s#]*)?$/;
function validGoogle(url: string) {
  return url.length <= 2048 && googleResponder.test(url) && !/[;\u0000-\u001f\u007f]|[?&](?:edit2|edit_requested)(?:=|&|$)|[?&][^=&?]*%/i.test(url);
}
export function accepts(r: Requirement, fileName: string) {
  const ext = /\.([a-z0-9]{1,8})$/i.exec(fileName)?.[1]?.toLowerCase();
  return !!ext && r.formats.includes(ext === "jpeg" ? "jpg" : ext);
}
const extensions: Record<string, string> = {
  "application/pdf": "pdf", "application/msword": "doc", "application/vnd.openxmlformats-officedocument.wordprocessingml.document": "docx",
  "application/vnd.ms-excel": "xls", "application/vnd.openxmlformats-officedocument.spreadsheetml.sheet": "xlsx",
  "application/vnd.ms-powerpoint": "ppt", "application/vnd.openxmlformats-officedocument.presentationml.presentation": "pptx",
  "image/jpeg": "jpg", "image/jpg": "jpg", "image/pjpeg": "jpg", "image/png": "png", "text/plain": "txt",
};
export function normalizedFile(file: File) {
  let name = file.name.trim().replace(/[\\/:*?"<>|\u0000-\u001f\u007f]/g, "_").slice(0, 200) || "document";
  if (!/\.[a-z0-9]{1,8}$/i.test(name) && extensions[file.type]) name += "." + extensions[file.type];
  return name === file.name ? file : new File([file], name, { type: file.type, lastModified: file.lastModified });
}
export function restoreAnswers(form: Form, raw: Record<string, unknown>, confirm: boolean): Answers {
  const result: Answers = {};
  for (const f of form.fields) {
    const value = raw[f.id];
    if (value == null || (f.id === CONFIRMATION && !confirm)) continue;
    if (f.type === "consent") { if (value === true) result[f.id] = true; }
    else if (f.type === "checkboxes") result[f.id] = f.options.filter(o => Array.isArray(value) && value.includes(o));
    else if (["multiple_choice", "dropdown"].includes(f.type)) { if (f.options.includes(String(value))) result[f.id] = String(value); }
    else if (typeof value === "string" || typeof value === "number") result[f.id] = String(value).slice(0, f.maxLength ?? (f.type === "paragraph" ? 5000 : 500));
  }
  return result;
}
export function fieldError(f: Field, v?: Answer) {
  const empty = !v || (typeof v === "string" ? !v.trim() : Array.isArray(v) && !v.length);
  if (empty) return f.required ? f.label + " is required." : "";
  if (f.type === "number") {
    const n = Number(v);
    if (!Number.isFinite(n)) return f.label + " (enter a number)";
    if (f.min != null && n < f.min) return f.label + " (at least " + f.min + ")";
    if (f.max != null && n > f.max) return f.label + " (at most " + f.max + ")";
  }
  return "";
}
export function answersJson(form: Form, answers: Answers) {
  const out: Record<string, unknown> = {};
  for (const f of form.fields) {
    const v = answers[f.id];
    if (typeof v === "string" && v.trim()) out[f.id] = f.type === "number" ? Number(v) : v.trim();
    else if (v === true || (Array.isArray(v) && v.length)) out[f.id] = v;
  }
  return out;
}
function dateLabel(value: string) {
  const d = new Date(value + "T12:00:00");
  return Number.isNaN(d.getTime()) ? value : d.toLocaleDateString("en-US", { month: "short", day: "numeric", year: "numeric" });
}

export function Modal({ title, children, close, sheet = false }: { title: string; children: ReactNode; close: () => void; sheet?: boolean }) {
  const ref = useRef<HTMLDialogElement>(null);
  useEffect(() => {
    const node = ref.current!;
    node.showModal();
    return () => node.close();
  }, []);
  return <dialog ref={ref} autoFocus aria-label={title} className={sheet ? "join-sheet" : "sh-dialog apply-dialog"}
    onCancel={e => { e.preventDefault(); close(); }} onClick={e => { if (!sheet && e.target === e.currentTarget) {
      const r = e.currentTarget.getBoundingClientRect();
      if (e.clientX < r.left || e.clientX > r.right || e.clientY < r.top || e.clientY > r.bottom) close();
    } }}>{children}</dialog>;
}

export type Prompt = { title?: string; message?: string; ok?: string; accept?: () => void; cancel?: string; dismiss?: () => void; choices?: ReactNode };

export function FilePicker({ label, accept, description, onPick }: { label: string; accept: string; description: string; onPick: (f: File) => void }) {
  return <label className="apply-picker k-button">{label}<input type="file" accept={accept} aria-label={description} onChange={e => {
    const file = e.currentTarget.files?.[0];
    if (file) onPick(file);
    e.currentTarget.value = "";
  }} /></label>;
}

function FieldInput({ f, value, error, set, prompt }: { f: Field; value?: Answer; error?: string; set: (v: Answer) => void; prompt: (p: Prompt | null) => void }) {
  const title = f.label + (f.required ? " (required)" : " (optional)");
  const val = typeof value === "string" ? value : "";
  const attrs = { id: "q-" + f.id, "aria-label": title, "aria-invalid": !!error, "aria-describedby": error ? "err-" + f.id : undefined };
  let control;
  switch (f.type) {
    case "paragraph": control = <textarea {...attrs} className="apply-input" rows={3} maxLength={f.maxLength ?? 5000} value={val} placeholder="Your answer" onChange={e => set(e.target.value)} />; break;
    case "date": control = <label className="k-button apply-picker">{val ? dateLabel(val) : "Choose date"}<input {...attrs} type="date" value={val} onChange={e => set(e.target.value)} /></label>; break;
    case "dropdown": control = <button {...attrs} className="k-button" onClick={() => prompt({ title: f.label, cancel: "Cancel",
      choices: <div className="apply-options">{f.options.map(o => <label key={o}><input type="radio" name={f.id} defaultChecked={val === o} onClick={() => { set(o); prompt(null); }} />{o}</label>)}</div> })}>{val || "Choose an option"}</button>; break;
    case "multiple_choice":
    case "checkboxes": {
      const multi = f.type === "checkboxes";
      const selected = Array.isArray(value) ? value : [];
      control = <div className="apply-options" role={multi ? "group" : "radiogroup"} aria-label={title}>{f.options.map(o =>
        <label key={o}><input type={multi ? "checkbox" : "radio"} name={f.id} checked={multi ? selected.includes(o) : val === o}
          onChange={e => set(multi ? (e.target.checked ? [...selected, o] : selected.filter(x => x !== o)) : o)} />{o}</label>)}</div>;
      break;
    }
    case "consent": control = <label className="apply-option"><input {...attrs} type="checkbox" checked={value === true} onChange={e => set(e.target.checked)} />{title}</label>; break;
    default: {
      const numeric = f.type === "number";
      const bounds = [f.min != null && "Min " + f.min, f.max != null && "Max " + f.max].filter(Boolean).join("  ·  ");
      control = <input {...attrs} className="apply-input" type="text" inputMode={numeric ? "decimal" : "text"} maxLength={f.maxLength ?? 500}
        placeholder={numeric ? bounds || "Enter a number" : "Your answer"} value={val} onChange={e => set(e.target.value)} />;
    }
  }
  return <div className="k-group apply-panel" id={"item-" + f.id}>
    {f.id !== CONFIRMATION && <label htmlFor={attrs.id} className="apply-question">{title}</label>}
    {f.help && <p className="apply-help">{f.help}</p>}{control}
    {error && <p className="apply-error" id={"err-" + f.id} role="alert">{error}</p>}
  </div>;
}

function openResource(ref: string) {
  void openFile(ref).then(opened => { if (!opened) toast("This file couldn't be opened."); });
}

export function MembershipFields({ form, answers, set, errors, prompt, fileLabel, pick }: {
  form: Form; answers: Answers; set: (id: string, v: Answer) => void; errors: Record<string, string>; prompt: (p: Prompt | null) => void;
  fileLabel: (id: string) => string; pick: (d: Requirement, f: File) => void;
}) {
  const opens = form.opensAt && dateLabel(form.opensAt), due = form.deadline && dateLabel(form.deadline);
  const availability = opens && due ? "Open " + opens + " – " + due : opens ? "Opens " + opens : due ? "Due " + due : "";
  return <>
    <section className="k-group apply-panel apply-intro"><h2>{form.title || "Untitled form"}</h2>
      {form.description && <p>{form.description}</p>}{availability && <span className="apply-availability">{availability}</span>}
      {form.instructions && <p className="apply-instructions">{form.instructions}</p>}</section>
    {form.googleFormUrl && <><h2 className="apply-heading">Organization Google Form</h2>
      <p className="apply-copy">Complete the President's Google Form, then return here to confirm and send your membership request. The President checks your response before approving.</p>
      {validGoogle(form.googleFormUrl) ? <a className="k-button apply-google" href={form.googleFormUrl} target="_blank" rel="noreferrer">Open Google Form</a> :
        <button className="k-button apply-google" disabled>Open Google Form</button>}</>}
    {!!form.resources.length && <h2 className="apply-heading">Templates &amp; Reference Documents</h2>}
    {form.resources.map(r => <button className="k-group apply-resource" key={r.url} onClick={() => openResource(r.url)}><I.navDocument />
      <span><b>{r.fileName}</b><small>Open or download document</small></span><I.rowArrow /></button>)}
    {!!form.fields.length && <h2 className="apply-heading">Questions</h2>}
    {form.fields.map(f => <FieldInput key={f.id} f={f} value={answers[f.id]} error={errors[f.id]} set={v => set(f.id, v)} prompt={prompt} />)}
    {!!form.documents.length && <h2 className="apply-heading">Documents</h2>}
    {form.documents.map(d => <div key={d.id} className="k-group apply-panel" id={"item-" + d.id}>
      <strong>{d.title}{d.required ? " (required)" : " (optional)"}</strong>
      {d.description && <p className="apply-help">{d.description}</p>}
      <p className="apply-formats">Accepted: {d.formats.join(", ").toUpperCase()}</p>
      {!!d.signatories.length && <p>Must be signed by: {d.signatories.join(", ")}</p>}
      <p className="apply-file-status" aria-live="polite">{fileLabel(d.id)}</p>
      <FilePicker label="Choose File" accept={d.formats.flatMap(f => f === "jpg" ? [".jpg", ".jpeg"] : ["." + f]).join(",")}
        description={"Choose a file for " + d.title} onPick={f => pick(d, f)} />
    </div>)}
    {(!!form.fields.length || !!form.documents.length) && <p className="apply-copy">* Required</p>}
  </>;
}
