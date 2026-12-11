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
} as const;
