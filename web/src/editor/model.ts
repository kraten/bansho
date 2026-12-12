/*
 * What the editor's chrome is told, as plain data: a page as the chrome knows
 * it, what is selected (Android's `SelectionInfo`, `SelectionLook`,
 * `SelectionWords`), and the edits its controls ask for. No page, no DOM:
 * the rules that decide what shows are here, so they can be tested alone.
 */

import type { TextAlign } from "../model/pageFile";
import { PAGE_LINK_PREFIX, isWebLink, isValidLink, LINK_MAX_LENGTH } from "../model/pageFile";
import type { LineHead, LineType, VectorKind, VectorStyle } from "../model/vector";
import type { Paper } from "../store/types";

/** A page as the editor chrome needs to know it (Android's `PageInfo`). */
export interface PageInfo {
  readonly id: string;
  /** 1-based position in the notebook. */
  readonly number: number;
  readonly paper: Paper;
  /** The page's size, in points. */
  readonly width: number;
  readonly height: number;
  /** Changes whenever the page would look different, so thumbnails know to refresh. */
  readonly version: number;
}

/** How the boxes of words among a selection are set: as the first of them is, except for the font, null when they differ. */
export interface SelectionWords {
  readonly font: string | null;
  readonly fontSize: number;
  readonly bold: boolean;
  readonly italic: boolean;
  readonly underline: boolean;
  readonly strike: boolean;
  readonly align: TextAlign;
}

/** The look of the shapes and lines selected: the first one's style, and which options apply. */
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

/** A table selected alone: how many rows and columns, and whether its first row is a heading. */
export interface SelectionTable {
  readonly rows: number;
  readonly columns: number;
  readonly header: boolean;
}

/** What is selected, as the selection bar needs to know it (Android's `SelectionInfo`). */
export interface SelectionInfo {
  /** The selection's box on the canvas, in CSS pixels from the canvas's top left corner. */
  readonly left: number;
  readonly top: number;
  readonly right: number;
  readonly bottom: number;
  readonly count: number;
  /** False when nothing selected takes a colour: stickers that are pictures, not ink or line art. */
  readonly canRecolour?: boolean;
  /** How the shapes and lines among the selection look, or null when there are none. */
  readonly look?: SelectionLook | null;
  /** Where the selection leads, when all of it leads to the same place; null otherwise. */
  readonly link?: string | null;
  /** The table, when a table alone is selected. */
  readonly table?: SelectionTable | null;
  /** How the boxes of words among the selection are set, or null when there are none. */
  readonly words?: SelectionWords | null;
  /** True when a picture alone is selected: its background can be taken out. */
  readonly picture?: boolean;
}

/** A change to the boxes of words selected (Android's `WordsEdit`). */
export type WordsEdit =
  | { readonly kind: "font"; readonly id: string }
  | { readonly kind: "size"; readonly points: number }
  | { readonly kind: "bold"; readonly on: boolean }
  | { readonly kind: "italic"; readonly on: boolean }
  | { readonly kind: "underline"; readonly on: boolean }
  | { readonly kind: "strike"; readonly on: boolean }
  | { readonly kind: "align"; readonly align: TextAlign };

/** A change to the shapes and lines selected (Android's `StyleEdit`), as the tray's style and fill cards ask for it. */
export type { StyleEdit } from "../tray/look";

/** Where a selection is moved in the stack of what is on its page (Android's `Arrange`). */
export type Arrange = "toFront" | "forward" | "backward" | "toBack";

/** How pages follow one another (Android's `PageFlow`). */
export type PageFlow = "vertical" | "horizontal";

/** A button of the selection bar, or the short rule between two groups of them. */
export type SelectionButton =
  | "font"
  | "size"
  | "bold"
  | "italic"
  | "underline"
  | "strike"
  | "align"
  | "style"
  | "fill"
  | "colour"
  | "table"
  | "cutout"
  | "link"
  | "arrange"
  | "duplicate"
  | "delete"
  | "done"
  | "rule";

/**
 * The selection bar's buttons for a selection, in order, as Android's
 * `SelectionBar` shows them: words have their own first; then style and fill
 * for shapes and lines, colour unless only pictures are in hand, rows and
 * columns for a table, background removal for a lone picture; then link,
 * arrange, duplicate, delete, and done.
 */
export function selectionButtons(selection: SelectionInfo): SelectionButton[] {
  const buttons: SelectionButton[] = [];
  if (selection.words) {
    buttons.push("font", "size", "rule", "bold", "italic", "underline", "strike", "align", "rule");
  }
  if (selection.look) buttons.push("style");
  if (selection.look?.boxes) buttons.push("fill");
  if (selection.canRecolour !== false) buttons.push("colour");
  if (selection.table) buttons.push("table");
  if (selection.picture) buttons.push("cutout");
  buttons.push("link", "arrange", "duplicate", "delete", "rule", "done");
  return buttons;
}

const ALIGNS: readonly TextAlign[] = ["start", "center", "end"];

/** One button for where the lines stand: each touch moves to the next of start, centre and end. */
export function nextAlign(align: TextAlign): TextAlign {
  return ALIGNS[(ALIGNS.indexOf(align) + 1) % ALIGNS.length]!;
}

/** The letter size shown, in whole points, and the sizes a touch on minus or plus asks for. */
export function sizeSteps(points: number): { whole: number; smaller: number; larger: number } {
  const whole = Math.round(points);
  return { whole, smaller: whole - 1, larger: whole + 1 };
}

/** A link to a page of this notebook (Android's `Links.toPage`). */
export function pageLink(pageId: string): string {
  return PAGE_LINK_PREFIX + pageId;
}

/** The page a link leads to, or null when it leads elsewhere (Android's `Links.pageOf`). */
export function linkedPage(link: string | null | undefined): string | null {
  return link?.startsWith(PAGE_LINK_PREFIX) ? link.slice(PAGE_LINK_PREFIX.length) : null;
}

/** Whether a link is to a web address (Android's `Links.isWeb`). */
export function isWeb(link: string | null | undefined): boolean {
  return link != null && isWebLink(link);
}

/**
 * A web address as typed, made whole: trimmed, angle brackets dropped, and
 * `https://` put in front when it has no scheme. Null when it is not one
 * (Android's `Links.cleanWeb`).
 */
export function cleanWeb(text: string): string | null {
  let trimmed = text.trim();
  if (trimmed.startsWith("<") && trimmed.endsWith(">")) trimmed = trimmed.slice(1, -1);
  if (trimmed === "") return null;
  const whole = trimmed.includes("://") ? trimmed : `https://${trimmed}`;
  return isWebLink(whole) && isValidLink(whole) ? whole : null;
}

export { LINK_MAX_LENGTH };
