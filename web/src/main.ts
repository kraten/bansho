import "./styles.css";
import { Editor } from "./app/editor";
import { PageStore, loadTools, saveTools } from "./app/store";
import { Surface } from "./app/surface";
import { TOOLS, restoreTools, type Tool } from "./app/tools";
import { PageReadError, decodePage, encodePage } from "./model/pageFile";
import { Bars, Toast } from "./ui/bars";
import { h } from "./ui/dom";
import { onFontLoaded } from "./ink/text";
import { TOOL_KEYS, Tray } from "./ui/tray";

const root = document.getElementById("app")!;
const stage = h("main", { class: "stage", "aria-label": "Page. Write with a pen, a mouse or a finger." });
const toast = new Toast();
const store = new PageStore((message) => toast.show(message));
const editor = new Editor(store.load());
const tools = restoreTools(loadTools());

const tray = new Tray(tools, () => {
  saveTools(tools);
  surface.toolChanged();
  refresh();
});
const fileInput = h("input", { type: "file", accept: ".json,application/json", hidden: "" });
const bars = new Bars({
  undo() {
    surface.finishTyping();
    editor.undo();
  },
  redo() {
    surface.finishTyping();
    editor.redo();
  },
  open: () => fileInput.click(),
  saveCopy,
  clear() {
    if (editor.page.elements.length === 0) return;
    surface.finishTyping();
    editor.replace({ ...editor.page, elements: [] });
    toast.show("Page cleared", () => editor.undo());
  },
  lasso: () => tray.pick(tools.tool === "lasso" ? "pen" : "lasso"),
  fingers(mode) {
    tools.fingerMode = mode;
    saveTools(tools);
    refresh();
  },
  duplicate: () => surface.duplicateSelection(),
  remove: () => surface.deleteSelection(),
  done: () => surface.clearSelection(),
});

tray.element.prepend(toast.element);
root.append(stage, bars.title, bars.selection, bars.actions, tray.element, fileInput);
const surface = new Surface(stage, editor, () => tools);
surface.onSelectionChange(() => refresh());
// Words wait for their font, then are drawn again in it.
onFontLoaded(() => surface.redraw());

function refresh(): void {
  const strokes = editor.page.elements.filter((e) => e.type === "stroke").length;
  bars.update({
    strokes,
    others: editor.page.elements.length - strokes,
    canUndo: editor.canUndo,
    canRedo: editor.canRedo,
    lasso: tools.tool === "lasso",
    fingers: tools.fingerMode,
    selected: surface.selectionCount,
  });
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
    surface.finishTyping();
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
  surface.finishTyping();
  const blob = new Blob([encodePage(editor.page)], { type: "application/json" });
  const url = URL.createObjectURL(blob);
  const link = h("a", { href: url, download: "scratch-page.json" });
  link.click();
  setTimeout(() => URL.revokeObjectURL(url), 1000);
}

// ---- Keys ---------------------------------------------------------------------------------

const KEY_TOOLS = new Map<string, Tool>(TOOLS.map((tool) => [TOOL_KEYS[tool].toLowerCase(), tool] as const));

window.addEventListener("keydown", (e) => {
  const target = e.target as HTMLElement | null;
  if (target && (target.tagName === "INPUT" || target.tagName === "TEXTAREA" || target.tagName === "SELECT" || target.isContentEditable)) return;
  const key = e.key.toLowerCase();
  if (surface.selectionCount > 0 && !e.ctrlKey && !e.metaKey && !e.altKey) {
    if (key === "delete" || key === "backspace") {
      e.preventDefault();
      surface.deleteSelection();
      return;
    }
    if (key === "escape") {
      surface.clearSelection();
      return;
    }
  }
  if ((e.ctrlKey || e.metaKey) && !e.altKey) {
    if (key === "a") {
      e.preventDefault();
      if (tools.tool !== "lasso") tray.pick("lasso");
      surface.selectAll();
    } else if (key === "d") {
      e.preventDefault();
      surface.duplicateSelection();
    } else if (key === "z") {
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
  const tool = KEY_TOOLS.get(key);
  if (!e.altKey && !e.shiftKey && tool) tray.pick(tool);
});
