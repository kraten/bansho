#!/usr/bin/env python3
"""
Writes the Bansho launcher icon as three vector drawables:

    ic_launcher_background.xml   cobalt, lit from the upper left, with the
                                 dotted paper of the library fading across it
    ic_launcher_foreground.xml   the mark: a page of notes, tilted as a page on
                                 a desk is, a line of it highlighted, and the
                                 pencil from the tray finishing the last line
    ic_launcher_monochrome.xml   the same in outline, for themed icons
    splash_mark.xml              the icon as a rounded tile, for the splash screen
    splash_mark_animated.xml     the same tile with the pencil writing its line,
                                 for the splash screen of Android 12 and later

No letters: the mark is an object, by the owner's wish. Everything is in the
108 unit adaptive icon canvas; the safe zone is the circle of radius 33 round
(54, 54), and launchers show at most the middle 72. Run again after a change:

    python3 tools/make_icon.py
"""

import math
import os

RES = os.path.join(os.path.dirname(os.path.abspath(__file__)), "..", "android", "app", "src", "main", "res", "drawable")


def f(v):
    return ("%.2f" % v).rstrip("0").rstrip(".")


def circle(cx, cy, r):
    return "M%s,%s a%s,%s 0 1,0 %s,0 a%s,%s 0 1,0 %s,0 Z " % (f(cx - r), f(cy), f(r), f(r), f(2 * r), f(r), f(r), f(-2 * r))


def round_rect(left, top, right, bottom, r):
    return (
        f"M{f(left + r)},{f(top)} H{f(right - r)} A{f(r)},{f(r)} 0 0 1 {f(right)},{f(top + r)} "
        f"V{f(bottom - r)} A{f(r)},{f(r)} 0 0 1 {f(right - r)},{f(bottom)} H{f(left + r)} "
        f"A{f(r)},{f(r)} 0 0 1 {f(left)},{f(bottom - r)} V{f(top + r)} A{f(r)},{f(r)} 0 0 1 {f(left + r)},{f(top)} Z"
    )


def wave(x0, x1, y, rise, pitch, seed):
    """A line of handwriting as path data."""
    return polyline(wave_points(x0, x1, y, rise, pitch, seed))


def polyline(points):
    path = f"M{f(points[0][0])},{f(points[0][1])}"
    for px, py in points[1:]:
        path += f" L{f(px)},{f(py)}"
    return path


def wave_points(x0, x1, y, rise, pitch, seed):
    """
    A line of handwriting: a wave whose swing and pitch wander a little, as a
    hand's do, drawn as a fine polyline so it is smooth at every size.
    """
    state = seed
    def next_random():
        nonlocal state
        state = (state * 1103515245 + 12345) % 2147483648
        return state / 2147483648
    # Each half wave gets its own swing and length; within one the line is a smooth arc.
    halves = []
    x = x0
    while x < x1 - 0.5:
        length = pitch / 2 * (0.85 + 0.3 * next_random())
        halves.append((x, min(x + length, x1), rise * (0.7 + 0.45 * next_random())))
        x += length
    points = []
    for index, (start, end, swing) in enumerate(halves):
        sign = 1 if index % 2 == 0 else -1
        steps = 8
        for k in range(steps + 1):
            if k == 0 and index > 0:
                continue
            t = k / steps
            points.append((start + (end - start) * t, y - sign * swing * math.sin(math.pi * t)))
    return points


# ---- the page, in its own frame before it is tilted
PAGE_LEFT, PAGE_TOP, PAGE_RIGHT, PAGE_BOTTOM = 29.0, 27.0, 69.0, 79.0
PAGE_TILT = -8.0
PAGE_PIVOT = (49.0, 53.0)
PAGE = round_rect(PAGE_LEFT, PAGE_TOP, PAGE_RIGHT, PAGE_BOTTOM, 4.2)

RULE_ROWS = (40.0, 49.0, 58.0, 67.0, 76.0)
RULES = " ".join(f"M{f(PAGE_LEFT + 4)},{f(y)} H{f(PAGE_RIGHT - 4)}" for y in RULE_ROWS)

# Three lines of writing, shorter as they go, the last one being written.
# Each line of writing sits on a rule, as writing does.
# The last line is the one being written: on the splash screen it is drawn in as the pencil moves along it.
WRITTEN_POINTS = wave_points(34.0, 50.0, 55.6, 1.35, 6.4, 31)
WRITTEN = polyline(WRITTEN_POINTS)
LINES = [
    wave(34.0, 62.0, 37.6, 1.35, 6.4, 7),
    wave(34.0, 57.5, 46.6, 1.35, 6.4, 19),
    WRITTEN,
]
# The highlighter goes over the middle line, its ends slanted as a chisel tip leaves them.
SWIPE = "M33.2,43.1 L60.4,42.1 L61.8,50.1 L34.6,51.1 Z"

# A second sheet under the first, turned the other way: the page is one of a notebook's.
UNDER_TILT = 4.0
UNDER_PIVOT = (51.0, 54.0)

# Where the last line ends, on the page, is where the pencil's point is.
END_X, END_Y = 50.0, 55.6


def tilted(x, y):
    a = math.radians(PAGE_TILT)
    dx, dy = x - PAGE_PIVOT[0], y - PAGE_PIVOT[1]
    return (PAGE_PIVOT[0] + dx * math.cos(a) - dy * math.sin(a), PAGE_PIVOT[1] + dx * math.sin(a) + dy * math.cos(a))


TIP = tilted(END_X, END_Y)

# ---- the pencil, in its own frame: point at the origin, barrel down the y axis
PENCIL_TURN = -58.0  # the barrel runs down and to the right
LEAD = "M0,0 L-1.35,3.6 L1.35,3.6 Z"
CONE = "M-1.35,3.6 L-4.6,12 L4.6,12 L1.35,3.6 Z"
CONE_SHADE = "M-0.2,3.6 L-1.5,12 L-4.6,12 L-1.35,3.6 Z"
BARREL_LENGTH = 34.0
# Turned as it is, the pencil's right side faces the light at the upper left: that facet is the lightest.
FACETS = [(-4.6, -1.55, "#FF18224E"), (-1.55, 1.55, "#FF26336A"), (1.55, 4.6, "#FF3D4C82")]
END = round_rect(-4.6, 12 + BARREL_LENGTH - 3.0, 4.6, 12 + BARREL_LENGTH + 2.2, 1.6)
OUTLINE = (
    f"M0,0 L-4.6,12 V{f(12 + BARREL_LENGTH + 0.6)} A1.6,1.6 0 0 0 -3,{f(12 + BARREL_LENGTH + 2.2)} "
    f"H3 A1.6,1.6 0 0 0 4.6,{f(12 + BARREL_LENGTH + 0.6)} V12 Z"
)

DOTS = ""
y = 3.0
while y < 108:
    x = 3.0
    while x < 108:
        DOTS += circle(x, y, 0.62)
        x += 6.0
    y += 6.0

HEADER = '''<?xml version="1.0" encoding="utf-8"?>
<!--
%s
    Written by tools/make_icon.py: change that, not this.
-->
<vector xmlns:android="http://schemas.android.com/apk/res/android"
    xmlns:aapt="http://schemas.android.com/aapt"
    xmlns:tools="http://schemas.android.com/tools"
    android:width="108dp"
    android:height="108dp"
    android:viewportWidth="108"
    android:viewportHeight="108">
'''


def gradient(attr, x0, y0, x1, y1, stops):
    items = "\n".join(f'                <item android:offset="{o}" android:color="{c}" />' for o, c in stops)
    return f'''        <aapt:attr name="{attr}">
            <gradient
                android:type="linear"
                android:startX="{f(x0)}"
                android:startY="{f(y0)}"
                android:endX="{f(x1)}"
                android:endY="{f(y1)}">
{items}
            </gradient>
        </aapt:attr>'''


background = HEADER % (
    "    The ground of the Bansho icon: one cobalt, lighter where the light comes\n"
    "    from at the upper left, with the dotted paper of the library fading across it."
) + f'''    <path android:pathData="M0,0 H108 V108 H0 Z">
{gradient("android:fillColor", 20, 14, 90, 100, [("0", "#FF4F8DF6"), ("0.5", "#FF2C62E3"), ("1", "#FF1A3EB3")])}
    </path>
    <!-- Long, but a launcher draws its icon once and keeps the picture. -->
    <path android:pathData="{DOTS.strip()}" tools:ignore="VectorPath">
{gradient("android:fillColor", 18, 14, 66, 74, [("0", "#52FFFFFF"), ("1", "#00FFFFFF")])}
    </path>
</vector>
'''


def pencil(shadow):
    """The pencil, or its shadow: the same shape, cast down and to the right."""
    if shadow:
        return f'''    <group android:translateX="{f(TIP[0] + 1.6)}" android:translateY="{f(TIP[1] + 2.8)}" android:rotation="{f(PENCIL_TURN)}">
        <path android:pathData="{OUTLINE}" android:fillColor="#400A1A55" />
    </group>
'''
    facets = "\n".join(
        f'        <path android:pathData="M{f(a)},12 H{f(b)} V{f(12 + BARREL_LENGTH)} H{f(a)} Z" android:fillColor="{c}" />'
        for a, b, c in FACETS
    )
    return f'''    <group android:translateX="{f(TIP[0])}" android:translateY="{f(TIP[1])}" android:rotation="{f(PENCIL_TURN)}">
{facets}
        <!-- A line of light down the lit facet. -->
        <path android:pathData="M3.9,13.5 V{f(12 + BARREL_LENGTH - 4)}" android:strokeColor="#66FFFFFF" android:strokeWidth="0.7" android:strokeLineCap="round" />
        <path android:pathData="{END}" android:fillColor="#FFDDE3F2" />
        <path android:pathData="{CONE}" android:fillColor="#FFF4DCB8" />
        <path android:pathData="{CONE_SHADE}" android:fillColor="#FFE3C291" />
        <path android:pathData="{LEAD}" android:fillColor="#FF1E2B66" />
    </group>
'''


foreground = HEADER % (
    "    The Bansho mark: a page of notes, tilted as a page on a desk is, one line\n"
    "    of it highlighted, and the pencil from the tray finishing the last line.\n"
    "    The page stays inside the 66 dp safe zone; the end of the pencil runs out\n"
    "    of the frame on purpose, as a pencil held in a hand does."
) + f'''    <!-- The page's shadow, tight and cast down: darker at its foot, gone at its head. -->
    <group android:rotation="{f(PAGE_TILT)}" android:pivotX="{f(PAGE_PIVOT[0])}" android:pivotY="{f(PAGE_PIVOT[1])}" android:translateX="1" android:translateY="2.4">
        <path android:pathData="{PAGE}">
{gradient("android:fillColor", 49, PAGE_TOP, 49, PAGE_BOTTOM, [("0", "#000A1A55"), ("1", "#590A1A55")])}
        </path>
    </group>
    <!-- The sheet beneath, a step darker, turned the other way. -->
    <group android:rotation="{f(UNDER_TILT)}" android:pivotX="{f(UNDER_PIVOT[0])}" android:pivotY="{f(UNDER_PIVOT[1])}" android:translateX="2.6" android:translateY="0.8">
        <path android:pathData="{PAGE}">
{gradient("android:fillColor", 49, PAGE_TOP, 49, PAGE_BOTTOM, [("0", "#FFD9E5FF"), ("1", "#FFBFD2FA")])}
        </path>
    </group>
    <group android:rotation="{f(PAGE_TILT)}" android:pivotX="{f(PAGE_PIVOT[0])}" android:pivotY="{f(PAGE_PIVOT[1])}">
        <!-- The page, white at the head and a breath of blue at the foot. -->
        <path android:pathData="{PAGE}">
{gradient("android:fillColor", 49, PAGE_TOP, 49, PAGE_BOTTOM, [("0", "#FFFFFFFF"), ("1", "#FFE7EEFF")])}
        </path>
        <path android:pathData="{RULES}" android:strokeColor="#FFD9E4FB" android:strokeWidth="0.8" android:strokeLineCap="round" />
        <path android:pathData="{SWIPE}" android:fillColor="#FFFFD34D" />
        <path
            android:pathData="{" ".join(LINES[:2])}"
            android:strokeColor="#FF1E2B66"
            android:strokeLineCap="round"
            android:strokeLineJoin="round"
            android:strokeWidth="1.7" />
        <path
            android:name="written"
            android:pathData="{WRITTEN}"
            android:strokeColor="#FF1E2B66"
            android:strokeLineCap="round"
            android:strokeLineJoin="round"
            android:strokeWidth="1.7" />
    </group>
    <!-- The pencil and its shadow move together: on the splash screen, along the line they write. -->
    <group android:name="pen">
{pencil(shadow=True)}{pencil(shadow=False)}    </group>
</vector>
'''

monochrome = HEADER % (
    "    Themed-icon version of the mark, painted by the system in one colour: the\n"
    "    page in outline with its lines of writing, and the pencil."
) + f'''    <group android:rotation="{f(PAGE_TILT)}" android:pivotX="{f(PAGE_PIVOT[0])}" android:pivotY="{f(PAGE_PIVOT[1])}">
        <path android:pathData="{PAGE}" android:strokeColor="#FF000000" android:strokeWidth="2.8" android:strokeLineJoin="round" />
        <path
            android:pathData="{" ".join(LINES)}"
            android:strokeColor="#FF000000"
            android:strokeLineCap="round"
            android:strokeLineJoin="round"
            android:strokeWidth="2.3" />
    </group>
    <group android:translateX="{f(TIP[0])}" android:translateY="{f(TIP[1])}" android:rotation="{f(PENCIL_TURN)}">
        <path android:pathData="{OUTLINE}" android:fillColor="#FF000000" />
    </group>
</vector>
'''

def body(document):
    """What a vector drawable written above draws, without its own header."""
    start = document.index(">", document.index("<vector")) + 1
    return document[start:document.rindex("</vector>")]


def squircle(cx, cy, half, exponent=5.0, steps=96):
    """The rounded square launchers cut icons with: a superellipse."""
    points = []
    for i in range(steps):
        t = 2 * math.pi * i / steps
        c, s_ = math.cos(t), math.sin(t)
        x = cx + half * math.copysign(abs(c) ** (2 / exponent), c)
        y = cy + half * math.copysign(abs(s_) ** (2 / exponent), s_)
        points.append((x, y))
    return "M" + " L".join(f"{f(x)},{f(y)}" for x, y in points) + " Z"


# The splash screen shows the icon as a tile, centred in a 288 unit canvas of which the system keeps the
# middle circle of 192. A tile of 152 keeps even its corners inside that circle.
SPLASH = 288.0
TILE = 152.0
TILE_SCALE = TILE / 72.0
TILE_OFFSET = (SPLASH - TILE) / 2 - 18.0 * TILE_SCALE

splash = HEADER.replace('android:width="108dp"', 'android:width="288dp"').replace(
    'android:height="108dp"', 'android:height="288dp"').replace(
    'android:viewportWidth="108"', 'android:viewportWidth="288"').replace(
    'android:viewportHeight="108"', 'android:viewportHeight="288"') % (
    "    The splash screen: the icon as the launcher shows it, a rounded tile, in\n"
    "    the middle of a 288 dp canvas whose middle 192 dp circle the system keeps.\n"
    "    It is larger than vectors usually are because the splash screen asks for\n"
    "    that size, and it is drawn once."
) + f'''    <group>
        <!-- Long, but a splash screen is drawn once. -->
        <clip-path android:pathData="{squircle(SPLASH / 2, SPLASH / 2, TILE / 2)}" tools:ignore="VectorPath" />
        <group
            android:scaleX="{f(TILE_SCALE)}"
            android:scaleY="{f(TILE_SCALE)}"
            android:translateX="{f(TILE_OFFSET)}"
            android:translateY="{f(TILE_OFFSET)}">
{body(background)}{body(foreground)}        </group>
    </group>
</vector>
'''

splash = splash.replace(
    'android:viewportHeight="288">', 'android:viewportHeight="288"\n    tools:ignore="VectorRaster">', 1
)

# ---- the animated splash: the last line draws in from its start as the pencil's point follows it
WRITE_DELAY = 120  # ms before the pencil starts, so the tile is seen still for a moment first
WRITE_MILLIS = 760


def offset(point):
    """Where the pencil's point is, at a point of the written line, from where it ends."""
    x, y = tilted(*point)
    return (x - TIP[0], y - TIP[1])


MOTION = polyline([offset(p) for p in WRITTEN_POINTS])
START = offset(WRITTEN_POINTS[0])

frame_one = splash.replace(
    'android:name="written"', 'android:name="written"\n            android:trimPathEnd="0"', 1
).replace(
    '<group android:name="pen">',
    f'<group android:name="pen" android:translateX="{f(START[0])}" android:translateY="{f(START[1])}">',
    1,
)
inner = frame_one[frame_one.index("<vector"):]
animated = f'''<?xml version="1.0" encoding="utf-8"?>
<!--
    The splash screen of Android 12 and later: the icon's tile, with the pencil
    writing the last line. The line is drawn in from its start while the point
    of the pencil travels along it, both by length and in step. At rest it is
    exactly splash_mark.xml.
    Written by tools/make_icon.py: change that, not this.
-->
<animated-vector xmlns:android="http://schemas.android.com/apk/res/android"
    xmlns:aapt="http://schemas.android.com/aapt"
    xmlns:tools="http://schemas.android.com/tools">
    <aapt:attr name="android:drawable">
{inner.rstrip()}
    </aapt:attr>
    <target android:name="written">
        <aapt:attr name="android:animation">
            <objectAnimator
                android:duration="{WRITE_MILLIS}"
                android:interpolator="@android:interpolator/fast_out_slow_in"
                android:propertyName="trimPathEnd"
                android:startOffset="{WRITE_DELAY}"
                android:valueFrom="0"
                android:valueTo="1"
                android:valueType="floatType" />
        </aapt:attr>
    </target>
    <target android:name="pen">
        <aapt:attr name="android:animation">
            <objectAnimator
                android:duration="{WRITE_MILLIS}"
                android:interpolator="@android:interpolator/fast_out_slow_in"
                android:pathData="{MOTION}"
                android:propertyXName="translateX"
                android:propertyYName="translateY"
                android:startOffset="{WRITE_DELAY}" />
        </aapt:attr>
    </target>
</animated-vector>
'''
# The drawable inside carries its own copy of the namespace declarations the file already makes.
animated = animated.replace(
    '<vector xmlns:android="http://schemas.android.com/apk/res/android"\n    xmlns:aapt="http://schemas.android.com/aapt"\n    xmlns:tools="http://schemas.android.com/tools"\n',
    "<vector\n",
    1,
)

for name, text in [
    ("ic_launcher_background.xml", background),
    ("ic_launcher_foreground.xml", foreground),
    ("ic_launcher_monochrome.xml", monochrome),
    ("splash_mark.xml", splash),
    ("splash_mark_animated.xml", animated),
]:
    with open(os.path.join(RES, name), "w") as out:
        out.write(text)
print("written; pencil point at", tuple(round(v, 1) for v in TIP), "; it starts", tuple(round(v, 1) for v in START), "from there")
