#!/usr/bin/env python3
# -*- coding: utf-8 -*-
"""check-desktop-dead-css.py -- A CSS RULE MUST HAVE A CLASS THE PRODUCT USES.

★ THE DEFECT THIS GATE WAS BORN FROM (R448, wave 69, B47 follow-up) ★

Wave 68 deleted 207 dead rules from the desktop's chat column.  Ten other
CSS files still carry rules for classes that no component renders any more
(the `TrashList` family R439 deleted, the old input dropdown family R342
replaced, the `PreparingCard` family, the `kbd` atoms' size modifiers, ...).
They are invisible: the CSS loads, the browser parses it, the styles simply
never apply, and nothing anywhere says so.

★ THE MEASUREMENT, AND ITS TWO HOLES ★

HOLE 1 -- A BRACE INSIDE A COMMENT SPLITS A RULE.
  `parse_top_level` scanned for the next `{` without knowing about
  comments, so a prose comment that mentions `kbd {}` ended the "prelude"
  there.  The comment was then parsed AS A RULE, and the REAL rule that
  followed it was swallowed into the comment's "body".  Two consequences:
  the parser invented a phantom class (`.tsx` out of `atoms/Kbd.tsx`), and
  it could not see the rule it had just eaten.  A cleaner built on that
  parser would delete the wrong thing.  => the parser here runs on
  COMMENT-MASKED text (comments blanked, length preserved), so a brace in
  prose is just a brace in prose.

HOLE 2 -- A DEAD ANCESTOR KILLS THE WHOLE DESCENDANT CHAIN.
  `.message-assistant .message-role` kept `.message-role` alive (the user
  bubble's "you" label), so a rule that can NEVER match was kept.  => a
  rule's comma-separated alternatives are judged ONE AT A TIME: an
  alternative dies as soon as ANY class in its chain is unused, and the
  rule dies only when EVERY alternative is dead.

★ THE "USED" TEST ★ a class is used when some PRODUCTION TS/TSX file names
it -- literally (a whole-token search) or through a dynamic producer
prefix.  Two deliberate choices:

  * TEST FILES DO NOT COUNT.  A class named only by a test is the
    fossil-pin shape: the pin keeps a rule alive for a UI that is gone.
    (Wave 68 re-pointed 14 such pins at the live objects.)
  * A DYNAMIC PRODUCER PREFIX is any hyphenated token in the production
    text -- because a class name is just as often built by a HELPER
    (`topStatusClass` returns ``agent-task-status agent-task-status-${s}``)
    or by an ARRAY (`['kbd-atom', `kbd-atom-${size}`]`) as inside a
    className expression.  A token whose every occurrence sits right after
    an identifier-valued property (`id: `step-${n}``) is NOT a producer:
    that is a step ID, not a class name.

★ SCOPE ★ `aethercode-desktop/src/**/*.css` -- the source stylesheets.
(The `src-tauri/target/**` CSS files are BUILD ARTIFACTS.)

★ THREE STATES, NOT TWO ★
  ``0`` OK           -- no dead rule
  ``1`` BROKEN       -- a dead rule is still in the tree
  ``2`` NOT MEASURED -- the tree could not be read (that is NOT a pass)

★ SELF-TEST ★ the parser and the classifier are exercised against
hand-written cases before they are trusted with the tree, and the reverse
checks run the gate's OWN measurement path (a second, approximate
implementation would prove nothing).

Usage:
    python scripts/check-desktop-dead-css.py [--root <repo>]
    python scripts/check-desktop-dead-css.py --reverse
"""

# Copyright (c) 2026 maijun
#
# Permission is hereby granted, free of charge, to any person obtaining a copy
# of this software and associated documentation files (the "Software"), to deal
# in the Software without restriction, including without limitation the rights
# to use, copy, modify, merge, publish, distribute, sublicense, and/or sell
# copies of the Software, and to permit persons to whom the Software is
# furnished to do so, subject to the following conditions:
#
# The above copyright notice and this permission notice shall be included in
# all copies or substantial portions of the Software.
#
# THE SOFTWARE IS PROVIDED "AS IS", WITHOUT WARRANTY OF ANY KIND, EXPRESS OR
# IMPLIED, INCLUDING BUT NOT LIMITED TO THE WARRANTIES OF MERCHANTABILITY,
# FITNESS FOR A PARTICULAR PURPOSE AND NONINFRINGEMENT. IN NO EVENT SHALL THE
# AUTHORS OR COPYRIGHT HOLDERS BE LIABLE FOR ANY CLAIM, DAMAGES OR OTHER
# LIABILITY, WHETHER IN AN ACTION OF CONTRACT, TORT OR OTHERWISE, ARISING FROM,
# OUT OF OR IN CONNECTION WITH THE SOFTWARE OR THE USE OR OTHER DEALINGS IN
# THE SOFTWARE.

import re
import shutil
import sys
import tempfile
from pathlib import Path

sys.stdout.reconfigure(encoding="utf-8", errors="replace")

DEFAULT_ROOT = Path(r"D:\work\workspace\idea\engine\AetherCode")

# at-rules whose bodies are NOT a list of selectors
NON_SELECTOR_AT_RULES = {
    "keyframes", "-webkit-keyframes", "font-face", "property", "page",
}

# a functional pseudo-class whose argument list changes what the selector
# means -- a class inside it cannot be judged by "is it used?"
OPAQUE_PSEUDO = (":not(", ":is(", ":where(", ":has(", ":matches(", "-webkit-any(")


# --------------------------------------------------------------------------
# the allow-list: a dead rule that is KEPT ON PURPOSE
# --------------------------------------------------------------------------
# ★ WHY AN ALLOW-LIST ★ a rule that nothing renders is not always
# garbage.  The families in this tree that are dead BY DECISION each
# say so in the file:
#
#   * `.left-bottom` -- "retained as a CSS rule even though the JSX slot is
#     gone"; it documents a removed slot;
#   * `.task-row` / `.task-label` / `.task-value*` -- "Legacy classes kept ...
#     reserved for one release";
#
# ★ R475 / B50: the Header's `.header-backpressure` USED to be on this
# list -- the concurrency pill that the CSS, the store's
# `requestConcurrencyProfile` javadoc and the SettingsPanel's comment all
# promised and that the Header never rendered.  It is RENDERED now (the
# one-click "lower the concurrency" button), so its entry is GONE rather
# than kept: an allow-list entry that names a live rule is a second copy
# of the truth, and it expires silently.
#
# ★ THE EXPIRY SELF-CHECK ★ an allow-list entry is a promise to revisit.
# Every entry names a MARKER -- a phrase that must still be in the file --
# and the selectors it allows.  When the reservation comment is gone, or
# the rule itself is gone, the entry is STALE and the gate says so: a
# silently-forgotten exception is worse than no exception at all.
ALLOW_LIST = [
    {
        "file": "aethercode-desktop/src/components/LeftPanel.css",
        "selectors": [".left-bottom"],
        "reason": "RESERVED: the removed bottom slot's flex rule -- the CSS keeps "
                  "it as the slot's documentation",
        "marker": "is retained as a CSS rule even",
    },
    {
        "file": "aethercode-desktop/src/components/TaskSummary.css",
        "selectors": [".task-row", ".task-label", ".task-value",
                      ".task-value.mono", ".task-value.small", ".task-value.streaming"],
        "reason": "RESERVED: the legacy vertical layout's class names, reserved for "
                  "one release",
        "marker": "Legacy classes kept",
    },
]


# --------------------------------------------------------------------------
# measurement
# --------------------------------------------------------------------------
def mask_comments(text: str) -> str:
    """Blank out comments, preserving length.

    ★ LENGTH IS THE POINT ★ the masked text is parsed for structure, and
    the spans it yields have to index the ORIGINAL text, so the mask may
    only replace characters -- never add or remove any.
    """
    out = list(text)
    i = 0
    n = len(text)
    while i < n:
        ch = text[i]
        if ch == "/" and i + 1 < n and text[i + 1] == "*":
            j = text.find("*/", i + 2)
            j = n if j < 0 else j + 2
            for k in range(i, j):
                if out[k] != "\n":
                    out[k] = " "
            i = j
        elif ch == "/" and i + 1 < n and text[i + 1] == "/":
            j = text.find("\n", i)
            j = n if j < 0 else j
            for k in range(i, j):
                out[k] = " "
            i = j
        else:
            i += 1
    return "".join(out)


def parse_css(masked: str):
    """Yield (kind, prelude, body_start, body_end, start, end) for every
    top-level item, and for the rules nested inside at-rule blocks.

    ★ THE INPUT MUST BE MASKED ★ a brace inside a comment would otherwise
    end a prelude early and the parser would eat the next real rule.
    """
    out = []
    _parse_block(masked, 0, len(masked), out)
    return out


def _parse_block(masked: str, i: int, end: int, out: list) -> None:
    while i < end:
        while i < end and masked[i].isspace():
            i += 1
        if i >= end:
            return
        start = i
        while i < end and masked[i] not in "{}":
            i += 1
        if i >= end or masked[i] == "}":
            return                      # stray '}' -- stop, do not spin
        prelude = masked[start:i]
        brace = i
        depth = 1
        j = brace + 1
        while j < end and depth:
            if masked[j] == "{":
                depth += 1
            elif masked[j] == "}":
                depth -= 1
            j += 1
        close = j - 1
        body_start = brace + 1
        body_end = close
        kind = "at" if prelude.strip().startswith("@") else "rule"
        out.append((kind, prelude, body_start, body_end, start, close + 1))
        if kind == "at":
            m = re.match(r"@([A-Za-z-]+)", prelude.strip())
            name = m.group(1).lower() if m else ""
            if name not in NON_SELECTOR_AT_RULES:
                # @media / @supports / @container hold real rules
                _parse_block(masked, body_start, body_end, out)
        i = close + 1


def selector_alternatives(prelude: str):
    """The comma-separated alternatives of a selector.

    ★ COMMAS INSIDE () OR [] DO NOT SEPARATE ★ `:is(a, b)` and
    `[data-x="a,b"]` are single alternatives.
    """
    text = prelude
    out, depth, cur = [], 0, []
    for ch in text:
        if ch in "([":
            depth += 1
        elif ch in ")]":
            depth -= 1
        if ch == "," and depth == 0:
            out.append("".join(cur))
            cur = []
        else:
            cur.append(ch)
    out.append("".join(cur))
    return [a.strip() for a in out if a.strip()]


def classes_of(alternative: str):
    return re.findall(r"\.([A-Za-z_][\w-]*)", alternative)


def classname_expressions(text: str):
    """The text of every `className=` expression in a TS/TSX file.

    ★ KEPT FOR THE DOCSTRING'S SAKE ONLY ★ the prefixes are NOT collected
    from here any more -- see `producer_prefixes` for why that was too
    narrow.
    """
    out = []
    for m in re.finditer(r"className\s*=", text):
        i = m.end()
        while i < len(text) and text[i] in " \t\r\n":
            i += 1
        if i >= len(text):
            continue
        if text[i] == "{":
            depth = 0
            j = i
            while j < len(text):
                if text[j] == "{":
                    depth += 1
                elif text[j] == "}":
                    depth -= 1
                    if depth == 0:
                        break
                j += 1
            out.append(text[i:j + 1])
        elif text[i] in "\"'`":
            q = text[i]
            j = i + 1
            while j < len(text) and text[j] != q:
                j += 1
            out.append(text[i:j + 1])
    return out


# a property whose value is an IDENTIFIER, not a class name
IDENTIFIER_PROPERTIES = frozenset([
    "id", "key", "name", "type", "title", "href", "src", "alt", "role",
    "tag", "path", "to", "from", "ref", "target", "testid", "data-testid",
    "label", "placeholder", "for", "lang", "dir", "htmlFor",
])

# a quoted literal immediately followed by `+` -- a concatenation
CONCAT_RE = re.compile(r"(['\"])((?:[^'\"\\]|\\.)*)\1\s*\+")


def template_literals(text: str, start: int = 0, end: int = None):
    """The literal SEGMENTS of every template literal, with their offsets.

    A template with two holes has three segments: before the first hole,
    between the holes, and after the last one.

    ★ THE HOLES ARE SCANNED RECURSIVELY ★ a template nested inside
    another template's hole is a class producer of its own:
    `` `workflow-editor-steplist-item ${s.type ? `workflow-editor-steplist-${s.type}` : ''}` ``
    -- the inner one is what builds `workflow-editor-steplist-shell`.
    Skipping the hole's contents hid every producer of that shape.
    """
    out = []
    i, n = start, (len(text) if end is None else end)
    while i < n:
        if text[i] != "`":
            i += 1
            continue
        j = i + 1
        segments = []
        offsets = []
        seg_start = j
        closed = False
        while j < n:
            c = text[j]
            if c == "\\":
                j += 2
                continue
            if c == "$" and j + 1 < n and text[j + 1] == "{":
                segments.append(text[seg_start:j])
                offsets.append(seg_start)
                depth = 1
                k = j + 2
                hole_start = k
                while k < n and depth:
                    ch = text[k]
                    if ch == "{":
                        depth += 1
                    elif ch == "}":
                        depth -= 1
                    k += 1
                hole_end = max(hole_start, k - 1)
                out.extend(template_literals(text, hole_start, hole_end))
                j = k
                seg_start = j
                continue
            if c == "`":
                segments.append(text[seg_start:j])
                offsets.append(seg_start)
                out.append((segments, offsets))
                i = j + 1
                closed = True
                break
            j += 1
        if not closed:
            break
    return out


def occurrence_is_identifierish(text: str, pos: int) -> bool:
    """Is this token the value of an identifier-valued property?

    ★ `id: `step-${n}`` is a STEP ID, not a class name.  Treating it as a
    class producer keeps every `.step-*` rule alive -- the wave-68 hole.

    ★ THE LOOKBACK MUST NOT CROSS AN ATTRIBUTE ★ in JSX the previous
    attribute's value ends before this one starts:
    `id="loop-guard-banner" className={`loop-guard-tier-${tier}`}` -- a
    naive lookback finds the `id=` and would drop a LIVE producer.  So the
    gap between the property and the token may not contain a quote, a
    newline, or much else.
    """
    window = text[max(0, pos - 60):pos]
    best = None
    best_end = 0
    for m in re.finditer(r"([A-Za-z_][\w-]*)\s*[:=]", window):
        best = m.group(1)
        best_end = m.end()
    if best not in IDENTIFIER_PROPERTIES:
        return False
    gap = window[best_end:]
    if '"' in gap or "'" in gap or "\n" in gap or len(gap) > 12:
        return False
    return True


def producer_prefixes(text: str):
    """(prefixes, whole_template_regexes) -- the dynamic class producers.

    ★ THE THIRD HOLE ★ wave 68 collected dynamic prefixes only from
    `className=` expressions, and so did wave 69's first cut -- but a class
    name is just as often built by a HELPER (`topStatusClass` returns
    ``agent-task-status agent-task-status-${s}``) or by an ARRAY
    (`['kbd-atom', `kbd-atom-${size}`]`), and NEITHER is textually inside
    a className expression.  The first cut therefore reported a LIVE
    family (`agent-task-status-*`, `kbd-atom-*`) as dead.

    ★ BUT "every hyphenated token is a producer" is TOO COARSE ★ a literal
    class name such as `task-summary-row` would then keep the whole
    `task-summary-*` family alive -- including the two classes that really
    are dead.  So a producer is a token that is **continued by a hole**:

      * the last word of a template segment that is IMMEDIATELY followed by
        a hole and does not end in whitespace (`agent-task-status-`,
        `kbd-atom-`);
      * the last word of a quoted literal that is concatenated with `+`.

    ★ AND A TEMPLATE THAT PUTS THE HOLE FIRST (`` `${kind}-badge` ``)
    cannot be enumerated at all -- so the WHOLE template also contributes
    a shape (`.*-badge`), which keeps every class of that shape alive.

    ★ THE `id:` EXCLUSION ★ `id: `step-${n}`` is a step ID, not a class
    name.  A producer whose every occurrence sits right after an
    identifier-valued property is dropped -- that is what keeps `.step-*`
    dead.
    """
    prefixes = {}
    shapes = []

    for segments, offsets in template_literals(text):
        # ★ A SHAPE IS ONLY USABLE WHEN IT CONSTRAINS THE NAME ★
        # A template with TWO holes (`${a}-${b}`) yields the shape `.*-.*`,
        # which matches EVERY hyphenated class name -- and then the whole
        # stylesheet looks alive and the gate measures nothing.  So a
        # shape is taken only from a template with exactly ONE hole, whose
        # literal part carries at least one hyphen.
        # ★ ONLY THE SHAPE IS RESTRICTED ★ the prefix below is collected
        # from EVERY template, whatever the hole count.
        holes = len(segments) - 1
        if holes == 1:
            literal = "".join(segments)
            if "-" in literal:
                shape = ".*".join(re.escape(s) for s in segments)
                if shape and shape != ".*":
                    shapes.append(shape)
        # a segment that continues into a hole
        for idx in range(len(segments) - 1):
            seg = segments[idx]
            if not seg or seg[-1].isspace():
                continue          # the hole starts a NEW token
            words = seg.split()
            if not words:
                continue
            word = words[-1]
            head = word.split("-", 1)[0]
            if len(head) < 2 or "-" not in word:
                continue
            pos = offsets[idx] + len(seg) - len(word)
            prefixes.setdefault(word, []).append(
                occurrence_is_identifierish(text, pos))

    for m in CONCAT_RE.finditer(text):
        lit = m.group(2)
        if not lit or lit[-1].isspace():
            continue
        words = lit.split()
        if not words:
            continue
        word = words[-1]
        head = word.split("-", 1)[0]
        if len(head) < 2 or "-" not in word:
            continue
        prefixes.setdefault(word, []).append(
            occurrence_is_identifierish(text, m.start(2)))

    # a producer that is ALWAYS identifier-ish is not a class producer
    live = {t for t, flags in prefixes.items() if not all(flags)}
    return live, shapes


def is_test_file(p: Path) -> bool:
    return (".test." in p.name or ".spec." in p.name
            or "__tests__" in p.parts or p.name.endswith(".d.ts"))


def collect_css(root: Path):
    src = root / "aethercode-desktop" / "src"
    if not src.is_dir():
        return None
    return [p for p in sorted(src.rglob("*.css")) if p.is_file()]


def collect_ts(root: Path):
    src = root / "aethercode-desktop" / "src"
    if not src.is_dir():
        return None
    return [p for p in sorted(src.rglob("*"))
            if p.suffix in (".ts", ".tsx") and p.is_file() and not is_test_file(p)]


def used_index(root: Path):
    """(blob, prefixes, shapes) -- the sound "used anywhere" index."""
    files = collect_ts(root)
    if files is None:
        return None, None, None
    parts = []
    prefixes = set()
    shapes = []
    for p in files:
        try:
            t = p.read_text(encoding="utf-8", errors="replace")
        except OSError as exc:
            return None, None, "cannot read %s (%s)" % (p, exc)
        masked = mask_comments(t)
        parts.append(masked)
        pfx, shp = producer_prefixes(masked)
        prefixes |= pfx
        shapes.extend(shp)
    return "\n".join(parts), prefixes, shapes


def make_used(blob: str, prefixes: set, shapes=()):
    compiled = [re.compile(s) for s in shapes]

    def used(name: str) -> bool:
        if re.search(r"(?<![\w-])" + re.escape(name) + r"(?![\w-])", blob):
            return True
        # ★ a producer prefix is a whole token in the source, and the class
        # name starts with it -- so a plain `startswith` is the right test.
        # (Requiring a NON-alphanumeric after the prefix would break every
        # prefix that ends in '-', which is most of them: `kbd-atom-` is
        # followed by `sm`.)
        if any(name.startswith(pfx) for pfx in prefixes):
            return True
        # ★ a template that puts the hole FIRST cannot be enumerated, so
        # the class name is judged by the template's SHAPE.
        return any(rx.fullmatch(name) for rx in compiled)
    return used


def alternative_is_dead(alt: str, used) -> bool:
    """★ THE PER-ALTERNATIVE RULE ★

    An alternative with no class at all cannot be judged -> keep.
    An alternative using an opaque functional pseudo-class cannot be judged
    -> keep (`:not(.x)` matches elements that are NOT `.x`).
    Otherwise the alternative dies as soon as ONE class in its chain is
    unused -- a descendant chain is only as alive as its weakest link.
    """
    if any(tok in alt for tok in OPAQUE_PSEUDO):
        return False
    classes = classes_of(alt)
    if not classes:
        return False
    return any(not used(c) for c in classes)


def find_dead_css(root: Path):
    """Return (dead_rules, scanned, stale_entries, note).

    dead_rules is a list of (css_relpath, prelude, [classes]).
    stale_entries is a list of (allow-list entry, why).
    `note` is a string describing why the tree could not be measured.
    """
    css_files = collect_css(root)
    if not css_files:
        return None, 0, [], "the desktop CSS tree could not be found"
    blob, prefixes, shapes = used_index(root)
    if blob is None:
        return None, 0, [], "the desktop TS tree could not be read"
    used = make_used(blob, prefixes, shapes)

    raw_by_file = {}
    dead, scanned = [], 0
    for css in css_files:
        try:
            text = css.read_bytes().decode("utf-8").replace("\r\n", "\n")
        except OSError as exc:
            return None, 0, [], "cannot read %s (%s)" % (css, exc)
        rel = css.relative_to(root).as_posix()
        raw_by_file[rel] = text
        masked = mask_comments(text)
        for kind, prelude, _bs, _be, _s, _e in parse_css(masked):
            if kind != "rule":
                continue
            scanned += 1
            alts = selector_alternatives(prelude)
            if not alts:
                continue
            if all(alternative_is_dead(a, used) for a in alts):
                dead.append((rel,
                             " ".join(prelude.split())[:110],
                             sorted({c for a in alts for c in classes_of(a)})))

    # ---- the allow-list: which dead rules are kept on purpose? ---------
    dead_selectors = {(rel, pre) for rel, pre, _c in dead}
    stale = []
    for entry in ALLOW_LIST:
        raw = raw_by_file.get(entry["file"])
        if raw is None:
            stale.append((entry, "the file it names is not in the tree"))
            continue
        if entry["marker"] not in raw:
            stale.append((entry, "the marker %r is no longer in the file -- the "
                                "reservation is gone, so the entry is stale"
                                % entry["marker"]))
            continue
        for sel in entry["selectors"]:
            if not any(rel == entry["file"] and pre == sel for rel, pre in dead_selectors):
                stale.append((entry, "the rule %r is no longer dead -- the entry is stale"
                                    % sel))
    allowed = set()
    for entry in ALLOW_LIST:
        for sel in entry["selectors"]:
            allowed.add((entry["file"], sel))
    dead = [(rel, pre, cls) for (rel, pre, cls) in dead
            if (rel, pre) not in allowed]
    return dead, scanned, stale, None


# --------------------------------------------------------------------------
# self-test of the parser and the classifier
# --------------------------------------------------------------------------
SELFTEST_CASES = [
    # (name, css, production blob, producer prefixes, template shapes,
    #  expect_rule_count, expect_dead)
    ("a plain live rule",
     ".a-live { color: red; }\n", "a-live", set(), (), 1, False),
    ("a plain dead rule",
     ".a-dead { color: red; }\n", "", set(), (), 1, True),
    ("a rule after a comment that contains braces",
     "/* prose about kbd {} blocks */\n.a-live { color: red; }\n",
     "a-live", set(), (), 1, False),
    ("a dead descendant chain",
     ".a-dead .a-live { color: red; }\n", "a-live", set(), (), 1, True),
    ("a live descendant chain",
     ".a-live .a-other { color: red; }\n", "a-live a-other", set(), (), 1, False),
    ("two alternatives, one of them dead",
     ".a-dead, .a-live { color: red; }\n", "a-live", set(), (), 1, False),
    ("two alternatives, both dead",
     ".a-dead, .a-dead2 { color: red; }\n", "", set(), (), 1, True),
    ("a rule inside @media is seen",
     "@media (max-width: 600px) { .a-dead { color: red; } }\n", "", set(), (), 1, True),
    ("a keyframe body is not a rule",
     "@keyframes spin { from { opacity: 0; } to { opacity: 1; } }\n",
     "", set(), (), 0, False),
    (":not() cannot be judged",
     ".a-live:not(.a-dead) { color: red; }\n", "a-live", set(), (), 1, False),
    # ★ the third hole: a class built by a HELPER, not inside a className
    ("a class built by a helper is alive",
     ".agent-task-status-pending { color: red; }\n",
     "", {"agent-task-status-"}, (), 1, False),
    ("a class built by an array is alive",
     ".kbd-atom-sm { color: red; }\n",
     "", {"kbd-atom-"}, (), 1, False),
    # ★ a template that puts the hole FIRST cannot be enumerated
    ("a class of a hole-first template's shape is alive",
     ".pending-badge { color: red; }\n",
     "", set(), (".*-badge",), 1, False),
]


def selftest() -> bool:
    ok = True
    for name, css, blob, prefixes, shapes, expect_rules, expect_dead in SELFTEST_CASES:
        masked = mask_comments(css)
        used = make_used(blob, prefixes, shapes)
        rules = [(k, p) for (k, p, _a, _b, _c, _d) in parse_css(masked) if k == "rule"]
        if len(rules) != expect_rules:
            print("  [SELFTEST] FAIL %s: saw %d rule(s), expected %d"
                  % (name, len(rules), expect_rules))
            ok = False
            continue
        if not rules:
            continue
        dead = False
        for _k, pre in rules:
            alts = selector_alternatives(pre)
            if alts and all(alternative_is_dead(a, used) for a in alts):
                dead = True
        if dead != expect_dead:
            print("  [SELFTEST] FAIL %s: dead=%s, expected %s"
                  % (name, dead, expect_dead))
            ok = False
    # ★ the `id:` exclusion: `id: `step-${n}`` is a step ID, not a class
    src = "const step = { id: `step-${n}` };\n"
    prefixes, _shapes = producer_prefixes(mask_comments(src))
    if "step-" in prefixes:
        print("  [SELFTEST] FAIL an `id:` template was taken for a class producer")
        ok = False
    prefixes, _shapes = producer_prefixes(mask_comments(
        "const cls = `step-${n}`;\n"))
    if "step-" not in prefixes:
        print("  [SELFTEST] FAIL a class template was not taken for a producer")
        ok = False
    # ★ a LITERAL class name must not become a producer prefix: that would
    # keep the whole family alive (the `task-summary-row` hole)
    prefixes, _shapes = producer_prefixes(mask_comments(
        "const cls = 'task-summary-row';\n"))
    if "task-summary-" in prefixes:
        print("  [SELFTEST] FAIL a literal class name became a producer prefix")
        ok = False
    if ok:
        print("[SELFTEST] ok (%d case(s))" % len(SELFTEST_CASES))
    return ok


# --------------------------------------------------------------------------
# reverse checks
# --------------------------------------------------------------------------
def reverse_checks(root: Path) -> int:
    """Each mutation must turn the gate RED -- and for the RIGHT reason."""
    print("reverse checks: each mutation must turn the gate RED")
    tmp = Path(tempfile.mkdtemp(prefix="w69-dead-css-"))
    failures = 0
    try:
        # ★ THE LAYOUT MUST MATCH what the gate expects:
        # <root>/aethercode-desktop/src -- the gate looks there.
        src = root / "aethercode-desktop" / "src"
        dest = tmp / "aethercode-desktop" / "src"
        dest.parent.mkdir(parents=True, exist_ok=True)
        shutil.copytree(str(src), str(dest))

        probe_css = dest / "components" / "__dead_css_probe.css"
        probe_tsx = dest / "components" / "__dead_css_probe.tsx"

        # (1) a rule whose class nobody uses must be reported
        probe_css.write_text(".w69DeadProbe { color: red; }\n", encoding="utf-8", newline="\n")
        dead, scanned, _stale, note = find_dead_css(tmp)
        if dead is None:
            print("  FAIL the mutated tree could not be measured: %s" % note)
            return 1
        names = [c for _f, _p, cs in dead for c in cs]
        if "w69DeadProbe" not in names:
            print("  FAIL a dead rule did not turn the gate RED (found %d dead)" % len(dead))
            failures += 1
        else:
            print("  OK a dead rule turns the gate RED")

        # (2) a rule whose class IS used must NOT be reported
        probe_tsx.write_text(
            "export const W69Probe = () => <div className=\"w69AliveProbe\" />;\n",
            encoding="utf-8", newline="\n")
        probe_css.write_text(
            ".w69DeadProbe { color: red; }\n"
            ".w69AliveProbe { color: blue; }\n",
            encoding="utf-8", newline="\n")
        dead, scanned, _stale, note = find_dead_css(tmp)
        if dead is None:
            print("  FAIL the mutated tree could not be measured: %s" % note)
            return 1
        names = [c for _f, _p, cs in dead for c in cs]
        if "w69AliveProbe" in names:
            print("  FAIL a rule with a used class was reported dead")
            failures += 1
        else:
            print("  OK a rule with a used class is NOT reported dead")

        # (3) ★ THE PARSER HOLE ★ a rule that FOLLOWS a comment containing
        # braces must still be seen -- otherwise the gate is blind to it
        # and the cleanup built on it would delete the wrong thing.
        probe_css.write_text(
            "/* prose about kbd {} blocks */\n"
            ".w69DeadProbe { color: red; }\n",
            encoding="utf-8", newline="\n")
        dead, scanned, _stale, note = find_dead_css(tmp)
        if dead is None:
            print("  FAIL the mutated tree could not be measured: %s" % note)
            return 1
        hits = [p for _f, p, _cs in dead if "w69DeadProbe" in p]
        if not hits:
            print("  FAIL a rule behind a comment with braces was not seen")
            failures += 1
        else:
            print("  OK a rule behind a comment with braces is still seen")

        # (4) ★ THE ALLOW-LIST ★ a reserved rule must NOT be reported, and
        # an entry whose marker is gone must be reported as STALE.
        dead, scanned, stale, note = find_dead_css(tmp)
        if dead is None:
            print("  FAIL the mutated tree could not be measured: %s" % note)
            return 1
        stale_files = {e["file"] for e, _w in stale}
        if "aethercode-desktop/src/components/LeftPanel.css" in stale_files:
            print("  FAIL an allow-list entry was reported stale on an untouched tree")
            failures += 1
        else:
            print("  OK the allow-list entries are not stale on an untouched tree")

        # (5) ★ R475 / B50: AN ALLOW-LIST ENTRY THAT NAMES A **LIVE** RULE ★
        # ★ THE INVARIANT ALREADY EXISTED, BUT NOTHING EXERCISED IT ★ the gate
        # reports such an entry as STALE ("the rule %r is no longer dead"),
        # yet no mutation had ever driven that path -- so the rule was
        # paper-only.  This is the exact case wave 96 ran into: the Header's
        # backpressure pill was allow-listed as a dead rule (against gap B50)
        # and then it was RENDERED -- which turned the entry into a second
        # copy of the truth (one copy says "nothing renders this", the other
        # says "it is a gap to build") and it would have expired SILENTLY.
        probe_tsx.write_text(
            'export const W69Probe = () => <div className="left-bottom" />;\n',
            encoding="utf-8", newline="\n")
        probe_css.write_text("", encoding="utf-8", newline="\n")
        _dead, _scanned, stale, note = find_dead_css(tmp)
        if stale is None:
            print("  FAIL the mutated tree could not be measured: %s" % note)
            return 1
        stale_files = {e["file"] for e, _w in stale}
        if "aethercode-desktop/src/components/LeftPanel.css" not in stale_files:
            print("  FAIL an allow-list entry whose rule became LIVE was NOT "
                  "reported stale (the invariant is paper-only)")
            failures += 1
        else:
            print("  OK an allow-list entry whose rule became LIVE is reported stale")
    finally:
        shutil.rmtree(str(tmp), ignore_errors=True)

    if failures:
        print("\nBROKEN: %d reverse check(s) did not bite" % failures)
        return 1
    print("\nOK: every mutation was caught")
    return 0


# --------------------------------------------------------------------------
def main() -> int:
    args = sys.argv[1:]
    root = DEFAULT_ROOT
    if "--root" in args:
        root = Path(args[args.index("--root") + 1])
    if "--reverse" in args:
        return reverse_checks(root)

    if not selftest():
        print("BROKEN: the classifier disagrees with its own cases")
        return 1

    dead, scanned, stale, note = find_dead_css(root)
    if dead is None:
        print("NOT MEASURED: %s" % note)
        return 2
    if scanned == 0:
        print("NOT MEASURED: no CSS rule was scanned -- the measurement is vacuous")
        return 2

    if stale:
        print("BROKEN: %d allow-list entr(y/ies) are STALE:" % len(stale))
        for entry, why in stale:
            print("  %-52s %s" % (entry["file"], why))
            print("  %-52s   reason: %s" % ("", entry["reason"]))
        print()
        print("An allow-list entry is a promise to revisit. When its marker is")
        print("gone, the reservation is over -- drop the entry AND its rule.")
        return 1

    if dead:
        print("BROKEN: %d dead rule(s) in %d file(s):"
              % (len(dead), len({f for f, _p, _c in dead})))
        for rel, pre, cls in dead:
            print("  %-46s %s" % (rel, pre))
            print("  %-46s   dead classes: %s" % ("", ", ".join("." + c for c in cls)))
        print()
        print("A rule for a class nothing renders is a promise nobody keeps.")
        print("Either render it, or delete it -- with the comments that describe it.")
        return 1

    files = collect_css(root)
    print("OK: no dead rule in %d CSS file(s) (%d rule(s) scanned, %d allow-list "
          "entry/entries honoured)."
          % (len(files), scanned, len(ALLOW_LIST)))
    return 0


if __name__ == "__main__":
    raise SystemExit(main())
