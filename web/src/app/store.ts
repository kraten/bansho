import { decodePage, emptyPage, encodePage, type PageFile } from "../model/pageFile";

const PAGE_KEY = "bansho.scratch-page";
const SAVE_DELAY_MS = 400;

/**
 * Keeps the scratch page in this browser's own storage, as a page file, the
 * way the iPhone and iPad app keeps its scratch page: nothing leaves the
 * browser. Saving waits a moment for the pen to pause and writes the whole
 * file at once. A page this app cannot read is set aside, never written over.
 */
export class PageStore {
  private pending: ReturnType<typeof setTimeout> | null = null;
  private latest: PageFile | null = null;

  constructor(private readonly onError: (message: string) => void) {}

  load(): PageFile {
    let text: string | null;
    try {
      text = localStorage.getItem(PAGE_KEY);
    } catch {
      this.onError("This browser is not letting Bansho keep anything, so the page will be gone when the tab closes.");
      return emptyPage();
    }
    if (text === null) return emptyPage();
    try {
      return decodePage(text);
    } catch {
      try {
        localStorage.setItem(`${PAGE_KEY}.unreadable-${Date.now()}`, text);
        localStorage.removeItem(PAGE_KEY);
      } catch {
        // Nowhere to set it aside: leave it where it is, and start on a fresh page.
      }
      this.onError("The page kept here could not be read. It has been set aside, and this is a fresh page.");
      return emptyPage();
    }
  }

  /** Saves `page` once the pen has paused for a moment. */
  save(page: PageFile): void {
    this.latest = page;
    if (this.pending !== null) clearTimeout(this.pending);
    this.pending = setTimeout(() => this.flush(), SAVE_DELAY_MS);
  }

  /** Writes what is waiting at once: when the tab is hidden or closed. */
  flush(): void {
    if (this.pending !== null) clearTimeout(this.pending);
    this.pending = null;
    const page = this.latest;
    if (!page) return;
    this.latest = null;
    try {
      localStorage.setItem(PAGE_KEY, encodePage(page));
    } catch {
      this.onError("This browser has no room left to keep the page. Save a copy so nothing is lost.");
    }
  }
}

const TOOLS_KEY = "bansho.tools";

/** The tools as they were last left, or null. */
export function loadTools(): unknown {
  try {
    const text = localStorage.getItem(TOOLS_KEY);
    return text === null ? null : (JSON.parse(text) as unknown);
  } catch {
    return null;
  }
}

export function saveTools(tools: unknown): void {
  try {
    localStorage.setItem(TOOLS_KEY, JSON.stringify(tools));
  } catch {
    // The tools are a convenience; losing them loses nothing written.
  }
}
