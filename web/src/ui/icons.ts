/**
 * Bansho's own icons, the same drawings as Android's `BanshoIcons`: a 24 unit
 * grid, a pen line two units thick with round ends, and at most one part of
 * an icon filled solid.
 */
function icon(lines: string, solid = ""): string {
  return (
    `<svg class="icon" viewBox="0 0 24 24" width="24" height="24" aria-hidden="true">` +
    (lines ? `<path d="${lines}" fill="none" stroke="currentColor" stroke-width="2" stroke-linecap="round" stroke-linejoin="round"/>` : "") +
    (solid ? `<path d="${solid}" fill="currentColor"/>` : "") +
    `</svg>`
  );
}

/** A filled circle as path data. */
function dot(cx: number, cy: number, r: number): string {
  return `M${cx - r} ${cy}A${r} ${r} 0 1 0 ${cx + r} ${cy}A${r} ${r} 0 1 0 ${cx - r} ${cy}Z`;
}

export const ICONS = {
  undo: icon("M9 5L4.5 9.5L9 14M5 9.5H14A5 5 0 0 1 14 19.5H9.5"),
  redo: icon("M15 5L19.5 9.5L15 14M19 9.5H10A5 5 0 0 0 10 19.5H14.5"),
  more: icon("", dot(5.5, 12, 1.9) + dot(12, 12, 1.9) + dot(18.5, 12, 1.9)),
  /** A tray with an arrow arriving in it: bring a page in. */
  import: icon("M12 4V15M8 11L12 15L16 11M5 13.5V18A1.5 1.5 0 0 0 6.5 19.5H17.5A1.5 1.5 0 0 0 19 18V13.5"),
  /** A tray with an arrow leaving it: send a copy out. */
  share: icon("M12 15V4M8 8L12 4L16 8M5 13.5V18A1.5 1.5 0 0 0 6.5 19.5H17.5A1.5 1.5 0 0 0 19 18V13.5"),
  /** A bin with a solid lid. */
  trash: icon(
    "M9.5 6V4.3H14.5V6M6.6 11L7.5 19.5H16.5L17.4 11",
    "M5.5 6H18.5A1 1 0 0 1 19.5 7V7.2A1 1 0 0 1 18.5 8.2H5.5A1 1 0 0 1 4.5 7.2V7A1 1 0 0 1 5.5 6Z",
  ),
  /** A dashed loop of rope, tilted a little, its end hanging down to a knot. */
  lasso: icon(lassoLoop() + "M7.9 14.1C6.2 15.6 6.1 18.1 8.3 19.1", dot(9.9, 19.4, 1.55)),
  /** Two sheets, one over the other. */
  copy: icon(
    "M6 8H13.5A2 2 0 0 1 15.5 10V18.5A2 2 0 0 1 13.5 20.5H6A2 2 0 0 1 4 18.5V10A2 2 0 0 1 6 8Z" +
      "M8.5 8V5.5A2 2 0 0 1 10.5 3.5H18A2 2 0 0 1 20 5.5V13A2 2 0 0 1 18 15H15.5",
  ),
  check: icon("M5 12.5L10 17.5L19 7"),
  bold: icon("M7 4.5H13A3.75 3.75 0 0 1 13 12H7ZM7 12H14A3.75 3.75 0 0 1 14 19.5H7Z"),
  italic: icon("M10 4.5H18M6 19.5H14M14.5 4.5L9.5 19.5"),
  underline: icon("M7 4V11A5 5 0 0 0 17 11V4M5.5 20H18.5"),
  strike: icon(
    "M16.8 7.2C16.2 5.4 14.4 4.5 12 4.5C9.2 4.5 7.4 5.9 7.4 8C7.4 9.6 8.6 10.6 10.6 11.2" +
      "M13.6 13.1C15.6 13.8 16.8 14.8 16.8 16.3C16.8 18.4 14.8 19.5 12 19.5C9.6 19.5 7.6 18.6 7 16.8M4.5 12.2H19.5",
  ),
  alignStart: icon("M4.5 6H19.5M4.5 10H14.5M4.5 14H19.5M4.5 18H12.5"),
  alignCenter: icon("M4.5 6H19.5M7 10H17M4.5 14H19.5M8 18H16"),
  alignEnd: icon("M4.5 6H19.5M9.5 10H19.5M4.5 14H19.5M11.5 18H19.5"),
  /** A pen: fingers move the page until a pen has written. */
  stylus: icon(
    "M4.5 19.5L5.6 15.6L15.4 5.8A2.05 2.05 0 0 1 18.2 5.8A2.05 2.05 0 0 1 18.2 8.6L8.4 18.4ZM10.6 11.6L12.4 13.4",
  ),
  /** A line written freehand: a finger writes too. */
  scribble: icon("M3.8 15.5C5.4 9.6 8.6 9.4 9.6 13.2C10.6 17.2 13.6 17.4 14.7 12.8C15.5 9.6 17.8 9 20.2 10.8"),
  /** Arrows out to all four sides: a finger moves the page and nothing else. */
  pan: icon(
    "M12 3.8V20.2M3.8 12H20.2M9.6 6.2L12 3.8L14.4 6.2M9.6 17.8L12 20.2L14.4 17.8M6.2 9.6L3.8 12L6.2 14.4M17.8 9.6L20.2 12L17.8 14.4",
  ),
} as const;

/**
 * The lasso's loop as Android draws it: nine dashes round a tilted ellipse,
 * leaving a gap where the rope leaves it.
 */
function lassoLoop(): string {
  const [cx, cy, rx, ry, cos, sin, gap] = [13.3, 9.2, 7.4, 5.1, 0.98384, -0.17903, 0.55];
  const start = 2.35 + gap / 2;
  const dashes = 9;
  let d = "";
  for (let dash = 0; dash < dashes; dash++) {
    const from = start + ((2 * Math.PI - gap) * dash) / dashes;
    const to = from + ((2 * Math.PI - gap) / dashes) * 0.58;
    for (let step = 0; step <= 5; step++) {
      const angle = from + ((to - from) * step) / 5;
      const x = cx + rx * Math.cos(angle) * cos - ry * Math.sin(angle) * sin;
      const y = cy + rx * Math.cos(angle) * sin + ry * Math.sin(angle) * cos;
      d += `${step === 0 ? "M" : "L"}${x.toFixed(2)} ${y.toFixed(2)}`;
    }
  }
  return d;
}
