import { useEffect, useState } from "react";
import { DbError } from "../lib/db";
import { cachedLibrary, cacheLibrary, documentCacheKey, loadDocumentLibrary, type LibraryFile } from "../lib/documentLibrary";
import { openFile, PRIVATE_PREFIX } from "../lib/files";
import { dateLabel } from "../lib/format";
import { go } from "../lib/hooks";
import { latestMembership, useSession } from "../lib/session";
import { AndroidIcon as I } from "../ui/androidIcons";
import { KNote } from "./StudentDetails";
import { toast } from "./StudentHome";
import { KGroup, KHeader, KPill, KRow, KSection, KState, KTile } from "./StudentTabs";
import "../library.css";

const count = (n: number, word: string) => n + " " + word + (n === 1 ? "" : "s");
const badgeTypes: Record<string, [string, string]> = {
  pdf: ["PDF", "rose"], doc: ["DOC", "blue"], docx: ["DOC", "blue"],
  xls: ["XLS", "green"], xlsx: ["XLS", "green"], csv: ["XLS", "green"], ppt: ["PPT", "orange"], pptx: ["PPT", "orange"],
  jpg: ["IMG", "violet"], jpeg: ["IMG", "violet"], png: ["IMG", "violet"], gif: ["IMG", "violet"], webp: ["IMG", "violet"], heic: ["IMG", "violet"], txt: ["TXT", "slate"],
};
function FileBadge({ file }: { file: LibraryFile }) {
  const ext = [file.name, file.detail, file.ref].map(s => /\.([a-z0-9]{1,5})$/i.exec(s.split(/[?#]/, 1)[0])?.[1]?.toLowerCase()).find(Boolean);
  const badge = ext && badgeTypes[ext];
  return badge ? <span className={"k-tile library-type " + badge[1]} aria-hidden="true">{badge[0]}</span> : <KTile icon={I.file} tone="slate" />;
}
function statusTone(label: string) {
  switch (label) {
    case "Signed": case "Reviewed": return "ok";
    case "Review Rejected": return "bad";
    case "Archived": return "muted";
    default: return "violet";
  }
}
async function openDocument(ref: string) {
  if (!ref) return toast("This document doesn't have a file link.");
  if (!ref.startsWith("https://") && !ref.startsWith(PRIVATE_PREFIX)) return toast("This file link is unavailable.");
  if (!await openFile(ref)) toast("This document couldn't be opened.");
}
function Loading() {
  return <><p className="apply-loading" role="status">Loading documents…</p>
    <div className="library-skeleton" aria-hidden="true">{[5, 1].map(n => <KGroup key={n} gap={n === 5 ? 14 : 0}>
      {Array.from({ length: n }, (_, i) => <div className="library-placeholder" key={i}><i /><span><i /><i /></span><i /></div>)}
    </KGroup>)}</div></>;
}

/** The student's Membership row opens RequirementsFragment at the root and FolderDocumentsActivity below it. */
export function StudentDocuments({ orgId, path }: { orgId: string; path: string[] }) {
  const { uid, memberships } = useSession();
  const approved = latestMembership(memberships, orgId)?.status === "approved";
  const cacheKey = documentCacheKey(uid, orgId);
  const [library, setLibrary] = useState(() => approved ? cachedLibrary(cacheKey) : null);
  const [error, setError] = useState("");
  const [checkedPath, setCheckedPath] = useState<string | null>(null);
  const [retry, setRetry] = useState(0);
  const orgPath = "orgs/" + encodeURIComponent(orgId), root = orgPath + "/forms";
  const suffix = path.map(encodeURIComponent).join("/");

  useEffect(() => {
    if (!approved) { cacheLibrary(cacheKey, null); location.replace("#/" + orgPath); return; }
    let ticket = 0;
    async function refresh() {
      const request = ++ticket;
      try {
        const tree = await loadDocumentLibrary(uid, orgId);
        if (request !== ticket) return;
        setLibrary(tree); cacheLibrary(cacheKey, tree); setError(""); setCheckedPath(suffix);
      } catch (e) {
        if (request !== ticket) return;
        if (e instanceof DbError && [401, 403, 404].includes(e.status)) { setLibrary(null); cacheLibrary(cacheKey, null); }
        setError(e instanceof Error && e.message ? e.message : "Couldn't load documents.");
      }
    }
    void refresh();
    const resume = () => { if (document.visibilityState === "visible") void refresh(); };
    document.addEventListener("visibilitychange", resume);
    return () => { ticket++; document.removeEventListener("visibilitychange", resume); };
  }, [uid, orgId, orgPath, approved, cacheKey, suffix, retry]);

  const trail: string[] = [];
  let key = "";
  for (const segment of path) {
    const folder = library?.folders.find(f => f.parent === key && f.key === segment);
    if (!folder) break;
    trail.push(folder.name); key = folder.key;
  }
  const validSuffix = path.slice(0, trail.length).map(encodeURIComponent).join("/");
  useEffect(() => {
    if (approved && checkedPath === suffix && validSuffix !== suffix && !error)
      location.replace("#/" + root + (validSuffix ? "/" + validSuffix : ""));
  }, [approved, checkedPath, validSuffix, suffix, root, error]);
  if (!approved) return null;
  const back = () => {
    const parent = "#/" + (path.length ? [root, ...path.slice(0, -1).map(encodeURIComponent)].join("/") : orgPath);
    if (history.state?.documentsParent === parent) history.back(); else location.replace(parent);
  };
  const openFolder = (folder: string) => {
    const parent = location.hash;
    go([root, ...path.map(encodeURIComponent), encodeURIComponent(folder)].join("/"));
    history.replaceState({ ...history.state, documentsParent: parent }, "");
  };
  const folders = library?.folders.filter(f => f.parent === key) ?? [], files = library?.files.filter(f => f.parent === key) ?? [];
  const refresh = () => { setError(""); setRetry(n => n + 1); };
  return <div className={"sh-page library-page" + (path.length ? " library-folder" : "")}>
    <KHeader title={trail.at(-1) || "Documents"} subtitle={trail.length ? ["Documents", ...trail].join(" › ") : library?.name} back={back} detail />
    {!library || validSuffix !== suffix ? error ? <KState icon={I.wifiOff} title="Couldn't load documents" body={error} action={["Try again", refresh]} /> : <Loading /> : <>
      {error && <><KNote warn>Couldn't refresh ({error}). Showing the last saved list.</KNote><button className="library-retry" onClick={refresh}>Try again</button></>}
      {!folders.length && !files.length ? <KState icon={I.folder} title={key ? "This folder is empty" : "No documents yet"} body="Nothing has been added here yet." /> : <>
        <p className="library-count">{[folders.length > 0 && count(folders.length, "folder"), files.length > 0 && count(files.length, "file")].filter(Boolean).join("  ·  ")}</p>
        {folders.length > 0 && <><KSection title="Folders" /><KGroup gap={18}>{folders.map(f => <KRow key={f.key} lead={<KTile icon={I.folder} tone={f.key.startsWith("sys:") ? "blue" : "violet"} />}
          title={f.name} meta={count(f.count, "item")} onClick={() => openFolder(f.key)} />)}</KGroup></>}
        {files.length > 0 && <><KSection title="Files" /><KGroup gap={18}>{files.map((f, i) => <KRow key={i} lead={<FileBadge file={f} />} title={f.name}
          meta={[f.date > 0 && dateLabel(f.date), f.size !== "Unknown size" && f.size, f.detail].filter(Boolean).join("  ·  ")}
          below trail={f.status && <KPill label={f.status} tone={statusTone(f.status)} />} onClick={() => void openDocument(f.ref)} />)}</KGroup></>}
      </>}
    </>}
  </div>;
}
