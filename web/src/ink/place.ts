/*
 * New stickers, pictures, web cards and tables, placed and sized as Android's
 * `InkCanvasView` places them (`placeSticker`, `placePicture`, `placeWeb`,
 * `placeTable`): centred where the editor says, made smaller when the page
 * is too small to hold them, and kept on the page. Each comes with a new id
 * and z 0; the editor puts it on top when it adds it.
 */

import { nextId } from "../model/ids";
import {
  IDENTITY,
  IMAGE_MAX_SIDE,
  IMAGE_MIN_SIDE,
  isValidHash,
  isValidLink,
  isWebLink,
  linkSite,
  STICKER_MAX_SIDE,
  STICKER_MIN_SIDE,
  TABLE_DEFAULT_COLUMN,
  TABLE_MAX_COLUMNS,
  TABLE_MAX_ROWS,
  TABLE_MIN_COLUMN,
  tableMinRowHeight,
  TEXT_MAX_FONT_SIZE,
  TEXT_MIN_FONT_SIZE,
  WEB_MAX_DESCRIPTION,
  WEB_MAX_SITE,
  WEB_MAX_TITLE,
  type Affine,
  type ImageElement,
  type StickerElement,
  type TableElement,
  type WebElement,
  type WebKind,
} from "../model/pageFile";
import { isTintable, placedStickerSize } from "../stickers/shelf";
import { tableWidth, tableHeight } from "./tables";
import { webCardSize } from "./webCards";

/** A sticker is at most this share of the page across, and of its height. */
export const STICKER_PAGE_SHARE = 0.9;
/** A picture is this share of the page across, or of its height, whichever fits. */
export const PICTURE_PAGE_SHARE = 0.6;
/** How far from the page's edges a web card or a table keeps. */
export const TEXT_MARGIN = 24;

export interface PagePoint {
  readonly x: number;
  readonly y: number;
}

export interface PageSize {
  readonly width: number;
  readonly height: number;
}

const BLACK = 0xff000000;
/** The text tool's first letter size, which a new table takes unless told otherwise. */
const DEFAULT_TABLE_FONT_SIZE = 16;

function clamp(value: number, min: number, max: number): number {
  return Math.min(max, Math.max(min, value));
}

/** Where a box of this size stands, centred on `centre` and kept on the page. */
function centredOn(centre: PagePoint, width: number, height: number, page: PageSize): Affine {
  const left = clamp(centre.x - width / 2, 0, Math.max(0, page.width - width));
  const top = clamp(centre.y - height / 2, 0, Math.max(0, page.height - height));
  return [1, 0, 0, 1, left, top];
}

/**
 * A sticker from the shelf, at the size its pack places it, made smaller
 * when the page is too small to hold it, centred on `centre`. `tint` is
 * kept only for a pack that takes one (the arrows). Null when the shelf does
 * not carry the sticker.
 */
export function newSticker(key: string, tint: number, centre: PagePoint, pageSize: PageSize): StickerElement | null {
  const size = placedStickerSize(key);
  if (!size) return null;
  const fit = Math.min(
    1,
    Math.min((pageSize.width * STICKER_PAGE_SHARE) / size.width, (pageSize.height * STICKER_PAGE_SHARE) / size.height),
  );
  const width = clamp(size.width * fit, STICKER_MIN_SIDE, STICKER_MAX_SIDE);
  const height = clamp(size.height * fit, STICKER_MIN_SIDE, STICKER_MAX_SIDE);
  return {
    type: "sticker",
    id: nextId(),
    z: 0,
    transform: centredOn(centre, width, height, pageSize),
    sticker: key,
    width,
    height,
    tint: isTintable(key) ? tint >>> 0 : 0,
  };
}

/**
 * A picture from the blob store, a little over half the page across (or
 * down, whichever fits), in its own shape, centred on `centre`. The natural
 * size is the picture's own, in pixels, as it stands upright. Null for a
 * picture with no size or a hash that is not one.
 */
export function newImage(hash: string, naturalWidth: number, naturalHeight: number, centre: PagePoint, pageSize: PageSize): ImageElement | null {
  if (!(naturalWidth > 0) || !(naturalHeight > 0) || !isValidHash(hash)) return null;
  const fit = Math.min((pageSize.width * PICTURE_PAGE_SHARE) / naturalWidth, (pageSize.height * PICTURE_PAGE_SHARE) / naturalHeight);
  const width = clamp(naturalWidth * fit, IMAGE_MIN_SIDE, IMAGE_MAX_SIDE);
  const height = clamp(naturalHeight * fit, IMAGE_MIN_SIDE, IMAGE_MAX_SIDE);
  return {
    type: "image",
    id: nextId(),
    z: 0,
    transform: centredOn(centre, width, height, pageSize),
    file: hash,
    width,
    height,
    erased: [],
  };
}

/** What a web card shows besides its address, for a card made from a preview. */
export interface WebPreview {
  readonly kind?: WebKind;
  readonly description?: string;
  readonly site?: string;
  /** The preview's picture in the blob store. */
  readonly image?: string | null;
}

/**
 * A web address as a card. With no preview (the web fetches none: nothing
 * here goes online) it is a line of linked words, as Android makes one
 * without a preview: the title, or the address when there is none, and the
 * site the address is on. Sized as Android's `WebCards.defaultSize`, narrowed
 * to the page, and centred on `centre` when given (else set at the page's
 * margin). Null when `url` is not a web address that may be stored.
 */
export function newWebCard(url: string, title: string, centre?: PagePoint, pageSize?: PageSize, preview: WebPreview = {}): WebElement | null {
  if (!isWebLink(url) || !isValidLink(url)) return null;
  const kind = preview.kind ?? "link";
  const words = title.slice(0, WEB_MAX_TITLE);
  const size = webCardSize(kind, words === "" ? url : words);
  const fit = pageSize ? Math.min(1, (pageSize.width - TEXT_MARGIN * 2) / size.width) : 1;
  const width = size.width * fit;
  const height = size.height * fit;
  const transform: Affine =
    centre && pageSize ? centredOn(centre, width, height, pageSize) : [1, 0, 0, 1, TEXT_MARGIN, TEXT_MARGIN];
  const image = preview.image ?? null;
  return {
    type: "web",
    id: nextId(),
    z: 0,
    transform,
    kind,
    url,
    title: words,
    description: (preview.description ?? "").slice(0, WEB_MAX_DESCRIPTION),
    site: (preview.site ?? linkSite(url)).slice(0, WEB_MAX_SITE),
    image: image !== null && isValidHash(image) ? image : null,
    width,
    height,
  };
}

/** Letters and colour for a new table: the text tool's, as on Android. */
export interface TableStyle {
  readonly fontSize?: number;
  /** ARGB. */
  readonly color?: number;
}

/**
 * An empty table of `rows` by `columns` with a heading row, centred on
 * `centre`; wider than the page allows, its columns narrow to fit. Rows and
 * columns are brought into Android's limits.
 */
export function newTable(rows: number, columns: number, centre: PagePoint, pageSize?: PageSize, style: TableStyle = {}): TableElement {
  const rowCount = clamp(Math.round(rows), 1, TABLE_MAX_ROWS);
  const columnCount = clamp(Math.round(columns), 1, TABLE_MAX_COLUMNS);
  const fontSize = clamp(style.fontSize ?? DEFAULT_TABLE_FONT_SIZE, TEXT_MIN_FONT_SIZE, TEXT_MAX_FONT_SIZE);
  const color = style.color !== undefined && style.color >>> 24 !== 0 ? style.color >>> 0 : BLACK;
  let columnWidths = Array.from({ length: columnCount }, () => TABLE_DEFAULT_COLUMN);
  const room = pageSize ? pageSize.width - TEXT_MARGIN * 2 : Infinity;
  if (columnWidths.reduce((sum, w) => sum + w, 0) > room) {
    const narrow = Math.max(room / columnCount, TABLE_MIN_COLUMN);
    columnWidths = columnWidths.map(() => narrow);
  }
  const table: TableElement = {
    type: "table",
    id: nextId(),
    z: 0,
    transform: IDENTITY,
    rows: rowCount,
    columns: columnCount,
    columnWidths,
    rowHeights: Array.from({ length: rowCount }, () => tableMinRowHeight(fontSize)),
    cells: Array.from({ length: rowCount }, () => Array.from({ length: columnCount }, () => "")),
    fontSize,
    header: true,
    color,
  };
  const width = tableWidth(table);
  const height = tableHeight(table);
  const transform: Affine = pageSize
    ? centredOn(centre, width, height, pageSize)
    : [1, 0, 0, 1, centre.x - width / 2, centre.y - height / 2];
  return { ...table, transform };
}

/**
 * A web address as typed or pasted, made whole, as Android's
 * `Links.cleanWeb`: trimmed, and given `https://` when it has no scheme. Null
 * when it is not one.
 */
export function cleanWebLink(text: string): string | null {
  let trimmed = text.trim();
  if (trimmed.startsWith("<") && trimmed.endsWith(">")) trimmed = trimmed.slice(1, -1);
  if (trimmed === "") return null;
  const whole = trimmed.includes("://") ? trimmed : `https://${trimmed}`;
  return isWebLink(whole) && isValidLink(whole) ? whole : null;
}

const YOUTUBE =
  /^(?:https?:\/\/)?(?:www\.|m\.|music\.)?(?:youtube\.com\/(?:watch\?(?:.*&)?v=|shorts\/|live\/|embed\/)|youtu\.be\/|youtube-nocookie\.com\/embed\/)([A-Za-z0-9_-]{11})(?:[?&#/].*)?$/i;

/** The YouTube video an address points at, as its eleven-character id, or null, as Android's `Links.youTubeId`. */
export function youTubeId(url: string): string | null {
  return YOUTUBE.exec(url.trim())?.[1] ?? null;
}
