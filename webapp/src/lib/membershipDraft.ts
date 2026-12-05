export type MembershipDraft = {
  definitionId: string; version: number; googleFormUrl: string; answers: Record<string, string | string[] | boolean>;
  files: Record<string, File>; note: string;
};
type StoredFile = { name: string; type: string; bytes: ArrayBuffer };
let connection: Promise<IDBDatabase> | undefined;
function drafts() {
  connection ??= new Promise<IDBDatabase>((resolve, reject) => {
    const open = indexedDB.open("univia-membership-drafts", 1);
    open.onupgradeneeded = () => { open.result.createObjectStore("drafts"); open.result.createObjectStore("files"); };
    open.onsuccess = () => resolve(open.result);
    open.onerror = () => { connection = undefined; reject(open.error); };
  });
  return connection;
}
export async function readMembershipDraft(key: string): Promise<MembershipDraft | undefined> {
  const db = await drafts();
  return new Promise((resolve, reject) => {
    const tx = db.transaction(["drafts", "files"]);
    const draft = tx.objectStore("drafts").get(key), files = tx.objectStore("files").get(key);
    tx.oncomplete = () => {
      const selected: Record<string, File> = {};
      for (const [id, f] of Object.entries<StoredFile>(files.result ?? {})) selected[id] = new File([f.bytes], f.name, { type: f.type });
      resolve(draft.result && { ...draft.result, files: selected });
    };
    tx.onabort = () => reject(tx.error);
  });
}

// WebKit can reject picker File objects in IndexedDB. Save bytes only when the selection changes.
const storedSelection = new Map<string, WeakRef<Record<string, File>>>();
const serializing = new WeakMap<File, Promise<ArrayBuffer>>();
const latest = new Map<string, symbol>();
export async function writeMembershipDraft(key: string, value?: MembershipDraft) {
  const revision = Symbol();
  latest.set(key, revision);
  try {
    const db = await drafts();
    const changed = value && storedSelection.get(key)?.deref() !== value.files;
    const selected: Record<string, StoredFile> = {};
    if (value && changed) for (const [id, file] of Object.entries(value.files)) {
      const bytes = serializing.get(file) ?? file.arrayBuffer();
      serializing.set(file, bytes);
      selected[id] = { name: file.name, type: file.type, bytes: await bytes };
    }
    if (latest.get(key) !== revision) return;
    await new Promise<void>((resolve, reject) => {
      const tx = db.transaction(["drafts", "files"], "readwrite");
      const meta = tx.objectStore("drafts"), files = tx.objectStore("files");
      if (value) {
        const { files: selection, ...details } = value;
        meta.put(details, key);
        if (changed) files.put(selected, key);
        tx.oncomplete = () => { storedSelection.set(key, new WeakRef(selection)); resolve(); };
      } else {
        meta.delete(key); files.delete(key);
        tx.oncomplete = () => { storedSelection.delete(key); resolve(); };
      }
      tx.onabort = () => reject(tx.error);
    });
  } finally {
    if (latest.get(key) === revision) latest.delete(key);
  }
}
