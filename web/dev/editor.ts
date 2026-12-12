/*
 * A page for checking the editor's chrome in a browser: the bars, menus,
 * cards, panels and dialogs over a grey canvas with a white page, as the
 * Android renders show them (`EditorScreenTest`). Every control acts on a
 * pretend notebook here, so each can be clicked and seen to work.
 *
 * Scenes, by the address's hash: #pen (the default), #selection, #words,
 * #near-top, #shape, #arrow, #picture, #table, #linked, #zoomed, #locked,
 * #save-failed, #export, #too-large, #missing, #fetching, #picture-failed,
 * #focused and #chrome (the selection frame alone, as `selection-*.png`).
 * Add ?bare to hide the list of scenes.
 */

import "../src/ui/theme.css";
import { drawPaper } from "../src/ink/paper";
import type { FingerMode } from "../src/app/tools";
import type { Paper } from "../src/store/types";
import { vectorStyle } from "../src/model/vector";
import {
  EditorChrome,
  KNOB_OFFSET,
  KNOB_RADIUS,
  REACH_ROOM,
  drawSelectionChrome,
  frameAround,
  pointOf,
  type EditorChromeState,
  type PageInfo,
  type Point,
  type SelectionInfo,
  type SelectionWords,
} from "../src/editor";

// ---- A pretend notebook ----------------------------------------------------------------------

const A4 = { width: 595, height: 842 };
let nextId = 6;
const ruled: Paper = { template: "ruled", tone: "white" };
let pages: PageInfo[] = Array.from({ length: 5 }, (_, i) => ({ id: `p${i}`, number: i + 1, paper: ruled, ...A4, version: 0 }));
const log: string[] = [];
// What the controls asked for, for a test driving this page to read.
Object.assign(window, { editorLog: log });

function numbered(list: PageInfo[]): PageInfo[] {
  return list.map((page, index) => ({ ...page, number: index + 1 }));
}

const base: EditorChromeState = {
  status: "ready",
  title: "Organic Chemistry",
  pages,
  currentPage: 1,
  zoomPercent: 100,
  canUndo: true,
  canRedo: false,
  lasso: false,
  fingerMode: "auto",
  selection: null,
  saveFailed: false,
  export: { kind: "idle" },
  locked: false,
  pageFlow: "vertical",
  typing: false,
  focused: false,
  fetchingPreview: false,
  cuttingOut: false,
  pictureFailure: null,
  cutoutFailure: null,
};

const ink = 0xff1c2120;
const words: SelectionWords = { font: "lora", fontSize: 18, bold: true, italic: false, underline: false, strike: false, align: "start" };
const scenes: Record<string, Partial<EditorChromeState>> = {
  pen: {},
  selection: { lasso: true, selection: { left: 450, top: 260, right: 750, bottom: 380, count: 4 } },
  words: { lasso: true, selection: { left: 450, top: 260, right: 650, bottom: 350, count: 1, words } },
  "near-top": { lasso: true, selection: { left: 450, top: 20, right: 650, bottom: 100, count: 1 } },
  shape: {
    lasso: true,
    selection: {
      left: 450, top: 310, right: 650, bottom: 450, count: 1,
      look: { style: vectorStyle(ink, { roundEdges: true }), lines: false, boxes: true, roundable: true, kind: "rectangle", lineType: null, startHead: null, endHead: null },
    },
  },
  arrow: {
    lasso: true,
    selection: {
      left: 450, top: 310, right: 750, bottom: 380, count: 1,
      look: { style: vectorStyle(ink, { roughness: 1 }), lines: true, boxes: false, roundable: false, kind: null, lineType: "curved", startHead: "none", endHead: "arrow" },
    },
  },
  picture: { lasso: true, selection: { left: 450, top: 260, right: 650, bottom: 410, count: 1, canRecolour: false, picture: true } },
  table: { lasso: true, selection: { left: 450, top: 260, right: 650, bottom: 350, count: 1, table: { rows: 3, columns: 3, header: true } } },
  linked: { lasso: true, selection: { left: 450, top: 260, right: 650, bottom: 350, count: 1, link: "https://en.wikipedia.org/wiki/Cell" } },
  zoomed: { zoomPercent: 180 },
  locked: { locked: true },
  "save-failed": { saveFailed: true },
  export: { saveFailed: true, export: { kind: "working", done: 3, total: 12 } },
  "too-large": { export: { kind: "tooLarge" } },
  missing: { status: "missing" },
  fetching: { fetchingPreview: true },
  "picture-failed": { pictureFailure: "notAPicture" },
  focused: { focused: true },
};

let state: EditorChromeState = { ...base };

function set(change: Partial<EditorChromeState>): void {
  state = { ...state, ...change };
  chrome.update(state);
  paint();
}

function note(entry: string): void {
  log.push(entry);
  console.info(`[editor] ${entry}`);
  logView.textContent = log.slice(-6).join("\n");
}

// ---- The canvas: grey, with a white page on it -----------------------------------------------

const root = document.getElementById("app")!;
root.style.cssText = "position:fixed;inset:0;background:var(--tone-canvas);overflow:hidden;font:var(--type-body)";
const canvas = document.createElement("canvas");
canvas.style.cssText = "position:absolute;inset:0;width:100%;height:100%";
canvas.setAttribute("aria-label", "Page");
root.append(canvas);

/** A wavy line of handwriting, as the Android renders' page has. */
function squiggle(ctx: CanvasRenderingContext2D, x: number, y: number, length: number, seed: number): void {
  ctx.beginPath();
  for (let i = 0; i <= length; i += 4) {
    const wave = Math.sin(i / 11 + seed) * 3 + Math.sin(i / 4.3 + seed * 2) * 1.2;
    if (i === 0) ctx.moveTo(x + i, y + wave);
    else ctx.lineTo(x + i, y + wave);
  }
  ctx.stroke();
}

function drawPage(ctx: CanvasRenderingContext2D, paper: Paper, width: number, seed: number): void {
  const scale = width / A4.width;
  ctx.save();
  ctx.scale(scale, scale);
  drawPaper(ctx, { width: A4.width, height: A4.height, paper: paper.template, tone: paper.tone });
  ctx.strokeStyle = paper.tone === "night" ? "#f1efea" : "#1c2120";
  ctx.lineWidth = 1.4;
  ctx.lineJoin = "round";
  ctx.lineCap = "round";
  const lines = 6 + (seed % 5);
  for (let i = 0; i < lines; i++) squiggle(ctx, 66, 96 + i * 24, 180 + ((seed * 37 + i * 53) % 200), seed + i);
  ctx.restore();
}

function paint(): void {
  const ratio = window.devicePixelRatio || 1;
  const width = root.clientWidth;
  const height = root.clientHeight;
  canvas.width = Math.round(width * ratio);
  canvas.height = Math.round(height * ratio);
  const ctx = canvas.getContext("2d")!;
  ctx.setTransform(ratio, 0, 0, ratio, 0, 0);
  ctx.clearRect(0, 0, width, height);
  if (location.hash === "#chrome") {
    paintChromeRenders(ctx);
    return;
  }
  if (state.status === "missing") return;
  // As the Android test stands its picture of a page: 16 down from the top, as tall as the rest allows.
  const pageHeight = height - 16;
  const pageWidth = pageHeight * (A4.width / A4.height);
  const left = (width - pageWidth) / 2;
  ctx.save();
  ctx.translate(left, 16);
  const page = state.pages[state.currentPage];
  drawPage(ctx, page?.paper ?? ruled, pageWidth, 7);
  ctx.restore();
  const selection = state.selection;
  if (selection && !state.locked && !state.focused) {
    // The selection's box is what the bar keeps clear of: the frame with its knob and room round them, as Android reports it.
    const frame = frameAround(selection.left + REACH_ROOM, selection.top + KNOB_OFFSET + KNOB_RADIUS + 2, selection.right - REACH_ROOM, selection.bottom - REACH_ROOM);
    const corners = ([[-1, -1], [1, -1], [1, 1], [-1, 1]] as const).map(([sx, sy]) => pointOf(frame, sx * frame.halfW, sy * frame.halfH));
    drawSelectionChrome(ctx, { corners: corners as [Point, Point, Point, Point], resizable: !selection.look?.lines, sides: !!selection.words });
  }
}

/** The four pictures of `SelectionChromeTest`, side by side, each 300 by 280 as theirs are 600 by 560 at twice the density. */
function paintChromeRenders(ctx: CanvasRenderingContext2D): void {
  const cases: { degrees: number; turning: boolean; dark: boolean; points: boolean }[] = [
    { degrees: 0, turning: false, dark: false, points: false },
    { degrees: 30, turning: true, dark: false, points: false },
    { degrees: 0, turning: false, dark: false, points: true },
    { degrees: -45, turning: false, dark: true, points: false },
  ];
  cases.forEach((one, index) => {
    const ox = (index % 2) * 300;
    const oy = Math.floor(index / 2) * 280;
    ctx.save();
    ctx.translate(ox, oy);
    ctx.fillStyle = one.dark ? "#1b2421" : "#ffffff";
    ctx.fillRect(0, 0, 300, 280);
    const upright = frameAround(70, 110, 230, 190);
    const frame = { ...upright, angle: (one.degrees * Math.PI) / 180 };
    const corners = ([[-1, -1], [1, -1], [1, 1], [-1, 1]] as const).map(([sx, sy]) => pointOf(frame, sx * frame.halfW, sy * frame.halfH));
    drawSelectionChrome(ctx, {
      corners: corners as [Point, Point, Point, Point],
      darkPaper: one.dark,
      turning: one.turning,
      ...(one.points ? { points: [{ x: 75, y: 185 }, { x: 150, y: 120 }, { x: 225, y: 185 }] } : {}),
    });
    ctx.restore();
  });
}

// ---- The chrome, acting on the pretend notebook ----------------------------------------------

const chrome = new EditorChrome(
  {
    back: () => note("back"),
    rename: (name) => {
      note(`rename:${name}`);
      set({ title: name });
    },
    lasso: () => {
      note(`lasso:${!state.lasso}`);
      set({ lasso: !state.lasso });
    },
    setFingerMode: (mode: FingerMode) => {
      note(`fingers:${mode}`);
      set({ fingerMode: mode });
    },
    undo: () => {
      note("undo");
      set({ canRedo: true });
    },
    redo: () => {
      note("redo");
      set({ canRedo: false });
    },
    goToPage: (index) => {
      note(`goto:${index}`);
      set({ currentPage: index });
    },
    addPage: (after) => {
      note(`add:${after}`);
      pages = numbered([...pages.slice(0, after + 1), { id: `p${nextId++}`, number: 0, paper: pages[after]?.paper ?? ruled, ...A4, version: 0 }, ...pages.slice(after + 1)]);
      set({ pages, currentPage: after + 1 });
    },
    duplicatePage: (index) => {
      note(`duplicatePage:${index}`);
      const page = pages[index]!;
      pages = numbered([...pages.slice(0, index + 1), { ...page, id: `p${nextId++}` }, ...pages.slice(index + 1)]);
      set({ pages });
    },
    deletePage: (index) => {
      note(`deletePage:${index}`);
      pages = numbered(pages.filter((_, i) => i !== index));
      set({ pages, currentPage: Math.min(state.currentPage, pages.length - 1) });
    },
    movePage: (from, to) => {
      note(`move:${from}>${to}`);
      const moved = [...pages];
      const [page] = moved.splice(from, 1);
      moved.splice(to, 0, page!);
      pages = numbered(moved);
      set({ pages });
    },
    setPaper: (index, paper) => {
      note(`paper:${index}:${paper.template}:${paper.tone}`);
      pages = pages.map((page, i) => (i === index ? { ...page, paper, version: page.version + 1 } : page));
      set({ pages });
    },
    fitWidth: () => {
      note("fit");
      set({ zoomPercent: 100 });
    },
    exportPdf: () => {
      note("export");
      let done = 0;
      const total = 5;
      set({ export: { kind: "working", done, total } });
      const step = window.setInterval(() => {
        done += 1;
        if (done > total) {
          window.clearInterval(step);
          set({ export: { kind: "ready", reducedQuality: true } });
        } else {
          set({ export: { kind: "working", done, total } });
        }
      }, 450);
    },
    dismissExport: () => {
      note("dismissExport");
      set({ export: { kind: "idle" } });
    },
    deleteSelection: () => {
      note("selection:delete");
      set({ selection: null });
    },
    duplicateSelection: () => note("selection:duplicate"),
    recolorSelection: (argb) => note(`selection:colour:${(argb >>> 0).toString(16)}`),
    restyleWords: (edit) => {
      note(`words:${JSON.stringify(edit)}`);
      const current = state.selection?.words;
      if (!current || !state.selection) return;
      const changed: { -readonly [K in keyof SelectionWords]: SelectionWords[K] } = { ...current };
      if (edit.kind === "size") changed.fontSize = edit.points;
      else if (edit.kind === "font") changed.font = edit.id;
      else if (edit.kind === "align") changed.align = edit.align;
      else changed[edit.kind] = edit.on;
      set({ selection: { ...state.selection, words: changed } });
    },
    clearSelection: () => {
      note("selection:done");
      set({ selection: null });
    },
    arrangeSelection: (move) => note(`selection:arrange:${move}`),
    restyleSelection: (edit) => {
      note(`selection:style:${JSON.stringify(edit)}`);
      const look = state.selection?.look;
      if (edit.kind === "background" && look && state.selection) {
        const argb = (edit as { argb: number }).argb;
        set({ selection: { ...state.selection, look: { ...look, style: { ...look.style, fillColor: argb } } } });
      }
    },
    setLocked: (locked) => {
      note(`locked:${locked}`);
      set({ locked });
    },
    setPageFlow: (flow) => {
      note(`flow:${flow}`);
      set({ pageFlow: flow });
    },
    dismissPictureFailure: () => {
      note("pictureFailureRead");
      set({ pictureFailure: null });
    },
    removeBackground: () => note("selection:cutout"),
    dismissCutoutFailure: () => {
      note("cutoutFailureRead");
      set({ cutoutFailure: null });
    },
    linkSelection: (link) => {
      note(`link:${link}`);
      if (state.selection) set({ selection: { ...state.selection, link } });
    },
    editTable: (edit) => {
      note(`table:${edit}`);
      const table = state.selection?.table;
      if (!table || !state.selection) return;
      const next = { rows: table.rows, columns: table.columns, header: table.header };
      if (edit === "addRow") next.rows += 1;
      else if (edit === "addColumn") next.columns += 1;
      else if (edit === "removeRow") next.rows -= 1;
      else if (edit === "removeColumn") next.columns -= 1;
      else next.header = !next.header;
      set({ selection: { ...state.selection, table: next } as SelectionInfo });
    },
  },
  {
    thumbnail: (page, target) => {
      const ctx = target.getContext("2d")!;
      drawPage(ctx, page.paper, target.width, page.number * 3 + page.version);
    },
  },
);
root.append(chrome.element);

// ---- Scenes ----------------------------------------------------------------------------------

const logView = document.createElement("pre");
logView.style.cssText =
  "position:fixed;right:12px;bottom:12px;margin:0;max-width:280px;font:11px/1.4 ui-monospace,monospace;color:var(--tone-quiet);pointer-events:none;white-space:pre-wrap;text-align:right";
const sceneList = document.createElement("nav");
sceneList.style.cssText = "position:fixed;left:12px;bottom:72px;display:flex;flex-direction:column;gap:2px;font:12px/1.3 var(--face-text)";
for (const name of [...Object.keys(scenes), "chrome"]) {
  const link = document.createElement("a");
  link.href = `#${name}`;
  link.textContent = name;
  link.style.color = "var(--tone-quiet)";
  sceneList.append(link);
}
if (!new URLSearchParams(location.search).has("bare")) document.body.append(sceneList, logView);

function showScene(): void {
  const name = location.hash.slice(1) || "pen";
  pages = numbered(Array.from({ length: 5 }, (_, i) => ({ id: `p${i}`, number: i + 1, paper: ruled, ...A4, version: 0 })));
  chrome.element.hidden = name === "chrome";
  state = { ...base, pages, ...(scenes[name] ?? {}) };
  chrome.update(state);
  paint();
}

window.addEventListener("hashchange", showScene);
new ResizeObserver(() => paint()).observe(root);
document.body.style.margin = "0";
showScene();
