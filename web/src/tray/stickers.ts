import { DEFAULTS, type ToolState } from "../app/tools";
import { LINE_TYPES, type LineType } from "../model/vector";
import { STICKER_MARKS, STICKER_PACKS, drawStickerArt, isTintable, onStickerArt, stickerArtSize, stickerCover, stickerImage, stickerUrl, type Sticker, type StickerPack } from "../stickers/shelf";
import { field, headButton, swatch, tiles } from "./controls";
import { arrowTypeGlyph } from "./glyphs";
import { STICKER_TILT, attrs, button, css, el, type Scope } from "./kit";
import { LINE_TYPE_NAMES } from "./look";
import { StickerStand, TRAY_SCALE } from "./stand";

/*
 * The sticker and the arrow standing in the tray, and the cards they open:
 * Android's `StickersTool.kt` and the sticker panel of `TemplatePanel.kt`.
 */

/**
 * What the sticker and arrow cards remember between openings: the pack last
 * looked at, and the colour arrows are drawn in. Arrows start out in the
 * ballpoint's deep blue: quieter than red, clearer than black beside
 * writing. The pale grey they were drawn in is hard to see on a white page,
 * and is still there to choose.
 */
export interface StickerPanelState {
  pack: string;
  arrowTint: number;
}

export function stickerPanelState(): StickerPanelState {
  return { pack: "", arrowTint: DEFAULTS.INK_BLUE };
}

/** The colour the arrows are drawn in as they come: a quiet grey. */
const ARROWS_AS_DRAWN = "#bfc0bf";

/** Colours an arrow can be drawn in, the pen's black first. Zero stands for "as drawn". */
const ARROW_COLOURS: readonly number[] = [
  DEFAULTS.INK_BLACK,
  DEFAULTS.INK_RED,
  DEFAULTS.INK_ORANGE,
  DEFAULTS.INK_YELLOW,
  DEFAULTS.INK_GREEN,
  DEFAULTS.INK_BLUE,
  DEFAULTS.INK_PURPLE,
  DEFAULTS.INK_MAGENTA,
  0,
];

/** How far the sticker at `index` turns when pointed at; neighbours turn opposite ways. */
function turnAt(index: number): number {
  return index % 2 === 0 ? -7 : 7;
}

/** The room left round a sticker's drawing in its tile. A picture brings its own margin; an arrow is drawn to the edge of its box. */
function insetOf(pack: StickerPack): number {
  return pack.tintable ? 10 : 2;
}

/**
 * A sticker's drawing, fitted whole into whatever room it is given: as
 * drawn, or every line of it in `tint` for a pack that takes one.
 */
export function stickerPicture(key: string, tint: number, className = "bt-sticker-picture"): HTMLElement {
  const url = stickerUrl(key);
  if (tint !== 0 && isTintable(key)) {
    // The drawing's own shape, filled with the tint.
    const mask = el("span", `${className} bt-sticker-tinted`);
    mask.style.setProperty("mask-image", `url("${url}")`);
    mask.style.setProperty("-webkit-mask-image", `url("${url}")`);
    mask.style.backgroundColor = css(tint);
    attrs(mask, { role: "img", "aria-hidden": "true" });
    return mask;
  }
  const image = el("img", className);
  attrs(image, { src: url, alt: "", draggable: "false", decoding: "async" });
  return image;
}

/**
 * A sticker to choose: its drawing, large, with nothing round it until a pen
 * is pointed at it or a finger is on it, when it sits on a patch of tone and
 * turns a little, as a sticker does when it starts to come off its sheet.
 */
function stickerTile(sticker: Sticker, pack: StickerPack, tint: number, index: number, onPick: () => void): HTMLButtonElement {
  const picture = stickerPicture(sticker.key, tint);
  picture.style.padding = `${insetOf(pack)}px`;
  picture.style.setProperty("--bt-turn", `${turnAt(index)}deg`);
  picture.style.setProperty("--bt-tilt-easing", STICKER_TILT.easing);
  picture.style.setProperty("--bt-tilt-time", `${STICKER_TILT.duration}ms`);
  const tile = button("bt-sticker-tile", sticker.name, picture);
  tile.addEventListener("click", onPick);
  return tile;
}

/**
 * The card of the sticker, or of the arrow: each has its own. Its head holds
 * its name, with a way to search the stickers on one side and the way out
 * on the other. Under it comes what belongs to the group: the sticker
 * packs, each a tile with one of its stickers, or the colour arrows are
 * drawn in and the lines to draw. Then the stickers themselves. Touching
 * one puts it on the page and shuts the card.
 */
export function stickerPanel(
  scope: Scope,
  options: {
    group: "stickers" | "arrows";
    state: StickerPanelState;
    tools: ToolState;
    onSticker: (key: string, tint: number) => void;
    onLine: (type: LineType) => void;
    /** Called when the arrow colour changes, so the arrow in the tray takes it. */
    onTint: () => void;
    onDismiss: () => void;
  },
): HTMLElement {
  const { state } = options;
  const pictures = STICKER_PACKS.filter((pack) => !pack.tintable);
  const arrows = STICKER_PACKS.filter((pack) => pack.tintable);
  const onArrows = options.group === "arrows" && arrows.length > 0;
  let searching = false;
  let query = "";
  const packNow = () => pictures.find((pack) => pack.id === state.pack) ?? pictures[0] ?? null;
  const tintOf = (pack: StickerPack) => (pack.tintable ? state.arrowTint : 0);

  const head = el("div", "bt-card-head bt-card-head-tall");
  const choices = el("div", "bt-sticker-choices");
  const list = el("div", "bt-sticker-list");
  const scroller = el("div", "bt-sticker-scroll", list);
  const card = el("div", "bt-sheet bt-picker-card bt-sticker-card", head, choices, scroller);
  attrs(card, { role: "dialog", "aria-label": onArrows ? "Arrows" : "Stickers" });

  // The list dissolves at an edge where it goes on, instead of being cut straight across by the card.
  const fade = () => {
    scroller.classList.toggle("bt-fade-top", scroller.scrollTop > 0);
    scroller.classList.toggle("bt-fade-bottom", scroller.scrollTop + scroller.clientHeight < scroller.scrollHeight - 1);
  };
  scroller.addEventListener("scroll", fade, { passive: true });
  if (typeof ResizeObserver !== "undefined") {
    const watcher = new ResizeObserver(fade);
    watcher.observe(scroller);
    watcher.observe(list);
    scope.onDispose(() => watcher.disconnect());
  }

  const showHead = () => {
    if (searching) {
      const search = field({
        placeholder: "Search stickers",
        leading: "search",
        pill: true,
        maxLength: 60,
        onInput: (text) => {
          query = text.trim();
          showList();
        },
      });
      search.input.value = query;
      head.replaceChildren(
        el("div", "bt-row bt-search-row", el("div", "bt-grow", search.element), headButton("close", "Close sticker search", () => {
          searching = false;
          query = "";
          showAll();
        })),
      );
      queueMicrotask(() => search.input.focus());
    } else {
      head.replaceChildren(
        // Search looks through the stickers; the arrows are few enough to see at once.
        onArrows ? el("span", "bt-head-room") : headButton("search", "Search stickers", () => {
          searching = true;
          showAll();
        }),
        el("div", "bt-card-title", onArrows ? "Arrows" : "Stickers"),
        headButton("close", "Close", options.onDismiss),
      );
    }
  };

  const showChoices = () => {
    choices.replaceChildren();
    // A search looks through everything at once, so the choices of one group step aside.
    if (searching) return;
    if (onArrows) {
      const row = el("div", "bt-arrow-colours");
      attrs(row, { role: "radiogroup" });
      ARROW_COLOURS.forEach((argb, index) =>
        row.append(
          swatch(
            argb === 0 ? ARROWS_AS_DRAWN : css(argb),
            () => argb === state.arrowTint,
            argb === 0 ? "Arrows as drawn" : `Arrow colour ${index + 1}`,
            () => {
              state.arrowTint = argb;
              options.onTint();
              showList();
            },
            scope,
            22,
          ),
        ),
      );
      choices.append(el("div", "bt-label", "Colour"), row);
      return;
    }
    const packs = el("div", "bt-packs");
    attrs(packs, { role: "radiogroup" });
    const current = packNow();
    for (const pack of pictures) {
      const cover = stickerCover(pack);
      const tile = button("bt-pack", `${pack.name} pack`, cover ? stickerPicture(cover.key, 0, "bt-pack-picture") : null);
      attrs(tile, { role: "radio", "aria-checked": String(pack === current) });
      tile.addEventListener("click", () => {
        state.pack = pack.id;
        showChoices();
        showList();
      });
      packs.append(tile);
    }
    choices.append(packs);
    if (current) {
      const count = current.stickers.length;
      choices.append(el("div", "bt-row bt-pack-name", el("div", "bt-label bt-ink bt-grow", current.name), el("div", "bt-note bt-quiet", `${count} ${count === 1 ? "sticker" : "stickers"}`)));
    }
  };

  const showList = () => {
    list.replaceChildren();
    list.classList.toggle("bt-five", !searching && onArrows);
    if (searching) {
      const sought = query.toLowerCase();
      const found: { sticker: Sticker; pack: StickerPack }[] = [];
      if (sought !== "") {
        for (const pack of STICKER_PACKS) {
          // The name of a pack finds everything in it.
          const all = pack.name.toLowerCase().includes(sought);
          for (const sticker of pack.stickers) {
            if (all || sticker.name.toLowerCase().includes(sought) || sticker.tags.some((tag) => tag.toLowerCase().includes(sought))) found.push({ sticker, pack });
          }
        }
      }
      if (found.length === 0) {
        list.append(el("div", "bt-note bt-quiet bt-span bt-search-note", sought === "" ? "Type a name to find a sticker." : "No sticker is called that."));
      }
      found.forEach(({ sticker, pack }, index) => {
        const tint = tintOf(pack);
        list.append(stickerTile(sticker, pack, tint, index, () => options.onSticker(sticker.key, tint)));
      });
    } else if (onArrows) {
      // Lines first: arrows to draw, which stretch and bend and keep their heads the same size.
      const lines = el(
        "div",
        "bt-span bt-lines",
        el("div", "bt-label bt-ink", "Lines"),
        tiles(scope, {
          choices: LINE_TYPES,
          picked: () => (options.tools.tool === "arrow" ? options.tools.arrowType : null),
          label: (type) => LINE_TYPE_NAMES[type],
          glyph: arrowTypeGlyph,
          width: 64,
          onPick: options.onLine,
        }),
      );
      list.append(lines, el("div", "bt-span bt-label bt-ink", "Arrow stickers"));
      for (const pack of arrows) {
        pack.stickers.forEach((sticker, index) => list.append(stickerTile(sticker, pack, state.arrowTint, index, () => options.onSticker(sticker.key, state.arrowTint))));
      }
    } else {
      const pack = packNow();
      pack?.stickers.forEach((sticker, index) => list.append(stickerTile(sticker, pack, 0, index, () => options.onSticker(sticker.key, 0))));
    }
    // A list of its own for each thing shown, so a pack or a group always opens at its top.
    scroller.scrollTop = 0;
    requestAnimationFrame(fade);
  };

  const showAll = () => {
    showHead();
    showChoices();
    showList();
  };
  showAll();
  return card;
}

// ---- The sticker and the arrow in the tray ---------------------------------------------------

/**
 * The sticker or the arrow, standing in its own slot of the tray, shown as a
 * sticker cut from its sheet: a white border round it and a soft shadow under
 * it. The cut-out is made once for each colour and kept.
 */
export function stickerStandArt(which: "face" | "arrow", tint: () => number, scope: Scope): HTMLElement {
  const key = which === "face" ? STICKER_MARKS.face : STICKER_MARKS.arrow;
  const holder = el("div", "bt-stand-art");
  const stand = StickerStand[which];
  const margin = 12;
  holder.style.left = `calc(50% + ${StickerStand.left(which) - margin}px)`;
  holder.style.top = `${32 + StickerStand.top(which, 0) - margin}px`;
  holder.style.width = holder.style.height = `${stand.side + margin * 2}px`;
  let made = "";
  const make = () => {
    const colour = which === "arrow" ? tint() : 0;
    const name = `${colour}@${devicePixelRatio}`;
    if (made === name) return;
    const cut = dieCut(key, colour, stand.side, margin);
    if (!cut) return;
    made = name;
    holder.replaceChildren(cut);
  };
  scope.watch(make);
  // The drawing is read when the tray is made, so it is nearly always in hand already.
  const stop = onStickerArt(make);
  scope.onDispose(stop);
  return holder;
}

/**
 * Makes a sticker of a drawing: the drawing itself, on a white sheet that
 * follows its outline a little way out, with a soft shadow falling straight
 * down from the sheet. This is how a sticker cut from its backing looks, and
 * how the tools beside it in the tray are lit. Null until the drawing is in hand.
 */
function dieCut(key: string, tint: number, side: number, margin: number): HTMLCanvasElement | null {
  const image = stickerImage(key);
  const size = stickerArtSize(key);
  if (!image || !size) return null;
  // The tray is drawn a size up, and the screen may have more pixels than points.
  const scale = TRAY_SCALE * Math.max(1, devicePixelRatio || 1);
  const extent = side + margin * 2;
  const pixels = Math.ceil(extent * scale);
  const canvas = (width: number) => {
    const made = document.createElement("canvas");
    made.width = width;
    made.height = width;
    return made;
  };
  const fit = Math.min(side / size.width, side / size.height);
  const [drawnWidth, drawnHeight] = [size.width * fit, size.height * fit];

  const drawing = canvas(pixels);
  const drawingContext = drawing.getContext("2d");
  if (!drawingContext) return null;
  drawingContext.setTransform(scale, 0, 0, scale, (margin + (side - drawnWidth) / 2) * scale, (margin + (side - drawnHeight) / 2) * scale);
  if (!drawStickerArt(drawingContext, key, tint, drawnWidth, drawnHeight)) return null;

  // The sheet: the drawing's own outline in white, stamped round a small circle so that it grows by the border.
  const sheet = canvas(pixels);
  const sheetContext = sheet.getContext("2d")!;
  const border = StickerStand.BORDER * scale;
  const stamps = 28;
  for (let stamp = 0; stamp < stamps; stamp++) {
    const angle = (2 * Math.PI * stamp) / stamps;
    sheetContext.drawImage(drawing, Math.cos(angle) * border, Math.sin(angle) * border);
  }
  sheetContext.drawImage(drawing, 0, 0);
  sheetContext.globalCompositeOperation = "source-in";
  sheetContext.fillStyle = "#fff";
  sheetContext.fillRect(0, 0, pixels, pixels);

  // The shadow: the sheet's outline, blurred and let fall, then the sheet and the drawing over it.
  const result = canvas(pixels);
  const context = result.getContext("2d")!;
  context.shadowColor = StickerStand.SHADOW_COLOR;
  // Android blurs by a radius; its spread is about 0.58 of that, plus half a pixel.
  context.shadowBlur = 2 * (0.57735 * StickerStand.SHADOW_BLUR * scale + 0.5);
  context.shadowOffsetY = StickerStand.SHADOW_DROP * scale;
  context.drawImage(sheet, 0, 0);
  context.shadowColor = "transparent";
  context.drawImage(drawing, 0, 0);
  result.className = "bt-stand-canvas";
  result.style.width = result.style.height = `${extent}px`;
  return result;
}
