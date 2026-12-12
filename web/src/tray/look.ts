import { DEFAULTS, presetOf, setPreset, type ShapeKind, type ToolState } from "../app/tools";
import { LINE_HEADS, LINE_TYPES, STROKE_STYLES, hasFill, type FillStyle, type LineHead, type LineType, type StrokeStyle, type VectorKind, type VectorStyle } from "../model/vector";
import { anyColour, anyColourDot, colourDot, colourPicker } from "./colour";
import { section, slider, swatch, tiles, valuePill } from "./controls";
import { arrowTypeGlyph, edgesGlyph, fillGlyph, headGlyph, shapeGlyph, sloppinessGlyph, strokeStyleGlyph, widthGlyph } from "./glyphs";
import { attrs, button, css, el, Scope, shown } from "./kit";

/*
 * How a shape or a line looks, what a whiteboard offers, set out the way the
 * rest of the app's cards are: Android's `VectorOptions.kt`. Each choice is a
 * small drawing of itself; the chosen one sits on the accent's tint. Used by
 * the tools' cards, for what they draw next, and by the selection bar's, for
 * what is drawn.
 */

/** One change made on the options. */
export type LookEdit =
  | { readonly kind: "background"; readonly argb: number }
  | { readonly kind: "fill"; readonly fill: FillStyle }
  | { readonly kind: "width"; readonly width: number }
  | { readonly kind: "line"; readonly style: StrokeStyle }
  | { readonly kind: "sloppiness"; readonly roughness: number }
  | { readonly kind: "edges"; readonly round: boolean }
  | { readonly kind: "opacity"; readonly opacity: number }
  | { readonly kind: "startHead"; readonly head: LineHead }
  | { readonly kind: "endHead"; readonly head: LineHead };

/** One change to the look of shapes and lines already drawn: Android's `StyleEdit`. */
export type StyleEdit =
  | LookEdit
  | { readonly kind: "stroke"; readonly argb: number }
  /** Another kind of shape in the same box. */
  | { readonly kind: "shape"; readonly shape: Exclude<VectorKind, "line"> }
  /** Another kind of line between the same ends. */
  | { readonly kind: "type"; readonly type: LineType };

/**
 * How a shape or a line looks, as the options show it: the values, and which
 * of the options apply. `widthIndex` is -1 when no width offered is the one in use.
 */
export interface LookState {
  readonly look: VectorStyle;
  readonly widths: readonly number[];
  readonly widthIndex: number;
  /** Arrowheads apply: lines are among what is set. */
  readonly lines: boolean;
  /** Backgrounds apply: shapes are among what is set. */
  readonly boxes: boolean;
  /** Edges apply: shapes with corners are among what is set. */
  readonly roundable: boolean;
  readonly startHead: LineHead | null;
  readonly endHead: LineHead | null;
}

/** The look of the shapes and lines selected, as Android's `SelectionLook`. What they do not share is null. */
export interface SelectionLook {
  readonly style: VectorStyle;
  readonly lines: boolean;
  readonly boxes: boolean;
  readonly roundable: boolean;
  /** The kind of shape, when every one selected is a shape of the same kind. */
  readonly kind: VectorKind | null;
  /** The kind of line, when every one selected is a line of the same kind. */
  readonly lineType: LineType | null;
  readonly startHead: LineHead | null;
  readonly endHead: LineHead | null;
}

export const WIDTH_NAMES = ["Thin", "Bold", "Extra bold"];
export const STROKE_STYLE_NAMES: Record<StrokeStyle, string> = { solid: "Solid", dashed: "Dashed", dotted: "Dotted" };
export const SLOPPINESS_NAMES = ["Architect", "Artist", "Cartoonist"];
export const FILL_NAMES: Record<FillStyle, string> = { hachure: "Hachure", "cross-hatch": "Cross-hatch", solid: "Solid" };
export const HEAD_NAMES: Record<LineHead, string> = { none: "None", arrow: "Arrow", triangle: "Triangle", dot: "Dot", bar: "Bar" };
export const LINE_TYPE_NAMES: Record<LineType, string> = { straight: "Straight arrow", curved: "Curved arrow", elbow: "Elbow arrow" };
export const SHAPE_NAMES: Record<ShapeKind, string> = {
  line: "Line",
  arrow: "Arrow",
  rectangle: "Rectangle",
  ellipse: "Ellipse",
  triangle: "Triangle",
  diamond: "Diamond",
};

/** The background new or chosen shapes are filled with, or null for none. */
export function backgroundOrNull(look: VectorStyle): string | null {
  return hasFill(look) ? css(look.fillColor) : null;
}

/** The shapes that have corners to round. */
const ROUNDABLE: readonly ShapeKind[] = ["rectangle", "diamond", "triangle"];

/** A background swatch; the first stands for none, and shows the paper through. */
function backgroundDot(scope: Scope, argb: number, picked: () => boolean, label: string, onClick: () => void): HTMLButtonElement {
  const fill = el("span", argb === 0 ? "bt-bg-fill bt-bg-none" : "bt-bg-fill");
  if (argb !== 0) fill.style.background = css(argb);
  const node = button("bt-bg-dot", label, fill, el("span", "bt-bg-ring"));
  attrs(node, { role: "radio" });
  node.addEventListener("click", onClick);
  scope.watch(() => {
    attrs(node, { "aria-checked": String(picked()) });
  });
  return node;
}

/** A row of arrowheads to choose, at one end of a line. */
function headRow(scope: Scope, label: string, picked: () => LineHead | null, atStart: boolean, onPick: (head: LineHead) => void): HTMLElement {
  return el(
    "div",
    "bt-head-row",
    el("span", "bt-head-label", label),
    tiles(scope, {
      choices: LINE_HEADS,
      picked,
      label: (head) => HEAD_NAMES[head],
      glyph: (head) => headGlyph(head, atStart),
      width: 40,
      onPick,
    }),
  );
}

/**
 * The options of a shape's or a line's look: Android's `LookOptions`. What
 * applies follows what is set, so a card for lines offers heads and a card
 * for shapes their background.
 */
export function lookOptions(scope: Scope, state: () => LookState, onEdit: (edit: LookEdit) => void): HTMLElement {
  let anyBackground = false;
  const look = () => state().look;
  const box = el("div", "bt-look");

  box.append(
    shown(scope, () => state().lines, (inner) =>
      section(
        "Arrowheads",
        el(
          "div",
          "bt-head-rows",
          headRow(inner, "Start", () => state().startHead, true, (head) => onEdit({ kind: "startHead", head })),
          headRow(inner, "End", () => state().endHead, false, (head) => onEdit({ kind: "endHead", head })),
        ),
      ),
    ),
    shown(scope, () => state().boxes, (inner) => {
      const row = el("div", "bt-bg-row");
      attrs(row, { role: "radiogroup" });
      DEFAULTS.BACKGROUNDS.forEach((argb, index) =>
        row.append(
          backgroundDot(
            inner,
            argb,
            () => look().fillColor === argb || (argb === 0 && !hasFill(look())),
            argb === 0 ? "No background" : `Background ${index}`,
            () => onEdit({ kind: "background", argb }),
          ),
        ),
      );
      row.append(
        anyColourDot(
          inner,
          () => look().fillColor,
          () => !hasFill(look()) || DEFAULTS.BACKGROUNDS.includes(look().fillColor),
          () => anyBackground,
          () => {
            anyBackground = !anyBackground;
            scope.refresh();
          },
          30,
        ),
      );
      const fill = shown(inner, () => hasFill(look()), (filled) =>
        section(
          "Fill",
          tiles(filled, {
            choices: ["hachure", "cross-hatch", "solid"] as const,
            picked: () => look().fillStyle,
            label: (choice) => FILL_NAMES[choice],
            glyph: (choice) => fillGlyph(choice, css(look().fillColor)),
            onPick: (fill) => onEdit({ kind: "fill", fill }),
          }),
        ),
      );
      const background = section(
        "Background",
        row,
        shown(inner, () => anyBackground, (picker) =>
          colourPicker(picker, () => (hasFill(look()) ? look().fillColor : DEFAULTS.BACKGROUNDS[3]!), (argb) => onEdit({ kind: "background", argb })),
        ),
      );
      return el("div", "bt-contents", background, fill);
    }),
    section(
      "Stroke width",
      tiles(scope, {
        choices: [0, 1, 2],
        picked: () => (state().widthIndex >= 0 ? state().widthIndex : null),
        label: (index) => WIDTH_NAMES[index] ?? "",
        glyph: widthGlyph,
        onPick: (index) => onEdit({ kind: "width", width: state().widths[index]! }),
      }),
    ),
    section(
      "Stroke style",
      tiles(scope, {
        choices: STROKE_STYLES,
        picked: () => look().strokeStyle,
        label: (style) => STROKE_STYLE_NAMES[style],
        glyph: strokeStyleGlyph,
        onPick: (style) => onEdit({ kind: "line", style }),
      }),
    ),
    section(
      "Sloppiness",
      tiles(scope, {
        choices: [0, 1, 2],
        picked: () => look().roughness,
        label: (roughness) => SLOPPINESS_NAMES[roughness] ?? "",
        glyph: sloppinessGlyph,
        onPick: (roughness) => onEdit({ kind: "sloppiness", roughness }),
      }),
    ),
    shown(scope, () => state().roundable, (inner) =>
      section(
        "Edges",
        tiles(inner, {
          choices: [false, true],
          picked: () => look().roundEdges,
          label: (round) => (round ? "Round" : "Sharp"),
          glyph: edgesGlyph,
          onPick: (round) => onEdit({ kind: "edges", round }),
        }),
      ),
    ),
    el(
      "div",
      "bt-opacity",
      el("div", "bt-row", el("div", "bt-label bt-grow", "Opacity"), valuePill(scope, () => String(look().opacity))),
      slider(scope, {
        label: "Opacity",
        min: 0,
        max: 100,
        whole: true,
        value: () => look().opacity,
        onChange: (opacity) => onEdit({ kind: "opacity", opacity: Math.round(opacity) }),
      }),
    ),
  );
  return box;
}

/** The style with one change made; changes to the width and the heads are not the style's and leave it alone. */
export function withLookEdit(look: VectorStyle, edit: LookEdit): VectorStyle {
  switch (edit.kind) {
    case "background":
      return { ...look, fillColor: edit.argb };
    case "fill":
      return { ...look, fillStyle: edit.fill };
    case "width":
      return { ...look, strokeWidth: edit.width };
    case "line":
      return { ...look, strokeStyle: edit.style };
    case "sloppiness":
      return { ...look, roughness: edit.roughness };
    case "edges":
      return { ...look, roundEdges: edit.round };
    case "opacity":
      return { ...look, opacity: edit.opacity };
    default:
      return look;
  }
}

/** Makes one change from the options to what the shape tool or the arrow tool draws next. */
export function editToolLook(tools: ToolState, tool: "shape" | "arrow", edit: LookEdit): void {
  if (edit.kind === "width") {
    const preset = presetOf(tools, tool)!;
    const index = preset.sizes.indexOf(edit.width);
    if (index >= 0) setPreset(tools, tool, { ...preset, sizeIndex: index });
  } else if (edit.kind === "startHead") {
    tools.arrowStart = edit.head;
  } else if (edit.kind === "endHead") {
    tools.arrowEnd = edit.head;
  } else if (tool === "arrow") {
    tools.arrowLook = withLookEdit(tools.arrowLook, edit);
  } else {
    tools.shapeLook = withLookEdit(tools.shapeLook, edit);
  }
}

/** The look of what the shape tool or the arrow tool draws next: Android's `VectorOptions`. */
export function vectorOptions(scope: Scope, tools: ToolState, tool: "shape" | "arrow", edit: (change: (tools: ToolState) => void) => void): HTMLElement {
  return lookOptions(
    scope,
    () => {
      const preset = presetOf(tools, tool)!;
      return {
        look: { ...(tool === "arrow" ? tools.arrowLook : tools.shapeLook) },
        widths: preset.sizes,
        widthIndex: preset.sizeIndex,
        lines: tool === "arrow",
        boxes: tool === "shape",
        roundable: tool === "shape" && ROUNDABLE.includes(tools.shapeKind),
        startHead: tools.arrowStart,
        endHead: tools.arrowEnd,
      };
    },
    (change) => edit((now) => editToolLook(now, tool, change)),
  );
}

// ---- For the selection bar --------------------------------------------------------------

/** The shapes a shape can be changed into, with the tool's drawing and name for each. */
const BOX_SHAPES = ["rectangle", "diamond", "ellipse", "triangle"] as const;

/** A card's content the editor can show and keep showing what is selected now. */
export interface CardContent<T> {
  readonly element: HTMLElement;
  /** Shows what is selected now. */
  update(value: T): void;
  /** Takes the card down. */
  dispose(): void;
}

/**
 * The look of the shapes and lines selected, to change in place: the same
 * options as their tools offer, with the kind of shape or line first. What
 * the selected ones do not share is shown with nothing picked. Android's
 * `SelectionStyle`; the editor puts it in its own card.
 */
export function selectionStyleCard(look: SelectionLook, onEdit: (edit: StyleEdit) => void): CardContent<SelectionLook> {
  const scope = new Scope();
  let current = look;
  const element = el("div", "bt-tray-card bt-selection-style");
  element.append(
    shown(scope, () => current.boxes && !current.lines, (inner) =>
      section(
        "Shape",
        tiles(inner, {
          choices: BOX_SHAPES,
          picked: () => (current.kind === null || current.kind === "line" ? null : current.kind),
          label: (kind) => SHAPE_NAMES[kind],
          glyph: (kind) => shapeGlyph(kind, backgroundOrNull(current.style)),
          width: 52,
          onPick: (shape) => onEdit({ kind: "shape", shape }),
        }),
      ),
    ),
    shown(scope, () => current.lines && !current.boxes, (inner) =>
      section(
        "Arrow type",
        tiles(inner, {
          choices: LINE_TYPES,
          picked: () => current.lineType,
          label: (type) => LINE_TYPE_NAMES[type],
          glyph: arrowTypeGlyph,
          onPick: (type) => onEdit({ kind: "type", type }),
        }),
      ),
    ),
    section(
      "Stroke",
      (() => {
        const inks = DEFAULTS.PEN.colors;
        const rows = el("div", "bt-dot-rows");
        attrs(rows, { role: "radiogroup" });
        for (let at = 0; at < inks.length; at += 5) {
          rows.append(
            el(
              "div",
              "bt-dot-row",
              ...inks.slice(at, at + 5).map((argb, column) =>
                colourDot(scope, () => argb, () => argb === current.style.strokeColor, `Colour ${at + column + 1}`, () => onEdit({ kind: "stroke", argb }), 28),
              ),
            ),
          );
        }
        return el(
          "div",
          "bt-colours",
          rows,
          anyColour(scope, () => current.style.strokeColor, () => inks.includes(current.style.strokeColor), (argb) => onEdit({ kind: "stroke", argb }), 24),
        );
      })(),
    ),
    lookOptions(
      scope,
      () => ({
        look: current.style,
        widths: DEFAULTS.VECTOR_WIDTHS,
        widthIndex: DEFAULTS.VECTOR_WIDTHS.indexOf(current.style.strokeWidth),
        lines: current.lines,
        boxes: current.boxes,
        roundable: current.roundable,
        startHead: current.startHead,
        endHead: current.endHead,
      }),
      onEdit,
    ),
  );
  return {
    element,
    update(look) {
      current = look;
      scope.refresh();
    },
    dispose: () => scope.dispose(),
  };
}

/**
 * The colours a selection can be recoloured in, five to a row, and any
 * colour at all: the card of the selection bar's colour button. A pick is
 * given to `onChoose`.
 */
export function colourCard(onChoose: (argb: number) => void, palette: readonly number[] = DEFAULTS.PALETTE): CardContent<void> {
  const scope = new Scope();
  const grid = el("div", "bt-swatch-grid");
  for (let at = 0; at < palette.length; at += 5) {
    grid.append(
      el(
        "div",
        "bt-swatch-row",
        ...palette.slice(at, at + 5).map((argb, column) => swatch(css(argb), () => false, `Colour ${at + column + 1}`, () => onChoose(argb), scope)),
      ),
    );
  }
  const element = el(
    "div",
    "bt-tray-card bt-selection-colours",
    el("div", "bt-section-note", "Choose a colour"),
    grid,
    el("div", "bt-selection-any", anyColour(scope, () => DEFAULTS.INK_BLUE, () => true, onChoose, 22)),
  );
  return { element, update: () => scope.refresh(), dispose: () => scope.dispose() };
}

/**
 * The fills a selected shape can take: none, the five washes the shape tool
 * offers, then the whole palette and any colour at all. Android's `FillCard`.
 */
export function fillCard(look: VectorStyle | null, onFill: (argb: number) => void): CardContent<VectorStyle | null> {
  const scope = new Scope();
  let current = look && hasFill(look) ? look.fillColor : null;
  const element = el("div", "bt-tray-card bt-selection-colours");
  const none = el(
    "div",
    "bt-swatch-none",
    swatch("var(--tone-surface)", () => current === null, "No fill", () => onFill(0), scope, 24, true),
    el("span", "bt-value-text", "No fill"),
  );
  const washes = el(
    "div",
    "bt-swatch-row",
    ...DEFAULTS.BACKGROUNDS.slice(1).map((argb, index) => swatch(css(argb), () => current === argb, `Fill ${index + 1}`, () => onFill(argb), scope)),
  );
  const grid = el("div", "bt-swatch-grid");
  const palette = DEFAULTS.PALETTE;
  for (let at = 0; at < palette.length; at += 5) {
    grid.append(
      el(
        "div",
        "bt-swatch-row",
        ...palette.slice(at, at + 5).map((argb, column) => swatch(css(argb), () => current === argb, `Palette colour ${at + column + 1}`, () => onFill(argb), scope)),
      ),
    );
  }
  element.append(
    el("div", "bt-section-note", "Fill"),
    none,
    washes,
    grid,
    el(
      "div",
      "bt-selection-any",
      anyColour(
        scope,
        () => current ?? DEFAULTS.BACKGROUNDS[3]!,
        () => current === null || DEFAULTS.BACKGROUNDS.includes(current) || palette.includes(current),
        onFill,
        22,
      ),
    ),
  );
  return {
    element,
    update(look) {
      current = look && hasFill(look) ? look.fillColor : null;
      scope.refresh();
    },
    dispose: () => scope.dispose(),
  };
}
