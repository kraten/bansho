import { describe, expect, test } from "vitest";
import {
  IDENTITY,
  MAX_ERASED_POINTS,
  decodePage,
  emptyPage,
  encodePage,
  isValidLink,
  isValidStickerKey,
  linkSite,
  type ImageElement,
  type KeptElement,
  type PageElement,
  type PageFile,
  type StickerElement,
  type TableElement,
  type WebElement,
} from "../src/model/pageFile";

const HASH = "ab".repeat(32);
const OTHER_HASH = "0123456789abcdef".repeat(4);

const sticker: StickerElement = {
  type: "sticker",
  id: "s",
  z: 1,
  transform: [1, 0, 0, 1, 40, 60],
  sticker: "paper/star",
  width: 120,
  height: 90.5,
  tint: 0,
};

const arrow: StickerElement = { ...sticker, id: "arrow", z: 2, sticker: "arrows/arrow-28", tint: 0xff2563eb, transform: [0, 1, -1, 0, 300, 10] };

const picture: ImageElement = {
  type: "image",
  id: "p",
  z: 3,
  transform: IDENTITY,
  file: HASH,
  width: 200,
  height: 150,
  erased: [
    { points: [10, 20], radius: 5 },
    { points: [0, 0, 50, 40, 90, 45], radius: 8.5 },
  ],
};

const card: WebElement = {
  type: "web",
  id: "w",
  z: 4,
  transform: [1, 0, 0, 1, 24, 400],
  kind: "card",
  url: "https://en.wikipedia.org/wiki/Mitochondrion",
  title: "Mitochondrion - Wikipedia",
  description: "A mitochondrion is an organelle found in the cells of most eukaryotes.",
  site: "en.wikipedia.org",
  image: OTHER_HASH,
  width: 320,
  height: 96,
};

const link: WebElement = { ...card, id: "l", z: 5, kind: "link", description: "", site: "", image: null, width: 220, height: 22.4 };

const table: TableElement = {
  type: "table",
  id: "t",
  z: 6,
  transform: [1, 0, 0, 1, 20, 500],
  rows: 2,
  columns: 3,
  columnWidths: [110, 110, 110],
  rowHeights: [32, 44.5],
  cells: [
    ["Organelle", "Job", "Found in"],
    ["Mitochondrion", "Makes energy", "Animals and plants"],
  ],
  fontSize: 16,
  header: true,
  color: 0xff1b1c20,
};

function json(page: PageFile): Record<string, unknown> & { elements: Record<string, unknown>[] } {
  return JSON.parse(encodePage(page)) as Record<string, unknown> & { elements: Record<string, unknown>[] };
}

function pageOf(...elements: PageElement[]): PageFile {
  return { ...emptyPage(), elements };
}

/** A page file holding these records, as the web and the iPhone and iPad app write one. */
function fileOf(...records: unknown[]): string {
  return JSON.stringify({ ...json(emptyPage()), elements: records });
}

describe("stickers, pictures, web cards and tables go round", () => {
  test("every kind reads back as it was written", () => {
    const page = pageOf(sticker, arrow, picture, card, link, table);
    expect(decodePage(encodePage(page))).toEqual(page);
  });

  test("they are written with the folder format's names, as Android writes them", () => {
    const [s, a, p, w, l, t] = json(pageOf(sticker, arrow, picture, card, link, table)).elements;
    expect(s).toEqual({ height: 90.5, id: "s", sticker: "paper/star", transform: [1, 0, 0, 1, 40, 60], type: "sticker", width: 120, z: 1 });
    expect(a).toMatchObject({ sticker: "arrows/arrow-28", tint: "#FF2563EB" });
    expect(p).toEqual({
      erased: [
        { points: [[10, 20]], radius: 5 },
        { points: [[0, 0], [50, 40], [90, 45]], radius: 8.5 },
      ],
      file: HASH,
      height: 150,
      id: "p",
      type: "image",
      width: 200,
      z: 3,
    });
    expect(w).toEqual({
      description: card.description,
      height: 96,
      id: "w",
      image: OTHER_HASH,
      kind: "card",
      site: "en.wikipedia.org",
      title: card.title,
      transform: [1, 0, 0, 1, 24, 400],
      type: "web",
      url: card.url,
      width: 320,
      z: 4,
    });
    // A link with no description, site or picture leaves them out, as Android does.
    expect(Object.keys(l!)).toEqual(["height", "id", "kind", "title", "transform", "type", "url", "width", "z"]);
    expect(t).toEqual({
      cells: [
        ["Organelle", "Job", "Found in"],
        ["Mitochondrion", "Makes energy", "Animals and plants"],
      ],
      color: "#FF1B1C20",
      columnWidths: [110, 110, 110],
      columns: 3,
      fontSize: 16,
      header: true,
      id: "t",
      rowHeights: [32, 44.5],
      rows: 2,
      transform: [1, 0, 0, 1, 20, 500],
      type: "table",
      z: 6,
    });
  });

  test("a picture nothing was erased from writes no erasures", () => {
    const [p] = json(pageOf({ ...picture, erased: [] })).elements;
    expect("erased" in p!).toBe(false);
  });
});

describe("records Android wrote", () => {
  // As `FolderFormat.elementJson` writes them: stamp, page and link beside the element's own fields.
  const page = "0190f2a1-0000-7000-8000-000000000001";
  const records = [
    {
      id: "0190f2a1-0000-7000-8000-00000000000a",
      stamp: "1733990000000000",
      page,
      z: 7,
      transform: [0.8660254, 0.5, -0.5, 0.8660254, 120.5, 64.25],
      link: "https://example.org/a",
      type: "sticker",
      sticker: "cheeky-piggies/love-blows",
      width: 87.32,
      height: 80.65,
    },
    {
      id: "0190f2a1-0000-7000-8000-00000000000b",
      stamp: "1733990000000001",
      page,
      z: 8,
      type: "sticker",
      sticker: "arrows/arrow-1",
      width: 54.75,
      height: 54,
      tint: "#FFE53935",
    },
    {
      id: "0190f2a1-0000-7000-8000-00000000000c",
      stamp: "1733990000000002",
      page,
      z: 9,
      type: "image",
      file: HASH,
      width: 357,
      height: 238,
      erased: [{ radius: 6, points: [[1.5, 2.5], [30, 40]] }],
    },
    {
      id: "0190f2a1-0000-7000-8000-00000000000d",
      stamp: "1733990000000003",
      page,
      z: 10,
      transform: [1, 0, 0, 1, 40, 500],
      type: "web",
      kind: "video",
      url: "https://www.youtube.com/watch?v=URUJD5NEXC8",
      title: "The cell: a tour of the organelles",
      site: "youtube.com",
      width: 320,
      height: 228,
    },
    {
      id: "0190f2a1-0000-7000-8000-00000000000e",
      stamp: "1733990000000004",
      page,
      z: 11,
      link: "bansho://page/0190f2a1-0000-7000-8000-000000000002",
      type: "table",
      rows: 1,
      columns: 2,
      columnWidths: [110, 140.5],
      rowHeights: [32],
      cells: [["Cell", "Job"]],
      fontSize: 16,
      header: false,
      color: "#FF27479B",
    },
  ];

  test("each is read as its kind, with Android's values", () => {
    const read = decodePage(fileOf(...records));
    expect(read.unread).toEqual([]);
    const [pig, arrowRead, photo, video, grid] = read.elements;
    expect(pig).toMatchObject({ type: "sticker", sticker: "cheeky-piggies/love-blows", width: 87.32, height: 80.65, tint: 0, z: 7 });
    expect(pig!.transform).toEqual([0.8660254, 0.5, -0.5, 0.8660254, 120.5, 64.25]);
    expect(arrowRead).toMatchObject({ type: "sticker", tint: 0xffe53935 });
    expect(photo).toMatchObject({ type: "image", file: HASH, width: 357, height: 238, erased: [{ radius: 6, points: [1.5, 2.5, 30, 40] }] });
    expect(video).toMatchObject({ type: "web", kind: "video", description: "", image: null, site: "youtube.com", width: 320, height: 228 });
    expect(grid).toMatchObject({ type: "table", rows: 1, columns: 2, columnWidths: [110, 140.5], header: false, color: 0xff27479b, cells: [["Cell", "Job"]] });
  });

  test("the fields the web does not use ride along and are written back", () => {
    const written = json(decodePage(fileOf(...records))).elements;
    records.forEach((record, i) => expect(written[i]).toEqual(record));
  });
});

describe("Android's limits", () => {
  const base = { id: "x", z: 0 };

  test("a sticker's box is brought between 1 and 4000 points, and a tint that is not a colour is none", () => {
    const [small, large] = decodePage(
      fileOf(
        { ...base, type: "sticker", sticker: "paper/star", width: 0.2, height: 5, tint: "red" },
        { ...base, id: "y", type: "sticker", sticker: "paper/star", width: 9000, height: 5000 },
      ),
    ).elements as StickerElement[];
    expect([small!.width, small!.height, small!.tint]).toEqual([1, 5, 0]);
    expect([large!.width, large!.height]).toEqual([4000, 4000]);
  });

  test("a web card's words are cut to Android's lengths, its box kept between 8 and 4000, and a bad picture dropped", () => {
    const [read] = decodePage(
      fileOf({
        ...base,
        type: "web",
        kind: "card",
        url: "https://example.org",
        title: "t".repeat(400),
        description: "d".repeat(700),
        site: "s".repeat(200),
        image: "not-a-hash",
        width: 2,
        height: 5000,
      }),
    ).elements as WebElement[];
    expect([read!.title.length, read!.description.length, read!.site.length]).toEqual([300, 600, 120]);
    expect(read!.image).toBeNull();
    expect([read!.width, read!.height]).toEqual([8, 4000]);
  });

  test("a table's columns, letters and colour are brought into range, and it has headings unless it says not", () => {
    const [read] = decodePage(
      fileOf({ ...base, type: "table", rows: 1, columns: 2, columnWidths: [10, 3000], rowHeights: [1], cells: [["a", "b"]], fontSize: 900, color: "#00FF0000" }),
    ).elements as TableElement[];
    expect(read!.columnWidths).toEqual([24, 2000]);
    expect(read!.rowHeights).toEqual([1]);
    expect(read!.fontSize).toBe(400);
    expect(read!.color).toBe(0xff000000);
    expect(read!.header).toBe(true);
  });

  test("damaged erasures are passed over and the picture is still read", () => {
    const [read] = decodePage(
      fileOf({
        ...base,
        type: "image",
        file: HASH,
        width: 10,
        height: 10,
        erased: [
          { radius: 0, points: [[1, 1]] },
          { radius: 2, points: "no" },
          "not an erasure",
          { radius: 3, points: [[1, 2], ["x", 4], [5, 6]] },
          { radius: 4, points: [] },
        ],
      }),
    ).elements as ImageElement[];
    expect(read!.erased).toEqual([{ radius: 3, points: [1, 2, 5, 6] }]);
  });

  test("erasing past the most a picture keeps is left out", () => {
    const many = Array.from({ length: MAX_ERASED_POINTS }, (_, i) => [i % 100, 1]);
    const [read] = decodePage(
      fileOf({ ...base, type: "image", file: HASH, width: 10, height: 10, erased: [{ radius: 1, points: many }, { radius: 1, points: [[5, 5]] }] }),
    ).elements as ImageElement[];
    expect(read!.erased).toHaveLength(1);
    expect(read!.erased[0]!.points).toHaveLength(MAX_ERASED_POINTS * 2);
  });
});

describe("damaged records stay unread and are written back unchanged", () => {
  const damaged: Record<string, unknown>[] = [
    // Sticker names become file addresses: only two well-formed words are taken.
    { id: "a", type: "sticker", sticker: "../../etc/passwd", width: 10, height: 10 },
    { id: "b", type: "sticker", sticker: "Paper/Star", width: 10, height: 10 },
    { id: "c", type: "sticker", sticker: "paper/star", width: "10", height: 10 },
    { id: "d", type: "sticker", sticker: "paper/star", height: 10 },
    { id: "e", type: "image", file: "AB".repeat(32), width: 10, height: 10 },
    { id: "f", type: "image", file: HASH, width: 10, height: null },
    { id: "g", type: "web", kind: "link", url: "javascript:alert(1)", title: "", width: 100, height: 20 },
    { id: "h", type: "web", kind: "link", url: "https://localhost/a", title: "", width: 100, height: 20 },
    { id: "i", type: "web", kind: "embed", url: "https://example.org", title: "", width: 100, height: 20 },
    { id: "j", type: "web", kind: "card", url: "https://example.org/a b", title: "", width: 100, height: 20 },
    { id: "k", type: "table", rows: 0, columns: 1, columnWidths: [], rowHeights: [], cells: [], fontSize: 12, color: "#FF000000" },
    { id: "l", type: "table", rows: 61, columns: 1, columnWidths: [10], rowHeights: [10], cells: [["a"]], fontSize: 12 },
    { id: "m", type: "table", rows: 1, columns: 2, columnWidths: [10], rowHeights: [10], cells: [["a", "b"]], fontSize: 12 },
    { id: "n", type: "table", rows: 1, columns: 2, columnWidths: [10, 0], rowHeights: [10], cells: [["a", "b"]], fontSize: 12 },
    { id: "o", type: "table", rows: 1, columns: 2, columnWidths: [10, 10], rowHeights: [10], cells: [["a", 2]], fontSize: 12 },
    { id: "p", type: "table", rows: 2, columns: 1, columnWidths: [10], rowHeights: [10, 10], cells: [["a"]], fontSize: 12 },
    { id: "q", type: "table", rows: 1, columns: 1, columnWidths: [10], rowHeights: [10], cells: [["a"]] },
  ];

  test("none of them is read, and each goes back as it came", () => {
    const read = decodePage(fileOf(...damaged));
    expect(read.elements).toEqual([]);
    expect(read.unread).toEqual(damaged);
    expect(json(read).elements).toEqual(damaged);
  });

  test("a sticker from a pack this app does not carry is still read, and kept", () => {
    const [read] = decodePage(fileOf({ id: "a", z: 0, type: "sticker", sticker: "later-pack/new-one", width: 30, height: 30 })).elements;
    expect(read).toMatchObject({ type: "sticker", sticker: "later-pack/new-one" });
  });

  test("a kind from a newer app is still kept whole", () => {
    const record = { id: "a", z: 0, type: "hologram", width: 30, height: 40, depth: 3 };
    const [read] = decodePage(fileOf(record)).elements as KeptElement[];
    expect(read).toMatchObject({ type: "kept", box: { width: 30, height: 40 } });
    expect(json(pageOf(read!)).elements[0]).toEqual(record);
  });
});

describe("names and links", () => {
  test("sticker names are two words of lower-case letters, digits and single hyphens, joined by one slash", () => {
    expect(isValidStickerKey("paper/star")).toBe(true);
    expect(isValidStickerKey("cheeky-piggies/love-blows")).toBe(true);
    expect(isValidStickerKey("paper/star/two")).toBe(false);
    expect(isValidStickerKey("paper--x/star")).toBe(false);
    expect(isValidStickerKey("paper/")).toBe(false);
    expect(isValidStickerKey(`${"a".repeat(60)}/${"b".repeat(36)}`)).toBe(false);
  });

  test("a link is a web address with a dot in its host, or a page of the notebook", () => {
    expect(isValidLink("https://example.org")).toBe(true);
    expect(isValidLink("HTTP://example.org/x?y=1")).toBe(true);
    expect(isValidLink("https://localhost:8080/")).toBe(false);
    expect(isValidLink("bansho://page/0190f2a1-0000-7000-8000-000000000002")).toBe(true);
    expect(isValidLink("bansho://page/x")).toBe(false);
    expect(isValidLink("mailto:a@example.org")).toBe(false);
    expect(isValidLink(`https://example.org/${"a".repeat(2048)}`)).toBe(false);
  });

  test("a site is the bare host, without www", () => {
    expect(linkSite("https://www.Example.org:443/a?b")).toBe("example.org");
    expect(linkSite("https://en.wikipedia.org/wiki/Mitochondrion")).toBe("en.wikipedia.org");
  });
});
