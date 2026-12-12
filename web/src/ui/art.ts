/*
 * The pencil, highlighter and eraser drawings in this file are adapted from
 * the edgeless toolbar of AFFiNE (https://github.com/toeverything/AFFiNE),
 * Copyright (c) 2022-present TOEVERYTHING PTE. LTD. and its affiliates, used
 * under the MIT licence. See THIRD_PARTY_NOTICES.md. The ballpoint was drawn
 * for Bansho to sit beside them. They are the same drawings as the Android
 * tray's (`android/app/.../ui/editor/tray/TrayArt.kt`), as SVG.
 */

/** Inks darker than this get a faint light edge on the dark tray, so they do not sink into it. */
const DARK_INK = 0.25;
/** Inks paler than this get a faint dark edge on the light tray, so a white pen does not melt into it. */
const PALE_INK = 0.75;

function luminance(css: string): number {
  const match = /^#([0-9a-f]{6})$/i.exec(css);
  if (!match) return 1;
  const value = parseInt(match[1]!, 16);
  const channel = (shift: number) => {
    const c = ((value >> shift) & 0xff) / 255;
    return c <= 0.03928 ? c / 12.92 : ((c + 0.055) / 1.055) ** 2.4;
  };
  return 0.2126 * channel(16) + 0.7152 * channel(8) + 0.0722 * channel(0);
}

/** A soft shadow under a shape, as the Android art casts it: a blurred copy, moved down. */
function shadow(id: string, d: string, color: string, deviation: number, dy: number): string {
  return (
    `<filter id="${id}" x="-60%" y="-60%" width="220%" height="220%"><feGaussianBlur stdDeviation="${deviation}"/></filter>` +
    `<path d="${d}" fill="${color}" filter="url(#${id})" transform="translate(0 ${dy})"/>`
  );
}

/** The edge a pen gets where its ink would vanish into the tray: by night for a dark ink, by day for a pale one. */
function inkEdge(d: string, ink: string): string {
  const light = luminance(ink);
  if (light <= DARK_INK) return `<path class="night-edge" d="${d}" fill="none" stroke="#fff" stroke-opacity=".3"/>`;
  if (light >= PALE_INK) return `<path class="day-edge" d="${d}" fill="none" stroke="#000" stroke-opacity=".16"/>`;
  return "";
}

const BARREL_TINTS = [`fill="#fff" fill-opacity=".1"`, "", `fill="#000" fill-opacity=".1"`, `fill="#000" fill-opacity=".2"`];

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
  const strips = PENCIL_STRIPS.map(
    (d, i) => `<path d="${d}" fill="${ink}"/>` + (BARREL_TINTS[i] ? `<path d="${d}" ${BARREL_TINTS[i]}/>` : ""),
  ).join("");
  return (
    `<svg viewBox="0 0 36 60" width="36" height="60" aria-hidden="true">` +
    `<defs><linearGradient id="pencil-cone" gradientUnits="userSpaceOnUse" x1="22.1949" y1="19.2552" x2="11.0983" y2="21.5941">` +
    `<stop offset="0" stop-color="#000" stop-opacity=".1"/><stop offset=".3125" stop-color="#000" stop-opacity="0"/></linearGradient></defs>` +
    shadow("pencil-shadow", PENCIL_OUTLINE, "rgb(0 0 0 / .2)", 4, 4) +
    strips +
    `<path d="${PENCIL_CONE}" fill="#f1f1f1"/><path d="${PENCIL_CONE}" fill="url(#pencil-cone)"/>` +
    `<path d="${PENCIL_LEAD}" fill="${ink}"/>` +
    inkEdge(PENCIL_OUTLINE, ink) +
    `</svg>`
  );
}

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
  const strips = BALLPOINT_STRIPS.map(([left, right], i) => {
    const rect = `x="${left}" y="33.5" width="${(right - left).toFixed(2)}" height="73"`;
    return `<rect ${rect} fill="${ink}"/>` + (BARREL_TINTS[i] ? `<rect ${rect} ${BARREL_TINTS[i]}/>` : "");
  }).join("");
  return (
    `<svg viewBox="0 0 36 60" width="36" height="60" aria-hidden="true">` +
    `<defs><linearGradient id="ballpoint-cone" gradientUnits="userSpaceOnUse" x1="23.5" y1="19" x2="11.5" y2="21">` +
    `<stop offset="0" stop-color="#000" stop-opacity=".12"/><stop offset=".4" stop-color="#000" stop-opacity="0"/></linearGradient></defs>` +
    shadow("ballpoint-shadow", BALLPOINT_OUTLINE, "rgb(0 0 0 / .2)", 4, 4) +
    strips +
    // The collar between barrel and cone.
    `<rect x="8" y="30" width="19.03" height="3.5" fill="#d6d7db"/>` +
    `<rect x="9.6" y="30" width="2.4" height="3.5" fill="#fff" fill-opacity=".55"/>` +
    `<rect x="22.75" y="30" width="4.28" height="3.5" fill="#000" fill-opacity=".12"/>` +
    `<path d="${BALLPOINT_CONE}" fill="#f1f1f1"/><path d="${BALLPOINT_CONE}" fill="url(#ballpoint-cone)"/>` +
    `<path d="${BALLPOINT_POINT}" fill="#b4b5bb"/>` +
    `<circle cx="17.5" cy="4.45" r="1.15" fill="${ink}"/>` +
    inkEdge(BALLPOINT_OUTLINE, ink) +
    `</svg>`
  );
}

const HIGHLIGHTER_TIP =
  "M11.4922 5.7205C11.4922 5.2902 11.7675 4.90814 12.1756 4.77193L16.1689 3.43934" +
  "C16.8165 3.22323 17.4855 3.70522 17.4855 4.38792V12H11.4922V5.7205Z";
const HIGHLIGHTER_NECK =
  "M9.24747 11.5H19.7525V13.3774C19.7525 19.0605 20.9635 24.6784 23.3049 29.8568L24.5 32.5H4.5" +
  "L5.69508 29.8568C8.03645 24.6784 9.24747 19.0605 9.24747 13.3774V11.5Z";
const HIGHLIGHTER_OUTLINE = `${HIGHLIGHTER_TIP}${HIGHLIGHTER_NECK}M4.5 32.5H24.5V108H4.5Z`;

/** The highlighter: a pale body with its tip and one band in the ink colour. 29 by 63. */
export function highlighterArt(ink: string): string {
  return (
    `<svg viewBox="0 0 29 63" width="29" height="63" aria-hidden="true">` +
    `<defs>` +
    `<clipPath id="highlighter-tip-face"><rect x="11.4" y="3.3" width="6.1" height="1.9"/></clipPath>` +
    `<linearGradient id="highlighter-body" gradientUnits="userSpaceOnUse" x1="4.5" y1="0" x2="24.5" y2="0">` +
    `<stop offset="0" stop-color="#000" stop-opacity="0"/><stop offset=".53" stop-color="#000" stop-opacity="0"/>` +
    `<stop offset="1" stop-color="#000" stop-opacity=".1"/></linearGradient>` +
    `<linearGradient id="highlighter-neck" gradientUnits="userSpaceOnUse" x1="8.38889" y1="23.5" x2="20.6608" y2="21.5398">` +
    `<stop offset=".112839" stop-color="#000" stop-opacity="0"/><stop offset=".634555" stop-color="#000" stop-opacity="0"/>` +
    `<stop offset="1" stop-color="#000" stop-opacity=".1"/></linearGradient>` +
    `<linearGradient id="highlighter-band" gradientUnits="userSpaceOnUse" x1="4.5" y1="0" x2="24.5" y2="0">` +
    `<stop offset="0" stop-color="#000" stop-opacity="0"/><stop offset=".835" stop-color="#000" stop-opacity=".198"/>` +
    `<stop offset="1" stop-color="#000" stop-opacity=".154"/></linearGradient>` +
    `</defs>` +
    shadow("highlighter-shadow", HIGHLIGHTER_OUTLINE, "rgb(0 0 0 / .25)", 2, 4) +
    `<path d="${HIGHLIGHTER_TIP}" fill="${ink}"/>` +
    // The tip's upper face sits in a little shade.
    `<path d="${HIGHLIGHTER_TIP}" fill="#000" fill-opacity=".2" clip-path="url(#highlighter-tip-face)"/>` +
    `<rect x="4.5" y="32.5" width="20" height="75.5" fill="#f3f3f3"/>` +
    `<rect x="4.5" y="32.5" width="20" height="75.5" fill="url(#highlighter-body)"/>` +
    `<path d="${HIGHLIGHTER_NECK}" fill="#fafafa"/><path d="${HIGHLIGHTER_NECK}" fill="url(#highlighter-neck)"/>` +
    `<rect x="4.5" y="37" width="20" height="8" fill="${ink}"/>` +
    `<rect x="4.5" y="37" width="20" height="8" fill="url(#highlighter-band)"/>` +
    `</svg>`
  );
}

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
  const darken = `<linearGradient id="eraser-darken" gradientUnits="userSpaceOnUse" x1="0" y1="16" x2="0" y2="62"><stop offset="0" stop-color="#000" stop-opacity="0"/><stop offset="1" stop-color="#000" stop-opacity=".2"/></linearGradient>`;
  const lighten = `<linearGradient id="eraser-lighten" gradientUnits="userSpaceOnUse" x1="0" y1="16" x2="0" y2="62"><stop offset="0" stop-color="#fff" stop-opacity=".2"/><stop offset="1" stop-color="#fff" stop-opacity="0"/></linearGradient>`;
  return (
    `<svg viewBox="0 0 44 49" width="44" height="49" aria-hidden="true">` +
    `<defs>${darken}${lighten}</defs>` +
    shadow("eraser-shadow", "M11.75 2H32.25A5.75 5.75 0 0 1 38 7.75V55.25A5.75 5.75 0 0 1 32.25 61H11.75A5.75 5.75 0 0 1 6 55.25V7.75A5.75 5.75 0 0 1 11.75 2Z", "rgb(66 65 73 / .18)", 2, 4) +
    `<rect x="6" y="2" width="32" height="59" rx="5.75" fill="#f1f1f1"/>` +
    `<rect x="6.5" y="2.5" width="31" height="58" rx="5.25" fill="none" stroke="#e3e2e4"/>` +
    shadow("eraser-gleam", "M34.475 4.45H34.475A1.725 1.725 0 0 1 36.2 6.175V21.125A1.725 1.725 0 0 1 34.475 22.85A1.725 1.725 0 0 1 32.75 21.125V6.175A1.725 1.725 0 0 1 34.475 4.45Z", "rgb(255 255 255 / .78)", 1.15, 0) +
    shadow("eraser-sleeve", ERASER_SLEEVE_SHADOW, "rgb(52 52 52 / .22)", 2, 0) +
    `<path d="${ERASER_LEFT}" fill="#173654"/><path d="${ERASER_LEFT}" fill="url(#eraser-darken)"/>` +
    `<path d="${ERASER_LEFT}" fill="none" stroke="#e7e7e7"/>` +
    `<path d="${ERASER_RIGHT}" fill="#1e96eb"/><path d="${ERASER_RIGHT}" fill="url(#eraser-lighten)"/>` +
    `<path d="${ERASER_RIGHT}" fill="none" stroke="#e7e7e7"/>` +
    `<path d="${ERASER_MIDDLE}" fill="#effaff"/><path d="${ERASER_MIDDLE}" fill="url(#eraser-darken)"/>` +
    `<path d="${ERASER_MIDDLE}" fill="none" stroke="#e7e7e7"/>` +
    `</svg>`
  );
}

// ---- Shapes, words and arrows: the slots past the eraser --------------------------------

/** The tray's shapes are painted in the background new shapes will have, or their own yellow. */
export const SHAPE_YELLOW = "#FCD34D";

/** Colours this pale would melt into the white tray, so they get an edge of their own deeper tone. */
function shapeEdge(d: string, fill: string): string {
  return luminance(fill) > 0.8 ? `<path d="${d}" fill="none" stroke="#000" stroke-opacity=".18" stroke-width="1.2"/>` : "";
}

/** The three shapes of the slot, as Android's `ShapeStand` places them, counted from the middle of the slot. */
export const SHAPE_STAND = [
  { kind: "rectangle", rise: 8, x: -29, y: -16, d: "M5 0.5H35A4.5 4.5 0 0 1 39.5 5V35A4.5 4.5 0 0 1 35 39.5H5A4.5 4.5 0 0 1 0.5 35V5A4.5 4.5 0 0 1 5 0.5Z" },
  { kind: "ellipse", rise: 16, x: -44, y: 5, d: "M0.5 24A23.5 23.5 0 1 0 47.5 24A23.5 23.5 0 1 0 0.5 24Z" },
  { kind: "triangle", rise: 18, x: -13, y: -2, d: "M0.8 49.2L31 0.8L61.2 49.2H0.8Z" },
] as const;

/**
 * The shape tool: a rounded square behind, a circle and a triangle in front,
 * standing in the tray with their feet below its edge. Each rises on its own
 * when it is pointed at or in hand, and is the one taken up when pressed.
 * Drawn in a frame 96 wide and 64 tall, centred on the slot.
 */
export function shapesArt(fill: string): string {
  const parts = SHAPE_STAND.map(
    (shape) =>
      `<g class="shape" data-shape="${shape.kind}" data-rise="${shape.rise}" transform="translate(${shape.x} ${shape.y})">` +
      `<g class="shape-body">` +
      shadow(`tray-shape-${shape.kind}`, shape.d, "rgba(0,0,0,.2)", 2, 0) +
      `<path d="${shape.d}" fill="${fill}"/>` +
      shapeEdge(shape.d, fill) +
      `</g></g>`,
  ).join("");
  return `<svg viewBox="-48 -32 96 64" aria-hidden="true">${parts}</svg>`;
}

/**
 * The text tool: a key off a keyboard, its letter printed in the colour
 * words will be typed in. It stands in the tray like the pens, its foot
 * below the edge. Drawn 40 wide and 52 tall.
 */
export function textKeyArt(ink: string): string {
  const face = "M9 0H31A9 9 0 0 1 40 9V31A9 9 0 0 1 31 40H9A9 9 0 0 1 0 31V9A9 9 0 0 1 9 0Z";
  return (
    `<svg viewBox="0 0 40 52" aria-hidden="true">` +
    `<defs><linearGradient id="tray-key-top" x1="0" y1="0" x2="0" y2="40" gradientUnits="userSpaceOnUse">` +
    `<stop offset="0" stop-color="#FFFFFF"/><stop offset="1" stop-color="#F0F1F4"/></linearGradient></defs>` +
    shadow("tray-key-shadow", face, "rgba(0,0,0,.18)", 2.5, 7) +
    `<path d="${face}" fill="#D6D9E0" transform="translate(0 5)"/>` +
    `<path d="${face}" fill="url(#tray-key-top)"/>` +
    `<path d="${face}" fill="none" stroke="#D0D4DB"/>` +
    // A capital T, its cap height centred on the key's face.
    `<text x="20" y="28.6" text-anchor="middle" font-family="ui-serif, 'New York', Georgia, serif" font-weight="700" font-size="24" fill="${ink}">T</text>` +
    inkEdgeText(ink) +
    `</svg>`
  );
}

/** A white letter on the white key would vanish: it gets a faint dark outline instead. */
function inkEdgeText(ink: string): string {
  if (luminance(ink) < PALE_INK) return "";
  return `<text x="20" y="28.6" text-anchor="middle" font-family="ui-serif, 'New York', Georgia, serif" font-weight="700" font-size="24" fill="none" stroke="#000" stroke-opacity=".25" stroke-width=".8">T</text>`;
}

/**
 * The arrow tool: a card leaning in the tray with a hand-drawn arrow
 * sweeping up across it, in the colour arrows will be drawn in. Drawn 46
 * wide and 56 tall.
 */
export function arrowCardArt(ink: string): string {
  const card = "M10 4H38A6 6 0 0 1 44 10V48A6 6 0 0 1 38 54H10A6 6 0 0 1 4 48V10A6 6 0 0 1 10 4Z";
  const arrow = "M12.5 41C15.5 29 22.5 20.5 34 15.5M25.5 13.5L34 15.5L30.5 23.5";
  return (
    `<svg viewBox="0 0 48 58" aria-hidden="true"><g transform="rotate(-5 24 29)">` +
    shadow("tray-card-shadow", card, "rgba(0,0,0,.18)", 2.5, 2) +
    `<path d="${card}" fill="#FFFFFF"/>` +
    `<path d="${card}" fill="none" stroke="#E2E3E6"/>` +
    `<path d="${arrow}" fill="none" stroke="${ink}" stroke-width="3.4" stroke-linecap="round" stroke-linejoin="round"/>` +
    (luminance(ink) >= PALE_INK
      ? `<path d="${arrow}" fill="none" stroke="#000" stroke-opacity=".16" stroke-width="4.4" stroke-linecap="round" stroke-linejoin="round"/><path d="${arrow}" fill="none" stroke="${ink}" stroke-width="3.4" stroke-linecap="round" stroke-linejoin="round"/>`
      : "") +
    `</g></svg>`
  );
}
