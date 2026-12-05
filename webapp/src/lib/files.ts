import { SUPABASE_URL } from "./config";
import { storage } from "./db";

export const PRIVATE_PREFIX = "storage://univia-documents/";
const MAX_BYTES = 25 * 1024 * 1024;
const STORAGE = `${SUPABASE_URL}/storage/v1/object/`;

/** Uploads to private storage through a signed link and returns the private reference (as the Android PrivateFiles). */
export async function uploadPrivate(file: Blob, request: Record<string, unknown>): Promise<string> {
  if (file.size > MAX_BYTES) throw new Error("Files must be 25 MB or smaller.");
  const reply = await storage({ command: "upload", ...request });
  const target = String(reply.uploadUrl ?? "");
  const ref = String(reply.ref ?? "");
  if (!target.startsWith(STORAGE + "upload/sign/") || !ref.startsWith(PRIVATE_PREFIX)) throw new Error("The upload link was invalid. Try again.");
  const response = await fetch(target, { method: "PUT", headers: { "Content-Type": String(reply.contentType || file.type || "application/octet-stream") }, body: file });
  if (!response.ok) throw new Error("The upload didn't finish. Try again.");
  return ref;
}

const links = new Map<string, { url: string; until: number }>();
/** A short-lived link for showing a private file (older records may hold a plain https link). */
export async function signedLink(ref: string, useCache = true): Promise<string | null> {
  if (ref.startsWith("https://")) return ref;
  if (!ref.startsWith(PRIVATE_PREFIX)) return null;
  const cached = links.get(ref);
  if (useCache && cached && cached.until > Date.now()) return cached.url;
  try {
    const reply = await storage({ command: "download", ref });
    const url = String(reply.url ?? "");
    if (!url.startsWith(STORAGE + "sign/")) return null;
    links.set(ref, { url, until: Date.now() + 240_000 });
    return url;
  } catch { return null; }
}

/** Open during the tap on iOS, then navigate once storage authorizes the private download. */
export async function openFile(ref: string): Promise<boolean> {
  if (!ref.startsWith("https://") && !ref.startsWith(PRIVATE_PREFIX)) return false;
  const tab = window.open("about:blank", "_blank");
  if (tab) tab.opener = null;
  const url = await signedLink(ref, false);
  if (!url) { tab?.close(); return false; }
  if (tab) tab.location.replace(url); else window.location.assign(url);
  return true;
}

/** The Android join form's upload: Cloudinary's unsigned "kayara_upload" preset, returning the https link and publicId. */
export async function uploadCloudinaryWithMeta(file: File, folder: string, publicId?: string): Promise<{ url: string; publicId: string }> {
  if (file.size > MAX_BYTES) throw new Error("Files must be 25 MB or smaller.");
  const body = new FormData();
  body.append("file", file);
  body.append("upload_preset", "kayara_upload");
  body.append("folder", folder);
  if (publicId) body.append("public_id", publicId);
  const response = await fetch("https://api.cloudinary.com/v1_1/hq6hiqhq/auto/upload", { method: "POST", body });
  const result = await response.json().catch(() => ({}));
  if (!response.ok || typeof result.secure_url !== "string") throw new Error(result?.error?.message || "The upload didn't finish. Try again.");
  return { url: result.secure_url, publicId: typeof result.public_id === "string" ? result.public_id : "" };
}

/** The Android join form's upload: Cloudinary's unsigned "kayara_upload" preset, returning the https link. */
export async function uploadCloudinary(file: File, folder: string, publicId?: string): Promise<string> {
  return (await uploadCloudinaryWithMeta(file, folder, publicId)).url;
}

/** Re-encodes a photo as JPEG with its longest side at most [maxSide] (chat photos are 1600 px, like the app). */
export async function toJpeg(file: File, maxSide = 1600): Promise<Blob> {
  let bitmap: ImageBitmap;
  try { bitmap = await createImageBitmap(file); } catch { throw new Error("This photo type can't be sent. Choose a JPEG or PNG photo."); }
  const scale = Math.min(1, maxSide / Math.max(bitmap.width, bitmap.height));
  const canvas = document.createElement("canvas");
  canvas.width = Math.max(1, Math.round(bitmap.width * scale));
  canvas.height = Math.max(1, Math.round(bitmap.height * scale));
  canvas.getContext("2d")?.drawImage(bitmap, 0, 0, canvas.width, canvas.height);
  bitmap.close();
  return new Promise((resolve, reject) => canvas.toBlob((blob) => (blob ? resolve(blob) : reject(new Error("Couldn't prepare the photo."))), "image/jpeg", 0.85));
}
