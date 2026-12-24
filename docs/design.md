# Design language

Bansho is clean paper. The interface stays out of the way of the page: white
surfaces, near-black ink for text and icons, one blue for what is chosen.
Everything is drawn for Bansho, except the tool tray's drawings and the sticker
packs, which come from an MIT-licensed open-source project and are credited in
`THIRD_PARTY_NOTICES.md`.

## Colour

All interface colours live in `Tone` (`ui/theme/Theme.kt`), which reads from
the palette in force: `LightTones` or `DarkTones`. `BanshoTheme` puts one in
force before anything reads a colour, so every screen follows a change without
knowing about it. The library's menu offers Match the system, Light and Dark.

- **Surface.** White: the library, cards, bars, sheets, menus.
- **Canvas.** One quiet grey behind the pages in the editor.
- **Field.** The resting fill of a field, a value, a quiet tile.
- **Line.** Hairlines: the edge of a card, a divider.
- **Ink, Body, Quiet.** Text and icons, in three steps. Quiet is still dark
  enough to read with ease on white.
- **Accent.** One blue: the chosen chip, the chosen page, the action a screen
  is for. **AccentSoft** is the tint behind something chosen.
- **Danger.** Red, only for what destroys something.

Colours on pens, papers, notebook marks and folders are the user's content,
not the interface.

**The dark palette** is the same paper by lamplight: a warm charcoal rather
than the usual blue slate, warm off-white ink, and the blue lifted until it
reads on the dark (with dark text on it). Pages keep their own paper, so a white
page stays white; only the wall behind it, the bars and the tray go dark. The
tray has its own dark set, and a pen holding dark ink gets a faint light edge
on it so it does not sink in. The colours at the head of the library are lifted
and softened by night. The window and the splash take the dark surface when the system is dark.

## Shape

Everything is a rounded rectangle, and the larger the surface the rounder its
corners (`Corners`): 8 for small marks, 12 for buttons and fields, 16 for cards
and menus, 28 for dialogs and tool cards, and full rounding for floating bars,
chips and round buttons.

## Type

- **Display:** the system's serif at a semibold weight. It carries the few large
  titles: the greeting at the head of the library, a dialog's title.
- **Everything else:** the system face.

## Icons

Icons are drawn for Bansho on a 24 unit grid: a pen line two units thick with
round ends, at most one part filled solid. An icon is bare. Only one that is
switched on, or under a finger, sits on a round patch of tone.

Every option in a menu has an icon before its words, by the owner's wish, so a
menu can be read at a glance. The option in force is drawn in blue and ticked
at the end. `BanshoMenuItem` will not build without an icon.

## The app icon

No letters, by the owner's wish: the icon is an object. A page of notes,
tilted as a page on a desk is, with a second sheet beneath it; three lines of
writing sitting on its rules, the middle one under a swipe of highlighter; and
the pencil from the tray finishing the last line, its end running out of the
frame. The ground is cobalt, lit from the upper left, with dotted
paper fading across it. The themed icon is the page in outline with its
writing and the pencil. `tools/make_icon.py` writes all three layers;
`LauncherIconTest` shows them under launcher masks, on light and dark
wallpapers, and themed.

The splash screen is white, as the library behind it is, with the icon as a
rounded tile in the middle, 152 dp across: small enough that Android 12 and
later, which keep only the middle 192 dp circle of a splash icon, never cut its
corners (a test checks this). On Android 12 and later the pencil writes: the
last line draws itself in behind the pencil's point as it travels along it,
in a little under a second, and ends exactly on the still tile. On a fresh
start the first frame waits until the line is written, so it is never cut off
half way; a slower start waits for nothing. Android 10 and 11 show the still
tile as the window's background until the first frame, then the app puts on
its plain theme.

## The library

A page of cards under a wash of their own colours.

- **The wash.** The head of the library is washed in the colours of what is
  on the shelf: the covers of the first notebooks and the first folders, taken
  in turn, at most four, each a soft field hung from above the top edge. They
  are laid round the colour wheel so each meets a neighbouring hue and none
  muddies another, and a fine grain keeps the falloff from banding. It is gone
  before the first card, so no two libraries look alike and the wash changes
  as the shelf does; an empty shelf has moss and slate blue. By night the
  colours are lifted toward the ink and laid thinner, so they glow rather than
  muddy the dark. The fields drift: each sways across and bobs on a beat of its
  own over a 32 second loop, slow enough to be felt more than watched, and
  holds still when the system's animations are off. It belongs to the page: it
  slides away with the shelf, at half its pace.
- **The greeting.** The time of day in the display face, with one line under
  it: a word of welcome at the top of the library, a fact anywhere else (how
  many notebooks a folder holds, what a search found, how long the trash
  keeps things). When a view has nothing in it, this line says so, and it is
  the only place that does.
- **Search** floats at the upper end as a round white button and opens out
  into a field when it is asked for.
- **How sync stands** is a round white button of the same size beside search,
  once an account is connected: a mark and never a word, by the owner's wish,
  so the greeting beside it does not move when sync stops or starts. A ring
  closed with a tick is synced, an arc running round is syncing, a ring in
  dashes is offline, and a red ring with an exclamation mark needs the person.
  The words are in the Sync dialog, a tap away.
- **The views.** The one in force is a tinted pill with its name; the others
  wait as bare icons. Inside a folder the same line is the way back out: a
  house, then each folder down to the open one.
- **A notebook card** has, from the top: when it was last written in, trailed
  by a mark in the notebook's own colour (a dot, or a star once it is a
  favourite); two lines kept for its name, with the card's menu level with the
  first; and the top of its first page.
- **A folder card** is a card in a colour of its own, with a file folder
  standing in its foot. Sheets show over the folder's back when it holds
  something, and what it holds is written on its front: so many notebooks, so
  many folders, or "Empty". Text on a folder is an ink of the folder's own
  hue, dark enough to read on every tone of it.
- **Folder colours.** Eight, chosen from the folder's menu:
  coral, amber, leaf, lagoon, sky, plum, rose and graphite. A folder nobody has
  painted gets one of the first five from its id, as before folders could be
  painted, so no folder changes colour by itself. A colour is stored as its
  place in the list, so the list is only ever added to at the end.
- **Folders go inside folders**, as deep as wanted. Moving one shows every
  folder as a tree; the folder itself and everything inside it cannot be
  chosen, and are drawn faint.
- **Carrying.** Hold a card to pick it up: it lifts, a little larger and
  tilted, with a shadow, and leaves its outline in dashes where it stood. It
  follows the finger and leans the way it is moved. A folder that can take it
  grows, rings itself in its own ink and opens its mouth when the card is over
  it; let go there and the card dives in, the folder gulps, and the shelf
  closes up behind it. The trail at the head of a folder takes cards too, the
  house included, to carry something out. Anywhere else the card flies back to
  its place. Held and let go without moving, a card opens its menu. After a
  drop a white pill at the foot says where the card went, with Undo, for five
  seconds. Near the top or foot of the shelf it scrolls, so a card can reach a
  folder out of sight.
- **An empty library, or an empty folder,** shows the outlines of its first
  two cards, drawn in dashes. Touching one starts a notebook or brings in a
  PDF. Views that cannot hold new notebooks (favourites, trash, a search) stay
  bare.
- One round blue button at the foot starts something new. Its shadow is the
  only one with colour in it: the button's own blue.

Every card has the same parts at the same heights, so the grid never goes
ragged.

## The editor

The page runs from edge to edge. Small white bars float over its upper
corners: the way back, the pages and where one is among them, and on the far
side a menu headed by the notebook's name. Pages open as a sheet of
thumbnails over the editor.

- **Lock.** A padlock beside the menu locks the notebook for reading: the tray
  slides away, nothing that changes a page is offered, and pen and finger only
  turn and zoom. A white pill at the foot says "View only" and unlocks it. A
  notebook stays locked until it is unlocked, on this device.
- **View.** The menu chooses how pages follow each other. Vertical: one under
  the next, scrolled down. Horizontal: side by side, each fitted whole between
  the bars and the tray; a swipe pulled past the page's edge, or flicked, turns
  to the next page with the neighbour sliding in behind the finger, and a
  pinch zooms within the page. The choice is the same for every notebook.
- **Typed words.** The text tool is a key in the tray, its letter in the colour
  words will be typed in. A tap on a page opens a box there, or opens the words
  already under the tap; the box is a real text field laid over the page at the
  page's scale, framed in dashes, and the tray steps aside for the keyboard. A
  tap anywhere else ends the typing. Words are moved, sized and recoloured with
  the lasso, like ink. A new box starts as narrow as a letter and grows with
  the words typed, to the page's margin, where they wrap; dragging the handle
  in the middle of either side of a selected box sets its width, and its words
  wrap to it from then on. Selected, a box's bar adds its font, letter size,
  bold, italic, underline, strike-through and alignment, for the whole box.
  Their card sets the font, the letter size in points and
  the colour. **Fonts**, by the owner's wish: thirty-two open fonts are
  carried in the app, grouped as Notewise groups its fonts (sans serif, serif,
  monospace, handwriting, display), so they work offline and in a PDF. Each
  is listed in its own face after a sample of its letters; the menu above the
  tray, the text card and a selected box's Font all open the same list.
- **Write to type**, by the owner's wish: with a box open, the pen writing
  anywhere beside it is shown faintly in blue and, a moment after it lifts,
  read and typed into the box at the cursor, a space put between words; a
  quick tap beside the box still ends the typing. It is read on the tablet by
  Google's ML Kit, the owner's choice over the keyboard's own handwriting. It
  is off until turned on on the text card, which first says, in the card and
  in two sentences, that it is one download of about 15 MB and that ML Kit
  sends Google usage data; "What is sent?" opens the exact list. The owner
  found the full text too much to read. Only an agreement turns it on. While
  the reader downloads, a bar with the megabytes so far stands on the card and
  over the top of the page. It is there from the tap: the first time, ML Kit
  spends some seconds on its own list of languages before it asks for
  anything. It says when nothing is arriving, and ends in "ready"
  or in "Try again", which does not ask again. ML Kit tells no progress, so
  the bar measures the folder its downloader writes to. By the owner's wish it is also offered once, the
  first time the pen writes beside an open box: the same notice, as a dialog,
  and asked only that once per device, whatever the answer. It is set per device and never syncs, and until it
  is on ML Kit does not start: its own start at launch is taken out of the
  app's manifest.
- **Resizing settles where it is worth settling**, by the owner's wish. A
  picture, a sticker or anything else upright, pulled by its corner, lands its
  far edges on the page's edges and its half-inch margins and on the edges of
  the things around it, or takes the width or height of one of them; a line
  across the page, or a dashed frame round the thing matched, shows which. A
  box of words pulled by its corner lands on the letter sizes the text tool
  offers, its size shown in a small tag beside the corner; pulled by a side,
  its width lands on the same lines or another box's width. Handwriting is
  never a target, and a turned selection never snaps.
- **Pictures.** A photograph print in the tray opens the system's picker; the
  picture chosen arrives on the page in view, at most a little over half the
  page across, selected so it can be placed at once. Photographs stand upright
  whatever way the camera stored them.
- **Cornell paper** is laid out as the method has it: a band across the top
  for the title, then the cue column beside the notes, then the summary across
  the foot, behind three strong lines that meet. Its small pictures in the tray
  and in the new-notebook dialog are drawn the same way.
- A dialog fits the screen it is on, with a margin all round. On a phone its
  rows fold: the paper sheets share the width, and what stood side by side
  stacks. On a short screen what it holds scrolls, fading at the edge, and its
  title and buttons stay in view.

### The tool tray

The tray at the foot of the page holds small tools on the left of a rule and,
on the right, tools standing in the tray with only their working ends showing.
Its layout, drawings, colours and motion come from an MIT-licensed open-source
project (see `THIRD_PARTY_NOTICES.md`) and live in `ui/editor/tray`, with
their own colour table (`TrayColors`). Keep them together and keep them
consistent.

- A standing tool sits eight units low. It stands up when a pen hovers over
  it or a finger presses it, and stays standing while it is in hand: the
  same 300 milliseconds, eased in and out.
- **Touching the tool in hand puts it down**, by the owner's wish: it sinks,
  its options go with it, and with nothing in hand a finger, a pen and a mouse
  all move the page, as a plain scroll does. A tap still follows a link. The
  shape in use and the arrow, raised while arrows are drawn, are put down the
  same way. The next touch picks a tool up again.
- **A notebook or PDF opens with nothing in hand**, by the owner's wish: it is
  there to be read and moved about in first, and nothing is written on it by
  accident. Colours, widths and every other setting of a tool are kept from
  one notebook to the next; which tool was held is not. Only the notebook on
  the homepage, which asks to be written on, opens with the pen.
- The three shapes are three ways into the shape tool. Each rises on its own
  when it is pointed at, and touching one picks the tool up with that shape,
  which then stays raised in front of the other two. The line and the arrow
  are in the tool's options.
- **Shapes and arrows look like a whiteboard's**, by the owner's wish
  (Excalidraw's, which they pointed at). A shape or a line is not ink but a
  drawing kept as what it is: sketched by hand with a seeded wobble, so it
  looks the same every time, in one of three sloppinesses (ruled, steady,
  loose). The shape tool's card offers what Excalidraw offers: the stroke
  colour, a background (none or five light washes) and how it is filled
  (hachure, cross-hatch or solid), three stroke widths, solid, dashed or
  dotted, the sloppiness, sharp or round edges, and opacity, each choice a
  small drawing of itself on a tile. The card's preview is the real thing,
  drawn on white paper in both themes, since inks are chosen for paper.
- **Lines and arrows** are picked from the Lines row at the top of the arrows
  card: straight, curved or elbowed. Picking one takes up the arrow tool, and
  the arrow in the tray stays raised while it is in hand. Its card adds the
  arrowheads at each end (none, arrow, triangle, dot, bar). A curved arrow
  comes out gently bowed. Selected on its own, a line shows round handles at
  its ends and its middle: the ends stretch it, the middle bends it (or moves
  an elbow's turn), and its heads keep their size however far it goes. A
  shape selected on its own gets a box that hugs it, turned with it, whose
  corner stretches it to any width and height.
- **The selection bar** names each action with an icon before its word:
  Style, Colour, Arrange, Duplicate, Delete, Done. Style appears when shapes
  or lines are selected and opens their whole look to change in place, the
  same options as their tools: another kind of shape in the same box, or
  another kind of line between the same ends (a line turned curved bows
  gently; turned straight or elbowed, it drops its bends), the arrowheads, the
  stroke colour, background and fill, width, line style, sloppiness, edges
  and opacity. Each change is one undo step. What the selected ones do not
  share shows with nothing picked. The bar stands beside the selection,
  above it when there is room, else below or to a side, so it never covers
  what it acts on; only a selection filling the screen has it at the top.
- **Remove background**, by the owner's wish, on the bar of a picture
  selected alone: Google's subject finder (ML Kit, through Play services)
  finds what the picture is of, on the tablet, and the rest turns clear. The
  result is a new picture file in the same box, keeping any erasing, so Undo
  brings back the original. Before the first use, a notice says what Play
  services fetches and what ML Kit sends Google (usage diagnostics, not the
  picture); the agreement is kept per device and never syncs. A picture with
  nothing standing out, or no Play services, is told so and left as it was.
- **Layers**, by the owner's wish: the selection bar's Arrange brings a
  selection to the front, forward, backward or to the back. Forward and
  backward step past the next thing the selection overlaps, so on a page of
  many strokes every step can be seen. A selection at rest is drawn in its
  place in the stack, so the change shows at once; it is lifted over
  everything only while it is dragged. Highlighter ink takes its place in the
  stack like anything else, by the owner's wish, so the newest thing is always
  on top: a highlighter laid over a shape tints it. A highlighter is
  see-through, and on light paper it is multiplied into what is beneath it, so
  words under it stay fully dark. Going over the same place again with a new
  stroke deepens the colour, as a real highlighter does; one stroke, by the
  owner's wish, is an even wash however it crosses itself. The eraser always takes only
  the part of a highlight it passes over, a highlight being long; pen strokes
  follow the eraser's Whole stroke or Precise setting.
- **The page alone**, by the owner's wish: a tap beside the pages puts every
  control away (the bars rise out of sight, the tray sinks), and any tap brings
  them back. While they are away a finger only moves the page, so its tap is
  always free to bring them back; the pen still writes, and back brings them
  back first.
- Where the screen is narrower than the tray, a finger scrolls it from any tool
  in it, the shapes included: a touch that moves on scrolls and picks nothing up.
- The options used most slide out from behind the tray's upper edge. They are
  part of the page, not a popup, so writing is never blocked by them.
- A button at the end of that strip opens the tool's settings card: a picture
  of the line it will draw, thickness to a fine degree, its colours with the
  whole palette to swap them from, and whatever is particular to the tool.
  Every palette ends in a dot ringed in every hue, by the owner's wish: it opens
  a picker for any colour at all (a field of one hue's shades, the hues
  beneath, the colour's code), and what is mixed there goes where the
  palette's colour would, as the pen lifts. The shapes in the tray, the shape
  buttons and the fill buttons take the background colour chosen for shapes.
  A selected shape's bar has Fill beside its Colour, by the owner's wish: no
  fill, the five washes, the whole palette and any colour, a touch away.
- The lasso, undo and redo sit in the bar at the top right, by the owner's
  wish, beside the paper and the lock; on a narrow screen on a line of their
  own under it. The tray holds only what draws or goes on the page. The
  lasso picks things up: a tap picks up the thing under it (a stroke of ink by
  its ink, a line by itself, anything else by its box), and a loop drawn round
  things picks them up. Other tools pick things up too, by the owner's wish:
  with a shape or a line in hand a tap on a thing selects it, since a tap draws
  nothing; with a pen or the highlighter, resting the pen on a thing for a
  moment selects it, and keeping it down carries it, while a quick tap still
  writes a dot, so a full stop inside a box or a table stays a full stop.
  Handwriting is left to the lasso. There is no separate hand in the tray:
  nothing in hand is the hand, and once a pen has been used fingers move the
  page whatever is held. Touched again, the lasso is put down and what was held
  before comes back: a tool, or nothing.
- The last things in the tray are not tools to hold but things to add, in
  this order by the owner's wish: a picture, links, videos and tables, then
  stickers and arrows. Each opens a
  card (or, for a picture, the system's picker) standing over it, and stirs
  when a pen is pointed at it. The tray holds only what goes on the page; the
  page's own paper is chosen from the bar at the top. The cards are the
  app's own: the same white sheet, head, outlined tiles and
  blue for what is chosen as a tool's settings card, so that everything that
  opens over the tray reads as one family.
  - **Stickers** and **arrows**, by the owner's wish each in a slot of its
    own, apart, neither over the other: a pig sticker and an arrow, shown
    as stickers cut from their sheet, with a white border round their
    outline and a soft shadow beneath, their lower ends under the tray's
    edge like every other tool. The pig was drawn looking over an edge, so
    here it looks over the tray's. Each opens a card of its own. The arrow
    is drawn in the colour arrows are placed in, the way a pen in the tray
    shows its ink; arrows start out in the ballpoint's deep blue, by the
    owner's choice. The stickers' card has search on one side of its head
    and the way out on the other, then the sticker packs, each a tile with
    its cover sticker, then the stickers themselves, large, with nothing
    round them. The arrows' card holds the colour arrows are drawn in, the
    lines to draw, and the arrow stickers. A sticker pointed at turns a
    little, as one does coming off its sheet; the list dissolves at an edge
    where it goes on rather than being cut across.
  - **Links**: a link card with a chain mark, for web addresses with or
    without a preview, YouTube videos among them, and in time links to
    other pages. **Table**: a ruled card that opens a grid to choose a
    table's size.
  - Every card that opens over the tray rises the last few points into
    place out of its tool. It is never faded in, so it reads from its first
    frame.
- **Paper**, by the owner's wish, sits in the bar at the top, as a plain
  icon beside the lock: page settings at the top, page tools at the foot.
  It lets down a small card with the page's colours and its rulings as
  named tiles, the same card the tray's cards are made of. It stays open
  while papers are tried, and is not offered while the notebook is locked.
- Touching a sticker puts it in the middle of the page in view, already
  selected, so it can be moved and sized at once, and the card steps aside.
- The selection's bar is a row of icons, each named in a tip while a pen
  points at it or a finger rests on it. It stands above the selection, or
  below it when the selection is near the bars at the top, and never over
  those bars or the tray.

### Stickers

The sticker art comes from an MIT-licensed open-source project and ships with
the app under that licence (see `THIRD_PARTY_NOTICES.md`). A sticker is drawn from
lines and curves, never from pixels, so it stays sharp at any zoom and in an
exported PDF.

- The eraser, by the owner's wish, takes only what it passes over from
  everything but handwriting, in either of its modes (Whole stroke and
  Precise say how it treats pen strokes): a highlight, a drawn shape or line,
  a picture. Where it crosses a shape's lines, the shape becomes ink in its
  own colour and width (its outline, its dashes, its hachure, its arrowheads),
  and that ink is cut like any stroke; a solid fill cannot be cut, so it stays
  beneath as a shape of its own with no outline, and rubbing inside a fill
  without touching a line leaves it alone. A picture is cleared where the
  eraser goes, so what is beneath shows; the clearing is kept beside the
  picture, never baked into its file, so it can be undone. The eraser gathers
  what the pen reports and erases once a frame, so rubbing long highlights
  does not lag.
- A sticker is not ink. The eraser passes over it. It is moved, sized, turned,
  copied and removed through a selection: draw the lasso round its middle, or tap it
  with the lasso.
- An arrow is line art of one colour, so it takes a colour: the one chosen in
  the panel when it is placed, and any other later, from the selection's
  Colour. A picture has colours of its own and is never tinted.
- A page stores which sticker it holds, not the picture
  (`docs/spec/sticker-format.md`). A sticker's name, once shipped, never
  changes.

## Motion

Motion is used where it explains something: the tool you pick stands up in the
tray and its options rise from behind it, and a card carried to a folder is
seen to go into it. Controls answer a press by changing
tone, never by moving. Nothing is hidden behind an entrance animation; content
is on screen from the first frame.

## Shadows

Only things that float cast a shadow, and always the same kind: straight down,
soft and faint (`floatShadow`). The floating bars, the search button, the
round create button, menus, tool cards and the tray have one. Cards in the
library do not: a hairline is enough.

## Hard rules

- Every control drawn must work.
- Text clears its background by a real margin of contrast.
- Things that are compared side by side line up on shared rows, whatever
  their content.
- Touch targets are at least 44 dp. The tray's small tools are drawn smaller
  than that, and rely on the touch area reaching past the
  drawing; never pack them closer than they are.
- Every string is in `strings.xml`, ready to translate.
