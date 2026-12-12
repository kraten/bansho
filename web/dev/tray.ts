import { defaultTools, loadStoredTools, storeTools } from "../src/app/tools";
import { mountTray } from "../src/tray";

/*
 * The tray over a blank page, for looking at it and trying every control in
 * a browser: `/dev/tray.html`. `?theme=dark` shows it by night, `?fresh`
 * starts from the tools' defaults, `?tool=shape` starts with another tool in hand.
 */

const params = new URLSearchParams(location.search);
const theme = params.get("theme");
if (theme === "dark" || theme === "light") document.documentElement.dataset.theme = theme;

const host = document.getElementById("host")!;
const sheet = document.createElement("div");
sheet.className = "dev-sheet";
const log = document.createElement("div");
log.className = "dev-log";
log.setAttribute("aria-live", "polite");
host.append(sheet, log);

const tools = params.has("fresh") ? defaultTools() : loadStoredTools();
const tool = params.get("tool");
if (tool) tools.tool = tool as typeof tools.tool;

/** What the tray asked for, newest first, so each control can be seen to work. */
const said: string[] = [];
function tell(line: string): void {
  said.unshift(line);
  said.length = Math.min(said.length, 8);
  log.textContent = said.join("\n");
}

const tray = mountTray(host, tools, {
  changed() {
    storeTools(tools);
    tell(`changed: ${tools.tool}`);
  },
  picture: () => tell("picture"),
  web: (url, preview) => tell(`web: ${url} preview=${preview}`),
  table: (rows, columns) => tell(`table: ${rows} by ${columns}`),
  sticker: (key, tint) => tell(`sticker: ${key} tint=${(tint >>> 0).toString(16)}`),
  clearPage: () => tell("clear page"),
});

// For checking from the console: the tray and the tools it shows.
Object.assign(window, { tray, tools });
