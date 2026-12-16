#!/usr/bin/env python3
"""
Builds app/src/main/assets/keyboard/emoji_names.txt, what the pixel keyboard's emoji search reads.

Names and keywords come from Unicode CLDR's English emoji annotations (Unicode License v3).
Only emoji the keyboard's own emoji page shows are kept (read from KeyboardExtras.kt), so every
search result can be drawn. Download first:

    curl -o en.xml https://raw.githubusercontent.com/unicode-org/cldr/main/common/annotations/en.xml
    python3 scripts/build-keyboard-emoji.py en.xml

Output lines: "emoji<TAB>name<TAB>keyword keyword ...", in the emoji page's order.
"""
import os, re, sys, html

HERE = os.path.dirname(os.path.abspath(__file__))
SRC = os.path.join(HERE, "..", "app", "src", "main", "java", "com", "hootywhooo86", "bitlauncher", "KeyboardExtras.kt")
OUT = os.path.join(HERE, "..", "app", "src", "main", "assets", "keyboard", "emoji_names.txt")

def page_emoji():
    src = open(SRC, encoding="utf-8").read()
    out = []
    for block in re.findall(r'split\("""(.*?)"""\)', src, re.S):
        for e in block.split():
            if e not in out:
                out.append(e)
    return out

def main(path):
    xml = open(path, encoding="utf-8").read()
    names, keys = {}, {}
    for cp, typ, body in re.findall(r'<annotation cp="([^"]+)"( type="tts")?>([^<]*)</annotation>', xml):
        cp, body = html.unescape(cp), html.unescape(body)
        if typ:
            names[cp] = body.strip()
        else:
            keys[cp] = [k.strip() for k in body.split("|") if k.strip()]
    lines = []
    for e in page_emoji():
        bare = e.replace("️", "")
        if bare not in names:
            continue
        words = []
        for k in keys.get(bare, []):
            for w in re.split(r"[\s:]+", k.lower()):
                w = w.strip(".,()“”\"")
                if w and w not in words:
                    words.append(w)
        lines.append(f"{e}\t{names[bare].lower()}\t{' '.join(words)}")
    with open(OUT, "w", encoding="utf-8") as f:
        f.write("# Emoji names and keywords from Unicode CLDR. Copyright 1991-2026 Unicode, Inc.\n")
        f.write("# Unicode License v3 (SPDX: Unicode-3.0), https://www.unicode.org/license.txt\n")
        f.write("\n".join(lines) + "\n")
    print(len(lines), "emoji")

if __name__ == "__main__":
    main(sys.argv[1])
