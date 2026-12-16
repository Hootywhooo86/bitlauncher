#!/usr/bin/env python3
"""
Builds app/src/main/assets/keyboard/es_words.txt, the pixel keyboard's Spanish word list.

Words and counts: FrequencyWords by Hermit Dave (https://github.com/hermitdave/FrequencyWords),
2018 Spanish 50k list, counted from OpenSubtitles. That content is CC BY-SA 4.0, so this list is
too: the notice is written at the top of the output.

Scores sit on the same scale as en_words.txt (about 3 for rare to 20 for the commonest), so the
keyboard can weigh the two languages against each other. English words that leak into Spanish
subtitles ("the", "okay") are dropped when they're clearly commoner in English, so typing them
switches the keyboard back to English. Spellings missing an accent that are just subtitle slips
("tambien" beside "también") are dropped too, so the keyboard puts the accent in.

    curl -o es_50k.txt https://raw.githubusercontent.com/hermitdave/FrequencyWords/master/content/2018/es/es_50k.txt
    python3 scripts/build-keyboard-spanish.py es_50k.txt

Output lines: "word score", best first.
"""
import math, os, re, sys

HERE = os.path.dirname(os.path.abspath(__file__))
ASSETS = os.path.join(HERE, "..", "app", "src", "main", "assets", "keyboard")
LETTERS = re.compile(r"[a-záéíóúüñ]+")
SINGLE = {"a", "y", "o", "e", "u"}

def main(path):
    en = {}
    for line in open(os.path.join(ASSETS, "en_words.txt"), encoding="utf-8"):
        if line.startswith("#") or " " not in line:
            continue
        w, s = line.split(" ", 1)
        en[w.lower()] = max(en.get(w.lower(), 0.0), float(s))
    counts = []
    for line in open(path, encoding="utf-8"):
        parts = line.split()
        if len(parts) != 2:
            continue
        w, c = parts[0].lower(), int(parts[1])
        if not LETTERS.fullmatch(w) or (len(w) == 1 and w not in SINGLE):
            continue
        counts.append((w, c))
    top = math.log2(counts[0][1])
    low = math.log2(max(1, counts[-1][1]))
    out = {}
    for w, c in counts:
        s = 3.0 + (math.log2(c) - low) / (top - low) * 17.0
        # An English word in a Spanish film's subtitles: leave it to the English list.
        if w in en and en[w] >= s + 2.0 and not re.search(r"[áéíóúüñ]", w):
            continue
        out[w] = max(out.get(w, 0.0), s)
    # Subtitles are full of missing accents ("tambien", "aqui"). A plain spelling far rarer than its
    # accented one is that slip, not a word; real pairs ("esta" and "está") are close in count.
    import unicodedata
    def fold(w):
        return "".join(c for c in unicodedata.normalize("NFD", w) if unicodedata.category(c) != "Mn")
    best = {}
    for w, sc in out.items():
        if fold(w) != w:
            best[fold(w)] = max(best.get(fold(w), 0.0), sc)
    for w in [w for w in out if fold(w) == w and w in best and best[w] >= out[w] + 3.0]:
        del out[w]
    with open(os.path.join(ASSETS, "es_words.txt"), "w", encoding="utf-8") as f:
        f.write("# Spanish words from FrequencyWords by Hermit Dave (github.com/hermitdave/FrequencyWords),\n")
        f.write("# counted from OpenSubtitles. Licensed CC BY-SA 4.0 (creativecommons.org/licenses/by-sa/4.0);\n")
        f.write("# this list is a changed copy under the same licence. Scores rescaled for bitlauncher's keyboard.\n")
        for w, s in sorted(out.items(), key=lambda kv: (-kv[1], kv[0])):
            f.write(f"{w} {s:.1f}\n")
    print(len(out), "words")

if __name__ == "__main__":
    main(sys.argv[1])
