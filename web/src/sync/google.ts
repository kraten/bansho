/*
 * Google sign-in for Drive, with Google Identity Services' token model
 * (`google.accounts.oauth2.initTokenClient`). The only access asked for is
 * Drive's app data folder, which holds what Bansho writes there and nothing
 * else of the person's.
 *
 * Google's script is loaded only when the person turns sync on, or has it on:
 * a first visit never reaches Google. Which Google Cloud client this copy of
 * Bansho is comes from `VITE_GOOGLE_CLIENT_ID` when it is built; a copy built
 * without one cannot sync, and says so.
 */

import { RemoteAuthError, RemoteOfflineError } from "./errors";
import type { TokenSource } from "./drive";

export const GIS_SCRIPT = "https://accounts.google.com/gsi/client";
/** Drive's app data folder, and nothing else. */
export const DRIVE_SCOPE = "https://www.googleapis.com/auth/drive.appdata";

/** A token is renewed this long before Google says it runs out. */
const EARLY_MILLIS = 60_000;
/** How long a quiet request may take before it counts as refused. */
const QUIET_TIMEOUT_MILLIS = 30_000;
/** How long the person has to answer Google's window. */
const ASK_TIMEOUT_MILLIS = 10 * 60_000;

/** Why connecting did not, as Android's `GoogleDrive.Failure` says it; a person who backed out is not a failure. */
export type ConnectFailure = "not-configured" | "offline" | "blocked" | "refused";

/** This copy's Google Cloud client id, or null when it was built without one. */
export function googleClientId(): string | null {
  const id = (import.meta.env.VITE_GOOGLE_CLIENT_ID as string | undefined)?.trim();
  return id ? id : null;
}

// ---- The parts of Google Identity Services used here -----------------------------------------

interface TokenResponse {
  readonly access_token?: string;
  readonly expires_in?: number | string;
  readonly scope?: string;
  readonly error?: string;
  readonly error_description?: string;
}

interface ClientError {
  readonly type?: string;
  readonly message?: string;
}

interface TokenClient {
  requestAccessToken(overrides?: { prompt?: string; login_hint?: string }): void;
}

interface Oauth2 {
  initTokenClient(config: {
    client_id: string;
    scope: string;
    callback: (response: TokenResponse) => void;
    error_callback?: (error: ClientError) => void;
    prompt?: string;
  }): TokenClient;
  hasGrantedAllScopes(response: TokenResponse, ...scopes: string[]): boolean;
  revoke(token: string, done?: () => void): void;
}

declare global {
  interface Window {
    google?: { accounts?: { oauth2?: Oauth2 } };
  }
}

let loading: Promise<Oauth2> | null = null;

/** Loads Google's script once, when it is first needed. */
export function loadGoogle(): Promise<Oauth2> {
  const ready = window.google?.accounts?.oauth2;
  if (ready) return Promise.resolve(ready);
  loading ??= new Promise<Oauth2>((resolve, reject) => {
    const script = document.createElement("script");
    script.src = GIS_SCRIPT;
    script.async = true;
    script.onload = () => {
      const oauth2 = window.google?.accounts?.oauth2;
      if (oauth2) resolve(oauth2);
      else reject(new RemoteOfflineError("Google's sign-in did not start"));
    };
    script.onerror = () => {
      script.remove();
      loading = null;
      reject(new RemoteOfflineError("Google could not be reached"));
    };
    document.head.append(script);
  });
  return loading;
}

/** What one request for a token came to. */
export type Answer =
  | { readonly kind: "token"; readonly token: string; readonly expiresAt: number }
  /** Google wants the person to sign in, choose an account or agree, which a quiet request cannot do. */
  | { readonly kind: "needs-person" }
  | { readonly kind: "cancelled" }
  | { readonly kind: "blocked" }
  | { readonly kind: "refused"; readonly why: string };

/** Where the current token is kept, so every tab of this browser, and a reload, can use it while it lasts. */
export const TOKEN_KEY = "bansho.sync.token";

/**
 * Tokens for one account's Drive, asked of Google as they are needed: with
 * the person, when they connect or sign in again, and quietly otherwise.
 *
 * A token lasts an hour. It is kept in this browser (never sent anywhere but
 * Google's own addresses) so that a reload or another tab need not ask again.
 * Asking quietly opens Google's window for a moment, which a browser allows
 * only just after the person touched the page; when it cannot, the person is
 * asked to sign in again, as Android asks when Google wants them to.
 */
export class GoogleTokens implements TokenSource {
  private client: TokenClient | null = null;
  private pending: ((answer: Answer) => void) | null = null;

  constructor(
    private readonly clientId: string,
    /** The account a quiet request is for, once known. */
    public account: string | null,
    private readonly now: () => number = Date.now,
    private readonly storage: Storage | null = browserStorage(),
  ) {}

  /** A token still good for a while, without asking anyone. */
  get held(): string | null {
    const kept = this.kept();
    // A token asked for while connecting is kept before Drive has said whose it is.
    const whose = kept?.account ?? null;
    return kept && kept.expiresAt - EARLY_MILLIS > this.now() && (whose === null || this.account === null || whose === this.account) ? kept.token : null;
  }

  async token(): Promise<string> {
    return this.held ?? this.quietly();
  }

  async refresh(stale: string): Promise<string> {
    if (this.kept()?.token === stale) this.forget();
    return this.quietly();
  }

  /**
   * Asks Google with the person: their account, and their agreement the first
   * time. Call it from their tap, so the browser lets Google's window open.
   */
  async ask(): Promise<Answer> {
    const hint = this.account ?? undefined;
    return this.request({ prompt: hint ? "" : "select_account", ...(hint ? { login_hint: hint } : {}) }, ASK_TIMEOUT_MILLIS);
  }

  /** Gives back Bansho's access to the account's Drive. What is in it stays. */
  async revoke(): Promise<void> {
    const token = this.kept()?.token;
    this.forget();
    if (!token) return;
    try {
      const oauth2 = await loadGoogle();
      await new Promise<void>((resolve) => oauth2.revoke(token, resolve));
    } catch {
      // Access lapses with the token in any case.
    }
  }

  private async quietly(): Promise<string> {
    // Google's window opens only just after a touch; without one, asking would only be blocked.
    const activation = (navigator as Navigator & { userActivation?: { isActive: boolean } }).userActivation;
    if (activation && !activation.isActive) throw new RemoteAuthError("Google wants the person to sign in again");
    let answer: Answer;
    try {
      answer = await this.request({ prompt: "none", ...(this.account ? { login_hint: this.account } : {}) }, QUIET_TIMEOUT_MILLIS);
    } catch (failure) {
      if (failure instanceof RemoteOfflineError) throw failure;
      throw new RemoteAuthError("Google could not be asked for a token");
    }
    if (answer.kind === "token") return answer.token;
    throw new RemoteAuthError(answer.kind === "refused" ? `Google refused access (${answer.why})` : "Google wants the person to sign in again");
  }

  private async request(overrides: { prompt: string; login_hint?: string }, timeout: number): Promise<Answer> {
    const oauth2 = await loadGoogle();
    this.client ??= oauth2.initTokenClient({
      client_id: this.clientId,
      scope: DRIVE_SCOPE,
      callback: (response) => this.answered(oauth2, response),
      error_callback: (error) => this.failed(error),
    });
    // One request at a time: an earlier one still waiting is given up.
    this.pending?.({ kind: "cancelled" });
    return new Promise<Answer>((resolve) => {
      const timer = setTimeout(() => settle({ kind: "cancelled" }), timeout);
      const settle = (answer: Answer) => {
        clearTimeout(timer);
        if (this.pending === settle) this.pending = null;
        resolve(answer);
      };
      this.pending = settle;
      try {
        this.client!.requestAccessToken(overrides);
      } catch (failure) {
        settle({ kind: "refused", why: failure instanceof Error ? failure.message : "unknown" });
      }
    });
  }

  private answered(oauth2: Oauth2, response: TokenResponse): void {
    const settle = this.pending;
    if (!settle) return;
    if (response.error) {
      const why = response.error;
      if (why === "interaction_required" || why === "login_required" || why === "consent_required" || why === "account_selection_required") {
        settle({ kind: "needs-person" });
      } else if (why === "access_denied") {
        settle({ kind: "cancelled" });
      } else {
        settle({ kind: "refused", why });
      }
      return;
    }
    // Google lets a person untick what is asked for: without Drive's folder there is nothing to sync with.
    if (!response.access_token || !oauth2.hasGrantedAllScopes(response, DRIVE_SCOPE)) {
      settle({ kind: "refused", why: "the Drive folder was not allowed" });
      return;
    }
    const seconds = Number(response.expires_in ?? 3600);
    const expiresAt = this.now() + (Number.isFinite(seconds) ? seconds : 3600) * 1000;
    this.keep({ token: response.access_token, expiresAt, account: this.account });
    settle({ kind: "token", token: response.access_token, expiresAt });
  }

  private failed(error: ClientError): void {
    const settle = this.pending;
    if (!settle) return;
    if (error.type === "popup_closed") settle({ kind: "cancelled" });
    else if (error.type === "popup_failed_to_open") settle({ kind: "blocked" });
    else settle({ kind: "refused", why: error.type ?? "unknown" });
  }

  private kept(): { token: string; expiresAt: number; account: string | null } | null {
    try {
      const json = JSON.parse(this.storage?.getItem(TOKEN_KEY) ?? "null") as { token?: unknown; expiresAt?: unknown; account?: unknown } | null;
      if (!json || typeof json.token !== "string" || typeof json.expiresAt !== "number") return null;
      return { token: json.token, expiresAt: json.expiresAt, account: typeof json.account === "string" ? json.account : null };
    } catch {
      return null;
    }
  }

  private keep(token: { token: string; expiresAt: number; account: string | null }): void {
    try {
      this.storage?.setItem(TOKEN_KEY, JSON.stringify(token));
    } catch {
      // Asked for again next time.
    }
  }

  /** Forgets the token kept: once refused, and when the person disconnects. */
  forget(): void {
    try {
      this.storage?.removeItem(TOKEN_KEY);
    } catch {
      // Nothing kept.
    }
  }
}

function browserStorage(): Storage | null {
  try {
    return typeof localStorage === "undefined" ? null : localStorage;
  } catch {
    return null;
  }
}
