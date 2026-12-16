#!/usr/bin/env python3
"""
Builds app/src/main/assets/keyboard/en_next.txt, the pixel keyboard's next-word predictions.

For each common word, the words that most often come straight after it, counted across
public-domain Project Gutenberg books, plus a hand list of everyday modern pairs those books
never use ("see you", "on my way"). Only pair counts are kept, no text. Every predicted word is
in en_words.txt, spelled as it is there (so "i" predicts as "I"). The word "." stands for the
start of a sentence.

    python3 scripts/build-keyboard-next.py <folder-of-gutenberg-txt>
    python3 scripts/build-keyboard-next.py --refresh    # hand list only, over the existing file

Run build-keyboard-words.py first. Output lines: "word total next:count next:count ...", best
first, where total is how often the word was seen, so count/total is how likely each next word is.
"""
import collections, glob, os, re, sys

HERE = os.path.dirname(os.path.abspath(__file__))
WORDS = os.path.join(HERE, "..", "app", "src", "main", "assets", "keyboard", "en_words.txt")
OUT = os.path.join(HERE, "..", "app", "src", "main", "assets", "keyboard", "en_next.txt")

FOLLOWERS = 24
# Old words the books love and nobody texts.
ARCHAIC = set("thee thou thy thine hath doth shalt wilt ye art nay twas tis whilst unto upon sir madam".split())
# Everyday pairs, as "word: next next next". These go ahead of the book counts.
MODERN = """
i: am have was will don't think can just love know want need got feel hope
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
turn: on off
for: the you sure
want: to you it
need: to a you
is: it a the not
it: is was works
just: want need got
please: help
should: be have
would: be you love
could: you be
that: is was
this: is
if: you i
when: you i
where: are is
why: is are
not: sure
gonna: be
got: it a to
fix: the it this
make: it the sure
know: what how if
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
    refresh = gut == "--refresh"
    for p in ([] if refresh else glob.glob(os.path.join(gut, "*.txt"))):
        text = open(p, encoding="utf-8", errors="ignore").read().replace("’", "'")
        a = text.find("*** START OF")
        b = text.find("*** END OF")
        if a >= 0 and b > a:
            text = text[text.find("\n", a):b]
        # Pairs never cross punctuation: "dog. The" is not a pair.
        for sentence in re.split(r"[.!?]+|\n\s*\n", text):
            first = True
            for chunk in re.split(r"[;:,\"()\[\]—–-]+", sentence):
                ws = [w.lower() for w in re.findall(r"[A-Za-z]+(?:'[A-Za-z]+)?", chunk)]
                if first and ws:
                    pairs["."][ws[0]] += 1
                    seen["."] += 1
                    first = False
                for x, y in zip(ws, ws[1:]):
                    pairs[x][y] += 1
                for w in ws:
                    seen[w] += 1

    out = {}
    if refresh:
        # Keep the book counts already built and lay the hand list over them again.
        for line in open(OUT, encoding="utf-8"):
            if line.startswith("#") or not line.strip():
                continue
            parts = line.split()
            out[parts[0]] = (int(parts[1]), {t.rsplit(":", 1)[0]: int(t.rsplit(":", 1)[1]) for t in parts[2:]})
    for x, followers in pairs.items():
        name = "." if x == "." else known(x)
        if seen[x] < 20 or not name or x in ARCHAIC:
            continue
        best = {}
        for y, c in followers.most_common(80):
            if c >= 2 and known(y) and y not in ARCHAIC and known(y) not in best:
                best[known(y)] = c
            if len(best) >= FOLLOWERS:
                break
        if best:
            out[name] = (seen[x], best)
    # Everyday pairs go to the top: each counts as a fifth of everything seen after the word.
    for line in MODERN:
        x, ys = line.split(":")
        x = known(x.strip())
        if not x:
            continue
        total, best = out.get(x, (100, {}))
        top = max(best.values(), default=0)
        for i, y in enumerate(ys.split()):
            if known(y):
                best[known(y)] = max(best.get(known(y), 0), max(top + 1, total // 5) - i)
        out[x] = (total, best)

    with open(OUT, "w", encoding="utf-8") as f:
        f.write("# Next-word pairs counted from public-domain Project Gutenberg books, plus a hand list.\n")
        for x in sorted(out, key=lambda w: -out[w][0]):
            total, best = out[x]
            ranked = sorted(best.items(), key=lambda kv: -kv[1])
            f.write(f"{x} {total} " + " ".join(f"{y}:{c}" for y, c in ranked) + "\n")
    print(len(out), "words,", os.path.getsize(OUT) // 1024, "KB")


if __name__ == "__main__":
    main(sys.argv[1])
