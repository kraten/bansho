import "../ui/theme.css";
import "./tray.css";

/*
 * The tool tray at the foot of the page, and everything that opens from it:
 * the web's port of Android's `ui/editor/tray`.
 */

export { mountTray, type Tray, type TrayCallbacks } from "./tray";
export { TRAY_REACH, TRAY_REACH_WITH_MENU, TRAY_SCALE } from "./stand";
export { TOOL_KEYS, TOOL_NAMES } from "./panel";
export {
  colourCard,
  fillCard,
  lookOptions,
  selectionStyleCard,
  withLookEdit,
  type CardContent,
  type LookEdit,
  type LookState,
  type SelectionLook,
  type StyleEdit,
} from "./look";
export { anyColour, colourDot, colourPicker, palettePanel, swapPalette } from "./colour";
export { fontChoices, fontButton } from "./fonts";
export { swatch } from "./controls";
export { Scope, closeAllPopups } from "./kit";
