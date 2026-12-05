import type { ReactNode } from "react";
import { text } from "../lib/format";
import { AndroidIcon as I } from "../ui/androidIcons";
import { FilePicker, list, Modal } from "./MembershipFields";

export function parseLegacy(v: any) {
  return { info: text(v?.recruitmentInfo),
    files: list(v?.recruitmentFiles).filter(f => /^https?:\/\//i.test(text(f?.url))).map(f => ({ name: text(f.name) || "File", url: text(f.url) })),
    requirements: list(v?.recruitmentRequirements).filter(r => text(r?.id) && text(r?.title)).map(r => ({ id: text(r.id), title: text(r.title), required: r.required !== false })) };
}
export type Legacy = ReturnType<typeof parseLegacy>;
export type Closed = { title: string; message: string };
export function LegacyJoinSheet({ name, legacy, closed, error, retry, busy, note, setNote, files, missing, pick, leave, submit, children }: {
  name: string; legacy: Legacy | null; closed: Closed | null; error: string; retry?: () => void; busy: string; note: string; setNote: (s: string) => void;
  files: Record<string, File>; missing: Record<string, string>; pick: (id: string, file: File) => void; leave: () => void; submit: () => void; children?: ReactNode;
}) {
  return <Modal sheet title={"Join " + name} close={leave}>
    <span className="join-handle" aria-hidden="true" />
    <div className="join-scroll"><h2>Join {name}</h2><p>Send your request. The organization admin will review it.</p>
      {closed ? <div className="join-closed"><I.joinAlert /><div><b>{closed.title}</b><p>{closed.message}</p></div></div> : <>
        {legacy && (legacy.info || legacy.files.length > 0) && <section className="join-info"><h3><I.joinInfo />What this organization needs</h3>
          {legacy.info && <p>{legacy.info}</p>}<div className="join-links">{legacy.files.map(f => <a key={f.url} href={f.url} target="_blank" rel="noreferrer"><I.navDocument />{f.name}</a>)}</div></section>}
        {!!legacy?.requirements.length && <section><h3 className="join-label">YOUR DOCUMENTS</h3><p>Upload the files this organization asks for.</p>
          {legacy.requirements.map(r => <div className="join-slot" key={r.id} id={"item-" + r.id}><div><b>{r.title}</b><span className={r.required ? "required" : ""}>{r.required ? "REQUIRED" : "OPTIONAL"}</span></div>
            <div><small className={missing[r.id] ? "apply-error" : ""} aria-live="polite">{files[r.id]?.name || (missing[r.id] ? "Required — choose a file" : "No file selected")}</small>
              <FilePicker label={files[r.id] ? "Change" : "Upload"} accept="image/*,.pdf,.doc,.docx,.ppt,.pptx,.xls,.xlsx,.txt"
                description={files[r.id] ? "Change file for " + r.title : "Upload: " + r.title} onPick={file => { if (!busy) pick(r.id, file); }} /></div></div>)}</section>}
        <label className="join-label" htmlFor="join-message">MESSAGE (OPTIONAL)</label>
        <textarea id="join-message" value={note} disabled={!!busy} placeholder="Tell the admin why you want to join..." onChange={e => setNote(e.target.value)} /></>}
    </div>
    {error && <p className="join-error" role="alert">{error}</p>}
    <div className="join-actions"><button className="k-button" onClick={leave} disabled={!!busy}>{closed ? "Close" : "Cancel"}</button>
      <button className="k-button primary" onClick={retry ?? submit} disabled={!!busy || !!closed || (!legacy && !retry)}>
        {closed ? "Not available" : retry ? "Try again" : busy || "Send Request"}</button></div>{children}
  </Modal>;
}
