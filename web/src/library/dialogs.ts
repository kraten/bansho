/*
 * The library's dialogs, as Android's `LibraryDialogs.kt`: a new notebook,
 * a name to give, a question before something that cannot be undone, where to
 * move something, and the open-source licences.
 */

import { accentRulingColor, rulingColor, toneColor } from "../ink/paper";
import { PAPER_TEMPLATES, PAPER_TONES, type FolderRecord, type Paper, type PaperTemplate, type PaperTone } from "../store/types";
import { h } from "../ui/dom";
import { choiceRow, filledButton, glyph, sectionLabel, swatch, textAction, textField, chooseSwatch } from "./controls";
import { openDialog, type DialogHandle } from "./dialog";
import { COVER_COLOURS, folderTint, folderTree } from "./state";
import { S } from "./strings";
import { folderMark } from "./tiles";

/** What a new notebook was last made with, so the next one starts the same way. */
export interface NewNotebookPrefs {
  readonly paper: Paper;
  readonly landscape: boolean;
  readonly letterSize: boolean;
  readonly cover: number;
}

export function newNotebookDialog(
  host: HTMLElement,
  prefs: NewNotebookPrefs,
  onCreate: (title: string, prefs: NewNotebookPrefs) => void,
  onDismiss: () => void,
): DialogHandle {
  let template = prefs.paper.template;
  let tone = prefs.paper.tone;
  let landscape = prefs.landscape;
  let letter = prefs.letterSize;
  let cover = mod(prefs.cover, COVER_COLOURS.length);
  const create = () => onCreate(field.input.value, { paper: { template, tone }, landscape, letterSize: letter, cover });
  const field = textField({ value: "", placeholder: S.untitled, label: S.untitled, onDone: create });

  const papers = h("div", { class: "lib-paper-choices", role: "radiogroup", "aria-label": S.dialogPaper });
  const drawPapers = () => {
    papers.replaceChildren(
      ...PAPER_TEMPLATES.map((option) =>
        paperChoice(option, tone, option === template, () => {
          template = option;
          drawPapers();
        }),
      ),
    );
  };
  drawPapers();

  const tones = h("div", { class: "lib-swatch-row", role: "radiogroup", "aria-label": S.dialogPaperTone });
  tones.append(
    ...PAPER_TONES.map((option) => {
      const button = swatch({
        color: toneColor(option),
        selected: option === tone,
        label: toneLabel(option),
        onClick: () => {
          tone = option;
          chooseSwatch(tones, button);
          drawPapers();
        },
      });
      return button;
    }),
  );
  const covers = h("div", { class: "lib-swatch-row", role: "radiogroup", "aria-label": S.dialogCover });
  covers.append(
    ...COVER_COLOURS.map((color, index) => {
      const button = swatch({
        color,
        selected: index === cover,
        label: S.coverColourLabel(index + 1),
        onClick: () => {
          cover = index;
          chooseSwatch(covers, button);
        },
      });
      return button;
    }),
  );

  const sizes = choiceRow([S.sizeA4, S.sizeLetter], letter ? 1 : 0, (index) => (letter = index === 1));
  const turns = choiceRow([S.portrait, S.landscape], landscape ? 1 : 0, (index) => (landscape = index === 1));
  sizes.classList.add("lib-choice-row--size");
  turns.classList.add("lib-choice-row--turn");

  const content = h(
    "div",
    { class: "lib-new-notebook" },
    field.element,
    h("div", { class: "lib-dialog-group lib-dialog-group--paper" }, sectionLabel(S.dialogPaper), papers),
    h(
      "div",
      { class: "lib-dialog-colours" },
      h("div", { class: "lib-dialog-group lib-dialog-group--tight" }, sectionLabel(S.dialogPaperTone), tones),
      h("div", { class: "lib-dialog-group lib-dialog-group--tight" }, sectionLabel(S.dialogCover), covers),
    ),
    h("div", { class: "lib-dialog-group lib-dialog-group--paper" }, sectionLabel(S.dialogSize), h("div", { class: "lib-size-row" }, sizes, turns)),
  );
  return openDialog(host, {
    title: S.newNotebook,
    maxWidth: 520,
    content: [content],
    actions: [textAction(S.cancel, onDismiss), filledButton(S.create, create, "primary")],
    onDismiss,
  });
}

/** A small sheet showing a paper pattern, with its name under it (`PaperChoice`). */
function paperChoice(template: PaperTemplate, tone: PaperTone, selected: boolean, onClick: () => void): HTMLButtonElement {
  const name = paperLabel(template);
  const canvas = h("canvas", { class: "lib-paper-sheet", "aria-hidden": "true" });
  const button = h(
    "button",
    {
      type: "button",
      class: `lib-paper-choice${selected ? " lib-paper-choice--selected" : ""}`,
      role: "radio",
      "aria-checked": String(selected),
      "aria-label": name,
    },
    h("span", { class: "lib-paper-frame" }, canvas),
    h("span", { class: "lib-paper-name" }, name),
  );
  button.addEventListener("click", onClick);
  // Drawn once the sheet has its size on the page.
  requestAnimationFrame(() => drawPaperChoice(canvas, template, tone));
  return button;
}

function drawPaperChoice(canvas: HTMLCanvasElement, template: PaperTemplate, tone: PaperTone): void {
  const width = canvas.clientWidth;
  const height = canvas.clientHeight;
  if (width <= 0 || height <= 0) return;
  const scale = window.devicePixelRatio || 1;
  canvas.width = Math.round(width * scale);
  canvas.height = Math.round(height * scale);
  const ctx = canvas.getContext("2d");
  if (!ctx) return;
  ctx.scale(scale, scale);
  ctx.fillStyle = toneColor(tone);
  ctx.fillRect(0, 0, width, height);
  const rule = rulingColor(tone);
  const accent = accentRulingColor(tone);
  const step = 8;
  const hair = 1;
  const line = (color: string, x0: number, y0: number, x1: number, y1: number, widthOf = hair) => {
    ctx.strokeStyle = color;
    ctx.lineWidth = widthOf;
    ctx.beginPath();
    ctx.moveTo(x0, y0);
    ctx.lineTo(x1, y1);
    ctx.stroke();
  };
  switch (template) {
    case "blank":
      return;
    case "ruled":
      for (let y = step * 1.6; y < height - step * 0.6; y += step) line(rule, 0, y, width, y);
      return;
    case "grid":
      forEachStep(height, step, (y) => line(rule, 0, y, width, y));
      forEachStep(width, step, (x) => line(rule, x, 0, x, height));
      return;
    case "dots":
      ctx.fillStyle = accent;
      forEachStep(height, step, (y) =>
        forEachStep(width, step, (x) => {
          ctx.beginPath();
          ctx.arc(x, y, hair * 0.9, 0, Math.PI * 2);
          ctx.fill();
        }),
      );
      return;
    case "cornell": {
      // As the page itself has it: a title band, the cue column beside the notes, the summary.
      const head = step * 1.4;
      const cue = width * 0.3;
      const summary = height * 0.78;
      for (let y = head + step; y < summary - step * 0.5; y += step) line(rule, 0, y, width, y);
      for (let y = summary + step; y < height - step * 0.4; y += step) line(rule, 0, y, width, y);
      line(accent, 0, head, width, head, hair * 1.5);
      line(accent, cue, head, cue, summary, hair * 1.5);
      line(accent, 0, summary, width, summary, hair * 1.5);
      return;
    }
  }
}

/** Evenly spaced positions across `extent`, centred, with at least half a step of margin at both ends. */
function forEachStep(extent: number, step: number, block: (at: number) => void): void {
  const count = Math.floor((extent - step) / step) + 1;
  let position = (extent - (count - 1) * step) / 2;
  for (let i = 0; i < count; i++) {
    block(position);
    position += step;
  }
}

export function paperLabel(template: PaperTemplate): string {
  return { blank: S.paperBlank, ruled: S.paperRuled, grid: S.paperGrid, dots: S.paperDots, cornell: S.paperCornell }[template];
}

export function toneLabel(tone: PaperTone): string {
  return { white: S.toneWhite, ivory: S.toneIvory, mist: S.toneMist, night: S.toneNight }[tone];
}

/** A dialog that asks for one line of text. */
export function nameDialog(
  host: HTMLElement,
  options: { title: string; initial: string; placeholder: string; confirm: string; onConfirm: (name: string) => void; onDismiss: () => void },
): DialogHandle {
  const submit = () => options.onConfirm(field.input.value);
  const field = textField({ value: options.initial, placeholder: options.placeholder, label: options.title, onDone: submit });
  const handle = openDialog(host, {
    title: options.title,
    content: [field.element],
    actions: [textAction(S.cancel, options.onDismiss), filledButton(options.confirm, submit, "primary")],
    onDismiss: options.onDismiss,
  });
  field.input.select();
  return handle;
}

/** A dialog that asks before something that cannot be undone. */
export function confirmDialog(
  host: HTMLElement,
  options: { title: string; body: string; confirm: string; onConfirm: () => void; onDismiss: () => void; danger?: boolean },
): DialogHandle {
  return openDialog(host, {
    title: options.title,
    content: [h("p", { class: "lib-dialog-text" }, options.body)],
    actions: [
      textAction(S.cancel, options.onDismiss),
      filledButton(options.confirm, options.onConfirm, options.danger === false ? "primary" : "danger"),
    ],
    onDismiss: options.onDismiss,
  });
}

/** Past this depth a folder is set in no further, so a deep tree still fits its dialog. */
const MAX_SHOWN_DEPTH = 5;

/**
 * Where something can be moved: the top of the library, then every folder as
 * a tree, each inside the one it lives in. Where it is now is ticked. A folder
 * cannot go into itself or into a folder inside it, so those are shown, to
 * keep the tree whole, but cannot be chosen.
 */
export function moveDialog(
  host: HTMLElement,
  options: {
    folders: readonly FolderRecord[];
    current: string | null;
    excluded: ReadonlySet<string>;
    onMove: (folderId: string | null) => void;
    onDismiss: () => void;
  },
): DialogHandle {
  const here = options.current !== null && options.folders.some((f) => f.id === options.current) ? options.current : null;
  const list = h("div", { class: "lib-move-list", role: "radiogroup", "aria-label": S.moveToFolder });
  list.append(placeRow(S.topLevel, glyph("home", 22, "lib-place-home"), 0, here === null, true, () => options.onMove(null)));
  for (const node of folderTree(options.folders)) {
    const folder = node.folder;
    list.append(
      placeRow(folder.name, folderMark(folderTint(folder)), node.depth, folder.id === here, !options.excluded.has(folder.id), () =>
        options.onMove(folder.id),
      ),
    );
  }
  return openDialog(host, {
    title: S.moveToFolder,
    content: [list],
    actions: [textAction(S.cancel, options.onDismiss)],
    onDismiss: options.onDismiss,
  });
}

/** One place in the move dialog, set in by how deep it lies. */
function placeRow(name: string, icon: Element, depth: number, chosen: boolean, enabled: boolean, onClick: () => void): HTMLButtonElement {
  const row = h("button", {
    type: "button",
    role: "radio",
    "aria-checked": String(chosen),
    class: `lib-place${chosen ? " lib-place--chosen" : ""}${enabled || chosen ? "" : " lib-place--closed"}`,
  });
  row.style.setProperty("--depth", String(Math.min(depth, MAX_SHOWN_DEPTH)));
  if (!enabled && !chosen) row.disabled = true;
  row.append(h("span", { class: "lib-place-icon" }, icon), h("span", { class: "lib-place-name" }, name));
  if (chosen) row.append(glyph("check", 20, "lib-place-check"));
  row.addEventListener("click", () => {
    if (!chosen && enabled) onClick();
  });
  return row;
}

/**
 * The licences: the app's own, and the notices of the work by others that it
 * includes, from the repository's notices file. The notices are loaded only
 * when asked for.
 */
export function licencesDialog(host: HTMLElement, onDismiss: () => void): DialogHandle {
  const list = h("div", { class: "lib-licences" });
  const handle = openDialog(host, {
    title: S.licences,
    content: [list],
    actions: [textAction(S.close, onDismiss, "ink")],
    onDismiss,
  });
  const show = (text: string) => {
    list.replaceChildren(
      ...noticeParagraphs(text.split("\n")).map(([heading, paragraph]) =>
        h("p", { class: heading ? "lib-licence-heading" : "lib-licence-text" }, paragraph),
      ),
    );
  };
  show(OWN_LICENCE);
  import("../../../THIRD_PARTY_NOTICES.md?raw")
    .then((module: { default: string }) => show(module.default))
    .catch(() => undefined);
  return handle;
}

/** The first line of the notices, all that is said until they are read, or if they cannot be. */
const OWN_LICENCE = "Bansho is licensed under the GNU AGPL v3.0.";

/**
 * The notices file is Markdown, wrapped by hand: its lines are joined back
 * into paragraphs, its headings set apart (the title, which the dialog shows,
 * left out), list items started on their own and quotes shown as plain text.
 */
export function noticeParagraphs(lines: readonly string[]): [boolean, string][] {
  const out: [boolean, string][] = [];
  let current = "";
  const flush = () => {
    if (current.trim() !== "") out.push([false, current.trim()]);
    current = "";
  };
  for (const raw of lines) {
    const line = raw.trimEnd();
    const bare = line.replace(/^[> ]+/, "");
    if (line.startsWith("# ")) {
      flush();
    } else if (line.startsWith("#")) {
      flush();
      out.push([true, line.replace(/^[# ]+/, "")]);
    } else if (bare === "") {
      flush();
    } else if (bare.startsWith("- ")) {
      flush();
      current = `\u2022 ${bare.slice(2)}`;
    } else {
      current = current === "" ? bare : `${current} ${bare}`;
    }
  }
  flush();
  return out.map(([heading, text]) => [heading, text.replaceAll("`", "")]);
}

function mod(value: number, by: number): number {
  return ((value % by) + by) % by;
}
