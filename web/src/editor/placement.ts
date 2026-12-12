/*
 * Where the editor's floating things stand, as plain arithmetic so it can be
 * tested without a page: the bars at the top (`EditorScreen.kt`), the
 * selection bar (`BarPlacement.kt`), the cards beside a selection
 * (`besideSelection`), the cards that hang from a button in the bar
 * (`TemplatePanel.kt`'s `BelowAnchor`) and Material's drop-down menus.
 *
 * Every length is in CSS pixels, which are Android's dp.
 */

export interface Size {
  readonly width: number;
  readonly height: number;
}

export interface Rect {
  readonly left: number;
  readonly top: number;
  readonly right: number;
  readonly bottom: number;
}

export interface Spot {
  readonly x: number;
  readonly y: number;
}

/** How far down from the top of the canvas the floating bars reach on a wide screen. Pages start below this. */
export const EDITOR_BAR_REACH = 68;

/** Narrower than this, the bars do not fit on one line: the lasso, undo and redo go on a second. */
export const BARS_ON_ONE_LINE = 560;

/** How far up from the foot of the canvas the tray reaches when its menu is shut (`TrayReach`). */
export const TRAY_REACH = 64 * 1.125 + 16;

/** How far up it reaches with a menu open above it (`TrayReachWithMenu`). */
export const TRAY_REACH_WITH_MENU = TRAY_REACH + 40;

/** At this width and over there is room for the zoom note beside the tray. */
export const ZOOM_NOTE_BESIDE_TRAY = 960;

/** Whether the bars at the top keep to one line on a screen this wide. */
export function barsOnOneLine(width: number): boolean {
  return width >= BARS_ON_ONE_LINE;
}

/** How far down the floating bars reach on a screen this wide: one line of them, or two. */
export function editorBarReach(width: number): number {
  return barsOnOneLine(width) ? EDITOR_BAR_REACH : EDITOR_BAR_REACH + 56;
}

/** "2 of 5": where the page in view stands among the pages, counted from one. */
export function pageIndicator(pageIndex: number, pageCount: number): string {
  return `${pageIndex + 1} of ${pageCount}`;
}

/** "1 page", "5 pages". */
export function pageCountText(count: number): string {
  return count === 1 ? "1 page" : `${count} pages`;
}

/** How far up from the foot of the canvas the zoom note stands: beside the tray, or above it and its menu. */
export function zoomNoteLift(canvasWidth: number, locked: boolean): number {
  return locked || canvasWidth >= ZOOM_NOTE_BESIDE_TRAY ? 4 : TRAY_REACH_WITH_MENU;
}

function clamp(value: number, low: number, high: number): number {
  return Math.min(Math.max(value, low), high);
}

function overlap(a: Rect, b: Rect): number {
  const width = Math.min(a.right, b.right) - Math.max(a.left, b.left);
  const height = Math.min(a.bottom, b.bottom) - Math.max(a.top, b.top);
  return width <= 0 || height <= 0 ? 0 : width * height;
}

/**
 * Where the selection bar stands: beside the selection, never over the bars
 * at the top or the tray at the foot, and over as little of the selection as
 * can be. The spots are tried in order (above it, below it, to its right, to
 * its left, then along the top and the foot of the room there is); the first
 * that covers none of it wins, or, when every spot covers some, the one that
 * covers least. When even that covers most of the bar's own room, the
 * selection fills the screen and the bar stands at the top, where it is
 * looked for.
 *
 * @param selection the selection's box on the canvas.
 * @param topLimit the highest the bar may stand: below the bars at the top.
 * @param bottomLimit the lowest the bar's foot may reach: above the tray.
 */
export function selectionBarSpot(
  selection: Rect,
  bar: Size,
  canvas: Size,
  topLimit: number,
  bottomLimit: number,
  margin: number,
): Spot {
  const width = selection.right - selection.left;
  const height = selection.bottom - selection.top;
  // Android divides whole pixels; the halves are floored the same way.
  const centredX = selection.left + Math.trunc((width - bar.width) / 2);
  const rightX = selection.right + margin;
  const leftX = selection.left - margin - bar.width;
  const aboveY = selection.top - bar.height - margin;
  const belowY = selection.bottom + margin;
  const middleY = selection.top + Math.trunc((height - bar.height) / 2);
  const footY = bottomLimit - bar.height;
  const spots: [number, number][] = [
    [centredX, aboveY],
    [centredX, belowY],
    [rightX, middleY],
    [leftX, middleY],
    [rightX, topLimit],
    [leftX, topLimit],
    [rightX, footY],
    [leftX, footY],
    [centredX, topLimit],
    [centredX, footY],
  ];
  const maxX = Math.max(canvas.width - bar.width - margin, margin);
  const maxY = Math.max(footY, topLimit);
  let best: Spot = { x: clamp(centredX, margin, maxX), y: topLimit };
  let least = Infinity;
  for (const [x, y] of spots) {
    const spot = { x: clamp(x, margin, maxX), y: clamp(y, topLimit, maxY) };
    const covered = overlap(selection, { left: spot.x, top: spot.y, right: spot.x + bar.width, bottom: spot.y + bar.height });
    if (covered < least) {
      least = covered;
      best = spot;
      if (covered === 0) break;
    }
  }
  const room = bar.width * bar.height;
  return least * 2 > room ? { x: clamp(centredX, margin, maxX), y: topLimit } : best;
}

/**
 * Where a card about a selection goes in a window: beside the selection,
 * never over it, so what is being changed stays in view. To its right when
 * the card fits there, else to its left; when neither side has the room, on
 * the roomier side against the window's edge. Level with the selection's top,
 * moved up or down as far as needed to stay in the window.
 */
export function besideSelection(window: Size, selection: Rect, card: Size, margin: number, gap: number): Spot {
  const roomRight = window.width - margin - selection.right;
  const roomLeft = selection.left - margin;
  let x: number;
  if (roomRight >= card.width + gap) x = selection.right + gap;
  else if (roomLeft >= card.width + gap) x = selection.left - gap - card.width;
  else if (roomRight >= roomLeft) x = window.width - margin - card.width;
  else x = margin;
  const y = clamp(selection.top, margin, Math.max(window.height - margin - card.height, margin));
  return { x: Math.max(x, 0), y };
}

/**
 * Hangs a card under the button that opened it, centred on the button as far
 * as the window allows, keeping `edge` clear of the window's sides
 * (`BelowAnchor`, whose room for the shadow is twice the edge).
 */
export function hangBelow(anchor: Rect, card: Size, window: Size, gap: number, edge: number): Spot {
  const middle = anchor.left + (anchor.right - anchor.left) / 2;
  const left = clamp(middle - card.width / 2, edge, Math.max(edge, window.width - card.width - edge));
  return { x: left, y: anchor.bottom + gap };
}

/** Material's margin between a drop-down menu and the top or foot of the window. */
export const MENU_VERTICAL_MARGIN = 48;

/**
 * Where Material 3 puts a drop-down menu: under its anchor, its start edge on
 * the anchor's, or its end edge on the anchor's when it would run off the
 * window; above the anchor when there is no room below. Pushed against the
 * window's edge when neither fits.
 */
export function menuSpot(anchor: Rect, menu: Size, window: Size, offsetY = 6, margin = MENU_VERTICAL_MARGIN): Spot {
  const startToStart = anchor.left;
  const endToEnd = anchor.right - menu.width;
  const toWindowEdge = (anchor.left + anchor.right) / 2 < window.width / 2 ? 0 : window.width - menu.width;
  const xs = [startToStart, endToEnd, toWindowEdge];
  const x = xs.find((candidate) => candidate >= 0 && candidate + menu.width <= window.width) ?? endToEnd;
  const below = Math.max(anchor.bottom + offsetY, margin);
  const above = anchor.top - offsetY - menu.height;
  const centred = anchor.top - menu.height / 2;
  const foot = window.height - menu.height - margin;
  const ys = [below, above, centred, foot];
  const y = ys.find((candidate) => candidate >= margin && candidate + menu.height <= window.height - margin) ?? above;
  return { x, y: Math.max(y, 0) };
}

/** The tallest a menu may be in a window this tall. */
export function menuMaxHeight(windowHeight: number, margin = MENU_VERTICAL_MARGIN): number {
  return Math.max(windowHeight - margin * 2, 96);
}
