import { addDoc, commit, DbError, getDoc, query, serverTimestamp, updateDoc, type Doc } from "./db";
import { uploadCloudinaryWithMeta } from "./files";
import { documentLabel, reviewCancelled, reviewers } from "./signing";

type RecordData = Doc["data"];
type Folder = { key: string; parent: string; name: string; count: number };
export type LibraryFile = {
  id: string;
  source: "organizationDocuments" | "renewalRequirements" | "application";
  hasSigning: boolean;
  parent: string;
  name: string;
  detail: string;
  date: number;
  size: string;
  ref: string;
  status: string;
};
export type DocumentLibrary = { name: string; folders: Folder[]; files: LibraryFile[] };
const string = (value: unknown) => typeof value === "string" ? value.trim() : "";
const millis = (value: unknown) => typeof value === "number" && Number.isFinite(value) ? value : 0;
const system = (name: string) => "sys:" + name;

function formatSize(bytes: number) {
  if (bytes <= 0) return "Unknown size";
  if (bytes < 1024 * 1024) return `${Math.max(1, Math.round(bytes / 1024))} KB`;
  return `${(bytes / (1024 * 1024)).toFixed(1)} MB`;
}

function fileStatus(data: RecordData, uid: string, coordinator: boolean) {
  const label = documentLabel(data, uid, coordinator);
  switch (label) {
    case "For your signature": return "Your signature";
    case "For your review": case "For review": return "For Review";
    case "Review rejected": return "Review Rejected";
    case "Request cancelled": return "Request Cancelled";
    case "Awaiting signatures": return "Awaiting Signatures";
    case "Uploaded": {
      const review = reviewers(data);
      const complete = !reviewCancelled(data) && review.length > 0 && review.every(r => r.status === "reviewed");
      const approved = data.status === "approved" && (string(data.requirementId) || data.requirementNumber != null);
      return complete || approved ? "Reviewed" : "";
    }
    default: return label;
  }
}

/** DocumentLibrary.from: registration packet, this year's renewal packet, named folders and loose uploads. */
function makeLibrary(uid: string, coordinator: boolean, org: RecordData, application: RecordData | null, directories: Doc[], uploads: Doc[], renewals: Doc[]): DocumentLibrary {
  const files: LibraryFile[] = [];
  const packetFolder = system("Organization Requirements");
  if (application && ["approved", "active"].includes(application.status)) {
    const date = millis(application.createdAt);
    const packet = Array.isArray(application.documents) ? application.documents.filter(f => f && typeof f === "object" && !Array.isArray(f)) : [];
    for (const f of packet) {
      files.push({
        id: "", source: "application", hasSigning: false,
        parent: packetFolder, name: string(f.label) || "Document", detail: string(f.fileName), date, size: "", ref: string(f.url), status: "",
      });
    }
    if (!packet.length && string(application.documentUrl)) {
      files.push({
        id: "", source: "application", hasSigning: false,
        parent: packetFolder, name: "Submitted document", detail: "", date, size: "", ref: string(application.documentUrl), status: "",
      });
    }
  }
  const renewal = string(org.documentsFolderName), year = renewal.replace(/^Documents /, "").trim();
  const number = (v: unknown) => typeof v === "number" ? String(Math.trunc(v)) : string(v);
  const order = (row: Doc) => /^[+-]?\d+$/.test(number(row.data.requirementNumber)) ? Number(row.data.requirementNumber) : Infinity;
  if (year) for (const { id, data } of renewals.filter(r => string(r.data.academicYear) === year).sort((a, b) => order(a) - order(b))) {
    const n = number(data.requirementNumber), uploaded = millis(data.uploadedAt);
    files.push({
      id, source: "renewalRequirements", hasSigning: data.signing != null,
      parent: system(renewal), name: (n ? n + ". " : "") + (string(data.requirementName) || "Renewal requirement"),
      detail: string(data.fileName), date: uploaded > 0 ? uploaded : millis(data.createdAt), size: string(data.fileSize),
      ref: string(data.fileUrl), status: fileStatus(data, uid, coordinator),
    });
  }
  for (const { id, data } of uploads.sort((a, b) => millis(b.data.createdAt) - millis(a.data.createdAt))) {
    const folder = string(data.folderName);
    files.push({
      id, source: "organizationDocuments", hasSigning: data.signing != null,
      parent: string(data.folderId) || (folder ? system(folder) : ""), name: string(data.fileName) || "Document", detail: "",
      date: millis(data.createdAt), size: string(data.fileSize),
      ref: string(data.fileUrl) || string(data.documentUrl), status: fileStatus(data, uid, coordinator),
    });
  }
  const names = new Set(files.map(f => f.parent).filter(k => k.startsWith("sys:")));
  if (renewal) names.add(system(renewal));
  const folders: Folder[] = [...names].map(key => ({ key, parent: "", name: key.slice(4), count: 0 }));
  for (const { id, data } of directories) if (string(data.name)) folders.push({ key: id, parent: string(data.parentId), name: string(data.name), count: 0 });
  const counts = new Map<string, number>();
  for (const { parent } of [...folders, ...files]) counts.set(parent, (counts.get(parent) ?? 0) + 1);
  for (const f of folders) f.count = counts.get(f.key) ?? 0;
  folders.sort((a, b) => a.name.toLowerCase() < b.name.toLowerCase() ? -1 : a.name.toLowerCase() > b.name.toLowerCase() ? 1 : 0);
  return { name: string(org.orgName), folders, files };
}

/** A student may have access to only some collections; a network error must never replace a complete tree with a partial one. */
function permitted<T>(read: Promise<T>, denied: T) {
  return read.catch(error => { if (error instanceof DbError && error.status === 403) return denied; throw error; });
}
export async function loadDocumentLibrary(uid: string, organizationId: string, coordinator = false): Promise<DocumentLibrary> {
  const collection = (name: string) => permitted(query(name, { where: { organizationId } }), []);
  const [org, folders, uploads, renewals] = await Promise.all([getDoc("organizations/" + organizationId),
    collection("organizationFolders"), collection("organizationDocuments"), collection("renewalRequirements")]);
  if (!org) throw new DbError("This organization's record was not found.", 404);
  const id = string(org.data.applicationId);
  const application = id ? await permitted(getDoc("adminApplications/" + id), null) : null;
  return makeLibrary(uid, coordinator, org.data, application?.data ?? null, folders, uploads, renewals);
}

// ---- FolderOps & Upload (Folderops.kt + DocumentBrowserUi.kt) ------------------------------------------------------

export async function createFolder(organizationId: string, name: string, parentId: string, uid: string) {
  return addDoc("organizationFolders", { organizationId, name, parentId, createdBy: uid, createdAt: serverTimestamp() });
}

export async function renameFolder(folderId: string, newName: string) {
  return updateDoc(`organizationFolders/${folderId}`, { name: newName });
}

export async function deleteFolderTree(organizationId: string, folderId: string) {
  const [folderDocs, fileDocs] = await Promise.all([
    query("organizationFolders", { where: { organizationId } }),
    query("organizationDocuments", { where: { organizationId } }),
  ]);
  const childrenByParent = new Map<string, string[]>();
  for (const d of folderDocs) {
    const p = string(d.data.parentId);
    const list = childrenByParent.get(p) ?? [];
    list.push(d.id);
    childrenByParent.set(p, list);
  }
  const idsToDelete = new Set<string>([folderId]);
  const queue = [folderId];
  while (queue.length > 0) {
    const cur = queue.shift()!;
    for (const childId of childrenByParent.get(cur) ?? []) {
      if (!idsToDelete.has(childId)) { idsToDelete.add(childId); queue.push(childId); }
    }
  }
  const paths: string[] = [
    ...folderDocs.filter(d => idsToDelete.has(d.id)).map(d => d.path),
    ...fileDocs.filter(d => idsToDelete.has(string(d.data.folderId))).map(d => d.path),
  ];
  for (let i = 0; i < paths.length; i += 400) {
    await commit(paths.slice(i, i + 400).map(path => ({ op: "delete" as const, path })));
  }
}

export async function deleteOrgFile(fileId: string) {
  return commit([{ op: "delete", path: `organizationDocuments/${fileId}` }]);
}

export async function uploadOrgFile(
  file: File,
  opts: { organizationId: string; organizationName: string; folderId: string; folderName: string; isSystemFolder: boolean; uid: string },
) {
  const { url, publicId } = await uploadCloudinaryWithMeta(file, `kayara/organization_documents/${opts.organizationId}`);
  return addDoc("organizationDocuments", {
    organizationId: opts.organizationId,
    organizationName: opts.organizationName,
    folderId: opts.folderId,
    folderName: opts.isSystemFolder ? opts.folderName : "",
    fileName: file.name,
    fileSize: formatSize(file.size),
    uploadedBy: opts.uid,
    status: "approved",
    fileUrl: url,
    publicId,
    createdAt: serverTimestamp(),
  });
}

// ---- Cache ---------------------------------------------------------------------------------------------------------

const cachePrefix = "univia-document-library:";
export const documentCacheKey = (uid: string, org: string) => cachePrefix + JSON.stringify([uid, org]);
export function cachedLibrary(key: string): DocumentLibrary | null {
  try {
    const value = JSON.parse(sessionStorage.getItem(key) ?? "null");
    if (!value || typeof value.name !== "string" || !Array.isArray(value.folders) || !Array.isArray(value.files)) return null;
    if (value.files.some((f: any) => typeof f?.source !== "string" || typeof f?.id !== "string")) return null;
    return value;
  } catch { return null; }
}
export function cacheLibrary(key: string, value: DocumentLibrary | null) {
  try {
    if (value) sessionStorage.setItem(key, JSON.stringify(value));
    else sessionStorage.removeItem(key);
  } catch { /* A full or disabled cache still allows browsing in memory. */ }
}
export function clearDocumentLibraries() {
  try { for (const key of Object.keys(sessionStorage)) if (key.startsWith(cachePrefix)) sessionStorage.removeItem(key); } catch { /* Storage unavailable. */ }
}
