import { ERASER_RADII, hexColor, type Tool, type ToolState } from "../app/tools";
import { ballpointArt, eraserArt, highlighterArt, pencilArt } from "./art";
import { h, svg } from "./dom";

const TOOL_NAMES: Record<Tool, string> = {
  pen: "Pen",
  ballpoint: "Ballpoint",
  highlighter: "Highlighter",
  eraser: "Eraser",
};

const INK_NAMES = ["Red", "Orange", "Yellow", "Green", "Blue", "Purple", "Magenta", "Grey", "Black", "White"];
const HIGHLIGHT_NAMES = ["Coral", "Amber", "Yellow", "Green", "Sky", "Lilac", "Pink", "Slate", "Lime", "Mint"];
const SIZE_NAMES = ["Finest", "Fine", "Medium", "Bold", "Bolder", "Boldest"];
const ERASER_NAMES = ["Small eraser", "Medium eraser", "Large eraser"];

/** Each drawing's own frame, in its own units, as on Android. */
const ART_SIZE: Record<Tool, { width: number; height: number; slot: number }> = {
  pen: { width: 36, height: 60, slot: 36 },
  ballpoint: { width: 36, height: 60, slot: 36 },
  highlighter: { width: 29, height: 63, slot: 36 },
  eraser: { width: 44, height: 49, slot: 49 },
};

/**
 * The tray at the foot of the page: the pens and the eraser stand in it with
 * only their working ends showing, each drawn in the ink it holds. The one in
 * hand stands up; the rest sit low. The options of the tool in hand stand on
 * the tray's upper edge: its inks and widths, or the eraser's sizes.
 */
export class Tray {
  readonly element: HTMLElement;
  private readonly strip: HTMLElement;
  private readonly slots = new Map<Tool, HTMLButtonElement>();
  private stripFor: Tool | null = null;

  constructor(
    private readonly tools: ToolState,
    private readonly changed: () => void,
  ) {
    this.strip = h("div", { class: "strip", role: "toolbar", "aria-label": "Options" });
    const tray = h("div", { class: "tray", role: "radiogroup", "aria-label": "Tools" });
    for (const tool of ["pen", "ballpoint", "highlighter", "eraser"] as const) {
      const size = ART_SIZE[tool];
      const slot = h("button", {
        class: "tool",
        type: "button",
        role: "radio",
        "aria-label": TOOL_NAMES[tool],
        title: `${TOOL_NAMES[tool]} (${tool === "ballpoint" ? "B" : TOOL_NAMES[tool][0]})`,
        style: `--slot:${size.slot};--art-w:${size.width};--art-h:${size.height}`,
      });
      slot.addEventListener("click", () => this.pick(tool));
      this.slots.set(tool, slot);
      tray.append(slot);
    }
    this.element = h("div", { class: "dock" }, this.strip, tray);
    this.render();
  }

  /** Takes up a tool, from the tray or a key. */
  pick(tool: Tool): void {
    this.tools.tool = tool;
    this.render();
    this.changed();
  }

  private render(): void {
    for (const [tool, slot] of this.slots) {
      slot.setAttribute("aria-checked", String(this.tools.tool === tool));
      const art = this.art(tool);
      if (slot.dataset.art !== art) {
        slot.dataset.art = art;
        slot.replaceChildren(h("span", { class: "art" }, svg(art)));
      }
    }
    this.renderStrip();
  }

  private art(tool: Tool): string {
    switch (tool) {
      case "pen":
        return pencilArt(hexColor(this.inkOf("pen")));
      case "ballpoint":
        return ballpointArt(hexColor(this.inkOf("ballpoint")));
      case "highlighter":
        return highlighterArt(hexColor(this.inkOf("highlighter")));
      case "eraser":
        return eraserArt();
    }
  }

  private inkOf(kind: "pen" | "ballpoint" | "highlighter"): number {
    const preset = this.tools[kind];
    return preset.colors[preset.colorIndex]!;
  }

  private renderStrip(): void {
    const tool = this.tools.tool;
    const items: HTMLElement[] = [];
    if (tool === "eraser") {
      ERASER_RADII.forEach((radius, i) => {
        items.push(
          this.option(ERASER_NAMES[i]!, this.tools.eraserIndex === i, "size", () => {
            this.tools.eraserIndex = i;
          }, h("span", { class: "ring", style: `--d:${8 + radius * 0.8}px` })),
        );
      });
    } else {
      const preset = this.tools[tool];
      const names = tool === "highlighter" ? HIGHLIGHT_NAMES : INK_NAMES;
      preset.colors.forEach((color, i) => {
        items.push(
          this.option(names[i]!, preset.colorIndex === i, "ink", () => {
            preset.colorIndex = i;
          }, h("span", { class: "swatch", style: `--mark:${hexColor(color)}` })),
        );
      });
      items.push(h("span", { class: "strip-gap", "aria-hidden": "true" }));
      preset.sizes.forEach((_, i) => {
        const diameter = 4 + (12 * i) / (preset.sizes.length - 1);
        items.push(
          this.option(SIZE_NAMES[i]!, preset.sizeIndex === i, "size", () => {
            preset.sizeIndex = i;
          }, h("span", { class: "weight", style: `--d:${diameter}px` })),
        );
      });
    }
    this.strip.replaceChildren(...items);
    if (this.stripFor !== null && (this.stripFor === "eraser") !== (tool === "eraser")) {
      // A different set of options: it slides up from behind the tray's edge.
      this.strip.classList.remove("rising");
      void this.strip.offsetWidth;
      this.strip.classList.add("rising");
    }
    this.stripFor = tool;
  }

  private option(label: string, chosen: boolean, kind: string, choose: () => void, mark: HTMLElement): HTMLElement {
    const button = h("button", {
      class: `option option-${kind}`,
      type: "button",
      "aria-label": label,
      title: label,
      "aria-pressed": String(chosen),
    }, mark);
    button.addEventListener("click", () => {
      choose();
      this.render();
      this.changed();
    });
    return button;
  }
}
