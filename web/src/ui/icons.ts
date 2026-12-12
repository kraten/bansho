/**
 * Bansho's own icons, the same drawings as Android's `BanshoIcons`: a 24 unit
 * grid, a pen line two units thick with round ends, and at most one part of
 * an icon filled solid.
 *
 * Each path below is one `line { }`, `solid { }` or `path( )` block of the
 * Kotlin, in the same order, so the coordinates can be read side by side.
 */

/** An inline SVG holding the given paths, drawn in the current text colour. */
function icon(...paths: string[]): string {
  return `<svg class="icon" viewBox="0 0 24 24" width="24" height="24" aria-hidden="true">${paths.join("")}</svg>`;
}

/** One path, filled, drawn with a round pen of the given width, or both. */
function path(d: string, fill: boolean, width?: number): string {
  const stroke =
    width === undefined
      ? ""
      : ` stroke="currentColor" stroke-width="${width}" stroke-linecap="round" stroke-linejoin="round"`;
  return `<path d="${d}" fill="${fill ? "currentColor" : "none"}"${stroke}/>`;
}

/** The house pen: two units thick, round ends and joins. */
function line(d: string): string {
  return path(d, false, 2);
}

/** The one part of an icon filled in solid. */
function solid(d: string): string {
  return path(d, true);
}

/** A number for path data, rounded clear of float noise. */
function n(value: number): string {
  return String(Math.round(value * 1000) / 1000);
}

/** A circle as Android draws it: two half turns clockwise from its left edge. */
function dot(cx: number, cy: number, r: number): string {
  return `M${n(cx - r)} ${n(cy)}a${n(r)} ${n(r)} 0 1 1 ${n(2 * r)} 0a${n(r)} ${n(r)} 0 1 1 ${n(-2 * r)} 0Z`;
}

/** A rectangle with round corners, drawn clockwise from the top left corner's end. */
function roundRect(left: number, top: number, right: number, bottom: number, r: number): string {
  const arc = `A${n(r)} ${n(r)} 0 0 1 `;
  return (
    `M${n(left + r)} ${n(top)}H${n(right - r)}${arc}${n(right)} ${n(top + r)}` +
    `V${n(bottom - r)}${arc}${n(right - r)} ${n(bottom)}` +
    `H${n(left + r)}${arc}${n(left)} ${n(bottom - r)}` +
    `V${n(top + r)}${arc}${n(left + r)} ${n(top)}Z`
  );
}

/** A folder seen from the front, its tab at the upper left. */
function folderOutline(): string {
  return line("M3.5 7A1.5 1.5 0 0 1 5 5.5H9.2L11.4 8H19A1.5 1.5 0 0 1 20.5 9.5V17A1.5 1.5 0 0 1 19 18.5H5A1.5 1.5 0 0 1 3.5 17Z");
}

/** Five points around (12, 12.5): outer radius 8.5, inner radius 3.7. */
function starOutline(): string {
  return "M12 4L14.17 9.51L20.08 9.87L15.52 13.64L17 19.38L12 16.2L7 19.38L8.48 13.64L3.92 9.87L9.83 9.51Z";
}

/**
 * The lasso's loop: nine dashes round a slightly tilted ellipse, leaving a
 * gap where the rope leaves it.
 */
function lassoLoop(): string {
  const [x, y, rx, ry] = [13.3, 9.2, 7.4, 5.1];
  // The loop's tilt, a little anticlockwise: cos and sin of -0.18 radians.
  const [cos, sin] = [0.98384, -0.17903];
  const gap = 0.55;
  const gapAngle = 2.35 + gap / 2;
  const dashes = 9;
  let d = "";
  for (let dash = 0; dash < dashes; dash++) {
    const from = gapAngle + ((2 * Math.PI - gap) * dash) / dashes;
    const to = from + ((2 * Math.PI - gap) / dashes) * 0.58;
    for (let step = 0; step <= 5; step++) {
      const angle = from + ((to - from) * step) / 5;
      const px = x + rx * Math.cos(angle) * cos - ry * Math.sin(angle) * sin;
      const py = y + rx * Math.cos(angle) * sin + ry * Math.sin(angle) * cos;
      d += `${step === 0 ? "M" : "L"}${n(px)} ${n(py)}`;
    }
  }
  return d;
}

/**
 * The frame of the cutout: a dot every four units round a square with
 * corners of 3.5, none where the figure stands on its lower edge.
 */
function cutoutFrame(): string {
  const corner = 4.03;
  const far = 24 - corner;
  const centres: [number, number][] = [
    [corner, corner],
    [8, 3],
    [12, 3],
    [16, 3],
    [far, corner],
    [21, 8],
    [21, 12],
    [21, 16],
    [far, far],
    [corner, far],
    [3, 16],
    [3, 12],
    [3, 8],
  ];
  return centres.map(([cx, cy]) => dot(cx, cy, 1)).join("");
}

export const ICONS = {
  back: icon(line("M14.5 5L7.5 12L14.5 19")),
  chevronRight: icon(line("M9.5 5L16.5 12L9.5 19")),
  chevronDown: icon(line("M6 9.5L12 15.5L18 9.5")),
  undo: icon(line("M9 5L4.5 9.5L9 14"), line("M5 9.5H14A5 5 0 0 1 14 19.5H9.5")),
  redo: icon(line("M15 5L19.5 9.5L15 14"), line("M19 9.5H10A5 5 0 0 0 10 19.5H14.5")),
  /**
   * The lasso: a loop drawn in dashes, the way a selection is marked on the
   * page, with the rope's end hanging from it and a knot at its tip.
   */
  lasso: icon(line(lassoLoop()), line("M7.9 14.1C6.2 15.6 6.1 18.1 8.3 19.1"), solid(dot(9.9, 19.4, 1.55))),
  /** A font: a capital A, its crossbar low, as a type specimen shows it. */
  font: icon(line("M5 19.5L12 4.5L19 19.5M7.7 14H16.3")),
  /** Bold: a heavy capital B, its two bowls stacked. */
  bold: icon(line("M7 4.5H13A3.75 3.75 0 0 1 13 12H7ZM7 12H14A3.75 3.75 0 0 1 14 19.5H7Z")),
  /** Italic: a slanted stem between a cap and a foot. */
  italic: icon(line("M10 4.5H18M6 19.5H14M14.5 4.5L9.5 19.5")),
  /** Underline: a U standing on a rule. */
  underline: icon(line("M7 4V11A5 5 0 0 0 17 11V4M5.5 20H18.5")),
  /** Strike through: an S with a rule across its middle. */
  strike: icon(
    line(
      "M16.8 7.2C16.2 5.4 14.4 4.5 12 4.5C9.2 4.5 7.4 5.9 7.4 8C7.4 9.6 8.6 10.6 10.6 11.2" +
        "M13.6 13.1C15.6 13.8 16.8 14.8 16.8 16.3C16.8 18.4 14.8 19.5 12 19.5C9.6 19.5 7.6 18.6 7 16.8" +
        "M4.5 12.2H19.5",
    ),
  ),
  /** Lines that start at the left. */
  alignStart: icon(line("M4.5 6H19.5M4.5 10H14.5M4.5 14H19.5M4.5 18H12.5")),
  /** Lines centred. */
  alignCenter: icon(line("M4.5 6H19.5M7 10H17M4.5 14H19.5M8 18H16")),
  /** Lines that end at the right. */
  alignEnd: icon(line("M4.5 6H19.5M9.5 10H19.5M4.5 14H19.5M11.5 18H19.5")),
  plus: icon(line("M12 5V19M5 12H19")),
  close: icon(line("M6 6L18 18M18 6L6 18")),
  check: icon(line("M5 12.5L10 17.5L19 7")),
  more: icon(solid(dot(5.5, 12, 1.9) + dot(12, 12, 1.9) + dot(18.5, 12, 1.9))),
  search: icon(line("M16 10.5A5.5 5.5 0 1 1 5 10.5A5.5 5.5 0 1 1 16 10.5M14.6 14.6L19.5 19.5")),
  /** Two sheets: the front one solid, the one behind it in outline. */
  pages: icon(
    solid(roundRect(4, 8.5, 14.5, 21, 1.5)),
    line("M9.5 5.5V4.5A1.5 1.5 0 0 1 11 3H18.5A1.5 1.5 0 0 1 20 4.5V14A1.5 1.5 0 0 1 18.5 15.5H17.5"),
  ),
  star: icon(path(starOutline(), false, 1.8)),
  starFilled: icon(path(starOutline(), true, 1.8)),
  /** A tray with an arrow leaving it. */
  share: icon(line("M12 15V4M8 8L12 4L16 8M5 13.5V18A1.5 1.5 0 0 0 6.5 19.5H17.5A1.5 1.5 0 0 0 19 18V13.5")),
  /** A tray with an arrow arriving in it. */
  import: icon(line("M12 4V15M8 11L12 15L16 11M5 13.5V18A1.5 1.5 0 0 0 6.5 19.5H17.5A1.5 1.5 0 0 0 19 18V13.5")),
  /** A bin with a solid lid. */
  trash: icon(solid(roundRect(4.5, 6, 19.5, 8.2, 1)), line("M9.5 6V4.3H14.5V6M6.6 11L7.5 19.5H16.5L17.4 11")),
  /** A house: the top of the library. */
  home: icon(
    line("M4.5 11L12 4.5L19.5 11V18A1.5 1.5 0 0 1 18 19.5H6A1.5 1.5 0 0 1 4.5 18Z"),
    line("M10 19.5V14.5H14V19.5"),
  ),
  /** A folder seen from the front, its tab at the upper left. */
  folder: icon(folderOutline()),
  /** A bound notebook: its cover, and the spine marked down the left side. */
  notebook: icon(line(roundRect(5, 3.5, 19, 20.5, 2)), line("M9 3.5V20.5"), line("M12.5 8.5H15.5")),
  /** Four sheets laid out in a square: every page at once. */
  grid: icon(
    line(roundRect(4, 4, 10.5, 10.5, 1.5)),
    line(roundRect(13.5, 4, 20, 10.5, 1.5)),
    line(roundRect(4, 13.5, 10.5, 20, 1.5)),
    line(roundRect(13.5, 13.5, 20, 20, 1.5)),
  ),
  /** A sheet with a plus on it: one more page. */
  addPage: icon(line(roundRect(4.5, 3.5, 19.5, 20.5, 2)), line("M12 8.5V15.5M8.5 12H15.5")),
  /** Two sliders: the finer settings of something. */
  tune: icon(line("M4 8H11M16 8H20M4 16H8M13 16H20"), line(dot(13.5, 8, 2.4)), line(dot(10.5, 16, 2.4))),
  minus: icon(line("M5 12H19")),
  /** A pencil: rename, edit. */
  edit: icon(
    line("M4.5 19.5L5.4 15.4L15.8 5A1.6 1.6 0 0 1 18.1 5L19 5.9A1.6 1.6 0 0 1 19 8.2L8.6 18.6Z"),
    line("M13.8 7L17 10.2"),
  ),
  /** Arrows out to the two sides: fit the page to the width. */
  fitWidth: icon(line("M4 12H20M7.5 8.5L4 12L7.5 15.5M16.5 8.5L20 12L16.5 15.5")),
  /** A second sheet laid over the first: make a copy. */
  copy: icon(
    line(roundRect(4, 8, 15.5, 20.5, 2)),
    line("M8.5 8V5.5A2 2 0 0 1 10.5 3.5H18A2 2 0 0 1 20 5.5V13A2 2 0 0 1 18 15H15.5"),
  ),
  /** A folder with an arrow going into it: put something in a folder. */
  moveToFolder: icon(folderOutline(), line("M8 13.2H15.5M12.8 10.5L15.5 13.2L12.8 15.9")),
  /** A folder with a plus on its front: a new folder. */
  folderAdd: icon(folderOutline(), line("M12 10.7V15.7M9.5 13.2H14.5")),
  /** Two links of a chain: where something leads. */
  link: icon(
    line(
      "M10.6 13.4A3.6 3.6 0 0 0 15.7 13.4L18.6 10.5A3.6 3.6 0 0 0 13.5 5.4L12.2 6.7" +
        "M13.4 10.6A3.6 3.6 0 0 0 8.3 10.6L5.4 13.5A3.6 3.6 0 0 0 10.5 18.6L11.8 17.3",
    ),
  ),
  /** A chain come apart: no longer leading anywhere. */
  unlink: icon(
    line("M15.7 13.4L18.6 10.5A3.6 3.6 0 0 0 13.5 5.4L12.2 6.7M8.3 10.6L5.4 13.5A3.6 3.6 0 0 0 10.5 18.6L11.8 17.3"),
    line("M8 3.5V5.5M3.5 8H5.5M16 20.5V18.5M20.5 16H18.5"),
  ),
  /** One sheet with two lines on it: a page. */
  page: icon(line(roundRect(5.5, 3.5, 18.5, 20.5, 2)), line("M9 9H15M9 13H13")),
  /** A box with an arrow leaving it at the corner: open somewhere else. */
  outside: icon(
    line("M10.5 5.5H6.5A2 2 0 0 0 4.5 7.5V17.5A2 2 0 0 0 6.5 19.5H16.5A2 2 0 0 0 18.5 17.5V13.5"),
    line("M14 4.5H19.5V10M19.5 4.5L11.5 12.5"),
  ),
  /** A table: a frame of rows and columns. */
  table: icon(line(roundRect(3.5, 4.5, 20.5, 19.5, 2)), line("M3.5 9.5H20.5M3.5 14.5H20.5M10 9.5V19.5")),
  /** A table with a row more coming beneath it. */
  rowAdd: icon(line(roundRect(3.5, 3.5, 20.5, 13.5, 2)), line("M3.5 8.5H20.5M12 3.5V13.5M12 16.5V21.5M9.5 19H14.5")),
  /** A table with its last row going. */
  rowRemove: icon(line(roundRect(3.5, 3.5, 20.5, 13.5, 2)), line("M3.5 8.5H20.5M12 3.5V13.5M9.5 19H14.5")),
  /** A table with a column more coming beside it. */
  columnAdd: icon(line(roundRect(2.5, 3.5, 13.5, 20.5, 2)), line("M8 3.5V20.5M2.5 12H13.5M19 9.5V14.5M16.5 12H21.5")),
  /** A table with its last column going. */
  columnRemove: icon(line(roundRect(2.5, 3.5, 13.5, 20.5, 2)), line("M8 3.5V20.5M2.5 12H13.5M16.5 12H21.5")),
  /** A table whose top row is filled in: a row of headings. */
  heading: icon(
    solid("M3.5 10V6.5A2 2 0 0 1 5.5 4.5H18.5A2 2 0 0 1 20.5 6.5V10Z"),
    line(roundRect(3.5, 4.5, 20.5, 19.5, 2)),
    line("M3.5 14.75H20.5M12 10V19.5"),
  ),
  /** A drop of ink: the colour of what is chosen. */
  colour: icon(line("M12 3.5C12 3.5 5.5 10.2 5.5 14.5A6.5 6.5 0 0 0 18.5 14.5C18.5 10.2 12 3.5 12 3.5Z")),
  /** A shape's fill: a box whose lower part is filled, as a glass is. */
  fill: icon(
    line("M5.5 4L18.5 4A1.5 1.5 0 0 1 20 5.5L20 18.5A1.5 1.5 0 0 1 18.5 20L5.5 20A1.5 1.5 0 0 1 4 18.5L4 5.5A1.5 1.5 0 0 1 5.5 4Z"),
    solid(roundRect(6.5, 11, 17.5, 17.5, 1)),
  ),
  /**
   * A picture's background taken away: the figure kept, solid, in front of
   * a frame that is only dots now. The shoulders' base lies along the dots'
   * outer edge, so the icon spans 2 to 22 each way and sits centred.
   */
  cutout: icon(
    solid(
      cutoutFrame() +
        dot(12, 9.8, 3.2) +
        "M6.3 21C6.3 17.2 8.9 14.8 12 14.8C15.1 14.8 17.7 17.2 17.7 21A1 1 0 0 1 16.7 22H7.3A1 1 0 0 1 6.3 21Z",
    ),
  ),
  // Arranging: a solid square is what is selected, outlined ones the rest. Where they overlap, what
  // is behind stops short of what is in front, so the stack reads at a glance.
  /** The selection in front of two others. */
  toFront: icon(line("M11 5.5L11 3L3 3L3 11L5.5 11M13 18.5L13 21L21 21L21 13L18.5 13"), solid(roundRect(7, 7, 17, 17, 1.5))),
  /** The selection one step in front of another. */
  forward: icon(line("M7.5 9L4 9L4 20L15 20L15 16.5"), solid(roundRect(9, 4, 20, 15, 1.5))),
  /** The selection one step behind another. */
  backward: icon(
    line(roundRect(4, 9, 15, 20, 1.5)),
    solid("M9 5.5A1.5 1.5 0 0 1 10.5 4L18.5 4A1.5 1.5 0 0 1 20 5.5L20 13.5A1.5 1.5 0 0 1 18.5 15L16.5 15L16.5 7.5L9 7.5Z"),
  ),
  /** The selection behind two others. */
  toBack: icon(
    line(roundRect(3, 3, 11, 11, 1.2) + roundRect(13, 13, 21, 21, 1.2)),
    solid("M12.5 7L17 7L17 11.5L12.5 11.5ZM7 12.5L11.5 12.5L11.5 17L7 17Z"),
  ),
  /** A folder with things going out of it and coming back: the folder the library is copied to. */
  folderLink: icon(
    folderOutline(),
    line("M8.6 11.6H15.2M13.6 10.1L15.2 11.6L13.6 13.1"),
    line("M15.4 15.3H8.8M10.4 13.8L8.8 15.3L10.4 16.8"),
  ),
  /** A ring closed with a tick: notebooks kept in step, the mark sync shows at the top of the library. */
  sync: icon(line("M4 12A8 8 0 0 1 20 12A8 8 0 0 1 4 12Z"), line("M8.6 12.2L10.9 14.5L15.4 9.9")),
  /** An arrow climbing out of an open bin: take something back out of the trash. */
  restore: icon(line("M6.4 13L7.3 19.5H16.7L17.6 13"), line("M12 16.5V4.5M8.5 8L12 4.5L15.5 8")),
  /** A bin with a cross on it: gone for good. */
  deleteForever: icon(
    solid(roundRect(4.5, 6, 19.5, 8.2, 1)),
    line("M9.5 6V4.3H14.5V6M6.6 11L7.5 19.5H16.5L17.4 11"),
    line("M10.2 12.6L13.8 16.2M13.8 12.6L10.2 16.2"),
  ),
  /** A clock: most recent first. */
  clock: icon(line(dot(12, 12, 8)), line("M12 7.5V12L15 14")),
  /** A capital A beside an arrow going down: in the order of the alphabet. */
  sortName: icon(line("M3.8 18.5L7.5 7L11.2 18.5M5.1 14.6H9.9"), line("M17 5V19M14 16L17 19L20 16")),
  /** A page of a calendar with one day marked: by the day something was made. */
  calendar: icon(
    line(roundRect(4, 5.5, 20, 20, 2)),
    line("M8.5 3.5V7M15.5 3.5V7M4 10H20"),
    solid(roundRect(13, 13.5, 16.5, 17, 0.8)),
  ),
  arrowUp: icon(line("M12 19V5M6 11L12 5L18 11")),
  arrowDown: icon(line("M12 5V19M6 13L12 19L18 13")),
  /** A ruled sheet: the paper of a page. */
  paper: icon(line(roundRect(5, 3.5, 19, 20.5, 2)), line("M8.5 9H15.5M8.5 12.5H15.5M8.5 16H13")),
  /** A stylus, its button on the barrel: the pen writes and a finger moves the page. */
  stylus: icon(
    line("M4.5 19.5L5.6 15.6L15.4 5.8A2.05 2.05 0 0 1 18.2 5.8A2.05 2.05 0 0 1 18.2 8.6L8.4 18.4Z"),
    line("M10.6 11.6L12.4 13.4"),
  ),
  /** A line written freehand: a finger writes too. */
  scribble: icon(line("M3.8 15.5C5.4 9.6 8.6 9.4 9.6 13.2C10.6 17.2 13.6 17.4 14.7 12.8C15.5 9.6 17.8 9 20.2 10.8")),
  /** Arrows out to all four sides: a finger moves the page and nothing else. */
  pan: icon(
    line(
      "M12 3.8V20.2M3.8 12H20.2M9.6 6.2L12 3.8L14.4 6.2M9.6 17.8L12 20.2L14.4 17.8" +
        "M6.2 9.6L3.8 12L6.2 14.4M17.8 9.6L20.2 12L17.8 14.4",
    ),
  ),
  /** A circle half dark: the app is light or dark as the system is. */
  themeSystem: icon(line(dot(12, 12, 8)), solid("M12 4A8 8 0 0 1 12 20Z")),
  /** An open circle: the light palette. */
  themeLight: icon(line(dot(12, 12, 8))),
  /** A filled circle: the dark palette. */
  themeDark: icon(solid(dot(12, 12, 9))),
  /** A page with a seal on it: the licences the app and the work in it are shared under. */
  licence: icon(line(roundRect(5, 3.5, 19, 20.5, 2)), line("M8.5 8H15.5M8.5 11.5H13"), solid(dot(14.6, 16.2, 2.3))),
  /** A padlock, shut: nothing on the page can change. */
  lock: icon(line(roundRect(5, 10.5, 19, 20.5, 2)), line("M8 10.5V7.5A4 4 0 0 1 16 7.5V10.5"), solid(dot(12, 15.5, 1.4))),
  /** A padlock, open: the page can be written on. */
  lockOpen: icon(line(roundRect(5, 10.5, 19, 20.5, 2)), line("M8 10.5V7.5A4 4 0 0 1 15.6 5.8"), solid(dot(12, 15.5, 1.4))),
  /** Two pages, one under the other: the notebook scrolls down. */
  viewVertical: icon(line(roundRect(7, 3, 17, 10.5, 1.5)), line(roundRect(7, 13.5, 17, 21, 1.5))),
  /** Two pages, side by side: a swipe across turns the page. */
  viewHorizontal: icon(line(roundRect(3, 7, 10.5, 17, 1.5)), line(roundRect(13.5, 7, 21, 17, 1.5))),
} as const;
