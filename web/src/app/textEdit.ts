import { cssColor } from "../model/brush";
import type { Affine, TextAlign, TextElement } from "../model/pageFile";
import { LINE_SPACING, ensureFont, fontFamily, textLayout } from "../ink/text";
import { compose } from "./selection";

/** A change to how words are set, as the tray makes it. */
export interface TextStyleChange {
  color?: number;
  fontSize?: number;
  font?: string;
  bold?: boolean;
  italic?: boolean;
  underline?: boolean;
  strike?: boolean;
  align?: TextAlign;
}

/**
 * Typing into a box of words: a text area laid exactly over the box on the
 * page, set in the box's own font, size and colour, turned and zoomed with
 * it. The page leaves the box out while it is open, so the words show once.
 */
export class TextEdit {
  private readonly area: HTMLTextAreaElement;
  private draft: TextElement;
  private closed = false;

  constructor(
    private readonly stage: HTMLElement,
    draft: TextElement,
    private readonly growLimit: () => number,
    private readonly finish: (draft: TextElement) => void,
  ) {
    this.draft = draft;
    this.area = document.createElement("textarea");
    this.area.className = "text-edit";
    this.area.setAttribute("aria-label", "Words");
    this.area.spellcheck = true;
    this.area.value = draft.text;
    this.area.addEventListener("input", () => {
      this.draft = { ...this.draft, text: this.area.value };
      this.fit();
    });
    this.area.addEventListener("keydown", (event) => {
      event.stopPropagation();
      if (event.key === "Escape" || ((event.metaKey || event.ctrlKey) && event.key === "Enter")) {
        event.preventDefault();
        this.close();
      }
    });
    this.area.addEventListener("blur", (event) => {
      // A choice in the tray (a colour, the font) is part of typing: the box stays open for it.
      const to = event.relatedTarget;
      if (to instanceof Element && to.closest(".bt-tray, .bt-layer")) return;
      this.close();
    });
    // A press inside the box places the caret; it is never a stroke on the page beneath.
    this.area.addEventListener("pointerdown", (event) => event.stopPropagation());
    stage.append(this.area);
    this.style();
    this.area.focus({ preventScroll: true });
    this.area.setSelectionRange(this.area.value.length, this.area.value.length);
  }

  get id(): string {
    return this.draft.id;
  }

  get current(): TextElement {
    return this.draft;
  }

  /** Changes how the words are set while they are typed: a colour, size, font or look picked from the tray. */
  restyle(change: TextStyleChange): void {
    this.draft = { ...this.draft, ...change };
    this.style();
    if (!this.closed) this.area.focus({ preventScroll: true });
  }

  /** Lays the box over the page again after the view moves. */
  place(view: { scale: number; x: number; y: number }): void {
    const { scale, x, y } = view;
    const m: Affine = compose([scale, 0, 0, scale, x, y], this.draft.transform);
    this.area.style.transform = `matrix(${m.join(",")})`;
    this.area.style.setProperty("--view-scale", String(scale));
    this.area.style.outlineWidth = `${1 / Math.hypot(m[0], m[1])}px`;
  }

  /** Ends typing and hands the words back; idempotent. */
  close(): void {
    if (this.closed) return;
    this.closed = true;
    const draft = this.draft;
    this.area.remove();
    this.finish(draft);
  }

  private style(): void {
    const draft = this.draft;
    ensureFont(draft.font);
    const s = this.area.style;
    s.fontFamily = fontFamily(draft.font);
    s.fontSize = `${draft.fontSize}px`;
    s.fontWeight = draft.bold ? "700" : "400";
    s.fontStyle = draft.italic ? "italic" : "normal";
    s.lineHeight = String(LINE_SPACING);
    s.color = cssColor(draft.color);
    s.caretColor = cssColor(draft.color);
    s.textAlign = draft.align === "center" ? "center" : draft.align === "end" ? "right" : "left";
    s.textDecorationLine = [draft.underline ? "underline" : "", draft.strike ? "line-through" : ""].join(" ").trim() || "none";
    this.fit();
  }

  /** Sizes the area to its words: as wide as they are for a box that follows them, and as tall as its lines. */
  private fit(): void {
    const draft = this.draft;
    const layout = textLayout({ ...draft, text: draft.text === "" ? " " : draft.text }, this.growLimit());
    const caret = draft.fontSize * 0.6;
    const width = draft.autoWidth ? Math.max(layout.width + caret, draft.fontSize * 2) : draft.width;
    const lines = Math.max(layout.lines.length, 1);
    this.area.style.width = `${width}px`;
    // A line in the area carries half its spacing above the letters; on the page the first line has none.
    this.area.style.marginTop = `${-(draft.fontSize * LINE_SPACING - layout.ascent - layout.descent) / 2}px`;
    this.area.style.height = `${(lines - 1) * draft.fontSize * LINE_SPACING + draft.fontSize * LINE_SPACING}px`;
    // Wrapping in the area can differ by a hair from the page's: never cut a line off.
    if (this.area.scrollHeight > this.area.clientHeight) this.area.style.height = `${this.area.scrollHeight}px`;
  }
}
