import {
  BACKGROUNDS,
  ERASER_RADII,
  SHAPE_KINDS,
  colorOf,
  hexColor,
  type InkPreset,
  type ShapeKind,
  type Tool,
  type ToolState,
  type VectorLook,
} from "../app/tools";
import { TEXT_FONTS, ensureFont, type FontGroup } from "../ink/text";
import { FILL_STYLES, LINE_HEADS, LINE_TYPES, STROKE_STYLES } from "../model/vector";
import { SHAPE_YELLOW, arrowCardArt, ballpointArt, eraserArt, highlighterArt, pencilArt, shapesArt, textKeyArt } from "./art";
import { h, svg } from "./dom";
import { ICONS } from "./icons";
import {
  CORNER_MARKS,
  ERASE_PRECISE_MARK,
  ERASE_WHOLE_MARK,
  FILL_STYLE_MARKS,
  LINE_TYPE_MARKS,
  NO_FILL_MARK,
  ROUGHNESS_MARKS,
  SHAPE_MARKS,
  STROKE_STYLE_MARKS,
  headMark,
  widthMark,
} from "./optionIcons";

type TrayTool = Exclude<Tool, "lasso">;

export const TOOL_NAMES: Record<Tool, string> = {
  pen: "Pen",
  ballpoint: "Ballpoint",
  highlighter: "Highlighter",
  eraser: "Eraser",
  lasso: "Lasso",
  shape: "Shapes",
  text: "Text",
  arrow: "Arrows and lines",
};

/** The key that takes each tool up, as the tray's titles show it. */
export const TOOL_KEYS: Record<Tool, string> = {
  pen: "P",
  ballpoint: "B",
  highlighter: "H",
  eraser: "E",
  lasso: "L",
  shape: "R",
  text: "T",
  arrow: "A",
};

const INK_NAMES = ["Red", "Orange", "Yellow", "Green", "Blue", "Purple", "Magenta", "Grey", "Black", "White"];
const HIGHLIGHT_NAMES = ["Coral", "Amber", "Yellow", "Green", "Sky", "Lilac", "Pink", "Slate", "Lime", "Mint"];
const SIZE_NAMES = ["Finest", "Fine", "Medium", "Bold", "Bolder", "Boldest"];
const WIDTH_NAMES = ["Thin", "Bold", "Extra bold"];
const LETTER_NAMES = ["Small", "Normal", "Large", "Larger", "Heading", "Title"];
const ERASER_NAMES = ["Small eraser", "Medium eraser", "Large eraser"];
const BACKGROUND_NAMES = ["No background", "Rose wash", "Mint wash", "Sky wash", "Butter wash", "Lilac wash"];
const SHAPE_NAMES: Record<ShapeKind, string> = { rectangle: "Rectangle", diamond: "Diamond", ellipse: "Ellipse", triangle: "Triangle" };
const STROKE_STYLE_NAMES = { solid: "Solid outline", dashed: "Dashed outline", dotted: "Dotted outline" } as const;
const FILL_STYLE_NAMES = { solid: "Even fill", hachure: "Shaded fill", "cross-hatch": "Cross-hatched fill" } as const;
const ROUGHNESS_NAMES = ["Drawn with a ruler", "A steady hand", "A quick hand"];
const LINE_TYPE_NAMES = { straight: "Straight", curved: "Curved", elbow: "Elbow" } as const;
const HEAD_NAMES = { none: "no head", arrow: "an arrow", triangle: "a triangle", dot: "a dot", bar: "a bar" } as const;
const FONT_GROUP_NAMES: Record<FontGroup, string> = {
  sans: "Sans serif",
  serif: "Serif",
  mono: "Monospace",
  handwriting: "Handwriting",
  display: "Display",
};

/** Each drawing's own frame, in its own units, and the slot it stands in. */
const ART_SIZE: Record<TrayTool, { width: number; height: number; slot: number }> = {
  pen: { width: 36, height: 60, slot: 36 },
  ballpoint: { width: 36, height: 60, slot: 36 },
  highlighter: { width: 29, height: 63, slot: 36 },
  eraser: { width: 44, height: 49, slot: 49 },
  shape: { width: 96, height: 64, slot: 96 },
  text: { width: 40, height: 52, slot: 48 },
  arrow: { width: 48, height: 58, slot: 52 },
};

const TRAY_TOOLS: readonly TrayTool[] = ["pen", "ballpoint", "highlighter", "eraser", "shape", "text", "arrow"];

/**
 * The tray at the foot of the page: the pens and the eraser stand in it with
 * only their working ends showing, each drawn in the ink it holds, then the
 * shapes, a key for typing and a card for arrows. The one in hand stands up;
 * the rest sit low. The options of the tool in hand stand on the tray's
 * upper edge: its inks and widths, and for shapes, arrows and words a second
 * row with how they look.
 */
export class Tray {
  readonly element: HTMLElement;
  private readonly strip: HTMLElement;
  private readonly slots = new Map<TrayTool, HTMLButtonElement>();
  private stripFor: Tool | null = null;

  constructor(
    private readonly tools: ToolState,
    private readonly changed: () => void,
  ) {
    this.strip = h("div", { class: "strip", role: "toolbar", "aria-label": "Options" });
    const tray = h("div", { class: "tray", role: "radiogroup", "aria-label": "Tools" });
    for (const tool of TRAY_TOOLS) {
      const size = ART_SIZE[tool];
      const slot = h("button", {
        class: `tool tool-${tool}`,
        type: "button",
        role: "radio",
        "aria-label": TOOL_NAMES[tool],
        title: `${TOOL_NAMES[tool]} (${TOOL_KEYS[tool]})`,
        style: `--slot:${size.slot};--art-w:${size.width};--art-h:${size.height}`,
      });
      slot.addEventListener("click", (event) => {
        // A shape pressed straight from the stand is the one drawn next.
        const shape = (event.target as Element | null)?.closest?.("[data-shape]")?.getAttribute("data-shape");
        if (tool === "shape" && shape && SHAPE_KINDS.includes(shape as ShapeKind)) this.tools.shapeKind = shape as ShapeKind;
        this.pick(tool);
      });
      if (tool === "shape") {
        // The shape pointed at comes in front of the others, as it rises.
        slot.addEventListener("pointerover", (event) => {
          const shape = (event.target as Element | null)?.closest?.(".shape");
          if (shape && shape.parentNode && shape !== shape.parentNode.lastChild) shape.parentNode.append(shape);
        });
      }
      this.slots.set(tool, slot);
      tray.append(slot);
    }
    this.element = h("div", { class: "dock" }, this.strip, tray);
    this.render();
  }

  /** Takes up a tool, from the tray, the bar or a key. */
  pick(tool: Tool): void {
    this.tools.tool = tool;
    this.render();
    this.changed();
  }

  /** Shows the tools as they are now, after something else changed them. */
  refresh(): void {
    this.render();
  }

  private render(): void {
    for (const [tool, slot] of this.slots) {
      slot.setAttribute("aria-checked", String(this.tools.tool === tool));
      const art = this.art(tool);
      if (slot.dataset.art !== art) {
        slot.dataset.art = art;
        slot.replaceChildren(h("span", { class: "art" }, svg(art)));
      }
      if (tool === "shape") {
        for (const shape of slot.querySelectorAll(".shape")) {
          const inUse = this.tools.tool === "shape" && shape.getAttribute("data-shape") === this.tools.shapeKind;
          shape.classList.toggle("in-use", inUse);
          if (inUse && shape.parentNode) shape.parentNode.append(shape);
        }
      }
    }
    this.renderStrip();
  }

  private art(tool: TrayTool): string {
    switch (tool) {
      case "pen":
        return pencilArt(hexColor(colorOf(this.tools.pen)));
      case "ballpoint":
        return ballpointArt(hexColor(colorOf(this.tools.ballpoint)));
      case "highlighter":
        return highlighterArt(hexColor(colorOf(this.tools.highlighter)));
      case "eraser":
        return eraserArt();
      case "shape": {
        const fill = this.tools.shapeLook.fillColor;
        return shapesArt(fill >>> 24 !== 0 ? hexColor(fill) : SHAPE_YELLOW);
      }
      case "text":
        return textKeyArt(hexColor(colorOf(this.tools.text)));
      case "arrow":
        return arrowCardArt(hexColor(colorOf(this.tools.arrow)));
    }
  }

  private renderStrip(): void {
    const tool = this.tools.tool;
    const rows: HTMLElement[][] = [];
    switch (tool) {
      case "lasso":
        break;
      case "eraser":
        rows.push([
          this.option("Erase whole strokes", this.tools.eraserMode === "stroke", "glyph", () => {
            this.tools.eraserMode = "stroke";
          }, glyph(ERASE_WHOLE_MARK)),
          this.option("Erase only what it passes over", this.tools.eraserMode === "precise", "glyph", () => {
            this.tools.eraserMode = "precise";
          }, glyph(ERASE_PRECISE_MARK)),
          gap(),
          ...ERASER_RADII.map((radius, i) =>
            this.option(ERASER_NAMES[i]!, this.tools.eraserIndex === i, "size", () => {
              this.tools.eraserIndex = i;
            }, h("span", { class: "ring", style: `--d:${8 + radius * 0.8}px` })),
          ),
        ]);
        break;
      case "pen":
      case "ballpoint":
      case "highlighter":
        rows.push([...this.inks(this.tools[tool], tool === "highlighter" ? HIGHLIGHT_NAMES : INK_NAMES), gap(), ...this.dots(this.tools[tool], SIZE_NAMES)]);
        break;
      case "shape":
        rows.push([
          ...this.inks(this.tools.shape, INK_NAMES),
          gap(),
          ...this.widths(this.tools.shape),
          gap(),
          ...SHAPE_KINDS.map((kind) =>
            this.option(SHAPE_NAMES[kind], this.tools.shapeKind === kind, "glyph", () => {
              this.tools.shapeKind = kind;
            }, glyph(SHAPE_MARKS[kind])),
          ),
        ]);
        rows.push(this.lookRow(this.tools.shapeLook, true));
        break;
      case "arrow":
        rows.push([...this.inks(this.tools.arrow, INK_NAMES), gap(), ...this.widths(this.tools.arrow)]);
        rows.push([
          ...LINE_TYPES.map((type) =>
            this.option(LINE_TYPE_NAMES[type], this.tools.arrowType === type, "glyph", () => {
              this.tools.arrowType = type;
            }, glyph(LINE_TYPE_MARKS[type])),
          ),
          gap(),
          ...LINE_HEADS.map((head) =>
            this.option(`Start with ${HEAD_NAMES[head]}`, this.tools.arrowStart === head, "glyph", () => {
              this.tools.arrowStart = head;
            }, glyph(headMark(head, true))),
          ),
          gap(),
          ...LINE_HEADS.map((head) =>
            this.option(`End with ${HEAD_NAMES[head]}`, this.tools.arrowEnd === head, "glyph", () => {
              this.tools.arrowEnd = head;
            }, glyph(headMark(head, false))),
          ),
          gap(),
          ...this.outlineOptions(this.tools.arrowLook),
        ]);
        break;
      case "text":
        rows.push([...this.inks(this.tools.text, INK_NAMES), gap(), ...this.letterSizes(this.tools.text)]);
        rows.push(this.textRow());
        break;
    }
    // Options that belong together (the inks, the widths) wrap as one group where a row will not fit.
    const built = rows.map((items) => {
      const row = h("div", { class: "strip-row" });
      let group = h("div", { class: "strip-group" });
      for (const item of items) {
        if (item.classList.contains("strip-gap")) {
          row.append(group, item);
          group = h("div", { class: "strip-group" });
        } else {
          group.append(item);
        }
      }
      row.append(group);
      return row;
    });
    this.strip.replaceChildren(...built);
    this.strip.hidden = built.length === 0;
    if (this.stripFor !== null && this.stripFor !== tool && built.length > 0) {
      // A different set of options: it slides up from behind the tray's edge.
      this.strip.classList.remove("rising");
      void this.strip.offsetWidth;
      this.strip.classList.add("rising");
    }
    this.stripFor = tool;
  }

  private inks(preset: InkPreset, names: readonly string[]): HTMLElement[] {
    return preset.colors.map((color, i) =>
      this.option(names[i]!, preset.colorIndex === i, "ink", () => {
        preset.colorIndex = i;
      }, h("span", { class: "swatch", style: `--mark:${hexColor(color)}` })),
    );
  }

  /** Pen widths as dots, growing from finest to boldest. */
  private dots(preset: InkPreset, names: readonly string[]): HTMLElement[] {
    return preset.sizes.map((_, i) => {
      const diameter = 4 + (12 * i) / (preset.sizes.length - 1);
      return this.option(names[i]!, preset.sizeIndex === i, "size", () => {
        preset.sizeIndex = i;
      }, h("span", { class: "weight", style: `--d:${diameter}px` }));
    });
  }

  /** The three outline widths of shapes and arrows, as strokes of that weight. */
  private widths(preset: InkPreset): HTMLElement[] {
    return preset.sizes.map((_, i) =>
      this.option(WIDTH_NAMES[i]!, preset.sizeIndex === i, "glyph", () => {
        preset.sizeIndex = i;
      }, glyph(widthMark(i))),
    );
  }

  /** Letter sizes as a letter growing from small to title. */
  private letterSizes(preset: InkPreset): HTMLElement[] {
    return preset.sizes.map((size, i) =>
      this.option(`${LETTER_NAMES[i]!}, ${size} points`, preset.sizeIndex === i, "letter", () => {
        preset.sizeIndex = i;
      }, h("span", { class: "letter", style: `--d:${11 + i * 2.4}px` }, "A")),
    );
  }

  /** The second row for shapes: background, how it is filled, then the outline. */
  private lookRow(look: VectorLook, corners: boolean): HTMLElement[] {
    const items: HTMLElement[] = BACKGROUNDS.map((color, i) =>
      this.option(BACKGROUND_NAMES[i]!, look.fillColor === color, color === 0 ? "glyph" : "ink", () => {
        look.fillColor = color;
      }, color === 0 ? glyph(NO_FILL_MARK) : h("span", { class: "swatch", style: `--mark:${hexColor(color)}` })),
    );
    if (look.fillColor >>> 24 !== 0) {
      items.push(gap());
      for (const style of FILL_STYLES) {
        items.push(
          this.option(FILL_STYLE_NAMES[style], look.fillStyle === style, "glyph", () => {
            look.fillStyle = style;
          }, glyph(FILL_STYLE_MARKS[style])),
        );
      }
    }
    items.push(gap(), ...this.outlineOptions(look));
    if (corners) {
      items.push(
        gap(),
        this.option("Sharp corners", !look.roundEdges, "glyph", () => {
          look.roundEdges = false;
        }, glyph(CORNER_MARKS.sharp)),
        this.option("Round corners", look.roundEdges, "glyph", () => {
          look.roundEdges = true;
        }, glyph(CORNER_MARKS.round)),
      );
    }
    return items;
  }

  /** Solid, dashed or dotted, and how steady the hand that draws it. */
  private outlineOptions(look: VectorLook): HTMLElement[] {
    return [
      ...STROKE_STYLES.map((style) =>
        this.option(STROKE_STYLE_NAMES[style], look.strokeStyle === style, "glyph", () => {
          look.strokeStyle = style;
        }, glyph(STROKE_STYLE_MARKS[style])),
      ),
      gap(),
      ...ROUGHNESS_MARKS.map((icon, i) =>
        this.option(ROUGHNESS_NAMES[i]!, look.roughness === i, "glyph", () => {
          look.roughness = i;
        }, glyph(icon)),
      ),
    ];
  }

  /** The second row for words: the font, its look and where the lines stand. */
  private textRow(): HTMLElement[] {
    const select = h("select", { class: "font-pick", "aria-label": "Font", title: "Font" });
    let group: HTMLOptGroupElement | null = null;
    for (const font of TEXT_FONTS) {
      if (!group || group.label !== FONT_GROUP_NAMES[font.group]) {
        group = h("optgroup", { label: FONT_GROUP_NAMES[font.group] });
        select.append(group);
      }
      const option = h("option", { value: font.id }, font.name);
      group.append(option);
    }
    select.value = TEXT_FONTS.some((f) => f.id === this.tools.textFont) ? this.tools.textFont : "";
    select.addEventListener("change", () => {
      this.tools.textFont = select.value;
      ensureFont(select.value);
      this.render();
      this.changed();
    });
    const look = this.tools.textLook;
    const toggle = (label: string, key: "bold" | "italic" | "underline" | "strike", icon: string) =>
      this.option(label, look[key], "glyph", () => {
        look[key] = !look[key];
      }, glyph(icon));
    return [
      select,
      gap(),
      toggle("Bold", "bold", ICONS.bold),
      toggle("Italic", "italic", ICONS.italic),
      toggle("Underline", "underline", ICONS.underline),
      toggle("Strike through", "strike", ICONS.strike),
      gap(),
      this.option("Lines start at the left", look.align === "start", "glyph", () => {
        look.align = "start";
      }, glyph(ICONS.alignStart)),
      this.option("Lines centred", look.align === "center", "glyph", () => {
        look.align = "center";
      }, glyph(ICONS.alignCenter)),
      this.option("Lines end at the right", look.align === "end", "glyph", () => {
        look.align = "end";
      }, glyph(ICONS.alignEnd)),
    ];
  }

  private option(label: string, chosen: boolean, kind: string, choose: () => void, mark: HTMLElement): HTMLElement {
    const button = h("button", {
      class: `option option-${kind}`,
      type: "button",
      "aria-label": label,
      title: label,
      "aria-pressed": String(chosen),
    }, mark);
    // Pressing an option never takes the focus: words being typed keep their caret.
    button.addEventListener("mousedown", (event) => event.preventDefault());
    button.addEventListener("click", () => {
      choose();
      this.render();
      this.changed();
    });
    return button;
  }
}

function gap(): HTMLElement {
  return h("span", { class: "strip-gap", "aria-hidden": "true" });
}

function glyph(icon: string): HTMLElement {
  return h("span", { class: "glyph" }, svg(icon));
}
