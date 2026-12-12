#!/usr/bin/env python3
"""
Writes the iPhone and iPad app's strings from the Android app's.

Android keeps every string in `android/app/src/main/res/values/strings.xml`,
ready to translate. The iOS app shows the same words, so this reads that file
and writes `ios/Bansho/UI/Strings.swift`: one constant (or, for a string with
blanks to fill, one function) per string, named as on Android in lower camel
case, each looked up by its Android name so a translation can be added under
the same key. Plurals become functions of the count.

    python3 tools/make_ios_strings.py
"""

import re
import xml.etree.ElementTree as ET
from pathlib import Path

REPO = Path(__file__).resolve().parent.parent
SOURCE = REPO / "android" / "app" / "src" / "main" / "res" / "values" / "strings.xml"
TARGET = REPO / "ios" / "Bansho" / "UI" / "Strings.swift"

FORMAT = re.compile(r"%(?:(\d+)\$)?([sd])")


def camel(name: str) -> str:
    head, *rest = name.split("_")
    return head + "".join(part[:1].upper() + part[1:] for part in rest)


def unescape(text: str) -> str:
    text = text.strip()
    if len(text) >= 2 and text[0] == '"' and text[-1] == '"':
        text = text[1:-1]
    return text.replace("\\'", "'").replace('\\"', '"').replace("\\n", "\n").replace("\\@", "@")


def swift_literal(text: str) -> str:
    return '"' + text.replace("\\", "\\\\").replace('"', '\\"').replace("\n", "\\n") + '"'


def to_swift_format(text: str):
    """The text with Android's %s and %d made Swift's, and the kinds of its blanks in order."""
    kinds = {}
    position = 0

    def swap(match):
        nonlocal position
        index = int(match.group(1)) if match.group(1) else position + 1
        position = index
        kinds[index] = match.group(2)
        spec = "@" if match.group(2) == "s" else "ld"
        return f"%{match.group(1)}${spec}" if match.group(1) else f"%{spec}"

    swapped = FORMAT.sub(swap, text)
    return swapped, [kinds[i] for i in sorted(kinds)]


def text_of(element) -> str:
    return unescape("".join(element.itertext()))


def main():
    root = ET.parse(SOURCE).getroot()
    lines = [
        "// Written by tools/make_ios_strings.py from the Android app's strings.xml. Do not edit by hand:",
        "// change the Android string and run the script again.",
        "",
        "import Foundation",
        "",
        "/// Every string the app shows, the same words as on Android, looked up by Android's names.",
        "enum S {",
    ]
    for element in root:
        name = element.get("name")
        if element.get("translatable") == "false" and element.tag == "string":
            pass
        ident = camel(name)
        if element.tag == "string":
            text, kinds = to_swift_format(text_of(element))
            text = text.replace("%%", "%") if not kinds else text
            if not kinds:
                lines.append(f"    static var {ident}: String {{ String(localized: {swift_literal(name)}, defaultValue: {swift_literal(text)}) }}")
            else:
                params = ", ".join(f"_ a{i}: {'String' if k == 's' else 'Int'}" for i, k in enumerate(kinds, 1))
                args = ", ".join(f"a{i}" for i in range(1, len(kinds) + 1))
                lines.append(
                    f"    static func {ident}({params}) -> String {{ String(format: String(localized: {swift_literal(name)}, defaultValue: {swift_literal(text)}), {args}) }}"
                )
        elif element.tag == "plurals":
            items = {item.get("quantity"): to_swift_format(text_of(item)) for item in element}
            one = items.get("one", items["other"])
            other = items["other"]
            extra = [k for k in other[1][1:]]
            params = "_ count: Int" + "".join(f", _ a{i}: {'String' if k == 's' else 'Int'}" for i, k in enumerate(extra, 2))
            args = "count" + "".join(f", a{i}" for i in range(2, len(extra) + 2))
            lines.append(f"    static func {ident}({params}) -> String {{")
            lines.append(
                f"        count == 1 ? String(format: String(localized: {swift_literal(name + '.one')}, defaultValue: {swift_literal(one[0])}), {args})"
            )
            lines.append(
                f"            : String(format: String(localized: {swift_literal(name + '.other')}, defaultValue: {swift_literal(other[0])}), {args})"
            )
            lines.append("    }")
    lines.append("}")
    TARGET.parent.mkdir(parents=True, exist_ok=True)
    TARGET.write_text("\n".join(lines) + "\n")
    print(f"wrote {TARGET.relative_to(REPO)}")


if __name__ == "__main__":
    main()
