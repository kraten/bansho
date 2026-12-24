/*
 * The homepage at `/`: a painted landscape of notebook paper, with the app
 * itself standing in it, and its papers, shapes and stickers drawn by
 * the app's own code. The app lives at `/app/`.
 */

// The app used to live at `/`, with its screens in the address's hash: an
// old link to a notebook still opens that notebook.
if (location.hash.startsWith("#/")) location.replace(`/app/${location.hash}`);

import "../ui/theme.css";
import "./site.css";
import { riseFrom } from "./arrive";
import { mountChart, mountPile, mountPlanner } from "./cards";
import { mountFoot } from "./frame";
import { mountLive } from "./live";
import { mountPapers } from "./papers";
import { mountSync } from "./sync";
import { takeTurns } from "./turns";
import { mountWays } from "./ways";

const find = <T extends HTMLElement>(selector: string): T => document.querySelector<T>(selector)!;

mountLive(find(".live"));
takeTurns([mountPapers(find("[data-papers]")), mountChart(find("[data-shapes]")), mountPlanner(find("[data-move]")), mountPile(find("[data-stickers]"))]);
mountSync(find(".screens"));
riseFrom(find(".folder"));
mountWays();
mountFoot();
