import { boxes, CAPTION_SCALE, type Spot } from "./signing";

export type PdfExportMark = {
  png: string;
  page: number;
  spot: Spot | null;
  caption: string;
};

type RenderedPage = {
  jpegBytes: Uint8Array;
  pixelWidth: number;
  pixelHeight: number;
  pointWidth: number;
  pointHeight: number;
};

function loadImage(src: string): Promise<HTMLImageElement> {
  return new Promise((resolve, reject) => {
    const img = new Image();
    img.onload = () => resolve(img);
    img.onerror = () => reject(new Error("Could not load signature image."));
    img.src = src;
  });
}

/** Builds a valid PDF 1.4 document from rendered JPEG page images without external dependencies. */
function buildPdfFromJpegs(pages: RenderedPage[]): Uint8Array {
  const enc = new TextEncoder();
  const parts: Uint8Array[] = [];
  const offsets: number[] = [0]; // object 0 is free
  let length = 0;

  const pushBytes = (bytes: Uint8Array) => { parts.push(bytes); length += bytes.length; };
  const pushStr = (s: string) => pushBytes(enc.encode(s));
  const beginObj = (id: number) => { offsets[id] = length; pushStr(`${id} 0 obj\n`); };
  const endObj = () => pushStr("\nendobj\n");

  pushStr("%PDF-1.4\n%\xFF\xFF\xFF\xFF\n");

  // Object 1: Catalog, Object 2: Pages. Each page uses 3 objects: Page, Contents, Image XObject.
  const pageCount = pages.length;
  const pageIds = pages.map((_, i) => 3 + i * 3);

  beginObj(1);
  pushStr("<< /Type /Catalog /Pages 2 0 R >>");
  endObj();

  beginObj(2);
  pushStr(`<< /Type /Pages /Kids [${pageIds.map((id) => `${id} 0 R`).join(" ")}] /Count ${pageCount} >>`);
  endObj();

  pages.forEach((p, i) => {
    const pageId = 3 + i * 3;
    const contentId = pageId + 1;
    const imageId = pageId + 2;
    const w = p.pointWidth.toFixed(2);
    const h = p.pointHeight.toFixed(2);
    const contentStream = `q\n${w} 0 0 ${h} 0 0 cm\n/Im0 Do\nQ`;

    beginObj(pageId);
    pushStr(`<< /Type /Page /Parent 2 0 R /MediaBox [0 0 ${w} ${h}] /Resources << /XObject << /Im0 ${imageId} 0 R >> >> /Contents ${contentId} 0 R >>`);
    endObj();

    beginObj(contentId);
    pushStr(`<< /Length ${contentStream.length} >>\nstream\n${contentStream}\nendstream`);
    endObj();

    beginObj(imageId);
    pushStr(`<< /Type /XObject /Subtype /Image /Width ${p.pixelWidth} /Height ${p.pixelHeight} /ColorSpace /DeviceRGB /BitsPerComponent 8 /Filter /DCTDecode /Length ${p.jpegBytes.length} >>\nstream\n`);
    pushBytes(p.jpegBytes);
    pushStr("\nendstream");
    endObj();
  });

  const xrefStart = length;
  const totalObjects = 2 + pageCount * 3 + 1;
  pushStr(`xref\n0 ${totalObjects}\n0000000000 65535 f \n`);
  for (let i = 1; i < totalObjects; i++) {
    pushStr(`${String(offsets[i]!).padStart(10, "0")} 00000 n \n`);
  }
  pushStr(`trailer\n<< /Size ${totalObjects} /Root 1 0 R >>\nstartxref\n${xrefStart}\n%%EOF`);

  const out = new Uint8Array(length);
  let pos = 0;
  for (const part of parts) { out.set(part, pos); pos += part.length; }
  return out;
}

function safePdfFileName(filename: string) {
  const base = filename
    .trim()
    .replace(/\.pdf$/i, "")
    .replace(/[/\\:*?"<>|]+/g, "-")
    .replace(/\s+/g, " ")
    .trim();
  return (base || "Document") + "-signed.pdf";
}

/** Exports a signed PDF copy with every recorded signature and its caption placed exactly like CoordinatorPdfExport. */
export async function exportSignedPdf(pdfDoc: any, marks: PdfExportMark[], filename: string): Promise<{ truncated: boolean }> {
  if (!pdfDoc || marks.length === 0) throw new Error("Nothing to export.");

  const settled = await Promise.allSettled(
    marks.map(async (m) => ({
      ...m,
      img: await loadImage(`data:image/png;base64,${m.png}`),
    })),
  );
  const loadedMarks = settled
    .filter((r): r is PromiseFulfilledResult<PdfExportMark & { img: HTMLImageElement }> => r.status === "fulfilled")
    .map((r) => r.value);
  if (loadedMarks.length === 0) throw new Error("Could not load any signature image.");

  const total = Number(pdfDoc.numPages) || 0;
  const numPages = Math.min(60, total);
  const truncated = total > 60;
  const rendered: RenderedPage[] = [];
  const canvas = document.createElement("canvas");
  const MAX_CANVAS_PIXELS = 12_000_000;

  try {
    for (let p = 0; p < numPages; p++) {
      const page = await pdfDoc.getPage(p + 1);
      const base = page.getViewport({ scale: 1 });
      let renderScale = Math.min(2, Math.max(1.4, 1400 / Math.max(1, base.width)));
      const rawArea = base.width * base.height * renderScale * renderScale;
      if (rawArea > MAX_CANVAS_PIXELS) {
        renderScale = Math.sqrt(MAX_CANVAS_PIXELS / Math.max(1, base.width * base.height));
      }
      const viewport = page.getViewport({ scale: renderScale });

      canvas.width = Math.max(1, Math.round(viewport.width));
      canvas.height = Math.max(1, Math.round(viewport.height));
      const ctx = canvas.getContext("2d")!;
      ctx.fillStyle = "#ffffff";
      ctx.fillRect(0, 0, canvas.width, canvas.height);
      await page.render({ canvas, canvasContext: ctx, viewport }).promise;

      const pageMarks = loadedMarks.filter((m) => m.page === p);
      if (pageMarks.length > 0) {
        const laid = boxes(base.width, base.height, pageMarks.map((m) => m.spot));
        pageMarks.forEach((m, i) => {
          const b = laid[i]!;
          const x = b.left * renderScale;
          const y = b.top * renderScale;
          const w = b.width * renderScale;
          const h = b.height * renderScale;

          // Preserve signature aspect ratio inside its box, centered like Android LosslessFactory / FIT_CENTER.
          const imgRatio = m.img.naturalWidth / Math.max(1, m.img.naturalHeight);
          const boxRatio = w / Math.max(1, h);
          let dw = w, dh = h;
          if (imgRatio > boxRatio) dh = w / imgRatio;
          else dw = h * imgRatio;
          ctx.drawImage(m.img, x + (w - dw) / 2, y + (h - dh) / 2, dw, dh);

          if (m.caption.trim()) {
            let fontSize = h * CAPTION_SCALE;
            ctx.font = `${fontSize}px Helvetica, Arial, sans-serif`;
            while (fontSize > 4 * renderScale && ctx.measureText(m.caption).width > w + 40 * renderScale) {
              fontSize -= 0.5 * renderScale;
              ctx.font = `${fontSize}px Helvetica, Arial, sans-serif`;
            }
            const tw = ctx.measureText(m.caption).width;
            const cx = Math.min(Math.max(2 * renderScale, x + (w - tw) / 2), Math.max(2 * renderScale, canvas.width - tw - 2 * renderScale));
            ctx.fillStyle = "#4A4566";
            ctx.textBaseline = "bottom";
            ctx.fillText(m.caption, cx, y - 1.5 * renderScale);
          }
        });
      }

      const blob = await new Promise<Blob>((resolve, reject) =>
        canvas.toBlob((b) => (b ? resolve(b) : reject(new Error("Could not encode PDF page."))), "image/jpeg", 0.9),
      );
      const jpegBytes = new Uint8Array(await blob.arrayBuffer());
      rendered.push({
        jpegBytes,
        pixelWidth: canvas.width,
        pixelHeight: canvas.height,
        pointWidth: base.width,
        pointHeight: base.height,
      });
    }
  } finally {
    canvas.width = 0;
    canvas.height = 0;
  }

  const pdfBytes = buildPdfFromJpegs(rendered);
  const cleanName = safePdfFileName(filename);
  const blob = new Blob([pdfBytes.buffer as ArrayBuffer], { type: "application/pdf" });

  // Prefer native Share sheet on iOS / mobile where Blob <a download> can be ignored or hijack the PWA view.
  const file = typeof File !== "undefined" ? new File([blob], cleanName, { type: "application/pdf" }) : null;
  if (file && typeof navigator !== "undefined" && navigator.canShare?.({ files: [file] })) {
    try {
      await navigator.share({ files: [file], title: cleanName });
      return { truncated };
    } catch (e) {
      if (e instanceof Error && e.name === "AbortError") return { truncated };
    }
  }

  const url = URL.createObjectURL(blob);
  const a = document.createElement("a");
  a.href = url;
  a.download = cleanName;
  a.rel = "noopener";
  document.body.appendChild(a);
  a.click();
  a.remove();
  window.setTimeout(() => URL.revokeObjectURL(url), 60_000);
  return { truncated };
}
