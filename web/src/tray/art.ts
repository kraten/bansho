/*
 * The pencil, highlighter, eraser and shape drawings in this file are adapted
 * from the edgeless toolbar of AFFiNE (https://github.com/toeverything/AFFiNE),
 * Copyright (c) 2022-present TOEVERYTHING PTE. LTD. and its affiliates, used
 * under the MIT licence. See THIRD_PARTY_NOTICES.md. The ballpoint, the key,
 * the print, the link card and the table card were drawn for Bansho to sit
 * beside them. They are the Android tray's drawings
 * (`android/app/.../ui/editor/tray/TrayArt.kt`), as SVG, in the same units.
 */

/** Ids inside these drawings are made unique, so two of the same drawing on a page never share a gradient. */
let serial = 0;
function uid(name: string): string {
  serial += 1;
  return `bt-${name}-${serial}`;
}

/** Relative luminance of `#rrggbb`, as Compose's `Color.luminance()`. */
export function luminance(css: string): number {
  const match = /^#([0-9a-f]{6})$/i.exec(css);
  if (!match) return 1;
  const value = parseInt(match[1]!, 16);
  const channel = (shift: number) => {
    const c = ((value >> shift) & 0xff) / 255;
    return c <= 0.04045 ? c / 12.92 : ((c + 0.055) / 1.055) ** 2.4;
  };
  return 0.2126 * channel(16) + 0.7152 * channel(8) + 0.0722 * channel(0);
}

/** A soft shadow under a shape, as the Android art casts it: a blurred copy of it, let fall. */
function shadow(d: string, color: string, deviation: number, dy = 0): string {
  const id = uid("shadow");
  return (
    `<filter id="${id}" x="-60%" y="-60%" width="220%" height="220%"><feGaussianBlur stdDeviation="${deviation}"/></filter>` +
    `<path d="${d}" fill="${color}" filter="url(#${id})"${dy ? ` transform="translate(0 ${dy})"` : ""}/>`
  );
}

/** A rounded rectangle as path data. */
export function roundRectPath(left: number, top: number, right: number, bottom: number, r: number): string {
  return (
    `M${left + r} ${top}H${right - r}A${r} ${r} 0 0 1 ${right} ${top + r}V${bottom - r}A${r} ${r} 0 0 1 ${right - r} ${bottom}` +
    `H${left + r}A${r} ${r} 0 0 1 ${left} ${bottom - r}V${top + r}A${r} ${r} 0 0 1 ${left + r} ${top}Z`
  );
}

/** An oval in the box, as path data. */
function ovalPath(left: number, top: number, right: number, bottom: number): string {
  const rx = (right - left) / 2;
  const ry = (bottom - top) / 2;
  const cy = top + ry;
  return `M${left} ${cy}A${rx} ${ry} 0 1 0 ${right} ${cy}A${rx} ${ry} 0 1 0 ${left} ${cy}Z`;
}

/** Inks darker than this need the night edge to be seen on the dark tray. */
const DARK_INK = 0.25;

/**
 * On the dark tray a pen holding dark ink would sink into it: by night its
 * barrel gets a faint light edge, as a lamp catches the edge of a dark pen.
 * The edge is always drawn for a dark ink; the tray's styles show it by night only.
 */
function nightEdge(d: string, ink: string): string {
  if (luminance(ink) > DARK_INK) return "";
  return `<path class="bt-night-edge" d="${d}" fill="none" stroke="#fff" stroke-opacity=".3"/>`;
}

/** Light and dark laid over the four strips of a barrel, so a flat colour reads as round. */
const BARREL_TINTS = [`fill="#fff" fill-opacity=".1"`, "", `fill="#000" fill-opacity=".1"`, `fill="#000" fill-opacity=".2"`];

// ---- Pencil -------------------------------------------------------------------------------

const PENCIL_STRIPS = [
  "M8 38.8965L12.2828 37.4689V106.538H8V38.8965Z",
  "M12.2832 36.993H17.5177V106.538H12.2832V36.993Z",
  "M17.5176 36.993H22.7521V106.538H17.5176V36.993Z",
  "M22.752 30.9448L27.0347 38.8965V106.538H22.752V30.9448Z",
];
const PENCIL_CONE =
  "M16.5909 2.88078C16.8233 1.90625 18.2099 1.90623 18.4423 2.88075L19.896 8.97414L22.2755 18.9483" +
  "L27.0345 38.8965L23.9871 38.0231C23.1982 37.7969 22.3511 37.9039 21.6431 38.3189L18.023 40.4414" +
  "C17.7107 40.6245 17.3238 40.6245 17.0115 40.4414L13.0218 38.1023C12.5499 37.8256 11.9851 37.7543 " +
  "11.4592 37.905L8 38.8965L12.7583 18.9483L15.1374 8.97414L16.5909 2.88078Z";
const PENCIL_LEAD = "M16.7391 2.26209C16.9345 1.44293 18.1 1.44293 18.2954 2.26209L20.3725 10.969H14.6621L16.7391 2.26209Z";
const PENCIL_OUTLINE = `${PENCIL_CONE}M8 37H27.03V106.5H8Z`;

/** The pen, drawn as a pencil: its barrel and lead take the colour it writes in. 36 by 60. */
export function pencilArt(ink: string): string {
  const cone = uid("pencil-cone");
  const strips = PENCIL_STRIPS.map(
    (d, i) => `<path d="${d}" fill="${ink}"/>` + (BARREL_TINTS[i] ? `<path d="${d}" ${BARREL_TINTS[i]}/>` : ""),
  ).join("");
  return (
    `<svg viewBox="0 0 36 60" width="36" height="60" aria-hidden="true">` +
    `<defs><linearGradient id="${cone}" gradientUnits="userSpaceOnUse" x1="22.1949" y1="19.2552" x2="11.0983" y2="21.5941">` +
    `<stop offset="0" stop-color="#000" stop-opacity=".1"/><stop offset=".3125" stop-color="#000" stop-opacity="0"/></linearGradient></defs>` +
    shadow(PENCIL_OUTLINE, "rgb(0 0 0 / .2)", 4, 4) +
    strips +
    `<path d="${PENCIL_CONE}" fill="#f1f1f1"/><path d="${PENCIL_CONE}" fill="url(#${cone})"/>` +
    `<path d="${PENCIL_LEAD}" fill="${ink}"/>` +
    nightEdge(PENCIL_OUTLINE, ink) +
    `</svg>`
  );
}

// ---- Ballpoint ----------------------------------------------------------------------------

const BALLPOINT_CONE = "M10.4 30L15.95 8.6C16.3 7.25 18.7 7.25 19.05 8.6L24.6 30H10.4Z";
const BALLPOINT_POINT = "M16.25 8.7L17.1 5.2H17.9L18.75 8.7H16.25Z";
const BALLPOINT_OUTLINE = `${BALLPOINT_CONE}M8 30H27.03V106.5H8Z`;
const BALLPOINT_STRIPS: [number, number][] = [
  [8, 12.28],
  [12.28, 17.52],
  [17.52, 22.75],
  [22.75, 27.03],
];

/** A ballpoint in the pencil's manner: the same barrel, a metal cone and a ball of ink. 36 by 60. */
export function ballpointArt(ink: string): string {
  const cone = uid("ballpoint-cone");
  const strips = BALLPOINT_STRIPS.map(([left, right], i) => {
    const rect = `x="${left}" y="33.5" width="${(right - left).toFixed(2)}" height="73"`;
    return `<rect ${rect} fill="${ink}"/>` + (BARREL_TINTS[i] ? `<rect ${rect} ${BARREL_TINTS[i]}/>` : "");
  }).join("");
  return (
    `<svg viewBox="0 0 36 60" width="36" height="60" aria-hidden="true">` +
    `<defs><linearGradient id="${cone}" gradientUnits="userSpaceOnUse" x1="23.5" y1="19" x2="11.5" y2="21">` +
    `<stop offset="0" stop-color="#000" stop-opacity=".12"/><stop offset=".4" stop-color="#000" stop-opacity="0"/></linearGradient></defs>` +
    shadow(BALLPOINT_OUTLINE, "rgb(0 0 0 / .2)", 4, 4) +
    strips +
    // The collar between barrel and cone.
    `<rect x="8" y="30" width="19.03" height="3.5" fill="#d6d7db"/>` +
    `<rect x="9.6" y="30" width="2.4" height="3.5" fill="#fff" fill-opacity=".55"/>` +
    `<rect x="22.75" y="30" width="4.28" height="3.5" fill="#000" fill-opacity=".12"/>` +
    `<path d="${BALLPOINT_CONE}" fill="#f1f1f1"/><path d="${BALLPOINT_CONE}" fill="url(#${cone})"/>` +
    `<path d="${BALLPOINT_POINT}" fill="#b4b5bb"/>` +
    `<circle cx="17.5" cy="4.45" r="1.15" fill="${ink}"/>` +
    nightEdge(BALLPOINT_OUTLINE, ink) +
    `</svg>`
  );
}

// ---- Highlighter --------------------------------------------------------------------------

const HIGHLIGHTER_TIP =
  "M11.4922 5.7205C11.4922 5.2902 11.7675 4.90814 12.1756 4.77193L16.1689 3.43934" +
  "C16.8165 3.22323 17.4855 3.70522 17.4855 4.38792V12H11.4922V5.7205Z";
const HIGHLIGHTER_NECK =
  "M9.24747 11.5H19.7525V13.3774C19.7525 19.0605 20.9635 24.6784 23.3049 29.8568L24.5 32.5H4.5" +
  "L5.69508 29.8568C8.03645 24.6784 9.24747 19.0605 9.24747 13.3774V11.5Z";
const HIGHLIGHTER_OUTLINE = `${HIGHLIGHTER_TIP}${HIGHLIGHTER_NECK}M4.5 32.5H24.5V108H4.5Z`;

/** The highlighter: a pale body with its tip and one band in the ink colour. 29 by 63. */
export function highlighterArt(ink: string): string {
  const [face, body, neck, band] = [uid("hl-face"), uid("hl-body"), uid("hl-neck"), uid("hl-band")];
  return (
    `<svg viewBox="0 0 29 63" width="29" height="63" aria-hidden="true">` +
    `<defs>` +
    `<clipPath id="${face}"><rect x="11.4" y="3.3" width="6.1" height="1.9"/></clipPath>` +
    `<linearGradient id="${body}" gradientUnits="userSpaceOnUse" x1="4.5" y1="0" x2="24.5" y2="0">` +
    `<stop offset="0" stop-color="#000" stop-opacity="0"/><stop offset=".53" stop-color="#000" stop-opacity="0"/>` +
    `<stop offset="1" stop-color="#000" stop-opacity=".1"/></linearGradient>` +
    `<linearGradient id="${neck}" gradientUnits="userSpaceOnUse" x1="8.38889" y1="23.5" x2="20.6608" y2="21.5398">` +
    `<stop offset=".112839" stop-color="#000" stop-opacity="0"/><stop offset=".634555" stop-color="#000" stop-opacity="0"/>` +
    `<stop offset="1" stop-color="#000" stop-opacity=".1"/></linearGradient>` +
    `<linearGradient id="${band}" gradientUnits="userSpaceOnUse" x1="4.5" y1="0" x2="24.5" y2="0">` +
    `<stop offset="0" stop-color="#000" stop-opacity="0"/><stop offset=".835" stop-color="#000" stop-opacity=".198"/>` +
    `<stop offset="1" stop-color="#000" stop-opacity=".154"/></linearGradient>` +
    `</defs>` +
    shadow(HIGHLIGHTER_OUTLINE, "rgb(0 0 0 / .25)", 2, 4) +
    `<path d="${HIGHLIGHTER_TIP}" fill="${ink}"/>` +
    // The tip's upper face sits in a little shade.
    `<path d="${HIGHLIGHTER_TIP}" fill="#000" fill-opacity=".2" clip-path="url(#${face})"/>` +
    `<rect x="4.5" y="32.5" width="20" height="75.5" fill="#f3f3f3"/>` +
    `<rect x="4.5" y="32.5" width="20" height="75.5" fill="url(#${body})"/>` +
    `<path d="${HIGHLIGHTER_NECK}" fill="#fafafa"/><path d="${HIGHLIGHTER_NECK}" fill="url(#${neck})"/>` +
    `<rect x="4.5" y="37" width="20" height="8" fill="${ink}"/>` +
    `<rect x="4.5" y="37" width="20" height="8" fill="url(#${band})"/>` +
    `</svg>`
  );
}

// ---- Eraser -------------------------------------------------------------------------------

const ERASER_LEFT =
  "M16.5 16.5H11H9.37046C8.79521 16.5 8.29403 16.8921 8.15566 17.4505L8.14174 17.5067" +
  "C7.93847 18.3269 7.27583 18.9534 6.44553 19.1105C5.89708 19.2142 5.5 19.6934 5.5 20.2516" +
  "V21.75V27.5V39V61.5H16.5V16.5Z";
const ERASER_RIGHT =
  "M27.5 16.5H33H34.6295C35.2048 16.5 35.706 16.8921 35.8443 17.4505L35.8583 17.5067" +
  "C36.0615 18.3269 36.7242 18.9534 37.5545 19.1105C38.1029 19.2142 38.5 19.6934 38.5 20.2516" +
  "V21.75V27.5V39V61.5H27.5V16.5Z";
const ERASER_MIDDLE = "M16.5 16.5H27.5V61.5H16.5Z";
const ERASER_SLEEVE_SHADOW = "M4 60H40V22C40 18.6863 37.3137 16 34 16H10C6.68629 16 4 18.6863 4 22V60Z";

/** The eraser: pale rubber in a sleeve of three stripes. 44 by 49. */
export function eraserArt(): string {
  const [darken, lighten] = [uid("eraser-darken"), uid("eraser-lighten")];
  const gradients =
    `<linearGradient id="${darken}" gradientUnits="userSpaceOnUse" x1="0" y1="16" x2="0" y2="62"><stop offset="0" stop-color="#000" stop-opacity="0"/><stop offset="1" stop-color="#000" stop-opacity=".2"/></linearGradient>` +
    `<linearGradient id="${lighten}" gradientUnits="userSpaceOnUse" x1="0" y1="16" x2="0" y2="62"><stop offset="0" stop-color="#fff" stop-opacity=".2"/><stop offset="1" stop-color="#fff" stop-opacity="0"/></linearGradient>`;
  return (
    `<svg viewBox="0 0 44 49" width="44" height="49" aria-hidden="true">` +
    `<defs>${gradients}</defs>` +
    shadow(roundRectPath(6, 2, 38, 61, 5.75), "rgb(66 65 73 / .18)", 2, 4) +
    `<path d="${roundRectPath(6, 2, 38, 61, 5.75)}" fill="#f1f1f1"/>` +
    `<path d="${roundRectPath(6.5, 2.5, 37.5, 60.5, 5.25)}" fill="none" stroke="#e3e2e4"/>` +
    shadow(roundRectPath(32.75, 4.45, 36.2, 22.85, 1.725), "rgb(255 255 255 / .78)", 1.15) +
    shadow(ERASER_SLEEVE_SHADOW, "rgb(52 52 52 / .22)", 2) +
    `<path d="${ERASER_LEFT}" fill="#173654"/><path d="${ERASER_LEFT}" fill="url(#${darken})"/>` +
    `<path d="${ERASER_LEFT}" fill="none" stroke="#e7e7e7"/>` +
    `<path d="${ERASER_RIGHT}" fill="#1e96eb"/><path d="${ERASER_RIGHT}" fill="url(#${lighten})"/>` +
    `<path d="${ERASER_RIGHT}" fill="none" stroke="#e7e7e7"/>` +
    `<path d="${ERASER_MIDDLE}" fill="#effaff"/><path d="${ERASER_MIDDLE}" fill="url(#${darken})"/>` +
    `<path d="${ERASER_MIDDLE}" fill="none" stroke="#e7e7e7"/>` +
    `</svg>`
  );
}

// ---- Shapes -------------------------------------------------------------------------------

/** The shapes' own colour, while the shape tool has no background colour chosen. */
export const SHAPE_YELLOW = "#fcd34d";

/** Colours this pale would melt into the white tray, so they get an edge of their own deeper tone. */
const PALE_SHAPE = 0.8;

/** `#rrggbb` mixed toward black by `share`. */
function deeper(css: string, share: number): string {
  const value = parseInt(css.slice(1), 16);
  const part = (shift: number) => Math.round(((value >> shift) & 0xff) * (1 - share));
  return `#${[16, 8, 0].map((shift) => part(shift).toString(16).padStart(2, "0")).join("")}`;
}

/** A shape painted in its fill, with an edge of its own deeper tone when it is pale. */
function paintShape(d: string, fill: string): string {
  const edge = luminance(fill) > PALE_SHAPE ? `<path d="${d}" fill="none" stroke="${deeper(fill, 0.18)}" stroke-width="1.2"/>` : "";
  return `<path class="bt-shape-hit" d="${d}" fill="${fill}"/>${edge}`;
}

/** The three shapes of the tray, each in its own frame: the rounded square, the circle and the triangle. */
export const TRAY_SHAPE_PATHS = {
  rectangle: roundRectPath(0.5, 0.5, 39.5, 39.5, 4.5),
  ellipse: ovalPath(0.5, 0.5, 47.5, 47.5),
  triangle: "M0.8 49.2L31 0.8L61.2 49.2H0.8Z",
} as const;

/** One of the tray's shapes, in its frame, with its soft shadow. */
export function trayShapeArt(kind: keyof typeof TRAY_SHAPE_PATHS, fill: string): string {
  const d = TRAY_SHAPE_PATHS[kind];
  return shadow(d, "rgb(0 0 0 / .2)", 2.5) + paintShape(d, fill);
}

// ---- The text key -------------------------------------------------------------------------

/**
 * The text tool: a key off a keyboard, its letter printed in the colour words
 * will be typed in. It stands in the tray like the pens, its foot below the
 * edge. 40 wide and 52 tall.
 */
export function textKeyArt(ink: string): string {
  const top = uid("key-top");
  const face = roundRectPath(0, 0, 40, 40, 9);
  const side = roundRectPath(0, 5, 40, 45, 9);
  return (
    `<svg viewBox="0 0 40 52" width="40" height="52" overflow="visible" aria-hidden="true">` +
    `<defs><linearGradient id="${top}" x1="0" y1="0" x2="0" y2="40" gradientUnits="userSpaceOnUse">` +
    `<stop offset="0" stop-color="#ffffff"/><stop offset="1" stop-color="#f0f1f4"/></linearGradient></defs>` +
    shadow(side, "rgb(0 0 0 / .18)", 3, 2) +
    // The side of the key, seen below its face.
    `<path d="${side}" fill="#d6d9e0"/>` +
    `<path d="${face}" fill="url(#${top})"/>` +
    `<path d="${face}" fill="none" stroke="#d0d4db"/>` +
    // A capital T, its letter box centred on the key's face as Compose centres a measured line.
    `<text x="20" y="28.7" text-anchor="middle" font-family="'Noto Serif', 'Roboto Serif', ui-serif, Georgia, serif" font-weight="700" font-size="24" fill="${ink}">T</text>` +
    `</svg>`
  );
}

// ---- The print, the link card and the table card -----------------------------------------

const PRINT_EDGE = "#e2e3e6";

/**
 * The picture tool: a photograph printed with a white border, centred on its
 * own origin. 50 by 58.
 */
export function printArt(): string {
  const sky = uid("sky");
  const clip = uid("photo");
  const [width, height, border] = [50, 58, 4.5];
  const [left, top, right, bottom] = [border, border, width - border, height - border * 3];
  const card = roundRectPath(0, 0, width, height, 3);
  const far =
    `M${left} ${bottom - 12}C${left + 10} ${bottom - 24} ${left + 20} ${bottom - 22} ${left + 30} ${bottom - 12}` +
    `L${right} ${bottom - 16}L${right} ${bottom}L${left} ${bottom}Z`;
  const near =
    `M${left} ${bottom - 4}C${left + 16} ${bottom - 14} ${right - 14} ${bottom - 18} ${right} ${bottom - 8}` +
    `L${right} ${bottom}L${left} ${bottom}Z`;
  return (
    `<g transform="translate(${-width / 2} ${-height / 2})">` +
    `<defs><linearGradient id="${sky}" x1="0" y1="${top}" x2="0" y2="${bottom}" gradientUnits="userSpaceOnUse">` +
    `<stop offset="0" stop-color="#8ec2ff"/><stop offset="1" stop-color="#d8ecff"/></linearGradient>` +
    `<clipPath id="${clip}"><rect x="${left}" y="${top}" width="${right - left}" height="${bottom - top}"/></clipPath></defs>` +
    shadow(card, "rgb(0 0 0 / .18)", 2.5, 1.5) +
    `<path d="${card}" fill="#fff"/><path d="${card}" fill="none" stroke="${PRINT_EDGE}"/>` +
    `<g clip-path="url(#${clip})">` +
    `<rect x="${left}" y="${top}" width="${right - left}" height="${bottom - top}" fill="url(#${sky})"/>` +
    `<circle cx="${right - 11}" cy="${top + 11}" r="5.5" fill="#ffd45c"/>` +
    `<path d="${far}" fill="#7ccb97"/><path d="${near}" fill="#4fa672"/>` +
    `</g></g>`
  );
}

/**
 * A link card cut from its sheet: a pale preview with a chain mark on it and
 * two lines of words beneath, centred on its own origin. 52 by 50.
 */
export function linkCardArt(): string {
  const [width, height] = [52, 50];
  const card = roundRectPath(0, 0, width, height, 5);
  const [cx, cy] = [width / 2, (4 + 31) / 2];
  return (
    `<g transform="translate(${-width / 2} ${-height / 2})">` +
    shadow(card, "rgb(0 0 0 / .18)", 2.5, 1.5) +
    `<path d="${card}" fill="#fff"/><path d="${card}" fill="none" stroke="${PRINT_EDGE}"/>` +
    `<rect x="4" y="4" width="${width - 8}" height="27" rx="3" fill="#e4effa"/>` +
    // The chain mark: two rounded links, each through the other, laid along the diagonal.
    `<g transform="rotate(-45 ${cx} ${cy})" fill="none" stroke="#1e7fd0" stroke-width="2.6" stroke-linecap="round">` +
    `<rect x="${cx - 11.5}" y="${cy - 4.25}" width="14" height="8.5" rx="4.25"/>` +
    `<rect x="${cx - 2.5}" y="${cy - 4.25}" width="14" height="8.5" rx="4.25"/>` +
    `</g>` +
    // The words are tonal steps of the card's own blue, not ink: a sketch of a card, not its text.
    `<rect x="5" y="36" width="30" height="3.4" rx="1.7" fill="#9db8d6"/>` +
    `<rect x="5" y="42" width="20" height="3" rx="1.5" fill="#d0ddea"/>` +
    `</g>`
  );
}

/**
 * A table card cut from its sheet: a grid of cells with its heading row
 * shaded, centred on its own origin. 52 by 48.
 */
export function tableCardArt(): string {
  const [width, height] = [52, 48];
  const card = roundRectPath(0, 0, width, height, 5);
  const [left, top, right, bottom] = [5, 5, width - 5, height - 5];
  const columns = 3;
  const rows = 4;
  const cellWidth = (right - left) / columns;
  const cellHeight = (bottom - top) / rows;
  let rules = "";
  for (let column = 1; column < columns; column++) {
    const x = left + cellWidth * column;
    rules += `M${x} ${top}V${bottom}`;
  }
  for (let row = 1; row < rows; row++) {
    const y = top + cellHeight * row;
    rules += `M${left} ${y}H${right}`;
  }
  let words = "";
  for (let column = 0; column < columns; column++) {
    const x = left + cellWidth * column + 3;
    words += `<rect x="${x}" y="${top + cellHeight / 2 - 1.3}" width="${cellWidth - 7}" height="2.6" rx="1.3" fill="#8daed0"/>`;
  }
  return (
    `<g transform="translate(${-width / 2} ${-height / 2})">` +
    shadow(card, "rgb(0 0 0 / .18)", 2.5, 1.5) +
    `<path d="${card}" fill="#fff"/><path d="${card}" fill="none" stroke="${PRINT_EDGE}"/>` +
    // The heading row, shaded, its upper corners rounded to the grid's.
    `<rect x="${left}" y="${top}" width="${right - left}" height="${cellHeight}" rx="2" fill="#dce9f6"/>` +
    `<rect x="${left}" y="${top + 2}" width="${right - left}" height="${cellHeight - 2}" fill="#dce9f6"/>` +
    `<path d="${rules}" stroke="#b4c9dd" fill="none"/>` +
    `<rect x="${left}" y="${top}" width="${right - left}" height="${bottom - top}" rx="2" fill="none" stroke="#b4c9dd"/>` +
    words +
    `</g>`
  );
}

// ---- Paper --------------------------------------------------------------------------------

export type PaperRuling = "blank" | "ruled" | "grid" | "dots" | "cornell";

/**
 * The marks of a page template, small, as the ruling tiles of the paper card
 * show them, filling a sheet `width` by `height`: Android's `drawPattern`.
 */
export function paperPatternArt(ruling: PaperRuling, width: number, height: number, rule: string, margin: string): string {
  const inset = width * 0.14;
  const [left, right, top, bottom] = [inset, width - inset, inset, height - inset];
  const weight = Math.max(width / 34, 0.6);
  const line = (x1: number, y1: number, x2: number, y2: number, color: string, round: boolean) =>
    `<path d="M${x1} ${y1}L${x2} ${y2}" stroke="${color}" stroke-width="${weight}"${round ? ` stroke-linecap="round"` : ""}/>`;
  let marks = "";
  switch (ruling) {
    case "blank":
      break;
    case "ruled": {
      const gap = (bottom - top) / 5;
      for (let n = 1; n <= 5; n++) marks += line(left, top + gap * n - gap / 2, right, top + gap * n - gap / 2, rule, true);
      break;
    }
    case "grid": {
      const cell = (right - left) / 4;
      const rows = Math.floor((bottom - top) / cell);
      const start = top + (bottom - top - rows * cell) / 2;
      for (let c = 0; c <= 4; c++) marks += line(left + cell * c, start, left + cell * c, start + rows * cell, rule, false);
      for (let r = 0; r <= rows; r++) marks += line(left, start + cell * r, right, start + cell * r, rule, false);
      break;
    }
    case "dots": {
      const cell = (right - left) / 3;
      const rows = Math.floor((bottom - top) / cell) + 1;
      const start = top + (bottom - top - (rows - 1) * cell) / 2;
      for (let r = 0; r < rows; r++) {
        for (let c = 0; c < 4; c++) marks += `<circle cx="${left + cell * c}" cy="${start + cell * r}" r="${weight * 1.1}" fill="${rule}"/>`;
      }
      break;
    }
    case "cornell": {
      // As the page itself has it: a title band, the cue column beside the notes, the summary at the foot.
      const head = top + (bottom - top) * 0.16;
      const foot = top + (bottom - top) * 0.76;
      const cue = left + (right - left) * 0.3;
      const gap = (foot - head) / 4;
      for (let n = 1; n <= 3; n++) marks += line(left, head + gap * n, right, head + gap * n, rule, true);
      marks += line(left, foot + gap, right, foot + gap, rule, true);
      marks += line(left, head, right, head, margin, true) + line(cue, head, cue, foot, margin, true) + line(left, foot, right, foot, margin, true);
      break;
    }
  }
  return `<svg viewBox="0 0 ${width} ${height}" width="${width}" height="${height}" aria-hidden="true">${marks}</svg>`;
}
