/*
 * The one kind of choice the homepage offers: a few words side by side in a
 * trough, with a white slip under the chosen one that slides to the next. It
 * is worked by the pointer or the arrow keys, as a radio group is: Tab comes
 * to the chosen one only.
 */

/** Puts the choice in `holder`, and gives back a way to make it from the page's side. `choose` hears whether the visitor made it. */
export function mountSegments(holder: HTMLElement, label: string, names: readonly string[], first: number, choose: (index: number, byHand: boolean) => void): (index: number) => void {
  holder.setAttribute("role", "radiogroup");
  holder.setAttribute("aria-label", label);
  const slip = document.createElement("span");
  slip.className = "slip";
  slip.setAttribute("aria-hidden", "true");
  holder.append(slip);

  const place = (button: HTMLButtonElement): void => {
    slip.style.width = `${button.offsetWidth}px`;
    slip.style.translate = `${button.offsetLeft}px 0`;
  };
  let chosen = first;
  const buttons = names.map((name, index) => {
    const button = document.createElement("button");
    button.type = "button";
    button.className = "segment";
    button.textContent = name;
    button.setAttribute("role", "radio");
    button.addEventListener("click", () => pick(index, true));
    button.addEventListener("keydown", (event) => {
      const step = event.key === "ArrowRight" || event.key === "ArrowDown" ? 1 : event.key === "ArrowLeft" || event.key === "ArrowUp" ? -1 : 0;
      if (step === 0) return;
      event.preventDefault();
      const next = (index + step + names.length) % names.length;
      buttons[next]!.focus();
      pick(next, true);
    });
    holder.append(button);
    return button;
  });
  const show = (): void => {
    buttons.forEach((button, index) => {
      button.setAttribute("aria-checked", String(index === chosen));
      button.tabIndex = index === chosen ? 0 : -1;
    });
    place(buttons[chosen]!);
  };
  const pick = (index: number, byHand: boolean): void => {
    const same = index === chosen;
    chosen = index;
    show();
    if (!same || byHand) choose(index, byHand);
  };
  show();
  // Wherever the words come to stand, the slip lies under its own, without a slide.
  new ResizeObserver(() => {
    holder.dataset.still = "";
    place(buttons[chosen]!);
    slip.getBoundingClientRect();
    delete holder.dataset.still;
  }).observe(holder);
  return (index) => pick(index, false);
}
