package app.bansho.stickers

import android.graphics.Picture

/**
 * A sticker's drawing: its own size, in the units the art was drawn in, and a
 * recording that draws it into a box of that size. A recording is made of
 * lines and curves, so it stays sharp however far a page is zoomed, on screen
 * and in an exported PDF alike.
 */
class StickerArt(val width: Float, val height: Float, val picture: Picture)
