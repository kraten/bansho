/*
 * The tablet on the homepage with Bansho running on it. The notebook itself
 * (`book.ts`) is large, so it is fetched as the visitor comes near; until then
 * a picture of it lies in its place.
 */

export function mountLive(stand: HTMLElement): void {
  const screen = stand.querySelector<HTMLElement>(".tablet")!;
  const live = stand.querySelector<HTMLElement>(".live-screen")!;
  const wake = stand.querySelector<HTMLButtonElement>(".live-wake")!;
  let own = false;

  // Keys are the notebook's while the last thing pressed was in it, and the page's otherwise.
  const within = (event: Event): void => {
    own = event.target instanceof Node && (live.contains(event.target) || !!(event.target as Element).closest?.(".bt-layer, .ed-popup, .ed-popup-dialog"));
  };
  document.addEventListener("pointerdown", within, { capture: true });
  document.addEventListener("focusin", within);

  // Under a finger the notebook would hold the page still, so it sleeps until it is asked for, and again once it is passed.
  const awake = (on: boolean): void => {
    stand.toggleAttribute("data-awake", on);
    wake.textContent = on ? "Done writing" : "Tap to write";
  };
  awake(false);
  wake.addEventListener("click", () => awake(!stand.hasAttribute("data-awake")));
  screen.addEventListener("click", () => matchMedia("(pointer: coarse)").matches && awake(true));
  new IntersectionObserver(([entry]) => !entry?.isIntersecting && awake(false), { threshold: 0.2 }).observe(live);

  const near = new IntersectionObserver(
    async ([entry]) => {
      if (!entry?.isIntersecting) return;
      near.disconnect();
      const { Book } = await import("./book");
      await document.fonts.ready;
      new Book(live, () => own);
      stand.dataset.open = "";
    },
    { rootMargin: "900px 0px" },
  );
  near.observe(live);
}
