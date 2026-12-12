import { StrokeCapture } from "../ink/capture";
import { boxesMeet, drawStroke, eraserTouches, strokeBounds, type Box } from "../ink/draw";
import { nextId } from "../model/ids";
import { IDENTITY, type PageFile, type StrokeElement } from "../model/pageFile";
import { decodeStroke, encodeStroke } from "../model/strokeCodec";
import type { Editor } from "./editor";
import { ERASER_RADII, brushOf, type ToolState } from "./tools";

/** Room kept clear of the bars above the page and the tray below it, in CSS pixels. */
const ROOM_TOP = 76;
const ROOM_BOTTOM = 148;
const ROOM_SIDE = 24;
/** The page is never drawn larger than this many CSS pixels to a point when it is fitted. */
const FIT_LIMIT = 1.5;

interface View {
  scale: number;
  x: number;
  y: number;
}

interface Drawing {
  kind: "draw";
  pointerId: number;
  capture: StrokeCapture;
}

interface Erasing {
  kind: "erase";
  pointerId: number;
  before: PageFile;
  last: { x: number; y: number };
}

interface Panning {
  kind: "pan";
  pointerId: number;
  lastX: number;
  lastY: number;
}

type Action = Drawing | Erasing | Panning;

/**
 * The page on screen: two canvases the size of the window, one with the page
 * and its finished strokes, one above it with the stroke being written. The
 * page is drawn again from its strokes whenever the view moves, so it is
 * sharp at every zoom; each finished stroke is drawn from the samples that
 * were stored, so what stays on screen is exactly what is saved.
 *
 * A pen, a mouse or a finger writes. Once a pen has been seen, fingers only
 * move the page, so a resting hand never writes; two fingers move and zoom
 * it, as does a trackpad pinch, and the wheel scrolls it.
 */
export class Surface {
  private readonly dry: HTMLCanvasElement;
  private readonly wet: HTMLCanvasElement;
  private readonly dryContext: CanvasRenderingContext2D;
  private readonly wetContext: CanvasRenderingContext2D;
  private width = 0;
  private height = 0;
  private ratio = 1;
  private view: View = { scale: 1, x: 0, y: 0 };
  /** Whether the page still follows the window's width, as it does until it is zoomed. */
  private fitted = true;
  private sorted: { page: PageFile | null; strokes: StrokeElement[] } = { page: null, strokes: [] };
  private action: Action | null = null;
  private readonly touches = new Map<number, { x: number; y: number }>();
  private pinch: { distance: number; x: number; y: number } | null = null;
  private penSeen = false;
  private hover: { x: number; y: number } | null = null;
  private frame = 0;
  private spaceHeld = false;

  constructor(
    private readonly stage: HTMLElement,
    private readonly editor: Editor,
    private readonly tools: () => ToolState,
  ) {
    this.dry = this.canvas("page-dry");
    this.wet = this.canvas("page-wet");
    this.dryContext = this.dry.getContext("2d")!;
    this.wetContext = this.wet.getContext("2d")!;
    new ResizeObserver(() => this.resize()).observe(stage);
    this.resize();
    this.listen();
    editor.onChange(() => this.redraw());
  }

  /** Draws everything again, on the next frame. */
  redraw(): void {
    if (this.frame) return;
    this.frame = requestAnimationFrame(() => {
      this.frame = 0;
      this.paintDry();
      this.paintWet();
    });
  }

  /** The eraser's ring follows the tool; called when the tool changes. */
  toolChanged(): void {
    if (this.tools().tool !== "eraser") this.hover = null;
    this.redraw();
  }

  private canvas(name: string): HTMLCanvasElement {
    const canvas = document.createElement("canvas");
    canvas.className = name;
    canvas.setAttribute("aria-hidden", "true");
    this.stage.append(canvas);
    return canvas;
  }

  // ---- The view -------------------------------------------------------------------------

  private resize(): void {
    const rect = this.stage.getBoundingClientRect();
    const page = this.editor.page;
    const topPoint = (ROOM_TOP - this.view.y) / this.view.scale;
    const firstLayout = this.width === 0;
    this.width = rect.width;
    this.height = rect.height;
    this.ratio = window.devicePixelRatio || 1;
    for (const canvas of [this.dry, this.wet]) {
      canvas.width = Math.max(1, Math.round(rect.width * this.ratio));
      canvas.height = Math.max(1, Math.round(rect.height * this.ratio));
    }
    if (firstLayout || this.fitted) {
      this.view.scale = this.fitScale(page);
      this.view.y = firstLayout ? ROOM_TOP : ROOM_TOP - topPoint * this.view.scale;
    }
    this.clampView();
    this.paintDry();
    this.paintWet();
  }

  private fitScale(page: PageFile): number {
    return Math.min(Math.max(this.width - ROOM_SIDE * 2, 120) / page.width, FIT_LIMIT);
  }

  private scaleLimits(page: PageFile): { min: number; max: number } {
    const fit = this.fitScale(page);
    const whole = Math.max(this.height - ROOM_TOP - ROOM_BOTTOM, 120) / page.height;
    return { min: Math.min(fit, whole) * 0.75, max: Math.max(fit * 4, 4) };
  }

  /** Keeps the page on screen: centred when it is narrower than the window, and never scrolled past its ends. */
  private clampView(): void {
    const page = this.editor.page;
    const view = this.view;
    const pageWidth = page.width * view.scale;
    const pageHeight = page.height * view.scale;
    if (pageWidth + ROOM_SIDE * 2 <= this.width) {
      view.x = (this.width - pageWidth) / 2;
    } else {
      view.x = Math.min(Math.max(view.x, this.width - ROOM_SIDE - pageWidth), ROOM_SIDE);
    }
    if (pageHeight + ROOM_TOP + ROOM_BOTTOM <= this.height) {
      view.y = ROOM_TOP + (this.height - ROOM_TOP - ROOM_BOTTOM - pageHeight) / 2;
    } else {
      view.y = Math.min(Math.max(view.y, this.height - ROOM_BOTTOM - pageHeight), ROOM_TOP);
    }
  }

  private panBy(dx: number, dy: number): void {
    this.view.x += dx;
    this.view.y += dy;
    this.clampView();
    this.redraw();
  }

  /** Zooms by `factor` about a point on screen, which stays where it is. */
  private zoomAt(factor: number, screenX: number, screenY: number): void {
    const { min, max } = this.scaleLimits(this.editor.page);
    const scale = Math.min(Math.max(this.view.scale * factor, min), max);
    const applied = scale / this.view.scale;
    if (applied === 1) return;
    this.view.x = screenX - (screenX - this.view.x) * applied;
    this.view.y = screenY - (screenY - this.view.y) * applied;
    this.view.scale = scale;
    this.fitted = false;
    this.clampView();
    this.redraw();
  }

  private toPage = (clientX: number, clientY: number): { x: number; y: number } => {
    const rect = this.stage.getBoundingClientRect();
    return {
      x: (clientX - rect.left - this.view.x) / this.view.scale,
      y: (clientY - rect.top - this.view.y) / this.view.scale,
    };
  };

  private onPage(clientX: number, clientY: number): boolean {
    const { x, y } = this.toPage(clientX, clientY);
    const page = this.editor.page;
    return x >= 0 && y >= 0 && x <= page.width && y <= page.height;
  }

  // ---- Painting -------------------------------------------------------------------------

  private pageTransform(context: CanvasRenderingContext2D): void {
    const { scale, x, y } = this.view;
    const r = this.ratio;
    context.setTransform(r * scale, 0, 0, r * scale, r * x, r * y);
  }

  private visibleBox(): Box {
    const { scale, x, y } = this.view;
    return { left: -x / scale, top: -y / scale, right: (this.width - x) / scale, bottom: (this.height - y) / scale };
  }

  private strokesInOrder(page: PageFile): StrokeElement[] {
    if (this.sorted.page !== page) {
      // Stable: strokes of equal z keep the order they are stored in.
      this.sorted = { page, strokes: [...page.strokes].sort((a, b) => a.z - b.z) };
    }
    return this.sorted.strokes;
  }

  private paintDry(): void {
    const context = this.dryContext;
    const page = this.editor.page;
    context.setTransform(1, 0, 0, 1, 0, 0);
    context.clearRect(0, 0, this.dry.width, this.dry.height);
    this.pageTransform(context);
    // The sheet lies on the desk, lit from above: one tight shadow, cast down.
    context.save();
    context.shadowColor = "rgb(27 28 32 / 0.14)";
    context.shadowBlur = 6 * this.ratio;
    context.shadowOffsetY = 2 * this.ratio;
    context.fillStyle = "#ffffff";
    context.fillRect(0, 0, page.width, page.height);
    context.restore();
    context.save();
    context.beginPath();
    context.rect(0, 0, page.width, page.height);
    context.clip();
    const visible = this.visibleBox();
    for (const stroke of this.strokesInOrder(page)) {
      const box = strokeBounds(stroke);
      if (box && boxesMeet(box, visible)) drawStroke(context, stroke);
    }
    context.restore();
  }

  private paintWet(): void {
    const context = this.wetContext;
    context.setTransform(1, 0, 0, 1, 0, 0);
    context.clearRect(0, 0, this.wet.width, this.wet.height);
    const action = this.action;
    this.wet.classList.toggle("multiply", action?.kind === "draw" && this.tools().tool === "highlighter");
    if (action?.kind === "draw" && action.capture.samples.length > 0) {
      this.pageTransform(context);
      const page = this.editor.page;
      context.save();
      context.beginPath();
      context.rect(0, 0, page.width, page.height);
      context.clip();
      drawStroke(context, this.wetStroke(action.capture));
      context.restore();
    }
    const ring = action?.kind === "erase" ? action.last : this.tools().tool === "eraser" ? this.hover : null;
    if (ring) {
      this.pageTransform(context);
      const radius = ERASER_RADII[this.tools().eraserIndex]!;
      context.beginPath();
      context.arc(ring.x, ring.y, radius, 0, Math.PI * 2);
      context.lineWidth = 1.5 / this.view.scale;
      context.strokeStyle = "rgb(27 28 32 / 0.55)";
      context.fillStyle = "rgb(255 255 255 / 0.35)";
      context.fill();
      context.stroke();
    }
  }

  private wetStroke(capture: StrokeCapture): StrokeElement {
    const tools = this.tools();
    const kind = tools.tool === "eraser" ? "pen" : tools.tool;
    return { id: "", z: 0, brush: brushOf(tools, kind), points: capture.points(), transform: IDENTITY };
  }

  // ---- Input ----------------------------------------------------------------------------

  private listen(): void {
    const stage = this.stage;
    stage.addEventListener("pointerdown", (e) => this.down(e));
    stage.addEventListener("pointermove", (e) => this.move(e));
    stage.addEventListener("pointerup", (e) => this.up(e, false));
    stage.addEventListener("pointercancel", (e) => this.up(e, true));
    stage.addEventListener("pointerleave", (e) => {
      if (e.pointerType !== "touch" && this.hover) {
        this.hover = null;
        this.redraw();
      }
    });
    stage.addEventListener("contextmenu", (e) => e.preventDefault());
    stage.addEventListener("wheel", (e) => this.wheel(e), { passive: false });
    // Safari's own trackpad pinch: turned into zoom, never into zooming the whole window.
    let gestureScale = 1;
    stage.addEventListener("gesturestart", (e) => {
      e.preventDefault();
      gestureScale = 1;
    });
    stage.addEventListener("gesturechange", (e) => {
      e.preventDefault();
      const gesture = e as Event & { scale: number; clientX: number; clientY: number };
      const rect = this.stage.getBoundingClientRect();
      this.zoomAt(gesture.scale / gestureScale, gesture.clientX - rect.left, gesture.clientY - rect.top);
      gestureScale = gesture.scale;
    });
    window.addEventListener("keydown", (e) => {
      if (e.code === "Space" && !isTyping(e)) {
        this.spaceHeld = true;
        if (e.target === document.body) e.preventDefault();
      }
    });
    window.addEventListener("keyup", (e) => {
      if (e.code === "Space") this.spaceHeld = false;
    });
  }

  private down(event: PointerEvent): void {
    if (event.pointerType === "pen") this.penSeen = true;
    if (event.pointerType === "touch") {
      this.touches.set(event.pointerId, { x: event.clientX, y: event.clientY });
      this.stage.setPointerCapture(event.pointerId);
      if (this.penSeen || this.touches.size > 1) {
        // A second finger turns what the first began into moving the page: a stroke just begun is dropped.
        if (this.action && this.touches.has(this.action.pointerId)) this.cancelAction();
        this.startGesture();
        return;
      }
      if (this.action) return;
      this.begin(event);
      return;
    }
    if (this.action) return;
    const middle = event.button === 1;
    if (middle || (this.spaceHeld && event.button === 0)) {
      this.stage.setPointerCapture(event.pointerId);
      this.action = { kind: "pan", pointerId: event.pointerId, lastX: event.clientX, lastY: event.clientY };
      this.stage.classList.add("panning");
      return;
    }
    // The pen's eraser end, or its barrel button where the browser reports it as the eraser.
    const eraserEnd = event.pointerType === "pen" && (event.button === 5 || (event.buttons & 32) !== 0);
    if (event.button !== 0 && !eraserEnd) return;
    this.stage.setPointerCapture(event.pointerId);
    this.begin(event, eraserEnd);
  }

  private begin(event: PointerEvent, eraserEnd = false): void {
    const tool = this.tools().tool;
    if (eraserEnd || tool === "eraser") {
      const point = this.toPage(event.clientX, event.clientY);
      this.action = { kind: "erase", pointerId: event.pointerId, before: this.editor.page, last: point };
      this.eraseAt(point);
      this.redraw();
      return;
    }
    if (!this.onPage(event.clientX, event.clientY)) {
      // Off the page: a pen does nothing there, a finger or a mouse moves the page.
      if (event.pointerType === "pen") return;
      this.action = { kind: "pan", pointerId: event.pointerId, lastX: event.clientX, lastY: event.clientY };
      this.stage.classList.add("panning");
      return;
    }
    this.action = { kind: "draw", pointerId: event.pointerId, capture: new StrokeCapture(event, this.toPage) };
    this.redraw();
  }

  private move(event: PointerEvent): void {
    if (event.pointerType === "touch" && this.touches.has(event.pointerId)) {
      this.touches.set(event.pointerId, { x: event.clientX, y: event.clientY });
      if (this.pinch) {
        this.continueGesture();
        return;
      }
    }
    const action = this.action;
    if (!action || action.pointerId !== event.pointerId) {
      if (event.pointerType !== "touch" && this.tools().tool === "eraser") {
        this.hover = this.toPage(event.clientX, event.clientY);
        this.redraw();
      }
      return;
    }
    const events = event.getCoalescedEvents?.() ?? [];
    const samples = events.length > 0 ? events : [event];
    switch (action.kind) {
      case "draw":
        for (const sample of samples) action.capture.add(sample);
        break;
      case "erase":
        for (const sample of samples) {
          const point = this.toPage(sample.clientX, sample.clientY);
          this.eraseAlong(action.last, point);
          action.last = point;
        }
        break;
      case "pan":
        this.panBy(event.clientX - action.lastX, event.clientY - action.lastY);
        action.lastX = event.clientX;
        action.lastY = event.clientY;
        break;
    }
    this.redraw();
  }

  private up(event: PointerEvent, cancelled: boolean): void {
    if (event.pointerType === "touch") {
      this.touches.delete(event.pointerId);
      if (this.pinch) {
        if (this.touches.size === 0) this.pinch = null;
        else this.startGesture();
        return;
      }
    }
    const action = this.action;
    if (!action || action.pointerId !== event.pointerId) return;
    if (cancelled) {
      this.cancelAction();
      return;
    }
    this.action = null;
    this.stage.classList.remove("panning");
    if (action.kind === "draw") {
      // The lifting event itself is not a sample: a pen reports no pressure as it leaves the page.
      this.finishStroke(action.capture);
    } else if (action.kind === "erase") {
      this.editor.endErasing(action.before);
    }
    this.redraw();
  }

  private cancelAction(): void {
    const action = this.action;
    this.action = null;
    this.stage.classList.remove("panning");
    if (action?.kind === "erase") this.editor.endErasing(action.before);
    this.redraw();
  }

  /** The stroke passes through the stored format before it is kept, so the page holds exactly what is saved. */
  private finishStroke(capture: StrokeCapture): void {
    if (capture.samples.length === 0) return;
    const tools = this.tools();
    const kind = tools.tool === "eraser" ? "pen" : tools.tool;
    let points;
    try {
      points = decodeStroke(encodeStroke(capture.points()));
    } catch {
      return;
    }
    this.editor.addStroke({ id: nextId(), brush: brushOf(tools, kind), points, transform: IDENTITY });
    // Painted now, not on the next frame, so the wet stroke and the dry one never both show, or neither.
    if (this.frame) cancelAnimationFrame(this.frame);
    this.frame = 0;
    this.paintDry();
    this.paintWet();
  }

  private eraseAt(point: { x: number; y: number }): void {
    const radius = ERASER_RADII[this.tools().eraserIndex]!;
    const hit = new Set<string>();
    for (const stroke of this.editor.page.strokes) {
      if (eraserTouches(stroke, point.x, point.y, radius)) hit.add(stroke.id);
    }
    this.editor.eraseLive(hit);
  }

  /** Erases along the way from one point to the next, so a fast sweep leaves no gaps. */
  private eraseAlong(from: { x: number; y: number }, to: { x: number; y: number }): void {
    const radius = ERASER_RADII[this.tools().eraserIndex]!;
    const distance = Math.hypot(to.x - from.x, to.y - from.y);
    const steps = Math.max(1, Math.ceil(distance / radius));
    for (let i = 1; i <= steps; i++) {
      this.eraseAt({ x: from.x + ((to.x - from.x) * i) / steps, y: from.y + ((to.y - from.y) * i) / steps });
    }
  }

  private startGesture(): void {
    const points = [...this.touches.values()];
    const [a, b] = points;
    if (!a) {
      this.pinch = null;
      return;
    }
    const centre = b ? { x: (a.x + b.x) / 2, y: (a.y + b.y) / 2 } : a;
    this.pinch = { distance: b ? Math.hypot(a.x - b.x, a.y - b.y) : 0, x: centre.x, y: centre.y };
  }

  private continueGesture(): void {
    const pinch = this.pinch;
    if (!pinch) return;
    const [a, b] = [...this.touches.values()];
    if (!a) return;
    const centre = b ? { x: (a.x + b.x) / 2, y: (a.y + b.y) / 2 } : a;
    const rect = this.stage.getBoundingClientRect();
    this.panBy(centre.x - pinch.x, centre.y - pinch.y);
    if (b && pinch.distance > 0) {
      const distance = Math.hypot(a.x - b.x, a.y - b.y);
      this.zoomAt(distance / pinch.distance, centre.x - rect.left, centre.y - rect.top);
      pinch.distance = distance;
    }
    pinch.x = centre.x;
    pinch.y = centre.y;
  }

  private wheel(event: WheelEvent): void {
    event.preventDefault();
    const unit = event.deltaMode === 1 ? 16 : event.deltaMode === 2 ? this.height : 1;
    if (event.ctrlKey || event.metaKey) {
      // A trackpad pinch arrives as the wheel with Ctrl held.
      const rect = this.stage.getBoundingClientRect();
      this.zoomAt(Math.exp((-event.deltaY * unit) / 200), event.clientX - rect.left, event.clientY - rect.top);
      return;
    }
    const dx = event.shiftKey && event.deltaX === 0 ? event.deltaY : event.deltaX;
    const dy = event.shiftKey && event.deltaX === 0 ? 0 : event.deltaY;
    this.panBy(-dx * unit, -dy * unit);
  }
}

function isTyping(event: KeyboardEvent): boolean {
  const target = event.target as HTMLElement | null;
  return !!target && (target.isContentEditable || target.tagName === "INPUT" || target.tagName === "TEXTAREA");
}
