/*
 * What the selection bar and the handles do to what is selected, as plain
 * functions of elements: Android's `StyleEdits` (restyle, retype), `Layers`
 * (arrange), `LineEdits` (a line's handles), the table's rows and columns,
 * recolouring and links, and the selection's frame (`SelectionFrame`).
 */

import { textBox } from "../ink/text";
import { fittedTable, tableWidth } from "../ink/tables";
import { isTintable } from "../stickers/shelf";
import { route } from "../model/sketcher";
import {
  TABLE_DEFAULT_COLUMN,
  TABLE_MAX_COLUMNS,
  TABLE_MAX_ROWS,
  TEXT_MAX_FONT_SIZE,
  TEXT_MIN_FONT_SIZE,
  tableMinRowHeight,
  type Affine,
  type PageElement,
  type ShapeElement,
  type TableElement,
  type TextElement,
} from "../model/pageFile";
import { saneStyle, type LineType, type VectorShape, type VectorStyle } from "../model/vector";
import type { Arrange, SelectionLook, StyleEdit, WordsEdit } from "../editor/model";
import type { TableEdit } from "../editor/selectionCards";
import type { SelectionFrame } from "../editor/selectionChrome";
import type { Box } from "../ink/draw";

// ---- The selection's frame ----------------------------------------------------------------

/** The frame round a box, upright. */
export function frameAround(box: Box): SelectionFrame {
  return {
    cx: (box.left + box.right) / 2,
    cy: (box.top + box.bottom) / 2,
    halfW: (box.right - box.left) / 2,
    halfH: (box.bottom - box.top) / 2,
    angle: 0,
  };
}

/** The frame that hugs a box of its own placed by `transform`, turned with it. */
export function frameHugging(left: number, top: number, right: number, bottom: number, [a, b, c, d, e, f]: Affine): SelectionFrame {
  const mx = (left + right) / 2;
  const my = (top + bottom) / 2;
  return {
    cx: a * mx + c * my + e,
    cy: b * mx + d * my + f,
    halfW: ((right - left) / 2) * Math.hypot(a, b),
    halfH: ((bottom - top) / 2) * Math.hypot(c, d),
    angle: Math.atan2(b, a),
  };
}

/** The frame carried by `delta`: a move, a turn about a point, or an even enlargement. */
export function frameAfter(frame: SelectionFrame, [a, b, c, d, e, f]: Affine): SelectionFrame {
  const cos = Math.cos(frame.angle);
  const sin = Math.sin(frame.angle);
  const ax = a * cos + c * sin;
  const ay = b * cos + d * sin;
  const bx = -a * sin + c * cos;
  const by = -b * sin + d * cos;
  return {
    cx: a * frame.cx + c * frame.cy + e,
    cy: b * frame.cx + d * frame.cy + f,
    halfW: frame.halfW * Math.hypot(ax, ay),
    halfH: frame.halfH * Math.hypot(bx, by),
    angle: Math.atan2(ay, ax),
  };
}

/** A turn settles on every eighth of a circle, upright and square among them, when it comes within 4 degrees. */
export const TURN_SNAP = 0.07;
const TURN_STEP = Math.PI / 4;

export function snappedAngle(angle: number): number {
  const nearest = Math.round(angle / TURN_STEP) * TURN_STEP;
  return Math.abs(angle - nearest) <= TURN_SNAP ? nearest : angle;
}

// ---- Recolouring and links ------------------------------------------------------------------

/** The element in another colour; a picture, a web card and a sticker that is a picture keep theirs. */
export function recoloured(element: PageElement, argb: number): PageElement {
  const color = argb >>> 0;
  switch (element.type) {
    case "stroke":
      return element.brush.colorArgb === color ? element : { ...element, brush: { ...element.brush, colorArgb: color } };
    case "shape":
      return element.shape.style.strokeColor === color ? element : { ...element, shape: { ...element.shape, style: { ...element.shape.style, strokeColor: color } } };
    case "text":
      return element.color === color ? element : { ...element, color };
    case "table":
      return element.color === color ? element : { ...element, color };
    case "sticker":
      return isTintable(element.sticker) && element.tint !== color ? { ...element, tint: color } : element;
    default:
      return element;
  }
}

/** Whether a colour can change anything among these: ink, words, shapes, tables, an arrow sticker. */
export function canRecolour(elements: readonly PageElement[]): boolean {
  return elements.some((e) => e.type === "stroke" || e.type === "text" || e.type === "shape" || (e.type === "sticker" && isTintable(e.sticker)));
}

/** The element leading to `link`, or to nowhere for null. A kept element's record is left as it came. */
export function linked(element: PageElement, link: string | null): PageElement {
  if (element.type === "kept") return element;
  const extra = { ...(element.extra ?? {}) };
  if (link === null) delete extra.link;
  else extra.link = link;
  const { extra: _old, ...rest } = element;
  return (Object.keys(extra).length > 0 ? { ...rest, extra } : rest) as PageElement;
}

// ---- Boxes of words ---------------------------------------------------------------------

/** A box of words with one change made, its box fitted to its words again (`TextElement.edited`). */
export function editedWords(element: TextElement, edit: WordsEdit, growLimit: number): TextElement {
  let next: TextElement;
  switch (edit.kind) {
    case "font":
      next = { ...element, font: edit.id };
      break;
    case "size":
      next = { ...element, fontSize: Math.min(Math.max(edit.points, TEXT_MIN_FONT_SIZE), TEXT_MAX_FONT_SIZE) };
      break;
    case "align":
      next = { ...element, align: edit.align };
      break;
    default:
      next = { ...element, [edit.kind]: edit.on };
  }
  if (next === element) return element;
  const box = textBox(next, growLimit);
  return { ...next, width: next.autoWidth ? box.width : next.width, height: box.height };
}

// ---- Shapes and lines ---------------------------------------------------------------------

/** How far a new curved line bows from straight, as a share of its length. */
const CURVE_BOW = 0.2;

/** The middle point of a gentle bow from (x0, y0) to (x1, y1), to the left of the way it runs. */
export function bowedMiddle(x0: number, y0: number, x1: number, y1: number): [number, number] {
  const dx = x1 - x0;
  const dy = y1 - y0;
  const length = Math.max(Math.hypot(dx, dy), 1e-3);
  const bow = length * CURVE_BOW;
  return [x0 + dx / 2 + (dy / length) * bow, y0 + dy / 2 - (dx / length) * bow];
}

/**
 * The line as another kind between the same two ends: straight and elbowed
 * drop its bends; curved bows gently unless it already runs through a middle.
 */
function retyped(shape: VectorShape, type: LineType): VectorShape {
  const p = shape.points;
  const n = p.length / 2;
  const [x0, y0, x1, y1] = [p[0]!, p[1]!, p[2 * n - 2]!, p[2 * n - 1]!];
  if (type !== "curved") return { ...shape, lineType: type, points: [x0, y0, x1, y1] };
  if (n >= 3) return { ...shape, lineType: type };
  const [mx, my] = bowedMiddle(x0, y0, x1, y1);
  return { ...shape, lineType: type, points: [x0, y0, mx, my, x1, y1] };
}

function withStyle(shape: VectorShape, change: (style: VectorStyle) => VectorStyle): VectorShape {
  return { ...shape, style: saneStyle(change(shape.style)) };
}

/**
 * A shape or a line with one change made (Android's `VectorElement.restyled`).
 * A change that does not apply to it (a background to a line, a head to a
 * shape) leaves it as it is.
 */
export function restyled(element: ShapeElement, edit: StyleEdit): ShapeElement {
  const shape = element.shape;
  const line = shape.kind === "line";
  let next: VectorShape = shape;
  switch (edit.kind) {
    case "stroke":
      next = withStyle(shape, (s) => ({ ...s, strokeColor: edit.argb >>> 0 }));
      break;
    case "background":
      if (!line) next = withStyle(shape, (s) => ({ ...s, fillColor: edit.argb >>> 0 }));
      break;
    case "fill":
      if (!line) next = withStyle(shape, (s) => ({ ...s, fillStyle: edit.fill }));
      break;
    case "width":
      next = withStyle(shape, (s) => ({ ...s, strokeWidth: edit.width }));
      break;
    case "line":
      next = withStyle(shape, (s) => ({ ...s, strokeStyle: edit.style }));
      break;
    case "sloppiness":
      next = withStyle(shape, (s) => ({ ...s, roughness: edit.roughness }));
      break;
    case "edges":
      if (!line && shape.kind !== "ellipse") next = withStyle(shape, (s) => ({ ...s, roundEdges: edit.round }));
      break;
    case "opacity":
      next = withStyle(shape, (s) => ({ ...s, opacity: edit.opacity }));
      break;
    case "startHead":
      if (line) next = { ...shape, startHead: edit.head };
      break;
    case "endHead":
      if (line) next = { ...shape, endHead: edit.head };
      break;
    case "shape":
      if (!line) next = { ...shape, kind: edit.shape };
      break;
    case "type":
      if (line && shape.lineType !== edit.type) next = retyped(shape, edit.type);
      break;
  }
  return next === shape ? element : { ...element, shape: next };
}

/** The look of the shapes and lines among a selection, for the bar and its style card (`SelectionLook.of`). */
export function selectionLook(elements: readonly PageElement[]): SelectionLook | null {
  const shapes = elements.filter((e): e is ShapeElement => e.type === "shape").map((e) => e.shape);
  const first = shapes[0];
  if (!first) return null;
  const lines = shapes.filter((s) => s.kind === "line");
  const boxes = shapes.filter((s) => s.kind !== "line");
  const same = <T>(values: readonly T[]): T | null => (values.length > 0 && values.every((v) => v === values[0]) ? values[0]! : null);
  return {
    style: first.style,
    lines: lines.length > 0,
    boxes: boxes.length > 0,
    roundable: boxes.some((s) => s.kind !== "ellipse"),
    kind: lines.length === 0 ? same(boxes.map((s) => s.kind)) : null,
    lineType: boxes.length === 0 ? same(lines.map((s) => s.lineType)) : null,
    startHead: same(lines.map((s) => s.startHead)),
    endHead: same(lines.map((s) => s.endHead)),
  };
}

/** A line's three handles, start, middle and end, in its own space. */
export function lineHandles(shape: VectorShape): [number, number][] {
  const p = shape.points;
  const n = p.length / 2;
  if (n < 2) return [];
  let middle: [number, number];
  if (shape.lineType === "elbow") {
    const path = route(shape);
    const a = path[Math.floor(path.length / 2) - 1] ?? path[0]!;
    const b = path[Math.floor(path.length / 2)] ?? a;
    middle = [(a[0] + b[0]) / 2, (a[1] + b[1]) / 2];
  } else if (n >= 3) {
    middle = [p[2 * Math.floor(n / 2)]!, p[2 * Math.floor(n / 2) + 1]!];
  } else {
    middle = [(p[0]! + p[2]!) / 2, (p[1]! + p[3]!) / 2];
  }
  return [[p[0]!, p[1]!], middle, [p[2 * n - 2]!, p[2 * n - 1]!]];
}

/**
 * The line with one handle moved to (x, y), in its own space (`LineEdits.moveHandle`):
 * an end goes where it is put; the middle bends a straight line into a curve.
 */
export function movedHandle(shape: VectorShape, handle: 0 | 1 | 2, x: number, y: number): VectorShape {
  const p = [...shape.points];
  const n = p.length / 2;
  if (n < 2) return shape;
  if (handle === 0) {
    p[0] = x;
    p[1] = y;
    return { ...shape, points: p };
  }
  if (handle === 2) {
    p[2 * n - 2] = x;
    p[2 * n - 1] = y;
    return { ...shape, points: p };
  }
  if (n === 2) {
    return { ...shape, points: [p[0]!, p[1]!, x, y, p[2]!, p[3]!], lineType: shape.lineType === "straight" ? "curved" : shape.lineType };
  }
  p[2 * Math.floor(n / 2)] = x;
  p[2 * Math.floor(n / 2) + 1] = y;
  return { ...shape, points: p };
}

// ---- The stack -----------------------------------------------------------------------------

function overlaps(a: Box, b: Box): boolean {
  return a.left <= b.right && b.left <= a.right && a.top <= b.bottom && b.top <= a.bottom;
}

/**
 * New stacking values after the selected move by `action` (Android's
 * `Layers.arrange`): the selection moves as one block, keeping its own order;
 * forward and backward step past the nearest thing that overlaps it. The page
 * is numbered afresh, from 0; only elements whose value changes are returned.
 */
export function arranged(
  elements: readonly PageElement[],
  selected: ReadonlySet<string>,
  action: Arrange,
  bounds: (element: PageElement) => Box | null,
): PageElement[] {
  const ordered = [...elements].sort((a, b) => a.z - b.z);
  const chosen = ordered.filter((e) => selected.has(e.id));
  if (chosen.length === 0 || chosen.length === ordered.length) return [];
  const rest = ordered.filter((e) => !selected.has(e.id));
  let area: Box | null = null;
  for (const element of chosen) {
    const b = bounds(element);
    if (!b) continue;
    area = area ? { left: Math.min(area.left, b.left), top: Math.min(area.top, b.top), right: Math.max(area.right, b.right), bottom: Math.max(area.bottom, b.bottom) } : b;
  }
  const meets = (element: PageElement): boolean => {
    const b = bounds(element);
    return !!b && !!area && overlaps(b, area);
  };
  let at: number;
  if (action === "toFront") at = rest.length;
  else if (action === "toBack") at = 0;
  else if (action === "forward") {
    const top = ordered.map((e) => selected.has(e.id)).lastIndexOf(true);
    const over = ordered.slice(top + 1).find(meets);
    at = over ? rest.indexOf(over) + 1 : rest.length;
  } else {
    const bottom = ordered.findIndex((e) => selected.has(e.id));
    const under = ordered.slice(0, bottom).reverse().find(meets);
    at = under ? rest.indexOf(under) : 0;
  }
  const order = [...rest.slice(0, at), ...chosen, ...rest.slice(at)];
  if (order.every((e, i) => e.id === ordered[i]!.id)) return [];
  const changed: PageElement[] = [];
  order.forEach((element, index) => {
    if (element.z !== index) changed.push({ ...element, z: index } as PageElement);
  });
  return changed;
}

// ---- Tables ----------------------------------------------------------------------------------

/** A table with one change from the selection bar's card, its rows fitted again. */
export function editedTable(table: TableElement, edit: TableEdit): TableElement {
  let next: TableElement = table;
  switch (edit) {
    case "addRow":
      if (table.rows >= TABLE_MAX_ROWS) return table;
      next = {
        ...table,
        rows: table.rows + 1,
        rowHeights: [...table.rowHeights, tableMinRowHeight(table.fontSize)],
        cells: [...table.cells, Array.from({ length: table.columns }, () => "")],
      };
      break;
    case "addColumn":
      if (table.columns >= TABLE_MAX_COLUMNS) return table;
      next = {
        ...table,
        columns: table.columns + 1,
        columnWidths: [...table.columnWidths, table.columnWidths[table.columns - 1] ?? TABLE_DEFAULT_COLUMN],
        cells: table.cells.map((row) => [...row, ""]),
      };
      break;
    case "removeRow":
      if (table.rows <= 1) return table;
      next = { ...table, rows: table.rows - 1, rowHeights: table.rowHeights.slice(0, -1), cells: table.cells.slice(0, -1) };
      break;
    case "removeColumn":
      if (table.columns <= 1) return table;
      next = {
        ...table,
        columns: table.columns - 1,
        columnWidths: table.columnWidths.slice(0, -1),
        cells: table.cells.map((row) => row.slice(0, -1)),
      };
      break;
    case "toggleHeader":
      next = { ...table, header: !table.header };
      break;
  }
  return fittedTable(next);
}

/** A table with one cell's words changed, its rows fitted again. */
export function withCell(table: TableElement, row: number, column: number, text: string): TableElement {
  const cells = table.cells.map((cells, r) => (r === row ? cells.map((cell, c) => (c === column ? text : cell)) : cells));
  return fittedTable({ ...table, cells });
}

export { tableWidth };
