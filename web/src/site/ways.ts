/*
 * How to put Bansho on a phone or tablet while it is in neither store: a
 * folder that opens over the page, with the file and what to do with it.
 * Without this script the buttons lead to the releases on GitHub.
 */

/** Makes every `data-way` button open its folder of steps. */
export function mountWays(): void {
  for (const way of document.querySelectorAll<HTMLDialogElement>("dialog.way")) {
    for (const button of document.querySelectorAll<HTMLAnchorElement>(`a[data-way="${way.id}"]`)) {
      button.setAttribute("role", "button");
      button.setAttribute("aria-haspopup", "dialog");
      button.addEventListener("click", (event) => {
        // A click that asks for a new tab or window still gets one.
        if (event.metaKey || event.ctrlKey || event.shiftKey || event.altKey) return;
        event.preventDefault();
        way.showModal();
        way.querySelector(".way-body")!.scrollTop = 0;
      });
      // A button answers to the space bar too, which a link does not.
      button.addEventListener("keydown", (event) => {
        if (event.key !== " ") return;
        event.preventDefault();
        button.click();
      });
    }
    way.querySelector(".way-close")!.addEventListener("click", () => way.close());
    // Beside the folder is the dialog itself, or its backdrop: a press that begins and ends there puts it away.
    let pressed = false;
    way.addEventListener("pointerdown", (event) => (pressed = event.target === way));
    way.addEventListener("click", (event) => {
      if (pressed && event.target === way) way.close();
    });
  }
}
