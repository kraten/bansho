/*
 * Drop-down menus (`BanshoMenu`, `BanshoMenuItem`): a white card with a
 * hairline edge and a soft shadow, placed by its anchor the way Material's
 * `DropdownMenu` places itself, and a row per option with an icon before its
 * words. The option in force is drawn in blue and ticked.
 */

import { h } from "../ui/dom";
import { glyph, type IconName } from "./controls";

/** How far a menu stands off its anchor, and the margin it keeps from the window's top and foot. */
const OFFSET_Y = 6;
const VERTICAL_MARGIN = 48;

export interface MenuHandle {
  readonly element: HTMLElement;
  close(): void;
}

let openNow: MenuHandle | null = null;

/** Closes whichever menu is open. */
export function closeMenus(): void {
  openNow?.close();
}

/**
 * Opens a menu by `anchor`, inside `host`. Tapping anywhere outside it, or
 * pressing Escape, puts it away; the tap does not reach what is under it.
 */
export function openMenu(
  host: HTMLElement,
  anchor: HTMLElement,
  build: (close: () => void) => Node[],
  options: { label?: string; onClose?: () => void } = {},
): MenuHandle {
  closeMenus();
  const backdrop = h("div", { class: "lib-menu-backdrop" });
  const menu = h("div", { class: "lib-menu", role: "menu" });
  if (options.label) menu.setAttribute("aria-label", options.label);
  let closed = false;
  const returnFocus = document.activeElement instanceof HTMLElement ? document.activeElement : null;
  const close = (): void => {
    if (closed) return;
    closed = true;
    if (openNow === handle) openNow = null;
    document.removeEventListener("keydown", onKey, true);
    backdrop.remove();
    // It fades out, already unable to take a touch.
    menu.style.pointerEvents = "none";
    const fade = menu.animate?.([{ opacity: 1 }, { opacity: 0 }], { duration: 75, easing: "linear", fill: "forwards" });
    if (fade) fade.onfinish = () => menu.remove();
    else menu.remove();
    if (returnFocus && document.contains(returnFocus) && menu.contains(document.activeElement)) returnFocus.focus();
    options.onClose?.();
  };
  const handle: MenuHandle = { element: menu, close };
  menu.append(...build(close));
  backdrop.addEventListener("pointerdown", (event) => {
    event.preventDefault();
    event.stopPropagation();
    close();
  });
  backdrop.addEventListener("contextmenu", (event) => event.preventDefault());
  const onKey = (event: KeyboardEvent) => {
    if (event.key === "Escape") {
      event.preventDefault();
      event.stopPropagation();
      close();
    } else if (event.key === "ArrowDown" || event.key === "ArrowUp") {
      const items = [...menu.querySelectorAll<HTMLElement>("button:not([disabled])")];
      if (items.length === 0) return;
      event.preventDefault();
      const at = items.indexOf(document.activeElement as HTMLElement);
      const next = event.key === "ArrowDown" ? (at + 1) % items.length : (at - 1 + items.length) % items.length;
      items[next]!.focus();
    }
  };
  document.addEventListener("keydown", onKey, true);
  host.append(backdrop, menu);
  place(menu, anchor);
  openNow = handle;
  // Opens out from the corner by its anchor. Drawn whole underneath, so it shows even if this never runs.
  menu.animate?.(
    [
      { transform: "scale(0.8)", opacity: 0 },
      { opacity: 1, offset: 0.25 },
      { transform: "scale(1)", opacity: 1 },
    ],
    { duration: 120, easing: "cubic-bezier(0, 0, 0.2, 1)" },
  );
  const first = menu.querySelector<HTMLElement>("button:not([disabled])");
  if (first && document.activeElement && (document.activeElement as HTMLElement).matches?.(":focus-visible")) first.focus();
  return handle;
}

/** Material's `DropdownMenuPositionProvider`: below and start-aligned when it fits, else the next place that does. */
function place(menu: HTMLElement, anchor: HTMLElement): void {
  const box = anchor.getBoundingClientRect();
  const width = menu.offsetWidth;
  const height = menu.offsetHeight;
  const windowWidth = document.documentElement.clientWidth;
  const windowHeight = document.documentElement.clientHeight;
  const xs = [box.left, box.right - width, windowWidth - width];
  const x = xs.find((it) => it >= 0 && it + width <= windowWidth) ?? box.right - width;
  const ys = [
    Math.max(box.bottom + OFFSET_Y, VERTICAL_MARGIN),
    box.top - height + OFFSET_Y,
    box.top - height / 2,
    windowHeight - height - VERTICAL_MARGIN,
  ];
  const y = ys.find((it) => it >= VERTICAL_MARGIN && it + height <= windowHeight - VERTICAL_MARGIN) ?? box.top - height + OFFSET_Y;
  menu.style.left = `${Math.round(x)}px`;
  menu.style.top = `${Math.round(Math.max(0, y))}px`;
  // It grows from the side of its anchor.
  const originX = x + width / 2 < box.left + box.width / 2 ? "right" : x >= box.left - 1 ? "left" : "right";
  const originY = y >= box.bottom - 1 ? "top" : "bottom";
  menu.style.transformOrigin = `${originX} ${originY}`;
}

/** One option in a menu. Every option has an icon before its words, so a menu can be read at a glance. */
export function menuItem(options: {
  text: string;
  icon: IconName;
  onClick: () => void;
  danger?: boolean;
  checked?: boolean;
  enabled?: boolean;
}): HTMLButtonElement {
  const tone = options.danger ? "danger" : options.checked ? "checked" : "plain";
  const button = h("button", {
    type: "button",
    role: options.checked === undefined ? "menuitem" : "menuitemradio",
    class: `lib-menu-item lib-menu-item--${tone}`,
  });
  if (options.checked !== undefined) button.setAttribute("aria-checked", String(options.checked));
  if (options.enabled === false) button.disabled = true;
  button.append(
    h("span", { class: "lib-menu-item-lead" }, glyph(options.icon, 20)),
    h("span", { class: "lib-menu-item-text" }, options.text),
  );
  if (options.checked) button.append(h("span", { class: "lib-menu-item-trail" }, glyph("check", 18)));
  button.addEventListener("click", options.onClick);
  return button;
}

/** A small heading in a menu. */
export function menuLabel(text: string, className: string): HTMLDivElement {
  return h("div", { class: `lib-section-label ${className}` }, text);
}

/** A hairline across a menu, between groups of options. */
export function menuDivider(): HTMLDivElement {
  return h("div", { class: "lib-menu-divider", role: "separator" });
}
