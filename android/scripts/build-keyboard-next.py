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
.: I the it what how can do thanks hey yeah ok we you
a: lot little bit few good new great
about: it to the that you
after: the work school that
again: and
all: the of good right day
almost: done there
already: done
also: I the
always: been
am: going not so
an: hour
and: I the then it you we
any: time way more
anyone: else
anything: else
around: the
as: well soon a
ask: you him her
at: the home work least all
awesome: thanks
back: to home in
bad: day
be: there home back a able fine
because: I it of
been: a so
before: the you
best: friend
better: than now
big: deal
bit: of more
bring: it the
busy: today
but: I it the not
by: the
call: me you
came: back out
can: you I we be
can't: wait believe
come: on over back
coming: over to
cool: thanks
could: you be
day: off
did: you it
didn't: know
do: you it that we
does: it
doesn't: matter
don't: know think have want worry
done: with
down: to
each: other
eat: dinner
even: though
ever: since
every: day time
excited: for
feel: like better
feeling: better
find: out
for: the you sure me a
free: time
from: the work
fun: time
get: home there it the back to
getting: ready
give: me
go: to home out
going: to on
gonna: be
good: morning night luck day time job
got: it a to home
great: day time job
guess: so
had: a to fun
happy: birthday new to
has: been a
have: a to fun you been
haven't: seen
he: is was said
hear: from that
heard: that
help: me with
her: to
here: is
hey: how what
him: to
his: way
home: now soon
hope: you it so
hour: or
how: are about is was much long
I'd: love like
I'll: be see let call text
I'm: going not so on at just sure in good
I've: been got
if: you I it
in: the a my an
is: it a the not going that
isn't: it
it: is was works
it's: a not ok so
just: want need got wanted
keep: going
kind: of
know: what how if
last: night week time
later: today
let: me us you know
let's: go do
like: a the to that
little: bit
look: at like
looking: forward for
lot: of
love: you it this
lunch: today
make: it the sure
me: know to and
miss: you
more: than
morning: babe
much: better
my: way phone mom dad house car
need: to a you
never: mind
next: week time
nice: to
night: babe
no: problem worries way
not: sure yet a
now: I
of: the my it course
off: to work
oh: my no
ok: I
on: my the it
one: of more
or: not something
our: way
out: of
over: there
pick: up you
please: help let
ready: to for
really: good
right: now
said: that
same: time
see: you it what
sent: you
should: be have
so: much good I
some: time
something: else
soon: as
sorry: I about
sounds: good like
start: with
still: at
sure: thing
take: care a
talk: to soon later
tell: me
text: me you
thank: you
thanks: for so
that: is was
that's: what so a
the: same best first other way last
them: to
then: I we
there: is are
they: are were
thing: is
think: so it about
this: is weekend morning
time: to
to: the be go do get see
today: is
together: soon
tomorrow: morning night
tonight: babe
too: much
trying: to
turn: on off
up: to
us: to
very: much
wait: for
want: to you it
wanted: to
was: a so going
way: to home
we: are can should have
weekend: was
well: I
were: you
what: are is time do about
what's: up going
when: you I
where: are is
which: one
who: is
why: is are
will: be you
with: you the me
work: today tomorrow
worry: about
would: be you love
yeah: I
yes: I
you: are have can know want guys
your: way phone
you're: welcome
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
        x = "." if x.strip() == "." else known(x.strip())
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
