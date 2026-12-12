/*
 * The library on its own, with sample notebooks, for checking it in a
 * browser at /dev/library.html. It keeps its own database, apart from the
 * app's. Add `?reset` to put the samples back, `?empty` for a first visit.
 */

import { mountLibrary } from "../src/library";
import { brushSpec } from "../src/model/brush";
import { nextId } from "../src/model/ids";
import type { PageElement, PageFile } from "../src/model/pageFile";
import { strokePoints } from "../src/model/strokePoints";
import { createLibraryStore } from "../src/store/libraryStore";
import { A4, type LibraryStore, type PaperTemplate, type PaperTone } from "../src/store/types";

const params = new URLSearchParams(location.search);
const name = params.has("empty") ? "bansho-dev-library-empty" : "bansho-dev-library";

if (params.has("reset") || params.has("empty")) {
  await new Promise<void>((resolve) => {
    const request = indexedDB.deleteDatabase(name);
    request.onsuccess = request.onerror = request.onblocked = () => resolve();
  });
}

/** The clock the samples are written by, so they carry the times the screenshots show. */
let clock: number | null = null;
const store = await createLibraryStore({ name, now: () => clock ?? Date.now() });
if (!params.has("empty") && (await store.snapshot()).notebooks.length === 0) {
  await seed(store);
  clock = null;
}

mountLibrary(document.getElementById("library")!, store, {
  openNotebook(id) {
    console.info(`The editor would open notebook ${id} here.`);
  },
});

/** Lines of wavy handwriting down a page, the way the Android screenshots fill theirs. */
function writing(lengths: readonly number[], dark: boolean, top = 92, step = 47): PageFile {
  const elements: PageElement[] = lengths.map((length, line) => {
    const samples = [];
    const y = top + line * step;
    // Each line a run of loops, a little uneven, as quick handwriting is.
    for (let x = 0; x <= length * 1.6; x += 1.5) {
      const wobble = Math.sin(x / 5 + line) * 4.2 + Math.sin(x / 17 + line * 1.7) * 1.6;
      samples.push({ x: 70 + x, y: y + wobble, t: Math.round(x * 3) });
    }
    return {
      type: "stroke",
      id: nextId(),
      z: line,
      transform: [1, 0, 0, 1, 0, 0],
      brush: brushSpec("ballpoint", dark ? 0xffe9e6df : 0xff26272b, 2.2),
      points: strokePoints(samples, "stylus", { pressure: false, tilt: false, orientation: false }),
    };
  });
  return { width: A4.width, height: A4.height, elements, unread: [] };
}

/** A time some days ago at a given hour, never later than a minute ago. */
function at(daysAgo: number, hour: number, minute: number): number {
  const when = new Date();
  when.setDate(when.getDate() - daysAgo);
  when.setHours(hour, minute, 0, 0);
  return Math.min(when.getTime(), Date.now() - 60_000);
}

async function seed(library: LibraryStore): Promise<void> {
  clock = at(196, 1, 56);
  const semester = await library.createFolder("Semester 2", null, 1);
  const exams = await library.createFolder("Exam prep", null, 5);
  const week = await library.createFolder("Week 3", semester.id, 3);
  await library.createFolder("Lecture notes", week.id, 7);
  await library.createFolder("Problem sheets", semester.id, -1);

  const make = async (
    when: number,
    title: string,
    folder: string | null,
    cover: number,
    template: PaperTemplate,
    tone: PaperTone,
    lines: readonly number[],
    favourite = false,
  ) => {
    clock = when;
    const notebook = await library.createNotebook({
      title,
      folder,
      cover,
      paper: { template, tone },
      width: A4.width,
      height: A4.height,
    });
    const [page] = await library.pages(notebook.id);
    await library.savePage(page!.id, writing(lines, tone === "night"));
    if (favourite) await library.updateNotebook(notebook.id, { favorite: true });
    return notebook;
  };

  const titles = ["Calculus", "Quantum notes", "Statistics", "Optics", "Organic lab"];
  for (const [index, title] of titles.entries()) {
    await make(at(196 + index, 1, 56), title, semester.id, 3, "ruled", "white", [180, 220, 150]);
  }
  await make(at(196, 1, 56), "Past papers", exams.id, 1, "grid", "white", [200, 160]);
  await make(at(8, 2, 28), "Night reading", null, 5, "ruled", "night", [280, 270, 150, 210, 260, 230]);
  await make(at(3, 2, 28), "Sketches", null, 4, "blank", "white", [200, 140, 230, 180, 170, 130, 240, 270]);
  await make(at(2, 8, 28), "Lab journal", null, 2, "cornell", "mist", [280, 170, 230, 270, 170, 240]);
  await make(at(1, 8, 28), "Thermodynamics, problem sets", null, 1, "dots", "ivory", [190, 280, 270, 240, 140, 160]);
  await make(at(0, 5, 28), "Linear Algebra", null, 3, "grid", "white", [270, 290, 290, 270, 220, 160]);
  await make(at(0, 9, 28), "Organic Chemistry", null, 0, "ruled", "white", [190, 220, 170, 200, 200, 180], true);
  const drafts = await make(at(199, 19, 56), "Old drafts", null, 2, "ruled", "white", [160, 150, 260, 190, 220, 190]);
  const scratch = await make(at(210, 13, 56), "Scratch", null, 5, "ruled", "white", [240, 170, 260, 130, 260, 160]);
  // Put in the trash lately, so they are still there for a while yet.
  clock = at(4, 19, 56);
  await library.trashNotebook(drafts.id);
  clock = at(15, 13, 56);
  await library.trashNotebook(scratch.id);
}
