/*
 * Sync in the library, as Android's `SyncMark.kt`, `SyncOffer.kt` and its
 * Sync dialog draw it: the mark at the head of the library once an account is
 * connected, the card that offers sync at the foot, and the dialogs that
 * connect, say how sync stands, and stop it.
 */

import type { SyncStatus, SyncView } from "../sync/cloud";
import type { ConnectFailure } from "../sync/google";
import { h, svg } from "../ui/dom";
import { filledButton, textAction } from "./controls";
import { openDialog, type DialogHandle } from "./dialog";
import { isDark } from "./prefs";
import { FOLDER_TINTS, type FolderTint } from "./state";

/** The library's words for sync, as Android's `strings.xml` has them. */
export const SYNC = {
  menu: "Sync",
  titleNew: "Sync with Google Drive",
  title: "Sync",
  about: "Your notebooks and pens, the same on every device. Bansho keeps them in a hidden folder in your own Google Drive.",
  hint: "Pictures and PDFs count toward your Google storage.",
  notSetUp: "Sync is not set up on this copy of Bansho, so it cannot reach Google Drive. Your notebooks stay in this browser.",
  connect: "Connect Google Drive",
  connecting: "Connecting…",
  continueWithGoogle: "Continue with Google",
  signIn: "Sign in again",
  tryAgain: "Try again",
  sendNow: "Send now",
  disconnect: "Disconnect",
  done: "Done",
  notNow: "Not now",
  upToDate: (ago: string) => `Synced ${ago}`,
  justNow: "just now",
  notYet: "Waiting to sync",
  working: "Syncing…",
  waitingFiles: (n: number) => (n === 1 ? "1 picture or PDF waits for Wi-Fi" : `${n} pictures and PDFs wait for Wi-Fi`),
  problemSignIn: "Sign in again to keep syncing",
  problemOffline: "Offline. Syncs when you are back online",
  problemFull: "Your Google storage is full",
  problemUpdate: "Update Bansho to keep syncing",
  problemFailed: "Last sync did not finish. Trying again soon",
  markLabel: (line: string) => `Sync: ${line}`,
  markOffline: "Offline",
  markSignIn: "Sign in",
  markFull: "Storage full",
  markUpdate: "Update Bansho",
  markFailed: "Not synced",
  failureOffline: "Bansho could not reach Google. Check your connection and try again.",
  failureRefused: "Google did not allow the connection. Try again in a moment.",
  failureBlocked: "Your browser kept Google's sign-in window from opening. Allow pop-ups for this site and try again.",
  stopTitle: "Stop syncing?",
  stopBody: "Your notebooks stay on this device, and the copy in Google Drive stays for your other devices.",
  offerBringTitle: "Already use Bansho?",
  offerBringBody: "Connect Google Drive and your notebooks come over to this device.",
  offerKeepTitle: "Your notebooks, everywhere",
  offerKeepBody: "Kept in your own Google Drive, where only you can read them.",
} as const;

// ---- How sync stands -------------------------------------------------------------------------

/** How sync stands, boiled down to what the mark shows. */
export type SyncLook = "synced" | "waiting" | "syncing" | "offline" | "trouble";

export function syncLook(status: SyncStatus): SyncLook {
  if (status.problem === "offline") return "offline";
  if (status.problem !== null) return "trouble";
  if (status.syncing) return "syncing";
  if (status.lastSync === null) return "waiting";
  return "synced";
}

/** How sync stands in one short line, and the tone to say it in. */
export function syncLine(status: SyncStatus, now = Date.now()): { text: string; tone: "quiet" | "danger" } {
  switch (status.problem) {
    case "sign-in":
      return { text: SYNC.problemSignIn, tone: "danger" };
    case "offline":
      return { text: SYNC.problemOffline, tone: "quiet" };
    case "full":
      return { text: SYNC.problemFull, tone: "danger" };
    case "update":
      return { text: SYNC.problemUpdate, tone: "danger" };
    case "failed":
      return { text: SYNC.problemFailed, tone: "danger" };
    case null:
      break;
  }
  if (status.syncing) return { text: SYNC.working, tone: "quiet" };
  if (status.waitingFiles > 0) return { text: SYNC.waitingFiles(status.waitingFiles), tone: "quiet" };
  if (status.lastSync === null) return { text: SYNC.notYet, tone: "quiet" };
  return { text: SYNC.upToDate(ago(status.lastSync, now)), tone: "quiet" };
}

/** "just now", "5 minutes ago", "yesterday", as Android's `getRelativeTimeSpanString` puts it. */
export function ago(then: number, now: number): string {
  const minutes = Math.floor((now - then) / 60_000);
  if (minutes < 1) return SYNC.justNow;
  const words = new Intl.RelativeTimeFormat("en", { numeric: "auto" });
  if (minutes < 60) return words.format(-minutes, "minute");
  const hours = Math.floor(minutes / 60);
  if (hours < 24) return words.format(-hours, "hour");
  const days = Math.floor(hours / 24);
  if (days < 7) return words.format(-days, "day");
  return `on ${new Intl.DateTimeFormat("en", { month: "short", day: "numeric" }).format(new Date(then))}`;
}

function failureText(failure: ConnectFailure): string {
  switch (failure) {
    case "not-configured":
      return SYNC.notSetUp;
    case "offline":
      return SYNC.failureOffline;
    case "blocked":
      return SYNC.failureBlocked;
    case "refused":
      return SYNC.failureRefused;
  }
}

/**
 * The orbit: a ring on the same 24-unit grid and 2-unit round stroke as the
 * rest of Bansho's icons. It closes with a tick when everything is up, an arc
 * runs round a faint ring while a sync runs, the ring breaks into dashes when
 * offline, and holds a mark when something needs the person.
 */
export function syncGlyph(look: SyncLook, size: number): HTMLSpanElement {
  const line = 'fill="none" stroke="currentColor" stroke-width="2" stroke-linecap="round" stroke-linejoin="round"';
  const ring = `<circle cx="12" cy="12" r="8" ${line}/>`;
  let body: string;
  switch (look) {
    case "synced":
      body = `${ring}<path d="M8.6 12.2L10.9 14.5L15.4 9.9" ${line}/>`;
      break;
    case "waiting":
    case "syncing":
      // An arc of 100 degrees from the top, over the ring's faint track.
      body =
        `<circle cx="12" cy="12" r="8" ${line} stroke-opacity="0.25"/>` +
        `<g class="lib-orbit-arc"><path d="M12 4A8 8 0 0 1 19.878 13.389" ${line}/></g>`;
      break;
    case "offline":
      body = `<circle cx="12" cy="12" r="8" fill="none" stroke="currentColor" stroke-width="2" stroke-linecap="round" stroke-dasharray="2.2 3.4"/>`;
      break;
    case "trouble":
      body = `${ring}<path d="M12 8.2V12.6" ${line}/><circle cx="12" cy="15.8" r="1.15" fill="currentColor"/>`;
      break;
  }
  const span = h("span", { class: `lib-sync-glyph lib-sync-glyph--${look}`, "aria-hidden": "true" });
  span.style.setProperty("--glyph", `${size}px`);
  span.append(svg(`<svg viewBox="0 0 24 24" width="${size}" height="${size}">${body}</svg>`));
  return span;
}

/**
 * The mark that floats at the head of the library beside search once an
 * account is connected: the orbit, and a short word beside it only when
 * something needs the person. Tapping it opens the Sync dialog.
 */
export function syncMark(onClick: () => void): { element: HTMLButtonElement; update(status: SyncStatus): void } {
  const element = h("button", { type: "button", class: "lib-sync-mark" });
  element.addEventListener("click", onClick);
  let shown = "";
  return {
    element,
    update(status) {
      const look = syncLook(status);
      const word =
        status.problem === "offline"
          ? SYNC.markOffline
          : status.problem === "sign-in"
            ? SYNC.markSignIn
            : status.problem === "full"
              ? SYNC.markFull
              : status.problem === "update"
                ? SYNC.markUpdate
                : status.problem === "failed"
                  ? SYNC.markFailed
                  : null;
      const label = SYNC.markLabel(syncLine(status).text);
      element.setAttribute("aria-label", label);
      element.title = label;
      const key = `${look}|${word ?? ""}`;
      if (key === shown) return;
      shown = key;
      element.dataset.look = look;
      element.classList.toggle("lib-sync-mark--word", word !== null);
      element.replaceChildren(syncGlyph(look, 24), ...(word ? [h("span", { class: "lib-sync-mark-word" }, word)] : []));
    },
  };
}

// ---- The dialogs -----------------------------------------------------------------------------

export interface SyncDialogActions {
  connect(): void;
  syncNow(): void;
  disconnect(): void;
  dismiss(): void;
}

/**
 * Sync with the person's Google Drive: what it does, before an account is
 * connected, and how it stands once one is. It follows sync while it is open.
 */
export function syncDialog(host: HTMLElement, view: SyncView, on: SyncDialogActions): DialogHandle & { update(view: SyncView): void } {
  let handle: DialogHandle | null = null;
  let kind = "";
  let refresh: ((view: SyncView) => void) | null = null;
  const show = (next: SyncView): void => {
    const nextKind = !next.configured ? "unset" : next.status.account === null ? "new" : "connected";
    if (handle && nextKind === kind) {
      refresh?.(next);
      return;
    }
    handle?.close();
    kind = nextKind;
    if (nextKind === "unset") {
      refresh = null;
      handle = openDialog(host, {
        title: SYNC.titleNew,
        content: [h("p", { class: "lib-dialog-text" }, SYNC.notSetUp)],
        actions: [filledButton(SYNC.done, on.dismiss, "primary")],
        onDismiss: on.dismiss,
        className: "lib-sync-dialog",
      });
    } else if (nextKind === "new") {
      const failure = h("p", { class: "lib-sync-failure", role: "status" });
      const connect = filledButton(SYNC.connect, on.connect, "primary");
      refresh = (v) => {
        failure.textContent = v.connectFailure ? failureText(v.connectFailure) : "";
        failure.hidden = v.connectFailure === null;
        connect.textContent = v.connecting ? SYNC.connecting : SYNC.connect;
        connect.disabled = v.connecting;
      };
      handle = openDialog(host, {
        title: SYNC.titleNew,
        content: [h("p", { class: "lib-dialog-text" }, SYNC.about), h("p", { class: "lib-sync-hint" }, SYNC.hint), failure],
        actions: [textAction(SYNC.notNow, on.dismiss, "ink"), connect],
        onDismiss: on.dismiss,
        className: "lib-sync-dialog",
      });
    } else {
      const glyph = h("span", { class: "lib-sync-row-glyph" });
      const account = h("span", { class: "lib-sync-account" });
      const line = h("span", { class: "lib-sync-line" });
      const middle = h("span", { class: "lib-sync-middle" });
      const actions = h("div", { class: "lib-sync-actions" });
      const disconnect = textAction(SYNC.disconnect, on.disconnect, "danger");
      const done = filledButton(SYNC.done, on.dismiss, "primary");
      let lastGlyph = "";
      refresh = (v) => {
        const status = v.status;
        const look = syncLook(status);
        if (look !== lastGlyph) {
          lastGlyph = look;
          glyph.replaceChildren(syncGlyph(look, 28));
          glyph.classList.toggle("lib-sync-row-glyph--trouble", look === "trouble");
        }
        account.textContent = status.account ?? "";
        account.title = status.account ?? "";
        const said = syncLine(status);
        line.textContent = said.text;
        line.classList.toggle("lib-sync-line--danger", said.tone === "danger");
        // Sync looks after itself: a way forward is offered only when something waits on the person.
        let forward: HTMLButtonElement | null = null;
        if (status.problem === "sign-in") {
          forward = textAction(v.connecting ? SYNC.connecting : SYNC.signIn, on.connect, "ink");
          forward.disabled = v.connecting;
        } else if (status.problem === "offline" || status.problem === "failed") {
          forward = textAction(SYNC.tryAgain, on.syncNow, "ink");
          forward.disabled = status.syncing;
        } else if (status.problem === null && status.waitingFiles > 0) {
          forward = textAction(SYNC.sendNow, on.syncNow, "ink");
          forward.disabled = status.syncing;
        }
        const failure = v.connectFailure && status.problem === "sign-in" ? h("p", { class: "lib-sync-failure" }, failureText(v.connectFailure)) : null;
        middle.replaceChildren(...(failure ? [failure] : []));
        const focused = actions.contains(document.activeElement) ? (document.activeElement as HTMLElement).textContent : null;
        actions.replaceChildren(disconnect, ...(forward ? [forward] : []), done);
        if (focused) [...actions.querySelectorAll("button")].find((b) => b.textContent === focused)?.focus();
      };
      handle = openDialog(host, {
        title: SYNC.title,
        content: [h("div", { class: "lib-sync-row" }, glyph, h("span", { class: "lib-sync-words" }, account, line)), middle],
        actions: [actions],
        onDismiss: on.dismiss,
        className: "lib-sync-dialog",
      });
    }
    refresh?.(next);
  };
  show(view);
  return {
    get element() {
      return handle!.element;
    },
    close: () => handle?.close(),
    update: show,
  };
}

/** Asks before sync stops. Its "Cancel" goes back to the Sync dialog. */
export function stopSyncDialog(host: HTMLElement, onStop: () => void, onBack: () => void): DialogHandle {
  return openDialog(host, {
    title: SYNC.stopTitle,
    content: [h("p", { class: "lib-dialog-text" }, SYNC.stopBody)],
    actions: [textAction("Cancel", onBack), filledButton(SYNC.disconnect, onStop, "danger")],
    onDismiss: onBack,
  });
}

// ---- The offer -------------------------------------------------------------------------------

/** The two moments the library offers to sync, each said in its own words. */
export type SyncOfferKind =
  /** An empty library, for someone who already uses Bansho on another device. */
  | "bring-over"
  /** A few notebooks written, kept nowhere but this browser. */
  | "keep-everywhere";

/** How many notebooks someone has before the library suggests keeping them on every device. */
export const SUGGEST_SYNC_AFTER = 3;

/**
 * The offer to sync: a card that rises at the foot of the library, above the
 * create button. Three notebooks stand fanned in the middle of an orbit, the
 * same ring that marks sync at the top of the library, with a light that keeps
 * travelling round them. Under them, what sync does, Google's own button to
 * start, and a quiet way to put it away.
 */
export function syncOfferCard(
  kind: SyncOfferKind,
  on: { connect(): void; dismiss(): void },
): { element: HTMLElement; update(view: SyncView): void; destroy(): void } {
  const art = h("canvas", { class: "lib-sync-offer-art", "aria-hidden": "true" });
  const failure = h("p", { class: "lib-sync-failure lib-sync-offer-failure", role: "status" });
  const google = h("button", { type: "button", class: "lib-google-button" });
  const googleWords = h("span", { class: "lib-google-words" }, SYNC.continueWithGoogle);
  google.append(googleMark(), googleWords);
  google.addEventListener("click", on.connect);
  const notNow = textAction(SYNC.notNow, on.dismiss, "body");
  notNow.classList.add("lib-sync-offer-later");
  const element = h(
    "section",
    { class: "lib-sync-offer", "aria-label": kind === "bring-over" ? SYNC.offerBringTitle : SYNC.offerKeepTitle },
    art,
    h("h2", { class: "lib-sync-offer-title" }, kind === "bring-over" ? SYNC.offerBringTitle : SYNC.offerKeepTitle),
    h("p", { class: "lib-sync-offer-body" }, kind === "bring-over" ? SYNC.offerBringBody : SYNC.offerKeepBody),
    failure,
    google,
    notNow,
  );
  // It rises into place when it first appears: drawn from the start, only its place moves.
  element.animate?.([{ transform: "translateY(32px)" }, { transform: "translateY(0)" }], { duration: 420, easing: "cubic-bezier(0.4, 0, 0.2, 1)" });
  const orbit = new NotebooksInOrbit(art);
  return {
    element,
    update(view) {
      failure.textContent = view.connectFailure ? failureText(view.connectFailure) : "";
      failure.hidden = view.connectFailure === null;
      googleWords.textContent = view.connecting ? SYNC.connecting : SYNC.continueWithGoogle;
      google.disabled = view.connecting;
    },
    destroy: () => orbit.stop(),
  };
}

/** Google's own "G", in its four colours, at its native size, with no box behind it. */
function googleMark(): HTMLSpanElement {
  const span = h("span", { class: "lib-google-g", "aria-hidden": "true" });
  span.append(
    svg(
      '<svg viewBox="0 0 48 48" width="18" height="18">' +
        '<path fill="#EA4335" d="M24 9.5c3.54 0 6.71 1.22 9.21 3.6l6.85-6.85C35.9 2.38 30.47 0 24 0 14.62 0 6.51 5.38 2.56 13.22l7.98 6.19C12.43 13.72 17.74 9.5 24 9.5z"/>' +
        '<path fill="#4285F4" d="M46.98 24.55c0-1.57-.15-3.09-.38-4.55H24v9.02h12.94c-.58 2.96-2.26 5.48-4.78 7.18l7.73 6c4.51-4.18 7.09-10.36 7.09-17.65z"/>' +
        '<path fill="#FBBC05" d="M10.53 28.59c-.48-1.45-.76-2.99-.76-4.59s.27-3.14.76-4.59l-7.98-6.19C.92 16.46 0 20.12 0 24c0 3.88.92 7.54 2.56 10.78l7.97-6.19z"/>' +
        '<path fill="#34A853" d="M24 48c6.48 0 11.93-2.13 15.89-5.81l-7.73-6c-2.15 1.45-4.92 2.3-8.16 2.3-6.26 0-11.57-4.22-13.47-9.91l-7.98 6.19C6.51 42.62 14.62 48 24 48z"/>' +
        "</svg>",
    ),
  );
  return span;
}

const ART_WIDTH = 240;
const ART_HEIGHT = 112;
const COVER_W = 46;
const COVER_H = 60;
const ORBIT_RX = 104;
const ORBIT_RY = 21;
const ORBIT_TILT = (-7 * Math.PI) / 180;
const ORBIT_MILLIS = 5600;
const TRAIL = 5;
const ORBIT_CENTRE = { x: 120, y: 62 };

/**
 * Three notebooks fanned in the middle of a tilted orbit. The ring's far half
 * passes behind them and its near half in front, and a small light runs round
 * it with a short trail, slipping behind the notebooks and out again. The
 * notebooks are always drawn; only the light moves, and the front notebook
 * breathes up and down by a hair. With reduced motion, the light stands still.
 */
class NotebooksInOrbit {
  private frame = 0;
  private readonly started = performance.now();
  private stopped = false;

  constructor(private readonly canvas: HTMLCanvasElement) {
    this.draw(0.18);
    const still = typeof matchMedia === "function" && matchMedia("(prefers-reduced-motion: reduce)").matches;
    if (!still) this.frame = requestAnimationFrame(this.tick);
  }

  stop(): void {
    this.stopped = true;
    cancelAnimationFrame(this.frame);
  }

  private readonly tick = (time: number): void => {
    if (this.stopped || !this.canvas.isConnected) {
      // Not yet in the page: tried again on the next frame, until it is put away.
      if (!this.stopped) this.frame = requestAnimationFrame(this.tick);
      return;
    }
    this.draw(((time - this.started) / ORBIT_MILLIS + 0.18) % 1);
    this.frame = requestAnimationFrame(this.tick);
  };

  private draw(turn: number): void {
    const canvas = this.canvas;
    const scale = Math.max(1, Math.round((window.devicePixelRatio || 1) * 2) / 2);
    const width = Math.round(ART_WIDTH * scale);
    const height = Math.round(ART_HEIGHT * scale);
    if (canvas.width !== width || canvas.height !== height) {
      canvas.width = width;
      canvas.height = height;
    }
    const ctx = canvas.getContext("2d");
    if (!ctx) return;
    const style = getComputedStyle(canvas);
    const ring = style.getPropertyValue("--tone-quiet").trim() || "#666a75";
    const light = style.getPropertyValue("--tone-accent").trim() || "#2f6fed";
    const dark = isDark();
    const paper = dark ? "#e9e6df" : "#fbfaf6";
    const shadow = dark ? "rgb(0 0 0 / 0.45)" : "rgb(0 0 0 / 0.16)";
    ctx.setTransform(1, 0, 0, 1, 0, 0);
    ctx.clearRect(0, 0, width, height);
    ctx.setTransform(scale, 0, 0, scale, 0, 0);
    const angle = turn * 2 * Math.PI;
    // The far half of the ring, and the light if it is behind.
    orbitHalf(ctx, true, ring, 0.28);
    lightTrail(ctx, angle, light, true);
    cover(ctx, scale, FOLDER_TINTS[0]!, paper, shadow, 98, 60, -13, false);
    cover(ctx, scale, FOLDER_TINTS[5]!, paper, shadow, 142, 60, 13, false);
    cover(ctx, scale, FOLDER_TINTS[1]!, paper, shadow, 120, 55 + Math.sin(angle * 2) * 1.2, 0, true);
    // The near half of the ring, then the light if it is in front.
    orbitHalf(ctx, false, ring, 0.55);
    lightTrail(ctx, angle, light, false);
  }
}

/** A point on the orbit at `angle`: an ellipse tilted around the art's centre. */
function orbitPoint(angle: number): { x: number; y: number } {
  const x = ORBIT_RX * Math.cos(angle);
  const y = ORBIT_RY * Math.sin(angle);
  return {
    x: ORBIT_CENTRE.x + x * Math.cos(ORBIT_TILT) - y * Math.sin(ORBIT_TILT),
    y: ORBIT_CENTRE.y + x * Math.sin(ORBIT_TILT) + y * Math.cos(ORBIT_TILT),
  };
}

/** Half the orbit: the far half runs above the centre (behind the notebooks), the near half below. */
function orbitHalf(ctx: CanvasRenderingContext2D, far: boolean, colour: string, alpha: number): void {
  const start = far ? Math.PI : 0;
  ctx.beginPath();
  for (let i = 0; i <= 48; i++) {
    const p = orbitPoint(start + (Math.PI * i) / 48);
    if (i === 0) ctx.moveTo(p.x, p.y);
    else ctx.lineTo(p.x, p.y);
  }
  ctx.globalAlpha = alpha;
  ctx.strokeStyle = colour;
  ctx.lineWidth = 1.4;
  ctx.lineCap = "round";
  ctx.stroke();
  ctx.globalAlpha = 1;
}

/**
 * The light and its trail, only the parts on one side of the ring: the far
 * side is drawn before the notebooks, the near side after, so it passes
 * behind them. Nearer means a little larger, as if seen in depth.
 */
function lightTrail(ctx: CanvasRenderingContext2D, angle: number, colour: string, farSide: boolean): void {
  for (let k = TRAIL; k >= 0; k--) {
    const a = angle - k * 0.11;
    if (Math.sin(a) < 0 !== farSide) continue;
    const depth = (Math.sin(a) + 1) / 2;
    const radius = (3.2 + 1.4 * depth) * (1 - k * 0.13);
    const p = orbitPoint(a);
    const strength = k === 0 ? 1 : 0.5 * (1 - k / (TRAIL + 1));
    ctx.globalAlpha = strength * (0.55 + 0.45 * depth);
    ctx.fillStyle = colour;
    ctx.beginPath();
    ctx.arc(p.x, p.y, radius, 0, 2 * Math.PI);
    ctx.fill();
    if (k === 0) {
      ctx.globalAlpha = 0.75;
      ctx.fillStyle = "#ffffff";
      ctx.beginPath();
      ctx.arc(p.x - radius * 0.3, p.y - radius * 0.3, radius * 0.32, 0, 2 * Math.PI);
      ctx.fill();
    }
  }
  ctx.globalAlpha = 1;
}

/**
 * One notebook cover, standing at its centre turned by `degrees`: pages
 * peeking out on the open side, a darker spine, a soft light along the top
 * and a tight shadow cast down and to the right, as from one light above.
 */
function cover(
  ctx: CanvasRenderingContext2D,
  scale: number,
  tint: FolderTint,
  paper: string,
  shadow: string,
  cx: number,
  cy: number,
  degrees: number,
  label: boolean,
): void {
  const w = COVER_W;
  const hgt = COVER_H;
  const left = -w / 2;
  const top = -hgt / 2;
  ctx.save();
  ctx.translate(cx, cy);
  ctx.rotate((degrees * Math.PI) / 180);
  // The shadow: blurred, small, offset down and right.
  ctx.save();
  ctx.shadowColor = shadow;
  ctx.shadowBlur = 4.5 * scale;
  ctx.shadowOffsetX = 1.5 * scale;
  ctx.shadowOffsetY = 3.5 * scale;
  ctx.fillStyle = paper;
  roundRect(ctx, left, top, w, hgt, 5);
  ctx.fill();
  ctx.restore();
  // The pages, peeking out past the cover on the open side.
  ctx.fillStyle = paper;
  roundRect(ctx, left + 3, top + 2, w, hgt - 4, 4);
  ctx.fill();
  ctx.fillStyle = mix(paper, "#000000", 0.08);
  roundRect(ctx, -left - 1, top + 2.5, 2.4, hgt - 5, 1);
  ctx.fill();
  // The cover, lit a touch from above, with the spine darker down its bound side.
  const gradient = ctx.createLinearGradient(0, top, 0, -top);
  gradient.addColorStop(0, mix(tint.card, "#ffffff", 0.14));
  gradient.addColorStop(1, tint.card);
  ctx.fillStyle = gradient;
  roundRect(ctx, left, top, w, hgt, 5);
  ctx.fill();
  ctx.fillStyle = tint.back;
  ctx.beginPath();
  ctx.moveTo(left + 8, top);
  ctx.lineTo(left + 5, top);
  ctx.arcTo(left, top, left, top + 5, 5);
  ctx.lineTo(left, -top - 5);
  ctx.arcTo(left, -top, left + 5, -top, 5);
  ctx.lineTo(left + 8, -top);
  ctx.closePath();
  ctx.fill();
  ctx.strokeStyle = "rgb(255 255 255 / 0.4)";
  ctx.lineWidth = 1;
  ctx.lineCap = "round";
  ctx.beginPath();
  ctx.moveTo(left + 9, top + 1);
  ctx.lineTo(-left - 4, top + 1);
  ctx.stroke();
  if (label) {
    ctx.fillStyle = "rgb(255 255 255 / 0.92)";
    roundRect(ctx, left + 15, top + 12, 22, 11, 2.5);
    ctx.fill();
    ctx.globalAlpha = 0.55;
    ctx.strokeStyle = tint.ink;
    ctx.lineWidth = 1.4;
    ctx.beginPath();
    ctx.moveTo(left + 19, top + 17.5);
    ctx.lineTo(left + 32, top + 17.5);
    ctx.stroke();
    ctx.globalAlpha = 1;
  }
  ctx.restore();
}

function roundRect(ctx: CanvasRenderingContext2D, x: number, y: number, w: number, hgt: number, r: number): void {
  ctx.beginPath();
  ctx.moveTo(x + r, y);
  ctx.arcTo(x + w, y, x + w, y + hgt, r);
  ctx.arcTo(x + w, y + hgt, x, y + hgt, r);
  ctx.arcTo(x, y + hgt, x, y, r);
  ctx.arcTo(x, y, x + w, y, r);
  ctx.closePath();
}

/** `a` moved towards `b` by `t`, both `#rrggbb`. */
function mix(a: string, b: string, t: number): string {
  const channel = (hex: string, i: number) => parseInt(hex.slice(1 + i * 2, 3 + i * 2), 16);
  const out = [0, 1, 2].map((i) => Math.round(channel(a, i) + (channel(b, i) - channel(a, i)) * t));
  return `rgb(${out.join(" ")})`;
}
