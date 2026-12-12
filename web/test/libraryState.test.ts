import { describe, expect, test } from "vitest";
import { noticeParagraphs } from "../src/library/dialogs";
import { describeTime, greetingFor } from "../src/library/format";
import {
  COVER_COLOURS,
  FOLDER_TINTS,
  buildLibraryState,
  folderAndInside,
  folderTintIndex,
  folderTree,
  headColours,
  hueOf,
  javaHash,
  subline,
  type LibraryView,
} from "../src/library/state";
import { softHyphens } from "../src/library/tiles";
import { HlcClock, stampText } from "../src/model/hlc";
import type { FolderRecord, LibrarySnapshot, NotebookRecord } from "../src/store/types";

function folder(id: string, name: string, parent: string | null = null, colour = -1): FolderRecord {
  return { id, name, parent, colour, created: 1, stamp: stampText(HlcClock.pack(500, 0)) };
}

function notebook(id: string, title: string, changes: Partial<NotebookRecord> = {}): NotebookRecord {
  return {
    id,
    title,
    folder: null,
    cover: 0,
    paper: "ruled",
    tone: "white",
    width: 595,
    height: 842,
    favorite: false,
    created: 1,
    changed: 1,
    opened: 1,
    trashed: null,
    stamp: "1",
    ...changes,
  };
}

function snapshot(folders: FolderRecord[], notebooks: NotebookRecord[]): LibrarySnapshot {
  return { folders, notebooks, pageCounts: new Map(notebooks.map((n) => [n.id, 2])) };
}

const top: LibraryView = { section: "notebooks", folderId: null, query: "" };

// Ported from Android's LibraryStateTest rules: what the shelf shows for each view.
describe("library state", () => {
  const library = snapshot(
    [folder("f1", "Semester 2"), folder("f2", "exam prep"), folder("f3", "Week 3", "f1"), folder("f4", "Lost", "gone")],
    [
      notebook("a", "Organic Chemistry", { changed: 30, created: 3, favorite: true }),
      notebook("b", "algebra", { changed: 50, created: 1 }),
      notebook("c", "Calculus", { changed: 10, created: 2, folder: "f1" }),
      notebook("d", "Old drafts", { trashed: 40 }),
      notebook("e", "Scratch", { trashed: 90 }),
      notebook("f", "Strays", { folder: "missing", changed: 20 }),
    ],
  );

  test("the top of the library shows its folders by name and its notebooks by last change", () => {
    const state = buildLibraryState(library, "recent", top);
    expect(state.loading).toBe(false);
    expect(state.folders.map((it) => it.folder.name)).toEqual(["exam prep", "Lost", "Semester 2"]);
    // A notebook whose folder has gone counts as at the top.
    expect(state.notebooks.map((it) => it.notebook.id)).toEqual(["b", "a", "f"]);
    expect(state.trashCount).toBe(2);
    expect(state.libraryEmpty).toBe(false);
    const semester = state.folders.find((it) => it.folder.id === "f1")!;
    expect(semester.notebookCount).toBe(1);
    expect(semester.folderCount).toBe(1);
    expect(semester.changedAt).toBe(10);
    // A folder holding no notebook says when it changed itself.
    expect(state.folders.find((it) => it.folder.id === "f2")!.changedAt).toBe(500);
  });

  test("sorts by name and by date created", () => {
    expect(buildLibraryState(library, "name", top).notebooks.map((it) => it.notebook.id)).toEqual(["b", "a", "f"]);
    expect(buildLibraryState(library, "created", top).notebooks.map((it) => it.notebook.id)).toEqual(["a", "b", "f"]);
  });

  test("inside a folder: the path down to it, and only what it holds", () => {
    const state = buildLibraryState(library, "recent", { ...top, folderId: "f3" });
    expect(state.path.map((f) => f.id)).toEqual(["f1", "f3"]);
    expect(state.notebooks).toEqual([]);
    expect(state.folders).toEqual([]);
    expect(subline(state)).toBe("This folder is empty.");
    const semester = buildLibraryState(library, "recent", { ...top, folderId: "f1" });
    expect(semester.folders.map((it) => it.folder.id)).toEqual(["f3"]);
    expect(subline(semester)).toBe("1 notebook");
  });

  test("a folder that has gone drops the view back to the top", () => {
    const state = buildLibraryState(library, "recent", { ...top, folderId: "nowhere" });
    expect(state.path).toEqual([]);
    expect(subline(state)).toBe("What will you write today?");
  });

  test("search looks through the whole library and shows no folders", () => {
    const state = buildLibraryState(library, "recent", { ...top, folderId: "f3", query: "  CAL " });
    expect(state.notebooks.map((it) => it.notebook.id)).toEqual(["c"]);
    expect(state.folders).toEqual([]);
    expect(subline(state)).toBe("1 notebook found");
    const none = buildLibraryState(library, "recent", { ...top, query: "zzz" });
    expect(subline(none)).toBe("No notebook is called that.");
  });

  test("favourites and the trash", () => {
    const favourites = buildLibraryState(library, "recent", { ...top, section: "favourites" });
    expect(favourites.notebooks.map((it) => it.notebook.id)).toEqual(["a"]);
    expect(favourites.path).toEqual([]);
    const trash = buildLibraryState(library, "recent", { ...top, section: "trash" });
    expect(trash.notebooks.map((it) => it.notebook.id)).toEqual(["e", "d"]);
    expect(subline(trash)).toBe("Notebooks in the trash are deleted for good after 30 days.");
    const empty = buildLibraryState(snapshot([], []), "recent", { ...top, section: "trash" });
    expect(subline(empty)).toBe("The trash is empty.");
  });

  test("an empty library says so, once loaded", () => {
    const state = buildLibraryState(snapshot([], []), "recent", top);
    expect(state.libraryEmpty).toBe(true);
    expect(subline(state)).toBe("No notebooks yet. Start one to write on.");
  });

  test("the folder tree reads each folder, then those inside it, and keeps strays", () => {
    const folders = [folder("1", "b"), folder("2", "a", "1"), folder("3", "c", "2"), folder("4", "loop", "5"), folder("5", "pool", "4")];
    expect(folderTree(folders).map((node) => [node.folder.id, node.depth])).toEqual([
      ["1", 0],
      ["2", 1],
      ["3", 2],
      ["4", 0],
      ["5", 1],
    ]);
    expect([...folderAndInside(folders, "1")].sort()).toEqual(["1", "2", "3"]);
  });
});

describe("library colours", () => {
  test("a folder nobody painted takes its colour from its id, as on Android", () => {
    expect(javaHash("abc")).toBe(96354);
    expect(javaHash("01890000-0000-7000-8000-000000000001")).toBe(
      // Kotlin's "01890000-0000-7000-8000-000000000001".hashCode()
      [..."01890000-0000-7000-8000-000000000001"].reduce((h, c) => (Math.imul(31, h) + c.charCodeAt(0)) | 0, 0),
    );
    expect(folderTintIndex({ id: "abc", colour: -1 })).toBe(4);
    expect(folderTintIndex({ id: "abc", colour: 6 })).toBe(6);
    expect(folderTintIndex({ id: "abc", colour: 99 })).toBe(4);
  });

  test("the head is washed in the shelf's colours, taken in turn, at most four, round the wheel", () => {
    const item = (id: string, cover: number) => ({ notebook: notebook(id, id, { cover }), pageCount: 1, contentAt: 1 });
    const folderItem = (id: string, colour: number) => ({ folder: folder(id, id, null, colour), notebookCount: 0, changedAt: 1, folderCount: 0 });
    const colours = headColours({
      notebooks: [item("a", 3), item("b", 3), item("c", 0), item("d", 1)],
      folders: [folderItem("x", 1), folderItem("y", 5)],
    });
    expect(colours).toHaveLength(4);
    expect(colours).toContain(COVER_COLOURS[3]);
    expect(colours).toContain(FOLDER_TINTS[1]!.back);
    expect(colours).toContain(COVER_COLOURS[0]);
    expect(colours).toContain(FOLDER_TINTS[5]!.back);
    const hues = colours.map(hueOf);
    expect(hues).toEqual([...hues].sort((a, b) => a - b));
    expect(headColours({ notebooks: [], folders: [] }).sort()).toEqual([COVER_COLOURS[2], COVER_COLOURS[3]].sort());
  });
});

describe("library words", () => {
  test("greets by the time of day", () => {
    expect(greetingFor(5)).toBe("Good morning");
    expect(greetingFor(11)).toBe("Good morning");
    expect(greetingFor(12)).toBe("Good afternoon");
    expect(greetingFor(16)).toBe("Good afternoon");
    expect(greetingFor(17)).toBe("Good evening");
    expect(greetingFor(3)).toBe("Good evening");
  });

  test("says when the way a person would", () => {
    const now = new Date(2026, 11, 12, 10, 0).getTime();
    // ICU puts a narrow space before AM in some versions and a plain one in others.
    const said = (time: Date) => describeTime(time.getTime(), now, "en-US").replace(/\s/g, " ");
    expect(said(new Date(2026, 11, 12, 9, 28))).toBe("Today, 9:28 AM");
    expect(said(new Date(2026, 11, 11, 20, 28))).toBe("Yesterday, 8:28 PM");
    expect(said(new Date(2026, 4, 29, 1, 56))).toBe("May 29, 1:56 AM");
    expect(said(new Date(2025, 4, 29, 1, 56))).toBe("May 29, 2025");
    expect(describeTime(new Date(2026, 4, 29, 13, 56).getTime(), now, "en-GB")).toBe("29 May, 13:56");
  });

  test("long names break between syllables, never leaving fewer than three letters at an end", () => {
    const soft = "\u00ad";
    const broken = softHyphens("Thermodynamics");
    expect(broken.split(soft)).toEqual(["Ther", "mo", "dy", "nam", "ics"]);
    // One sound is never split.
    expect(softHyphens("Mathematics")).not.toContain(`t${soft}h`);
  });

  test("the notices file is read as paragraphs and headings", () => {
    const lines = ["# Third-party notices", "", "Bansho is licensed", "under the AGPL.", "", "## Fonts", "- `Inter`, by", "  someone", "> quoted"];
    expect(noticeParagraphs(lines)).toEqual([
      [false, "Bansho is licensed under the AGPL."],
      [true, "Fonts"],
      [false, "\u2022 Inter, by someone quoted"],
    ]);
  });
});
