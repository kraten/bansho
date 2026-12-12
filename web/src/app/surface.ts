import { StrokeCapture } from "../ink/capture";
import { boxesMeet, drawElement, drawStroke, elementBounds, eraserSweepTouches, growLimit, type Box, type PageRoom } from "../ink/draw";
import { drawShape } from "../ink/drawShape";
import { erasePrecisely, sweepsAlong } from "../model/eraser";
import { nextId } from "../model/ids";
import { IDENTITY, type Affine, type PageElement, type PageFile, type StrokeElement, type TextElement } from "../model/pageFile";
import { decodeStroke, encodeStroke } from "../model/strokeCodec";
import type { VectorShape } from "../model/vector";
import { textBox } from "../ink/text";
import type { Editor } from "./editor";
import { Lasso, applyPoint, elementAt, isStill, transformElement, translation, turnAndScaleAbout, unionBounds } from "./selection";
import { TextEdit, type TextStyleChange } from "./textEdit";
import { ERASER_RADII, brushOf, colorOf, fingerDraws, sizeOf, vectorStyleOf, type ToolState } from "./tools";

/** Room kept clear of the bars above the page and the tray below it, in CSS pixels. */
const ROOM_TOP = 76;
const ROOM_BOTTOM = 148;
const ROOM_SIDE = 24;
/** The page is never drawn larger than this many CSS pixels to a point when it is fitted. */
const FIT_LIMIT = 1.5;
/** How far a press may travel, in CSS pixels, and still be a tap. */
const TAP_SLOP = 6;
/** How far from a handle, in CSS pixels, a press still takes it: a finger is given more. */
const HANDLE_REACH = 14;
const HANDLE_REACH_TOUCH = 22;
/** How far above the selection the turning knob stands, in CSS pixels. */
const KNOB_STALK = 26;
/** A turn snaps to a multiple of this when it comes this close, in radians. */
const TURN_SNAP = Math.PI / 12;
const TURN_SNAP_NEAR = (3 * Math.PI) / 180;

const INK_UI = "rgb(27 28 32 / 0.62)";
const ACCENT = "#2F6FED";

interface View {
  scale: number;
  x: number;
  y: number;
}

interface Point {
  x: number;
  y: number;
}

type Action =
  | { kind: "draw"; pointerId: number; capture: StrokeCapture }
  | { kind: "erase"; pointerId: number; before: PageFile; last: Point; radius: number; precise: boolean }
  | { kind: "pan"; pointerId: number; lastX: number; lastY: number }
  | { kind: "lasso"; pointerId: number; points: Point[]; startX: number; startY: number; moved: boolean }
  | {
      kind: "transform";
      pointerId: number;
      mode: "move" | "scale" | "turn";
      before: PageFile;
      originals: PageElement[];
      frame: Box;
      start: Point;
      matrix: Affine;
      angle: number;
    }
  | { kind: "vector"; pointerId: number; tool: "shape" | "arrow"; start: Point; end: Point; shift: boolean; seed: number }
  | { kind: "tap"; pointerId: number; start: Point; startX: number; startY: number; moved: boolean };

/**
 * The page on screen: two canvases the size of the window, one with the page
 * and what is on it, one above it with what is being done just now (a stroke
 * being written, a lasso being drawn, a shape being pulled out, the frame
 * round a selection). The page is drawn again whenever the view moves, so it
 * is sharp at every zoom; each finished stroke is drawn from the samples
 * that were stored, so what stays on screen is exactly what is saved.
 *
 * A pen, a mouse or a finger works the tool in hand. Once a pen has been
 * seen, fingers only move the page, unless they are set to draw; two fingers
 * move and zoom it, as does a trackpad pinch, and the wheel scrolls it.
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
  private sorted: { page: PageFile | null; elements: PageElement[] } = { page: null, elements: [] };
  private action: Action | null = null;
  private readonly touches = new Map<number, { x: number; y: number }>();
  private pinch: { distance: number; x: number; y: number } | null = null;
  private penSeen = false;
  private hover: Point | null = null;
  private frame = 0;
  private spaceHeld = false;
  private selected = new Set<string>();
  private textEdit: TextEdit | null = null;
  private textSnapshot = "";
  private readonly selectionListeners = new Set<() => void>();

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
    editor.onChange(() => {
      this.pruneSelection();
      this.redraw();
    });
    this.stage.dataset.tool = tools().tool;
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

  /** Called whenever a tool or its options change in the tray. */
  toolChanged(): void {
    const tools = this.tools();
    if (tools.tool !== "eraser") this.hover = null;
    if (tools.tool !== "lasso") this.clearSelection();
    if (this.textEdit) {
      if (tools.tool !== "text") this.textEdit.close();
      else this.restyleText();
    }
    this.stage.dataset.tool = tools.tool;
    this.redraw();
  }

  // ---- Selection, for the bars ------------------------------------------------------------

  onSelectionChange(listener: () => void): void {
    this.selectionListeners.add(listener);
  }

  get selectionCount(): number {
    return this.selected.size;
  }

  clearSelection(): void {
    if (this.selected.size === 0) return;
    this.selected = new Set();
    this.selectionChanged();
  }

  /** Takes up the lasso with everything on the page in it. */
  selectAll(): void {
    this.select(this.editor.page.elements.map((e) => e.id));
  }

  deleteSelection(): void {
    if (this.selected.size === 0) return;
    const ids = this.selected;
    this.selected = new Set();
    this.editor.remove(ids);
    this.selectionChanged();
  }

  /** Copies what is selected a little below and to the right, on top of everything, and selects the copies. */
  duplicateSelection(): void {
    const chosen = this.selectedElements();
    if (chosen.length === 0) return;
    const shift = translation(12, 12);
    const copies = [...chosen]
      .sort((a, b) => a.z - b.z)
      .map((element) => {
        const { z: _z, ...rest } = transformElement({ ...element, id: nextId() }, shift);
        return rest;
      });
    this.editor.add(...copies);
    this.select(copies.map((c) => c.id));
  }

  /** Closes the box of words being typed, keeping what was typed. */
  finishTyping(): void {
    this.textEdit?.close();
  }

  private select(ids: Iterable<string>): void {
    this.selected = new Set(ids);
    this.selectionChanged();
  }

  private selectionChanged(): void {
    this.redraw();
    for (const listener of this.selectionListeners) listener();
  }

  private selectedElements(): PageElement[] {
    if (this.selected.size === 0) return [];
    return this.editor.page.elements.filter((e) => this.selected.has(e.id));
  }

  private pruneSelection(): void {
    if (this.selected.size === 0) return;
    const present = new Set(this.editor.page.elements.map((e) => e.id));
    const kept = [...this.selected].filter((id) => present.has(id));
    if (kept.length !== this.selected.size) {
      this.selected = new Set(kept);
      this.selectionChanged();
    }
  }

  private canvas(name: string): HTMLCanvasElement {
    const canvas = document.createElement("canvas");
    canvas.className = name;
    canvas.setAttribute("aria-hidden", "true");
    this.stage.append(canvas);
    return canvas;
  }

  private get room(): PageRoom {
    return { pageWidth: this.editor.page.width };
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

  private toPage = (clientX: number, clientY: number): Point => {
    const rect = this.stage.getBoundingClientRect();
    return {
      x: (clientX - rect.left - this.view.x) / this.view.scale,
      y: (clientY - rect.top - this.view.y) / this.view.scale,
    };
  };

  private toScreen(x: number, y: number): Point {
    return { x: x * this.view.scale + this.view.x, y: y * this.view.scale + this.view.y };
  }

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

  private elementsInOrder(page: PageFile): PageElement[] {
    if (this.sorted.page !== page) {
      // Stable: elements of equal z keep the order they are stored in.
      this.sorted = { page, elements: [...page.elements].sort((a, b) => a.z - b.z) };
    }
    return this.sorted.elements;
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
    const room = this.room;
    const typing = this.textEdit?.id;
    for (const element of this.elementsInOrder(page)) {
      if (element.id === typing) continue;
      const box = elementBounds(element, room);
      if (box && boxesMeet(box, visible)) drawElement(context, element, room);
    }
    context.restore();
    this.textEdit?.place(this.view);
  }

  private paintWet(): void {
    const context = this.wetContext;
    context.setTransform(1, 0, 0, 1, 0, 0);
    context.clearRect(0, 0, this.wet.width, this.wet.height);
    const action = this.action;
    const tools = this.tools();
    this.wet.classList.toggle("multiply", action?.kind === "draw" && tools.tool === "highlighter");
    const page = this.editor.page;
    if (action?.kind === "draw" && action.capture.samples.length > 0) {
      this.pageTransform(context);
      context.save();
      context.beginPath();
      context.rect(0, 0, page.width, page.height);
      context.clip();
      drawStroke(context, this.wetStroke(action.capture));
      context.restore();
    }
    if (action?.kind === "vector") {
      const made = this.vectorFrom(action);
      if (made) {
        this.pageTransform(context);
        context.save();
        context.beginPath();
        context.rect(0, 0, page.width, page.height);
        context.clip();
        drawShape(context, made.shape, made.transform);
        context.restore();
      }
    }
    if (action?.kind === "lasso" && action.points.length > 1) this.paintLasso(context, action.points);
    if (this.selected.size > 0) this.paintSelection(context);
    const ring = action?.kind === "erase" ? action.last : tools.tool === "eraser" ? this.hover : null;
    if (ring) {
      this.pageTransform(context);
      const radius = ERASER_RADII[tools.eraserIndex]!;
      context.beginPath();
      context.arc(ring.x, ring.y, radius, 0, Math.PI * 2);
      context.lineWidth = 1.5 / this.view.scale;
      context.strokeStyle = "rgb(27 28 32 / 0.55)";
      context.fillStyle = "rgb(255 255 255 / 0.35)";
      context.fill();
      context.stroke();
    }
  }

  /** The loop as it is drawn: a dashed line in view pixels, closing back to where it began. */
  private paintLasso(context: CanvasRenderingContext2D, points: readonly Point[]): void {
    context.setTransform(this.ratio, 0, 0, this.ratio, 0, 0);
    context.beginPath();
    points.forEach((p, i) => {
      const s = this.toScreen(p.x, p.y);
      if (i === 0) context.moveTo(s.x, s.y);
      else context.lineTo(s.x, s.y);
    });
    context.lineWidth = 1.5;
    context.lineJoin = "round";
    context.lineCap = "round";
    context.setLineDash([6, 5]);
    context.strokeStyle = ACCENT;
    context.stroke();
    context.setLineDash([]);
  }

  /** The frame round a selection, in view pixels: the box, its turning knob above and its sizing handle at the corner. */
  private paintSelection(context: CanvasRenderingContext2D): void {
    const chrome = this.chrome();
    if (!chrome) return;
    const { corners, knob, stalk, handle } = chrome;
    context.setTransform(this.ratio, 0, 0, this.ratio, 0, 0);
    context.lineWidth = 1.25;
    context.setLineDash([7, 5]);
    context.strokeStyle = INK_UI;
    context.beginPath();
    corners.forEach((c, i) => (i === 0 ? context.moveTo(c.x, c.y) : context.lineTo(c.x, c.y)));
    context.closePath();
    context.stroke();
    context.setLineDash([]);
    context.beginPath();
    context.moveTo(stalk.x, stalk.y);
    context.lineTo(knob.x, knob.y);
    context.lineCap = "round";
    context.stroke();
    for (const [point, radius] of [
      [knob, 6],
      [handle, 7],
    ] as const) {
      context.beginPath();
      context.arc(point.x, point.y, radius, 0, Math.PI * 2);
      context.fillStyle = "#ffffff";
      context.fill();
      context.lineWidth = 1.5;
      context.strokeStyle = ACCENT;
      context.stroke();
    }
    const action = this.action;
    if (action?.kind === "transform" && action.mode === "turn") {
      // The angle stands above the knob while it turns.
      let degrees = Math.round((action.angle * 180) / Math.PI) % 360;
      if (degrees > 180) degrees -= 360;
      if (degrees <= -180) degrees += 360;
      context.font = "600 13px system-ui, sans-serif";
      context.textAlign = "center";
      context.textBaseline = "alphabetic";
      context.lineWidth = 4;
      context.strokeStyle = "#ffffff";
      context.lineJoin = "round";
      const label = `${degrees}°`;
      context.strokeText(label, knob.x, knob.y - 14);
      context.fillStyle = "#1B1C20";
      context.fillText(label, knob.x, knob.y - 14);
    }
  }

  /**
   * Where the selection's frame stands on screen. While it is moved, turned
   * or sized, the frame it had when the gesture began follows the gesture;
   * otherwise it is the box round what is selected.
   */
  private chrome(): { corners: Point[]; knob: Point; stalk: Point; handle: Point } | null {
    const action = this.action;
    const box = action?.kind === "transform" ? action.frame : unionBounds(this.selectedElements(), this.room);
    if (!box) return null;
    const m: Affine = action?.kind === "transform" ? action.matrix : IDENTITY;
    const pad = 6 / this.view.scale;
    const left = box.left - pad;
    const top = box.top - pad;
    const right = box.right + pad;
    const bottom = box.bottom + pad;
    const at = (x: number, y: number): Point => {
      const [px, py] = applyPoint(m, x, y);
      return this.toScreen(px, py);
    };
    const corners = [at(left, top), at(right, top), at(right, bottom), at(left, bottom)];
    const stalk = at((left + right) / 2, top);
    // The stalk stands straight up from the frame's top edge, as the frame is turned.
    const edge = { x: corners[1]!.x - corners[0]!.x, y: corners[1]!.y - corners[0]!.y };
    const length = Math.hypot(edge.x, edge.y) || 1;
    const up = { x: edge.y / length, y: -edge.x / length };
    const knob = { x: stalk.x + up.x * KNOB_STALK, y: stalk.y + up.y * KNOB_STALK };
    return { corners, knob, stalk, handle: corners[2]! };
  }

  private wetStroke(capture: StrokeCapture): StrokeElement {
    const tools = this.tools();
    const kind = tools.tool === "ballpoint" || tools.tool === "highlighter" ? tools.tool : "pen";
    return { type: "stroke", id: "", z: 0, brush: brushOf(tools, kind), points: capture.points(), transform: IDENTITY };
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
      if (e.key === "Shift" && this.action?.kind === "vector") {
        this.action.shift = true;
        this.redraw();
      }
    });
    window.addEventListener("keyup", (e) => {
      if (e.code === "Space") this.spaceHeld = false;
      if (e.key === "Shift" && this.action?.kind === "vector") {
        this.action.shift = false;
        this.redraw();
      }
    });
  }

  private down(event: PointerEvent): void {
    if (event.pointerType === "pen") this.penSeen = true;
    if (this.textEdit && !this.action) {
      // A press anywhere else ends the typing; it does not begin something new as well.
      this.textEdit.close();
      return;
    }
    if (event.pointerType === "touch") {
      this.touches.set(event.pointerId, { x: event.clientX, y: event.clientY });
      this.stage.setPointerCapture(event.pointerId);
      if (!fingerDraws(this.tools(), this.penSeen) || this.touches.size > 1) {
        // A second finger turns what the first began into moving the page: what it had begun is dropped.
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
    const tools = this.tools();
    const tool = tools.tool;
    const point = this.toPage(event.clientX, event.clientY);
    if (eraserEnd || tool === "eraser") {
      const radius = ERASER_RADII[tools.eraserIndex]!;
      const action: Action = {
        kind: "erase",
        pointerId: event.pointerId,
        before: this.editor.page,
        last: point,
        radius,
        precise: tools.eraserMode === "precise",
      };
      this.action = action;
      this.eraseAlong(action, [point], true);
      this.redraw();
      return;
    }
    if (tool === "lasso") {
      const handle = this.selected.size > 0 ? this.handleAt(event) : null;
      if (handle) {
        this.beginTransform(event, handle, point);
        return;
      }
      this.clearSelection();
      this.action = { kind: "lasso", pointerId: event.pointerId, points: [point], startX: event.clientX, startY: event.clientY, moved: false };
      return;
    }
    if (!this.onPage(event.clientX, event.clientY)) {
      // Off the page: a pen does nothing there, a finger or a mouse moves the page.
      if (event.pointerType === "pen") return;
      this.action = { kind: "pan", pointerId: event.pointerId, lastX: event.clientX, lastY: event.clientY };
      this.stage.classList.add("panning");
      return;
    }
    if (tool === "text") {
      this.action = { kind: "tap", pointerId: event.pointerId, start: point, startX: event.clientX, startY: event.clientY, moved: false };
      return;
    }
    if (tool === "shape" || tool === "arrow") {
      const seed = new Int32Array(1);
      crypto.getRandomValues(seed);
      this.action = { kind: "vector", pointerId: event.pointerId, tool, start: point, end: point, shift: event.shiftKey, seed: seed[0]! };
      return;
    }
    this.action = { kind: "draw", pointerId: event.pointerId, capture: new StrokeCapture(event, this.toPage) };
    this.redraw();
  }

  /** Which part of the selection's frame a press lands on: its knob, its handle, or inside it. */
  private handleAt(event: PointerEvent): "turn" | "scale" | "move" | null {
    const chrome = this.chrome();
    if (!chrome) return null;
    const rect = this.stage.getBoundingClientRect();
    const x = event.clientX - rect.left;
    const y = event.clientY - rect.top;
    const reach = event.pointerType === "touch" ? HANDLE_REACH_TOUCH : HANDLE_REACH;
    if (Math.hypot(x - chrome.knob.x, y - chrome.knob.y) <= reach) return "turn";
    if (Math.hypot(x - chrome.handle.x, y - chrome.handle.y) <= reach) return "scale";
    return insidePolygon(chrome.corners, x, y) ? "move" : null;
  }

  private beginTransform(event: PointerEvent, mode: "move" | "scale" | "turn", start: Point): void {
    const originals = this.selectedElements();
    const frame = unionBounds(originals, this.room);
    if (!frame) return;
    this.action = {
      kind: "transform",
      pointerId: event.pointerId,
      mode,
      before: this.editor.page,
      originals,
      frame,
      start,
      matrix: IDENTITY,
      angle: 0,
    };
    this.stage.classList.add("holding");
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
      if (event.pointerType !== "touch") this.hovered(event);
      return;
    }
    const events = event.getCoalescedEvents?.() ?? [];
    const samples = events.length > 0 ? events : [event];
    switch (action.kind) {
      case "draw":
        for (const sample of samples) action.capture.add(sample);
        break;
      case "erase":
        this.eraseAlong(
          action,
          samples.map((s) => this.toPage(s.clientX, s.clientY)),
        );
        break;
      case "pan":
        this.panBy(event.clientX - action.lastX, event.clientY - action.lastY);
        action.lastX = event.clientX;
        action.lastY = event.clientY;
        break;
      case "lasso":
        for (const sample of samples) action.points.push(this.toPage(sample.clientX, sample.clientY));
        if (Math.hypot(event.clientX - action.startX, event.clientY - action.startY) > TAP_SLOP) action.moved = true;
        break;
      case "tap":
        if (Math.hypot(event.clientX - action.startX, event.clientY - action.startY) > TAP_SLOP) action.moved = true;
        break;
      case "vector":
        action.end = this.toPage(event.clientX, event.clientY);
        action.shift = event.shiftKey;
        break;
      case "transform":
        this.continueTransform(action, this.toPage(event.clientX, event.clientY), event.shiftKey);
        break;
    }
    this.redraw();
  }

  private hovered(event: PointerEvent): void {
    const tool = this.tools().tool;
    if (tool === "eraser") {
      this.hover = this.toPage(event.clientX, event.clientY);
      this.redraw();
    }
    if (tool === "lasso" && this.selected.size > 0) {
      this.stage.dataset.over = this.handleAt(event) ?? "";
    } else if (this.stage.dataset.over) {
      this.stage.dataset.over = "";
    }
  }

  private continueTransform(action: Extract<Action, { kind: "transform" }>, point: Point, shift: boolean): void {
    const { frame, start } = action;
    const cx = (frame.left + frame.right) / 2;
    const cy = (frame.top + frame.bottom) / 2;
    if (action.mode === "move") {
      action.matrix = translation(point.x - start.x, point.y - start.y);
    } else if (action.mode === "turn") {
      let angle = Math.atan2(point.y - cy, point.x - cx) - Math.atan2(start.y - cy, start.x - cx);
      const step = shift ? TURN_SNAP : Math.PI / 2;
      const snapped = Math.round(angle / step) * step;
      if (shift || Math.abs(angle - snapped) < TURN_SNAP_NEAR) angle = snapped;
      action.angle = angle;
      action.matrix = turnAndScaleAbout(cx, cy, angle, 1);
    } else {
      // Sized from the opposite corner, which stays put; the same share both ways, so nothing is squashed.
      const anchorX = frame.left;
      const anchorY = frame.top;
      const dx = frame.right - anchorX;
      const dy = frame.bottom - anchorY;
      const length = dx * dx + dy * dy;
      if (length <= 0) return;
      const along = ((point.x - anchorX) * dx + (point.y - anchorY) * dy) / length;
      const smallest = 8 / Math.max(Math.sqrt(length), 1);
      const scale = Math.max(along, smallest);
      action.matrix = turnAndScaleAbout(anchorX, anchorY, 0, scale);
    }
    this.editor.live(new Set(), action.originals.map((e) => transformElement(e, action.matrix)));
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
    this.stage.classList.remove("panning", "holding");
    switch (action.kind) {
      case "draw":
        // The lifting event itself is not a sample: a pen reports no pressure as it leaves the page.
        this.finishStroke(action.capture);
        break;
      case "erase":
        this.editor.endLive(action.before);
        break;
      case "lasso":
        this.finishLasso(action, event);
        break;
      case "tap":
        if (!action.moved) this.openText(action.start);
        break;
      case "vector":
        this.finishVector(action);
        break;
      case "transform":
        if (isStill(action.matrix)) {
          this.editor.live(new Set(), action.originals);
          // A tap on a lone box of words that is already selected opens it for typing.
          const only = action.originals.length === 1 ? action.originals[0] : undefined;
          if (action.mode === "move" && only?.type === "text") this.editText(only);
        }
        this.editor.endLive(action.before);
        this.selectionChanged();
        break;
      case "pan":
        break;
    }
    this.redraw();
  }

  private cancelAction(): void {
    const action = this.action;
    this.action = null;
    this.stage.classList.remove("panning", "holding");
    if (action?.kind === "erase") this.editor.endLive(action.before);
    if (action?.kind === "transform") {
      this.editor.live(new Set(), action.originals);
      this.editor.endLive(action.before);
    }
    this.redraw();
  }

  /** The stroke passes through the stored format before it is kept, so the page holds exactly what is saved. */
  private finishStroke(capture: StrokeCapture): void {
    if (capture.samples.length === 0) return;
    let points;
    try {
      points = decodeStroke(encodeStroke(capture.points()));
    } catch {
      return;
    }
    const { brush } = this.wetStroke(capture);
    this.editor.add({ type: "stroke", id: nextId(), brush, points, transform: IDENTITY });
    // Painted now, not on the next frame, so the wet stroke and the dry one never both show, or neither.
    if (this.frame) cancelAnimationFrame(this.frame);
    this.frame = 0;
    this.paintDry();
    this.paintWet();
  }

  private finishLasso(action: Extract<Action, { kind: "lasso" }>, event: PointerEvent): void {
    const lasso = new Lasso(action.points);
    const room = this.room;
    if (!action.moved || !lasso.isUsable) {
      // Too small to be a loop: a tap. A tap picks up the thing under it.
      const point = this.toPage(event.clientX, event.clientY);
      const slop = (event.pointerType === "touch" ? 12 : 6) / this.view.scale;
      const tapped = elementAt(this.editor.page.elements, point.x, point.y, slop, room);
      if (tapped) this.select([tapped.id]);
      return;
    }
    const chosen = this.editor.page.elements.filter((element) => lasso.takes(element, room));
    if (chosen.length > 0) this.select(chosen.map((e) => e.id));
  }

  /** The shape or line a drag of the shape tool or the arrow tool makes, in its own space and where it stands. */
  private vectorFrom(action: Extract<Action, { kind: "vector" }>): { shape: VectorShape; transform: Affine } | null {
    const tools = this.tools();
    const style = vectorStyleOf(tools, action.tool);
    let dx = action.end.x - action.start.x;
    let dy = action.end.y - action.start.y;
    if (action.tool === "arrow") {
      if (action.shift) {
        // Held to steps of fifteen degrees.
        const length = Math.hypot(dx, dy);
        const angle = Math.round(Math.atan2(dy, dx) / (Math.PI / 12)) * (Math.PI / 12);
        dx = Math.cos(angle) * length;
        dy = Math.sin(angle) * length;
      }
      if (Math.hypot(dx, dy) < 2) return null;
      return {
        shape: {
          kind: "line",
          style,
          seed: action.seed,
          width: 0,
          height: 0,
          points: [0, 0, dx, dy],
          lineType: tools.arrowType,
          startHead: tools.arrowStart,
          endHead: tools.arrowEnd,
        },
        transform: translation(action.start.x, action.start.y),
      };
    }
    if (action.shift) {
      // Held square: a square, a circle, a diamond as wide as it is tall.
      const side = Math.max(Math.abs(dx), Math.abs(dy));
      dx = Math.sign(dx || 1) * side;
      dy = Math.sign(dy || 1) * side;
    }
    const width = Math.abs(dx);
    const height = Math.abs(dy);
    if (width < 2 && height < 2) return null;
    return {
      shape: {
        kind: tools.shapeKind,
        style,
        seed: action.seed,
        width: Math.max(width, 1),
        height: Math.max(height, 1),
        points: [],
        lineType: "straight",
        startHead: "none",
        endHead: "none",
      },
      transform: translation(Math.min(action.start.x, action.start.x + dx), Math.min(action.start.y, action.start.y + dy)),
    };
  }

  private finishVector(action: Extract<Action, { kind: "vector" }>): void {
    const made = this.vectorFrom(action);
    if (!made) return;
    this.editor.add({ type: "shape", id: nextId(), shape: made.shape, transform: made.transform });
  }

  // ---- Typed words ------------------------------------------------------------------------

  /** A tap of the text tool: opens the box of words under it, or a new one where it lands. */
  private openText(point: Point): void {
    const room = this.room;
    const existing = elementAt(
      this.editor.page.elements.filter((e) => e.type === "text"),
      point.x,
      point.y,
      4 / this.view.scale,
      room,
    );
    if (existing?.type === "text") {
      this.editText(existing);
      return;
    }
    const tools = this.tools();
    const fontSize = sizeOf(tools.text);
    const draft: TextElement = {
      type: "text",
      id: nextId(),
      z: 0,
      // The first line's middle sits where the tap landed.
      transform: translation(point.x, Math.max(0, point.y - fontSize * 0.62)),
      text: "",
      width: fontSize * 2,
      height: fontSize * 1.25,
      fontSize,
      color: colorOf(tools.text),
      font: tools.textFont,
      autoWidth: true,
      ...tools.textLook,
    };
    this.startTyping(draft, true);
  }

  private editText(element: TextElement): void {
    this.clearSelection();
    this.startTyping(element, false);
  }

  private startTyping(draft: TextElement, isNew: boolean): void {
    this.textEdit?.close();
    this.textSnapshot = textToolKey(this.tools());
    const edit = new TextEdit(
      this.stage,
      draft,
      () => growLimit(draft, this.room),
      (done) => {
        if (this.textEdit === edit) this.textEdit = null;
        this.finishTyping_(done, isNew);
      },
    );
    this.textEdit = edit;
    edit.place(this.view);
    this.redraw();
  }

  private finishTyping_(done: TextElement, isNew: boolean): void {
    if (done.text.trim() === "") {
      if (!isNew) this.editor.remove(new Set([done.id]));
      this.redraw();
      return;
    }
    const box = textBox({ ...done }, growLimit(done, this.room));
    const finished: TextElement = { ...done, width: done.autoWidth ? box.width : done.width, height: box.height };
    if (isNew) {
      const { z: _z, ...rest } = finished;
      this.editor.add(rest);
    } else {
      this.editor.update([finished]);
    }
    this.redraw();
  }

  /** Brings a choice made in the tray while typing to the words being typed: only what changed. */
  private restyleText(): void {
    const edit = this.textEdit;
    if (!edit) return;
    const tools = this.tools();
    const before = JSON.parse(this.textSnapshot) as ReturnType<typeof textToolState>;
    const now = textToolState(tools);
    const change: TextStyleChange = {};
    if (now.color !== before.color) change.color = now.color;
    if (now.size !== before.size) change.fontSize = now.size;
    if (now.font !== before.font) change.font = now.font;
    for (const key of ["bold", "italic", "underline", "strike", "align"] as const) {
      if (now.look[key] !== before.look[key]) Object.assign(change, { [key]: now.look[key] });
    }
    this.textSnapshot = JSON.stringify(now);
    edit.restyle(change);
  }

  // ---- The eraser -------------------------------------------------------------------------

  /**
   * Erases along the eraser's way, step by step, so a fast sweep leaves no
   * gaps. Ink is taken away whole, or only where the eraser passed when it
   * is set to be precise. A highlighter is always cut where it was passed
   * over, as on Android, so a wide wash is never lost to a corner. Shapes go
   * whole; words and kept elements are left for the lasso.
   */
  private eraseAlong(action: Extract<Action, { kind: "erase" }>, points: readonly Point[], first = false): void {
    // The first touch is a dab where the eraser landed; after that, each step runs on from the last point.
    const path = first ? points : [action.last, ...points];
    const sweeps = sweepsAlong(path, action.radius);
    if (sweeps.length === 0) return;
    const removed = new Set<string>();
    const changed: PageElement[] = [];
    let reach: Box | null = null;
    for (const s of sweeps) {
      const box = {
        left: Math.min(s.x0, s.x1) - s.radius,
        top: Math.min(s.y0, s.y1) - s.radius,
        right: Math.max(s.x0, s.x1) + s.radius,
        bottom: Math.max(s.y0, s.y1) + s.radius,
      };
      reach = reach
        ? { left: Math.min(reach.left, box.left), top: Math.min(reach.top, box.top), right: Math.max(reach.right, box.right), bottom: Math.max(reach.bottom, box.bottom) }
        : box;
    }
    const room = this.room;
    for (const element of this.editor.page.elements) {
      if (element.type === "text" || element.type === "kept") continue;
      const box = elementBounds(element, room);
      if (!box || !reach || !boxesMeet(box, reach)) continue;
      if (element.type === "stroke" && (action.precise || element.brush.kind === "highlighter")) {
        const result = erasePrecisely(element, path, action.radius);
        if (!result) continue;
        removed.add(element.id);
        for (const piece of result.pieces) changed.push(piece.element);
        continue;
      }
      if (sweeps.some((s) => eraserSweepTouches(element, s))) removed.add(element.id);
    }
    action.last = points[points.length - 1] ?? action.last;
    this.editor.live(removed, changed);
  }

  // ---- Two fingers and the wheel ---------------------------------------------------------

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

function textToolState(tools: ToolState) {
  return { color: colorOf(tools.text), size: sizeOf(tools.text), font: tools.textFont, look: { ...tools.textLook } };
}

function textToolKey(tools: ToolState): string {
  return JSON.stringify(textToolState(tools));
}

function insidePolygon(corners: readonly Point[], x: number, y: number): boolean {
  let inside = false;
  for (let i = 0, j = corners.length - 1; i < corners.length; j = i++) {
    const a = corners[i]!;
    const b = corners[j]!;
    if (a.y > y !== b.y > y && x < b.x + ((y - b.y) / (a.y - b.y)) * (a.x - b.x)) inside = !inside;
  }
  return inside;
}

function isTyping(event: KeyboardEvent): boolean {
  const target = event.target as HTMLElement | null;
  return !!target && (target.isContentEditable || target.tagName === "INPUT" || target.tagName === "TEXTAREA" || target.tagName === "SELECT");
}
