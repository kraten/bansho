/**
 * The family of mark a stroke makes, by the name the linked-folder format
 * uses (`docs/spec/folder-format.md`). The same as Android's `BrushKind`.
 *
 * - `pen`: pressure-sensitive, thin when light, full width when pressed.
 * - `ballpoint`: one width all the way, like a fineliner.
 * - `highlighter`: a wide see-through marker.
 */
export type BrushKind = "pen" | "ballpoint" | "highlighter";

export const BRUSH_KINDS: readonly BrushKind[] = ["pen", "ballpoint", "highlighter"];

/** Everything needed, together with the samples, to redraw a stroke. */
export interface BrushSpec {
  readonly kind: BrushKind;
  /**
   * Opaque sRGB colour as `0xAARRGGBB`, an unsigned 32-bit number. A
   * highlighter's translucency belongs to its kind, not to the stored colour.
   */
  readonly colorArgb: number;
  /** Full stroke width in page points at full pressure. */
  readonly size: number;
}

export const MIN_BRUSH_SIZE = 0.3;
export const MAX_BRUSH_SIZE = 40;

/** A brush, its colour made opaque. */
export function brushSpec(kind: BrushKind, colorArgb: number, size: number): BrushSpec {
  if (!(size > 0) || !Number.isFinite(size)) throw new Error("brush size must be a positive number");
  return { kind, colorArgb: (colorArgb | 0xff000000) >>> 0, size };
}

/**
 * How wide one sample of a stroke is drawn, as a share of the brush's size.
 * The pen narrows as it is pressed more lightly, and a pen with no pressure
 * (a finger or a mouse) is drawn as a medium press. The same rule as the
 * iPhone and iPad app's, so a stroke keeps its weight between them.
 */
export function widthFactor(kind: BrushKind, pressure: number | null): number {
  if (kind !== "pen") return 1;
  const p = Math.min(Math.max(pressure ?? 0.5, 0), 1);
  return 0.25 + 0.75 * Math.sqrt(p);
}

/** `0xAARRGGBB` as CSS `rgb()`; the alpha is dropped, as stored colours are opaque. */
export function cssColor(argb: number): string {
  return `rgb(${(argb >>> 16) & 0xff} ${(argb >>> 8) & 0xff} ${argb & 0xff})`;
}
