/*
 * Where things stand in the tray, in its own units (one to a point of
 * AFFiNE's 64-point toolbar, drawn 1.125 times larger): Android's
 * `ShapeStand`, `StickerStand` and the slot widths of `ToolTray.kt`.
 */

/** How much larger than AFFiNE's 64-point toolbar the tray and its tools are drawn. */
export const TRAY_SCALE = 1.125;
export const TRAY_HEIGHT = 64;
/** The room round the tray, on the page's own scale. */
export const TRAY_MARGIN = 16;
/** The menu that slides up from behind the tray: its height, and how far in from the tray's ends it stands. */
export const MENU_HEIGHT = 40;
export const MENU_INSET = 20;

/** How far up from the bottom of the page the tray reaches with its menu shut, in CSS pixels. */
export const TRAY_REACH = TRAY_HEIGHT * TRAY_SCALE + TRAY_MARGIN;
/** How far up it reaches with a menu open above it. */
export const TRAY_REACH_WITH_MENU = TRAY_REACH + MENU_HEIGHT;

/**
 * The width of each slot, in tray units. Each is set so the gaps between
 * drawings along the tray stay even: about ten points.
 */
export const SLOT_WIDTH = {
  pen: 36,
  ballpoint: 36,
  highlighter: 36,
  eraser: 49,
  shape: 96,
  text: 48,
  picture: 61,
  web: 58,
  table: 66,
  stickers: 85,
  arrows: 59,
} as const;

/** The three shapes that stand in the tray, by their place in the drawing: square behind, circle, triangle in front. */
export const TRAY_SHAPES = ["rectangle", "ellipse", "triangle"] as const;
export type TrayShape = (typeof TRAY_SHAPES)[number];
export const SHAPE_SQUARE = 0;
export const SHAPE_CIRCLE = 1;
export const SHAPE_TRIANGLE = 2;

/**
 * Where the three shapes stand in their slot, in units measured from the
 * middle of the slot, and how far each rises when it is pointed at or in
 * hand. The drawing and the test for which shape a pen is over share these.
 */
export const ShapeStand = {
  // The tray is 64 tall and these count from its middle: raised, the square's top stays 8 below the tray's edge.
  SQUARE_LEFT: -29,
  SQUARE_TOP: -16,
  SQUARE_SIDE: 40,
  SQUARE_RISE: 8,
  CIRCLE_X: -20,
  CIRCLE_Y: 29,
  CIRCLE_RADIUS: 24,
  CIRCLE_RISE: 16,
  CIRCLE_LEFT: -44,
  TRIANGLE_LEFT: -13,
  TRIANGLE_TOP: -2,
  TRIANGLE_RISE: 18,

  squareTop(lift: number): number {
    return this.SQUARE_TOP - this.SQUARE_RISE * lift;
  },
  circleTop(lift: number): number {
    return this.CIRCLE_Y - this.CIRCLE_RADIUS - this.CIRCLE_RISE * lift;
  },
  triangleTop(lift: number): number {
    return this.TRIANGLE_TOP - this.TRIANGLE_RISE * lift;
  },

  /** Where each shape's frame stands at rest, and how far it rises: for drawing it. */
  frame(shape: number): { left: number; top: number; rise: number } {
    switch (shape) {
      case SHAPE_SQUARE:
        return { left: this.SQUARE_LEFT, top: this.SQUARE_TOP, rise: this.SQUARE_RISE };
      case SHAPE_CIRCLE:
        return { left: this.CIRCLE_LEFT, top: this.circleTop(0), rise: this.CIRCLE_RISE };
      default:
        return { left: this.TRIANGLE_LEFT, top: this.TRIANGLE_TOP, rise: this.TRIANGLE_RISE };
    }
  },

  /** The order the shapes are drawn in, last on top, with `front` drawn over the others. */
  paintOrder(front: number): readonly number[] {
    switch (front) {
      case SHAPE_SQUARE:
        return [SHAPE_CIRCLE, SHAPE_TRIANGLE, SHAPE_SQUARE];
      case SHAPE_CIRCLE:
        return [SHAPE_SQUARE, SHAPE_TRIANGLE, SHAPE_CIRCLE];
      default:
        return [SHAPE_SQUARE, SHAPE_CIRCLE, SHAPE_TRIANGLE];
    }
  },

  /**
   * Which shape lies under a point, the one in front first, or -1 for none.
   *
   * @param lifts how far each shape has risen, 0 to 1, by its index.
   * @param front the shape drawn over the others just now, or -1.
   */
  shapeAt(x: number, y: number, lifts: readonly number[], front: number): number {
    const order = front >= 0 && front <= 2 ? [front, SHAPE_TRIANGLE, SHAPE_CIRCLE, SHAPE_SQUARE] : [SHAPE_TRIANGLE, SHAPE_CIRCLE, SHAPE_SQUARE];
    for (const shape of order) if (this.covers(shape, x, y, lifts[shape] ?? 0)) return shape;
    return -1;
  },

  covers(shape: number, x: number, y: number, lift: number): boolean {
    switch (shape) {
      case SHAPE_SQUARE: {
        const top = this.squareTop(lift);
        return x >= this.SQUARE_LEFT && x <= this.SQUARE_LEFT + this.SQUARE_SIDE && y >= top && y <= top + this.SQUARE_SIDE;
      }
      case SHAPE_CIRCLE: {
        const dx = x - this.CIRCLE_X;
        const dy = y - (this.CIRCLE_Y - this.CIRCLE_RISE * lift);
        return dx * dx + dy * dy <= this.CIRCLE_RADIUS * this.CIRCLE_RADIUS;
      }
      default: {
        // The triangle's point is at the top middle of its box, 62 wide and 50 tall.
        const top = this.triangleTop(lift) + 0.8;
        const down = y - top;
        return down >= 0 && down <= 48.4 && Math.abs(x - (this.TRIANGLE_LEFT + 31)) <= (down / 48.4) * 30.2;
      }
    }
  },
};

/**
 * Where the sticker and the arrow stand, each in a slot of its own, in units
 * measured from the middle of its slot. Like every tool in the tray they
 * stand with their lower ends below its edge, and rise a little when pointed at.
 */
export const StickerStand = {
  /** How far either rises when it is pointed at, or while its card is open. */
  RISE: 8,
  // The sticker is a pig drawn in the middle of a square, looking over an edge of its own
  // that lies 78 parts in 100 down the square. That edge is kept under the tray's.
  face: { side: 80, x: 1, top: -22 },
  arrow: { side: 42, x: -2, top: -4 },
  /** The white sheet round a sticker cut from its backing, and the shadow under it, in tray units. */
  BORDER: 2.5,
  SHADOW_BLUR: 3.5,
  SHADOW_DROP: 1.5,
  SHADOW_COLOR: "rgb(16 24 40 / 0.22)",

  left(which: "face" | "arrow"): number {
    const stand = this[which];
    return stand.x - stand.side / 2;
  },
  top(which: "face" | "arrow", lift: number): number {
    return this[which].top - this.RISE * lift;
  },
};

/** How far a drawing in a slot rises when a pen is only pointed at it. */
export const HOVER_LIFT = 0.55;
