/* What the homepage and the privacy page share: the foot, with Bansho's name written in it by hand. */

import { mountName } from "./kanji";

const INK = 0xff1b1c20;

export function mountFoot(): void {
  mountName(document.querySelector<HTMLCanvasElement>(".foot-name")!, INK);
}
