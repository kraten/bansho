import type { ShapeKind } from "../app/tools";
import type { FillStyle, LineHead, LineType, StrokeStyle } from "../model/vector";

/*
 * The small drawings of each choice, as Android draws them in
 * `VectorOptions.kt` (on a square 24 units across) and `ToolTray.kt` (the
 * shapes, on a square 20 units across). Lines are in the current colour, so
 * a chosen tile can turn them blue.
 */

const n = (value: number) => String(Math.round(value * 1000) / 1000);

function svg24(body: string): string {
  return `<svg class="bt-glyph" viewBox="0 0 24 24" aria-hidden="true">${body}</svg>`;
}

function stroke(d: string, width: number, extra = ""): string {
  return `<path d="${d}" fill="none" stroke="currentColor" stroke-width="${n(width)}" stroke-linecap="round" stroke-linejoin="round"${extra}/>`;
}

/**
 * Each shape as a line drawing on a 20 unit square. With a `fill`, the closed
 * shapes are filled with it, as the shapes they stand for will be.
 */
export function shapeGlyph(kind: ShapeKind, fill: string | null = null): string {
  const outline: Record<ShapeKind, string> = {
    line: "M3.5 16.5L16.5 3.5",
    arrow: "M3.5 16.5L16 4M9.5 3.75H16.25V10.5",
    rectangle: "M4.25 4.75H15.75A1.5 1.5 0 0 1 17.25 6.25V13.75A1.5 1.5 0 0 1 15.75 15.25H4.25A1.5 1.5 0 0 1 2.75 13.75V6.25A1.5 1.5 0 0 1 4.25 4.75Z",
    ellipse: "M2.5 10A7.5 5.75 0 1 0 17.5 10A7.5 5.75 0 1 0 2.5 10Z",
    triangle: "M10 3.5L17.25 16L2.75 16Z",
    diamond: "M10 2.75L17.25 10L10 17.25L2.75 10Z",
  };
  const d = outline[kind];
  const filled = fill && kind !== "line" && kind !== "arrow" ? `<path d="${d}" fill="${fill}"/>` : "";
  return `<svg class="bt-glyph" viewBox="0 0 20 20" aria-hidden="true">${filled}${stroke(d, 1.5)}</svg>`;
}

/** An open arrowhead at the tip, pointing at `degrees` (0 is right, -90 is up). */
function arrowHead(x: number, y: number, degrees: number): string {
  let d = "";
  for (const side of [-1, 1]) {
    const angle = ((degrees + 180 + side * 38) * Math.PI) / 180;
    d += `M${n(x)} ${n(y)}L${n(x + 4.6 * Math.cos(angle))} ${n(y + 4.6 * Math.sin(angle))}`;
  }
  return stroke(d, 1.7);
}

/** The three kinds of arrow: straight, curved and elbowed, each pointing up and to the right. */
export function arrowTypeGlyph(type: LineType): string {
  switch (type) {
    case "straight":
      return svg24(stroke("M5.5 18.5L18 6", 1.7) + arrowHead(18, 6, -45));
    case "curved":
      return svg24(stroke("M5.5 19C6 11 11 7 18.5 7", 1.7) + arrowHead(18.5, 7, 0));
    case "elbow":
      return svg24(stroke("M5 18.5L11.5 18.5L11.5 7L18.5 7", 1.7) + arrowHead(18.5, 7, 0));
  }
}

/** Thin, bold and extra bold: a short line of each weight. */
export function widthGlyph(index: number): string {
  const weight = index === 0 ? 1.2 : index === 1 ? 2.4 : 4;
  return svg24(stroke("M5 12L19 12", weight));
}

export function strokeStyleGlyph(style: StrokeStyle): string {
  const dash = style === "dashed" ? ` stroke-dasharray="3.6 2.6"` : style === "dotted" ? ` stroke-dasharray="0.01 2.6"` : "";
  return svg24(stroke("M4.5 12L19.5 12", 2, dash));
}

/** A short scribble: once for a steady hand, a looser one for an artist, doubled for a cartoonist. */
export function sloppinessGlyph(roughness: number): string {
  const wave = (dy: number, swing: number, tilt: number) => {
    let d = `M4 ${n(15 + dy)}`;
    for (let i = 1; i <= 24; i++) {
      const t = i / 24;
      d += `L${n(4 + 16 * t)} ${n(15 + dy - 6 * t * tilt + swing * Math.sin(t * Math.PI * 2))}`;
    }
    return d;
  };
  if (roughness === 0) return svg24(stroke(wave(0, 1.6, 0.4), 1.6));
  if (roughness === 1) return svg24(stroke(wave(0, 3, 0.5), 2));
  return svg24(stroke(wave(-1.4, 3, 0.5), 1.6) + stroke(wave(1.2, 2.6, 0.62), 1.6));
}

/** A corner of a box drawn in dots, and its edge: square or rounded. */
export function edgesGlyph(round: boolean): string {
  const dots = `<rect x="5" y="5" width="14" height="14" fill="none" stroke="currentColor" stroke-width="1.2" stroke-linecap="round" stroke-dasharray="0.01 2.4"/>`;
  const corner = round ? "M5 19L5 10Q5 5 10 5L19 5" : "M5 19L5 5L19 5";
  return svg24(dots + stroke(corner, 2));
}

/** `#rrggbb` mixed toward black by `share`, as Compose's `lerp(colour, Black, share)`. */
export function towardBlack(css: string, share: number): string {
  const value = parseInt(css.slice(1, 7), 16);
  const part = (shift: number) => Math.round(((value >> shift) & 0xff) * (1 - share));
  return `#${[16, 8, 0].map((shift) => part(shift).toString(16).padStart(2, "0")).join("")}`;
}

let fillSerial = 0;

/**
 * A way of filling, drawn in the `background` colour it will fill with: solid,
 * or lines of it a shade deeper, so pale washes still show on the tile.
 */
export function fillGlyph(fill: FillStyle, background: string): string {
  const box = "M7.5 5H16.5A2.5 2.5 0 0 1 19 7.5V16.5A2.5 2.5 0 0 1 16.5 19H7.5A2.5 2.5 0 0 1 5 16.5V7.5A2.5 2.5 0 0 1 7.5 5Z";
  let inside: string;
  if (fill === "solid") {
    inside = `<path d="${box}" fill="${background}"/>`;
  } else {
    fillSerial += 1;
    const clip = `bt-fill-${fillSerial}`;
    let d = "";
    for (let x = -24; x < 24; x += 4.2) {
      d += `M${n(x)} 24L${n(x + 24)} 0`;
      if (fill === "cross-hatch") d += `M${n(x)} 0L${n(x + 24)} 24`;
    }
    inside =
      `<clipPath id="${clip}"><path d="${box}"/></clipPath>` +
      `<path d="${d}" stroke="${towardBlack(background, 0.22)}" stroke-width="1.4" fill="none" clip-path="url(#${clip})"/>`;
  }
  return svg24(inside + stroke(box, 1.4));
}

/** A short line with the head at its start or its end. */
export function headGlyph(head: LineHead, atStart: boolean): string {
  const tipX = atStart ? 4.5 : 19.5;
  const tailX = atStart ? 19.5 : 4.5;
  const back = atStart ? 1 : -1;
  if (head === "none") {
    const c = tipX - back * 1.5;
    const r = 1.8;
    return svg24(
      stroke(`M${n(c)} 12L${n(tailX)} 12`, 1.6, ` stroke-opacity=".55"`) +
        stroke(`M${n(c - r)} ${n(12 - r)}L${n(c + r)} ${n(12 + r)}M${n(c - r)} ${n(12 + r)}L${n(c + r)} ${n(12 - r)}`, 1.3),
    );
  }
  const shaft = stroke(`M${n(tipX)} 12L${n(tailX)} 12`, 1.6);
  switch (head) {
    case "arrow":
      return svg24(shaft + stroke(`M${n(tipX)} 12L${n(tipX + back * 5)} 8M${n(tipX)} 12L${n(tipX + back * 5)} 16`, 1.6));
    case "triangle":
      return svg24(shaft + `<path d="M${n(tipX)} 12L${n(tipX + back * 6)} 8.2L${n(tipX + back * 6)} 15.8Z" fill="currentColor"/>`);
    case "dot":
      return svg24(shaft + `<circle cx="${n(tipX + back * 1.5)}" cy="12" r="2.8" fill="currentColor"/>`);
    case "bar":
      return svg24(shaft + stroke(`M${n(tipX)} 7.5L${n(tipX)} 16.5`, 1.6));
  }
}
