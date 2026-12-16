#!/usr/bin/env python3
"""
Builds app/src/main/assets/keyboard/en_words.txt, the pixel keyboard's word list.

Words: SCOWL (http://wordlist.aspell.net, Copyright 2000-2018 Kevin Atkinson, permissive
licence: see the notice written at the top of the output), Canadian and English spellings first, American ones a little lower,
common levels only (up to 50).

Order: how often each word appears across public-domain Project Gutenberg books, plus a small
hand list of everyday modern words those books never use. Only counts are kept, no text.

    python3 scripts/build-keyboard-words.py <scowl-dir> <folder-of-gutenberg-txt>

scowl-dir is an unpacked scowl-2020.12.07 release. Output lines: "word score", best first.
"""
import collections, glob, math, os, re, sys

LEVELS = [10, 20, 35, 40, 50]
TIER = {10: 9.0, 20: 7.0, 35: 5.0, 40: 4.0, 50: 3.0, 10.5: 7.5, 20.5: 5.5, 35.5: 3.5, 40.5: 2.5, 50.5: 1.5}
MODERN = """ok okay yeah yep nope hey hi hello thanks thx lol haha omg btw email emails text texted texting
phone online website internet app apps wifi google video videos photo photos selfie gonna wanna gotta
kinda sorta tonight tomorrow weekend awesome cool hockey game games playoffs oilers app's
widget widgets repo gif gifs autocorrect iPhone Bluetooth vs km kg lbs dialer offline resize fallback lookup lookups""".split()
# Names with their own capitals, which SCOWL doesn't have: "nyc" -> "NYC", "ipad" -> "iPad".
BRANDS = """NYC USA UK EU NASA FBI CIA CEO CFO HR PC TV DVD GPS USB HDMI PDF FAQ ASAP ATM
DIY FYI NBA NFL NHL MLB UFC BBC CNN ESPN HBO PM SMS URL HTML API iOS iPad iPod iMac
macOS iCloud AirPods YouTube TikTok Instagram Facebook WhatsApp LinkedIn PayPal eBay Netflix Spotify Snapchat Xbox PlayStation McDonald's Samsung Uber Lyft
Venmo Reddit ChatGPT Gmail""".split()
# Everyday "'s" contractions SCOWL files with possessives. Scored so "its" still beats "it's"
# (both stay words), while "lets" and "hes" become "let's" and "he's".
SHORT = {"it's": 16.0, "that's": 15.5, "what's": 15.0, "there's": 14.5, "let's": 14.5, "he's": 14.0,
         "she's": 13.5, "here's": 13.0, "who's": 12.5, "where's": 12.5, "how's": 12.0, "when's": 11.0, "why's": 10.0}

def read(path, enc="iso-8859-1"):
    with open(path, encoding=enc) as f:
        return [w.strip() for w in f if w.strip()]

def main(scowl, gut):
    final = os.path.join(scowl, "final")
    tier = {}
    contractions = set()
    for lvl in LEVELS:
        for kind in ("words", "upper", "contractions"):
            for region in ("english", "canadian", "american"):
                p = os.path.join(final, f"{region}-{kind}.{lvl}")
                if not os.path.exists(p):
                    continue
                for w in read(p):
                    if kind == "contractions":
                        contractions.add(w)
                    # American-only spellings are kept (so they're never "corrected") but rank a little lower.
                    tier.setdefault(w, lvl if region != "american" else lvl + 0.5)
    words = {w: l for w, l in tier.items()
             if re.fullmatch(r"[A-Za-z']+", w) and not (w.endswith("'s") and w not in contractions)
             and not (len(w) == 1 and w not in ("a", "I"))}

    counts = collections.Counter()
    for p in glob.glob(os.path.join(gut, "*.txt")):
        text = open(p, encoding="utf-8", errors="ignore").read()
        a = text.find("*** START OF")
        b = text.find("*** END OF")
        if a >= 0 and b > a:
            text = text[text.find("\n", a):b]
        for w in re.findall(r"[A-Za-z]+(?:'[A-Za-z]+)?", text.replace("’", "'")):
            counts[w.lower()] += 1

    out = {}
    for w, lvl in words.items():
        c = counts.get(w.lower(), 0)
        out[w] = TIER[lvl] + 0.6 * math.log2(c + 1)
    for w in MODERN:
        out[w] = max(out.get(w, 0), 14.0)
    out["I"] = max(out.get("I", 0), 21.0)
    for w in BRANDS:
        out[w] = max(out.get(w, 0), 11.0)
    for w, v in SHORT.items():
        out[w] = max(out.get(w, 0), v)

    dest = os.path.join(os.path.dirname(__file__), "..", "app", "src", "main", "assets", "keyboard", "en_words.txt")
    os.makedirs(os.path.dirname(dest), exist_ok=True)
    with open(dest, "w", encoding="utf-8") as f:
        f.write("# Words from SCOWL, Copyright 2000-2018 by Kevin Atkinson. Permission to use, copy, modify,\n")
        f.write("# distribute and sell these word lists for any purpose is granted without fee, provided this\n")
        f.write("# notice appears in all copies. Order from word counts in public-domain Project Gutenberg books.\n")
        for w, s in sorted(out.items(), key=lambda kv: (-kv[1], kv[0])):
            f.write(f"{w} {s:.1f}\n")
    print(len(out), "words ->", os.path.normpath(dest))

if __name__ == "__main__":
    main(sys.argv[1], sys.argv[2])
