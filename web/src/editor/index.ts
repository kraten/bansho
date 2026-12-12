/*
 * The editor's chrome: everything on the editor screen but the page canvas
 * and the tool tray, as Android's `ui/editor` draws it. `EditorChrome` is the
 * whole of it; its parts can be used alone.
 */

export { EditorChrome, trayShown, type EditorChromeCallbacks, type EditorChromeOptions, type EditorChromeState, type EditorStatus } from "./editorChrome";
export { hideTip } from "./controls";
export { TopBars, type TopBarsCallbacks, type TopBarsState } from "./topBars";
export { SelectionBar, type SelectionBarCallbacks, type SelectionBarState } from "./selectionBar";
export { PagesPanel, type PagesPanelCallbacks, type PagesPanelState, type ThumbnailPainter } from "./pagesPanel";
export { PaperCard, type PaperCardOptions } from "./paperCard";
export {
  ExportDialogs,
  openCutoutFailure,
  openNameDialog,
  openPaperDialog,
  openPictureFailure,
  openRenameDialog,
  type CutoutFailure,
  type ExportState,
  type PictureFailure,
} from "./dialogs";
export { TABLE_MAX_COLUMNS, TABLE_MAX_ROWS, type TableEdit } from "./selectionCards";
export * from "./model";
export * from "./placement";
export * from "./selectionChrome";
export { drawPattern, drawSheet, TEMPLATE_NAMES, TONE_NAMES } from "./paperArt";
