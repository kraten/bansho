import "./styles.css";
import { Editor } from "./app/editor";
import { PageStore, loadTools, saveTools } from "./app/store";
import { Surface } from "./app/surface";
import { restoreTools, type Tool } from "./app/tools";
import { PageReadError, decodePage, encodePage } from "./model/pageFile";
import { Bars, Toast } from "./ui/bars";
import { h } from "./ui/dom";
import { Tray } from "./ui/tray";

const root = document.getElementById("app")!;
const stage = h("main", { class: "stage", "aria-label": "Page. Write with a pen, a mouse or a finger." });
const toast = new Toast();
const store = new PageStore((message) => toast.show(message));
const editor = new Editor(store.load());
const tools = restoreTools(loadTools());

const tray = new Tray(tools, () => {
  saveTools(tools);
  surface.toolChanged();
});
const fileInput = h("input", { type: "file", accept: ".json,application/json", hidden: "" });
const bars = new Bars({
  undo: () => editor.undo(),
  redo: () => editor.redo(),
  open: () => fileInput.click(),
  saveCopy,
  clear() {
    if (editor.page.strokes.length === 0) return;
    editor.replace({ ...editor.page, strokes: [] });
    toast.show("Page cleared", () => editor.undo());
  },
});

tray.element.prepend(toast.element);
root.append(stage, bars.title, bars.actions, tray.element, fileInput);
const surface = new Surface(stage, editor, () => tools);

function refresh(): void {
  bars.update({ strokes: editor.page.strokes.length, canUndo: editor.canUndo, canRedo: editor.canRedo });
}
editor.onChange((page) => {
  store.save(page);
  refresh();
});
refresh();

// Saved at once when the tab is put away or closed, not only after the pen pauses.
document.addEventListener("visibilitychange", () => {
  if (document.visibilityState === "hidden") store.flush();
});
window.addEventListener("pagehide", () => store.flush());

// ---- Page files in and out ----------------------------------------------------------------

async function openFile(file: File): Promise<void> {
  try {
    const page = decodePage(await file.text());
    editor.replace(page);
    toast.show(`Opened ${file.name}`, () => editor.undo());
  } catch (error) {
    if (error instanceof PageReadError && error.reason === "newer-version") {
      toast.show(`${file.name} was written by a newer Bansho. Update this page to open it.`);
    } else {
      toast.show(`${file.name} is not a Bansho page.`);
    }
  }
}

fileInput.addEventListener("change", () => {
  const file = fileInput.files?.[0];
  fileInput.value = "";
  if (file) void openFile(file);
});

window.addEventListener("dragover", (e) => {
  if (e.dataTransfer?.types.includes("Files")) e.preventDefault();
});
window.addEventListener("drop", (e) => {
  const file = e.dataTransfer?.files[0];
  if (!file) return;
  e.preventDefault();
  void openFile(file);
});

/** A copy of the page as a file, made here and handed to the browser's own download. */
function saveCopy(): void {
  const blob = new Blob([encodePage(editor.page)], { type: "application/json" });
  const url = URL.createObjectURL(blob);
  const link = h("a", { href: url, download: "scratch-page.json" });
  link.click();
  setTimeout(() => URL.revokeObjectURL(url), 1000);
}

// ---- Keys ---------------------------------------------------------------------------------

const TOOL_KEYS: Record<string, Tool> = { p: "pen", b: "ballpoint", h: "highlighter", e: "eraser" };

window.addEventListener("keydown", (e) => {
  const target = e.target as HTMLElement | null;
  if (target && (target.tagName === "INPUT" || target.tagName === "TEXTAREA" || target.isContentEditable)) return;
  const key = e.key.toLowerCase();
  if ((e.ctrlKey || e.metaKey) && !e.altKey) {
    if (key === "z") {
      e.preventDefault();
      if (e.shiftKey) editor.redo();
      else editor.undo();
    } else if (key === "y") {
      e.preventDefault();
      editor.redo();
    } else if (key === "s") {
      e.preventDefault();
      saveCopy();
    } else if (key === "o") {
      e.preventDefault();
      fileInput.click();
    }
    return;
  }
  if (!e.altKey && !e.shiftKey && TOOL_KEYS[key]) tray.pick(TOOL_KEYS[key]);
});
