/*
 * What is drawn round a selection, in view pixels (Android's
 * `ink/SelectionChrome.kt` and `SelectionFrame.kt`): a dashed box turned
 * with what it holds, a sizing handle on its bottom right corner, and a
 * turning knob on a short stalk above the middle of its top edge. While it
 * turns, the angle stands above the knob in a small rounded label. A lone
 * line shows round handles at its ends and its middle instead of the box's.
 *
 * The surface calls `drawSelectionChrome` with the frame's four corners in
 * the context's own units (CSS pixels, its transform set for the screen's
 * pixel ratio), and asks `onKnob`, `onHandle` and `onSide` where a pointer is.
 */

export interface Point {
  readonly x: number;
  readonly y: number;
}

/** The box round a selection: its centre, half its width and height, and its turn in radians. */
export interface SelectionFrame {
  readonly cx: number;
  readonly cy: number;
  readonly halfW: number;
  readonly halfH: number;
  readonly angle: number;
}

/** The resize handle's side, in pixels. */
export const HANDLE_SIZE = 12;
/** The side handles of a box of words: this wide and this tall. */
export const SIDE_WIDTH = 8;
export const SIDE_LENGTH = 22;
/** How near a handle a touch must come to take it. */
export const HANDLE_REACH = 22;
/** A line's end and middle handles. */
export const POINT_RADIUS = 8;
/** The turning knob's radius, and how far above the box's top edge its centre stands. */
export const KNOB_RADIUS = 13;
export const KNOB_OFFSET = 30;
/** How far past the frame the reach goes. */
export const REACH_ROOM = 10;

const ARROW_SHARE = 0.45;
const ARROW_START = -30;
const ARROW_SWEEP = 250;
const HEAD_LENGTH = 0.62;
const HEAD_WING = 0.5;
const KNOB_ON_LIGHT = "#ffffff";
const KNOB_ON_DARK = "#26302c";

/** The chrome's colour on light paper, and on dark. */
export const CHROME_ON_LIGHT = "#1b1c20";
export const CHROME_ON_DARK = "#f4f4f6";

/** The frame whose corners are these, in drawing order: top left, top right, bottom right, bottom left. */
export function frameOf(corners: readonly [Point, Point, Point, Point]): SelectionFrame {
  const [topLeft, topRight, , bottomLeft] = corners;
  const cx = (corners[0].x + corners[1].x + corners[2].x + corners[3].x) / 4;
  const cy = (corners[0].y + corners[1].y + corners[2].y + corners[3].y) / 4;
  return {
    cx,
    cy,
    halfW: Math.hypot(topRight.x - topLeft.x, topRight.y - topLeft.y) / 2,
    halfH: Math.hypot(bottomLeft.x - topLeft.x, bottomLeft.y - topLeft.y) / 2,
    angle: Math.atan2(topRight.y - topLeft.y, topRight.x - topLeft.x),
  };
}

/** The upright frame round a box. */
export function frameAround(left: number, top: number, right: number, bottom: number): SelectionFrame {
  return { cx: (left + right) / 2, cy: (top + bottom) / 2, halfW: (right - left) / 2, halfH: (bottom - top) / 2, angle: 0 };
}

/** Where the point (`lx`, `ly`) along the frame's own axes from its centre stands. */
export function pointOf(frame: SelectionFrame, lx: number, ly: number): Point {
  const cos = Math.cos(frame.angle);
  const sin = Math.sin(frame.angle);
  return { x: frame.cx + lx * cos - ly * sin, y: frame.cy + lx * sin + ly * cos };
}

/** A box's corners, in drawing order, as signs along its two axes. */
const CORNERS: readonly [number, number][] = [
  [-1, -1],
  [1, -1],
  [1, 1],
  [-1, 1],
];

/** The turn in whole degrees, from -179 to 180. */
export function frameDegrees(angle: number): number {
  let degrees = Math.round((angle * 180) / Math.PI) % 360;
  if (degrees > 180) degrees -= 360;
  if (degrees <= -180) degrees += 360;
  return degrees === 0 ? 0 : degrees;
}

/** Where the turning knob stands: above the middle of the box's top edge, turned with the box. */
export function knobOf(frame: SelectionFrame): Point {
  return pointOf(frame, 0, -frame.halfH - KNOB_OFFSET);
}

/** Whether (`x`, `y`) is on the turning knob. */
export function onKnob(frame: SelectionFrame, x: number, y: number): boolean {
  const knob = knobOf(frame);
  return Math.hypot(x - knob.x, y - knob.y) <= HANDLE_REACH;
}

/** Whether (`x`, `y`) is on the resize handle, at the box's bottom right corner. */
export function onHandle(frame: SelectionFrame, x: number, y: number): boolean {
  const corner = pointOf(frame, frame.halfW, frame.halfH);
  return Math.abs(x - corner.x) <= HANDLE_REACH && Math.abs(y - corner.y) <= HANDLE_REACH;
}

/** Which side handle of a box of words (`x`, `y`) is on: -1 the left, 1 the right, 0 neither. */
export function onSide(frame: SelectionFrame, x: number, y: number): -1 | 0 | 1 {
  for (const side of [1, -1] as const) {
    const handle = pointOf(frame, side * frame.halfW, 0);
    if (Math.hypot(x - handle.x, y - handle.y) <= HANDLE_REACH) return side;
  }
  return 0;
}

/**
 * The upright box that holds the frame, its handles and its knob, with a
 * little room round them: what the editor's selection bar keeps clear of.
 */
export function chromeReach(frame: SelectionFrame): { left: number; top: number; right: number; bottom: number } {
  let left = Infinity;
  let top = Infinity;
  let right = -Infinity;
  let bottom = -Infinity;
  for (const [sx, sy] of CORNERS) {
    const p = pointOf(frame, sx * frame.halfW, sy * frame.halfH);
    left = Math.min(left, p.x);
    top = Math.min(top, p.y);
    right = Math.max(right, p.x);
    bottom = Math.max(bottom, p.y);
  }
  const knob = knobOf(frame);
  // The knob's own ring is drawn a little outside its radius.
  const radius = KNOB_RADIUS + 2;
  return {
    left: Math.min(left - REACH_ROOM, knob.x - radius),
    top: Math.min(top - REACH_ROOM, knob.y - radius),
    right: Math.max(right + REACH_ROOM, knob.x + radius),
    bottom: Math.max(bottom + REACH_ROOM, knob.y + radius),
  };
}

export interface ChromeOptions {
  /** The frame's corners, top left, top right, bottom right, bottom left, in the context's units. */
  readonly corners: readonly [Point, Point, Point, Point];
  /** The page under it is dark: the chrome is drawn light, its knob on a dark fill. */
  readonly darkPaper?: boolean;
  /** The chrome's colour; by default ink on light paper, near white on dark. */
  readonly color?: string;
  /** It is being turned: the angle shows above the knob. */
  readonly turning?: boolean;
  /** Draws the resize handle. A lone line is sized by its ends instead. */
  readonly resizable?: boolean;
  /** Draws a handle in the middle of the left and right sides, to set a box of words' width by. */
  readonly sides?: boolean;
  /** A lone line's end and middle handles, drawn instead of nothing extra. */
  readonly points?: readonly Point[];
}

/** Draws the chrome round a selection (`SelectionChrome.draw`, then `drawPoints` when a line's handles are given). */
export function drawSelectionChrome(ctx: CanvasRenderingContext2D, options: ChromeOptions): void {
  const frame = frameOf(options.corners);
  const dark = options.darkPaper ?? false;
  const color = options.color ?? (dark ? CHROME_ON_DARK : CHROME_ON_LIGHT);
  const knobFill = dark ? KNOB_ON_DARK : KNOB_ON_LIGHT;
  ctx.save();
  ctx.lineJoin = "miter";
  ctx.lineCap = "butt";

  // The dashed box.
  ctx.strokeStyle = color;
  ctx.lineWidth = 1.5;
  ctx.setLineDash([7, 5]);
  ctx.lineDashOffset = 0;
  ctx.beginPath();
  CORNERS.forEach(([sx, sy], i) => {
    const p = pointOf(frame, sx * frame.halfW, sy * frame.halfH);
    if (i === 0) ctx.moveTo(p.x, p.y);
    else ctx.lineTo(p.x, p.y);
  });
  ctx.closePath();
  ctx.stroke();
  ctx.setLineDash([]);

  // The resize handle, square to the box.
  if (options.resizable ?? true) {
    const corner = pointOf(frame, frame.halfW, frame.halfH);
    const half = HANDLE_SIZE / 2;
    ctx.save();
    ctx.translate(corner.x, corner.y);
    ctx.rotate(frame.angle);
    ctx.fillStyle = color;
    ctx.fillRect(-half, -half, HANDLE_SIZE, HANDLE_SIZE);
    ctx.restore();
  }

  // The side handles: short upright bars with round ends, set on the middle of each side.
  if (options.sides) {
    for (const side of [-1, 1]) {
      const p = pointOf(frame, side * frame.halfW, 0);
      ctx.save();
      ctx.translate(p.x, p.y);
      ctx.rotate(frame.angle);
      ctx.beginPath();
      ctx.roundRect(-SIDE_WIDTH / 2, -SIDE_LENGTH / 2, SIDE_WIDTH, SIDE_LENGTH, SIDE_WIDTH / 2);
      ctx.fillStyle = knobFill;
      ctx.fill();
      ctx.lineWidth = 1.5;
      ctx.strokeStyle = color;
      ctx.stroke();
      ctx.restore();
    }
  }

  drawKnob(ctx, frame, color, knobFill);
  if (options.turning) drawAngle(ctx, frame, color, knobFill);

  if (options.points) {
    ctx.lineWidth = 1.5;
    ctx.strokeStyle = color;
    ctx.fillStyle = knobFill;
    for (const point of options.points) {
      ctx.beginPath();
      ctx.arc(point.x, point.y, POINT_RADIUS, 0, Math.PI * 2);
      ctx.fill();
      ctx.stroke();
    }
  }
  ctx.restore();
}

function drawKnob(ctx: CanvasRenderingContext2D, frame: SelectionFrame, color: string, fill: string): void {
  const knob = knobOf(frame);
  const edge = pointOf(frame, 0, -frame.halfH);
  const stalk = Math.max(Math.hypot(knob.x - edge.x, knob.y - edge.y), 1);
  ctx.strokeStyle = color;
  ctx.lineWidth = 1.5;
  ctx.lineCap = "round";
  ctx.beginPath();
  ctx.moveTo(edge.x, edge.y);
  ctx.lineTo(knob.x - ((knob.x - edge.x) / stalk) * KNOB_RADIUS, knob.y - ((knob.y - edge.y) / stalk) * KNOB_RADIUS);
  ctx.stroke();
  ctx.beginPath();
  ctx.arc(knob.x, knob.y, KNOB_RADIUS, 0, Math.PI * 2);
  ctx.fillStyle = fill;
  ctx.fill();
  ctx.stroke();

  // Inside, an arrow going clockwise most of the way round: turn me. It is drawn about
  // the knob's centre and turned with the box, so it reads the same at any angle.
  ctx.save();
  ctx.translate(knob.x, knob.y);
  ctx.rotate(frame.angle);
  const round = KNOB_RADIUS * ARROW_SHARE;
  const start = (ARROW_START * Math.PI) / 180;
  const end = ((ARROW_START + ARROW_SWEEP) * Math.PI) / 180;
  ctx.beginPath();
  ctx.arc(0, 0, round, start, end);
  ctx.stroke();
  const endX = round * Math.cos(end);
  const endY = round * Math.sin(end);
  // Going clockwise, the arc leaves its end along (tx, ty); (nx, ny) points out from the centre.
  const tx = -Math.sin(end);
  const ty = Math.cos(end);
  const nx = Math.cos(end);
  const ny = Math.sin(end);
  const length = round * HEAD_LENGTH;
  const wing = round * HEAD_WING;
  ctx.beginPath();
  ctx.moveTo(endX + tx * length, endY + ty * length);
  ctx.lineTo(endX - tx * length * 0.25 + nx * wing, endY - ty * length * 0.25 + ny * wing);
  ctx.lineTo(endX - tx * length * 0.25 - nx * wing, endY - ty * length * 0.25 - ny * wing);
  ctx.closePath();
  ctx.fillStyle = color;
  ctx.fill();
  ctx.restore();
  ctx.lineCap = "butt";
}

/** How far the selection has turned, in degrees, in a small label above the knob. */
function drawAngle(ctx: CanvasRenderingContext2D, frame: SelectionFrame, color: string, fill: string): void {
  const label = `${frameDegrees(frame.angle)}°`;
  const knob = knobOf(frame);
  ctx.font = "bold 13px system-ui, -apple-system, 'Segoe UI', Roboto, sans-serif";
  ctx.textAlign = "center";
  const width = ctx.measureText(label).width + 18;
  const height = 24;
  const centreY = knob.y - KNOB_RADIUS - 10 - height / 2;
  ctx.beginPath();
  ctx.roundRect(knob.x - width / 2, centreY - height / 2, width, height, height / 2);
  ctx.fillStyle = fill;
  ctx.fill();
  ctx.lineWidth = 1;
  ctx.strokeStyle = color;
  ctx.stroke();
  ctx.fillStyle = color;
  // Centred on the label by the font's ascent and descent, as Android centres it.
  ctx.textBaseline = "alphabetic";
  const metrics = ctx.measureText(label);
  const shift = (metrics.fontBoundingBoxAscent - metrics.fontBoundingBoxDescent) / 2;
  ctx.fillText(label, knob.x, centreY + shift);
}
