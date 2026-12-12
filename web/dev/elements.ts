/*
 * A page for checking the web's painters by eye against Android's renders:
 * every paper in every tone, every sticker pack, web cards and tables on
 * light and night paper, pictures with erasing, and one page holding every
 * kind of element at once. Served by `npm run dev` at /dev/elements.html; it
 * is not part of the build.
 */

import { drawElement } from "../src/ink/draw";
import { drawPaper } from "../src/ink/paper";
import { setBlobSource, onPictureArrived } from "../src/ink/pictures";
import { newSticker, newTable } from "../src/ink/place";
import { fittedTable } from "../src/ink/tables";
import { onFontLoaded } from "../src/ink/text";
import { webCardSize } from "../src/ink/webCards";
import { brushSpec } from "../src/model/brush";
import type {
  ImageElement,
  KeptElement,
  PageElement,
  ShapeElement,
  StickerElement,
  StrokeElement,
  TableElement,
  TextElement,
  WebElement,
} from "../src/model/pageFile";
import { strokePoints } from "../src/model/strokePoints";
import { vectorStyle } from "../src/model/vector";
import { STICKER_PACKS, onStickerArt, placedStickerSize } from "../src/stickers/shelf";
import { A4, PAPER_TEMPLATES, PAPER_TONES, type PaperTemplate, type PaperTone } from "../src/store/types";

const boards = document.getElementById("boards")!;
const redraws: (() => void)[] = [];
const redrawAll = (): void => redraws.forEach((redraw) => redraw());
onStickerArt(redrawAll);
onPictureArrived(redrawAll);
onFontLoaded(redrawAll);

// ---- Pictures, made here: nothing is fetched -------------------------------------------

const TEAL_GOLD = "1".repeat(64);
const DUSK = "2".repeat(64);
const MISSING = "3".repeat(64);

/** A picture of a diagonal wash, as the reference's stand-in pictures are. */
async function wash(from: string, to: string, width: number, height: number): Promise<Blob> {
  const canvas = new OffscreenCanvas(width, height);
  const ctx = canvas.getContext("2d")!;
  const gradient = ctx.createLinearGradient(0, 0, width, height);
  gradient.addColorStop(0, from);
  gradient.addColorStop(1, to);
  ctx.fillStyle = gradient;
  ctx.fillRect(0, 0, width, height);
  return canvas.convertToBlob({ type: "image/png" });
}

const blobs = new Map<string, Promise<Blob>>([
  [TEAL_GOLD, wash("#417c6d", "#e4bf63", 640, 480)],
  [DUSK, wash("#3a5a7c", "#f0b07a", 800, 600)],
]);
setBlobSource(async (hash) => (await blobs.get(hash)) ?? null);

// ---- Boards ------------------------------------------------------------------------------

interface Sheet {
  readonly width: number;
  readonly height: number;
  readonly paper: PaperTemplate;
  readonly tone: PaperTone;
}

function section(title: string): HTMLElement {
  const heading = document.createElement("h2");
  heading.textContent = title;
  const row = document.createElement("div");
  row.className = "row";
  boards.append(heading, row);
  return row;
}

/** A canvas showing a sheet and the elements on it, drawn again whenever art, a picture or a font arrives. */
function board(parent: HTMLElement, caption: string, sheet: Sheet, scale: number, elements: readonly PageElement[]): void {
  const figure = document.createElement("figure");
  const canvas = document.createElement("canvas");
  const label = document.createElement("figcaption");
  label.textContent = caption;
  figure.append(canvas, label);
  parent.append(figure);
  const ratio = window.devicePixelRatio || 1;
  canvas.style.width = `${sheet.width * scale}px`;
  canvas.style.height = `${sheet.height * scale}px`;
  canvas.width = Math.round(sheet.width * scale * ratio);
  canvas.height = Math.round(sheet.height * scale * ratio);
  const ctx = canvas.getContext("2d")!;
  const sorted = [...elements].sort((a, b) => a.z - b.z);
  const draw = (): void => {
    ctx.setTransform(1, 0, 0, 1, 0, 0);
    ctx.clearRect(0, 0, canvas.width, canvas.height);
    ctx.setTransform(scale * ratio, 0, 0, scale * ratio, 0, 0);
    drawPaper(ctx, sheet);
    for (const element of sorted) drawElement(ctx, element, { pageWidth: sheet.width, dark: sheet.tone === "night" });
  };
  draw();
  redraws.push(draw);
}

let serial = 0;
const id = (): string => `dev-${++serial}`;
const at = (x: number, y: number): [number, number, number, number, number, number] => [1, 0, 0, 1, x, y];

// ---- Papers --------------------------------------------------------------------------------

{
  const row = section("Papers, as Android's Paper.kt rules them");
  for (const template of PAPER_TEMPLATES) board(row, `${template}, A4`, { ...A4, paper: template, tone: "white" }, 0.32, []);
  for (const template of PAPER_TEMPLATES) {
    board(row, `${template}, A4 on its side`, { width: A4.height, height: A4.width, paper: template, tone: "white" }, 0.32, []);
  }
  const tones = section("Tones");
  for (const tone of PAPER_TONES) {
    for (const template of PAPER_TEMPLATES) board(tones, `${template}, ${tone}`, { ...A4, paper: template, tone }, 0.22, []);
  }
}

// ---- Stickers ------------------------------------------------------------------------------

/** A pack laid out in a grid, each sticker at its placed size, centred in its cell. */
function gallery(packId: string, columns: number, tint: number, cell: number, caption: string): void {
  const pack = STICKER_PACKS.find((p) => p.id === packId)!;
  const rowsNeeded = Math.ceil(pack.stickers.length / columns);
  const elements: StickerElement[] = pack.stickers.map((sticker, i) => {
    const size = placedStickerSize(sticker.key)!;
    const fit = Math.min(1, (cell * 0.9) / Math.max(size.width, size.height));
    const width = size.width * fit;
    const height = size.height * fit;
    const x = (i % columns) * cell + (cell - width) / 2;
    const y = Math.floor(i / columns) * cell + (cell - height) / 2;
    return { type: "sticker", id: id(), z: i, transform: at(x, y), sticker: sticker.key, width, height, tint };
  });
  board(section(caption), caption, { width: columns * cell, height: rowsNeeded * cell, paper: "blank", tone: "white" }, 1, elements);
}

gallery("cheeky-piggies", 5, 0, 100, "Cheeky Piggies");
gallery("contorted", 5, 0, 100, "Contorted Stickers");
gallery("paper", 5, 0, 100, "Paper");
gallery("arrows", 16, 0, 72, "Arrows, as drawn");
gallery("arrows", 16, 0xff2563eb, 72, "Arrows, tinted blue");
gallery("arrows", 16, 0xffe53935, 72, "Arrows, tinted red");

// ---- Web cards and tables ------------------------------------------------------------------

function webAndTables(tone: PaperTone): PageElement[] {
  const linkTitle = "Mitochondrion - Wikipedia";
  const linkSize = webCardSize("link", linkTitle);
  const url = "https://en.wikipedia.org/wiki/Mitochondrion";
  const web = (fields: Partial<WebElement> & Pick<WebElement, "kind">): WebElement => ({
    type: "web",
    id: id(),
    z: 0,
    transform: at(0, 0),
    url,
    title: "",
    description: "",
    site: "",
    image: null,
    width: 320,
    height: 96,
    ...fields,
  });
  const table: TableElement = fittedTable({
    ...newTable(3, 3, { x: 0, y: 0 }, undefined, { fontSize: 13, color: tone === "night" ? 0xfff1efea : 0xff1b1c20 }),
    transform: at(20, 300),
    cells: [
      ["Organelle", "Job", "Found in"],
      ["Mitochondrion", "Makes energy from food, as ATP", "Animals and plants"],
      ["Chloroplast", "Photosynthesis", "Plants"],
    ],
  });
  const pig = newSticker("cheeky-piggies/love-blows", 0, { x: 690, y: 500 }, { width: 760, height: 560 })!;
  return [
    web({ kind: "link", title: linkTitle, width: linkSize.width, height: linkSize.height, transform: at(20, 20), z: 1 }),
    web({
      kind: "card",
      title: linkTitle,
      description: "A mitochondrion is an organelle found in the cells of most eukaryotes, such as animals, plants and fungi.",
      site: "en.wikipedia.org",
      image: TEAL_GOLD,
      transform: at(20, 60),
      z: 2,
    }),
    web({ kind: "card", title: "A page without a picture", description: "Its words take the whole card.", site: "en.wikipedia.org", transform: at(20, 180), z: 3 }),
    web({
      kind: "video",
      url: "https://www.youtube.com/watch?v=URUJD5NEXC8",
      title: "The cell: a tour of the organelles",
      image: TEAL_GOLD,
      width: 320,
      height: 228,
      transform: at(400, 20),
      z: 4,
    }),
    web({ kind: "video", url: "https://youtu.be/URUJD5NEXC8", title: "", width: 240, height: 171, transform: at(400, 270), z: 5 }),
    { ...table, z: 6 },
    { ...pig, z: 7, extra: { link: "https://example.org/pigs" } },
  ];
}

{
  const row = section("Web cards and a table, on white and on night paper");
  board(row, "white", { width: 760, height: 560, paper: "blank", tone: "white" }, 1, webAndTables("white"));
  board(row, "night", { width: 760, height: 560, paper: "blank", tone: "night" }, 1, webAndTables("night"));
}

// ---- Pictures --------------------------------------------------------------------------------

{
  const row = section("Pictures: erased, turned, and with their file missing");
  const erased: ImageElement = {
    type: "image",
    id: id(),
    z: 1,
    transform: at(20, 20),
    file: DUSK,
    width: 240,
    height: 180,
    erased: [
      { points: [40, 40], radius: 14 },
      { points: [80, 120, 120, 90, 160, 130, 200, 100], radius: 9 },
    ],
  };
  const turned: ImageElement = {
    ...erased,
    id: id(),
    z: 2,
    erased: [],
    file: TEAL_GOLD,
    width: 160,
    height: 120,
    transform: [Math.cos(0.3), Math.sin(0.3), -Math.sin(0.3), Math.cos(0.3), 330, 30],
  };
  const missing: ImageElement = { ...erased, id: id(), z: 3, erased: [], file: MISSING, width: 160, height: 120, transform: at(540, 40) };
  board(row, "on ruled paper, so the erasing shows the lines beneath", { width: 720, height: 230, paper: "ruled", tone: "white" }, 1, [erased, turned, missing]);
}

// ---- Everything at once ------------------------------------------------------------------

{
  const row = section("Every kind on one page");
  const samples = Array.from({ length: 40 }, (_, i) => ({ x: 40 + i * 6, y: 120 + Math.sin(i / 3) * 10, t: i * 8, pressure: 0.6 }));
  const stroke: StrokeElement = {
    type: "stroke",
    id: id(),
    z: 1,
    transform: at(0, 0),
    brush: brushSpec("pen", 0xff1b1c20, 2.5),
    points: strokePoints(samples, "stylus", { pressure: true, tilt: false, orientation: false }),
    extra: { link: "bansho://page/0190f2a1-0000-7000-8000-000000000002" },
  };
  const shape: ShapeElement = {
    type: "shape",
    id: id(),
    z: 2,
    transform: at(330, 90),
    shape: {
      kind: "rectangle",
      style: vectorStyle(0xff1c2120, { fillColor: 0xffffec99, fillStyle: "hachure", roundEdges: true }),
      seed: 7,
      width: 140,
      height: 70,
      points: [],
      lineType: "straight",
      startHead: "none",
      endHead: "none",
    },
  };
  const words: TextElement = {
    type: "text",
    id: id(),
    z: 3,
    transform: at(40, 60),
    text: "Every kind, together",
    width: 260,
    height: 20,
    fontSize: 18,
    color: 0xff27479b,
    font: "",
    autoWidth: false,
    bold: true,
    italic: false,
    underline: false,
    strike: false,
    align: "start",
  };
  const star = newSticker("paper/star", 0, { x: 540, y: 120 }, A4)!;
  const arrowSticker = newSticker("arrows/arrow-28", 0xff2563eb, { x: 120, y: 230 }, A4)!;
  const picture: ImageElement = { type: "image", id: id(), z: 6, transform: at(220, 200), file: TEAL_GOLD, width: 160, height: 120, erased: [{ points: [30, 30, 130, 90], radius: 6 }] };
  const card: WebElement = {
    type: "web",
    id: id(),
    z: 7,
    transform: at(40, 360),
    kind: "card",
    url: "https://en.wikipedia.org/wiki/Cell_(biology)",
    title: "Cell (biology)",
    description: "The cell is the basic structural and functional unit of all forms of life.",
    site: "en.wikipedia.org",
    image: DUSK,
    width: 320,
    height: 96,
  };
  const table: TableElement = { ...newTable(2, 2, { x: 480, y: 410 }, A4), z: 8, cells: [["Kind", "Count"], ["Stickers", "229"]] };
  const kept: KeptElement = {
    type: "kept",
    id: id(),
    z: 9,
    transform: at(400, 220),
    record: { type: "hologram", width: 150, height: 80 },
    box: { width: 150, height: 80 },
  };
  board(row, "ruled, white", { ...A4, height: 520, paper: "ruled", tone: "white" }, 1, [
    stroke,
    shape,
    words,
    { ...star, z: 4 },
    { ...arrowSticker, z: 5 },
    picture,
    card,
    table,
    kept,
  ]);
}
