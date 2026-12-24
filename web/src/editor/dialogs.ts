/*
 * The editor's dialogs: renaming the notebook (`NameDialog`), the paper of
 * one page (`PagePaperDialog`), sharing as a PDF (`ExportDialogs`) and the
 * notices that say why something did not happen (`Notice`).
 */

import { h } from "../ui/dom";
import { toneColor } from "../ink/paper";
import { PAPER_TEMPLATES, PAPER_TONES, type Paper, type PaperTemplate, type PaperTone } from "../store/types";
import { button, field, openDialog, openNotice, sectionLabel, swatch, textAction, type PopupHandle } from "./controls";
import { TEMPLATE_NAMES, TONE_NAMES, drawSheet, sharpCanvas } from "./paperArt";

export interface NameDialogOptions {
  readonly title: string;
  readonly initial: string;
  readonly placeholder: string;
  readonly confirm: string;
  readonly onConfirm: (name: string) => void;
  readonly onDismiss: () => void;
}

/** A dialog that asks for one line of text (`NameDialog`). Enter gives it, as Save does. */
export function openNameDialog(options: NameDialogOptions): PopupHandle {
  let handle: PopupHandle | null = null;
  const submit = (): void => {
    handle?.close();
    options.onConfirm(name.input.value);
  };
  const dismiss = (): void => {
    handle?.close();
    options.onDismiss();
  };
  const name = field({ value: options.initial, placeholder: options.placeholder, onDone: submit, label: options.title });
  handle = openDialog({
    title: options.title,
    body: [name.element],
    actions: [textAction("Cancel", dismiss), button(options.confirm, submit, "primary")],
    onDismiss: dismiss,
  });
  return handle;
}

/** The notebook's rename dialog, as the more menu opens it. */
export function openRenameDialog(title: string, onRename: (name: string) => void, onDismiss: () => void = () => {}): PopupHandle {
  return openNameDialog({
    title: "Rename notebook",
    initial: title,
    placeholder: "Untitled",
    confirm: "Save",
    onConfirm: onRename,
    onDismiss,
  });
}

/** A small sheet showing a paper pattern, with its name under it (`PaperChoice`). */
function paperChoice(template: PaperTemplate, tone: PaperTone, selected: boolean, onClick: () => void): HTMLButtonElement {
  // Chosen, the sheet stands inside a blue edge, four pixels in.
  const inset = selected ? 4 : 0;
  const { canvas, ctx } = sharpCanvas(54 - inset * 2, 72 - inset * 2);
  // The sheet decides how large it is shown, as it is smaller on a phone.
  canvas.style.width = canvas.style.height = "";
  drawSheet(ctx, template, 54 - inset * 2, 72 - inset * 2, tone);
  const choice = h(
    "button",
    { type: "button", class: "ed-paper-choice", role: "radio", "aria-checked": String(selected), "aria-label": TEMPLATE_NAMES[template] },
    h("span", { class: "ed-paper-choice-sheet" }, canvas),
    h("span", { class: "ed-paper-choice-name", "aria-hidden": "true" }, TEMPLATE_NAMES[template]),
  );
  choice.addEventListener("click", onClick);
  return choice;
}

/** Lets the paper of one page be changed after the fact (`PagePaperDialog`). Nothing changes until "Use this paper". */
export function openPaperDialog(current: Paper, onApply: (paper: Paper) => void, onDismiss: () => void = () => {}): PopupHandle {
  let template = current.template;
  let tone = current.tone;
  const choices = h("div", { class: "ed-paper-choices", role: "radiogroup", "aria-label": "Paper" });
  const tones = h("div", { class: "ed-swatches", role: "radiogroup", "aria-label": "Paper colour" });
  const render = (): void => {
    choices.replaceChildren(
      ...PAPER_TEMPLATES.map((option) =>
        paperChoice(option, tone, option === template, () => {
          template = option;
          render();
          focusChecked(choices);
        }),
      ),
    );
    tones.replaceChildren(
      ...PAPER_TONES.map((option) =>
        swatch({
          color: toneColor(option),
          selected: option === tone,
          label: TONE_NAMES[option],
          onClick: () => {
            tone = option;
            render();
            focusChecked(tones);
          },
        }),
      ),
    );
  };
  render();
  let handle: PopupHandle | null = null;
  const dismiss = (): void => {
    handle?.close();
    onDismiss();
  };
  handle = openDialog({
    title: "Paper for this page",
    maxWidth: 480,
    body: [choices, h("div", { class: "ed-paper-tones" }, sectionLabel("Paper colour"), tones)],
    actions: [
      textAction("Cancel", dismiss),
      button(
        "Use this paper",
        () => {
          handle?.close();
          onApply({ template, tone });
        },
        "primary",
      ),
    ],
    onDismiss: dismiss,
  });
  return handle;
}

/** After a choice redraws a row, the choice made keeps the keyboard's focus. */
function focusChecked(row: HTMLElement): void {
  row.querySelector<HTMLElement>('[aria-checked="true"]')?.focus({ preventScroll: true });
}

/** Where sharing as a PDF has got to (Android's `ExportState`). */
export type ExportState =
  | { readonly kind: "idle" }
  | { readonly kind: "working"; readonly done: number; readonly total: number }
  | { readonly kind: "ready"; readonly reducedQuality: boolean }
  | { readonly kind: "tooLarge" }
  | { readonly kind: "failed" };

/**
 * The dialogs of sharing as a PDF (`ExportDialogs`): its progress while it is
 * written, which cannot be dismissed since writing cannot stop half way, then
 * a notice when it could not be done or was done at reduced sharpness.
 * Handing the file on is the caller's: this only shows where it stands.
 */
export class ExportDialogs {
  private popup: PopupHandle | null = null;
  private shown = "";
  private bar: { done: HTMLElement; words: HTMLElement } | null = null;

  constructor(private readonly onDismiss: () => void) {}

  update(state: ExportState): void {
    const key = state.kind === "ready" ? `ready:${state.reducedQuality}` : state.kind;
    if (state.kind === "working" && this.shown === "working" && this.bar) {
      this.progress(state.done, state.total);
      return;
    }
    if (key === this.shown) return;
    this.popup?.close();
    this.popup = null;
    this.bar = null;
    this.shown = key;
    const dismiss = (): void => {
      this.popup?.close();
      this.popup = null;
      this.shown = "idle";
      this.onDismiss();
    };
    switch (state.kind) {
      case "working": {
        const words = h("p", { class: "ed-dialog-text" });
        const done = h("span", { class: "ed-progress-done" });
        const track = h("div", { class: "ed-progress", role: "progressbar", "aria-valuemin": "0" }, done, h("span", { class: "ed-progress-rest" }));
        this.bar = { done, words };
        this.popup = openDialog({ title: "Sharing as PDF", body: [words, track], actions: [], onDismiss: () => {} });
        this.progress(state.done, state.total);
        break;
      }
      case "ready":
        if (state.reducedQuality) {
          this.popup = openNotice("PDF ready", "Imported pages were written at reduced sharpness to fit in memory.", dismiss);
        }
        break;
      case "tooLarge":
        this.popup = openNotice("Sharing as PDF", "This notebook has too many imported pages to share as one PDF yet.", dismiss);
        break;
      case "failed":
        this.popup = openNotice("Sharing as PDF", "The PDF could not be written. Check that there is storage left.", dismiss);
        break;
      case "idle":
        break;
    }
  }

  private progress(done: number, total: number): void {
    if (!this.bar) return;
    this.bar.words.textContent = `Writing PDF, page ${Math.max(done, 1)} of ${total}`;
    const share = total === 0 ? 0 : Math.min(done / total, 1);
    this.bar.done.style.width = `${share * 100}%`;
    this.bar.done.hidden = share === 0;
    this.bar.done.parentElement?.setAttribute("aria-valuemax", String(total));
    this.bar.done.parentElement?.setAttribute("aria-valuenow", String(done));
  }
}

/** Why a picture did not come in (Android's `PictureImporter.Failure`). */
export type PictureFailure = "tooLarge" | "notAPicture" | "unreadable";

const PICTURE_FAILURES: Record<PictureFailure, string> = {
  tooLarge: "It is larger than 40 MB.",
  notAPicture: "It is not a picture this app can read.",
  unreadable: "It could not be read. Try saving it to the device first.",
};

/** Says why the last picture asked for did not come in. */
export function openPictureFailure(reason: PictureFailure, onClose: () => void): PopupHandle {
  let handle: PopupHandle | null = null;
  handle = openNotice("That picture did not come in", PICTURE_FAILURES[reason], () => {
    handle?.close();
    onClose();
  });
  return handle;
}

/** Why a picture's background could not be taken out (Android's `Cutouts.Failure`). */
export type CutoutFailure = "missing" | "nothingFound" | "unavailable";

const CUTOUT_FAILURES: Record<CutoutFailure, string> = {
  missing: "This picture's file is not on this tablet yet. Try again once it has synced.",
  nothingFound: "Nothing in this picture stood out from its background.",
  unavailable: "The subject finder could not be reached.",
};

/** Says why the last background could not be taken out. */
export function openCutoutFailure(reason: CutoutFailure, onClose: () => void): PopupHandle {
  let handle: PopupHandle | null = null;
  handle = openNotice("The background stayed", CUTOUT_FAILURES[reason], () => {
    handle?.close();
    onClose();
  });
  return handle;
}
