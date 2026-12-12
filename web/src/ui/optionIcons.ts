import type { FillStyle, LineHead, LineType, StrokeStyle } from "../model/vector";
import type { ShapeKind } from "../app/tools";

/*
 * The small marks the tray's options are shown by, drawn on Bansho's icon
 * grid: 24 units, a pen line two units thick with round ends. Each shows the
 * thing it makes, at a size the eye can compare with its neighbours.
 */

function mark(body: string): string {
  return `<svg class="icon" viewBox="0 0 24 24" width="24" height="24" aria-hidden="true">${body}</svg>`;
}

function line(d: string, width = 2, extra = ""): string {
  return `<path d="${d}" fill="none" stroke="currentColor" stroke-width="${width}" stroke-linecap="round" stroke-linejoin="round"${extra}/>`;
}

export const SHAPE_MARKS: Record<ShapeKind, string> = {
  rectangle: mark(line("M6.5 5H17.5A1.5 1.5 0 0 1 19 6.5V17.5A1.5 1.5 0 0 1 17.5 19H6.5A1.5 1.5 0 0 1 5 17.5V6.5A1.5 1.5 0 0 1 6.5 5Z")),
  diamond: mark(line("M12 3.8L20.2 12L12 20.2L3.8 12Z")),
  ellipse: mark(line("M4.5 12A7.5 7.5 0 1 0 19.5 12A7.5 7.5 0 1 0 4.5 12Z")),
  triangle: mark(line("M12 4.5L20 19H4Z")),
};

/** A short level stroke at the width it draws: thin, bold, extra bold. */
export function widthMark(index: number): string {
  const width = [1.5, 3, 5.5][index] ?? 2;
  return mark(line("M5 12H19", width));
}

export const STROKE_STYLE_MARKS: Record<StrokeStyle, string> = {
  solid: mark(line("M4.5 12H19.5")),
  dashed: mark(line("M4.5 12H8.5M10.5 12H13.5M15.5 12H19.5")),
  dotted: mark(line("M5 12H5.01M9.67 12H9.68M14.33 12H14.34M19 12H19.01", 2.6)),
};

/** How steady the hand: ruled, a steady hand, a quick one. */
export const ROUGHNESS_MARKS = [
  mark(line("M4.5 16.5L19.5 7.5")),
  mark(line("M4.5 16.5C8 14.8 9.5 12.6 12 12.2C14.6 11.8 16 9.4 19.5 7.5")),
  mark(line("M4.5 16.5C6.4 13 7.6 17 9.4 13.4C11.1 10 12.4 14.6 14.4 11C16.1 7.9 17.4 11.2 19.5 7.5")),
];

export const CORNER_MARKS = {
  sharp: mark(line("M5 19V5H19")),
  round: mark(line("M5 19V11A6 6 0 0 1 11 5H19")),
};

/** A square filled as the background will be. */
export const FILL_STYLE_MARKS: Record<FillStyle, string> = {
  solid: mark(`<rect x="5" y="5" width="14" height="14" rx="2" fill="currentColor"/>`),
  hachure: mark(
    line("M7 5H17A2 2 0 0 1 19 7V17A2 2 0 0 1 17 19H7A2 2 0 0 1 5 17V7A2 2 0 0 1 7 5Z", 1.6) +
      line("M5.5 11.5L11.5 5.5M5.5 17L17 5.5M10.5 18.5L18.5 10.5", 1.4),
  ),
  "cross-hatch": mark(
    line("M7 5H17A2 2 0 0 1 19 7V17A2 2 0 0 1 17 19H7A2 2 0 0 1 5 17V7A2 2 0 0 1 7 5Z", 1.6) +
      line("M5.5 11.5L11.5 5.5M5.5 17L17 5.5M10.5 18.5L18.5 10.5M12.5 5.5L18.5 11.5M7 5.5L18.5 17M5.5 10.5L13.5 18.5", 1.2),
  ),
};

export const LINE_TYPE_MARKS: Record<LineType, string> = {
  straight: mark(line("M5 18L19 6")),
  curved: mark(line("M5 18C6 10 12 6 19 6")),
  elbow: mark(line("M5 18H12V6H19")),
};

/**
 * A line with the head that would end it, at its right for the end and at its
 * left for the start. The heads are drawn as the page draws them: an open
 * arrow, a solid triangle, a dot, a bar across.
 */
export function headMark(head: LineHead, atStart: boolean): string {
  const shaft = head === "none" ? "M4.5 12H19.5" : "M4.5 12H17";
  let tip = "";
  switch (head) {
    case "arrow":
      tip = line("M14 8L19.5 12L14 16");
      break;
    case "triangle":
      tip = `<path d="M14 7.8L20.2 12L14 16.2Z" fill="currentColor" stroke="currentColor" stroke-width="1" stroke-linejoin="round"/>`;
      break;
    case "dot":
      tip = `<circle cx="17.5" cy="12" r="2.8" fill="currentColor"/>`;
      break;
    case "bar":
      tip = line("M19 7.5V16.5");
      break;
    case "none":
      break;
  }
  const body = line(head === "triangle" ? "M4.5 12H15" : shaft) + tip;
  return mark(atStart ? `<g transform="matrix(-1 0 0 1 24 0)">${body}</g>` : body);
}

/** No background: an empty ring, crossed. */
export const NO_FILL_MARK = mark(line("M6.6 17.4L17.4 6.6") + line("M4.5 12A7.5 7.5 0 1 0 19.5 12A7.5 7.5 0 1 0 4.5 12Z", 1.6));

/** The eraser takes whole strokes: a line, crossed by the eraser's ring, all of it going. */
export const ERASE_WHOLE_MARK = mark(
  line("M3.5 15C6 10 8.5 9.5 10.5 12.5C12.5 15.5 15 15 17 11.5C18 9.8 19.5 9 20.5 9.5", 2, ` stroke-opacity=".38"`) +
    line("M8.5 12A3.5 3.5 0 1 0 15.5 12A3.5 3.5 0 1 0 8.5 12Z", 1.6),
);

/** The eraser takes only what it passes over: the line broken where the ring is. */
export const ERASE_PRECISE_MARK = mark(
  line("M3.5 15C5.2 11.6 6.9 10.3 8.4 10.8M15.8 13.3C16.2 12.8 16.6 12.2 17 11.5C18 9.8 19.5 9 20.5 9.5") +
    line("M8.5 12A3.5 3.5 0 1 0 15.5 12A3.5 3.5 0 1 0 8.5 12Z", 1.6),
);
