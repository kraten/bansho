/*
 * Pictures placed on pages, as Android's `PictureShelf` and
 * `PagePainter.drawPicture` show them: read from the blob store by hash,
 * decoded no larger than they need to be, drawn to fill their box and cleared
 * where the eraser has been. A picture whose file is loading, or missing, is
 * an empty frame, so it can still be found and taken away.
 */

import type { Sweep } from "../model/eraser";
import { isIdentity, isValidHash, MAX_ERASED_POINTS, type Erasure, type ImageElement } from "../model/pageFile";

/** A picture is decoded at most this many pixels along its longer side, as on Android. */
export const PICTURE_MAX_SIDE = 2048;
/** The most decoded pictures kept, in bytes of pixels, as Android's cache. */
const CACHE_BYTES = 96 * 1024 * 1024;
/** The most pixels along either side of a picture with erasing in it, as it is laid down to be drawn. */
const MAX_LAYER_PIXELS = 4096;

const MISSING_FILL = "rgb(236, 238, 241)";
const MISSING_EDGE = "rgb(195, 199, 209)";

type BlobSource = (hash: string) => Promise<Blob | null>;

interface Entry {
  state: "loading" | "ready" | "missing";
  image: ImageBitmap | null;
  bytes: number;
}

let source: BlobSource | null = null;
const pictures = new Map<string, Entry>();
let cachedBytes = 0;
const listeners = new Set<() => void>();

/**
 * Where pictures come from: the library store's `blob()`. Pictures that could
 * not be found before are looked for again in the new source.
 */
export function setBlobSource(next: (hash: string) => Promise<Blob | null>): void {
  source = next;
  for (const [hash, entry] of pictures) {
    if (entry.state !== "ready") pictures.delete(hash);
  }
  notify();
}

/** Tells `listener` each time a picture arrives, so the page can be drawn again with it. Returns a way to stop. */
export function onPictureArrived(listener: () => void): () => void {
  listeners.add(listener);
  return () => listeners.delete(listener);
}

function notify(): void {
  for (const listener of listeners) listener();
}

/**
 * The decoded picture stored under `hash`, or null while it loads, when it is
 * missing or cannot be read, or before there is a source. Reading starts the
 * first time a picture is asked for.
 */
export function pictureImage(hash: string): ImageBitmap | null {
  const known = pictures.get(hash);
  if (known) {
    if (known.state !== "ready") return null;
    // Most recently used last, so the oldest is let go first.
    pictures.delete(hash);
    pictures.set(hash, known);
    return known.image;
  }
  // A hash comes out of a stored note. Only a well-formed one is ever looked up.
  if (!source || !isValidHash(hash)) return null;
  const entry: Entry = { state: "loading", image: null, bytes: 0 };
  pictures.set(hash, entry);
  void load(source, hash, entry);
  return null;
}

/** Whether a picture is on its way, here, or not to be had. */
export function pictureState(hash: string): "loading" | "ready" | "missing" {
  return pictures.get(hash)?.state ?? (source && isValidHash(hash) ? "loading" : "missing");
}

async function load(from: BlobSource, hash: string, entry: Entry): Promise<void> {
  try {
    const blob = await from(hash);
    if (!blob || typeof createImageBitmap === "undefined") {
      entry.state = "missing";
      return;
    }
    // Turned upright as the file's orientation tag says, as the browser does for any picture.
    let image = await createImageBitmap(blob);
    const longer = Math.max(image.width, image.height);
    if (longer > PICTURE_MAX_SIDE) {
      const scale = PICTURE_MAX_SIDE / longer;
      const smaller = await createImageBitmap(image, {
        resizeWidth: Math.max(1, Math.round(image.width * scale)),
        resizeHeight: Math.max(1, Math.round(image.height * scale)),
        resizeQuality: "high",
      });
      image.close();
      image = smaller;
    }
    entry.image = image;
    entry.bytes = image.width * image.height * 4;
    entry.state = "ready";
    cachedBytes += entry.bytes;
    trim(hash);
    notify();
  } catch {
    entry.state = "missing";
  }
}

/** Lets the oldest pictures go once they take more room than the cache allows, never the one just read. */
function trim(keep: string): void {
  for (const [hash, entry] of pictures) {
    if (cachedBytes <= CACHE_BYTES) return;
    if (hash === keep || entry.state !== "ready") continue;
    pictures.delete(hash);
    cachedBytes -= entry.bytes;
  }
}

/**
 * A picture filling its box from (0, 0) to its width and height, in its own
 * space: the caller has applied its transform. It is cleared where the
 * eraser has been, so what is beneath shows; when its file is loading or
 * missing, it is the empty frame it would fill.
 */
export function drawPicture(ctx: CanvasRenderingContext2D, element: ImageElement): void {
  const { width, height } = element;
  const image = pictureImage(element.file);
  if (!image) {
    drawMissing(ctx, width, height);
    return;
  }
  if (element.erased.length === 0) {
    ctx.drawImage(image, 0, 0, width, height);
    return;
  }
  const layer = erasedLayer(ctx, element, image);
  if (layer) ctx.drawImage(layer, 0, 0, width, height);
}

/** The empty frame of a picture whose file is not here: a quiet fill with a one point edge, as Android draws it. */
export function drawMissing(ctx: CanvasRenderingContext2D, width: number, height: number): void {
  ctx.save();
  ctx.fillStyle = MISSING_FILL;
  ctx.fillRect(0, 0, width, height);
  ctx.strokeStyle = MISSING_EDGE;
  ctx.lineWidth = 1;
  ctx.strokeRect(0, 0, width, height);
  ctx.restore();
}

const layers = new WeakMap<ImageElement, { readonly key: string; readonly canvas: HTMLCanvasElement | OffscreenCanvas }>();

/**
 * The picture laid down on a surface of its own, about the size it shows,
 * with the eraser's paths cleared out of it: Android's `saveLayer` and
 * `BlendMode.CLEAR`.
 */
function erasedLayer(ctx: CanvasRenderingContext2D, element: ImageElement, image: ImageBitmap): HTMLCanvasElement | OffscreenCanvas | null {
  const { width, height } = element;
  const m = ctx.getTransform();
  const scale = Math.sqrt(Math.abs(m.a * m.d - m.b * m.c)) || 1;
  // In steps, so zooming does not lay the picture down again every frame.
  let step = 2 ** (Math.ceil(Math.log2(scale) * 2) / 2);
  step = Math.min(step, MAX_LAYER_PIXELS / Math.max(width, height));
  const pixelWidth = Math.max(1, Math.ceil(width * step));
  const pixelHeight = Math.max(1, Math.ceil(height * step));
  const key = `${pixelWidth}x${pixelHeight}`;
  const known = layers.get(element);
  if (known && known.key === key) return known.canvas;
  const canvas = surface(pixelWidth, pixelHeight);
  const layer = canvas?.getContext("2d") as CanvasRenderingContext2D | OffscreenCanvasRenderingContext2D | null | undefined;
  if (!canvas || !layer) return null;
  layer.drawImage(image, 0, 0, pixelWidth, pixelHeight);
  layer.scale(pixelWidth / width, pixelHeight / height);
  layer.globalCompositeOperation = "destination-out";
  layer.strokeStyle = "#000";
  layer.fillStyle = "#000";
  layer.lineCap = "round";
  layer.lineJoin = "round";
  for (const erasure of element.erased) clearAlong(layer, erasure);
  layers.set(element, { key, canvas });
  return canvas;
}

/** Clears a stroke `2 × radius` wide with round ends along an erasure's path; one point clears a dot. */
function clearAlong(layer: CanvasRenderingContext2D | OffscreenCanvasRenderingContext2D, erasure: Erasure): void {
  const { points, radius } = erasure;
  if (points.length < 2) return;
  if (points.length < 4) {
    layer.beginPath();
    layer.arc(points[0]!, points[1]!, radius, 0, Math.PI * 2);
    layer.fill();
    return;
  }
  layer.lineWidth = radius * 2;
  layer.beginPath();
  layer.moveTo(points[0]!, points[1]!);
  for (let i = 2; i + 1 < points.length; i += 2) layer.lineTo(points[i]!, points[i + 1]!);
  layer.stroke();
}

function surface(width: number, height: number): HTMLCanvasElement | OffscreenCanvas | null {
  if (typeof OffscreenCanvas !== "undefined") return new OffscreenCanvas(width, height);
  if (typeof document === "undefined") return null;
  const canvas = document.createElement("canvas");
  canvas.width = width;
  canvas.height = height;
  return canvas;
}

/**
 * The eraser on a picture, as Android's `PictureEraser.erase`: where it
 * passes, the picture is cleared, kept as erasures in the picture's own box
 * so the file is never changed. One rub of the eraser is one erasure,
 * however many frames it is gathered over: a run that carries on from where
 * the last erasure ended extends it. Returns the picture with the run of
 * `sweeps` (page points) cleared from it, or null when the run never reached
 * it. Erasing past the most a picture keeps is left out.
 */
export function erasePicture(picture: ImageElement, sweeps: readonly Sweep[]): ImageElement | null {
  const local = isIdentity(picture.transform) ? sweeps : toLocal(sweeps, picture.transform);
  if (!local) return null;
  const erased: Erasure[] = [...picture.erased];
  let total = erased.reduce((sum, erasure) => sum + erasure.points.length / 2, 0);
  let touched = false;
  let run: number[] = [];
  let radius = 0;

  const keep = (): void => {
    if (run.length === 0) return;
    const points = run;
    run = [];
    const last = erased[erased.length - 1];
    // Carrying on from where the last erasure stopped: the same rub, gathered over another frame.
    if (
      last &&
      last.radius === radius &&
      last.points[last.points.length - 2] === points[0] &&
      last.points[last.points.length - 1] === points[1]
    ) {
      const added = points.length / 2 - 1;
      if (added <= 0 || total + added > MAX_ERASED_POINTS) return;
      erased[erased.length - 1] = { points: [...last.points, ...points.slice(2)], radius };
      total += added;
    } else {
      if (total + points.length / 2 > MAX_ERASED_POINTS) return;
      erased.push({ points, radius });
      total += points.length / 2;
    }
  };

  for (const sweep of local) {
    if (!reaches(sweep, picture.width, picture.height)) {
      keep();
      continue;
    }
    touched = true;
    const follows = run.length >= 2 && radius === sweep.radius && run[run.length - 2] === sweep.x0 && run[run.length - 1] === sweep.y0;
    if (!follows) {
      keep();
      radius = sweep.radius;
      run.push(sweep.x0, sweep.y0);
    }
    if (sweep.x1 !== sweep.x0 || sweep.y1 !== sweep.y0) run.push(sweep.x1, sweep.y1);
  }
  keep();
  return touched ? { ...picture, erased } : null;
}

/** Sweeps in an element's own space: the points mapped back, the radius by the transform's uniform scale. */
function toLocal(sweeps: readonly Sweep[], [a, b, c, d, e, f]: readonly number[]): Sweep[] | null {
  const det = a! * d! - b! * c!;
  if (det === 0 || !Number.isFinite(det)) return null;
  const map = (x: number, y: number): [number, number] => {
    const dx = x - e!;
    const dy = y - f!;
    return [(d! * dx - c! * dy) / det, (a! * dy - b! * dx) / det];
  };
  const shrink = 1 / Math.sqrt(Math.abs(det));
  return sweeps.map((sweep) => {
    const [x0, y0] = map(sweep.x0, sweep.y0);
    const [x1, y1] = map(sweep.x1, sweep.y1);
    return { x0, y0, x1, y1, radius: sweep.radius * shrink };
  });
}

/** True when the sweep's capsule reaches into the box from (0, 0) to (`width`, `height`). */
function reaches(sweep: Sweep, width: number, height: number): boolean {
  const left = Math.min(sweep.x0, sweep.x1) - sweep.radius;
  const right = Math.max(sweep.x0, sweep.x1) + sweep.radius;
  const top = Math.min(sweep.y0, sweep.y1) - sweep.radius;
  const bottom = Math.max(sweep.y0, sweep.y1) + sweep.radius;
  return right >= 0 && left <= width && bottom >= 0 && top <= height;
}
