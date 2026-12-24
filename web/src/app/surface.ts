import { StrokeCapture } from "../ink/capture";
import { boxesMeet, drawElement, drawStroke, elementBounds, elementHit, eraserSweepTouches, growLimit, localBox, toLocal, type Box, type PageRoom } from "../ink/draw";
import { drawShape } from "../ink/drawShape";
import { drawPaper, isDarkTone } from "../ink/paper";
import { erasePicture, onPictureArrived } from "../ink/pictures";
import { onStickerArt } from "../stickers/shelf";
import { cellAt, columnLeft, rowTop, tableCell } from "../ink/tables";
import { onFontLoaded, textBox } from "../ink/text";
import { badgeBox } from "../ink/webCards";
import { erasePrecisely, sweepsAlong } from "../model/eraser";
import { nextId } from "../model/ids";
import { IDENTITY, PAGE_LINK_PREFIX, TABLE_PADDING, TEXT_MAX_SIDE, TEXT_MIN_SIDE, elementLink, type Affine, type ImageElement, type PageElement, type PageFile, type ShapeElement, type StrokeElement, type TableElement, type TextElement, type WebElement } from "../model/pageFile";
import { decodeStroke, encodeStroke } from "../model/strokeCodec";
import type { VectorShape } from "../model/vector";
import { chromeReach, drawSelectionChrome, onHandle, onKnob, onSide, pointOf, HANDLE_REACH, type Point as ViewPoint, type SelectionFrame } from "../editor/selectionChrome";
import type { Arrange, SelectionInfo, StyleEdit, WordsEdit } from "../editor/model";
import type { TableEdit } from "../editor/selectionCards";
import { Camera, PageLayout } from "./layout";
import type { PageEntry } from "./notebook";
import {
  arranged,
  bowedMiddle,
  canRecolour,
  editedTable,
  editedWords,
  frameAfter,
  frameAround,
  frameHugging,
  lineHandles,
  linked,
  movedHandle,
  recoloured,
  restyled,
  selectionLook,
  snappedAngle,
  withCell,
} from "./edits";
import { Lasso, applyPoint, compose, isStill, transformElement, translation, turnAndScaleAbout, unionBounds } from "./selection";
import { TextEdit, type TextStyleChange } from "./textEdit";
import { ERASER_RADII, brushOf, colorOf, fingerDraws, sizeOf, vectorStyleOf, type ToolState } from "./tools";

/*
 * The pages of a notebook on screen (Android's `InkCanvasView`): every page
 * laid out down the screen or across it, each on its own paper, with two
 * canvases the size of the view, one with the pages and what is on them,
 * one above with what is being done just now (a stroke being written, a
 * lasso, a shape being pulled out, the frame round a selection).
 *
 * A pen, a mouse or a finger works the tool in hand. Once a pen has been
 * seen, fingers only move the pages, unless they are set to draw; two fingers
 * move and zoom them, as does a trackpad pinch, and the wheel scrolls them.
 */

/** Room kept round the pages, in CSS pixels (`edgeInset`). */
const EDGE = 16;
/** How far a press may travel, in CSS pixels, and still be a tap (`TAP_SLOP`, the touch slop). */
const TAP_SLOP = 10;
const TOUCH_SLOP = 8;
/** A press shorter than this is quick: a tap. */
const TAP_MILLIS = 300;
/** A pen held still this long on a thing picks it up. */
const HOLD_TO_SELECT_MILLIS = 450;
/** A finger that has only just started drawing gives way to a second finger this soon. */
const FINGER_GRACE_MILLIS = 180;
/** How far a selection's frame stands from what it holds, in CSS pixels. */
const SELECTION_PADDING = 8;
const MIN_SELECTION_SCALE = 0.2;
const MAX_SELECTION_SCALE = 6;
/** A copy stands this far below and right of what it copies, in page points. */
const DUPLICATE_OFFSET = 14;
/** A drag shorter than this, in page points, makes no shape. */
const MIN_SHAPE_EXTENT = 3;
/** Across, a page turns when dragged this share of the view, or flung this fast (CSS pixels a second). */
const TURN_SHARE = 0.18;
const TURN_VELOCITY = 420;
const TURN_MILLIS = 320;
const SCROLL_TO_PAGE_MILLIS = 260;
/** Room between a new box of words and the page's right edge. */
const TEXT_MARGIN = 24;
/** A tap this near a box of words, in page points, opens it. */
const TEXT_HIT_SLOP = 6;

const SURROUND = "#f1f1f3";
const SURROUND_DARK = "#141413";
const PAGE_SHADOW = "rgb(16 24 40 / 0.14)";
const PAGE_SHADOW_DARK = "rgb(0 0 0 / 0.55)";
const LASSO_COLOR = "#2F6FED";

interface Point {
  x: number;
  y: number;
}

/** What the surface needs to know, and tells, about the notebook and the screen around it. */
export interface SurfaceHost {
  pages(): readonly PageEntry[];
  tools(): ToolState;
  locked(): boolean;
  focused(): boolean;
  horizontal(): boolean;
  /** Keys are meant for the pages just now. */
  listening(): boolean;
  /** How far down the bars at the top reach, and up the tray at the foot. */
  topReserve(): number;
  bottomReserve(): number;
  /** The app is dark: the room round the pages is. */
  dark(): boolean;
  /** The page in view and the zoom, a hundred at fit width, changed. */
  viewport(page: number, zoom: number): void;
  /** What is selected changed, or moved on screen. */
  selection(): void;
  /** Words began or stopped being typed. */
  typing(on: boolean): void;
  /** A pen touched the page. */
  stylus(): void;
  /** Something that leads somewhere was tapped: a web address, or a page of this notebook. */
  openLink(link: string): void;
  /** A video card was tapped. */
  playVideo(card: WebElement): void;
  /** One finger tapped and did nothing else: beside the pages, or on one. */
  tapped(onPage: boolean): void;
  /** Two fingers tapped: undo. Three: redo. */
  undoGesture(): void;
  redoGesture(): void;
}

interface Selected {
  pageId: string;
  ids: string[];
  /** The frame round what is selected, in page points of its page, turned with it. */
  frame: SelectionFrame;
}

type Mode =
  | { kind: "ink"; capture: StrokeCapture; hold: PageElement | null }
  | { kind: "erase"; before: PageFile; last: Point; radius: number; precise: boolean }
  | { kind: "lasso"; points: Point[] }
  | { kind: "vector"; tool: "shape" | "arrow"; start: Point; end: Point; shift: boolean; seed: number }
  | { kind: "text"; at: Point }
  | { kind: "activate"; target: PageElement }
  | { kind: "move" | "scale" | "turn" | "stretch"; before: PageFile; originals: PageElement[]; frame: SelectionFrame; matrix: Affine; turnStart: number; last: Point }
  | { kind: "point"; before: PageFile; original: ShapeElement; handle: 0 | 1 | 2 }
  | { kind: "width"; before: PageFile; original: TextElement; side: -1 | 1 }
  | { kind: "pan"; lastX: number; lastY: number; trail: { x: number; y: number; t: number }[] };

/** One press on the surface: who made it, where and when it began, and what it does. */
interface Press {
  pointerId: number;
  pointerType: string;
  page: number;
  downX: number;
  downY: number;
  time: number;
  moved: boolean;
  /** It began by putting a selection away. */
  dismissed: boolean;
  mode: Mode;
  maxTouches: number;
}

interface Typing {
  edit: TextEdit;
  pageId: string;
  /** A cell of a table being typed in, rather than a box of words. */
  cell: { tableId: string; row: number; column: number } | null;
}

export class Surface {
  private readonly dry: HTMLCanvasElement;
  private readonly wet: HTMLCanvasElement;
  private readonly dryContext: CanvasRenderingContext2D;
  private readonly wetContext: CanvasRenderingContext2D;
  private width = 0;
  private height = 0;
  private ratio = 1;
  private layout = new PageLayout([]);
  private sizes = "";
  private camera = new Camera(1, 0, 0);
  private fitScale = 1;
  private cameraReady = false;
  /** Across, the page in view; panning and zooming keep to it until a swipe turns to another. */
  private turnedPage = 0;
  private animation = 0;
  /** Where the top of the first page rested when the view was last laid out. */
  private restingTop = 0;
  private press: Press | null = null;
  private readonly touches = new Map<number, { x: number; y: number }>();
  private pinch: { distance: number; x: number; y: number; start: number; moved: boolean; maxTouches: number } | null = null;
  private hover: { page: number; point: Point } | null = null;
  private frame = 0;
  private spaceHeld = false;
  private selected: Selected | null = null;
  private typingNow: Typing | null = null;
  private textSnapshot = "";
  private holdTimer = 0;
  private reportedPage = -1;
  private reportedZoom = -1;
  private reportedBox = "";
  /** While the surface changes a page itself, the change does not put its selection away. */
  private ownEdit = false;
  private readonly sorted = new WeakMap<PageFile, PageElement[]>();
  private readonly cleanups: (() => void)[] = [];

  constructor(
    private readonly stage: HTMLElement,
    private readonly host: SurfaceHost,
  ) {
    this.dry = this.canvas("page-dry");
    this.wet = this.canvas("page-wet");
    this.dryContext = this.dry.getContext("2d")!;
    this.wetContext = this.wet.getContext("2d")!;
    const observer = new ResizeObserver(() => this.resize());
    observer.observe(stage);
    this.cleanups.push(() => observer.disconnect());
    this.listen();
    this.stage.dataset.tool = host.tools().tool;
    // Pictures, stickers' drawings and the fonts of typed words arrive after the page is first drawn.
    const redraw = (): void => this.redraw();
    this.cleanups.push(onPictureArrived(redraw), onStickerArt(redraw), onFontLoaded(redraw));
  }

  destroy(): void {
    this.finishTyping();
    cancelAnimationFrame(this.frame);
    cancelAnimationFrame(this.animation);
    window.clearTimeout(this.holdTimer);
    for (const cleanup of this.cleanups) cleanup();
    this.dry.remove();
    this.wet.remove();
  }

  /** Draws everything again, on the next frame. */
  redraw(): void {
    if (this.frame) return;
    this.frame = requestAnimationFrame(() => {
      this.frame = 0;
      this.paintDry();
      this.paintWet();
      this.report();
    });
  }

  // ---- The notebook changed --------------------------------------------------------------

  /** Pages were added, removed, reordered or re-papered: they are laid out again, keeping the view. */
  pagesChanged(): void {
    if (this.selected && this.pageIndex(this.selected.pageId) < 0) this.clearSelection();
    if (this.typingNow && this.pageIndex(this.typingNow.pageId) < 0) this.finishTyping();
    this.rebuild(true);
  }

  /** What is on a page changed: from undo, a card of the bar, or the surface itself. */
  inkChanged(entry: PageEntry): void {
    const selected = this.selected;
    if (selected && selected.pageId === entry.id) {
      if (!this.ownEdit && !this.press) {
        // Undo or another edit changed the page under the selection.
        this.dropSelection();
      } else {
        const present = new Set(entry.editor.page.elements.map((e) => e.id));
        if (!selected.ids.every((id) => present.has(id))) this.dropSelection();
      }
    }
    this.redraw();
  }

  /** The page flow, the lock or the bars changed: the view is laid out again. */
  viewChanged(): void {
    if (this.host.locked()) {
      this.cancelPress();
      this.finishTyping();
      this.clearSelection();
    }
    this.rebuild(true);
  }

  /** The flow changed: pages are laid out the other way, the page in view kept in view. */
  flowChanged(): void {
    const page = Math.max(this.reportedPage, 0);
    this.cancelPress();
    this.finishTyping();
    this.turnedPage = page;
    this.sizes = "";
    this.rebuild(false);
    this.scrollToPage(page, false);
  }

  /** Called whenever a tool or its options change in the tray. */
  toolChanged(): void {
    const tools = this.host.tools();
    if (tools.tool !== "eraser") this.hover = null;
    if (tools.tool !== "lasso" && this.selected) this.clearSelection();
    if (this.typingNow) {
      if (tools.tool !== "text") this.finishTyping();
      else this.restyleText();
    }
    this.stage.dataset.tool = tools.tool;
    this.redraw();
  }

  private pages(): readonly PageEntry[] {
    return this.host.pages();
  }

  private pageIndex(pageId: string): number {
    return this.pages().findIndex((p) => p.id === pageId);
  }

  private room(index: number): PageRoom {
    const page = this.pages()[index];
    return { pageWidth: page?.record.width ?? 595, dark: page ? isDarkTone(page.record.tone) : false };
  }

  private canvas(name: string): HTMLCanvasElement {
    const canvas = document.createElement("canvas");
    canvas.className = name;
    canvas.setAttribute("aria-hidden", "true");
    this.stage.append(canvas);
    return canvas;
  }

  // ---- The view ------------------------------------------------------------------------------

  private get horizontal(): boolean {
    return this.host.horizontal();
  }

  private get topInset(): number {
    return EDGE + this.host.topReserve();
  }

  private get bottomInset(): number {
    return EDGE + this.host.bottomReserve();
  }

  private resize(): void {
    const rect = this.stage.getBoundingClientRect();
    const oldWidth = this.width;
    this.width = rect.width;
    this.height = rect.height;
    this.ratio = window.devicePixelRatio || 1;
    for (const canvas of [this.dry, this.wet]) {
      canvas.width = Math.max(1, Math.round(rect.width * this.ratio));
      canvas.height = Math.max(1, Math.round(rect.height * this.ratio));
    }
    if (!this.cameraReady) {
      this.rebuild(false);
    } else {
      // What was at the top stays at the top, and what was in the middle across stays in the middle.
      const ratio = this.camera.scale / this.fitScale;
      const anchorX = this.camera.toDocX(oldWidth / 2);
      const anchorY = this.camera.toDocY(0);
      // A notebook still resting at its top stays at its top, below the bars.
      const atTop = this.camera.offsetY >= this.restingTop - 1;
      this.fitScale = this.fitScaleFor(this.width, this.height);
      const scale = clamp(this.fitScale * ratio, this.minScale(), this.maxScale());
      this.camera = this.horizontal
        ? this.pageCamera(this.turnedPage, scale)
        : new Camera(scale, this.width / 2 - anchorX * scale, atTop ? this.topInset : -anchorY * scale);
      this.restingTop = this.topInset;
      this.clampCamera();
    }
    this.paintDry();
    this.paintWet();
    this.report();
  }

  /** Lays the pages out again, as they are now. */
  private rebuild(keepPosition: boolean): void {
    const pages = this.pages();
    const sizes = pages.map((p) => `${p.record.width}x${p.record.height}`).join(",") + (this.horizontal ? "|h" : "|v");
    const relayout = sizes !== this.sizes;
    this.sizes = sizes;
    if (relayout) this.layout = new PageLayout(pages.map((p) => ({ width: p.record.width, height: p.record.height })), this.horizontal);
    this.turnedPage = clamp(this.turnedPage, 0, Math.max(this.layout.pageCount - 1, 0));
    if (this.width > 0 && this.height > 0 && this.layout.pageCount > 0) {
      const oldFit = this.fitScale;
      this.fitScale = this.fitScaleFor(this.width, this.height);
      if (this.horizontal) {
        const ratio = keepPosition && this.cameraReady && oldFit > 0 ? this.camera.scale / oldFit : 1;
        this.camera = this.pageCamera(this.turnedPage, clamp(this.fitScale * ratio, this.minScale(), this.maxScale()));
      } else if (keepPosition && this.cameraReady && oldFit > 0) {
        this.camera = this.camera.with({ scale: clamp((this.camera.scale / oldFit) * this.fitScale, this.minScale(), this.maxScale()) });
      } else {
        this.camera = new Camera(this.fitScale, 0, this.topInset);
      }
      this.cameraReady = true;
      this.restingTop = this.topInset;
      this.clampCamera();
    }
    this.redraw();
  }

  /**
   * The zoom called 100%: down the page, the widest page fills the width;
   * across, the largest page fits whole between the bars and the tray.
   */
  private fitScaleFor(viewWidth: number, viewHeight: number): number {
    const acrossTheWidth = Camera.fitWidthScale(this.layout.maxWidth, viewWidth, EDGE);
    if (!this.horizontal || this.layout.maxHeight <= 0) return acrossTheWidth;
    const room = viewHeight - this.topInset - this.bottomInset;
    return room > 0 ? Math.min(acrossTheWidth, room / this.layout.maxHeight) : acrossTheWidth;
  }

  private minScale(): number {
    return this.horizontal ? this.fitScale : this.fitScale * 0.4;
  }

  private maxScale(): number {
    return this.fitScale * 8;
  }

  /** Across, the view that shows a page at a zoom: centred where it fits, otherwise from its leading edge. */
  private pageCamera(index: number, scale: number, forward = true): Camera {
    const page = clamp(index, 0, this.layout.pageCount - 1);
    const left = this.layout.left(page);
    const top = this.layout.top(page);
    const pageWidth = this.layout.width(page) * scale;
    const x =
      pageWidth <= this.width - EDGE * 2
        ? this.width / 2 - (left + this.layout.width(page) / 2) * scale
        : forward
          ? EDGE - left * scale
          : this.width - EDGE - (left + this.layout.width(page)) * scale;
    const pageHeight = this.layout.height(page) * scale;
    const room = this.height - this.topInset - this.bottomInset;
    const y = pageHeight <= room ? this.topInset + (room - pageHeight) / 2 - top * scale : this.topInset - top * scale;
    return new Camera(scale, x, y);
  }

  private clampCamera(): void {
    if (!this.cameraReady) return;
    if (this.horizontal) {
      const bounds = this.layout.pageBounds(clamp(this.turnedPage, 0, this.layout.pageCount - 1));
      const held = this.camera.clamped(bounds, this.width, this.height, this.topInset, this.bottomInset, EDGE);
      const pageHeight = (bounds.bottom - bounds.top) * held.scale;
      const room = this.height - this.topInset - this.bottomInset;
      this.camera = pageHeight <= room ? held.with({ offsetY: this.topInset + (room - pageHeight) / 2 - bounds.top * held.scale }) : held;
      return;
    }
    this.camera = this.camera.clamped(this.layout.bounds, this.width, this.height, this.topInset, EDGE * 2 + this.host.bottomReserve(), EDGE);
  }

  /** Scrolls so the given page starts at the top of the view; across, shows it whole. */
  scrollToPage(index: number, animate = true): void {
    if (!this.cameraReady || index < 0 || index >= this.layout.pageCount) return;
    let target: Camera;
    if (this.horizontal) {
      target = this.pageCamera(index, this.fitScale, index >= this.turnedPage);
      this.turnedPage = index;
    } else {
      const before = this.camera;
      this.camera = this.camera.with({ offsetY: this.topInset - this.layout.top(index) * this.camera.scale });
      this.clampCamera();
      target = this.camera;
      this.camera = before;
    }
    if (animate) this.animateTo(target, this.horizontal ? TURN_MILLIS : SCROLL_TO_PAGE_MILLIS);
    else {
      this.camera = target;
      this.redraw();
    }
  }

  /** Returns to the zoom at which a page fills the width. */
  fitWidth(): void {
    if (!this.cameraReady) return;
    cancelAnimationFrame(this.animation);
    if (this.horizontal) {
      this.camera = this.pageCamera(this.turnedPage, this.fitScale);
    } else {
      this.camera = this.camera.zoomedTo(this.fitScale, this.width / 2, 0);
      this.clampCamera();
    }
    this.redraw();
  }

  /** Eases the view to `target`; a touch stops it where it is. */
  private animateTo(target: Camera, millis: number, then?: () => void): void {
    cancelAnimationFrame(this.animation);
    const from = this.camera;
    const start = performance.now();
    const step = (now: number): void => {
      const t = Math.min((now - start) / millis, 1);
      const eased = 1 - Math.pow(1 - t, 3);
      this.camera = new Camera(
        from.scale + (target.scale - from.scale) * eased,
        from.offsetX + (target.offsetX - from.offsetX) * eased,
        from.offsetY + (target.offsetY - from.offsetY) * eased,
      );
      this.paintDry();
      this.paintWet();
      this.report();
      if (t < 1) this.animation = requestAnimationFrame(step);
      else {
        this.animation = 0;
        then?.();
      }
    };
    this.animation = requestAnimationFrame(step);
  }

  private panBy(dx: number, dy: number, free = false): void {
    this.camera = this.camera.panned(dx, dy);
    if (free && this.horizontal) {
      // Dragged across between pages: the page follows the finger, held only up and down.
      const x = this.camera.offsetX;
      this.clampCamera();
      this.camera = this.camera.with({ offsetX: x });
    } else {
      this.clampCamera();
    }
    this.redraw();
  }

  /** Zooms by `factor` about a point in the view, which stays where it is. */
  private zoomAt(factor: number, x: number, y: number): void {
    const scale = clamp(this.camera.scale * factor, this.minScale(), this.maxScale());
    if (scale === this.camera.scale) return;
    this.camera = this.camera.zoomedTo(scale, x, y);
    this.clampCamera();
    this.redraw();
  }

  /** Across, after a drag: on to the next page or back to the last, or back where it was. */
  private settleAcross(velocityX: number): void {
    if (!this.horizontal || this.layout.pageCount === 0) return;
    const resting = this.pageCamera(this.turnedPage, this.camera.scale);
    const dx = this.camera.offsetX - resting.offsetX;
    let target = this.turnedPage;
    if (Math.abs(this.camera.scale - this.fitScale) < 1e-6 || Math.abs(dx) > 0) {
      if ((dx < -this.width * TURN_SHARE || velocityX < -TURN_VELOCITY) && target < this.layout.pageCount - 1) target++;
      else if ((dx > this.width * TURN_SHARE || velocityX > TURN_VELOCITY) && target > 0) target--;
    }
    const forward = target >= this.turnedPage;
    this.turnedPage = target;
    this.animateTo(this.pageCamera(target, target === this.turnedPage ? this.camera.scale : this.fitScale, forward), TURN_MILLIS);
  }

  /** Down the page, a flung finger carries the pages on, slowing. */
  private fling(vx: number, vy: number): void {
    if (Math.hypot(vx, vy) < 200) return;
    cancelAnimationFrame(this.animation);
    let last = performance.now();
    let velocityX = vx;
    let velocityY = vy;
    const step = (now: number): void => {
      const dt = Math.min((now - last) / 1000, 0.05);
      last = now;
      const before = this.camera;
      this.camera = this.camera.panned(velocityX * dt, velocityY * dt);
      this.clampCamera();
      const decay = Math.pow(0.04, dt);
      velocityX *= decay;
      velocityY *= decay;
      this.paintDry();
      this.paintWet();
      this.report();
      const stuck = before.offsetX === this.camera.offsetX && before.offsetY === this.camera.offsetY;
      if (Math.hypot(velocityX, velocityY) > 20 && !stuck) this.animation = requestAnimationFrame(step);
      else this.animation = 0;
    };
    this.animation = requestAnimationFrame(step);
  }

  /** Tells the host which page is in view and at what zoom, and where the selection now stands. */
  private report(): void {
    if (this.cameraReady && this.layout.pageCount > 0) {
      const range = this.visibleRange();
      let page = 0;
      if (range) {
        const middle = this.horizontal && !this.animation ? this.turnedPage : this.layout.nearestPageAt(this.camera.toDocX(this.width / 2), this.camera.toDocY(this.height / 2));
        page = clamp(middle, range.first, range.last);
      }
      const zoom = Math.round((this.camera.scale / this.fitScale) * 100);
      if (page !== this.reportedPage || zoom !== this.reportedZoom) {
        this.reportedPage = page;
        this.reportedZoom = zoom;
        this.host.viewport(page, zoom);
      }
    }
    const info = this.selected ? this.selectionInfo() : null;
    const key = info ? `${Math.round(info.left)},${Math.round(info.top)},${Math.round(info.right)},${Math.round(info.bottom)}` : "";
    if (key !== this.reportedBox) {
      this.reportedBox = key;
      this.host.selection();
    }
  }

  /** The page in view, as last told. */
  get pageInView(): number {
    return Math.max(this.reportedPage, 0);
  }

  private visibleRange(): { first: number; last: number } | null {
    return this.horizontal
      ? this.layout.visiblePages(this.camera.toDocX(0), this.camera.toDocX(this.width))
      : this.layout.visiblePages(this.camera.toDocY(0), this.camera.toDocY(this.height));
  }

  /** A view point in page points of page `index`. */
  private toPage(index: number, viewX: number, viewY: number): Point {
    return { x: this.camera.toDocX(viewX) - this.layout.left(index), y: this.camera.toDocY(viewY) - this.layout.top(index) };
  }

  /** A page point of page `index` in the view. */
  private toView(index: number, x: number, y: number): Point {
    return { x: this.camera.toViewX(this.layout.left(index) + x), y: this.camera.toViewY(this.layout.top(index) + y) };
  }

  /** Where a point of a page lies on the stage just now, and how large a page point is there. Null for a page that is not here. */
  placeOf(pageId: string, x: number, y: number): { x: number; y: number; scale: number } | null {
    const index = this.pageIndex(pageId);
    return index < 0 ? null : { ...this.toView(index, x, y), scale: this.camera.scale };
  }

  private viewPoint(event: { clientX: number; clientY: number }): Point {
    const rect = this.stage.getBoundingClientRect();
    return { x: event.clientX - rect.left, y: event.clientY - rect.top };
  }

  /** The page's own view transform, for placing the box being typed over it. */
  private pageView(index: number): { scale: number; x: number; y: number } {
    return { scale: this.camera.scale, x: this.camera.toViewX(this.layout.left(index)), y: this.camera.toViewY(this.layout.top(index)) };
  }

  // ---- Painting ------------------------------------------------------------------------------

  private elementsInOrder(page: PageFile): PageElement[] {
    let sorted = this.sorted.get(page);
    if (!sorted) {
      // Stable: elements of equal z keep the order they are stored in.
      sorted = [...page.elements].sort((a, b) => a.z - b.z);
      this.sorted.set(page, sorted);
    }
    return sorted;
  }

  /** Sets the context to draw page `index` in its page points. */
  private pageTransform(context: CanvasRenderingContext2D, index: number): void {
    const s = this.camera.scale * this.ratio;
    context.setTransform(s, 0, 0, s, this.camera.toViewX(this.layout.left(index)) * this.ratio, this.camera.toViewY(this.layout.top(index)) * this.ratio);
  }

  private paintDry(): void {
    const context = this.dryContext;
    context.setTransform(1, 0, 0, 1, 0, 0);
    const dark = this.host.dark();
    context.fillStyle = dark ? SURROUND_DARK : SURROUND;
    context.fillRect(0, 0, this.dry.width, this.dry.height);
    if (!this.cameraReady) return;
    const range = this.visibleRange();
    if (!range) return;
    const pages = this.pages();
    const typing = this.typingNow;
    for (let index = range.first; index <= range.last; index++) {
      const entry = pages[index];
      if (!entry) continue;
      const { width, height } = entry.record;
      this.pageTransform(context, index);
      // The sheet lies on the desk, lit from above: one tight shadow, cast down.
      context.save();
      context.shadowColor = dark ? PAGE_SHADOW_DARK : PAGE_SHADOW;
      context.shadowBlur = 6 * this.ratio;
      context.shadowOffsetY = 1.5 * this.ratio;
      context.fillStyle = "#ffffff";
      context.fillRect(0, 0, width, height);
      context.restore();
      context.save();
      context.beginPath();
      context.rect(0, 0, width, height);
      context.clip();
      drawPaper(context, { width, height, paper: entry.record.paper, tone: entry.record.tone });
      const room = this.room(index);
      const visible = {
        left: this.camera.toDocX(0) - this.layout.left(index),
        top: this.camera.toDocY(0) - this.layout.top(index),
        right: this.camera.toDocX(this.width) - this.layout.left(index),
        bottom: this.camera.toDocY(this.height) - this.layout.top(index),
      };
      const hidden = typing && typing.pageId === entry.id && !typing.cell ? typing.edit.id : null;
      for (const element of this.elementsInOrder(entry.editor.page)) {
        if (element.id === hidden) continue;
        let shown: PageElement = element;
        if (typing?.cell && element.id === typing.cell.tableId && element.type === "table") {
          // The cell being typed in is left to the field over it.
          shown = { ...element, cells: element.cells.map((row, r) => (r === typing.cell!.row ? row.map((c, i) => (i === typing.cell!.column ? "" : c)) : row)) };
        }
        const box = elementBounds(shown, room);
        if (!box || !boxesMeet(box, visible)) continue;
        context.save();
        try {
          drawElement(context, shown, room);
        } catch {
          // One thing this version cannot draw leaves the rest of the page whole.
        }
        context.restore();
      }
      context.restore();
    }
    if (typing) {
      const index = this.pageIndex(typing.pageId);
      if (index >= 0) typing.edit.place(this.pageView(index));
    }
  }

  private paintWet(): void {
    const context = this.wetContext;
    context.setTransform(1, 0, 0, 1, 0, 0);
    context.clearRect(0, 0, this.wet.width, this.wet.height);
    if (!this.cameraReady) return;
    const press = this.press;
    const mode = press?.mode;
    const tools = this.host.tools();
    this.wet.classList.toggle("multiply", mode?.kind === "ink" && tools.tool === "highlighter");
    if (press && mode?.kind === "ink" && mode.capture.samples.length > 0) {
      const page = this.pages()[press.page];
      if (page) {
        this.pageTransform(context, press.page);
        context.save();
        context.beginPath();
        context.rect(0, 0, page.record.width, page.record.height);
        context.clip();
        drawStroke(context, this.wetStroke(mode.capture));
        context.restore();
      }
    }
    if (press && mode?.kind === "vector") {
      const made = this.vectorFrom(mode);
      const page = this.pages()[press.page];
      if (made && page) {
        this.pageTransform(context, press.page);
        context.save();
        context.beginPath();
        context.rect(0, 0, page.record.width, page.record.height);
        context.clip();
        drawShape(context, made.shape, made.transform);
        context.restore();
      }
    }
    if (press && mode?.kind === "lasso" && mode.points.length > 1) this.paintLasso(context, press.page, mode.points);
    if (this.selected) this.paintSelection(context);
    const ring = press && mode?.kind === "erase" ? { page: press.page, point: mode.last } : tools.tool === "eraser" ? this.hover : null;
    if (ring) {
      this.pageTransform(context, ring.page);
      const radius = ERASER_RADII[tools.eraserIndex] ?? 10;
      context.beginPath();
      context.arc(ring.point.x, ring.point.y, radius, 0, Math.PI * 2);
      context.lineWidth = 1.5 / this.camera.scale;
      context.strokeStyle = "rgb(27 28 32 / 0.55)";
      context.fillStyle = "rgb(255 255 255 / 0.35)";
      context.fill();
      context.stroke();
    }
  }

  /** The loop as it is drawn: a dashed line in view pixels, closing back to where it began. */
  private paintLasso(context: CanvasRenderingContext2D, page: number, points: readonly Point[]): void {
    context.setTransform(this.ratio, 0, 0, this.ratio, 0, 0);
    context.beginPath();
    points.forEach((p, i) => {
      const s = this.toView(page, p.x, p.y);
      if (i === 0) context.moveTo(s.x, s.y);
      else context.lineTo(s.x, s.y);
    });
    context.lineWidth = 1.5;
    context.lineJoin = "round";
    context.lineCap = "round";
    context.setLineDash([6, 5]);
    context.strokeStyle = LASSO_COLOR;
    context.stroke();
    context.setLineDash([]);
  }

  /** The frame round a selection (Android's `SelectionChrome`), in view pixels. */
  private paintSelection(context: CanvasRenderingContext2D): void {
    const selected = this.selected;
    if (!selected) return;
    const index = this.pageIndex(selected.pageId);
    if (index < 0) return;
    const frame = this.viewFrame();
    if (!frame) return;
    const elements = this.selectedElements();
    const lone = elements.length === 1 ? elements[0]! : null;
    const line = lone?.type === "shape" && lone.shape.kind === "line" ? lone : null;
    const words = lone?.type === "text" ? lone : null;
    const press = this.press;
    context.setTransform(this.ratio, 0, 0, this.ratio, 0, 0);
    drawSelectionChrome(context, {
      corners: [pointOf(frame, -frame.halfW, -frame.halfH), pointOf(frame, frame.halfW, -frame.halfH), pointOf(frame, frame.halfW, frame.halfH), pointOf(frame, -frame.halfW, frame.halfH)],
      darkPaper: this.room(index).dark === true,
      turning: press?.mode.kind === "turn",
      resizable: !line,
      sides: !!words,
      ...(line ? { points: this.lineHandlesInView(index, line) } : {}),
    });
  }

  private wetStroke(capture: StrokeCapture): StrokeElement {
    const tools = this.host.tools();
    const kind = tools.tool === "ballpoint" || tools.tool === "highlighter" ? tools.tool : "pen";
    return { type: "stroke", id: "", z: 0, brush: brushOf(tools, kind), points: capture.points(), transform: IDENTITY };
  }

  // ---- Input -------------------------------------------------------------------------------

  private listen(): void {
    const stage = this.stage;
    const on = <K extends keyof HTMLElementEventMap>(target: HTMLElement | Window, type: K, handler: (event: HTMLElementEventMap[K]) => void, options?: AddEventListenerOptions): void => {
      target.addEventListener(type, handler as EventListener, options);
      this.cleanups.push(() => target.removeEventListener(type, handler as EventListener, options));
    };
    on(stage, "pointerdown", (e) => this.down(e));
    on(stage, "pointermove", (e) => this.move(e));
    on(stage, "pointerup", (e) => this.up(e, false));
    on(stage, "pointercancel", (e) => this.up(e, true));
    on(stage, "pointerleave", (e) => {
      if (e.pointerType !== "touch" && this.hover) {
        this.hover = null;
        this.redraw();
      }
    });
    on(stage, "contextmenu", (e) => e.preventDefault());
    on(stage, "wheel", (e) => this.wheel(e), { passive: false });
    // Safari's own trackpad pinch: turned into zoom, never into zooming the whole window.
    let gestureScale = 1;
    stage.addEventListener("gesturestart", (e) => {
      e.preventDefault();
      gestureScale = 1;
    });
    stage.addEventListener("gesturechange", (e) => {
      e.preventDefault();
      const gesture = e as Event & { scale: number; clientX: number; clientY: number };
      const at = this.viewPoint(gesture);
      this.zoomAt(gesture.scale / gestureScale, at.x, at.y);
      gestureScale = gesture.scale;
    });
    on(window, "keydown", (e) => {
      if (e.code === "Space" && !isTyping(e) && this.host.listening()) {
        this.spaceHeld = true;
        if (e.target === document.body) e.preventDefault();
      }
      if (e.key === "Shift" && this.press?.mode.kind === "vector") {
        this.press.mode.shift = true;
        this.redraw();
      }
    });
    on(window, "keyup", (e) => {
      if (e.code === "Space") this.spaceHeld = false;
      if (e.key === "Shift" && this.press?.mode.kind === "vector") {
        this.press.mode.shift = false;
        this.redraw();
      }
    });
  }

  private down(event: PointerEvent): void {
    if (!this.cameraReady) return;
    cancelAnimationFrame(this.animation);
    this.animation = 0;
    const pen = event.pointerType === "pen";
    const mouse = event.pointerType === "mouse";
    if (pen) this.host.stylus();
    const at = this.viewPoint(event);

    if (event.pointerType === "touch") {
      this.touches.set(event.pointerId, { x: event.clientX, y: event.clientY });
      this.stage.setPointerCapture(event.pointerId);
      if (this.touches.size > 1) {
        // A pen in use ignores every other touch. A finger that has only just started drawing gives way to a second.
        const press = this.press;
        if (press && press.pointerType !== "touch") return;
        if (press && press.mode.kind !== "pan" && press.mode.kind !== "activate" && press.mode.kind !== "text") {
          const drawing = press.mode.kind === "ink" || press.mode.kind === "erase" || press.mode.kind === "lasso" || press.mode.kind === "vector";
          if (!drawing || event.timeStamp - press.time > FINGER_GRACE_MILLIS) return;
        }
        if (press) this.cancelPress();
        this.startPinch(event.timeStamp);
        return;
      }
    }
    if (this.press) return;
    if (this.typingNow) {
      // A press anywhere but the box being typed in ends the typing, and does nothing else.
      this.finishTyping();
      if (event.pointerType === "touch") this.touches.delete(event.pointerId);
      return;
    }
    if (mouse && (event.button === 1 || (this.spaceHeld && event.button === 0))) {
      this.stage.setPointerCapture(event.pointerId);
      this.startPress(event, -1, { kind: "pan", lastX: at.x, lastY: at.y, trail: [] }, false);
      this.stage.classList.add("panning");
      return;
    }
    // The pen's eraser end, or its barrel button where the browser reports it as the eraser.
    const eraserEnd = pen && (event.button === 5 || (event.buttons & 32) !== 0);
    if (mouse && event.button !== 0) return;
    if (pen && event.button !== 0 && !eraserEnd) return;
    if (event.pointerType !== "touch") this.stage.setPointerCapture(event.pointerId);

    const tools = this.host.tools();
    const locked = this.host.locked();
    // Typing is not drawing: a finger can open a box of words whatever fingers otherwise do.
    const draws = !locked && (pen || mouse || (!this.host.focused() && (fingerDraws(tools) || tools.tool === "text")));
    const docX = this.camera.toDocX(at.x);
    const docY = this.camera.toDocY(at.y);
    const pageIndex = this.layout.pageAt(docX, docY);

    // A live selection gets first refusal: drag it, size it, turn it, or put it away.
    let dismissed = false;
    if (this.selected && draws) {
      const taken = this.takeSelection(event, at);
      if (taken) return;
      this.clearSelection();
      dismissed = true;
    }

    // Beside the pages, locked, or nothing in hand: whatever touches the page moves it.
    if (!draws || pageIndex < 0 || tools.tool === "hand") {
      this.startPress(event, pageIndex, { kind: "pan", lastX: at.x, lastY: at.y, trail: [{ x: at.x, y: at.y, t: event.timeStamp }] }, dismissed);
      if (mouse && tools.tool === "hand") this.stage.classList.add("panning");
      return;
    }
    const point = this.toPage(pageIndex, at.x, at.y);
    const erasing = eraserEnd || tools.tool === "eraser";
    const entry = this.pages()[pageIndex]!;
    // A web card, or the mark of something that leads somewhere, answers a tap instead of being written on.
    if (!erasing && tools.tool !== "lasso") {
      const target = this.targetAt(pageIndex, point.x, point.y, false);
      if (target) {
        this.startPress(event, pageIndex, { kind: "activate", target }, dismissed);
        return;
      }
    }
    if (erasing) {
      const radius = ERASER_RADII[tools.eraserIndex] ?? 10;
      const mode: Mode = { kind: "erase", before: entry.editor.page, last: point, radius, precise: tools.eraserMode === "precise" };
      this.startPress(event, pageIndex, mode, dismissed);
      this.eraseAlong(pageIndex, mode, [point], true);
      this.redraw();
      return;
    }
    if (tools.tool === "lasso") {
      this.startPress(event, pageIndex, { kind: "lasso", points: [point] }, dismissed);
      return;
    }
    if (tools.tool === "shape" || tools.tool === "arrow") {
      const seed = new Int32Array(1);
      crypto.getRandomValues(seed);
      this.startPress(event, pageIndex, { kind: "vector", tool: tools.tool, start: point, end: point, shift: event.shiftKey, seed: Math.abs(seed[0]!) || 1 }, dismissed);
      return;
    }
    if (tools.tool === "text") {
      this.startPress(event, pageIndex, { kind: "text", at: point }, dismissed);
      return;
    }
    const capture = new StrokeCapture(event, (clientX, clientY) => {
      const v = this.viewPoint({ clientX, clientY });
      return this.toPage(pageIndex, v.x, v.y);
    });
    const hold = this.objectAt(pageIndex, point.x, point.y);
    this.startPress(event, pageIndex, { kind: "ink", capture, hold }, dismissed);
    if (hold) this.holdTimer = window.setTimeout(() => this.pickUpHeld(), HOLD_TO_SELECT_MILLIS);
    this.redraw();
  }

  private startPress(event: PointerEvent, page: number, mode: Mode, dismissed: boolean): void {
    const at = this.viewPoint(event);
    this.press = {
      pointerId: event.pointerId,
      pointerType: event.pointerType,
      page,
      downX: at.x,
      downY: at.y,
      time: event.timeStamp,
      moved: false,
      dismissed,
      mode,
      maxTouches: 1,
    };
  }

  /** A press on the selection's frame: a side, a line's handle, the knob, the corner, or inside. True when taken. */
  private takeSelection(event: PointerEvent, at: Point): boolean {
    const selected = this.selected!;
    const index = this.pageIndex(selected.pageId);
    const frame = this.viewFrame();
    if (index < 0 || !frame) return false;
    const elements = this.selectedElements();
    const lone = elements.length === 1 ? elements[0]! : null;
    const editor = this.pages()[index]!.editor;
    const before = editor.page;
    const lift = (kind: "move" | "scale" | "turn" | "stretch"): void => {
      this.startPress(event, index, {
        kind,
        before,
        originals: elements,
        frame: selected.frame,
        matrix: IDENTITY,
        turnStart: Math.atan2(at.y - frame.cy, at.x - frame.cx),
        last: this.toPage(index, at.x, at.y),
      }, false);
      this.stage.classList.add("holding");
    };
    if (lone?.type === "text" && onSide(frame, at.x, at.y) !== 0) {
      this.startPress(event, index, { kind: "width", before, original: lone, side: onSide(frame, at.x, at.y) as -1 | 1 }, false);
      return true;
    }
    if (lone?.type === "shape" && lone.shape.kind === "line") {
      const handles = this.lineHandlesInView(index, lone);
      for (const handle of [0, 2, 1] as const) {
        const h = handles[handle];
        if (h && Math.hypot(at.x - h.x, at.y - h.y) <= HANDLE_REACH) {
          this.startPress(event, index, { kind: "point", before, original: lone, handle }, false);
          return true;
        }
      }
    }
    if (onKnob(frame, at.x, at.y)) {
      lift("turn");
      return true;
    }
    const line = lone?.type === "shape" && lone.shape.kind === "line";
    if (!line && onHandle(frame, at.x, at.y)) {
      lift(lone?.type === "shape" ? "stretch" : "scale");
      return true;
    }
    if (inFrame(frame, at.x, at.y)) {
      lift("move");
      return true;
    }
    return false;
  }

  private move(event: PointerEvent): void {
    if (event.pointerType === "touch" && this.touches.has(event.pointerId)) {
      this.touches.set(event.pointerId, { x: event.clientX, y: event.clientY });
      if (this.pinch) {
        this.continuePinch();
        return;
      }
    }
    const press = this.press;
    if (!press || press.pointerId !== event.pointerId) {
      if (event.pointerType !== "touch") this.hovered(event);
      return;
    }
    const at = this.viewPoint(event);
    if (!press.moved && Math.hypot(at.x - press.downX, at.y - press.downY) > (press.mode.kind === "pan" ? TOUCH_SLOP : TAP_SLOP)) {
      press.moved = true;
      this.cancelHold();
    }
    const events = event.getCoalescedEvents?.() ?? [];
    const samples = events.length > 0 ? events : [event];
    const mode = press.mode;
    const page = press.page;
    switch (mode.kind) {
      case "ink":
        for (const sample of samples) mode.capture.add(sample);
        break;
      case "erase":
        this.eraseAlong(
          page,
          mode,
          samples.map((s) => {
            const v = this.viewPoint(s);
            return this.toPage(page, v.x, v.y);
          }),
        );
        if (this.hover) this.hover = { page, point: mode.last };
        break;
      case "lasso":
        for (const sample of samples) {
          const v = this.viewPoint(sample);
          mode.points.push(this.toPage(page, v.x, v.y));
        }
        break;
      case "vector":
        mode.end = this.toPage(page, at.x, at.y);
        mode.shift = event.shiftKey;
        break;
      case "text":
        // The text tool opens a box on a tap. Dragged instead, it moves the pages.
        if (press.moved) {
          press.mode = { kind: "pan", lastX: press.downX, lastY: press.downY, trail: [] };
          this.move(event);
          return;
        }
        break;
      case "activate":
        // A finger dragged from a card moves the pages; a pen dragged from one does nothing.
        if (press.moved && press.pointerType === "touch") {
          press.mode = { kind: "pan", lastX: press.downX, lastY: press.downY, trail: [] };
          this.move(event);
          return;
        }
        break;
      case "pan":
        if (!press.moved) break;
        this.panBy(at.x - mode.lastX, at.y - mode.lastY, true);
        mode.lastX = at.x;
        mode.lastY = at.y;
        mode.trail.push({ x: at.x, y: at.y, t: event.timeStamp });
        while (mode.trail.length > 6) mode.trail.shift();
        return;
      case "move":
      case "scale":
      case "turn":
      case "stretch":
        this.continueTransform(page, mode, at, event.shiftKey);
        break;
      case "point":
        this.continuePoint(page, mode, at);
        break;
      case "width":
        this.continueWidth(page, mode, at);
        break;
    }
    this.redraw();
  }

  private hovered(event: PointerEvent): void {
    const tool = this.host.tools().tool;
    const at = this.viewPoint(event);
    if (tool === "eraser") {
      const page = this.layout.pageAt(this.camera.toDocX(at.x), this.camera.toDocY(at.y));
      this.hover = page >= 0 ? { page, point: this.toPage(page, at.x, at.y) } : null;
      this.redraw();
    }
    const frame = this.selected ? this.viewFrame() : null;
    if (frame) {
      this.stage.dataset.over = onKnob(frame, at.x, at.y) ? "turn" : onHandle(frame, at.x, at.y) ? "scale" : inFrame(frame, at.x, at.y) ? "move" : "";
    } else if (this.stage.dataset.over) {
      this.stage.dataset.over = "";
    }
  }

  private up(event: PointerEvent, cancelled: boolean): void {
    if (event.pointerType === "touch") {
      this.touches.delete(event.pointerId);
      if (this.pinch) {
        if (this.touches.size === 0) this.endPinch(event.timeStamp);
        else this.startPinch(event.timeStamp, true);
        return;
      }
    }
    const press = this.press;
    if (!press || press.pointerId !== event.pointerId) return;
    if (cancelled) {
      this.cancelPress();
      return;
    }
    this.cancelHold();
    this.press = null;
    this.stage.classList.remove("panning", "holding");
    const quick = event.timeStamp - press.time < TAP_MILLIS;
    // A tap that only put a selection away leaves nothing behind it: no dot of ink, nothing rubbed out.
    const onlyDismissed = press.dismissed && !press.moved && quick;
    const mode = press.mode;
    const page = press.page;
    switch (mode.kind) {
      case "ink":
        if (!onlyDismissed) this.finishStroke(page, mode.capture);
        break;
      case "erase": {
        const editor = this.pages()[page]?.editor;
        if (onlyDismissed) editor?.abandonLive(mode.before);
        else editor?.endLive(mode.before);
        break;
      }
      case "lasso":
        this.finishLasso(page, mode.points, press.moved);
        break;
      case "vector":
        if (!this.pickUpTapped(press, quick)) this.finishVector(page, mode);
        break;
      case "text":
        if (!press.moved && !onlyDismissed) this.openText(page, mode.at);
        break;
      case "activate":
        if (!press.moved && !onlyDismissed) this.activate(mode.target);
        break;
      case "move":
      case "scale":
      case "turn":
      case "stretch":
        this.commitTransform(page, mode, press);
        break;
      case "point":
      case "width":
        this.commitEdit(page, mode.before);
        break;
      case "pan": {
        const velocity = velocityOf(mode.trail);
        if (!press.moved && quick && !press.dismissed) {
          // One finger, or a pen or mouse beside the pages or with nothing in hand, tapped and did nothing else. On something that
          // leads somewhere, the tap follows it: reading a locked notebook, links work like links.
          const docX = this.camera.toDocX(press.downX);
          const docY = this.camera.toDocY(press.downY);
          const onPage = this.layout.pageAt(docX, docY);
          const point = onPage >= 0 ? this.toPage(onPage, press.downX, press.downY) : null;
          const target = point ? this.targetAt(onPage, point.x, point.y, true) : null;
          if (target) this.activate(target);
          else this.host.tapped(onPage >= 0);
        } else if (this.horizontal && press.moved) {
          this.settleAcross(velocity.x);
        } else if (press.moved && press.pointerType !== "mouse") {
          this.fling(velocity.x, velocity.y);
        }
        break;
      }
    }
    this.redraw();
  }

  /** Stops whatever is in progress and puts back what it changed. */
  private cancelPress(): void {
    const press = this.press;
    this.press = null;
    this.cancelHold();
    this.stage.classList.remove("panning", "holding");
    if (!press) return;
    const editor = this.pages()[press.page]?.editor;
    const mode = press.mode;
    if (mode.kind === "erase" || mode.kind === "move" || mode.kind === "scale" || mode.kind === "turn" || mode.kind === "stretch" || mode.kind === "point" || mode.kind === "width") {
      this.ownEdit = true;
      editor?.abandonLive(mode.before);
      this.ownEdit = false;
    }
    if (this.horizontal && mode.kind === "pan") this.settleAcross(0);
    this.redraw();
  }

  private cancelHold(): void {
    window.clearTimeout(this.holdTimer);
    this.holdTimer = 0;
  }

  // ---- Ink ---------------------------------------------------------------------------------

  /** The stroke passes through the stored format before it is kept, so the page holds exactly what is saved. */
  private finishStroke(page: number, capture: StrokeCapture): void {
    const editor = this.pages()[page]?.editor;
    if (!editor || capture.samples.length === 0) return;
    let points;
    try {
      points = decodeStroke(encodeStroke(capture.points()));
    } catch {
      return;
    }
    const { brush } = this.wetStroke(capture);
    editor.add({ type: "stroke", id: nextId(), brush, points, transform: IDENTITY });
    // Painted now, not on the next frame, so the wet stroke and the dry one never both show, or neither.
    if (this.frame) cancelAnimationFrame(this.frame);
    this.frame = 0;
    this.paintDry();
    this.paintWet();
  }

  /** The pen has been held still on a thing: the stroke it was starting goes, and the thing is picked up and carried. */
  private pickUpHeld(): void {
    const press = this.press;
    this.holdTimer = 0;
    if (!press || press.mode.kind !== "ink" || press.moved || !press.mode.hold) return;
    const target = press.mode.hold;
    this.select(press.page, [target]);
    const at = { x: press.downX, y: press.downY };
    const editor = this.pages()[press.page]!.editor;
    const frame = this.viewFrame();
    press.mode = {
      kind: "move",
      before: editor.page,
      originals: [target],
      frame: this.selected!.frame,
      matrix: IDENTITY,
      turnStart: frame ? Math.atan2(at.y - frame.cy, at.x - frame.cx) : 0,
      last: this.toPage(press.page, at.x, at.y),
    };
    this.stage.classList.add("holding");
    this.redraw();
  }

  // ---- Picking things up -------------------------------------------------------------------

  /** Whether (x, y) on a page lies on an element: its ink or outline, or its box. */
  private hits(index: number, element: PageElement, x: number, y: number): boolean {
    return elementHit(element, x, y, TAP_SLOP / this.camera.scale, this.room(index));
  }

  /**
   * The topmost thing on a page at (x, y): a shape, a line, a sticker, a
   * box of words, a picture, a table or a card. Handwriting is left to the
   * lasso, so writing over words never picks them up.
   */
  private objectAt(index: number, x: number, y: number): PageElement | null {
    const page = this.pages()[index]?.editor.page;
    if (!page) return null;
    const ordered = this.elementsInOrder(page);
    for (let i = ordered.length - 1; i >= 0; i--) {
      const element = ordered[i]!;
      if (element.type !== "stroke" && this.hits(index, element, x, y)) return element;
    }
    return null;
  }

  /** With a shape or a line in hand, a quick tap on a thing picks it up: a tap draws nothing. */
  private pickUpTapped(press: Press, quick: boolean): boolean {
    if (press.moved || !quick || press.dismissed) return false;
    const point = this.toPage(press.page, press.downX, press.downY);
    const target = this.objectAt(press.page, point.x, point.y);
    if (!target) return false;
    this.select(press.page, [target]);
    return true;
  }

  /**
   * What a tap at (x, y) would open or play: a web card, or the mark of
   * something that leads somewhere. With `whole`, a tap anywhere on such a
   * thing counts, not only on its mark: as when reading.
   */
  private targetAt(index: number, x: number, y: number, whole: boolean): PageElement | null {
    const page = this.pages()[index]?.editor.page;
    if (!page) return null;
    const room = this.room(index);
    const slop = TAP_SLOP / this.camera.scale;
    const ordered = this.elementsInOrder(page);
    for (let i = ordered.length - 1; i >= 0; i--) {
      const element = ordered[i]!;
      if (element.type === "web") {
        const local = toLocal(element.transform, x, y);
        if (local && local.x >= 0 && local.x <= element.width && local.y >= 0 && local.y <= element.height) return element;
        continue;
      }
      if (elementLink(element) === null) continue;
      const bounds = elementBounds(element, room);
      if (!bounds) continue;
      const badge = badgeBox(bounds);
      const onBadge = x >= badge.left - slop && x <= badge.right + slop && y >= badge.top - slop && y <= badge.bottom + slop;
      if (onBadge || (whole && this.hits(index, element, x, y))) return element;
    }
    return null;
  }

  private activate(element: PageElement): void {
    if (element.type === "web") {
      if (element.kind === "video") this.host.playVideo(element);
      else this.host.openLink(element.url);
      return;
    }
    const link = elementLink(element);
    if (link) this.host.openLink(link);
  }

  private finishLasso(index: number, points: readonly Point[], moved: boolean): void {
    const page = this.pages()[index]?.editor.page;
    if (!page) return;
    const lasso = new Lasso(points);
    const room = this.room(index);
    if (!moved || !lasso.isUsable) {
      // Too small to be a loop: a tap. A tap picks up the thing under it.
      const first = points[0];
      if (!first) return;
      const ordered = this.elementsInOrder(page);
      for (let i = ordered.length - 1; i >= 0; i--) {
        if (this.hits(index, ordered[i]!, first.x, first.y)) {
          this.select(index, [ordered[i]!]);
          return;
        }
      }
      return;
    }
    const chosen = page.elements.filter((element) => lasso.takes(element, room));
    if (chosen.length > 0) this.select(index, chosen);
  }

  // ---- Shapes ------------------------------------------------------------------------------

  /** The shape or line a drag of the shape tool or the arrow tool makes, in its own space and where it stands (`VectorDrafts.drag`). */
  private vectorFrom(mode: Extract<Mode, { kind: "vector" }>): { shape: VectorShape; transform: Affine } | null {
    const tools = this.host.tools();
    const style = vectorStyleOf(tools, mode.tool);
    let dx = mode.end.x - mode.start.x;
    let dy = mode.end.y - mode.start.y;
    if (Math.hypot(dx, dy) < MIN_SHAPE_EXTENT) return null;
    if (mode.tool === "arrow" || tools.shapeKind === "line" || tools.shapeKind === "arrow") {
      const ends =
        mode.tool === "arrow"
          ? { lineType: tools.arrowType, startHead: tools.arrowStart, endHead: tools.arrowEnd }
          : { lineType: "straight" as const, startHead: "none" as const, endHead: tools.shapeKind === "arrow" ? ("arrow" as const) : ("none" as const) };
      if (mode.shift) {
        // Held to steps of fifteen degrees.
        const length = Math.hypot(dx, dy);
        const angle = Math.round(Math.atan2(dy, dx) / (Math.PI / 12)) * (Math.PI / 12);
        dx = Math.cos(angle) * length;
        dy = Math.sin(angle) * length;
      }
      // A curved line starts out gently bowed, to the left of the way it was drawn; its middle can be pulled further.
      const points = ends.lineType === "curved" ? [0, 0, ...bowedMiddle(0, 0, dx, dy), dx, dy] : [0, 0, dx, dy];
      return { shape: { kind: "line", style, seed: mode.seed, width: 0, height: 0, points, ...ends }, transform: translation(mode.start.x, mode.start.y) };
    }
    if (mode.shift) {
      // Held square: a square, a circle, a diamond as wide as it is tall.
      const side = Math.max(Math.abs(dx), Math.abs(dy));
      dx = Math.sign(dx || 1) * side;
      dy = Math.sign(dy || 1) * side;
    }
    return {
      shape: {
        kind: tools.shapeKind === "ellipse" || tools.shapeKind === "triangle" || tools.shapeKind === "diamond" ? tools.shapeKind : "rectangle",
        style,
        seed: mode.seed,
        width: Math.max(Math.abs(dx), 1),
        height: Math.max(Math.abs(dy), 1),
        points: [],
        lineType: "straight",
        startHead: "none",
        endHead: "none",
      },
      transform: translation(Math.min(mode.start.x, mode.start.x + dx), Math.min(mode.start.y, mode.start.y + dy)),
    };
  }

  private finishVector(index: number, mode: Extract<Mode, { kind: "vector" }>): void {
    const made = this.vectorFrom(mode);
    const editor = this.pages()[index]?.editor;
    if (!made || !editor) return;
    editor.add({ type: "shape", id: nextId(), shape: made.shape, transform: made.transform });
  }

  // ---- The selection -------------------------------------------------------------------------

  get hasSelection(): boolean {
    return this.selected !== null;
  }

  /** Selects things on a page, framed round them; a lone shape or box of words is framed round its own box, turned with it. */
  select(index: number, elements: readonly PageElement[], frame?: SelectionFrame): void {
    const entry = this.pages()[index];
    if (!entry || elements.length === 0) return;
    const room = this.room(index);
    let fitted = frame;
    if (!fitted) {
      const lone = elements.length === 1 ? elements[0]! : null;
      if (lone?.type === "shape" && lone.shape.kind !== "line") {
        fitted = frameHugging(0, 0, lone.shape.width, lone.shape.height, lone.transform);
      } else if (lone?.type === "text") {
        const box = localBox(lone, room);
        fitted = box ? frameHugging(box.left, box.top, box.right, box.bottom, lone.transform) : undefined;
      }
      if (!fitted) {
        const bounds = unionBounds(elements, room);
        if (!bounds) return;
        fitted = frameAround(bounds);
      }
    }
    this.selected = { pageId: entry.id, ids: elements.map((e) => e.id), frame: fitted };
    this.redraw();
    this.host.selection();
  }

  clearSelection(): void {
    if (!this.selected) return;
    this.dropSelection();
  }

  private dropSelection(): void {
    this.selected = null;
    this.stage.dataset.over = "";
    this.redraw();
    this.host.selection();
  }

  /** Takes up everything on the page in view. */
  selectAll(): void {
    const index = this.pageInView;
    const page = this.pages()[index]?.editor.page;
    if (page && page.elements.length > 0) this.select(index, page.elements);
  }

  private selectedElements(): PageElement[] {
    const selected = this.selected;
    if (!selected) return [];
    const page = this.pages()[this.pageIndex(selected.pageId)]?.editor.page;
    if (!page) return [];
    const ids = new Set(selected.ids);
    return page.elements.filter((e) => ids.has(e.id));
  }

  /** The selection's frame as it stands in the view, a little bigger than what it holds. */
  private viewFrame(): SelectionFrame | null {
    const selected = this.selected;
    if (!selected) return null;
    const index = this.pageIndex(selected.pageId);
    if (index < 0) return null;
    const press = this.press;
    const mode = press?.mode;
    let frame = selected.frame;
    if (mode && (mode.kind === "move" || mode.kind === "scale" || mode.kind === "turn")) frame = frameAfter(mode.frame, mode.matrix);
    const centre = this.toView(index, frame.cx, frame.cy);
    return {
      cx: centre.x,
      cy: centre.y,
      halfW: frame.halfW * this.camera.scale + SELECTION_PADDING,
      halfH: frame.halfH * this.camera.scale + SELECTION_PADDING,
      angle: frame.angle,
    };
  }

  private lineHandlesInView(index: number, line: ShapeElement): ViewPoint[] {
    return lineHandles(line.shape).map(([x, y]) => {
      const [px, py] = applyPoint(line.transform, x, y);
      return this.toView(index, px, py);
    });
  }

  /** What is selected, as the selection bar needs it: where it stands in the view, and what can be done to it. */
  selectionInfo(): SelectionInfo | null {
    const selected = this.selected;
    const frame = this.viewFrame();
    if (!selected || !frame) return null;
    const index = this.pageIndex(selected.pageId);
    const elements = this.selectedElements();
    if (elements.length === 0) return null;
    const box = chromeReach(frame);
    // A sketched outline can wobble past the frame that hugs a shape's box, more so zoomed in.
    const drawn = unionBounds(elements, this.room(index));
    if (drawn) {
      const a = this.toView(index, drawn.left, drawn.top);
      const b = this.toView(index, drawn.right, drawn.bottom);
      box.left = Math.min(box.left, a.x);
      box.top = Math.min(box.top, a.y);
      box.right = Math.max(box.right, b.x);
      box.bottom = Math.max(box.bottom, b.y);
    }
    const links = [...new Set(elements.map((e) => elementLink(e)))];
    const words = elements.filter((e): e is TextElement => e.type === "text");
    const lone = elements.length === 1 ? elements[0]! : null;
    return {
      left: box.left,
      top: box.top,
      right: box.right,
      bottom: box.bottom,
      count: elements.length,
      canRecolour: canRecolour(elements),
      look: selectionLook(elements),
      link: links.length === 1 ? links[0]! : null,
      table: lone?.type === "table" ? { rows: lone.rows, columns: lone.columns, header: lone.header } : null,
      words: words.length > 0
        ? {
            font: new Set(words.map((w) => w.font)).size === 1 ? words[0]!.font : null,
            fontSize: words[0]!.fontSize,
            bold: words[0]!.bold,
            italic: words[0]!.italic,
            underline: words[0]!.underline,
            strike: words[0]!.strike,
            align: words[0]!.align,
          }
        : null,
      // Taking a picture's background out needs Google's subject finder, which the web does not have.
      picture: false,
    };
  }

  /** Changes what is selected as one undo step, keeping it selected with `frame` (or framed afresh). */
  private editSelection(change: (elements: PageElement[]) => PageElement[], keepFrame = true): void {
    const selected = this.selected;
    if (!selected) return;
    const index = this.pageIndex(selected.pageId);
    const editor = this.pages()[index]?.editor;
    const elements = this.selectedElements();
    if (!editor || elements.length === 0) return;
    const changed = change(elements).filter((e, i) => e !== elements[i]);
    if (changed.length === 0) return;
    this.ownEdit = true;
    editor.update(changed);
    this.ownEdit = false;
    const now = this.selectedElements();
    if (keepFrame) this.select(index, now, selected.frame);
    else this.select(index, now);
  }

  deleteSelection(): void {
    const selected = this.selected;
    if (!selected) return;
    const editor = this.pages()[this.pageIndex(selected.pageId)]?.editor;
    this.dropSelection();
    this.ownEdit = true;
    editor?.remove(new Set(selected.ids));
    this.ownEdit = false;
  }

  /** Copies what is selected a little below and to the right, on top of everything, and selects the copies. */
  duplicateSelection(): void {
    const selected = this.selected;
    const elements = this.selectedElements();
    if (!selected || elements.length === 0) return;
    const index = this.pageIndex(selected.pageId);
    const editor = this.pages()[index]!.editor;
    const shift = translation(DUPLICATE_OFFSET, DUPLICATE_OFFSET);
    const copies = [...elements]
      .sort((a, b) => a.z - b.z)
      .map((element) => {
        const { z: _z, ...rest } = transformElement({ ...element, id: nextId() }, shift);
        return rest;
      });
    this.ownEdit = true;
    editor.add(...copies);
    this.ownEdit = false;
    const ids = new Set(copies.map((c) => c.id));
    this.select(index, editor.page.elements.filter((e) => ids.has(e.id)), frameAfter(selected.frame, shift));
  }

  recolorSelection(argb: number): void {
    this.editSelection((elements) => elements.map((e) => recoloured(e, argb)));
  }

  restyleWords(edit: WordsEdit): void {
    const index = this.selected ? this.pageIndex(this.selected.pageId) : -1;
    const room = this.room(index);
    this.editSelection((elements) => elements.map((e) => (e.type === "text" ? editedWords(e, edit, growLimit(e, room)) : e)), false);
  }

  restyleSelection(edit: StyleEdit): void {
    this.editSelection((elements) => elements.map((e) => (e.type === "shape" ? restyled(e, edit) : e)), false);
  }

  arrangeSelection(move: Arrange): void {
    const selected = this.selected;
    if (!selected) return;
    const index = this.pageIndex(selected.pageId);
    const editor = this.pages()[index]?.editor;
    if (!editor) return;
    const room = this.room(index);
    const changed = arranged(editor.page.elements, new Set(selected.ids), move, (e) => elementBounds(e, room));
    if (changed.length === 0) return;
    this.ownEdit = true;
    editor.update(changed);
    this.ownEdit = false;
    this.select(index, this.selectedElements(), selected.frame);
  }

  linkSelection(link: string | null): void {
    this.editSelection((elements) => elements.map((e) => linked(e, link)));
  }

  editTable(edit: TableEdit): void {
    this.editSelection((elements) => elements.map((e) => (e.type === "table" ? editedTable(e, edit) : e)), false);
  }

  // ---- Moving, sizing and turning what is selected ------------------------------------------

  private continueTransform(index: number, mode: Extract<Mode, { kind: "move" | "scale" | "turn" | "stretch" }>, at: Point, shift: boolean): void {
    const editor = this.pages()[index]?.editor;
    if (!editor) return;
    const frame = mode.frame;
    const point = this.toPage(index, at.x, at.y);
    if (mode.kind === "move") {
      mode.matrix = translation(point.x - mode.last.x, point.y - mode.last.y);
    } else if (mode.kind === "turn") {
      const centre = this.toView(index, frame.cx, frame.cy);
      const step = shift ? Math.PI / 12 : 0;
      let angle = snappedAngle(frame.angle + Math.atan2(at.y - centre.y, at.x - centre.x) - mode.turnStart);
      if (step) angle = Math.round(angle / step) * step;
      mode.matrix = turnAndScaleAbout(frame.cx, frame.cy, angle - frame.angle, 1);
    } else if (mode.kind === "stretch") {
      // A lone shape is stretched by its corner to any width and height, its other corner staying put.
      const original = mode.originals[0];
      if (original?.type !== "shape") return;
      const local = toLocal(original.transform, point.x, point.y);
      if (!local) return;
      const least = 4;
      const width = Math.max(local.x, least);
      const height = Math.max(local.y, least);
      const changed: ShapeElement = { ...original, shape: { ...original.shape, width, height } };
      this.selected = { ...this.selected!, frame: frameHugging(0, 0, width, height, original.transform) };
      editor.live(new Set(), [changed]);
      return;
    } else {
      // The corner across from the handle stays where it is.
      const anchor = { x: frame.cx - frame.halfW * Math.cos(frame.angle) + frame.halfH * Math.sin(frame.angle), y: frame.cy - frame.halfW * Math.sin(frame.angle) - frame.halfH * Math.cos(frame.angle) };
      const startDiagonal = Math.max(2 * Math.hypot(frame.halfW, frame.halfH), 1);
      const diagonal = Math.hypot(point.x - anchor.x, point.y - anchor.y);
      const factor = clamp(diagonal / startDiagonal, MIN_SELECTION_SCALE, MAX_SELECTION_SCALE);
      mode.matrix = turnAndScaleAbout(anchor.x, anchor.y, 0, factor);
    }
    editor.live(new Set(), mode.originals.map((e) => transformElement(e, mode.matrix)));
  }

  private commitTransform(index: number, mode: Extract<Mode, { kind: "move" | "scale" | "turn" | "stretch" }>, press: Press): void {
    const editor = this.pages()[index]?.editor;
    if (!editor) return;
    this.ownEdit = true;
    if (mode.kind !== "stretch" && isStill(mode.matrix)) {
      editor.abandonLive(mode.before);
      this.ownEdit = false;
      // A tap on a lone box of words that is already selected opens it for typing.
      const only = mode.originals.length === 1 ? mode.originals[0] : undefined;
      if (mode.kind === "move" && !press.moved && only?.type === "text") this.editText(index, only);
      return;
    }
    editor.endLive(mode.before);
    this.ownEdit = false;
    const frame = mode.kind === "stretch" ? this.selected!.frame : frameAfter(mode.frame, mode.matrix);
    this.select(index, this.selectedElements(), frame);
  }

  /** Moves the line handle being dragged: an end goes where the pointer is; the middle bends the line. */
  private continuePoint(index: number, mode: Extract<Mode, { kind: "point" }>, at: Point): void {
    const editor = this.pages()[index]?.editor;
    const point = this.toPage(index, at.x, at.y);
    const local = toLocal(mode.original.transform, point.x, point.y);
    if (!editor || !local) return;
    const changed: ShapeElement = { ...mode.original, shape: movedHandle(mode.original.shape, mode.handle, local.x, local.y) };
    editor.live(new Set(), [changed]);
  }

  /**
   * Sets the width of a box of words pulled by a side: its far side stays,
   * and its words wrap within it. The width is then its own: it no longer
   * follows its words.
   */
  private continueWidth(index: number, mode: Extract<Mode, { kind: "width" }>, at: Point): void {
    const editor = this.pages()[index]?.editor;
    const point = this.toPage(index, at.x, at.y);
    const model = mode.original;
    const local = toLocal(model.transform, point.x, point.y);
    if (!editor || !local) return;
    const least = Math.max(model.fontSize * 1.5, TEXT_MIN_SIDE);
    let width: number;
    let transform = model.transform;
    if (mode.side > 0) {
      width = clamp(local.x, least, TEXT_MAX_SIDE);
    } else {
      const left = clamp(local.x, model.width - TEXT_MAX_SIDE, model.width - least);
      width = model.width - left;
      transform = compose(model.transform, translation(left, 0));
    }
    const sized: TextElement = { ...model, width, transform, autoWidth: false };
    const box = textBox(sized);
    const resized: TextElement = { ...sized, height: box.height };
    this.selected = { ...this.selected!, frame: frameHugging(0, 0, width, box.height, transform) };
    editor.live(new Set(), [resized]);
  }

  private commitEdit(index: number, before: PageFile): void {
    const editor = this.pages()[index]?.editor;
    if (!editor) return;
    this.ownEdit = true;
    editor.endLive(before);
    this.ownEdit = false;
    this.select(index, this.selectedElements());
  }

  // ---- Placing new things ------------------------------------------------------------------

  /** Where something new goes: the middle of what is on screen, on the page there or the one in view. */
  placeAt(): { page: number; x: number; y: number } | null {
    const viewX = this.width / 2;
    const viewY = (this.topInset + this.height - this.host.bottomReserve()) / 2;
    let page = this.layout.pageAt(this.camera.toDocX(viewX), this.camera.toDocY(viewY));
    if (page < 0) page = this.pageInView;
    if (!this.pages()[page]) return null;
    const point = this.toPage(page, viewX, viewY);
    return { page, ...point };
  }

  /** Puts a new element on a page, on top, and selects it, so it can be moved and sized at once. One undo step. */
  place(page: number, element: PageElement): void {
    const editor = this.pages()[page]?.editor;
    if (!editor) return;
    this.finishTyping();
    this.clearSelection();
    const { z: _z, ...rest } = element;
    this.ownEdit = true;
    editor.add(rest);
    this.ownEdit = false;
    const added = editor.page.elements.find((e) => e.id === element.id);
    if (added) this.select(page, [added]);
  }

  // ---- Typed words ---------------------------------------------------------------------------

  get typing(): boolean {
    return this.typingNow !== null;
  }

  /** A tap of the text tool: types in the table cell under it, opens the box of words under it, or a new one where it lands. */
  private openText(index: number, point: Point): void {
    const entry = this.pages()[index];
    if (!entry) return;
    this.clearSelection();
    const page = entry.editor.page;
    const room = this.room(index);
    const ordered = this.elementsInOrder(page);
    for (let i = ordered.length - 1; i >= 0; i--) {
      const table = ordered[i]!;
      if (table.type !== "table") continue;
      const local = toLocal(table.transform, point.x, point.y);
      const spot = local ? cellAt(table, local.x, local.y) : null;
      if (spot) {
        this.typeInCell(index, table, spot.row, spot.column);
        return;
      }
    }
    for (let i = ordered.length - 1; i >= 0; i--) {
      const words = ordered[i]!;
      if (words.type !== "text") continue;
      const box = elementBounds(words, room);
      if (box && point.x >= box.left - TEXT_HIT_SLOP && point.x <= box.right + TEXT_HIT_SLOP && point.y >= box.top - TEXT_HIT_SLOP && point.y <= box.bottom + TEXT_HIT_SLOP) {
        this.editText(index, words);
        return;
      }
    }
    const tools = this.host.tools();
    const fontSize = sizeOf(tools.text);
    // A new box starts as narrow as a letter and grows as words are typed, to the page's margin, where they wrap.
    const least = fontSize * 2;
    const left = Math.max(Math.min(point.x, entry.record.width - TEXT_MARGIN - least), 0);
    const draft: TextElement = {
      type: "text",
      id: nextId(),
      z: 0,
      // The first line's middle sits where the tap landed.
      transform: translation(left, Math.max(0, point.y - fontSize * 0.62)),
      text: "",
      width: least,
      height: fontSize * 1.25,
      fontSize,
      color: colorOf(tools.text),
      font: tools.textFont,
      autoWidth: true,
      ...tools.textLook,
    };
    this.startTyping(index, draft, true, null);
  }

  private editText(index: number, element: TextElement): void {
    this.clearSelection();
    this.startTyping(index, element, false, null);
  }

  /** Types in one cell of a table: a field over the cell, as wide as its column. */
  private typeInCell(index: number, table: TableElement, row: number, column: number): void {
    const origin = compose(table.transform, translation(columnLeft(table, column) + TABLE_PADDING, rowTop(table, row) + TABLE_PADDING));
    const draft: TextElement = {
      type: "text",
      id: `${table.id}#cell`,
      z: 0,
      transform: origin,
      text: tableCell(table, row, column),
      width: Math.max((table.columnWidths[column] ?? 0) - TABLE_PADDING * 2, 8),
      height: table.fontSize * 1.25,
      fontSize: table.fontSize,
      color: table.color,
      font: "",
      autoWidth: false,
      bold: table.header && row === 0,
      italic: false,
      underline: false,
      strike: false,
      align: "start",
    };
    this.startTyping(index, draft, false, { tableId: table.id, row, column });
  }

  private startTyping(index: number, draft: TextElement, isNew: boolean, cell: Typing["cell"]): void {
    this.finishTyping();
    const entry = this.pages()[index];
    if (!entry) return;
    const room = this.room(index);
    this.textSnapshot = textToolKey(this.host.tools());
    const edit = new TextEdit(
      this.stage,
      draft,
      () => (cell ? draft.width : growLimit(draft, room)),
      (done) => {
        if (this.typingNow?.edit === edit) this.typingNow = null;
        this.wordsTyped(entry.id, done, isNew, cell);
        this.host.typing(false);
      },
    );
    this.typingNow = { edit, pageId: entry.id, cell };
    edit.place(this.pageView(index));
    this.host.typing(true);
    this.redraw();
  }

  private wordsTyped(pageId: string, done: TextElement, isNew: boolean, cell: Typing["cell"]): void {
    const index = this.pageIndex(pageId);
    const editor = this.pages()[index]?.editor;
    if (!editor) return;
    this.ownEdit = true;
    try {
      if (cell) {
        const table = editor.page.elements.find((e): e is TableElement => e.id === cell.tableId && e.type === "table");
        if (table && tableCell(table, cell.row, cell.column) !== done.text) editor.update([withCell(table, cell.row, cell.column, done.text)]);
        return;
      }
      if (done.text.trim() === "") {
        if (!isNew) editor.remove(new Set([done.id]));
        return;
      }
      const box = textBox({ ...done }, growLimit(done, this.room(index)));
      const finished: TextElement = { ...done, width: done.autoWidth ? box.width : done.width, height: box.height };
      if (isNew) {
        const { z: _z, ...rest } = finished;
        editor.add(rest);
      } else {
        editor.update([finished]);
      }
    } finally {
      this.ownEdit = false;
      this.redraw();
    }
  }

  /** Closes the box of words being typed, keeping what was typed. */
  finishTyping(): void {
    this.typingNow?.edit.close();
  }

  /** Brings a choice made in the tray while typing to the words being typed: only what changed. */
  private restyleText(): void {
    const typing = this.typingNow;
    if (!typing || typing.cell) return;
    const tools = this.host.tools();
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
    typing.edit.restyle(change);
  }

  // ---- The eraser ----------------------------------------------------------------------------

  /**
   * Erases along the eraser's way, step by step, so a fast sweep leaves no
   * gaps. Ink is taken away whole, or only where the eraser passed when it is
   * set to be precise; a highlighter is always cut where it was passed over.
   * Shapes go whole; a picture is cleared where the eraser passes; words,
   * stickers, cards and tables are left for the lasso.
   */
  private eraseAlong(index: number, mode: Extract<Mode, { kind: "erase" }>, points: readonly Point[], first = false): void {
    const editor = this.pages()[index]?.editor;
    if (!editor) return;
    const path = first ? points : [mode.last, ...points];
    const sweeps = sweepsAlong(path, mode.radius);
    if (sweeps.length === 0) return;
    let reach: Box | null = null;
    for (const s of sweeps) {
      const box = { left: Math.min(s.x0, s.x1) - s.radius, top: Math.min(s.y0, s.y1) - s.radius, right: Math.max(s.x0, s.x1) + s.radius, bottom: Math.max(s.y0, s.y1) + s.radius };
      reach = reach ? { left: Math.min(reach.left, box.left), top: Math.min(reach.top, box.top), right: Math.max(reach.right, box.right), bottom: Math.max(reach.bottom, box.bottom) } : box;
    }
    const removed = new Set<string>();
    const changed: PageElement[] = [];
    const room = this.room(index);
    for (const element of editor.page.elements) {
      if (element.type === "text" || element.type === "kept" || element.type === "sticker" || element.type === "web" || element.type === "table") continue;
      const box = elementBounds(element, room);
      if (!box || !reach || !boxesMeet(box, reach)) continue;
      if (element.type === "image") {
        const cleared: ImageElement | null = erasePicture(element, sweeps);
        if (cleared) changed.push(cleared);
        continue;
      }
      if (element.type === "stroke" && (mode.precise || element.brush.kind === "highlighter")) {
        const result = erasePrecisely(element, path, mode.radius);
        if (!result) continue;
        removed.add(element.id);
        for (const piece of result.pieces) changed.push(piece.element);
        continue;
      }
      if (sweeps.some((s) => eraserSweepTouches(element, s))) removed.add(element.id);
    }
    mode.last = points[points.length - 1] ?? mode.last;
    editor.live(removed, changed);
  }

  // ---- Fingers and the wheel ---------------------------------------------------------------

  private startPinch(time: number, keep = false): void {
    const points = [...this.touches.values()];
    const [a, b] = points;
    if (!a) {
      this.pinch = null;
      return;
    }
    const centre = b ? { x: (a.x + b.x) / 2, y: (a.y + b.y) / 2 } : a;
    const before = this.pinch;
    this.pinch = {
      distance: b ? Math.hypot(a.x - b.x, a.y - b.y) : 0,
      x: centre.x,
      y: centre.y,
      start: keep && before ? before.start : time,
      moved: keep && before ? before.moved : false,
      maxTouches: Math.max(points.length, keep && before ? before.maxTouches : 0),
    };
  }

  private continuePinch(): void {
    const pinch = this.pinch;
    if (!pinch) return;
    const [a, b] = [...this.touches.values()];
    if (!a) return;
    const centre = b ? { x: (a.x + b.x) / 2, y: (a.y + b.y) / 2 } : a;
    const rect = this.stage.getBoundingClientRect();
    if (Math.hypot(centre.x - pinch.x, centre.y - pinch.y) > 1) pinch.moved = true;
    this.panBy(centre.x - pinch.x, centre.y - pinch.y);
    if (b && pinch.distance > 0) {
      const distance = Math.hypot(a.x - b.x, a.y - b.y);
      if (Math.abs(distance - pinch.distance) > 1) pinch.moved = true;
      this.zoomAt(distance / pinch.distance, centre.x - rect.left, centre.y - rect.top);
      pinch.distance = distance;
    }
    pinch.x = centre.x;
    pinch.y = centre.y;
  }

  private endPinch(time: number): void {
    const pinch = this.pinch;
    this.pinch = null;
    if (!pinch) return;
    if (!pinch.moved && time - pinch.start < TAP_MILLIS && !this.host.locked()) {
      // Two fingers tapped: undo. Three: redo.
      if (pinch.maxTouches === 2) this.host.undoGesture();
      else if (pinch.maxTouches >= 3) this.host.redoGesture();
    } else if (this.horizontal) {
      this.settleAcross(0);
    }
  }

  private wheelTurn = 0;
  private wheelTimer = 0;

  private wheel(event: WheelEvent): void {
    event.preventDefault();
    if (!this.cameraReady) return;
    const unit = event.deltaMode === 1 ? 16 : event.deltaMode === 2 ? this.height : 1;
    const at = this.viewPoint(event);
    if (event.ctrlKey || event.metaKey) {
      // A trackpad pinch arrives as the wheel with Ctrl held.
      this.zoomAt(Math.exp((-event.deltaY * unit) / 200), at.x, at.y);
      return;
    }
    const dx = (event.shiftKey && event.deltaX === 0 ? event.deltaY : event.deltaX) * unit;
    const dy = (event.shiftKey && event.deltaX === 0 ? 0 : event.deltaY) * unit;
    if (this.horizontal && Math.abs(this.camera.scale - this.fitScale) < 1e-6) {
      // Across, at rest, the wheel turns the pages: one page a deliberate turn of it.
      this.wheelTurn += Math.abs(dx) > Math.abs(dy) ? dx : dy;
      window.clearTimeout(this.wheelTimer);
      this.wheelTimer = window.setTimeout(() => (this.wheelTurn = 0), 220);
      if (Math.abs(this.wheelTurn) > 80 && !this.animation) {
        const next = clamp(this.turnedPage + Math.sign(this.wheelTurn), 0, this.layout.pageCount - 1);
        this.wheelTurn = 0;
        if (next !== this.turnedPage) this.scrollToPage(next);
      }
      return;
    }
    this.panBy(-dx, -dy);
  }
}

function clamp(value: number, low: number, high: number): number {
  return Math.min(Math.max(value, low), high);
}

/** Whether a view point lies inside a (turned) frame. */
function inFrame(frame: SelectionFrame, x: number, y: number): boolean {
  const dx = x - frame.cx;
  const dy = y - frame.cy;
  const cos = Math.cos(frame.angle);
  const sin = Math.sin(frame.angle);
  return Math.abs(dx * cos + dy * sin) <= frame.halfW && Math.abs(-dx * sin + dy * cos) <= frame.halfH;
}

/** How fast the last few samples of a drag were going, in CSS pixels a second. */
function velocityOf(trail: readonly { x: number; y: number; t: number }[]): { x: number; y: number } {
  const first = trail[0];
  const last = trail[trail.length - 1];
  if (!first || !last || last.t - first.t < 8) return { x: 0, y: 0 };
  const dt = (last.t - first.t) / 1000;
  return { x: (last.x - first.x) / dt, y: (last.y - first.y) / dt };
}

function textToolState(tools: ToolState) {
  return { color: colorOf(tools.text), size: sizeOf(tools.text), font: tools.textFont, look: { ...tools.textLook } };
}

function textToolKey(tools: ToolState): string {
  return JSON.stringify(textToolState(tools));
}

function isTyping(event: KeyboardEvent): boolean {
  const target = event.target as HTMLElement | null;
  return !!target && (target.isContentEditable || target.tagName === "INPUT" || target.tagName === "TEXTAREA" || target.tagName === "SELECT");
}

/** Whether a link leads to a page of this notebook, and which. */
export function pageOfLink(link: string): string | null {
  return link.startsWith(PAGE_LINK_PREFIX) ? link.slice(PAGE_LINK_PREFIX.length) : null;
}
