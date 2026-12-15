#!/usr/bin/env python3
"""
Builds app/src/main/assets/keyboard/en_next.txt, the pixel keyboard's next-word predictions.

For each common word, the words that most often come straight after it, counted across
public-domain Project Gutenberg books, plus a hand list of everyday modern pairs those books
never use ("see you", "on my way"). Only pair counts are kept, no text. Every predicted word is
in en_words.txt, spelled as it is there (so "i" predicts as "I").

    python3 scripts/build-keyboard-next.py <folder-of-gutenberg-txt>

Run build-keyboard-words.py first. Output lines: "word next1 next2 ...", best first.
"""
import collections, glob, os, re, sys

HERE = os.path.dirname(os.path.abspath(__file__))
WORDS = os.path.join(HERE, "..", "app", "src", "main", "assets", "keyboard", "en_words.txt")
OUT = os.path.join(HERE, "..", "app", "src", "main", "assets", "keyboard", "en_next.txt")

FOLLOWERS = 5
# Old words the books love and nobody texts.
ARCHAIC = set("thee thou thy thine hath doth shalt wilt ye art nay twas tis whilst unto upon sir madam".split())
# Everyday pairs, as "word: next next next". These go ahead of the book counts.
MODERN = """
i: am have was will don't think can just love know
i'm: going not so on at just sure in
i'll: be see let call text
you: are have can know want guys
see: you
thank: you
thanks: for so
love: you it this
on: my the
my: way phone mom dad
how: are about is was
are: you we
what: are is time do
good: morning night luck
happy: birthday new
talk: to soon
to: the be go do
let: me us
let's: go do
call: me you
going: to
want: to
have: a to fun you
can: you i we
do: you
did: you
are: you
will: be
be: there home back
at: the home work
get: home there
in: the a
of: the
it's: a not
that's: what so
so: much good
too: much
no: problem worries
oh: my
for: the you sure
""".strip().splitlines()


def main(gut):
    forms = {}
    for line in open(WORDS, encoding="utf-8"):
        if not line.strip() or line.startswith("#"):
            continue
        w = line.split(" ", 1)[0]
        forms.setdefault(w.lower().replace("'", ""), w)

    def known(w):
        return forms.get(w.lower().replace("'", ""))

    pairs = collections.defaultdict(collections.Counter)
    seen = collections.Counter()
    for p in glob.glob(os.path.join(gut, "*.txt")):
        text = open(p, encoding="utf-8", errors="ignore").read().replace("’", "'")
        a = text.find("*** START OF")
        b = text.find("*** END OF")
        if a >= 0 and b > a:
            text = text[text.find("\n", a):b]
        # Pairs never cross punctuation: "dog. The" is not a pair.
        for chunk in re.split(r"[.!?;:,\"()\[\]—–-]+|\n\s*\n", text):
            ws = [w.lower() for w in re.findall(r"[A-Za-z]+(?:'[A-Za-z]+)?", chunk)]
            for x, y in zip(ws, ws[1:]):
                pairs[x][y] += 1
            for w in ws:
                seen[w] += 1

    out = {}
    for x, followers in pairs.items():
        if seen[x] < 40 or not known(x) or x in ARCHAIC:
            continue
        best = [known(y) for y, c in followers.most_common(40) if c >= 3 and known(y) and y not in ARCHAIC]
        best = list(dict.fromkeys(best))[:FOLLOWERS]
        if best:
            out[known(x)] = best
    for line in MODERN:
        x, ys = line.split(":")
        x = known(x.strip())
        ys = [known(y) for y in ys.split() if known(y)]
        if x:
            out[x] = list(dict.fromkeys(ys + out.get(x, [])))[:FOLLOWERS + 3]

    with open(OUT, "w", encoding="utf-8") as f:
        f.write("# Next-word pairs counted from public-domain Project Gutenberg books, plus a hand list.\n")
        for x in sorted(out, key=lambda w: -seen[w.lower()]):
            f.write(x + " " + " ".join(out[x]) + "\n")
    print(len(out), "words,", os.path.getsize(OUT) // 1024, "KB")


if __name__ == "__main__":
    main(sys.argv[1])
