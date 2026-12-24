/* What moves once, when the visitor comes to it. */

import { reducedMotion } from "./canvas";

/**
 * Everything is whole until it is known that the visitor has yet to come to
 * `place`; then it is made ready, and shown before their eyes, once. Whoever
 * asks for no movement, or has no script, finds it whole.
 */
export function whenCome(place: Element, ready: () => void, show: () => void, rootMargin = "0px 0px -38% 0px"): void {
  if (reducedMotion()) return;
  const coming = new IntersectionObserver(
    ([entry]) => {
      if (!entry) return;
      if (!entry.isIntersecting) {
        ready();
        return;
      }
      coming.disconnect();
      show();
    },
    { rootMargin },
  );
  coming.observe(place);
}

/** What a folder holds rises out of it as the visitor comes to it. The movement itself is the stylesheet's. */
export function riseFrom(folder: HTMLElement): void {
  whenCome(
    folder,
    () => folder.classList.add("waits"),
    () => {
      folder.classList.add("rises");
      folder.classList.remove("waits");
      folder.querySelector(".held:last-child")!.addEventListener("transitionend", () => folder.classList.remove("rises"), { once: true });
    },
  );
}
