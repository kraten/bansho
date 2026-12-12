/*
 * Where each page of a notebook sits, and the view onto them: Android's
 * `PageLayout` and `Camera` (`core/model/.../layout`), number for number. All
 * document values are page points; the view is in CSS pixels.
 */

export interface Bounds {
  readonly left: number;
  readonly top: number;
  readonly right: number;
  readonly bottom: number;
}

export interface Size {
  readonly width: number;
  readonly height: number;
}

/** The gap between two pages, in page points. */
export const PAGE_GAP = 14;

/**
 * Down the page (the default), pages are stacked top to bottom with a gap
 * between them and centred on x = 0, so pages of different widths line up
 * down the middle. Across, pages stand side by side from x = 0 with a gap
 * between them, each centred on the height of the tallest, so a swipe turns
 * from one to the next like the leaves of a book.
 */
export class PageLayout {
  private readonly widths: number[];
  private readonly heights: number[];
  /** Where each page starts along the way pages follow each other: its top down the page, its left across. */
  private readonly starts: number[];
  readonly maxWidth: number;
  readonly maxHeight: number;
  readonly totalWidth: number;
  readonly totalHeight: number;

  constructor(
    sizes: readonly Size[],
    readonly horizontal = false,
    readonly gap = PAGE_GAP,
  ) {
    this.widths = sizes.map((s) => s.width);
    this.heights = sizes.map((s) => s.height);
    this.starts = [];
    let along = 0;
    let widest = 0;
    let tallest = 0;
    sizes.forEach((size, i) => {
      this.starts.push(along);
      along += horizontal ? size.width : size.height;
      if (i < sizes.length - 1) along += gap;
      widest = Math.max(widest, size.width);
      tallest = Math.max(tallest, size.height);
    });
    this.maxWidth = widest;
    this.maxHeight = tallest;
    this.totalHeight = horizontal ? tallest : along;
    this.totalWidth = horizontal ? along : widest;
  }

  get pageCount(): number {
    return this.widths.length;
  }

  /** The box that holds every page. */
  get bounds(): Bounds {
    if (this.pageCount === 0) return { left: 0, top: 0, right: 0, bottom: 0 };
    return this.horizontal
      ? { left: 0, top: 0, right: this.totalWidth, bottom: this.maxHeight }
      : { left: -this.maxWidth / 2, top: 0, right: this.maxWidth / 2, bottom: this.totalHeight };
  }

  top(index: number): number {
    return this.horizontal ? (this.maxHeight - this.heights[index]!) / 2 : this.starts[index]!;
  }

  left(index: number): number {
    return this.horizontal ? this.starts[index]! : -this.widths[index]! / 2;
  }

  width(index: number): number {
    return this.widths[index]!;
  }

  height(index: number): number {
    return this.heights[index]!;
  }

  pageBounds(index: number): Bounds {
    const left = this.left(index);
    const top = this.top(index);
    return { left, top, right: left + this.widths[index]!, bottom: top + this.heights[index]! };
  }

  /** The page under a document point, or -1 in a gap, beside a narrower page, or outside the document. */
  pageAt(x: number, y: number): number {
    const index = this.nearestPageAt(x, y);
    if (index < 0) return -1;
    const b = this.pageBounds(index);
    return x >= b.left && x <= b.right && y >= b.top && y <= b.bottom ? index : -1;
  }

  /** The page nearest to a document point, along the way pages follow each other, or -1 when empty. */
  nearestPageAt(x: number, y: number): number {
    return this.nearestPage(this.horizontal ? x : y);
  }

  /** The page whose span along the way pages follow each other is closest to `along`. */
  nearestPage(along: number): number {
    const count = this.pageCount;
    if (count === 0) return -1;
    let lo = 0;
    let hi = count - 1;
    while (lo < hi) {
      const mid = (lo + hi + 1) >>> 1;
      if (this.starts[mid]! <= along) lo = mid;
      else hi = mid - 1;
    }
    if (lo < count - 1) {
      const end = this.starts[lo]! + this.length(lo);
      if (along > end && this.starts[lo + 1]! - along < along - end) return lo + 1;
    }
    return lo;
  }

  /** The pages that overlap a span along the way pages follow each other, first and last, or null. */
  visiblePages(from: number, to: number): { first: number; last: number } | null {
    const total = this.horizontal ? this.totalWidth : this.totalHeight;
    const count = this.pageCount;
    if (count === 0 || to < 0 || from > total) return null;
    let first = this.nearestPage(from);
    if (this.starts[first]! + this.length(first) < from && first < count - 1) first++;
    let last = first;
    while (last < count - 1 && this.starts[last + 1]! <= to) last++;
    if (this.starts[first]! > to) return null;
    return { first, last };
  }

  private length(index: number): number {
    return this.horizontal ? this.widths[index]! : this.heights[index]!;
  }
}

/** The view onto the document: `view = document × scale + offset`. */
export class Camera {
  constructor(
    readonly scale: number,
    readonly offsetX: number,
    readonly offsetY: number,
  ) {}

  toViewX(x: number): number {
    return x * this.scale + this.offsetX;
  }

  toViewY(y: number): number {
    return y * this.scale + this.offsetY;
  }

  toDocX(x: number): number {
    return (x - this.offsetX) / this.scale;
  }

  toDocY(y: number): number {
    return (y - this.offsetY) / this.scale;
  }

  with(change: { scale?: number; offsetX?: number; offsetY?: number }): Camera {
    return new Camera(change.scale ?? this.scale, change.offsetX ?? this.offsetX, change.offsetY ?? this.offsetY);
  }

  panned(dx: number, dy: number): Camera {
    return new Camera(this.scale, this.offsetX + dx, this.offsetY + dy);
  }

  /** The zoom changed to `scale`, the document point under (`focusX`, `focusY`) staying where it is. */
  zoomedTo(scale: number, focusX: number, focusY: number): Camera {
    const x = this.toDocX(focusX);
    const y = this.toDocY(focusY);
    return new Camera(scale, focusX - x * scale, focusY - y * scale);
  }

  /**
   * Keeps the document on screen. On an axis where it is smaller than the
   * view it is centred (across) or pinned to the top inset (down); where it
   * is larger, panning stops when an edge reaches the matching edge of the
   * view, less the insets.
   */
  clamped(content: Bounds, viewWidth: number, viewHeight: number, insetTop = 0, insetBottom = 0, insetSide = 0): Camera {
    const width = content.right - content.left;
    const height = content.bottom - content.top;
    if (width <= 0 || height <= 0) return this;
    const contentWidth = width * this.scale;
    const contentHeight = height * this.scale;
    const availableWidth = viewWidth - insetSide * 2;
    const availableHeight = viewHeight - insetTop - insetBottom;
    const x =
      contentWidth <= availableWidth
        ? viewWidth / 2 - ((content.left + content.right) / 2) * this.scale
        : clamp(this.offsetX, viewWidth - insetSide - content.right * this.scale, insetSide - content.left * this.scale);
    const y =
      contentHeight <= availableHeight
        ? insetTop - content.top * this.scale
        : clamp(this.offsetY, viewHeight - insetBottom - content.bottom * this.scale, insetTop - content.top * this.scale);
    return new Camera(this.scale, x, y);
  }

  /** The zoom at which `contentWidth` exactly fills the view between the side insets. */
  static fitWidthScale(contentWidth: number, viewWidth: number, insetSide = 0): number {
    const available = viewWidth - insetSide * 2;
    if (contentWidth <= 0 || available <= 0) return 1;
    return available / contentWidth;
  }
}

function clamp(value: number, low: number, high: number): number {
  return Math.min(Math.max(value, low), high);
}
