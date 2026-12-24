import { DEFAULTS, ERASER_RADII, SHAPE_KINDS, colorOf, drawsVectors, eraserRadius, presetOf, setPreset, sizeOf, sizeRange, vectorStyleOf, withColorAt, withSizeAt, type InkPreset, type Tool, type ToolState } from "../app/tools";
import { drawShape } from "../ink/drawShape";
import { ensureFont, fontFamily, onFontLoaded } from "../ink/text";
import type { Affine } from "../model/pageFile";
import { LINE_TYPES, type VectorShape } from "../model/vector";
import { colours, swapPalette } from "./colour";
import { cardHead, iconAction, rule, slider, stepSlider, switchRow, tiles, valuePill } from "./controls";
import { fontButton } from "./fonts";
import { arrowTypeGlyph, shapeGlyph } from "./glyphs";
import { attrs, button, el, type Scope } from "./kit";
import { LINE_TYPE_NAMES, SHAPE_NAMES, backgroundOrNull, vectorOptions } from "./look";

/*
 * Everything that can be set about one tool, on a card that opens above the
 * tray: a picture of what it will draw, its thickness to a fine degree, its
 * colours with the whole palette to swap them from, and whatever is
 * particular to the tool. Android's `ToolPanel.kt`.
 */

export const TOOL_NAMES: Record<Tool, string> = {
  pen: "Pen",
  ballpoint: "Ballpoint",
  highlighter: "Highlighter",
  eraser: "Eraser",
  lasso: "Lasso select",
  shape: "Shapes",
  text: "Text",
  arrow: "Arrows and lines",
  // Never on show: nothing in hand has no key in the tray and no card.
  hand: "Nothing in hand",
};

/** The key that takes each tool up, as the editor listens for it, and the one that puts down whatever is held. */
export const TOOL_KEYS: Record<Tool, string> = {
  pen: "P",
  ballpoint: "B",
  highlighter: "H",
  eraser: "E",
  lasso: "L",
  shape: "R",
  text: "T",
  arrow: "A",
  hand: "V",
};

/** What the tools' cards can change, and how. */
export interface PanelContext {
  readonly tools: ToolState;
  edit(change: (tools: ToolState) => void): void;
  clearPage(): void;
}

/** How many CSS pixels one page point is drawn as in a preview: about what it measures on a page at rest. */
const POINT_IN_PX = 1.35;
const PREVIEW_WIDTH = 292;
const PREVIEW_HEIGHT = 80;
/** What the text tool's card writes to show its size and colour. */
const TEXT_SAMPLE = "Aa Bb Cc";
/** The same hand-drawn wobble every time the card shows the shape tool's sample. */
const SAMPLE_SEED = 20_241_209;

/** The card of one tool's settings. `onDismiss` shuts it. */
export function toolPanel(scope: Scope, tool: Tool, context: PanelContext, onDismiss: () => void): HTMLElement {
  const { tools } = context;
  const card = el("div", "bt-sheet bt-tool-panel");
  attrs(card, { role: "dialog", "aria-label": TOOL_NAMES[tool] });
  card.append(cardHead(TOOL_NAMES[tool], onDismiss));
  if (tool === "eraser") {
    card.append(
      preview(scope, (ctx) => {
        const radius = eraserRadius(tools) * POINT_IN_PX;
        const style = getComputedStyle(card);
        ctx.beginPath();
        ctx.arc(PREVIEW_WIDTH / 2, PREVIEW_HEIGHT / 2, radius, 0, Math.PI * 2);
        ctx.fillStyle = style.getPropertyValue("--tone-accent-soft").trim() || "#dde8ff";
        ctx.fill();
        ctx.lineWidth = 2;
        ctx.strokeStyle = style.getPropertyValue("--tone-accent").trim() || "#2f6fed";
        ctx.stroke();
      }),
      el(
        "div",
        "bt-row",
        el("div", "bt-label bt-grow", "Size"),
        stepSlider(scope, ERASER_RADII.map((_, index) => `Eraser size ${index + 1}`), () => tools.eraserIndex, (index) => context.edit((now) => (now.eraserIndex = index))),
      ),
      switchRow(scope, "Erase the whole stroke", () => tools.eraserMode === "stroke", (whole) => context.edit((now) => (now.eraserMode = whole ? "stroke" : "precise"))),
      rule(),
      (() => {
        const clear = button("bt-danger-action", null, "Clear this page");
        clear.addEventListener("click", () => {
          context.clearPage();
          onDismiss();
        });
        return clear;
      })(),
    );
    return card;
  }
  if (presetOf(tools, tool) === null) return card;
  const preset = () => presetOf(tools, tool)!;
  const editPreset = (change: (preset: InkPreset) => InkPreset) =>
    context.edit((now) => setPreset(now, tool, change(presetOf(now, tool)!)));

  card.append(preview(scope, (ctx, redraw) => (drawsVectors(tool) ? drawVectorSample(ctx, tools, tool) : drawSample(ctx, tools, tool, redraw))));
  if (tool === "text") {
    card.append(
      el("div", "bt-label", "Font"),
      fontButton(scope, () => tools.textFont, (id) => context.edit((now) => (now.textFont = id)), false),
    );
  }
  if (tool === "shape") {
    card.append(
      tiles(scope, {
        choices: SHAPE_KINDS,
        picked: () => tools.shapeKind,
        label: (kind) => SHAPE_NAMES[kind],
        glyph: (kind) => shapeGlyph(kind, backgroundOrNull(tools.shapeLook)),
        width: 42,
        onPick: (kind) => context.edit((now) => (now.shapeKind = kind)),
      }),
    );
  }
  if (tool === "arrow") {
    card.append(
      el("div", "bt-label", "Arrow type"),
      tiles(scope, {
        choices: LINE_TYPES,
        picked: () => tools.arrowType,
        label: (type) => LINE_TYPE_NAMES[type],
        glyph: arrowTypeGlyph,
        onPick: (type) => context.edit((now) => (now.arrowType = type)),
      }),
    );
  }
  // Shapes and arrows come in three widths, chosen with the rest of their look.
  if (!drawsVectors(tool)) {
    card.append(
      thickness(scope, {
        label: tool === "text" ? "Letter size" : "Thickness",
        whole: tool === "text",
        value: () => sizeOf(preset()),
        range: sizeRange(tool),
        onChange: (size) => editPreset((now) => withSizeAt(now, now.sizeIndex, size)),
      }),
    );
  }
  const palette = tool === "highlighter" ? DEFAULTS.HIGHLIGHT_PALETTE : DEFAULTS.PALETTE;
  card.append(
    rule(),
    colours(scope, {
      label: drawsVectors(tool) ? "Stroke" : "Colour",
      colors: () => preset().colors,
      picked: () => preset().colorIndex,
      palette: () => palette,
      onPick: (index) => editPreset((now) => ({ ...now, colorIndex: index })),
      onSwap: (argb) => editPreset((now) => withColorAt(now, now.colorIndex, argb)),
      // A shape's look comes first; the whole palette waits at the end of its card.
      withPalette: !drawsVectors(tool),
    }),
  );
  if (drawsVectors(tool)) {
    card.append(
      rule(),
      vectorOptions(scope, tools, tool, (change) => context.edit(change)),
      rule(),
      swapPalette(scope, () => colorOf(preset()), DEFAULTS.PALETTE, (argb) => editPreset((now) => withColorAt(now, now.colorIndex, argb))),
    );
  }
  return card;
}

/** Thickness to a fine degree: its figure, and a slider with a step down and a step up at its ends. */
function thickness(
  scope: Scope,
  options: { label: string; whole: boolean; value: () => number; range: { min: number; max: number }; onChange: (value: number) => void },
): HTMLElement {
  const { min, max } = options.range;
  const step = (max - min) / 40;
  const clamp = (value: number) => Math.min(Math.max(value, min), max);
  const thinner = iconAction("minus", options.whole ? "Smaller letters" : "Thinner", () => options.onChange(clamp(options.value() - step)));
  const thicker = iconAction("plus", options.whole ? "Larger letters" : "Thicker", () => options.onChange(clamp(options.value() + step)));
  scope.watch(() => {
    thinner.disabled = options.value() <= min;
    thicker.disabled = options.value() >= max;
  });
  return el(
    "div",
    "bt-thickness",
    el("div", "bt-row", el("div", "bt-label bt-grow", options.label), valuePill(scope, () => options.value().toFixed(options.whole ? 0 : 1))),
    el(
      "div",
      "bt-row",
      thinner,
      el("div", "bt-slider-room", slider(scope, { label: options.label, min, max, value: options.value, onChange: options.onChange })),
      thicker,
    ),
  );
}

/**
 * A window onto dotted paper, in which the tool shows what it will do. It is
 * white paper by night too: inks are chosen for paper, and a black line on
 * the dark card would not be seen.
 */
function preview(scope: Scope, draw: (ctx: CanvasRenderingContext2D, redraw: () => void) => void): HTMLElement {
  const canvas = el("canvas", "bt-preview-canvas");
  const box = el("div", "bt-preview", canvas);
  const paint = () => {
    const ratio = Math.max(1, devicePixelRatio || 1);
    canvas.width = Math.round(PREVIEW_WIDTH * ratio);
    canvas.height = Math.round(PREVIEW_HEIGHT * ratio);
    const ctx = canvas.getContext("2d");
    if (!ctx) return;
    ctx.setTransform(ratio, 0, 0, ratio, 0, 0);
    ctx.clearRect(0, 0, PREVIEW_WIDTH, PREVIEW_HEIGHT);
    const pitch = 22;
    ctx.fillStyle = "#dadce2";
    for (let y = pitch / 2; y < PREVIEW_HEIGHT; y += pitch) {
      for (let x = pitch / 2; x < PREVIEW_WIDTH; x += pitch) {
        ctx.beginPath();
        ctx.arc(x, y, 1.1, 0, Math.PI * 2);
        ctx.fill();
      }
    }
    draw(ctx, paint);
  };
  // Drawn once the card is in the page, so its colours can be read from it.
  queueMicrotask(paint);
  scope.watch(paint);
  return box;
}

function rgb(argb: number, alpha = 1): string {
  return `rgb(${(argb >>> 16) & 0xff} ${(argb >>> 8) & 0xff} ${argb & 0xff} / ${alpha})`;
}

/** The line a pen, a ballpoint or a highlighter draws, or words for the text tool. */
function drawSample(ctx: CanvasRenderingContext2D, tools: ToolState, tool: Tool, redraw: () => void): void {
  const preset = presetOf(tools, tool)!;
  const color = colorOf(preset);
  const [width, height] = [PREVIEW_WIDTH, PREVIEW_HEIGHT];
  if (tool === "text") {
    // Words at the size, in the colour and in the font they will be typed, as large as the window allows.
    ensureFont(tools.textFont);
    onceFontLoads(redraw);
    const size = Math.min(sizeOf(preset) * POINT_IN_PX, height * 0.62);
    ctx.font = `400 ${size}px ${fontFamily(tools.textFont)}`;
    ctx.fillStyle = rgb(color);
    const metrics = ctx.measureText(TEXT_SAMPLE);
    const drawn = Math.min(metrics.width, width * 0.9);
    const ascent = metrics.fontBoundingBoxAscent ?? size * 0.93;
    const descent = metrics.fontBoundingBoxDescent ?? size * 0.24;
    ctx.fillText(TEXT_SAMPLE, (width - drawn) / 2, height / 2 + (ascent - descent) / 2);
    return;
  }
  const weight = sizeOf(preset) * POINT_IN_PX;
  const [left, right, mid, swing] = [width * 0.2, width * 0.8, height / 2, height * 0.26];
  const span = right - left;
  ctx.beginPath();
  ctx.moveTo(left, mid + swing * 0.5);
  ctx.bezierCurveTo(left + span * 0.3, mid - swing * 1.6, left + span * 0.5, mid - swing * 1.2, left + span * 0.62, mid + swing * 0.6);
  ctx.bezierCurveTo(left + span * 0.7, mid + swing * 1.5, left + span * 0.86, mid + swing * 0.9, right, mid);
  const highlighter = tool === "highlighter";
  ctx.strokeStyle = rgb(color, highlighter ? 0.55 : 1);
  ctx.lineWidth = weight;
  ctx.lineCap = highlighter ? "butt" : "round";
  ctx.lineJoin = "round";
  ctx.stroke();
}

const fontWaiters = new Set<() => void>();
let fontsWatched = false;

/** Draws the text sample again once its font has arrived. */
function onceFontLoads(redraw: () => void): void {
  if (!fontsWatched) {
    fontsWatched = true;
    onFontLoaded(() => {
      const waiting = [...fontWaiters];
      fontWaiters.clear();
      for (const waiter of waiting) waiter();
    });
  }
  fontWaiters.add(redraw);
}

/**
 * What the shape or arrow tool will draw, in its true sketched look, fitted
 * to the window: Android's `drawVectorSample`, a drag across a frame 300 by 80.
 */
export function vectorSample(tools: ToolState, tool: "shape" | "arrow"): { shape: VectorShape; transform: Affine } {
  const style = vectorStyleOf(tools, tool);
  const line = tool === "arrow" || tools.shapeKind === "line" || tools.shapeKind === "arrow";
  if (line) {
    const elbow = tool === "arrow" && tools.arrowType === "elbow";
    const [x0, y0, x1, y1] = [60, elbow ? 18 : 52, 240, elbow ? 62 : 28];
    const ends =
      tool === "arrow"
        ? { lineType: tools.arrowType, startHead: tools.arrowStart, endHead: tools.arrowEnd }
        : { lineType: "straight" as const, startHead: "none" as const, endHead: tools.shapeKind === "arrow" ? ("arrow" as const) : ("none" as const) };
    const [dx, dy] = [x1 - x0, y1 - y0];
    let points = [0, 0, dx, dy];
    if (ends.lineType === "curved") {
      // A curved line starts out gently bowed, to the left of the way it was drawn.
      const length = Math.max(Math.hypot(dx, dy), 1e-3);
      const bow = length * 0.2;
      points = [0, 0, dx / 2 + (dy / length) * bow, dy / 2 - (dx / length) * bow, dx, dy];
    }
    return { shape: { kind: "line", style, seed: SAMPLE_SEED, width: 0, height: 0, points, ...ends }, transform: [1, 0, 0, 1, x0, y0] };
  }
  const kind = tools.shapeKind === "ellipse" || tools.shapeKind === "triangle" || tools.shapeKind === "diamond" ? tools.shapeKind : "rectangle";
  return {
    shape: { kind, style, seed: SAMPLE_SEED, width: 90, height: 56, points: [], lineType: "straight", startHead: "none", endHead: "none" },
    transform: [1, 0, 0, 1, 105, 12],
  };
}

function drawVectorSample(ctx: CanvasRenderingContext2D, tools: ToolState, tool: "shape" | "arrow"): void {
  const unit = Math.min(PREVIEW_WIDTH / 300, PREVIEW_HEIGHT / 80);
  const sample = vectorSample(tools, tool);
  ctx.save();
  ctx.translate((PREVIEW_WIDTH - 300 * unit) / 2, (PREVIEW_HEIGHT - 80 * unit) / 2);
  ctx.scale(unit, unit);
  drawShape(ctx, sample.shape, sample.transform);
  ctx.restore();
}
