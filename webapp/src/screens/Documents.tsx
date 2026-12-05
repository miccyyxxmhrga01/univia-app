import { useCallback, useEffect, useRef, useState, type PointerEvent as RPointerEvent } from "react";
import { useSession } from "../lib/session";
import { orgWorkflow, query, type Doc } from "../lib/db";
import { openFile, signedLink } from "../lib/files";
import { exportSignedPdf, type PdfExportMark } from "../lib/pdfExport";
import { useLive, go } from "../lib/hooks";
import { colorFor, dateLabel, initials, text } from "../lib/format";
import {
  CAPTION_SCALE, boxes, caption, documentLabel, mine, needsReview, needsSignature,
  reviewCancelled, reviewers, signerTitle, signers, signingCancelled, type Spot,
} from "../lib/signing";
import { AndroidIcon as I } from "../ui/androidIcons";
import { toast } from "./StudentHome";
import { KGroup, KHeader, KPill, KRow, KSection, KState, KTile } from "./StudentTabs";
import { KNote } from "./StudentDetails";
import "../officer.css";
import "../documents.css";

/*
 * Exact copy of Android CoordinatorDocumentActivity + CoordinatorDocumentUi + CoordinatorDocumentViews +
 * DocumentAssignmentDialog + Documents inbox.
 */

const SOURCES = ["organizationDocuments", "renewalRequirements"] as const;
const fileName = (d: Doc) => text(d.data.fileName) || text(d.data.requirementName) || "Document";
const when = (d: Doc) => Number(d.data.uploadedAt ?? d.data.createdAt ?? d.data.submittedAt ?? 0) || 0;
const UNSUPPORTED_EXT = /\.(docx?|xlsx?|pptx?|jpe?g|png|csv|gif|webp|heic|txt)$/i;
const MAX_SIGNATURE_POINTS = 20_000;
const todayIso = () => {
  const d = new Date();
  return `${d.getFullYear()}-${String(d.getMonth() + 1).padStart(2, "0")}-${String(d.getDate()).padStart(2, "0")}`;
};

function supportsSigning(r: Record<string, any>) {
  const name = text(r.fileName);
  const url = (text(r.fileUrl) || text(r.documentUrl)).split(/[?#]/, 1)[0] ?? "";
  return !UNSUPPORTED_EXT.test(name) && !UNSUPPORTED_EXT.test(url);
}

function pillTone(label: string) {
  if (label === "Signed" || label === "Reviewed") return "ok" as const;
  if (label.startsWith("For your")) return "violet" as const;
  if (label.includes("rejected") || label.includes("cancelled")) return "bad" as const;
  if (label === "Uploaded" || label === "Archived") return "muted" as const;
  return "warn" as const;
}

function mediumDateTime(ms: number) {
  if (!ms || ms <= 0) return "";
  return new Date(ms).toLocaleString("en-US", { dateStyle: "medium", timeStyle: "short" });
}

function shortMonthDay(ms: number) {
  if (!ms || ms <= 0) return "";
  return new Date(ms).toLocaleDateString("en-US", { month: "short", day: "numeric" });
}

function mediumDate(ms: number) {
  if (!ms || ms <= 0) return "";
  return new Date(ms).toLocaleDateString("en-US", { month: "short", day: "numeric", year: "numeric" });
}

function waitSentence(required: ReturnType<typeof signers>, uid: string, coordinator: boolean) {
  const names = required.filter((s) => s.status !== "signed").map((s) => mine(s, uid, coordinator) ? "you" : signerTitle(s.kind, s.position));
  if (names.length < 2) return names.join("");
  return `${names.slice(0, -1).join(", ")} and ${names[names.length - 1]}`;
}

// ---- Documents Inbox (#/documents) ---------------------------------------------------------------------------------

/** Documents waiting for this account: signatures and reviews it was asked for. */
export function DocumentsInbox() {
  const { uid, access } = useSession();
  const coordinator = !!access?.coordinator;
  const all = useLive(async () => (await Promise.all(SOURCES.map(async (s) => (await query(s, { limit: 300 })).map((d) => ({ d, s }))))).flat(), [uid], 30_000);
  const sign = (all.data ?? []).filter(({ d }) => needsSignature(d.data, uid, coordinator));
  const review = (all.data ?? []).filter(({ d }) => needsReview(d.data, uid));
  const back = () => (history.length > 1 ? history.back() : go("profile"));

  const renderRow = (d: Doc, s: string) => {
    const label = documentLabel(d.data, uid, coordinator);
    return (
      <KRow key={s + d.id} lead={<KTile icon={I.file} tone="violet" />} title={fileName(d)}
        meta={[text(d.data.organizationName), dateLabel(when(d))].filter(Boolean).join(" · ")}
        trail={<KPill label={label} tone={pillTone(label)} />} below
        onClick={() => go(`doc/${s}/${encodeURIComponent(d.id)}`)} />
    );
  };

  return (
    <div className="doc-shell">
      <div className="sh-page">
        <KHeader title="Documents" subtitle="Signatures and reviews requested from you" back={back} detail />
        {all.error && !all.data ? (
          <KState icon={I.wifiOff} title="Documents couldn't load" body={all.error} action={["Try again", () => void all.reload()]} />
        ) : !all.data ? (
          <p className="k-loading">Loading documents…</p>
        ) : sign.length + review.length === 0 ? (
          <KState icon={I.checkCircleLine} title="Nothing waiting for you" body="Signature and review requests for your account appear here." />
        ) : (<>
          {sign.length > 0 && <><KSection title="To sign" /><KGroup gap={18}>{sign.map(({ d, s }) => renderRow(d, s))}</KGroup></>}
          {review.length > 0 && <><KSection title="To review" /><KGroup gap={18}>{review.map(({ d, s }) => renderRow(d, s))}</KGroup></>}
        </>)}
      </div>
    </div>
  );
}

// ---- PDF Loader ---------------------------------------------------------------------------------------------------

type Pdf = {
  raw: any;
  pages: number;
  render: (page: number, canvas: HTMLCanvasElement, maxW: number, maxH: number) => Promise<{ width: number; height: number }>;
  cancelRender: () => void;
};

async function openPdf(url: string): Promise<Pdf> {
  const pdfjs = await import("pdfjs-dist");
  const worker = (await import("pdfjs-dist/build/pdf.worker.min.mjs?url")).default;
  pdfjs.GlobalWorkerOptions.workerSrc = worker;
  const doc = await pdfjs.getDocument({ url, withCredentials: false }).promise;
  let activeTask: any = null;
  const cancelRender = () => {
    if (activeTask) {
      try { activeTask.cancel(); } catch { /* ignore */ }
      activeTask = null;
    }
  };
  return {
    raw: doc,
    pages: doc.numPages,
    cancelRender,
    render: async (index, canvas, maxW, maxH) => {
      cancelRender();
      const page = await doc.getPage(index + 1);
      const base = page.getViewport({ scale: 1 });
      const fitW = Math.min(maxW, (maxH * base.width) / Math.max(1, base.height));
      const cssWidth = Math.max(160, fitW);
      const cssHeight = (cssWidth / Math.max(1, base.width)) * base.height;
      const ratio = Math.min(3, window.devicePixelRatio || 1);
      const viewport = page.getViewport({ scale: (cssWidth / Math.max(1, base.width)) * ratio });
      canvas.width = Math.max(1, Math.floor(viewport.width));
      canvas.height = Math.max(1, Math.floor(viewport.height));
      canvas.style.width = `${cssWidth}px`;
      canvas.style.height = `${cssHeight}px`;
      const task = page.render({ canvas, canvasContext: canvas.getContext("2d")!, viewport });
      activeTask = task;
      try {
        await task.promise;
      } finally {
        if (activeTask === task) activeTask = null;
      }
      return { width: base.width, height: base.height };
    },
  };
}

// ---- Signature Pad (CoordinatorSignaturePad.kt) --------------------------------------------------------------------

type Point = [number, number] | null;

function SignaturePad({
  resetKey,
  title,
  sub,
  onChange,
}: {
  resetKey: number;
  title: string;
  sub: string;
  onChange: (png: string | null) => void;
}) {
  const canvas = useRef<HTMLCanvasElement>(null);
  const points = useRef<Point[]>([]);
  const activePointer = useRef<number | null>(null);
  const [hasInk, setHasInk] = useState(false);

  function paths(ctx: CanvasRenderingContext2D, w: number, h: number) {
    let stroke: [number, number][] = [];
    const flush = () => {
      if (!stroke.length) return;
      ctx.beginPath(); ctx.moveTo(stroke[0]![0] * w, stroke[0]![1] * h);
      if (stroke.length === 1) ctx.lineTo(stroke[0]![0] * w + 0.1, stroke[0]![1] * h);
      for (let i = 1; i < stroke.length; i++) {
        const a = stroke[i - 1]!, b = stroke[i]!;
        if (i === stroke.length - 1) ctx.quadraticCurveTo(a[0] * w, a[1] * h, b[0] * w, b[1] * h);
        else ctx.quadraticCurveTo(a[0] * w, a[1] * h, ((a[0] + b[0]) / 2) * w, ((a[1] + b[1]) / 2) * h);
      }
      ctx.stroke(); stroke = [];
    };
    for (const p of points.current) { if (!p) flush(); else stroke.push(p); }
    flush();
  }

  function strokeLengthPx(w: number, h: number): number {
    let total = 0;
    let prev: [number, number] | null = null;
    for (const p of points.current) {
      if (!p) { prev = null; continue; }
      if (prev) total += Math.hypot((p[0] - prev[0]) * w, (p[1] - prev[1]) * h);
      prev = p;
    }
    return total;
  }

  const draw = useCallback(() => {
    const c = canvas.current; if (!c) return;
    const ratio = Math.min(3, window.devicePixelRatio || 1);
    const w = c.clientWidth, h = c.clientHeight;
    if (w <= 0 || h <= 0) return;
    if (c.width !== Math.round(w * ratio) || c.height !== Math.round(h * ratio)) {
      c.width = Math.round(w * ratio); c.height = Math.round(h * ratio);
    }
    const ctx = c.getContext("2d")!;
    ctx.setTransform(ratio, 0, 0, ratio, 0, 0); ctx.clearRect(0, 0, w, h);
    const y = h * 0.72;
    ctx.strokeStyle = "#d9cdef"; ctx.lineWidth = 1; ctx.beginPath(); ctx.moveTo(42, y); ctx.lineTo(w - 22, y); ctx.stroke();
    ctx.strokeStyle = "#b3a3cf"; ctx.lineWidth = 1.8; ctx.lineCap = "round";
    ctx.beginPath(); ctx.moveTo(23.5, y - 12.5); ctx.lineTo(32.5, y - 3.5); ctx.moveTo(23.5, y - 3.5); ctx.lineTo(32.5, y - 12.5); ctx.stroke();
    if (!points.current.some(Boolean)) {
      ctx.fillStyle = "#6E5D8A"; ctx.textAlign = "center"; ctx.font = "16px Poppins, system-ui, sans-serif";
      ctx.fillText("Sign here", w / 2, y - 14);
      ctx.fillStyle = "#6E5D8A"; ctx.font = "11px Poppins, system-ui, sans-serif";
      ctx.fillText("Draw above the line", w / 2, y + 20);
    }
    ctx.strokeStyle = "#1e1640"; ctx.lineWidth = 2.6; ctx.lineCap = "round"; ctx.lineJoin = "round";
    paths(ctx, w, h);
  }, []);

  /** 720×180 transparent PNG cropped to the ink and centred (a small scribble grows at most 2.2× the whole-pad fit). */
  function image(): string | null {
    const c = canvas.current; if (!c) return null;
    const pts = points.current.filter(Boolean) as [number, number][];
    const w = c.clientWidth, h = c.clientHeight, margin = 6;
    if (pts.length < 2 || w <= 0 || h <= 0 || strokeLengthPx(w, h) < 20) return null;
    const xs = pts.map((p) => p[0] * w), ys = pts.map((p) => p[1] * h);
    const left = Math.min(...xs) - margin, right = Math.max(...xs) + margin;
    const top = Math.min(...ys) - margin, bottom = Math.max(...ys) + margin;
    const fit = Math.min(720 / w, 180 / h);
    const scale = Math.min(720 / Math.max(1, right - left), 180 / Math.max(1, bottom - top), fit * 2.2);
    const out = document.createElement("canvas"); out.width = 720; out.height = 180;
    const ctx = out.getContext("2d")!;
    ctx.translate(360 - ((left + right) / 2) * scale, 90 - ((top + bottom) / 2) * scale);
    ctx.scale(scale, scale);
    ctx.strokeStyle = "#1e1640"; ctx.lineWidth = 4 / scale; ctx.lineCap = "round"; ctx.lineJoin = "round";
    paths(ctx, w, h);
    return out.toDataURL("image/png").split(",")[1] ?? null;
  }

  const changed = () => {
    const anyInk = points.current.some(Boolean);
    setHasInk(anyInk);
    onChange(anyInk ? image() : null);
  };

  function undoStroke() {
    const list = points.current;
    while (list.length > 0 && list[list.length - 1] === null) list.pop();
    while (list.length > 0 && list[list.length - 1] !== null) list.pop();
    draw();
    changed();
  }

  useEffect(() => {
    points.current = [];
    activePointer.current = null;
    setHasInk(false);
    draw();
  }, [resetKey, draw]);

  useEffect(() => {
    draw();
    const r = () => draw();
    window.addEventListener("resize", r);
    return () => window.removeEventListener("resize", r);
  }, [draw]);

  const at = (clientX: number, clientY: number, rect: DOMRect): [number, number] => [
    rect.width > 0 ? Math.min(1, Math.max(0, (clientX - rect.left) / rect.width)) : 0,
    rect.height > 0 ? Math.min(1, Math.max(0, (clientY - rect.top) / rect.height)) : 0,
  ];

  const finishStroke = (pointerId: number) => {
    if (activePointer.current !== pointerId) return;
    activePointer.current = null;
    if (points.current.length > 0 && points.current[points.current.length - 1] !== null) {
      points.current.push(null);
    }
    draw();
    changed();
  };

  return (<>
    <div className="doc-sign-head">
      <div>
        <h2>{title}</h2>
        <p className="doc-sign-sub">{sub}</p>
      </div>
      <div className="doc-pad-controls">
        <button type="button" className="doc-pad-btn" disabled={!hasInk} aria-label="Undo last stroke" onClick={undoStroke}>
          <I.coBack />Undo
        </button>
        <button type="button" className="doc-pad-btn" disabled={!hasInk} aria-label="Clear signature"
          onClick={() => { points.current = []; activePointer.current = null; draw(); changed(); }}>
          <I.refresh />Clear
        </button>
      </div>
    </div>
    <div className="doc-pad-wrap">
      <canvas ref={canvas} className={hasInk ? "doc-pad inked" : "doc-pad"}
        aria-label="Signature pad. Draw above the line, or use Undo and Clear above."
        onPointerDown={(e) => {
          if (e.button !== 0 && e.pointerType === "mouse") return;
          if (activePointer.current !== null || points.current.length >= MAX_SIGNATURE_POINTS) return;
          activePointer.current = e.pointerId;
          try { e.currentTarget.setPointerCapture(e.pointerId); } catch { /* ignore */ }
          points.current.push(at(e.clientX, e.clientY, e.currentTarget.getBoundingClientRect()));
          draw();
        }}
        onPointerMove={(e) => {
          if (activePointer.current !== e.pointerId) return;
          const r = e.currentTarget.getBoundingClientRect();
          const coalesced = e.nativeEvent.getCoalescedEvents?.();
          const events = coalesced && coalesced.length > 0 ? coalesced : [e.nativeEvent];
          for (const ev of events) {
            if (points.current.length >= MAX_SIGNATURE_POINTS) break;
            points.current.push(at(ev.clientX, ev.clientY, r));
          }
          draw();
        }}
        onPointerUp={(e) => finishStroke(e.pointerId)}
        onPointerCancel={(e) => finishStroke(e.pointerId)} />
    </div>
  </>);
}

// ---- Document View (#/doc/<source>/<id>) --------------------------------------------------------------------------

type Info = { record: Record<string, any>; mayManage: boolean; maySign: boolean; mayReview: boolean; placement: boolean; term: string };

export function DocumentView({ source, id }: { source: string; id: string }) {
  const { uid, access } = useSession();
  const coordinator = !!access?.coordinator;
  const path = `${source}/${id}`;
  const validPath = (source === "organizationDocuments" || source === "renewalRequirements") && !!id && !id.includes("/");

  const [info, setInfo] = useState<Info | null>(null);
  const [error, setError] = useState("");
  const [pdf, setPdf] = useState<Pdf | null>(null);
  const [pdfProblem, setPdfProblem] = useState("");
  const [page, setPage] = useState(0);
  const [size, setSize] = useState<{ width: number; height: number } | null>(null);
  const [sheetWidth, setSheetWidth] = useState(300);
  const [stageBox, setStageBox] = useState({ w: 320, h: 420 });
  const [tab, setTab] = useState<0 | 1 | 2>(0); // 0=page, 1=signatures, 2=sign
  const [zoom, setZoom] = useState(1);
  const [pan, setPan] = useState({ x: 0, y: 0 });
  const [png, setPng] = useState<string | null>(null);
  const [padReset, setPadReset] = useState(0);
  const [spot, setSpot] = useState<Spot | null>(null);
  const [spotPage, setSpotPage] = useState(-1);
  const [busy, setBusy] = useState(false);
  const [loadingPdf, setLoadingPdf] = useState(false);
  const [remarks, setRemarks] = useState("");
  const [reloadTicket, setReloadTicket] = useState(0);

  // Dialogs & sheets
  const [detailsOpen, setDetailsOpen] = useState(false);
  const [signConfirm, setSignConfirm] = useState(false);
  const [purposeOpen, setPurposeOpen] = useState(false);
  const [confirmAction, setConfirmAction] = useState<{ command: string; title: string; message?: string; body?: Record<string, unknown> } | null>(null);
  const [assignKind, setAssignKind] = useState<"signatures" | "reviews" | null>(null);

  const stageRef = useRef<HTMLDivElement>(null);
  const canvasRef = useRef<HTMLCanvasElement>(null);
  const pointersRef = useRef<Map<number, { x: number; y: number }>>(new Map());
  const gestureRef = useRef<{
    startX: number;
    startY: number;
    startPanX: number;
    startPanY: number;
    moved: boolean;
    hadPinch: boolean;
    pinchStartDist: number;
    pinchStartZoom: number;
    boxDrag: boolean;
  } | null>(null);

  async function loadInfo() {
    if (!validPath) { setError("This submitted document is unavailable."); return; }
    setError("");
    try {
      const reply = await orgWorkflow({ command: "document_info", path });
      setInfo({
        record: reply.document ?? {},
        mayManage: !!reply.mayManage,
        maySign: !!reply.maySign,
        mayReview: !!reply.mayReview,
        placement: !!reply.signaturePlacement,
        term: text(reply.currentOfficerTerm),
      });
    } catch (e) {
      const msg = e instanceof Error ? e.message : "Could not load this document. Reopen it from Documents to retry.";
      if (info) toast(msg);
      else setError(msg);
    }
  }

  useEffect(() => {
    setInfo(null); setPdf(null); setPdfProblem(""); setPage(0); setSize(null); setTab(0);
    setZoom(1); setPan({ x: 0, y: 0 }); setPng(null); setPadReset((k) => k + 1);
    setSpot(null); setSpotPage(-1); setRemarks("");
    setDetailsOpen(false); setSignConfirm(false); setPurposeOpen(false); setConfirmAction(null); setAssignKind(null);
    void loadInfo();
    // eslint-disable-next-line react-hooks/exhaustive-deps
  }, [path]);

  // Keep stage dimensions updated via ResizeObserver so opening/closing the signing panel fits the whole page cleanly.
  useEffect(() => {
    const el = stageRef.current;
    if (!el) return;
    const measure = () => {
      const w = Math.max(180, el.clientWidth - 24);
      const h = Math.max(140, el.clientHeight - 24);
      setStageBox((prev) => (Math.abs(prev.w - w) < 2 && Math.abs(prev.h - h) < 2 ? prev : { w, h }));
    };
    measure();
    if (typeof ResizeObserver === "undefined") {
      window.addEventListener("resize", measure);
      return () => window.removeEventListener("resize", measure);
    }
    const ro = new ResizeObserver(measure);
    ro.observe(el);
    return () => ro.disconnect();
  }, [tab, pdf]);

  const hasRecord = !!info;
  const url = info ? text(info.record.fileUrl) || text(info.record.documentUrl) : "";
  useEffect(() => {
    if (!hasRecord) return;
    if (!url) { setPdf(null); setPdfProblem("No secure document link is available."); return; }
    let alive = true;
    let loadedDoc: any = null;
    setLoadingPdf(true); setPdfProblem("");
    (async () => {
      const link = (await signedLink(url)) ?? "";
      if (!alive) return;
      if (!link) { setLoadingPdf(false); setPdfProblem("No secure document link is available."); return; }
      try {
        const doc = await openPdf(link);
        loadedDoc = doc.raw;
        if (alive) { setPdf(doc); setLoadingPdf(false); }
        else { try { await loadedDoc?.destroy?.(); } catch { /* ignore */ } }
      } catch {
        if (alive) { setPdf(null); setLoadingPdf(false); setPdfProblem("PDF preview could not be loaded. Open the original file to view it."); }
      }
    })();
    return () => {
      alive = false;
      if (loadedDoc) { try { void loadedDoc.destroy?.(); } catch { /* ignore */ } }
    };
  }, [hasRecord, url, reloadTicket]);

  useEffect(() => {
    if (!pdf || !canvasRef.current || tab === 1) return;
    let alive = true;
    pdf.render(page, canvasRef.current, stageBox.w, stageBox.h).then((s) => {
      if (alive) {
        setSize(s);
        setSheetWidth(canvasRef.current?.clientWidth || stageBox.w);
      }
    }).catch((err) => {
      if (err?.name === "RenderingCancelledException") return;
      if (alive) setPdfProblem("This file cannot be previewed as a PDF. Open the original instead.");
    });
    return () => {
      alive = false;
      pdf.cancelRender();
    };
  }, [pdf, page, tab, stageBox.w, stageBox.h]);

  // Reset zoom/pan when changing pages or leaving/entering the sign panel
  useEffect(() => { setZoom(1); setPan({ x: 0, y: 0 }); }, [page, tab]);

  // Escape closes open dialogs/sheets when not busy
  useEffect(() => {
    const anyOpen = detailsOpen || signConfirm || purposeOpen || !!confirmAction || !!assignKind;
    if (!anyOpen) return;
    const onKey = (e: KeyboardEvent) => {
      if (e.key !== "Escape" || busy) return;
      if (assignKind) setAssignKind(null);
      else if (confirmAction) setConfirmAction(null);
      else if (purposeOpen) setPurposeOpen(false);
      else if (signConfirm) setSignConfirm(false);
      else if (detailsOpen) setDetailsOpen(false);
    };
    window.addEventListener("keydown", onKey);
    return () => window.removeEventListener("keydown", onKey);
  }, [detailsOpen, signConfirm, purposeOpen, confirmAction, assignKind, busy]);

  const leaveSignTab = () => {
    setPng(null);
    setPadReset((k) => k + 1);
    setTab(0);
  };

  const back = () => {
    if (tab === 2) { leaveSignTab(); return; }
    if (tab !== 0) { setTab(0); return; }
    if (history.length > 1) history.back(); else go("documents");
  };

  if (error && !info) {
    return (
      <div className="doc-shell">
        <div className="sh-page">
          <KHeader title="Document" back={back} detail />
          <KState icon={I.wifiOff} title="Couldn't load document" body={error} action={["Retry", () => void loadInfo()]} />
        </div>
      </div>
    );
  }
  if (!info) {
    return (
      <div className="doc-shell">
        <div className="sh-page">
          <KHeader title="Document" back={back} detail />
          <p className="k-loading">Loading submitted document…</p>
        </div>
      </div>
    );
  }

  const r = info.record;
  const name = fileName( { id, path, version: 0, data: r } );
  const required = signers(r);
  const done = required.filter((s) => s.status === "signed").length;
  const cancelled = signingCancelled(r);
  const signingHere = info.maySign && needsSignature(r, uid, coordinator);
  const pendingSpot = spot && spotPage === page && info.placement ? spot : null;
  const recordedOnPage = required.filter((s) => s.status === "signed" && s.page === page);
  const hasPendingBox = signingHere && (tab === 2 || !!png);
  const laid = size ? (() => {
    try { return boxes(size.width, size.height, [...recordedOnPage.map((s) => s.spot), ...(hasPendingBox ? [pendingSpot] : [])]); }
    catch { return null; }
  })() : null;
  const pct = (v: number, of: number) => `${(v / of) * 100}%`;

  const signingPart = required.length === 0 ? "" : cancelled ? "Request cancelled"
    : done === required.length ? "Fully signed" : `${done} of ${required.length} signed`;
  const summary = ["PDF", pdf && pdf.pages > 0 ? `${pdf.pages} page${pdf.pages === 1 ? "" : "s"}` : "", signingPart].filter(Boolean).join(" · ");
  const headerSub = tab === 1 ? name : loadingPdf ? "Loading PDF preview…" : busy ? "Saving document update…" : pdfProblem ? "Open original file" : summary;

  const canExport = !!pdf && (!!png || required.some((s) => s.status === "signed"));
  const mySigned = required.find((s) => s.status === "signed" && mine(s, uid, coordinator));
  const showPad = !(mySigned && !signingHere && !png);
  const myNext = required.find((s) => s.status !== "signed" && mine(s, uid, coordinator));
  const myTitle = myNext ? signerTitle(myNext.kind, myNext.position) : "";
  const revs = reviewers(r);
  const myPendingRev = revs.find((x) => x.userId === uid && x.status === "pending");
  const canReviewNow = info.mayReview && !!myPendingRev && r.archived !== true && !reviewCancelled(r);
  const reviewBlockingSign = !info.maySign && needsSignature(r, uid, coordinator) && !!myPendingRev;

  async function runWorkflow(body: Record<string, unknown>, successMsg: string) {
    if (busy) return;
    setBusy(true);
    try {
      const signed = body.command === "sign_document";
      const signedPage = Number(body.pageNumber ?? page + 1);
      const reply = await orgWorkflow({ ...body, path });
      if (reply?.document && info) {
        setInfo({ ...info, record: reply.document });
      }
      if (signed) {
        setSpot(null); setSpotPage(-1); setPng(null); setPadReset((k) => k + 1); setTab(0);
        if (pdf && page !== signedPage - 1) setPage(Math.min(Math.max(0, signedPage - 1), Math.max(0, pdf.pages - 1)));
      }
      toast(successMsg);
      await loadInfo();
    } catch (e) {
      toast(e instanceof Error ? e.message : "Could not update the document. Please try again.");
    } finally {
      setBusy(false);
    }
  }

  async function confirmSign() {
    if (!png || busy) return;
    if (page >= 60) { toast("Signatures are supported on the first 60 pages only."); return; }
    const requestId = text(r.signing?.requestId);
    if (!requestId) { toast("This signature request is no longer active."); return; }
    setSignConfirm(false);
    await runWorkflow(
      {
        command: "sign_document",
        requestId,
        pageNumber: page + 1,
        signaturePng: png,
        ...(pendingSpot ? { placement: { x: pendingSpot.x, y: pendingSpot.y } } : {}),
      },
      `Signature recorded on page ${page + 1}. It now appears on the document.`,
    );
  }

  async function handleExport() {
    if (!pdf || !canExport || busy) return;
    const marks: PdfExportMark[] = required
      .filter((s) => s.status === "signed" && !!s.png)
      .map((s) => ({ png: s.png, page: s.page, spot: s.spot, caption: caption(s) }));
    if (png) marks.push({ png, page, spot: pendingSpot, caption: myTitle });
    if (marks.length === 0) { toast("Record or draw a signature after the preview finishes loading."); return; }
    setBusy(true);
    try {
      const res = await exportSignedPdf(pdf.raw, marks, name);
      toast(res.truncated
        ? "Signed copy saved (first 60 pages). Original review status is unchanged."
        : "Signed PDF copy saved. The original review status is unchanged.");
    } catch (e) {
      toast(e instanceof Error && e.message ? e.message : "Could not save the signed copy. Check the PDF and try again.");
    } finally {
      setBusy(false);
    }
  }

  function clampPan(nx: number, ny: number, z: number) {
    if (z <= 1.01 || !canvasRef.current || !stageRef.current) return { x: 0, y: 0 };
    const cw = canvasRef.current.clientWidth * z;
    const ch = canvasRef.current.clientHeight * z;
    const sw = stageRef.current.clientWidth;
    const sh = stageRef.current.clientHeight;
    const maxX = Math.max(0, (cw - sw) / 2 + 20);
    const maxY = Math.max(0, (ch - sh) / 2 + 20);
    return { x: Math.min(maxX, Math.max(-maxX, nx)), y: Math.min(maxY, Math.max(-maxY, ny)) };
  }

  function stepZoom(factor: number) {
    setZoom((z) => {
      const next = Math.min(4, Math.max(1, z * factor));
      if (next <= 1.01) setPan({ x: 0, y: 0 });
      else setPan((p) => clampPan(p.x, p.y, next));
      return next;
    });
  }

  const placeAtClientPoint = (clientX: number, clientY: number) => {
    if (!canvasRef.current || busy || tab !== 2 || !info?.placement || !signingHere) return false;
    const rect = canvasRef.current.getBoundingClientRect();
    if (rect.width <= 0 || rect.height <= 0) return false;
    const x = (clientX - rect.left) / rect.width;
    const y = (clientY - rect.top) / rect.height;
    if (x < 0 || x > 1 || y < 0 || y > 1) return false;
    setSpot({ x, y });
    setSpotPage(page);
    return true;
  };

  function onStagePointerDown(e: RPointerEvent<HTMLDivElement>) {
    if (e.pointerType === "mouse" && e.button !== 0) return;
    pointersRef.current.set(e.pointerId, { x: e.clientX, y: e.clientY });
    try { e.currentTarget.setPointerCapture(e.pointerId); } catch { /* ignore */ }
    const pts = [...pointersRef.current.values()];
    if (pts.length === 2) {
      const dist = Math.hypot(pts[1]!.x - pts[0]!.x, pts[1]!.y - pts[0]!.y);
      gestureRef.current = {
        startX: (pts[0]!.x + pts[1]!.x) / 2,
        startY: (pts[0]!.y + pts[1]!.y) / 2,
        startPanX: pan.x,
        startPanY: pan.y,
        moved: true,
        hadPinch: true,
        pinchStartDist: Math.max(10, dist),
        pinchStartZoom: zoom,
        boxDrag: false,
      };
    } else if (pts.length === 1) {
      gestureRef.current = {
        startX: e.clientX,
        startY: e.clientY,
        startPanX: pan.x,
        startPanY: pan.y,
        moved: false,
        hadPinch: false,
        pinchStartDist: 0,
        pinchStartZoom: zoom,
        boxDrag: false,
      };
    }
  }

  function onStagePointerMove(e: RPointerEvent<HTMLDivElement>) {
    if (!pointersRef.current.has(e.pointerId)) return;
    pointersRef.current.set(e.pointerId, { x: e.clientX, y: e.clientY });
    const g = gestureRef.current;
    if (!g) return;
    const pts = [...pointersRef.current.values()];
    if (pts.length === 2 && g.pinchStartDist > 0) {
      const dist = Math.hypot(pts[1]!.x - pts[0]!.x, pts[1]!.y - pts[0]!.y);
      const nextZoom = Math.min(4, Math.max(1, g.pinchStartZoom * (dist / g.pinchStartDist)));
      setZoom(nextZoom);
      if (nextZoom <= 1.01) setPan({ x: 0, y: 0 });
      else setPan((p) => clampPan(p.x, p.y, nextZoom));
      g.moved = true;
      g.hadPinch = true;
      return;
    }
    if (g.boxDrag) {
      placeAtClientPoint(e.clientX, e.clientY);
      return;
    }
    const dx = e.clientX - g.startX, dy = e.clientY - g.startY;
    if (Math.hypot(dx, dy) > 6) g.moved = true;
    if (zoom > 1.02 && g.moved && !g.hadPinch) {
      setPan(clampPan(g.startPanX + dx, g.startPanY + dy, zoom));
    }
  }

  function onStagePointerUp(e: RPointerEvent<HTMLDivElement>) {
    pointersRef.current.delete(e.pointerId);
    const g = gestureRef.current;
    if (pointersRef.current.size === 0) gestureRef.current = null;
    else if (pointersRef.current.size === 1) {
      const rem = [...pointersRef.current.values()][0]!;
      gestureRef.current = {
        startX: rem.x, startY: rem.y, startPanX: pan.x, startPanY: pan.y,
        moved: true, hadPinch: true, pinchStartDist: 0, pinchStartZoom: zoom, boxDrag: false,
      };
      return;
    }
    if (!g || g.moved || g.hadPinch || g.boxDrag) return;
    placeAtClientPoint(e.clientX, e.clientY);
  }

  function onBoxPointerDown(e: RPointerEvent<HTMLDivElement>) {
    if (tab !== 2 || !info?.placement || !signingHere || busy) return;
    e.stopPropagation();
    pointersRef.current.set(e.pointerId, { x: e.clientX, y: e.clientY });
    try { stageRef.current?.setPointerCapture(e.pointerId); } catch { /* ignore */ }
    gestureRef.current = {
      startX: e.clientX, startY: e.clientY, startPanX: pan.x, startPanY: pan.y,
      moved: true, hadPinch: false, pinchStartDist: 0, pinchStartZoom: zoom, boxDrag: true,
    };
  }

  const barTitle = required.length > 0
    ? (cancelled ? "Signature request cancelled"
      : signingHere ? "Your signature is needed"
      : reviewBlockingSign ? "Review before signing"
      : done === required.length ? "Fully signed"
      : `${done} of ${required.length} signed`)
    : (canReviewNow ? "Your review is needed"
      : reviewCancelled(r) ? "Review request cancelled"
      : revs.some((rv) => rv.status === "rejected") ? "Review rejected"
      : revs.length > 0 && revs.every((rv) => rv.status === "reviewed") ? "Review completed"
      : revs.length > 0 ? "Awaiting review"
      : "No signatures requested");

  const latestSigned = required.reduce((max, s) => Math.max(max, s.signedAt), 0);
  const barDetail = required.length > 0
    ? (cancelled ? "See the signature history"
      : signingHere ? `${done} of ${required.length} signed`
      : reviewBlockingSign ? "Open Reviews & Signatures to respond"
      : done === required.length ? (latestSigned > 0 ? `Signed ${shortMonthDay(latestSigned)}` : "All signatures recorded")
      : `Waiting for ${waitSentence(required, uid, coordinator)}`)
    : (canReviewNow ? "Tap Review to approve or request changes" : "Status and document options");

  return (
    <div className="doc-view">
      <header className="doc-header">
        <button type="button" className="doc-header-btn" onClick={back} aria-label="Back"><I.coBack /></button>
        <div className="doc-header-copy">
          <h1>{tab === 1 ? "Reviews & Signatures" : name}</h1>
          {headerSub && <p>{headerSub}</p>}
        </div>
        {(busy || loadingPdf) && <span className="doc-orbit" aria-label="Loading" />}
        <button type="button" className="doc-header-btn" onClick={() => setDetailsOpen(true)} aria-label="Document details"><I.info /></button>
      </header>

      <div className="doc-body">
        {tab === 1 ? (
          <SignaturesTab info={info} path={path} uid={uid} coordinator={coordinator} busy={busy} pdfLoaded={!!pdf} loadingPdf={loadingPdf}
            canExport={canExport} remarks={remarks} setRemarks={setRemarks}
            onJumpPage={(targetPage) => { setPage(targetPage); setTab(0); }}
            onExport={() => void handleExport()}
            onSignNow={() => setTab(2)}
            onRefresh={() => void loadInfo()}
            onRequest={(kind) => setAssignKind(kind)}
            onPurpose={() => setPurposeOpen(true)}
            onConfirm={(cfg) => setConfirmAction(cfg)}
            onReview={(decision, note) => {
              const requestId = text(r.reviewing?.requestId);
              if (!requestId) return;
              setConfirmAction({
                command: "review_document",
                title: decision === "reviewed" ? "Approve this document review?" : "Request changes on this review?",
                message: "Your decision and remarks will be recorded against your account. This does not approve the organization's renewal.",
                body: { command: "review_document", requestId, decision, remarks: note },
              });
            }} />
        ) : (<>
          <div className="doc-viewer">
            {tab === 2 && pdf && info.placement && signingHere && (
              <div className="doc-place-bar" role="status">
                <span className="doc-place-info">
                  <I.pin />
                  <span>
                    {pendingSpot
                      ? "Drag the box or tap elsewhere to move"
                      : spot && spotPage >= 0 && spotPage !== page
                      ? `Placed on page ${spotPage + 1}`
                      : "Tap page to place signature"}
                  </span>
                </span>
                {pendingSpot ? (
                  <button type="button" className="doc-place-reset" onClick={() => { setSpot(null); setSpotPage(-1); }}>
                    Use bottom margin
                  </button>
                ) : spot && spotPage >= 0 && spotPage !== page ? (
                  <button type="button" className="doc-place-reset" onClick={() => setPage(spotPage)}>
                    Jump p.{spotPage + 1}
                  </button>
                ) : null}
              </div>
            )}

            <div ref={stageRef} className="doc-stage"
              onPointerDown={onStagePointerDown} onPointerMove={onStagePointerMove}
              onPointerUp={onStagePointerUp} onPointerCancel={onStagePointerUp}>
              {pdfProblem ? (
                <div className="doc-problem">
                  <p>{pdfProblem}</p>
                  <div className="doc-problem-actions">
                    <button type="button" className="k-button" onClick={() => setReloadTicket((t) => t + 1)}>Retry</button>
                    {url && (
                      <button type="button" className="k-button primary" onClick={() => void openFile(url).then((ok) => { if (!ok) toast("Couldn't open this file."); })}>Open original</button>
                    )}
                  </div>
                </div>
              ) : !pdf ? (
                <div className="doc-skeleton-sheet" aria-hidden="true">
                  {[55, 90, 80, 86, 60, 0, 90, 75, 82].map((w, i) => (
                    <span key={i} style={{ width: `${w}%`, opacity: w ? 1 : 0 }} />
                  ))}
                </div>
              ) : (
                <div className="doc-pan" style={{ transform: `translate(${pan.x}px, ${pan.y}px) scale(${zoom})` }}>
                  <div className="doc-sheet">
                    <canvas ref={canvasRef} aria-label={`Page ${page + 1}`} />
                    {size && laid && recordedOnPage.map((s, i) => {
                      const b = laid[i]!;
                      const capFont = Math.max(6.5, (b.height * CAPTION_SCALE / size.width) * sheetWidth);
                      return (
                        <div key={i} className="doc-sig-overlay"
                          style={{ left: pct(b.left, size.width), top: pct(b.top, size.height), width: pct(b.width, size.width), height: pct(b.height, size.height) }}>
                          <span className="doc-sig-cap" style={{ fontSize: `${capFont}px` }}>{caption(s)}</span>
                          {s.png && <img src={`data:image/png;base64,${s.png}`} alt={`Signature of ${signerTitle(s.kind, s.position)}`} />}
                        </div>
                      );
                    })}
                    {size && laid && hasPendingBox && (() => {
                      const b = laid[laid.length - 1]!;
                      const capFont = Math.max(6.5, (b.height * CAPTION_SCALE / size.width) * sheetWidth);
                      const canDragBox = tab === 2 && info.placement && signingHere && !busy;
                      return (
                        <div
                          className={canDragBox ? "doc-sig-overlay pending draggable" : "doc-sig-overlay pending"}
                          onPointerDown={onBoxPointerDown}
                          style={{ left: pct(b.left, size.width), top: pct(b.top, size.height), width: pct(b.width, size.width), height: pct(b.height, size.height) }}>
                          {png && myTitle && <span className="doc-sig-cap" style={{ fontSize: `${capFont}px` }}>{myTitle}</span>}
                          {png ? <img src={`data:image/png;base64,${png}`} alt="Your signature" /> : <span className="doc-sig-hint">Sign here</span>}
                        </div>
                      );
                    })()}
                  </div>
                </div>
              )}
            </div>

            <div className="doc-tools">
              <button type="button" className="doc-tool-btn flip" disabled={!pdf || busy || page === 0}
                onClick={() => setPage((p) => Math.max(0, p - 1))} aria-label="Previous page"><I.chevron /></button>
              <span className="doc-page-label" aria-live="polite">{pdf ? `${page + 1} / ${pdf.pages}` : "—"}</span>
              <button type="button" className="doc-tool-btn" disabled={!pdf || busy || page + 1 >= pdf.pages}
                onClick={() => setPage((p) => p + 1)} aria-label="Next page"><I.chevron /></button>
              <span className="doc-spacer" />
              <button type="button" className="doc-tool-btn" disabled={!pdf || zoom <= 1.01}
                onClick={() => stepZoom(0.8)} aria-label="Zoom out"><I.zoomOut /></button>
              <span className="doc-zoom-label" aria-live="polite">{Math.round(zoom * 100)}%</span>
              <button type="button" className="doc-tool-btn" disabled={!pdf || zoom >= 3.99}
                onClick={() => stepZoom(1.25)} aria-label="Zoom in"><I.zoomIn /></button>
            </div>
          </div>

          {tab === 2 ? (
            <div className="doc-sign-holder">
              <div className="sh-glass doc-sign-panel">
                {showPad ? (
                  <SignaturePad
                    resetKey={padReset}
                    title="Draw your signature"
                    sub={`${pdf ? `Page ${page + 1} of ${pdf.pages}` : "Loading page…"} · ${pendingSpot ? "where you placed it" : "bottom of the page"}`}
                    onChange={setPng}
                  />
                ) : (
                  <>
                    <h2>Draw your signature</h2>
                    <p className="doc-sign-sub">
                      {`You signed page ${mySigned!.page + 1}${mySigned!.signedAt > 0 ? ` on ${mediumDate(mySigned!.signedAt)}` : ""}.`}
                    </p>
                  </>
                )}
                <div className="doc-sign-actions">
                  <button type="button" className="k-button" disabled={busy} onClick={leaveSignTab}>Cancel</button>
                  {signingHere && (
                    <button type="button" className="k-button primary" disabled={!png || busy || !pdf}
                      onClick={() => setSignConfirm(true)}>
                      <I.pen />{pdf ? `Sign page ${page + 1}` : "Sign document"}
                    </button>
                  )}
                </div>
              </div>
            </div>
          ) : (
            <div className="sh-glass doc-bar">
              <button type="button" className="doc-bar-summary" onClick={() => setTab(1)}
                aria-label={`${barTitle}. ${barDetail}. Open signatures`}>
                <span className="doc-dots">
                  {required.length === 0 || cancelled ? (
                    <KTile icon={cancelled ? I.close : I.pen} tone="slate" size={32} />
                  ) : (<>
                    {required.slice(0, required.length > 3 ? 2 : required.length).map((s, i) => {
                      const cls = s.status === "signed" ? "signed" : mine(s, uid, coordinator) ? "yours" : "waiting";
                      const ch = signerTitle(s.kind, s.position).slice(0, 1).toUpperCase();
                      return (
                        <span key={i} className={`doc-dot ${cls}`} aria-hidden="true">
                          {s.status === "signed" ? <I.coCheck /> : ch}
                        </span>
                      );
                    })}
                    {required.length > 3 && <span className="doc-dot waiting" aria-hidden="true">+{required.length - 2}</span>}
                  </>)}
                </span>
                <span className="doc-bar-copy"><strong>{barTitle}</strong><small>{barDetail}</small></span>
                <I.chevron className="doc-bar-chev" />
              </button>
              {signingHere ? (
                <button type="button" className="k-button primary doc-bar-btn" disabled={busy}
                  onClick={() => setTab(2)} aria-label="Sign this page"><I.pen />Sign</button>
              ) : (canReviewNow || reviewBlockingSign) ? (
                <button type="button" className="k-button primary doc-bar-btn" disabled={busy}
                  onClick={() => setTab(1)} aria-label="Review this document"><I.clipboard />Review</button>
              ) : canExport ? (
                <button type="button" className="k-button doc-bar-btn" disabled={busy}
                  onClick={() => void handleExport()} aria-label="Save copy, a signed PDF"><I.download />Save copy</button>
              ) : null}
            </div>
          )}
        </>)}
      </div>

      {detailsOpen && (
        <div className="k-sheet-scrim" role="presentation" onClick={() => setDetailsOpen(false)}>
          <div className="k-sheet" role="dialog" aria-modal="true" aria-label={name} onClick={(e) => e.stopPropagation()}>
            <span className="k-sheet-handle" aria-hidden="true" />
            <h2>{name}</h2>
            <p>{`${summary || "PDF"}\n\nSave signed copy downloads a separate PDF with every recorded signature, its signer and date. The original file and its review status don't change.`}</p>
            <div className="k-sheet-actions">
              <button type="button" className="k-button" onClick={() => setDetailsOpen(false)}>Close</button>
              {canExport && (
                <button type="button" className="k-button" disabled={busy} onClick={() => { setDetailsOpen(false); void handleExport(); }}>
                  Save signed copy
                </button>
              )}
              {url && (
                <button type="button" className="k-button primary" onClick={() => { setDetailsOpen(false); void openFile(url).then((ok) => { if (!ok) toast("Couldn't open this file."); }); }}>
                  Open original
                </button>
              )}
            </div>
          </div>
        </div>
      )}

      {signConfirm && png && (
        <div className="sh-scrim" role="presentation" onClick={busy ? undefined : () => setSignConfirm(false)}>
          <div className="sh-dialog" role="dialog" aria-modal="true" aria-label={`Sign page ${page + 1}?`} onClick={(e) => e.stopPropagation()}>
            <h2>Sign page {page + 1}?</h2>
            <p>{`${pendingSpot ? "Your signature goes where you placed it." : "Your signature goes at the bottom of the page."} By signing, you confirm you reviewed this document. It is recorded with your verified account.`}</p>
            <div className="doc-confirm-meta">
              <div><strong>Document:</strong> {name}</div>
              {myTitle && <div><strong>Role:</strong> {myTitle}</div>}
              <div><strong>Placement:</strong> Page {page + 1} · {pendingSpot ? "Custom position" : "Bottom margin"}</div>
            </div>
            <div className="doc-confirm-sig"><img src={`data:image/png;base64,${png}`} alt="Your drawn signature" /></div>
            <div className="sh-dialog-actions">
              <button type="button" className="muted" disabled={busy} onClick={() => setSignConfirm(false)}>Cancel</button>
              <button type="button" disabled={busy} onClick={() => void confirmSign()}>{busy ? "Signing…" : "Sign"}</button>
            </div>
          </div>
        </div>
      )}

      {purposeOpen && (
        <div className="sh-scrim" role="presentation" onClick={() => setPurposeOpen(false)}>
          <div className="sh-dialog" role="dialog" aria-modal="true" aria-label="Document purpose" onClick={(e) => e.stopPropagation()}>
            <h2>Document purpose</h2>
            <div className="doc-choice-list" style={{ marginBottom: 4 }}>
              {([
                ["officer_list", "Officer list"],
                ["general", "Other organization document"],
              ] as const).map(([val, label]) => {
                const on = text(r.documentPurpose) === val;
                return (
                  <button key={val} type="button" className="doc-assign-row" style={{ minHeight: 48 }}
                    onClick={() => { setPurposeOpen(false); void runWorkflow({ command: "classify_document", purpose: val }, "Document updated successfully."); }}>
                    <span className="doc-assign-copy"><strong>{label}</strong></span>
                    <span className={on ? "doc-check-box on" : "doc-check-box"}>{on && <I.coCheck />}</span>
                  </button>
                );
              })}
            </div>
            <div className="sh-dialog-actions"><button type="button" className="muted" onClick={() => setPurposeOpen(false)}>Cancel</button></div>
          </div>
        </div>
      )}

      {confirmAction && (
        <div className="sh-scrim" role="presentation" onClick={() => setConfirmAction(null)}>
          <div className="sh-dialog" role="dialog" aria-modal="true" aria-label={confirmAction.title} onClick={(e) => e.stopPropagation()}>
            <h2>{confirmAction.title}</h2>
            <p>{confirmAction.message || "The original file and recorded signatures will be retained."}</p>
            <div className="sh-dialog-actions">
              <button type="button" className="muted" onClick={() => setConfirmAction(null)}>Cancel</button>
              <button type="button" disabled={busy} onClick={() => {
                const cfg = confirmAction;
                setConfirmAction(null);
                void runWorkflow(cfg.body ?? { command: cfg.command }, "Document updated successfully.");
              }}>Confirm</button>
            </div>
          </div>
        </div>
      )}

      {assignKind && (
        <AssignmentModal kind={assignKind} info={info} path={path}
          onClose={() => setAssignKind(null)}
          onSent={(msg) => { setAssignKind(null); toast(msg); void loadInfo(); }} />
      )}
    </div>
  );
}

// ---- Signatures & Details Tab (CoordinatorDocumentUi.signatures + showInfo + showReviews) ---------------------------

function SignaturesTab({ info, path, uid, coordinator, busy, pdfLoaded, loadingPdf, canExport, remarks, setRemarks, onJumpPage, onExport, onSignNow, onRefresh, onRequest, onPurpose, onConfirm, onReview }: {
  info: Info; path: string; uid: string; coordinator: boolean; busy: boolean; pdfLoaded: boolean; loadingPdf: boolean; canExport: boolean;
  remarks: string; setRemarks: (v: string) => void;
  onJumpPage: (pageIndex: number) => void;
  onExport: () => void;
  onSignNow: () => void; onRefresh: () => void; onRequest: (kind: "signatures" | "reviews") => void;
  onPurpose: () => void;
  onConfirm: (cfg: { command: string; title: string }) => void;
  onReview: (decision: "reviewed" | "rejected", remarks: string) => void;
}) {
  const r = info.record;
  const required = signers(r);
  const done = required.filter((s) => s.status === "signed").length;
  const cancelled = signingCancelled(r);
  const signingHere = info.maySign && needsSignature(r, uid, coordinator);
  const revs = reviewers(r);
  const myRev = revs.find((x) => x.userId === uid && x.status === "pending");
  const canSubmitReview = info.mayReview && myRev?.status === "pending" && r.archived !== true && !reviewCancelled(r);
  const [remErr, setRemErr] = useState("");
  const sigDesc = text(r.signing?.description);
  const sigDue = Number(r.signing?.dueAt ?? 0) || 0;
  const revDesc = text(r.reviewing?.description);
  const revDue = Number(r.reviewing?.dueAt ?? 0) || 0;

  const title = required.length === 0 ? "No signatures requested"
    : cancelled ? "Request cancelled"
    : done === required.length ? "Fully signed"
    : `${done} of ${required.length} signed`;
  const sub = required.length === 0 ? "When signatures are requested, each signer and their signature appear here."
    : cancelled ? "Signatures recorded before the request was cancelled stay in its history."
    : done === required.length ? (required.length === 1 ? "The signer has signed this document." : `All ${required.length} signers have signed this document.`)
    : `Waiting for ${waitSentence(required, uid, coordinator)}. Signers can sign in any order.`;

  const manage = info.mayManage && path.startsWith("organizationDocuments/") && r.archived !== true;
  const purpose = text(r.documentPurpose);
  const purposeLabel = purpose === "officer_list" ? "Officer list" : purpose === "general" ? "Other organization document" : "Not classified · select the document purpose";

  return (
    <div className="doc-sigs-scroll">
      <div className="doc-sigs-inner">
        <h2 className="doc-sigs-title">{title}</h2>
        <p className="doc-sigs-sub">{sub}</p>

        {(sigDesc || sigDue > 0) && required.length > 0 && (
          <div className="doc-req-info" style={{ marginTop: 10 }}>
            {sigDesc && <p><strong>Instructions:</strong> {sigDesc}</p>}
            {sigDue > 0 && (
              <span className={sigDue < Date.now() && done < required.length ? "doc-req-due overdue" : "doc-req-due"}>
                {sigDue < Date.now() && done < required.length ? `Overdue · Was due ${mediumDate(sigDue)}` : `Due ${mediumDate(sigDue)}`}
              </span>
            )}
          </div>
        )}

        {required.length > 0 && !cancelled && (
          <div className="doc-segs">
            {required.map((s, i) => (
              <span key={i} className={`doc-seg ${s.status === "signed" ? "signed" : mine(s, uid, coordinator) ? "yours" : ""}`} />
            ))}
          </div>
        )}

        {required.length > 0 && (
          <div className="sh-glass doc-timeline" style={{ marginTop: cancelled ? 16 : 0 }}>
            {required.map((s, i) => {
              const mark = s.status === "signed" ? "signed" : mine(s, uid, coordinator) ? "yours" : "waiting";
              const who = signerTitle(s.kind, s.position);
              return (
                <div key={i} className="doc-tl-row">
                  <div className="doc-tl-rail">
                    <span className={`doc-tl-node ${mark}`}>{mark === "signed" && <I.coCheck />}</span>
                    {i < required.length - 1 && <span className={`doc-tl-line ${mark === "signed" ? "signed" : ""}`} />}
                  </div>
                  <div className="doc-tl-body">
                    <div className="doc-tl-head">
                      <strong>{who}{mine(s, uid, coordinator) ? " (You)" : ""}</strong>
                      <KPill label={mark === "signed" ? "Signed" : mark === "yours" ? "Needs your signature" : "Waiting"}
                        tone={mark === "signed" ? "ok" : mark === "yours" ? "violet" : "muted"} />
                    </div>
                    {mark === "signed" && s.png && (
                      <div className="doc-sig-thumb"><img src={`data:image/png;base64,${s.png}`} alt={`Signature of ${who}`} /></div>
                    )}
                    <p className="doc-tl-meta">
                      {mark === "signed" ? (
                        <>
                          <span>{s.signedAt > 0 ? mediumDateTime(s.signedAt) : "Signed"}</span>
                          <button type="button" className="doc-page-jump" onClick={() => onJumpPage(s.page)}>
                            Page {s.page + 1}
                          </button>
                        </>
                      ) : (
                        <span>{[mark === "yours" ? "Waiting for your signature" : "Not signed yet", s.term].filter(Boolean).join(" · ")}</span>
                      )}
                    </p>
                  </div>
                </div>
              );
            })}
          </div>
        )}

        <div className="doc-stack">
          {signingHere && (
            <button type="button" className="k-button primary" disabled={busy} onClick={onSignNow}>
              <I.pen />Sign now
            </button>
          )}
          {canExport && (
            <button type="button" className="k-button" disabled={busy} onClick={onExport}>
              <I.download />Save signed copy
            </button>
          )}
          {info.mayManage && required.length === 0 && r.archived !== true && supportsSigning(r) && (
            <button type="button" className="k-button primary" disabled={busy}
              onClick={() => {
                if (pdfLoaded) onRequest("signatures");
                else if (loadingPdf) toast("Wait for the PDF preview to finish loading.");
                else toast("Signatures require a PDF. Open the original to review other file types, or upload a PDF for signing.");
              }}>
              <I.pen />Request signatures
            </button>
          )}
          {!supportsSigning(r) && (
            <KNote>This file can be reviewed in its original app. Upload a PDF to use digital signing.</KNote>
          )}
          {info.mayManage && required.length > 0 && done < required.length && !cancelled && (
            <button type="button" className="k-button danger" disabled={busy}
              onClick={() => onConfirm({ command: "cancel_signatures", title: "Cancel the incomplete signature request?" })}>
              Cancel signature request
            </button>
          )}
        </div>

        {(revs.length > 0 || reviewCancelled(r)) && (<>
          <KSection title="Document reviews" />
          {(revDesc || revDue > 0) && (
            <div className="doc-req-info">
              {revDesc && <p><strong>Review focus:</strong> {revDesc}</p>}
              {revDue > 0 && (
                <span className={revDue < Date.now() && revs.some((rv) => rv.status === "pending") ? "doc-req-due overdue" : "doc-req-due"}>
                  {revDue < Date.now() && revs.some((rv) => rv.status === "pending") ? `Overdue · Was due ${mediumDate(revDue)}` : `Due ${mediumDate(revDue)}`}
                </span>
              )}
            </div>
          )}
          {reviewCancelled(r) && <p className="off-fine" style={{ marginBottom: 10 }}>This review request was cancelled. Earlier decisions remain recorded.</p>}
          {revs.length > 0 && (
            <KGroup gap={14}>
              {revs.map((rv, i) => {
                const icon = rv.status === "reviewed" ? I.coCheck : rv.status === "rejected" ? I.alert : I.clipboard;
                const tone = rv.status === "reviewed" ? "green" : rv.status === "rejected" ? "rose" : "orange";
                const pill = rv.status === "reviewed" ? ["Reviewed", "ok"] as const
                  : rv.status === "rejected" ? ["Changes requested", "bad"] as const : ["For review", "warn"] as const;
                return (
                  <div key={i} style={{ paddingBottom: rv.remarks ? 8 : 0 }}>
                    <KRow lead={<KTile icon={icon} tone={tone} />}
                      title={`${rv.position || "Officer"}${rv.userId === uid ? " (You)" : ""}`}
                      meta={[rv.term, rv.respondedAt > 0 ? mediumDateTime(rv.respondedAt) : ""].filter(Boolean).join(" · ")}
                      trail={<KPill label={pill[0]} tone={pill[1]} />} below />
                    {rv.remarks && (
                      <div style={{ padding: "0 14px 4px" }}>
                        <div className={rv.status === "rejected" ? "doc-rev-remarks rejected" : "doc-rev-remarks"}>
                          {rv.remarks}
                        </div>
                      </div>
                    )}
                  </div>
                );
              })}
            </KGroup>
          )}
        </>)}

        {canSubmitReview && (
          <div className="k-card" style={{ marginBottom: 14 }}>
            <div className="k-field" style={{ marginBottom: 8 }}>
              <label className="k-field-label" htmlFor="doc-rev-remarks">Review remarks</label>
              <textarea id="doc-rev-remarks" className="k-input" value={remarks} maxLength={2000} placeholder="Required if requesting changes"
                onChange={(e) => { setRemarks(e.target.value); if (remErr) setRemErr(""); }} />
              {remErr && <p className="k-field-err" role="alert"><I.alert /><span>{remErr}</span></p>}
            </div>
            <div className="doc-review-btns">
              <button type="button" className="k-button danger" disabled={busy} onClick={() => {
                if (!remarks.trim()) { setRemErr("Add remarks explaining what needs to change."); return; }
                onReview("rejected", remarks.trim());
              }}>Request changes</button>
              <button type="button" className="k-button primary" disabled={busy} onClick={() => onReview("reviewed", remarks.trim())}>
                <I.coCheck />Approve
              </button>
            </div>
          </div>
        )}

        <div className="doc-stack">
          {info.mayManage && revs.length === 0 && r.archived !== true && (
            <button type="button" className="k-button" disabled={busy} onClick={() => onRequest("reviews")}>
              <I.clipboard />Assign a review
            </button>
          )}
          {info.mayManage && revs.some((x) => x.status === "pending") && !reviewCancelled(r) && (
            <button type="button" className="k-button danger" disabled={busy}
              onClick={() => onConfirm({ command: "cancel_reviews", title: "Cancel the incomplete review request?" })}>
              Cancel review request
            </button>
          )}
        </div>

        {!info.maySign && needsSignature(r, uid, coordinator) && myRev?.status === "pending" && (
          <KNote>Complete your assigned review before signing this document.</KNote>
        )}

        <KSection title={manage ? "Manage document" : "Status"}
          trailing={<button type="button" className="k-section-link" onClick={onRefresh}>Refresh</button>} />
        {manage ? (<>
          <KGroup gap={10}>
            <KRow lead={<KTile icon={I.clipboard} tone="violet" />} title="Document purpose" meta={purposeLabel}
              onClick={busy ? undefined : onPurpose} />
          </KGroup>
          <div className="doc-stack">
            <button type="button" className="k-button danger" disabled={busy}
              onClick={() => onConfirm({ command: "archive_document", title: "Archive this document?" })}>
              Archive document
            </button>
          </div>
        </>) : (
          <p className="off-fine">Signatures and reviews update here as people act. Use Refresh to check now.</p>
        )}
      </div>
    </div>
  );
}

// ---- Assignment Modal (DocumentAssignmentDialog.kt) ---------------------------------------------------------------

function AssignmentModal({ kind, info, path, onClose, onSent }: {
  kind: "signatures" | "reviews"; info: Info; path: string; onClose: () => void; onSent: (msg: string) => void;
}) {
  const { uid } = useSession();
  const orgId = text(info.record.organizationId);
  const renewal = path.startsWith("renewalRequirements/");
  const reviews = kind === "reviews";

  const officers = useLive(async () => (await query("memberships", { where: { organizationId: orgId, status: "approved", role: "officer" } }))
    .filter((m) => text(m.data.studentId) !== uid && (!text(m.data.officerTerm) || !info.term || text(m.data.officerTerm).replace(/\s/g, "") === info.term.replace(/\s/g, ""))),
  [orgId, uid, info.term]);

  const [picked, setPicked] = useState<Set<string>>(new Set());
  const [includeCoord, setIncludeCoord] = useState(renewal);
  const [description, setDescription] = useState("");
  const [due, setDue] = useState("");
  const [category, setCategory] = useState(renewal ? "Renewal" : "Organization");
  const [busy, setBusy] = useState(false);
  const [err, setErr] = useState("");

  const toggle = (membershipId: string) => setPicked((prev) => {
    const next = new Set(prev);
    if (next.has(membershipId)) next.delete(membershipId);
    else if (next.size >= 12) { setErr("You can select at most 12 officers."); return prev; }
    else next.add(membershipId);
    if (err) setErr("");
    return next;
  });

  async function send() {
    if (reviews && picked.size === 0) { setErr("Select at least one current officer."); return; }
    if (picked.size > 12) { setErr("You can select at most 12 officers."); return; }
    setBusy(true); setErr("");
    try {
      const dueAt = due ? new Date(`${due}T23:59:59.999`).getTime() : 0;
      if (due && (!Number.isFinite(dueAt) || dueAt > 4102444800000)) {
        setErr("Choose a valid due date."); setBusy(false); return;
      }
      await orgWorkflow({
        command: reviews ? "request_reviews" : "request_signatures",
        path,
        officerIds: [...picked],
        includeCoordinator: !reviews && includeCoord,
        description: description.trim(),
        dueAt,
        documentCategory: category,
      });
      onSent(reviews ? "Review assigned." : "Signatures requested.");
    } catch (e) {
      setErr(e instanceof Error ? e.message : "Couldn't send the request.");
    } finally {
      setBusy(false);
    }
  }

  return (
    <div className="sh-scrim" role="presentation" onClick={busy ? undefined : onClose}>
      <div className="doc-modal" role="dialog" aria-modal="true" aria-label={reviews ? "Assign a review" : "Request signatures"}
        onClick={(e) => e.stopPropagation()}>
        <h2>{reviews ? "Assign a review" : "Request signatures"}</h2>
        <div className="doc-modal-body">
          <KNote>{reviews ? "Choose the current officers who should review this document." : "The President always signs. Choose anyone else who also needs to sign."}</KNote>

          <p className="k-field-label">{reviews ? "Reviewers" : "Also signing"}</p>
          {officers.error ? <p className="k-field-err"><I.alert /><span>{officers.error}</span></p>
            : !officers.data ? <p className="k-loading">Loading officers…</p>
            : (
              <div className="doc-assign-list">
                {officers.data.map((m) => {
                  const name = text(m.data.fullName) || "Officer", pos = text(m.data.position), on = picked.has(m.id);
                  return (
                    <button key={m.id} type="button" role="checkbox" aria-checked={on} className="doc-assign-row" onClick={() => toggle(m.id)}>
                      <span className="sh-face" style={{ width: 36, height: 36, background: colorFor(name), fontSize: 13 }} aria-hidden="true">{initials(name)}</span>
                      <span className="doc-assign-copy"><strong>{name}</strong>{pos && <small>{pos}</small>}</span>
                      <span className={on ? "doc-check-box on" : "doc-check-box"} aria-hidden="true">{on && <I.coCheck />}</span>
                    </button>
                  );
                })}
                {!reviews && (
                  <button type="button" role="checkbox" aria-checked={includeCoord} className="doc-assign-row"
                    onClick={() => setIncludeCoord((c) => !c)}>
                    <span className="sh-face" style={{ width: 36, height: 36, background: colorFor("Coordinator"), fontSize: 13 }} aria-hidden="true">C</span>
                    <span className="doc-assign-copy"><strong>Coordinator</strong><small>Campus coordinator</small></span>
                    <span className={includeCoord ? "doc-check-box on" : "doc-check-box"} aria-hidden="true">{includeCoord && <I.coCheck />}</span>
                  </button>
                )}
              </div>
            )}
          {officers.data?.length === 0 && <p className="off-fine" style={{ marginBottom: 8 }}>No current officers are assigned to this organization.</p>}
          {err && <p className="k-field-err" role="alert"><I.alert /><span>{err}</span></p>}

          <div className="k-field" style={{ marginTop: 8 }}>
            <label className="k-field-label" htmlFor="doc-assign-desc">Description (optional)</label>
            <textarea id="doc-assign-desc" className="k-input" rows={3} maxLength={1000} value={description}
              placeholder={reviews ? "What should reviewers check?" : "Add context or instructions for signers"}
              onChange={(e) => setDescription(e.target.value)} />
          </div>

          <div className="k-field">
            <label className="k-field-label" htmlFor="doc-assign-due">Due date</label>
            <div className="doc-due-row">
              <input id="doc-assign-due" type="date" min={todayIso()} className="doc-due-input" value={due} onChange={(e) => setDue(e.target.value)} />
              {due && <button type="button" className="k-section-link" onClick={() => setDue("")}>Clear</button>}
            </div>
          </div>

          {reviews && (
            <div className="k-field">
              <label className="k-field-label" htmlFor="doc-assign-cat">Document category</label>
              <select id="doc-assign-cat" className="k-input" value={category} disabled={renewal} onChange={(e) => setCategory(e.target.value)}>
                {["Organization", "Renewal", "Activity", "Reports"].map((c) => <option key={c} value={c}>{c}</option>)}
              </select>
            </div>
          )}
        </div>
        <div className="sh-dialog-actions">
          <button type="button" className="muted" disabled={busy} onClick={onClose}>Cancel</button>
          <button type="button" disabled={busy} onClick={() => void send()}>{busy ? "Sending…" : reviews ? "Assign" : "Send request"}</button>
        </div>
      </div>
    </div>
  );
}
