/*
 * Tables of typed words, sized and drawn as Android's `Tables`
 * (`WebItems.kt`) does: each cell's words set as typed words are, 6 points in
 * from every side of the cell, heading words in bold over a light tint of the
 * colour, inner rules at 35% and the frame at 60%. Everything is in the
 * table's own space; the caller applies its transform.
 */

import {
  TABLE_DEFAULT_COLUMN,
  TABLE_MAX_COLUMN,
  TABLE_MIN_COLUMN,
  TABLE_PADDING,
  tableMinRowHeight,
  type Affine,
  type TableElement,
} from "../model/pageFile";
import { layoutWords, LINE_SPACING, onFontLoaded } from "./text";
import { sansFont, sansMetrics } from "./webCards";

export { TABLE_DEFAULT_COLUMN };

/** The table's width: its columns side by side. */
export function tableWidth(table: Pick<TableElement, "columnWidths">): number {
  return table.columnWidths.reduce((sum, w) => sum + w, 0);
}

/** The table's height: its rows one under another. */
export function tableHeight(table: Pick<TableElement, "rowHeights">): number {
  return table.rowHeights.reduce((sum, h) => sum + h, 0);
}

/** The words of one cell. */
export function tableCell(table: TableElement, row: number, column: number): string {
  return table.cells[row]?.[column] ?? "";
}

/** The left edge of a column, in the table's own space. */
export function columnLeft(table: TableElement, column: number): number {
  let left = 0;
  for (let i = 0; i < column; i++) left += table.columnWidths[i] ?? 0;
  return left;
}

/** The top of a row, in the table's own space. */
export function rowTop(table: TableElement, row: number): number {
  let top = 0;
  for (let i = 0; i < row; i++) top += table.rowHeights[i] ?? 0;
  return top;
}

/** The cell at a point in the table's own space, or null outside it, as Android's `TableElement.cellAt`. */
export function cellAt(table: TableElement, x: number, y: number): { row: number; column: number } | null {
  if (x < 0 || y < 0 || x > tableWidth(table) || y > tableHeight(table)) return null;
  let column = 0;
  let left = 0;
  while (column < table.columns - 1 && x > left + table.columnWidths[column]!) {
    left += table.columnWidths[column]!;
    column++;
  }
  let row = 0;
  let top = 0;
  while (row < table.rows - 1 && y > top + table.rowHeights[row]!) {
    top += table.rowHeights[row]!;
    row++;
  }
  return { row, column };
}

/** One cell's words as they are set: their lines, where the first baseline sits, and how far apart the lines stand. */
export interface CellLayout {
  readonly lines: readonly string[];
  readonly ascent: number;
  readonly step: number;
  readonly height: number;
}

/**
 * One cell's words, set to wrap within its column, in the plain sans: bold in
 * a heading row. As Android's `StaticLayout` with its line spacing, lines
 * stand 1.25 of the font's own line height apart, with no extra room below
 * the last.
 */
export function cellLayout(text: string, columnWidth: number, fontSize: number, bold: boolean): CellLayout {
  const metrics = sansMetrics(fontSize, bold);
  const room = Math.max(1, columnWidth - TABLE_PADDING * 2);
  const laid = layoutWords(text, room, metrics.measure, fontSize, metrics.ascent, metrics.descent);
  const lines = laid.lines.map((line) => line.text);
  const lineHeight = metrics.ascent + metrics.descent;
  const step = lineHeight * LINE_SPACING;
  return { lines, ascent: metrics.ascent, step, height: Math.max(0, lines.length - 1) * step + lineHeight };
}

/** The table with every row as tall as its tallest cell needs, never shorter than one line, as Android's `Tables.fitted`. */
export function fittedTable(table: TableElement): TableElement {
  const heights = table.rowHeights.map((_, row) => {
    let tallest = tableMinRowHeight(table.fontSize);
    for (let column = 0; column < table.columns; column++) {
      const words = tableCell(table, row, column);
      if (words === "") continue;
      const laid = cellLayout(words, table.columnWidths[column]!, table.fontSize, table.header && row === 0);
      tallest = Math.max(tallest, laid.height + TABLE_PADDING * 2);
    }
    return tallest;
  });
  return heights.every((h, i) => h === table.rowHeights[i]) ? table : { ...table, rowHeights: heights };
}

/**
 * A table moved, turned or enlarged, as Android's `Tables.resized`: its
 * columns widen, its words stay their size and its rows fit them again;
 * turning and moving stay in the transform.
 */
export function resizedTable(table: TableElement, [a, b, , , e, f]: Affine): TableElement {
  const sx = Math.hypot(a, b);
  const angle = Math.atan2(b, a);
  const cos = tidy(Math.cos(angle) + 0);
  const sin = tidy(Math.sin(angle) + 0);
  const placed: Affine = [cos, sin, -sin + 0, cos, e, f];
  if (Math.abs(sx - 1) < 1e-4) return { ...table, transform: placed };
  const widths = table.columnWidths.map((w) => Math.min(TABLE_MAX_COLUMN, Math.max(TABLE_MIN_COLUMN, w * sx)));
  return fittedTable({ ...table, columnWidths: widths, transform: placed });
}

/** An ARGB colour as CSS, its alpha kept. */
function argbCss(argb: number): string {
  const a = (argb >>> 24) & 0xff;
  return `rgba(${(argb >>> 16) & 0xff}, ${(argb >>> 8) & 0xff}, ${argb & 0xff}, ${Math.round((a / 255) * 1000) / 1000})`;
}

function tidy(value: number): number {
  const round = Math.round(value);
  return Math.abs(value - round) < 1e-9 ? round + 0 : value;
}

let fontStamp = 0;
onFontLoaded(() => {
  fontStamp++;
});
const layouts = new WeakMap<TableElement, { readonly stamp: number; readonly cells: readonly CellLayout[] }>();

/** Each cell's words, laid out once per table and kept until a font arrives. */
function cellLayouts(table: TableElement): readonly CellLayout[] {
  const known = layouts.get(table);
  if (known && known.stamp === fontStamp) return known.cells;
  const cells: CellLayout[] = [];
  for (let row = 0; row < table.rows; row++) {
    for (let column = 0; column < table.columns; column++) {
      cells.push(cellLayout(tableCell(table, row, column), table.columnWidths[column]!, table.fontSize, table.header && row === 0));
    }
  }
  layouts.set(table, { stamp: fontStamp, cells });
  return cells;
}

/** Draws the table in its own space. */
export function drawTable(ctx: CanvasRenderingContext2D, table: TableElement, darkPaper: boolean): void {
  const width = tableWidth(table);
  const height = tableHeight(table);
  const rgb = table.color & 0x00ffffff;
  ctx.save();
  if (table.header) {
    ctx.fillStyle = argbCss((rgb | (darkPaper ? 0x26000000 : 0x14000000)) >>> 0);
    ctx.fillRect(0, 0, width, table.rowHeights[0]!);
  }
  const laid = cellLayouts(table);
  ctx.fillStyle = argbCss(table.color);
  ctx.textBaseline = "alphabetic";
  ctx.textAlign = "left";
  let top = 0;
  for (let row = 0; row < table.rows; row++) {
    ctx.font = sansFont(table.fontSize, table.header && row === 0);
    let left = 0;
    for (let column = 0; column < table.columns; column++) {
      const layout = laid[row * table.columns + column]!;
      layout.lines.forEach((line, i) => {
        if (line !== "") ctx.fillText(line, left + TABLE_PADDING, top + TABLE_PADDING + layout.ascent + i * layout.step);
      });
      left += table.columnWidths[column]!;
    }
    top += table.rowHeights[row]!;
  }
  // Rules: the inside ones light, the frame a little stronger.
  ctx.lineCap = "butt";
  ctx.strokeStyle = argbCss((rgb | 0x59000000) >>> 0);
  ctx.lineWidth = 0.75;
  ctx.beginPath();
  let x = 0;
  for (let column = 0; column < table.columns - 1; column++) {
    x += table.columnWidths[column]!;
    ctx.moveTo(x, 0);
    ctx.lineTo(x, height);
  }
  let y = 0;
  for (let row = 0; row < table.rows - 1; row++) {
    y += table.rowHeights[row]!;
    ctx.moveTo(0, y);
    ctx.lineTo(width, y);
  }
  ctx.stroke();
  ctx.strokeStyle = argbCss((rgb | 0x99000000) >>> 0);
  ctx.lineWidth = 1;
  ctx.beginPath();
  ctx.roundRect(0, 0, width, height, 3);
  ctx.stroke();
  ctx.restore();
}
