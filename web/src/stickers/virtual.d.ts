/** The sticker shelf's index, as `vite.config.ts` brings it in from the Android app's `stickers/index.json`. */
declare module "virtual:bansho-stickers" {
  interface ShelfSticker {
    readonly id: string;
    readonly name: string;
    /** The art's own size, in the units it was drawn in. */
    readonly width: number;
    readonly height: number;
  }

  interface ShelfPack {
    readonly id: string;
    readonly name: string;
    readonly scale: number | null;
    readonly tintable: boolean;
    readonly cover: string;
    readonly stickers: readonly ShelfSticker[];
  }

  const packs: readonly ShelfPack[];
  export default packs;
}
