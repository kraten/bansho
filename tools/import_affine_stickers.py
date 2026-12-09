#!/usr/bin/env python3
"""
Copies AFFiNE's sticker packs into the Android app's assets.

Bansho ships the sticker art of AFFiNE (https://github.com/toeverything/AFFiNE,
MIT licence, see THIRD_PARTY_NOTICES.md). This script is the whole of that
import, kept so it can be repeated and checked:

    python3 tools/import_affine_stickers.py /path/to/AFFiNE

It reads `packages/frontend/templates/stickers/<Pack>/Content/*.svg` from an
AFFiNE checkout and writes `android/app/src/main/assets/stickers/`:

    index.json                 the packs, in the order the app shows them,
                               which of them are line art that takes a colour,
                               and the sticker that stands for each as its cover
    <pack id>/<sticker id>.svg the art, byte for byte as AFFiNE has it

What it changes on the way:

- File names become stable ids (lower case, digits and hyphens). A sticker's
  id is stored in every note that uses it, so an id, once shipped, must never
  change. New art gets a new id.
- Two files are left out: AFFiNE's own logo, which is its trade mark and has
  no place in another app, and `Arrows/source.svg`, which is a leftover
  working file and not a sticker.
- A few names are corrected or made plain for the screen reader that reads
  them out (the ids of the same stickers are derived from the corrected name).
"""

import json
import re
import shutil
import sys
from pathlib import Path

REPO = Path(__file__).resolve().parent.parent
TARGET = REPO / "android" / "app" / "src" / "main" / "assets" / "stickers"

# Pack folder in AFFiNE -> (id, name shown, page points per unit of the art when first placed,
# whether the art is of one colour and so can be drawn in any other, and the id of the sticker
# shown wherever one picture has to stand for the whole pack).
PACKS = {
    "Cheeky Piggies": ("cheeky-piggies", "Cheeky Piggies", 120 / 360, False, "swag"),
    "Contorted Stickers": ("contorted", "Contorted Stickers", 120 / 360, False, "cat"),
    "Paper": ("paper", "Paper", 150 / 512, False, "medal"),
    "Arrows": ("arrows", "Arrows", 0.75, True, "arrow-28"),
}

# (pack folder, file stem) left out, and why (see the notes above).
LEFT_OUT = {
    ("Contorted Stickers", "AFFiNE"),
    ("Arrows", "source"),
}

# (pack folder, file stem) -> the name shown and read out.
RENAMED = {
    ("Paper", "AFFiNE AI"): "Magic wand",
    ("Paper", "Atention"): "Attention",
    ("Paper", "A lot of question"): "A lot of questions",
    ("Paper", "+1"): "Plus one",
    ("Cheeky Piggies", "Hi~"): "Hi",
    ("Cheeky Piggies", "Me_ Really_"): "Me? Really?",
    ("Cheeky Piggies", "What_"): "What?",
}


def natural(text):
    """Sorts arrow-2 before arrow-10, the way AFFiNE lists them."""
    return [int(part) if part.isdigit() else part.lower() for part in re.split(r"(\d+)", text)]


def sticker_id(name):
    slug = re.sub(r"[^a-z0-9]+", "-", name.lower()).strip("-")
    if not slug:
        raise SystemExit(f"no id can be made from {name!r}")
    return slug


def main():
    if len(sys.argv) != 2:
        raise SystemExit(__doc__)
    source = Path(sys.argv[1]) / "packages" / "frontend" / "templates" / "stickers"
    if not source.is_dir():
        raise SystemExit(f"not an AFFiNE checkout: {source} is missing")

    if TARGET.exists():
        shutil.rmtree(TARGET)
    TARGET.mkdir(parents=True)

    packs = []
    for folder, (pack_id, pack_name, scale, tintable, cover) in PACKS.items():
        files = sorted((source / folder / "Content").glob("*.svg"), key=lambda path: natural(path.stem))
        (TARGET / pack_id).mkdir()
        stickers = []
        seen = set()
        for path in files:
            if (folder, path.stem) in LEFT_OUT:
                continue
            name = RENAMED.get((folder, path.stem), path.stem)
            if pack_id == "arrows":
                name = "Arrow " + path.stem.split("-")[1]
            ident = sticker_id(name)
            if ident in seen:
                raise SystemExit(f"two stickers in {folder} would share the id {ident}")
            seen.add(ident)
            shutil.copyfile(path, TARGET / pack_id / f"{ident}.svg")
            stickers.append({"id": ident, "name": name})
        if cover not in seen:
            raise SystemExit(f"{folder} has no sticker with the id {cover} to be its cover")
        packs.append(
            {
                "id": pack_id,
                "name": pack_name,
                "scale": round(scale, 4),
                "tintable": tintable,
                "cover": cover,
                "stickers": stickers,
            }
        )
        print(f"{pack_name}: {len(stickers)} stickers")

    index = json.dumps({"packs": packs}, indent=1, ensure_ascii=False) + "\n"
    (TARGET / "index.json").write_text(index, encoding="utf-8")


if __name__ == "__main__":
    main()
