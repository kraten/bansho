/*
 * A dialog (`BanshoDialog`): a white sheet with round corners floating over
 * a veil, its title in the display face, then what it asks, then its
 * actions along the foot, on the right.
 */

import { h } from "../ui/dom";

export interface DialogHandle {
  readonly element: HTMLElement;
  close(): void;
}

export function openDialog(
  host: HTMLElement,
  options: {
    title: string;
    content: Node[];
    actions: Node[];
    onDismiss: () => void;
    maxWidth?: number;
    className?: string;
  },
): DialogHandle {
  const title = h("h2", { class: "lib-dialog-title" }, options.title);
  const sheet = h(
    "div",
    {
      class: `lib-dialog ${options.className ?? ""}`.trim(),
      role: "dialog",
      "aria-modal": "true",
    },
    title,
    h("div", { class: "lib-dialog-body" }, ...options.content),
    h("div", { class: "lib-dialog-actions" }, ...options.actions),
  );
  const titleId = `lib-dialog-${Math.random().toString(36).slice(2)}`;
  title.id = titleId;
  sheet.setAttribute("aria-labelledby", titleId);
  sheet.style.setProperty("--dialog-max", `${options.maxWidth ?? 440}px`);
  const scrim = h("div", { class: "lib-scrim" }, sheet);
  const returnFocus = document.activeElement instanceof HTMLElement ? document.activeElement : null;
  let closed = false;
  const close = (): void => {
    if (closed) return;
    closed = true;
    document.removeEventListener("keydown", onKey, true);
    scrim.remove();
    if (returnFocus && document.contains(returnFocus)) returnFocus.focus();
  };
  const onKey = (event: KeyboardEvent) => {
    if (event.key === "Escape") {
      event.preventDefault();
      event.stopPropagation();
      options.onDismiss();
    } else if (event.key === "Tab") {
      // Keeps the cursor inside the dialog while it is open.
      const stops = [...sheet.querySelectorAll<HTMLElement>("button:not([disabled]), input, [tabindex='0']")];
      if (stops.length === 0) return;
      const first = stops[0]!;
      const last = stops[stops.length - 1]!;
      if (event.shiftKey && document.activeElement === first) {
        event.preventDefault();
        last.focus();
      } else if (!event.shiftKey && document.activeElement === last) {
        event.preventDefault();
        first.focus();
      }
    }
  };
  scrim.addEventListener("pointerdown", (event) => {
    if (event.target === scrim) {
      event.preventDefault();
      options.onDismiss();
    }
  });
  document.addEventListener("keydown", onKey, true);
  host.append(scrim);
  scrim.animate?.([{ opacity: 0 }, { opacity: 1 }], { duration: 150, easing: "linear" });
  sheet.animate?.([{ transform: "scale(0.94)" }, { transform: "scale(1)" }], {
    duration: 150,
    easing: "cubic-bezier(0, 0, 0.2, 1)",
  });
  const focus = sheet.querySelector<HTMLElement>("input") ?? sheet.querySelector<HTMLElement>(".lib-dialog-actions button:last-child");
  focus?.focus();
  return { element: sheet, close };
}
