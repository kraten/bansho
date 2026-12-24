/*
 * Where settings are kept in this browser: `localStorage`, when it is there
 * and allowed. The notebook on the homepage forgets its settings with the
 * page, so trying a pen there never changes the pens in the app.
 */

let kept = true;

/** From here on, settings are read as if none were kept, and none are kept. */
export function forgetSettings(): void {
  kept = false;
}

export function browserStorage(): Storage | null {
  if (!kept) return null;
  try {
    return typeof localStorage === "undefined" ? null : localStorage;
  } catch {
    return null;
  }
}
