import { DEFAULTS, ERASER_RADII, SHAPE_KINDS, presetOf, setPreset, withColorAt, type Tool, type ToolState } from "../app/tools";
import { LINE_TYPES } from "../model/vector";
import { colourDot, palettePanel } from "./colour";
import { stepSlider } from "./controls";
import { fontButton } from "./fonts";
import { arrowTypeGlyph, shapeGlyph } from "./glyphs";
import { Popup, abovePanel, aboveAnchor, attrs, button, el, icon, markup, setMarkup, type Scope } from "./kit";
import { LINE_TYPE_NAMES, SHAPE_NAMES, backgroundOrNull } from "./look";
import { toolPanel, type PanelContext } from "./panel";

/*
 * The menu that slides up from behind the tray with the options of the tool
 * in hand that are used most: Android's `SlideMenu` and `ToolMenu`. The rest
 * are on the tool's settings card, which its last button opens.
 */

/** A hairline between the groups of a menu. */
function divider(): HTMLElement {
  return el("span", "bt-menu-divider");
}

/**
 * A strip of options standing on the tray's upper edge. If its contents are
 * wider than the tray allows they scroll, and a round button at either end
 * says so and moves them on by a screenful. Whatever is given as `trailing`
 * stays at the far end and never scrolls away.
 */
export function slideMenu(scope: Scope, content: Node[], trailing: Node | null): HTMLElement {
  const row = el("div", "bt-menu-scroll", ...content);
  const back = button("bt-slide-button bt-slide-back", "Earlier options", markup(chevron(false)));
  const on = button("bt-slide-button bt-slide-on", "More options", markup(chevron(true)));
  const box = el("div", "bt-menu-scroll-box", row, back, on);
  const plate = el("div", "bt-menu-plate", box);
  if (trailing) plate.append(el("div", "bt-menu-trailing", el("span", "bt-menu-divider bt-menu-divider-end"), trailing));
  const ends = () => {
    back.hidden = row.scrollLeft <= 0;
    on.hidden = row.scrollLeft + row.clientWidth >= row.scrollWidth - 1;
  };
  back.addEventListener("click", () => row.scrollBy({ left: -row.clientWidth * 0.8, behavior: "smooth" }));
  on.addEventListener("click", () => row.scrollBy({ left: row.clientWidth * 0.8, behavior: "smooth" }));
  row.addEventListener("scroll", ends, { passive: true });
  if (typeof ResizeObserver !== "undefined") {
    const watcher = new ResizeObserver(ends);
    watcher.observe(row);
    scope.onDispose(() => watcher.disconnect());
  }
  back.hidden = on.hidden = true;
  requestAnimationFrame(ends);
  return plate;
}

/** The small round button that moves a menu on: a pale dot with a chevron. */
function chevron(forward: boolean): string {
  const turn = forward ? 1 : -1;
  const [cx, cy, reach] = [10, 10, 3];
  return (
    `<svg viewBox="0 0 20 20" width="20" height="20" aria-hidden="true">` +
    `<circle cx="10" cy="10" r="9.5" class="bt-slide-dot"/>` +
    `<path d="M${cx - (reach / 2) * turn} ${cy - reach}L${cx + (reach / 2) * turn} ${cy}L${cx - (reach / 2) * turn} ${cy + reach}" fill="none" class="bt-slide-chevron" stroke-width="1.5" stroke-linecap="round" stroke-linejoin="round"/>` +
    `</svg>`
  );
}

/** A small icon in a menu that can be picked: it sits on a patch of tone when it is. */
function menuGlyph(scope: Scope, label: string, picked: () => boolean, glyph: () => string, onClick: () => void): HTMLButtonElement {
  const art = el("span", "bt-menu-glyph-art");
  const node = button("bt-menu-glyph", label, art);
  attrs(node, { role: "radio" });
  node.addEventListener("click", onClick);
  scope.watch(() => {
    attrs(node, { "aria-checked": String(picked()) });
    setMarkup(art, glyph());
  });
  return node;
}

/** A worded choice in a menu. The one in force sits on a patch of tone. */
function menuChoice(scope: Scope, text: string, picked: () => boolean, onClick: () => void): HTMLButtonElement {
  const node = button("bt-menu-choice", null, text);
  attrs(node, { role: "radio" });
  node.addEventListener("click", onClick);
  scope.watch(() => {
    attrs(node, { "aria-checked": String(picked()) });
  });
  return node;
}

/**
 * The colours a tool keeps at hand. Tapping the one in use opens the wider
 * palette above it, and a pick from that replaces the colour in this place.
 */
function colourRow(scope: Scope, tools: ToolState, tool: Tool, edit: PanelContext["edit"]): HTMLElement {
  const row = el("div", "bt-colour-row");
  attrs(row, { role: "radiogroup" });
  const preset = () => presetOf(tools, tool)!;
  const palette = tool === "highlighter" ? DEFAULTS.HIGHLIGHT_PALETTE : DEFAULTS.PALETTE;
  let editing: Popup | null = null;
  scope.onDispose(() => editing?.close());
  preset().colors.forEach((_, index) => {
    const dot = colourDot(
      scope,
      () => preset().colors[index] ?? 0,
      () => index === preset().colorIndex,
      `Colour ${index + 1}`,
      () => {
        if (index !== preset().colorIndex) {
          edit((now) => setPreset(now, tool, { ...presetOf(now, tool)!, colorIndex: index }));
          return;
        }
        const inner = scope.child();
        const panel = palettePanel(inner, palette, () => preset().colors[index] ?? 0, (argb) => {
          editing?.close();
          inner.dispose();
          edit((now) => setPreset(now, tool, withColorAt(presetOf(now, tool)!, index, argb)));
        });
        editing = new Popup(panel, {
          anchor: dot,
          place: (anchor, card, window) => aboveAnchor(anchor, card, window),
          onDismiss: () => inner.dispose(),
        });
      },
    );
    row.append(dot);
  });
  return row;
}

/** Opens the card that holds every setting of the tool in hand. */
function settingsButton(scope: Scope, tool: Tool, context: PanelContext): HTMLButtonElement {
  const node = button("bt-settings", "Tool settings", icon("tune", "bt-icon-20"));
  let panel: { popup: Popup; scope: Scope } | null = null;
  const shut = () => {
    panel?.popup.close();
    panel?.scope.dispose();
    panel = null;
    attrs(node, { "aria-expanded": "false" });
  };
  node.addEventListener("click", () => {
    if (panel) {
      shut();
      return;
    }
    const inner = scope.child();
    const card = toolPanel(inner, tool, context, shut);
    const popup = new Popup(card, {
      anchor: node,
      place: (anchor, size, window) => abovePanel(anchor, size, window),
      onDismiss: shut,
      rise: true,
    });
    panel = { popup, scope: inner };
    attrs(node, { "aria-expanded": "true" });
  });
  attrs(node, { "aria-expanded": "false" });
  scope.onDispose(shut);
  return node;
}

/** The options of one tool that are used most, on the strip above the tray. The rest are on its settings card. */
export function toolMenu(scope: Scope, tool: Tool, context: PanelContext): HTMLElement {
  const { tools, edit } = context;
  const content: Node[] = [];
  switch (tool) {
    case "pen":
    case "ballpoint":
    case "highlighter":
    case "shape":
    case "text":
    case "arrow": {
      const preset = () => presetOf(tools, tool)!;
      if (tool === "shape") {
        const kinds = el(
          "div",
          "bt-menu-glyphs",
          ...SHAPE_KINDS.map((kind) =>
            menuGlyph(scope, SHAPE_NAMES[kind], () => tools.shapeKind === kind, () => shapeGlyph(kind, backgroundOrNull(tools.shapeLook)), () =>
              edit((now) => (now.shapeKind = kind)),
            ),
          ),
        );
        attrs(kinds, { role: "radiogroup" });
        content.push(kinds, divider());
      }
      if (tool === "arrow") {
        const types = el(
          "div",
          "bt-menu-glyphs",
          ...LINE_TYPES.map((type) =>
            menuGlyph(scope, LINE_TYPE_NAMES[type], () => tools.arrowType === type, () => arrowTypeGlyph(type), () => edit((now) => (now.arrowType = type))),
          ),
        );
        attrs(types, { role: "radiogroup" });
        content.push(types, divider());
      }
      if (tool === "text") {
        content.push(fontButton(scope, () => tools.textFont, (id) => edit((now) => (now.textFont = id)), true), divider());
      }
      content.push(
        stepSlider(
          scope,
          preset().sizes.map((_, index) => `${tool === "text" ? "Letter size" : "Width"} ${index + 1}`),
          () => preset().sizeIndex,
          (index) => edit((now) => setPreset(now, tool, { ...presetOf(now, tool)!, sizeIndex: index })),
        ),
        divider(),
        colourRow(scope, tools, tool, edit),
      );
      break;
    }
    case "eraser": {
      const modes = el(
        "div",
        "bt-menu-choices",
        menuChoice(scope, "Whole stroke", () => tools.eraserMode === "stroke", () => edit((now) => (now.eraserMode = "stroke"))),
        menuChoice(scope, "Precise", () => tools.eraserMode === "precise", () => edit((now) => (now.eraserMode = "precise"))),
      );
      attrs(modes, { role: "radiogroup" });
      content.push(
        modes,
        divider(),
        stepSlider(scope, ERASER_RADII.map((_, index) => `Eraser size ${index + 1}`), () => tools.eraserIndex, (index) => edit((now) => (now.eraserIndex = index))),
      );
      break;
    }
    case "hand":
      break;
    case "lasso":
      content.push(el("span", "bt-menu-hint", "Tap a thing to pick it up, or draw a loop around several."));
      break;
  }
  return slideMenu(scope, content, tool === "lasso" ? null : settingsButton(scope, tool, context));
}
