import { useEffect, useRef, useState, type ReactNode } from "react";
import { DbError } from "../lib/db";
import {
  cachedLibrary, cacheLibrary, createFolder, deleteFolderTree, deleteOrgFile, documentCacheKey,
  loadDocumentLibrary, renameFolder, uploadOrgFile, type DocumentLibrary, type LibraryFile,
} from "../lib/documentLibrary";
import { openFile, PRIVATE_PREFIX } from "../lib/files";
import { dateLabel } from "../lib/format";
import { go } from "../lib/hooks";
import { useSession } from "../lib/session";
import { AndroidIcon as I } from "../ui/androidIcons";
import { SmartSkeleton } from "../ui/Skeleton";
import { KNote } from "./StudentDetails";
import { toast } from "./StudentHome";
import { KGroup, KHeader, KPill, KRow, KSection, KState, KTile } from "./StudentTabs";
import "../library.css";
import "../documents.css";

/*
 * Exact copy of Android DocumentBrowser (DocumentBrowserUi.kt + RequirementsFragment.kt + FolderDocumentsActivity.kt).
 */

type Glyph = (p: { className?: string }) => ReactNode;
type Tone = "violet" | "blue" | "orange" | "green" | "rose" | "slate";
type FolderItem = DocumentLibrary["folders"][number];

const ACCEPT_TYPES = ".pdf,.doc,.docx,.xls,.xlsx,.csv,.ppt,.pptx,.txt,image/*,application/pdf,application/msword,application/vnd.openxmlformats-officedocument.wordprocessingml.document,application/vnd.ms-excel,application/vnd.openxmlformats-officedocument.spreadsheetml.sheet,application/vnd.ms-powerpoint,application/vnd.openxmlformats-officedocument.presentationml.presentation,text/plain";
const MAX_BYTES = 25 * 1024 * 1024;
const count = (n: number, word: string) => `${n} ${word}${n === 1 ? "" : "s"}`;

const badgeTypes: Record<string, [string, string]> = {
  pdf: ["PDF", "rose"], doc: ["DOC", "blue"], docx: ["DOC", "blue"],
  xls: ["XLS", "green"], xlsx: ["XLS", "green"], csv: ["XLS", "green"],
  ppt: ["PPT", "orange"], pptx: ["PPT", "orange"],
  jpg: ["IMG", "violet"], jpeg: ["IMG", "violet"], png: ["IMG", "violet"], gif: ["IMG", "violet"], webp: ["IMG", "violet"], heic: ["IMG", "violet"],
  txt: ["TXT", "slate"],
};

function FileBadge({ file }: { file: LibraryFile }) {
  const ext = [file.name, file.detail, file.ref]
    .map((s) => /\.([a-z0-9]{1,5})$/i.exec(s.split(/[?#]/, 1)[0] ?? "")?.[1]?.toLowerCase())
    .find(Boolean);
  const badge = ext && badgeTypes[ext];
  return badge ? <span className={`k-tile library-type ${badge[1]}`} aria-hidden="true">{badge[0]}</span> : <KTile icon={I.file} tone="slate" />;
}

function statusTone(label: string) {
  switch (label) {
    case "Signed": case "Reviewed": return "ok" as const;
    case "Review Rejected": return "bad" as const;
    case "Archived": return "muted" as const;
    default: return "violet" as const;
  }
}

function SheetChoice({ icon: G, tone, title, detail, danger, onClick }: {
  icon: Glyph; tone: Tone; title: string; detail?: string; danger?: boolean; onClick: () => void;
}) {
  return (
    <button type="button" className="doc-choice" onClick={onClick}>
      <KTile icon={G} tone={tone} size={44} />
      <span className="doc-choice-copy">
        <strong className={danger ? "danger" : ""}>{title}</strong>
        {detail && <small>{detail}</small>}
      </span>
    </button>
  );
}

export function DocumentBrowser({ orgId, path, canAdd, canDelete, staff, basePath, backFallback }: {
  orgId: string; path: string[]; canAdd: boolean; canDelete: boolean; staff: boolean; basePath: string; backFallback: string;
}) {
  const { uid, access } = useSession();
  const coordinator = !!access?.coordinator;
  const cacheKey = documentCacheKey(uid, orgId);
  const [library, setLibrary] = useState<DocumentLibrary | null>(() => cachedLibrary(cacheKey));
  const [error, setError] = useState("");
  const [checkedPath, setCheckedPath] = useState<string | null>(null);
  const [retry, setRetry] = useState(0);
  const [busy, setBusy] = useState("");
  const [uploading, setUploading] = useState<{ name: string }[]>([]);

  const [addOpen, setAddOpen] = useState(false);
  const [nameSheet, setNameSheet] = useState<{ title: string; initial: string; action: string; except: string; folder?: FolderItem } | null>(null);
  const [folderNameInput, setFolderNameInput] = useState("");
  const [folderNameErr, setFolderNameErr] = useState("");
  const [folderOpt, setFolderOpt] = useState<FolderItem | null>(null);
  const [fileOpt, setFileOpt] = useState<LibraryFile | null>(null);
  const [confirmDel, setConfirmDel] = useState<{ title: string; body: string; action: string; run: () => Promise<void> } | null>(null);
  const [queryText, setQueryText] = useState("");

  const fileInputRef = useRef<HTMLInputElement>(null);
  const press = useRef(0);
  const suffix = path.map(encodeURIComponent).join("/");
  useEffect(() => { setQueryText(""); }, [suffix]);
  useEffect(() => {
    if (!addOpen && !nameSheet && !folderOpt && !fileOpt && !confirmDel) return;
    const onKey = (e: KeyboardEvent) => {
      if (e.key === "Escape") { setAddOpen(false); setNameSheet(null); setFolderOpt(null); setFileOpt(null); setConfirmDel(null); }
    };
    window.addEventListener("keydown", onKey);
    return () => window.removeEventListener("keydown", onKey);
  }, [addOpen, nameSheet, folderOpt, fileOpt, confirmDel]);

  useEffect(() => {
    let ticket = 0;
    async function refresh() {
      const request = ++ticket;
      try {
        const tree = await loadDocumentLibrary(uid, orgId, coordinator);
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
  }, [uid, orgId, coordinator, cacheKey, suffix, retry]);

  const trail: { key: string; name: string }[] = [];
  let key = "";
  for (const segment of path) {
    const folder = library?.folders.find((f) => f.parent === key && f.key === segment);
    if (!folder) break;
    trail.push({ key: folder.key, name: folder.name });
    key = folder.key;
  }
  const validSuffix = path.slice(0, trail.length).map(encodeURIComponent).join("/");
  useEffect(() => {
    if (checkedPath === suffix && validSuffix !== suffix && !error) {
      location.replace(`#/${basePath}${validSuffix ? `/${validSuffix}` : ""}`);
    }
  }, [checkedPath, validSuffix, suffix, basePath, error]);

  const top = key === "";
  const currentFolderName = trail.at(-1)?.name || "";
  const folders = library?.folders.filter((f) => f.parent === key) ?? [];
  const files = library?.files.filter((f) => f.parent === key) ?? [];
  const qWords = queryText.trim().toLowerCase().split(/\s+/).filter(Boolean);
  const visibleFolders = qWords.length ? folders.filter((f) => qWords.every((w) => f.name.toLowerCase().includes(w))) : folders;
  const visibleFiles = qWords.length ? files.filter((f) => {
    const hay = `${f.name} ${f.detail} ${f.status}`.toLowerCase();
    return qWords.every((w) => hay.includes(w));
  }) : files;

  const reload = () => { setError(""); setRetry((n) => n + 1); };
  const back = () => {
    const parent = `#/${path.length ? [basePath, ...path.slice(0, -1).map(encodeURIComponent)].join("/") : backFallback}`;
    if (history.state?.documentsParent === parent) history.back(); else location.replace(parent);
  };
  const openFolder = (folder: FolderItem) => {
    const parent = location.hash;
    go([basePath, ...path.map(encodeURIComponent), encodeURIComponent(folder.key)].join("/"));
    history.replaceState({ ...history.state, documentsParent: parent }, "");
  };

  async function openItem(file: LibraryFile) {
    if (staff && file.id && file.source !== "application") {
      go(`doc/${file.source}/${encodeURIComponent(file.id)}`);
      return;
    }
    if (!file.ref) { toast("This document doesn't have a file link."); return; }
    if (!file.ref.startsWith("https://") && !file.ref.startsWith(PRIVATE_PREFIX)) { toast("This file link is unavailable."); return; }
    if (!await openFile(file.ref)) toast("This document couldn't be opened.");
  }

  function openNameSheet(cfg: { title: string; initial: string; action: string; except: string; folder?: FolderItem }) {
    setFolderNameInput(cfg.initial);
    setFolderNameErr("");
    setNameSheet(cfg);
  }

  async function submitNameSheet() {
    if (!nameSheet) return;
    const clean = folderNameInput.trim().replace(/\s+/g, " ");
    const taken = folders.some((f) => f.key !== nameSheet.except && f.name.toLowerCase() === clean.toLowerCase());
    if (!clean) { setFolderNameErr("Enter a folder name."); return; }
    if (taken) { setFolderNameErr(`A folder named “${clean}” is already here.`); return; }
    const target = nameSheet;
    setNameSheet(null);
    if (target.folder) {
      if (clean === target.folder.name) return;
      setBusy(`Renaming “${target.folder.name}”…`);
      try { await renameFolder(target.folder.key, clean); toast("Folder renamed."); reload(); }
      catch (e) { toast(`Couldn't rename the folder: ${e instanceof Error ? e.message : "Unknown error"}`); }
      finally { setBusy(""); }
    } else {
      setBusy(`Creating “${clean}”…`);
      try { await createFolder(orgId, clean, key, uid); toast("Folder created."); reload(); }
      catch (e) { toast(`Couldn't create the folder: ${e instanceof Error ? e.message : "Unknown error"}`); }
      finally { setBusy(""); }
    }
  }

  async function handleFilePick(file: File | undefined) {
    if (!file || !canAdd) return;
    if (file.size > MAX_BYTES) { toast(`${file.name} is larger than 25 MB. Choose a smaller file.`); return; }
    const isSys = key.startsWith("sys:");
    const folderId = isSys ? "" : key;
    setUploading((u) => [...u, { name: file.name }]);
    try {
      await uploadOrgFile(file, {
        organizationId: orgId,
        organizationName: library?.name || "",
        folderId,
        folderName: isSys ? currentFolderName : "",
        isSystemFolder: isSys,
        uid,
      });
      toast(`${file.name} added.`);
      reload();
    } catch (e) {
      toast(e instanceof Error ? e.message : "Upload failed.");
    } finally {
      setUploading((u) => u.filter((x) => x.name !== file.name));
    }
  }

  const pressHandlers = (openMenu: () => void) => ({
    onContextMenu: (e: React.MouseEvent<HTMLElement>) => { e.preventDefault(); openMenu(); },
    onTouchStart: () => { press.current = window.setTimeout(openMenu, 550); },
    onTouchEnd: () => window.clearTimeout(press.current),
    onTouchMove: () => window.clearTimeout(press.current),
  });

  return (
    <div className="doc-shell">
      <div className={`sh-page library-page${path.length ? " library-folder" : ""}${canAdd ? " can-add" : ""}`}>
        <KHeader title={top ? "Documents" : currentFolderName} subtitle={top ? library?.name : undefined} back={back} detail />

        {!top && trail.length > 0 && (
          <nav className="doc-breadcrumbs" aria-label="Folder breadcrumbs">
            <button type="button" className="doc-crumb" onClick={() => go(basePath)}>Documents</button>
            {trail.map((crumb, idx) => {
              const target = [basePath, ...trail.slice(0, idx + 1).map((c) => encodeURIComponent(c.key))].join("/");
              const last = idx === trail.length - 1;
              return (
                <span key={crumb.key} className="doc-crumb-sep">
                  <span aria-hidden="true">›</span>
                  {last ? <strong className="doc-crumb-now">{crumb.name}</strong>
                    : <button type="button" className="doc-crumb" onClick={() => go(target)}>{crumb.name}</button>}
                </span>
              );
            })}
          </nav>
        )}

        {busy && (
          <div style={{ display: "flex", alignItems: "center", gap: 8, marginBottom: 12 }}>
            <span className="doc-orbit" style={{ marginLeft: 0 }} aria-hidden="true" />
            <span style={{ fontSize: 12, color: "#665672" }} role="status">{busy}</span>
          </div>
        )}

        {uploading.map((u, i) => (
          <div key={`${u.name}-${i}`} className="sh-glass doc-upload-card">
            <div className="doc-upload-head">
              <span className="doc-orbit" style={{ marginLeft: 0 }} aria-hidden="true" />
              <strong>Uploading {u.name}…</strong>
            </div>
            <div className="doc-progress-track"><div className="doc-progress-fill indeterminate" /></div>
          </div>
        ))}

        {!library || validSuffix !== suffix ? (
          error ? <KState icon={I.wifiOff} title="Couldn't load documents" body={error} action={["Try again", reload]} /> : <SmartSkeleton loading variant="files" />
        ) : (<div className="k-reveal">
          {error && (<><KNote warn>Couldn&apos;t refresh ({error}). Showing the last saved list.</KNote><button type="button" className="library-retry" onClick={reload}>Try again</button></>)}
          {(folders.length > 0 || files.length > 0) && (
            <div className="off-search-wrap" style={{ marginBottom: 12 }}>
              <div className="k-search with-icon">
                <I.search />
                <input value={queryText} onChange={(e) => setQueryText(e.target.value)} placeholder="Search folders or files" aria-label="Search folders or files" />
              </div>
            </div>
          )}
          {!folders.length && !files.length ? (
            <KState icon={I.folder} title={top ? "No documents yet" : "This folder is empty"}
              body={canAdd ? "Upload a file or create a folder to get started." : "Nothing has been added here yet."}
              action={canAdd ? ["Add a file or folder", () => setAddOpen(true)] : undefined} />
          ) : !visibleFolders.length && !visibleFiles.length ? (
            <KState icon={I.search} title="No matching files or folders" body={`Nothing matches “${queryText.trim()}”.`}
              action={["Clear search", () => setQueryText("")]} />
          ) : (<>
            <p className="library-count">{[visibleFolders.length > 0 && count(visibleFolders.length, "folder"), visibleFiles.length > 0 && count(visibleFiles.length, "file")].filter(Boolean).join("  ·  ")}</p>
            {visibleFolders.length > 0 && (<>
              <KSection title="Folders" />
              <KGroup gap={18}>
                {visibleFolders.map((f) => {
                  const system = f.key.startsWith("sys:");
                  const hasOpts = canAdd && !system;
                  return hasOpts ? (
                    <div key={f.key} className="doc-row-wrap" {...pressHandlers(() => setFolderOpt(f))}>
                      <KRow lead={<KTile icon={I.folder} tone={system ? "blue" : "violet"} />} title={f.name}
                        meta={count(f.count, "item")} chevron={false} onClick={() => openFolder(f)} />
                      <button type="button" className="doc-row-more" aria-label={`More options for ${f.name}`} onClick={() => setFolderOpt(f)}>
                        <I.more />
                      </button>
                    </div>
                  ) : (
                    <KRow key={f.key} lead={<KTile icon={I.folder} tone={system ? "blue" : "violet"} />} title={f.name}
                      meta={count(f.count, "item")} onClick={() => openFolder(f)} />
                  );
                })}
              </KGroup>
            </>)}
            {visibleFiles.length > 0 && (<>
              <KSection title="Files" />
              <KGroup gap={18}>
                {visibleFiles.map((f, i) => {
                  const deletable = canDelete && f.source === "organizationDocuments" && !!f.id && !f.hasSigning;
                  const meta = [f.date > 0 && dateLabel(f.date), f.size !== "Unknown size" && f.size, f.detail].filter(Boolean).join("  ·  ");
                  const pill = f.status && f.status !== "Uploaded" ? <KPill label={f.status} tone={statusTone(f.status)} /> : undefined;
                  return deletable ? (
                    <div key={f.id || i} className="doc-row-wrap" {...pressHandlers(() => setFileOpt(f))}>
                      <KRow lead={<FileBadge file={f} />} title={f.name} meta={meta} below trail={pill} chevron={false} onClick={() => void openItem(f)} />
                      <button type="button" className="doc-row-more" aria-label={`More options for ${f.name}`} onClick={() => setFileOpt(f)}>
                        <I.more />
                      </button>
                    </div>
                  ) : (
                    <KRow key={f.id || i} lead={<FileBadge file={f} />} title={f.name} meta={meta} below trail={pill} onClick={() => void openItem(f)} />
                  );
                })}
              </KGroup>
            </>)}
            {top && canAdd && <p className="off-fine">The Coordinator sees these files in their Documents too.</p>}
          </>)}
        </div>)}
      </div>

      {canAdd && (<>
        <input ref={fileInputRef} type="file" accept={ACCEPT_TYPES} multiple style={{ display: "none" }}
          onChange={(e) => { const list = [...(e.target.files ?? [])]; e.target.value = ""; for (const f of list) void handleFilePick(f); }} />
        <button type="button" className="k-button primary doc-fab" aria-label="Add a file or folder" onClick={() => setAddOpen(true)}>
          <I.plus />Add
        </button>
      </>)}

      {addOpen && (
        <div className="k-sheet-scrim" role="presentation" onClick={() => setAddOpen(false)}>
          <div className="k-sheet" role="dialog" aria-modal="true" aria-label={top ? "Add to Documents" : `Add to ${currentFolderName}`} onClick={(e) => e.stopPropagation()}>
            <span className="k-sheet-handle" aria-hidden="true" />
            <h2>{top ? "Add to Documents" : `Add to ${currentFolderName}`}</h2>
            <div className="doc-choice-list">
              <SheetChoice icon={I.upload} tone="blue" title="Upload a file" detail="PDF, Word, Excel, PowerPoint, image or text, up to 25 MB"
                onClick={() => { setAddOpen(false); fileInputRef.current?.click(); }} />
              <SheetChoice icon={I.folder} tone="violet" title="New folder" detail="Keep related files together"
                onClick={() => { setAddOpen(false); openNameSheet({ title: "New folder", initial: "", action: "Create", except: "" }); }} />
            </div>
            <div className="k-sheet-actions"><button type="button" className="k-button" onClick={() => setAddOpen(false)}>Cancel</button></div>
          </div>
        </div>
      )}

      {folderOpt && (
        <div className="k-sheet-scrim" role="presentation" onClick={() => setFolderOpt(null)}>
          <div className="k-sheet" role="dialog" aria-modal="true" aria-label={folderOpt.name} onClick={(e) => e.stopPropagation()}>
            <span className="k-sheet-handle" aria-hidden="true" />
            <h2>{folderOpt.name}</h2>
            <p>{count(folderOpt.count, "item")}</p>
            <div className="doc-choice-list">
              <SheetChoice icon={I.folder} tone="violet" title="Open" onClick={() => { const f = folderOpt; setFolderOpt(null); openFolder(f); }} />
              <SheetChoice icon={I.pen} tone="blue" title="Rename" onClick={() => {
                const f = folderOpt; setFolderOpt(null);
                openNameSheet({ title: "Rename folder", initial: f.name, action: "Save", except: f.key, folder: f });
              }} />
              <SheetChoice icon={I.trash} tone="rose" title="Delete" detail="Removes the folder and everything in it" danger onClick={() => {
                const f = folderOpt; setFolderOpt(null);
                setConfirmDel({
                  title: `Delete “${f.name}”?`,
                  body: `Everything inside it (${count(f.count, "item")}, including files in its folders) will be deleted. This can't be undone.`,
                  action: "Delete folder",
                  run: async () => {
                    setBusy(`Deleting “${f.name}”…`);
                    try { await deleteFolderTree(orgId, f.key); toast("Folder deleted."); reload(); }
                    catch (e) { toast(`Couldn't delete the folder: ${e instanceof Error ? e.message : "Unknown error"}`); }
                    finally { setBusy(""); }
                  },
                });
              }} />
            </div>
            <div className="k-sheet-actions"><button type="button" className="k-button" onClick={() => setFolderOpt(null)}>Close</button></div>
          </div>
        </div>
      )}

      {fileOpt && (
        <div className="k-sheet-scrim" role="presentation" onClick={() => setFileOpt(null)}>
          <div className="k-sheet" role="dialog" aria-modal="true" aria-label={fileOpt.name} onClick={(e) => e.stopPropagation()}>
            <span className="k-sheet-handle" aria-hidden="true" />
            <h2>{fileOpt.name}</h2>
            <p>{[fileOpt.date > 0 && dateLabel(fileOpt.date), fileOpt.size !== "Unknown size" && fileOpt.size].filter(Boolean).join(" · ")}</p>
            <div className="doc-choice-list">
              <SheetChoice icon={I.external} tone="violet" title="Open" detail={staff ? "Preview, signatures and details" : ""}
                onClick={() => { const f = fileOpt; setFileOpt(null); void openItem(f); }} />
              <SheetChoice icon={I.trash} tone="rose" title="Delete" detail="Removes the file from this folder" danger onClick={() => {
                const f = fileOpt; setFileOpt(null);
                setConfirmDel({
                  title: `Delete “${f.name}”?`,
                  body: "The file will be removed from your organization's documents. This can't be undone.",
                  action: "Delete file",
                  run: async () => {
                    setBusy(`Deleting “${f.name}”…`);
                    try { await deleteOrgFile(f.id); toast("File deleted."); reload(); }
                    catch (e) { toast(`Couldn't delete the file: ${e instanceof Error ? e.message : "Unknown error"}`); }
                    finally { setBusy(""); }
                  },
                });
              }} />
            </div>
            <div className="k-sheet-actions"><button type="button" className="k-button" onClick={() => setFileOpt(null)}>Close</button></div>
          </div>
        </div>
      )}

      {nameSheet && (
        <div className="k-sheet-scrim" role="presentation" onClick={() => setNameSheet(null)}>
          <form className="k-sheet" role="dialog" aria-modal="true" aria-label={nameSheet.title}
            onClick={(e) => e.stopPropagation()} onSubmit={(e) => { e.preventDefault(); void submitNameSheet(); }}>
            <span className="k-sheet-handle" aria-hidden="true" />
            <h2>{nameSheet.title}</h2>
            <div className="k-field" style={{ marginTop: 14 }}>
              <label className="k-field-label" htmlFor="doc-folder-name">Folder name</label>
              <input id="doc-folder-name" className="k-input" value={folderNameInput} maxLength={60} placeholder="For example, Meeting minutes"
                onChange={(e) => { setFolderNameInput(e.target.value); if (folderNameErr) setFolderNameErr(""); }} autoFocus />
              {folderNameErr && <p className="k-field-err" role="alert"><I.alert /><span>{folderNameErr}</span></p>}
            </div>
            <div className="k-sheet-actions">
              <button type="button" className="k-button" onClick={() => setNameSheet(null)}>Cancel</button>
              <button type="submit" className="k-button primary">{nameSheet.action}</button>
            </div>
          </form>
        </div>
      )}

      {confirmDel && (
        <div className="k-sheet-scrim" role="presentation" onClick={() => setConfirmDel(null)}>
          <div className="k-sheet" role="dialog" aria-modal="true" aria-label={confirmDel.title} onClick={(e) => e.stopPropagation()}>
            <span className="k-sheet-handle" aria-hidden="true" />
            <h2>{confirmDel.title}</h2>
            <p>{confirmDel.body}</p>
            <div className="k-sheet-actions">
              <button type="button" className="k-button" onClick={() => setConfirmDel(null)}>Cancel</button>
              <button type="button" className="k-button danger-solid" onClick={() => { const run = confirmDel.run; setConfirmDel(null); void run(); }}>
                {confirmDel.action}
              </button>
            </div>
          </div>
        </div>
      )}
    </div>
  );
}
