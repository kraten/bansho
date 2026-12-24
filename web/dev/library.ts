/*
 * The library on its own, with sample notebooks, for checking it in a
 * browser at /dev/library.html. It keeps its own database, apart from the
 * app's. Add `?reset` to put the samples back, `?empty` for a first visit,
 * and `?reset&notes` for the notebooks in the homepage's pictures of the app.
 */

import "./library.css";
import { EditorScreen } from "../src/app/editorScreen";
import { setBlobSource } from "../src/ink/pictures";
import { mountLibrary } from "../src/library";
import { brushSpec } from "../src/model/brush";
import { nextId } from "../src/model/ids";
import type { PageElement, PageFile } from "../src/model/pageFile";
import { strokePoints } from "../src/model/strokePoints";
import { DAY, NIGHT, NOTES, type NoteName } from "../src/site/notes";
import { PLANT_PAGE, type SamplePage } from "../src/site/pages";
import { createLibraryStore } from "../src/store/libraryStore";
import { A4, type LibraryStore, type Paper, type PaperTemplate, type PaperTone } from "../src/store/types";
import { LAKE_PAGE, MOON_PAGE, RAMEN_PAGE } from "./pages";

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
setBlobSource((hash) => store.blob(hash));
if (!params.has("empty") && (await store.snapshot()).notebooks.length === 0) {
  await (params.has("notes") ? seedNotes(store) : seed(store));
  clock = null;
}

mountLibrary(document.getElementById("library")!, store, {
  openNotebook(id) {
    const over = document.createElement("div");
    over.className = "dev-notebook";
    document.body.append(over);
    const back = (): void => {
      editor.destroy();
      over.remove();
    };
    const editor = new EditorScreen(over, store, id, { back, pageShown: () => undefined }, 0);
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

/** A shelf of everyday notebooks, with the homepage's own pages and notes in them, for its pictures of the app. */
async function seedNotes(library: LibraryStore): Promise<void> {
  const { width, height } = A4;
  const make = async (when: number, title: string, folder: string | null, cover: number, paper: Paper, elements: readonly PageElement[]) => {
    clock = when;
    const notebook = await library.createNotebook({ title, folder, cover, paper, width, height });
    const [page] = await library.pages(notebook.id);
    await library.savePage(page!.id, { width, height, elements, unread: [] });
    return notebook;
  };
  const note = (name: NoteName): [Paper, PageElement[]] => {
    const { paper, tone, write } = NOTES[name];
    return [{ template: paper, tone }, write(tone === "night" ? NIGHT : DAY)];
  };

  const painted = async ({ paper, painting, drawn, last }: SamplePage): Promise<[Paper, PageElement[]]> => {
    const file = await library.putBlob(new Uint8Array(await (await fetch(painting.url)).arrayBuffer()), "image/webp");
    return [paper, [...drawn(), ...last()].map((element) => (element.type === "image" ? { ...element, file } : element))];
  };

  clock = at(9, 10, 20);
  const kitchen = await library.createFolder("Kitchen", null, 3);
  const school = await library.createFolder("School", null, 1);
  const travel = await library.createFolder("Travel", null, 0);
  await make(at(8, 9, 5), "Pancakes", kitchen.id, 1, ...note("pancakes"));
  await make(at(8, 10, 5), "Dinners", kitchen.id, 1, ...note("dinners"));
  await make(at(8, 11, 5), "Counting", school.id, 2, ...note("count"));
  await make(at(8, 12, 5), "Sleep", school.id, 3, ...note("sleep"));
  await make(at(8, 13, 5), "Camping", travel.id, 4, ...note("camping"));
  await make(at(8, 14, 5), "Geography", null, 2, ...note("water"));
  await make(at(8, 16, 5), "New room", null, 0, ...note("room"));
  await make(at(7, 18, 12), "Sketchbook", null, 4, ...note("cat"));
  await make(at(5, 16, 5), "Japanese", null, 0, ...note("trees"));
  await make(at(4, 20, 45), "Ramen", null, 1, ...(await painted(RAMEN_PAGE)));
  await make(at(3, 21, 18), "Night sky", null, 3, ...(await painted(MOON_PAGE)));
  await make(at(2, 9, 40), "Diary", null, 2, ...note("saturday"));
  await make(at(1, 19, 22), "Cabin trip", null, 2, ...(await painted(LAKE_PAGE)));
  const biology = await make(at(1, 9, 15), "Biology", null, 1, ...(await painted(PLANT_PAGE)));
  await library.updateNotebook(biology.id, { favorite: true });
}
