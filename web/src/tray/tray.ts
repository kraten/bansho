import { colorOf, withColorAt, type ShapeKind, type Tool, type ToolState } from "../app/tools";
import { stickerImage, STICKER_MARKS } from "../stickers/shelf";
import { eraserArt, highlighterArt, linkCardArt, pencilArt, ballpointArt, printArt, SHAPE_YELLOW, tableCardArt, textKeyArt, trayShapeArt } from "./art";
import { insertPanel, tablePanel } from "./insert";
import { Popup, Scope, TRAY_EASE, aboveTool, animate, attrs, button, closeAllPopups, css, el, markup, repositionPopups, setMarkup } from "./kit";
import { SHAPE_NAMES, backgroundOrNull } from "./look";
import { toolMenu } from "./menu";
import { TOOL_NAMES, type PanelContext } from "./panel";
import { SHAPE_CIRCLE, SHAPE_SQUARE, SHAPE_TRIANGLE, SLOT_WIDTH, ShapeStand, TRAY_REACH, TRAY_REACH_WITH_MENU, TRAY_SHAPES, type TrayShape } from "./stand";
import { stickerPanel, stickerPanelState, stickerStandArt } from "./stickers";

/*
 * The layout, measurements, colours and behaviour of this tray follow the
 * edgeless toolbar of AFFiNE (https://github.com/toeverything/AFFiNE),
 * Copyright (c) 2022-present TOEVERYTHING PTE. LTD. and its affiliates, used
 * under the MIT licence. See THIRD_PARTY_NOTICES.md. It is the Android
 * tray of `ui/editor/tray/ToolTray.kt`, on the web.
 */

/** What the tray tells the editor. */
export interface TrayCallbacks {
  /** The tools changed: the tool in hand, or how one is set. Save them and draw with them. */
  changed(): void;
  /** The print was pressed: bring a picture in. */
  picture(): void;
  /** A web address to add, and whether with its preview. */
  web(url: string, preview: boolean): void;
  /** A table to add, its size chosen on the table card. */
  table(rows: number, columns: number): void;
  /** A sticker to put on the page, in `tint` for an arrow, or 0 as drawn. */
  sticker(key: string, tint: number): void;
  /** The eraser's card asked for the page to be cleared. */
  clearPage(): void;
}

/** The tray, once it stands in the page. */
export interface Tray {
  readonly element: HTMLElement;
  /** How far up from the bottom of the page the tray reaches with its menu shut, in CSS pixels: Android's `TrayReach`. */
  readonly reach: number;
  /** How far up it reaches with a menu open above it: Android's `TrayReachWithMenu`. */
  readonly reachWithMenu: number;
  /** Whether a menu stands above the tray just now. */
  readonly menuOpen: boolean;
  /**
   * Takes up a tool from outside the tray: a key, or the lasso in the bar.
   * The menu stays as it is, showing the new tool's options if it was open.
   */
  pick(tool: Tool): void;
  /** Shows the tools as they are now, after something else changed them. */
  refresh(): void;
  /** Puts away the menu and every card that opened from the tray. */
  closeMenus(): void;
  /** Takes the tray out of the page. */
  destroy(): void;
}

/** What slides out from behind the tray, or opens over it. */
type Open = "none" | "tool" | "stickers" | "arrows" | "insert" | "table";

/**
 * The tool tray: a strip floating at the foot of the page that holds every
 * tool, with the options of the one in hand sliding out from behind it.
 *
 * The tools stand in the tray with only their working ends showing, and the
 * one in hand stands a little taller. Tapping the tool in hand opens or
 * shuts its menu; tapping another picks it up and shows what it offers. The
 * last ones are not tools to hold but things to add, each with a card of its
 * own: the print asks for a picture, the link card opens the card for links,
 * the table card the card for a table, and the sticker and the arrow the
 * cards of stickers and of arrows to put on the page.
 *
 * `host` is the box the tray stands at the foot of; it should be positioned.
 */
export function mountTray(host: HTMLElement, tools: ToolState, callbacks: TrayCallbacks): Tray {
  const scope = new Scope();
  let open: Open = "none";
  const panelState = stickerPanelState();
  // The sticker and the arrow are read now, so they stand in the tray from its first frame.
  stickerImage(STICKER_MARKS.face);
  stickerImage(STICKER_MARKS.arrow);

  const refresh = () => {
    scope.refresh();
    syncMenu();
    syncCard();
    repositionPopups();
  };
  const edit = (change: (tools: ToolState) => void) => {
    change(tools);
    callbacks.changed();
    refresh();
  };
  const context: PanelContext = { tools, edit, clearPage: () => callbacks.clearPage() };

  /** A tool touched in the tray: another is taken up with its menu open; the one in hand is put down. */
  const pick = (tool: Tool) => {
    if (tools.tool !== tool) {
      open = "tool";
      edit((now) => (now.tool = tool));
    } else {
      open = "none";
      edit((now) => (now.tool = "hand"));
    }
  };
  /** A card's slot pressed: its card opens, or shuts if it was open. */
  const toggle = (card: Open) => {
    open = open === card ? "none" : card;
    refresh();
  };
  const pickShape = (shape: ShapeKind | null) => {
    if (shape === null || (tools.tool === "shape" && tools.shapeKind === shape)) {
      // The slot itself, or the shape already in use: as for any other tool.
      pick("shape");
    } else {
      // A shape picked straight from the tray is ready to draw with. Picking the tool
      // up shows its options, as for any tool; changing shape leaves them as they are.
      if (tools.tool !== "shape") open = "tool";
      edit((now) => {
        now.tool = "shape";
        now.shapeKind = shape;
      });
    }
  };

  // ---- The slots ----------------------------------------------------------------------------

  const slots = el("div", "bt-tray-row");
  attrs(slots, { role: "radiogroup", "aria-label": "Tools" });
  const pens = el("div", "bt-pens");
  for (const tool of ["pen", "ballpoint", "highlighter"] as const) {
    const draw = tool === "pen" ? pencilArt : tool === "ballpoint" ? ballpointArt : highlighterArt;
    pens.append(standingSlot(scope, tool, () => draw(css(colorOf(tools[tool]))), () => tools.tool === tool, () => pick(tool)));
  }
  pens.append(standingSlot(scope, "eraser", eraserArt, () => tools.tool === "eraser", () => pick("eraser")));
  slots.append(pens, shapesSlot(scope, tools, pickShape), standingSlot(scope, "text", () => textKeyArt(css(colorOf(tools.text))), () => tools.tool === "text", () => pick("text")));

  const picture = cardSlot(scope, "Add picture", SLOT_WIDTH.picture, "bt-print", printArt(), () => false, () => {
    open = "none";
    refresh();
    callbacks.picture();
  });
  const link = cardSlot(scope, "Links and videos", SLOT_WIDTH.web, "bt-link-card", linkCardArt(), () => open === "insert", () => toggle("insert"));
  const table = cardSlot(scope, "Table", SLOT_WIDTH.table, "bt-table-card-art", tableCardArt(), () => open === "table", () => toggle("table"));
  const stickers = standSlot(scope, "face", "Stickers", () => open === "stickers", () => false, () => 0, () => toggle("stickers"));
  const arrows = standSlot(scope, "arrow", "Arrows", () => open === "arrows", () => tools.tool === "arrow", () => panelState.arrowTint, () => {
    // Raised as a tool in hand, the arrow is put down like one.
    if (tools.tool === "arrow") pick("arrow");
    else toggle("arrows");
  });
  slots.append(picture, link, table, stickers, arrows);

  const body = el("div", "bt-tray-body", slots);
  const shell = el("div", "bt-tray-shell", el("div", "bt-tray-shadow"), body, el("div", "bt-tray-edge"));
  // A touch on the tray is never a stroke on the page beneath it.
  shell.addEventListener("pointerdown", (event) => event.stopPropagation());

  // ---- The menu that slides up from behind the tray -----------------------------------------

  const menuWindow = el("div", "bt-menu-window");
  let menu: { tool: Tool | null; plate: HTMLElement | null; scope: Scope | null } = { tool: null, plate: null, scope: null };
  const syncMenu = () => {
    const target = open === "tool" && tools.tool !== "hand" ? tools.tool : null;
    if (target === menu.tool) return;
    const leaving = menu;
    if (leaving.plate) {
      leaving.scope?.dispose();
      const plate = leaving.plate;
      plate.classList.add("bt-leaving");
      sink(plate, () => plate.remove());
    }
    menu = { tool: target, plate: null, scope: null };
    if (target !== null) {
      const inner = scope.child();
      const plate = toolMenu(inner, target, context);
      menuWindow.append(plate);
      rise(plate);
      menu = { tool: target, plate, scope: inner };
    }
    root.classList.toggle("bt-menu-open", target !== null);
  };

  // ---- The cards that open over the slots ---------------------------------------------------

  let card: { which: Open; popup: Popup; scope: Scope } | null = null;
  const syncCard = () => {
    const wanted = open === "insert" || open === "table" || open === "stickers" || open === "arrows" ? open : "none";
    if (card?.which === wanted) return;
    if (card) {
      const closing = card;
      card = null;
      closing.popup.close();
      closing.scope.dispose();
    }
    if (wanted === "none") return;
    const inner = scope.child();
    const shut = () => {
      if (open === wanted) {
        open = "none";
        refresh();
      }
    };
    let content: HTMLElement;
    let anchor: HTMLElement;
    if (wanted === "insert") {
      anchor = link;
      content = insertPanel(inner, (url, preview) => {
        open = "none";
        refresh();
        callbacks.web(url, preview);
      }, shut);
    } else if (wanted === "table") {
      anchor = table;
      content = tablePanel((rows, columns) => {
        open = "none";
        refresh();
        callbacks.table(rows, columns);
      }, shut);
    } else {
      anchor = wanted === "stickers" ? stickers : arrows;
      content = stickerPanel(inner, {
        group: wanted,
        state: panelState,
        tools,
        onSticker: (key, tint) => {
          // The sticker lands selected on the page; the card steps out of its way.
          open = "none";
          refresh();
          callbacks.sticker(key, tint);
        },
        onLine: (type) => {
          // A line to draw: the arrow tool is picked up, in the colour chosen for arrows.
          const tint = panelState.arrowTint;
          open = "tool";
          edit((now) => {
            const preset = now.arrow;
            now.arrow =
              tint === 0
                ? preset
                : preset.colors.includes(tint)
                  ? { ...preset, colorIndex: preset.colors.indexOf(tint) }
                  : withColorAt(preset, preset.colorIndex, tint);
            now.tool = "arrow";
            now.arrowType = type;
          });
        },
        onTint: () => scope.refresh(),
        onDismiss: shut,
      });
    }
    const popup = new Popup(content, {
      anchor,
      place: (box, size, window) => aboveTool(box, size, window),
      onDismiss: shut,
      rise: true,
    });
    card = { which: wanted, popup, scope: inner };
  };

  // ---- Putting it together ------------------------------------------------------------------

  const stack = el("div", "bt-tray-stack", menuWindow, shell);
  const root = el("div", "bt-tray", stack);
  host.append(root);
  // The tray may not fit a narrow window: it scrolls, and the menu keeps to its width.
  refresh();

  return {
    element: root,
    reach: TRAY_REACH,
    reachWithMenu: TRAY_REACH_WITH_MENU,
    get menuOpen() {
      return menu.tool !== null;
    },
    pick(tool) {
      if (tools.tool === tool) return;
      edit((now) => (now.tool = tool));
    },
    refresh,
    closeMenus() {
      open = "none";
      closeAllPopups();
      refresh();
    },
    destroy() {
      open = "none";
      refresh();
      scope.dispose();
      root.remove();
    },
  };
}

/** The menu rises from behind the tray's upper edge: from below the window it is seen through, and ten points more. */
function rise(plate: HTMLElement): void {
  animate(plate, [{ transform: "translateY(calc(100% + 10px))" }, { transform: "none" }], 230, TRAY_EASE);
}

/** The menu going down behind the tray again, then gone. */
function sink(plate: HTMLElement, done: () => void): void {
  if (typeof plate.animate !== "function" || matchMedia?.("(prefers-reduced-motion: reduce)").matches) {
    done();
    return;
  }
  const motion = plate.animate([{ transform: "none" }, { transform: "translateY(calc(100% + 10px))" }], { duration: 230, easing: TRAY_EASE, fill: "forwards" });
  motion.onfinish = done;
  motion.oncancel = done;
}

// ---- Slots ------------------------------------------------------------------------------------

/**
 * A pen, the eraser or the text key, standing in the tray with its lower
 * end below the edge. At rest it sits eight units down. It stands up when a
 * pen hovers over it or a finger presses it, and stays standing while it is
 * the tool in hand; its slot pools with shade.
 */
function standingSlot(scope: Scope, tool: "pen" | "ballpoint" | "highlighter" | "eraser" | "text", art: () => string, picked: () => boolean, onClick: () => void): HTMLButtonElement {
  const holder = el("span", `bt-art bt-art-${tool}`);
  const slot = button(`bt-slot bt-standing`, TOOL_NAMES[tool], holder);
  attrs(slot, { role: "radio" });
  slot.style.width = `${SLOT_WIDTH[tool]}px`;
  slot.addEventListener("click", onClick);
  sinksWhenPutDown(slot, picked);
  scope.watch(() => {
    setMarkup(holder, art());
    attrs(slot, { "aria-checked": String(picked()) });
  });
  return slot;
}

/**
 * A tool put down by a pointer that is still over it sinks at once, and stirs
 * again the next time the pointer comes over it.
 */
function sinksWhenPutDown(slot: HTMLElement, held: () => boolean): void {
  // Before the click does its work, so what was held still is.
  slot.addEventListener("click", () => slot.classList.toggle("bt-put-down", held()), { capture: true });
  slot.addEventListener("pointerleave", () => slot.classList.remove("bt-put-down"));
}

/** A slot holding a drawing that rises while its card is open: the print, the link card and the table card. */
function cardSlot(scope: Scope, label: string, width: number, artClass: string, art: string, picked: () => boolean, onClick: () => void): HTMLButtonElement {
  const drawing = markup(`<svg class="bt-slot-art" viewBox="0 0 ${width} 64" width="${width}" height="64" aria-hidden="true"><g class="bt-lift-art ${artClass}">${art}</g></svg>`);
  const slot = button("bt-slot bt-card-slot", label, drawing);
  slot.style.width = `${width}px`;
  slot.addEventListener("click", onClick);
  scope.watch(() => {
    attrs(slot, { "aria-expanded": String(picked()) });
  });
  return slot;
}

/**
 * The sticker or the arrow, standing in its own slot of the tray, shown as a
 * sticker cut from its sheet. It is not a tool to hold: touching it opens its
 * card. It rises when a pen points at it, a finger presses it, or its card is
 * open, and the arrow while arrows are drawn. The arrow is drawn in the
 * colour arrows are placed in, the way a pen in the tray shows its ink.
 */
function standSlot(scope: Scope, which: "face" | "arrow", label: string, open: () => boolean, holding: () => boolean, tint: () => number, onClick: () => void): HTMLButtonElement {
  const slot = button("bt-slot bt-stand", label, stickerStandArt(which, tint, scope));
  slot.style.width = `${which === "face" ? SLOT_WIDTH.stickers : SLOT_WIDTH.arrows}px`;
  slot.addEventListener("click", onClick);
  sinksWhenPutDown(slot, holding);
  scope.watch(() => {
    attrs(slot, { "aria-expanded": String(open()) });
    slot.classList.toggle("bt-holding", holding());
  });
  return slot;
}

const SHAPE_INDEX: Record<TrayShape, number> = { rectangle: SHAPE_SQUARE, ellipse: SHAPE_CIRCLE, triangle: SHAPE_TRIANGLE };

/**
 * The shapes tool: three shapes standing in one slot. Each is a way to pick
 * the tool up with that shape already chosen, with no menu to open first. A
 * shape rises when a pen is pointed at it or a finger is on it, and the one
 * in use stays raised, in front of the others.
 */
function shapesSlot(scope: Scope, tools: ToolState, onPick: (shape: ShapeKind | null) => void): HTMLElement {
  const art = el("div", "bt-shapes-art");
  const shapes = TRAY_SHAPES.map((kind) => {
    const frame = ShapeStand.frame(SHAPE_INDEX[kind]);
    const drawing = el("div", `bt-shape bt-shape-${kind}`);
    // Counted from the middle of the slot, which is 58 in from the art's left: it reaches ten past the slot either side.
    drawing.style.left = `${58 + frame.left}px`;
    drawing.style.top = `${32 + frame.top}px`;
    drawing.dataset.shape = kind;
    art.append(drawing);
    return { kind, drawing };
  });
  const slot = el("div", "bt-slot bt-shapes", art);
  attrs(slot, { role: "radio", tabindex: 0, "aria-label": "Shapes" });
  slot.style.width = `${SLOT_WIDTH.shape}px`;

  // Each shape is named for a screen reader, and can be picked from the keyboard. Touches fall through to the slot.
  const marks: [number, number, TrayShape][] = [
    [0, -9, "rectangle"],
    [-28, 24, "ellipse"],
    [18, 15, "triangle"],
  ];
  const markButtons = marks.map(([x, y, kind]) => {
    const mark = button("bt-shape-mark", `${SHAPE_NAMES[kind]} shape`);
    attrs(mark, { role: "radio" });
    mark.style.left = `${48 + x - 10}px`;
    mark.style.top = `${32 + y - 10}px`;
    mark.addEventListener("click", (event) => {
      event.stopPropagation();
      onPick(kind);
    });
    slot.append(mark);
    return { kind, mark };
  });

  let hovered = -1;
  let pressed = -1;
  let downOn = -1;
  /** True once the shape in hand is put down by the pointer over it: it sinks at once, and stirs again at the next visit. */
  let putDown = false;
  const shapeOf = (target: EventTarget | null): number => {
    const kind = (target as Element | null)?.closest?.("[data-shape]")?.getAttribute("data-shape") as TrayShape | null | undefined;
    return kind ? SHAPE_INDEX[kind] : -1;
  };
  const show = () => {
    const picked = tools.tool === "shape";
    const inUse = picked ? TRAY_SHAPES.indexOf(tools.shapeKind as TrayShape) : -1;
    const front = pressed >= 0 ? pressed : hovered >= 0 ? hovered : inUse;
    const order = ShapeStand.paintOrder(front);
    const fill = backgroundOrNull(tools.shapeLook) ?? SHAPE_YELLOW;
    shapes.forEach(({ kind, drawing }, index) => {
      setMarkup(drawing, `<svg class="bt-shape-svg" aria-hidden="true">${trayShapeArt(kind, fill)}</svg>`);
      drawing.classList.toggle("bt-lifted", index === hovered || index === pressed || index === inUse);
      drawing.style.zIndex = String(order.indexOf(index) + 1);
    });
    attrs(slot, { "aria-checked": String(picked) });
    for (const { kind, mark } of markButtons) attrs(mark, { "aria-checked": String(picked && tools.shapeKind === kind) });
  };
  scope.watch(show);

  // A pen held over the slot: the shape under its point rises to meet it.
  slot.addEventListener("pointermove", (event) => {
    if (event.buttons !== 0 || event.pointerType === "touch" || putDown) return;
    const now = shapeOf(event.target);
    if (now !== hovered) {
      hovered = now;
      show();
    }
  });
  slot.addEventListener("pointerleave", () => {
    putDown = false;
    if (hovered === -1 && pressed === -1) return;
    hovered = pressed = -1;
    show();
  });
  slot.addEventListener("pointerdown", (event) => {
    if (event.button !== 0) return;
    pressed = downOn = shapeOf(event.target);
    show();
  });
  const release = () => {
    if (pressed === -1) return;
    pressed = -1;
    show();
  };
  slot.addEventListener("pointerup", release);
  slot.addEventListener("pointercancel", release);
  slot.addEventListener("click", (event) => {
    // A tap picks the shape it went down on; a key, or a tap between the shapes, the slot.
    const shape = event.detail > 0 ? downOn : -1;
    downOn = -1;
    putDown = hovered >= 0 && tools.tool === "shape" && (shape < 0 || TRAY_SHAPES[shape] === tools.shapeKind);
    if (putDown) hovered = -1;
    onPick(shape >= 0 ? TRAY_SHAPES[shape]! : null);
  });
  slot.addEventListener("keydown", (event) => {
    if (event.target !== slot || (event.key !== "Enter" && event.key !== " ")) return;
    event.preventDefault();
    onPick(null);
  });
  return slot;
}

