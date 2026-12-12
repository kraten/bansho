/*
 * The cards on the shelf, as Android's `LibraryTiles.kt` draws them. Every
 * card has the same parts at the same heights, whatever it holds, so the grid
 * never goes ragged: a line saying when, two lines kept for the name with the
 * card's menu beside the first, then a picture of fixed proportions.
 */

import { toneColor } from "../ink/paper";
import { h } from "../ui/dom";
import { glyph, iconAction, type IconName } from "./controls";
import { describeTime } from "./format";
import { Animated, spring, tween, FAST_OUT_SLOW_IN } from "./motion";
import { coverColour, folderTint, type FolderItem, type FolderTint, type NotebookItem } from "./state";
import { S } from "./strings";

const SVG_NS = "http://www.w3.org/2000/svg";

/** The parts of a card the screen reaches for after it is built. */
export interface CardView {
  readonly key: string;
  /** What it shows, so an unchanged card is kept as it is. */
  readonly signature: string;
  readonly element: HTMLElement;
  readonly open: HTMLButtonElement;
  readonly more: HTMLButtonElement;
  readonly picture: HTMLElement;
  readonly canvas: HTMLCanvasElement;
}

export interface FolderCardView extends CardView {
  readonly kind: "folder";
  readonly item: FolderItem;
  readonly tint: FolderTint;
  /** Something carried is over it: it leans in and opens its mouth. */
  setAwaited(awaited: boolean): void;
  /** Something landed in it: it gulps. */
  gulp(): void;
  /** Draws its folder again, at its size now. */
  paint(): void;
}

export interface NotebookCardView extends CardView {
  readonly kind: "notebook";
  readonly item: NotebookItem;
}

/** A dashed outline round a card's shape: an empty place on the shelf. */
export function dashedOutline(): SVGSVGElement {
  const outline = document.createElementNS(SVG_NS, "svg");
  outline.setAttribute("class", "lib-dashes");
  outline.setAttribute("aria-hidden", "true");
  const rect = document.createElementNS(SVG_NS, "rect");
  rect.setAttribute("x", "0");
  rect.setAttribute("y", "0");
  rect.setAttribute("width", "100%");
  rect.setAttribute("height", "100%");
  rect.setAttribute("rx", "15.25");
  outline.append(rect);
  return outline;
}

/**
 * The frame shared by notebook and folder cards. The whole card is one
 * button that opens it; the menu button sits over it, beside the name.
 */
function cardFrame(options: {
  className: string;
  name: string;
  description: string;
  state?: string;
  menuLabel: string;
  menuTint: string;
  fact: Node[];
  picture: Node[];
}): { element: HTMLElement; open: HTMLButtonElement; more: HTMLButtonElement; picture: HTMLElement } {
  const open = h("button", { type: "button", class: "lib-card-open", "aria-label": options.description });
  if (options.state) open.setAttribute("aria-description", options.state);
  const more = iconAction({ icon: "more", label: options.menuLabel, onClick: () => undefined, tint: options.menuTint, className: "lib-card-more" });
  const picture = h("div", { class: "lib-card-picture" }, ...options.picture);
  const element = h(
    "div",
    { class: `lib-card ${options.className}` },
    open,
    h("div", { class: "lib-card-fact" }, ...options.fact),
    h("div", { class: "lib-card-name-row" }, h("div", { class: "lib-card-name", "data-name": options.name }, options.name), more),
    picture,
    dashedOutline(),
  );
  return { element, open, more, picture };
}

/** All a notebook's card shows, so an unchanged card is kept without being built again. */
export function notebookSignature(item: NotebookItem, inTrash: boolean, now: number): string {
  const notebook = item.notebook;
  const when = describeTime(inTrash ? (notebook.trashed ?? item.contentAt) : item.contentAt, now);
  return ["n", notebook.title, when, notebook.cover, notebook.favorite, item.pageCount, notebook.tone, item.contentAt, inTrash].join("|");
}

/** All a folder's card shows. */
export function folderSignature(item: FolderItem, now: number): string {
  const folder = item.folder;
  return ["f", folder.name, describeTime(item.changedAt, now), folder.colour, item.notebookCount, item.folderCount].join("|");
}

/** A notebook: when it was last written in, its name, and the top of its first page. */
export function notebookCard(item: NotebookItem, inTrash: boolean, now: number): NotebookCardView {
  const notebook = item.notebook;
  const favourite = notebook.favorite && !inTrash;
  const mark = coverColour(notebook.cover);
  const when = describeTime(inTrash ? (notebook.trashed ?? item.contentAt) : item.contentAt, now);
  const pages = S.pageCount(item.pageCount);
  const markElement = favourite ? glyph("starFilled", 13, "lib-card-star") : h("span", { class: "lib-card-dot" });
  markElement.style.color = mark;
  const canvas = h("canvas", { class: "lib-card-thumb", "aria-hidden": "true" });
  const frame = cardFrame({
    className: "lib-card--notebook",
    name: notebook.title,
    description: notebook.title,
    // How long it runs is not drawn on the card; a screen reader still says it.
    state: favourite ? `${pages}, ${S.favouriteMark}` : pages,
    menuLabel: S.notebookMenu(notebook.title),
    menuTint: "var(--tone-quiet)",
    fact: [h("span", { class: "lib-card-date" }, when), markElement],
    picture: [canvas, h("div", { class: "lib-card-hairline" })],
  });
  frame.picture.style.setProperty("--paper", toneColor(notebook.tone));
  return {
    kind: "notebook",
    key: `n-${notebook.id}`,
    signature: notebookSignature(item, inTrash, now),
    item,
    element: frame.element,
    open: frame.open,
    more: frame.more,
    picture: frame.picture,
    canvas,
  };
}

/**
 * A folder: a card in a colour of its own, with a file folder standing in its
 * foot and what it holds written on the folder's front: so many notebooks, so
 * many folders, or that it is empty.
 */
export function folderCard(item: FolderItem, now: number): FolderCardView {
  const tint = folderTint(item.folder);
  const when = describeTime(item.changedAt, now);
  const lines: string[] = [];
  if (item.notebookCount > 0) lines.push(S.notebookCount(item.notebookCount));
  if (item.folderCount > 0) lines.push(S.folderCount(item.folderCount));
  if (lines.length === 0) lines.push(S.folderEmpty);
  const canvas = h("canvas", { class: "lib-card-art", "aria-hidden": "true" });
  const frame = cardFrame({
    className: "lib-card--folder",
    name: item.folder.name,
    description: item.folder.name,
    state: lines.join(", "),
    menuLabel: S.folderMenu(item.folder.name),
    menuTint: tint.ink,
    fact: [h("span", { class: "lib-card-date" }, when)],
    picture: [canvas, h("div", { class: "lib-card-counts" }, ...lines.map((line) => h("div", {}, line)))],
  });
  const card = frame.element;
  card.style.setProperty("--folder-card", tint.card);
  card.style.setProperty("--folder-ink", tint.ink);
  const holds = item.notebookCount > 0 || item.folderCount > 0;

  let open = 0;
  let gulpScale = 1;
  const paint = (): void => {
    const size = fitCanvas(canvas);
    if (!size) return;
    const ctx = canvas.getContext("2d");
    if (!ctx) return;
    ctx.setTransform(size.scale, 0, 0, size.scale, 0, 0);
    ctx.clearRect(0, 0, size.width, size.height);
    drawFolderArt(ctx, size.width, size.height, tint, holds || open > 0.01, open);
  };
  const apply = (): void => {
    const grown = (1 + 0.045 * open) * gulpScale;
    card.style.transform = grown === 1 ? "" : `scale(${grown})`;
    paint();
  };
  const opening = new Animated(0, (value) => {
    open = value;
    apply();
  });
  const gulping = new Animated(1, (value) => {
    gulpScale = value;
    apply();
  });
  let awaitedNow = false;
  return {
    kind: "folder",
    key: `f-${item.folder.id}`,
    signature: folderSignature(item, now),
    item,
    tint,
    element: card,
    open: frame.open,
    more: frame.more,
    picture: frame.picture,
    canvas,
    paint,
    setAwaited(awaited) {
      if (awaited === awaitedNow) return;
      awaitedNow = awaited;
      card.classList.toggle("lib-card--awaited", awaited);
      void opening.animateTo(awaited ? 1 : 0, spring(0.62, 420));
    },
    gulp() {
      gulping.snapTo(1);
      void gulping.animateTo(1.07, tween(110, FAST_OUT_SLOW_IN)).then(() => gulping.animateTo(1, spring(0.42, 520)));
    },
  };
}

/**
 * A place on an empty shelf where the first notebook will stand: the outline
 * of a card, drawn in dashes, that starts one when it is touched. It is
 * exactly the size of the cards that will follow it.
 */
export function startCard(icon: IconName, label: string, onClick: () => void): HTMLButtonElement {
  const button = h(
    "button",
    { type: "button", class: "lib-start" },
    dashedOutline(),
    h("span", { class: "lib-start-head", "aria-hidden": "true" }),
    h("span", { class: "lib-start-picture", "aria-hidden": "true" }),
    h("span", { class: "lib-start-inside" }, glyph(icon, 28, "lib-start-icon"), h("span", { class: "lib-start-label" }, label)),
  );
  button.addEventListener("click", onClick);
  return button;
}

/**
 * A name with places a long word may break, for a browser that cannot
 * hyphenate English itself. Android breaks a long word in a name with a
 * hyphen where the language allows; with these soft hyphens a browser without
 * a hyphenation dictionary does nearly the same, instead of cutting the word
 * wherever the line ends.
 */
export function breakable(name: string, fits: (word: string) => boolean): string {
  return name.replace(/\p{L}{7,}/gu, (word) => {
    // Chromium, for one, never breaks a word that starts with a capital, where Android does.
    const capital = word[0] !== word[0]!.toLowerCase();
    // A word that fits on a line of its own is never broken, as Android breaks none.
    return hyphenates(capital) || fits(word) ? word : softHyphens(word);
  });
}

let measure: CanvasRenderingContext2D | null = null;

/** Sets a card's name again for the width it has now, with places to break any word too long for a line. */
export function fitName(card: HTMLElement): void {
  const name = card.querySelector<HTMLElement>(".lib-card-name");
  const text = name?.dataset.name;
  if (!name || text === undefined) return;
  const width = name.clientWidth;
  if (width <= 0) return;
  measure ??= document.createElement("canvas").getContext("2d");
  if (!measure) return;
  const style = getComputedStyle(name);
  measure.font = `${style.fontWeight} ${style.fontSize} ${style.fontFamily}`;
  const fitted = breakable(text, (word) => measure!.measureText(word).width <= width);
  if (name.textContent !== fitted) name.textContent = fitted;
}

const canHyphenate = new Map<boolean, boolean>();

/** Whether this browser breaks English words with hyphens by itself, those with a capital or those without. */
function hyphenates(capital: boolean): boolean {
  const known = canHyphenate.get(capital);
  if (known !== undefined) return known;
  if (typeof document === "undefined" || !document.body) return true;
  const probe = document.createElement("div");
  probe.lang = "en";
  probe.style.cssText = "position:absolute;visibility:hidden;width:4em;font:16px sans-serif;hyphens:auto;-webkit-hyphens:auto";
  probe.textContent = capital ? "Hyphenation" : "hyphenation";
  document.body.append(probe);
  const can = probe.scrollWidth <= probe.clientWidth + 1;
  probe.remove();
  canHyphenate.set(capital, can);
  return can;
}

const VOWEL = /[aeiouyàáâäãåæèéêëìíîïòóôöõøœùúûü]/i;
/** Pairs of consonants that make one sound, and so stay together. */
const DIGRAPHS = new Set(["ch", "ck", "gh", "ng", "ph", "qu", "sh", "th", "wh", "wr"]);
const SUFFIXES = ["ics", "ing", "ion", "ment", "ness", "able", "ible", "ical", "ally", "ture", "ful", "less", "ology"];

/** Soft hyphens between syllables, by plain English rules: never fewer than three letters on either side. */
export function softHyphens(word: string): string {
  const letters = [...word];
  const at = new Set<number>();
  const lower = word.toLowerCase();
  for (let i = 3; i <= letters.length - 3; i++) {
    const before = letters[i - 1]!;
    const here = letters[i]!;
    const next = letters[i + 1] ?? "";
    const pair = `${before}${here}`.toLowerCase();
    const consonants = !VOWEL.test(before) && !VOWEL.test(here);
    // Between two consonants that are not one sound: "ther-mo".
    if (consonants && VOWEL.test(letters[i - 2] ?? "") && VOWEL.test(next) && !DIGRAPHS.has(pair)) at.add(i);
    // Before one consonant between two vowels: "mo-dy".
    if (VOWEL.test(before) && !VOWEL.test(here) && VOWEL.test(next)) at.add(i);
  }
  for (const suffix of SUFFIXES) {
    const i = lower.length - suffix.length;
    if (i >= 3 && lower.endsWith(suffix)) {
      // Before a suffix, and not one letter short of it: "dynam-ics", not "dyna-mics".
      at.delete(i + 1);
      at.delete(i - 1);
      at.add(i);
    }
  }
  return letters.map((letter, i) => (at.has(i) ? `\u00ad${letter}` : letter)).join("");
}

/** Sizes a canvas's pixels to its place on the page, at the screen's density. */
export function fitCanvas(canvas: HTMLCanvasElement): { width: number; height: number; scale: number } | null {
  const width = canvas.clientWidth;
  const height = canvas.clientHeight;
  if (width <= 0 || height <= 0) return null;
  const scale = window.devicePixelRatio || 1;
  const pixelsWide = Math.round(width * scale);
  const pixelsHigh = Math.round(height * scale);
  if (canvas.width !== pixelsWide) canvas.width = pixelsWide;
  if (canvas.height !== pixelsHigh) canvas.height = pixelsHigh;
  return { width, height, scale };
}

/**
 * A file folder seen from the front, standing in the foot of its card: the
 * back board with its tab, sheets showing over it when the folder holds
 * something, and the front board, whose upper edge catches a little light.
 * `open`, from 0 to 1, is how far it opens its mouth for something carried
 * over it: the front board drops and the sheets rise.
 */
export function drawFolderArt(
  ctx: CanvasRenderingContext2D,
  w: number,
  h: number,
  tint: FolderTint,
  holdsSomething: boolean,
  open: number,
): void {
  const round = 12;
  const tabTop = 2;
  const tabWidth = w * 0.38;
  const slope = 22;
  // The upper edge of the back board, right of the tab, and of the front board below it.
  const shoulder = tabTop + 15;
  const lip = shoulder + 13 + 9 * open;
  const rise = 7 * open;

  ctx.beginPath();
  ctx.moveTo(0, h);
  ctx.lineTo(0, tabTop + round);
  ctx.quadraticCurveTo(0, tabTop, round, tabTop);
  ctx.lineTo(tabWidth, tabTop);
  ctx.bezierCurveTo(tabWidth + slope * 0.5, tabTop, tabWidth + slope * 0.5, shoulder, tabWidth + slope, shoulder);
  ctx.lineTo(w - round, shoulder);
  ctx.quadraticCurveTo(w, shoulder, w, shoulder + round);
  ctx.lineTo(w, h);
  ctx.closePath();
  ctx.fillStyle = tint.back;
  ctx.fill();

  if (holdsSomething) {
    // Two sheets standing in the folder, the one behind a little askew. Both run on down behind the front.
    const left = tabWidth + slope + 2;
    const sheetWidth = w - 10 - left;
    const sheetHeight = lip - shoulder + 16;
    ctx.save();
    ctx.translate(w - 10, lip);
    ctx.rotate(((-3 - 4 * open) * Math.PI) / 180);
    ctx.translate(-(w - 10), -lip);
    ctx.fillStyle = "rgb(255 255 255 / 0.62)";
    roundRect(ctx, left, shoulder - 11 - rise, sheetWidth, sheetHeight, 5);
    ctx.restore();
    ctx.fillStyle = "#ffffff";
    roundRect(ctx, left, shoulder - 7 - rise * 0.6, sheetWidth, sheetHeight, 5);
  }

  ctx.beginPath();
  ctx.moveTo(0, h);
  ctx.lineTo(0, lip + round);
  ctx.quadraticCurveTo(0, lip, round, lip);
  ctx.lineTo(w - round, lip);
  ctx.quadraticCurveTo(w, lip, w, lip + round);
  ctx.lineTo(w, h);
  ctx.closePath();
  const front = ctx.createLinearGradient(0, lip, 0, h);
  front.addColorStop(0, tint.front);
  front.addColorStop(1, tint.frontFoot);
  ctx.fillStyle = front;
  ctx.fill();
  // Where the front board's upper edge catches the light.
  const glint = lip + 1;
  ctx.beginPath();
  ctx.moveTo(round, glint);
  ctx.lineTo(w - round, glint);
  ctx.strokeStyle = "rgb(255 255 255 / 0.5)";
  ctx.lineWidth = 1.5;
  ctx.lineCap = "round";
  ctx.stroke();
}

function roundRect(ctx: CanvasRenderingContext2D, x: number, y: number, w: number, h: number, r: number): void {
  ctx.beginPath();
  ctx.moveTo(x + r, y);
  ctx.arcTo(x + w, y, x + w, y + h, r);
  ctx.arcTo(x + w, y + h, x, y + h, r);
  ctx.arcTo(x, y + h, x, y, r);
  ctx.arcTo(x, y, x + w, y, r);
  ctx.closePath();
  ctx.fill();
}

/** A small folder in a folder's own colours (`FolderMark`): its back board with the tab, and its front. */
export function folderMark(tint: FolderTint, size = 22): HTMLCanvasElement {
  const canvas = h("canvas", { class: "lib-folder-mark", "aria-hidden": "true" });
  const scale = window.devicePixelRatio || 1;
  canvas.width = Math.round(size * scale);
  canvas.height = Math.round(size * scale);
  canvas.style.width = `${size}px`;
  canvas.style.height = `${size}px`;
  const ctx = canvas.getContext("2d");
  if (ctx) {
    ctx.scale(scale, scale);
    const w = size;
    const r = w * 0.12;
    ctx.fillStyle = tint.back;
    roundRect(ctx, w * 0.08, size * 0.2, w * 0.84, size * 0.62, r);
    roundRect(ctx, w * 0.08, size * 0.14, w * 0.36, size * 0.2, r);
    ctx.fillStyle = tint.front;
    roundRect(ctx, w * 0.08, size * 0.34, w * 0.84, size * 0.48, r);
  }
  return canvas;
}
