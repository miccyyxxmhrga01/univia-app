import { text } from "./format";

/** One required signer on a document (signing.required[i]), as the Android DocumentSigning reads it. */
export type Signer = { kind: string; userId: string; position: string; term: string; status: string; signedAt: number;
  page: number; spot: Spot | null; png: string };
export type Reviewer = { userId: string; position: string; term: string; status: string; respondedAt: number; remarks: string };
export type Spot = { x: number; y: number };
export type Box = { left: number; top: number; width: number; height: number };

const arr = (v: unknown): any[] => (Array.isArray(v) ? v : []);
const validSpot = (s: Spot | null | undefined): s is Spot =>
  !!s && typeof s.x === "number" && Number.isFinite(s.x) && typeof s.y === "number" && Number.isFinite(s.y) && s.x >= 0 && s.x <= 1 && s.y >= 0 && s.y <= 1;

export function signers(record: Record<string, any>): Signer[] {
  return arr(record.signing?.required).filter((s) => s && typeof s === "object").map((s) => {
    const place = s.placement && typeof s.placement === "object"
      && typeof s.placement.x === "number" && typeof s.placement.y === "number"
      ? { x: s.placement.x, y: s.placement.y }
      : null;
    return { kind: text(s.kind), userId: text(s.userId), position: text(s.position), term: text(s.term), status: text(s.status),
      signedAt: Number(s.signedAt ?? 0) || 0, page: Math.max(0, (Number(s.pageNumber ?? 1) || 1) - 1), spot: validSpot(place) ? place : null, png: text(s.signaturePng) };
  });
}
export function reviewers(record: Record<string, any>): Reviewer[] {
  return arr(record.reviewing?.required).filter((r) => r && typeof r === "object").map((r) => ({
    userId: text(r.userId), position: text(r.position), term: text(r.term), status: text(r.status), respondedAt: Number(r.respondedAt ?? 0) || 0, remarks: text(r.remarks) }));
}
export const signingCancelled = (r: Record<string, any>) => r.signing?.cancelled === true;
export const reviewCancelled = (r: Record<string, any>) => r.reviewing?.cancelled === true;
/** The server records the organization's manager as "Organization Manager"; the app calls them President. */
export const signerTitle = (kind: string, position: string) => (kind === "manager" ? "President" : position || (kind === "coordinator" ? "Coordinator" : "Officer"));
export const mine = (s: Signer, uid: string, coordinator: boolean) =>
  s.kind === "coordinator" ? coordinator : !!uid && s.userId === uid;
export function needsSignature(r: Record<string, any>, uid: string, coordinator: boolean) {
  return r.archived !== true && !signingCancelled(r) && signers(r).some((s) => s.status !== "signed" && mine(s, uid, coordinator));
}
export function needsReview(r: Record<string, any>, uid: string) {
  return r.archived !== true && !reviewCancelled(r) && reviewers(r).some((x) => x.userId === uid && x.status === "pending");
}
export function caption(s: Signer) {
  return [signerTitle(s.kind, s.position), s.signedAt ? new Date(s.signedAt).toLocaleDateString(undefined, { month: "short", day: "numeric", year: "numeric" }) : ""]
    .filter(Boolean).join(" · ");
}
export function documentLabel(r: Record<string, any>, uid: string, coordinator: boolean) {
  const req = signers(r);
  if (r.archived === true) return "Archived";
  if (signingCancelled(r)) return "Request cancelled";
  if (!reviewCancelled(r) && reviewers(r).some((x) => x.status === "rejected")) return "Review rejected";
  if (needsReview(r, uid)) return "For your review";
  if (req.length && req.every((s) => s.status === "signed")) return "Signed";
  if (needsSignature(r, uid, coordinator)) return "For your signature";
  if (req.length) return "Awaiting signatures";
  if (!reviewCancelled(r) && reviewers(r).some((x) => x.status === "pending")) return "For review";
  return "Uploaded";
}

/** Android SignatureLayout: placed signatures centred on their spot; the rest share the bottom margin in up to 3 columns. */
export const CAPTION = 9;
export const CAPTION_SCALE = 6.5 / 45;
export function boxes(width: number, height: number, spots: (Spot | null)[]): Box[] {
  if (!(width > 0 && height > 0)) return spots.map(() => ({ left: 0, top: 0, width: 0, height: 0 }));
  const MARGIN = 12, MAX_WIDTH = 180;
  const footer = spots.map((s, i) => (validSpot(s) ? -1 : i)).filter((i) => i >= 0);
  const columns = Math.max(1, Math.min(3, footer.length));
  const cell = Math.max(24, (width - MARGIN * 2) / columns);
  const footerHeight = Math.min(45, cell / 4), footerWidth = Math.min(MAX_WIDTH, Math.max(16, cell - 4));
  const placedWidth = Math.min(MAX_WIDTH, Math.max(24, width * 0.32)), placedHeight = placedWidth / 4;
  const clamp = (v: number, lo: number, hi: number) => Math.min(Math.max(v, lo), Math.max(lo, hi));
  return spots.map((spot, index) => {
    if (validSpot(spot)) {
      return { left: clamp(spot.x * width - placedWidth / 2, 4, width - placedWidth - 4), top: clamp(spot.y * height - placedHeight / 2, 4 + CAPTION, height - placedHeight - 4),
        width: placedWidth, height: placedHeight };
    }
    const slot = footer.indexOf(index);
    const bottom = MARGIN + Math.floor(slot / columns) * (footerHeight + CAPTION + 8);
    const top = Math.max(4 + CAPTION, height - bottom - footerHeight);
    return { left: MARGIN + (slot % columns) * cell + (cell - footerWidth) / 2, top, width: footerWidth, height: footerHeight };
  });
}
