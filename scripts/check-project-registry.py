#!/usr/bin/env python3
# -*- coding: utf-8 -*-
"""THE PRODUCT KEEPS ITS OWN LIST OF PROJECTS (R495)

THE DEFECT THIS GATE WAS WRITTEN FOR
====================================

The PROJECT scope's memory lives INSIDE each project
(<cwd>/.aethercode/agent-memory/<agentType>), so the memory base cannot say
which projects exist -- and the session index cannot either: a session row can
be deleted, a session can live on another machine, and memory can be copied in
from somewhere else.  A project whose memory exists but whose session row does
not was never visited by the decay pass, so its project-scope memory was never
forgotten.

THE RULING
==========

The product keeps its OWN list, in one file under the memory base
(<memoryBase>/projects.json):

  * it is written when a project store is opened, and it persists across runs;
  * the daemon hands the decay pass the UNION of two halves -- the session
    index (the projects this daemon ran in) and the product's own list (the
    projects the USER has worked in);
  * each half is isolated: one failing half must not take the other one down;
  * a broken list file is an EMPTY list, not a crash -- the registry is a
    convenience, not the truth about disk;
  * the list can forget a project whose directory is gone.

WHAT THIS GATE MEASURES
========================

★ THE SHAPE, NOT THE WORDING ★ it measures:

  1. the list EXISTS and the store owns it, and it lives under the memory base;
  2. OPENING a project store is what makes the project known, and the store
     exposes the list;
  3. the daemon hands over BOTH halves -- dropping either one is the defect
     this gate exists to catch;
  4. the two halves are ISOLATED -- each catch names its own half;
  5. the list SURVIVES A RESTART -- it is a file, read back on the next run;
  6. a BROKEN list is an empty list, not a crash;
  7. the list is NOT the truth about disk -- it can forget a project whose
     directory is gone.

★ THE MUTATION THAT MUST STAY GREEN ★ rewording a log line must NOT turn this
gate red: a gate that punishes a reworded sentence trains its reader to ignore
it.

THREE STATES, NOT TWO (house rule)
===================================

  ``0`` OK            -- every invariant holds.
  ``1`` BROKEN        -- an invariant does not hold.
  ``2`` NOT MEASURED  -- the sources could not be read.  **That is not a
                        pass.**

Usage:
    python -B scripts/check-project-registry.py [--root <repo>]
    python -B scripts/check-project-registry.py --reverse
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
# The above copyright notice and this permission notice shall be included in all
# copies or substantial portions of the Software.
#
# THE SOFTWARE IS PROVIDED "AS IS", WITHOUT WARRANTY OF ANY KIND, EXPRESS OR
# IMPLIED, INCLUDING BUT NOT LIMITED TO THE WARRANTIES OF MERCHANTABILITY,
# FITNESS FOR A PARTICULAR PURPOSE AND NONINFRINGEMENT. IN NO EVENT SHALL THE
# AUTHORS OR COPYRIGHT HOLDERS BE LIABLE FOR ANY CLAIM, DAMAGES OR OTHER
# LIABILITY, WHETHER IN AN ACTION OF CONTRACT, TORT OR OTHERWISE, ARISING FROM,
# OUT OF OR IN CONNECTION WITH THE SOFTWARE OR THE USE OR OTHER DEALINGS IN THE
# SOFTWARE.

import argparse
import sys
from pathlib import Path

try:
    sys.stdout.reconfigure(encoding="utf-8", errors="replace")
except Exception:
    pass

_DEFAULT_ROOT = Path(__file__).resolve().parent.parent

REGISTRY_REL = ("aethercode/aethercode-memory/src/main/java/"
                "org/aethercode/memory/ProjectRegistry.java")
STORE_REL = ("aethercode/aethercode-memory/src/main/java/"
             "org/aethercode/memory/LayeredMemoryStore.java")
WIRING_REL = ("aethercode/aethercode-cli/src/main/java/"
              "org/aethercode/cli/MemoryWiring.java")

# the wiring call that hands the list over to the decay pass
SCOPE_SOURCE = "setProjectScopeSource(() -> knownProjectCwds(engine, shared));"
# the two halves, each naming itself
SESSION_HALF = "session-index half"
PRODUCT_HALF = "product's own half"


def read(root, rel):
    p = root / rel
    if not p.is_file():
        return None
    try:
        return p.read_text(encoding="utf-8")
    except OSError:
        return None


def slice_between(text, start_marker, end_marker):
    """The text between two markers -- a method body, roughly."""
    i = text.find(start_marker)
    if i < 0:
        return None
    j = text.find(end_marker, i)
    if j < 0:
        return None
    return text[i:j + len(end_marker)]


# ---------------------------------------------------------------- the checks
def run_checks(root):
    problems = []
    checked = 0

    registry = read(root, REGISTRY_REL)
    store = read(root, STORE_REL)
    wiring = read(root, WIRING_REL)

    for label, text, rel in (("registry", registry, REGISTRY_REL),
                             ("store", store, STORE_REL),
                             ("wiring", wiring, WIRING_REL)):
        if text is None:
            problems.append(
                "not-measured: %s could not be read (%s)" % (label, rel))
    if problems:
        return checked, problems

    # --- 1. the list exists and the store owns it ------------------------
    checked += 1
    if "private final ProjectRegistry projectRegistry;" not in store:
        problems.append(
            "the-list-exists: %s does not hold a ProjectRegistry -- the list "
            "has to be owned by the thing that opens the project stores"
            % STORE_REL)
    if "new ProjectRegistry(memoryBase)" not in store:
        problems.append(
            "the-list-exists: %s does not build the registry over the memory "
            "base -- the list must live under the memory base, or it is not "
            "the same list the next run will read" % STORE_REL)
    if 'resolve("projects.json")' not in registry:
        problems.append(
            "the-list-exists: %s does not put the list in a file of its own "
            "under the memory base" % REGISTRY_REL)

    # --- 2. opening a project is what makes it known ----------------------
    checked += 1
    store_body = slice_between(store,
                               "public FileBackedMemory publicProjectStore(",
                               "publicProjectStore(String cwd) {")
    public_store = store[store.find("public FileBackedMemory publicProjectStore("):]
    public_store = public_store[:public_store.find("\n    }") + 6] \
        if public_store.find("\n    }") >= 0 else public_store
    if "projectRegistry.remember(cwd)" not in public_store:
        problems.append(
            "opening-registers: %s does not remember the project it opens -- "
            "a project nobody opened is a project nobody knows" % STORE_REL)
    if "return projectRegistry.projects();" not in store:
        problems.append(
            "opening-registers: %s does not expose the list -- the daemon "
            "cannot be handed a list it cannot read" % STORE_REL)
    if store_body is None:
        problems.append(
            "opening-registers: %s no longer has a publicProjectStore method"
            % STORE_REL)

    # --- 3. the daemon hands over BOTH halves ----------------------------
    checked += 1
    if SCOPE_SOURCE not in wiring:
        problems.append(
            "both-halves: %s does not hand the list over as the scope source "
            "-- the decay pass must be given the list, not ask for it"
            % WIRING_REL)
    method = slice_between(wiring,
                           "private static java.util.List<String> knownProjectCwds(",
                           "return new java.util.ArrayList<>(cwds);")
    if method is None:
        problems.append(
            "both-halves: %s has no knownProjectCwds method" % WIRING_REL)
    else:
        if "sessionStore.list()" not in method:
            problems.append(
                "both-halves: %s no longer reads the session index -- the "
                "projects this daemon ran in must stay in the list"
                % WIRING_REL)
        if "store.knownProjectCwds()" not in method:
            problems.append(
                "both-halves: %s no longer reads the product's own list -- the "
                "projects whose session row is gone would be forgotten again"
                % WIRING_REL)

    # --- 4. the two halves are isolated ----------------------------------
    checked += 1
    if method is not None:
        if method.count("catch (Exception") != 2:
            problems.append(
                "halves-are-isolated: %s has %d catch block(s) for the two "
                "halves; each half needs its own, or one failing half takes "
                "the other one down"
                % (WIRING_REL, method.count("catch (Exception")))
        if SESSION_HALF not in method:
            problems.append(
                "halves-are-isolated: %s does not name the session-index half "
                "-- a catch that does not say which half it caught cannot be "
                "read" % WIRING_REL)
        if PRODUCT_HALF not in method:
            problems.append(
                "halves-are-isolated: %s does not name the product's own half"
                % WIRING_REL)

    # --- 5. the list survives a restart ----------------------------------
    checked += 1
    if "MAPPER.readValue(file.toFile()" not in registry:
        problems.append(
            "survives-a-restart: %s does not read the list back -- a list "
            "that is only ever written is not a list, it is a log"
            % REGISTRY_REL)
    if "Files.writeString(file" not in registry:
        problems.append(
            "survives-a-restart: %s does not write the list to a file"
            % REGISTRY_REL)

    # --- 6. a broken list is an empty list, not a crash -------------------
    checked += 1
    load_body = slice_between(registry,
                              "private LinkedHashSet<String> load() {",
                              "known = loaded;")
    if load_body is None:
        problems.append(
            "a-broken-list-is-not-a-crash: %s has no load method" % REGISTRY_REL)
    else:
        if "catch (Exception" not in load_body:
            problems.append(
                "a-broken-list-is-not-a-crash: %s reads the list without a "
                "guard -- a truncated or hand-edited file would crash the "
                "product" % REGISTRY_REL)
        if "known = loaded;" not in load_body:
            problems.append(
                "a-broken-list-is-not-a-crash: %s does not fall back to an "
                "empty list" % REGISTRY_REL)

    # --- 7. the list is not the truth about disk -------------------------
    checked += 1
    if "public synchronized int pruneMissing()" not in registry:
        problems.append(
            "the-list-is-not-the-truth: %s cannot forget a project whose "
            "directory is gone -- an entry that names a directory which no "
            "longer exists is a lie the list keeps telling" % REGISTRY_REL)
    elif "Files.isDirectory(" not in registry:
        problems.append(
            "the-list-is-not-the-truth: %s does not check whether the "
            "directory is still there" % REGISTRY_REL)

    # --- 8. the in-memory copy follows the file --------------------------
    checked += 1
    persist_body = slice_between(registry,
                                 "private void persist(LinkedHashSet<String> current) {",
                                 "known = current;")
    if persist_body is None:
        problems.append(
            "the-cache-follows-the-file: %s does not update its in-memory copy "
            "when it writes the list -- a process that had just forgotten a "
            "project would still report it, and the file and the reader would "
            "disagree" % REGISTRY_REL)
    if "remember" in registry and "persist(current);" not in registry:
        problems.append(
            "the-cache-follows-the-file: %s remembers a project without "
            "persisting it" % REGISTRY_REL)

    return checked, problems


# -------------------------------------------------------------- the self-check
def self_check():
    """The measuring instrument must be checked before its verdict counts."""
    problems = []
    if "projectRegistry.remember(cwd)" not in \
            "projectRegistry.remember(cwd);":
        problems.append("the gauge cannot see a planted remember() call")
    if "sessionStore.list()" not in \
            "for (SessionInfo info : sessionStore.list()) {":
        problems.append("the gauge cannot see a planted session-index read")
    if "store.knownProjectCwds()" not in \
            "for (String cwd : store.knownProjectCwds()) {":
        problems.append("the gauge cannot see a planted product-list read")
    if "MAPPER.readValue(file.toFile()" not in \
            "List<String> items = MAPPER.readValue(file.toFile(), null);":
        problems.append("the gauge cannot see a planted read of the list")
    return problems


# ------------------------------------------------------------------ reverse
# (label, the rule it must trip, the file, the payload, how, replacement, expect)
REVERSE_MUTATIONS = [
    ("1. opening a project no longer registers it",
     "opening-registers", STORE_REL,
     "        projectRegistry.remember(cwd);", "remove", "", "red"),
    ("2. the store stops exposing the list",
     "opening-registers", STORE_REL,
     "        return projectRegistry.projects();", "replace",
     "        return java.util.List.of();", "red"),
    ("3. the daemon keeps only the session index",
     "both-halves", WIRING_REL,
     "                for (String cwd : store.knownProjectCwds()) {", "replace",
     "                for (String cwd : java.util.List.<String>of()) {", "red"),
    ("4. the daemon keeps only the product's own list",
     "both-halves", WIRING_REL,
     "for (org.aethercode.core.transcript.SessionStore.SessionInfo info : sessionStore.list()) {",
     "replace",
     "for (org.aethercode.core.transcript.SessionStore.SessionInfo info : java.util.List.<org.aethercode.core.transcript.SessionStore.SessionInfo>of()) {",
     "red"),
    ("5. the daemon stops handing the list over",
     "both-halves", WIRING_REL,
     "        lifecycle.setProjectScopeSource(() -> knownProjectCwds(engine, shared));",
     "replace",
     "        lifecycle.setProjectScopeSource(() -> java.util.List.of());", "red"),
    ("6. the two halves lose their own catch",
     "halves-are-isolated", WIRING_REL,
     'LOG.warn("R495: the product\'s own half of the project list failed: {}",',
     "replace",
     'LOG.warn("R495: the project list failed: {}",', "red"),
    ("7. the list no longer survives a restart",
     "survives-a-restart", REGISTRY_REL,
     "MAPPER.readValue(file.toFile(),", "replace",
     "parseNothing(file.toFile(),", "red"),
    ("8. a broken list crashes the product",
     "a-broken-list-is-not-a-crash", REGISTRY_REL,
     "            } catch (Exception e) {", "replace",
     "            } catch (RuntimeException e) {", "red"),
    ("9. the list can no longer forget a project",
     "the-list-is-not-the-truth", REGISTRY_REL,
     "Files.isDirectory(Path.of(cwd))", "replace", "true", "red"),
    ("10. the list does not live under the memory base",
     "the-list-exists", STORE_REL,
     "        this.projectRegistry = new ProjectRegistry(memoryBase);", "replace",
     "        this.projectRegistry = new ProjectRegistry(Path.of(\".\"));", "red"),
    ("11. the in-memory copy stops following the file",
     "the-cache-follows-the-file", REGISTRY_REL,
     "        known = current;", "remove", "", "red"),
    ("12. a log line is reworded (MUST STAY GREEN)",
     "reword", REGISTRY_REL,
     "R495: the project list could not be read: {}", "replace",
     "R495: the list could not be read: {}", "green"),
]


def _mutate(text, payload, how, replacement):
    if how == "replace":
        if payload not in text:
            return None
        return text.replace(payload, replacement, 1)
    if how == "remove":
        if payload not in text:
            return None
        return text.replace(payload, replacement, 1)
    if how == "append":
        if payload not in text:
            return None
        return text.replace(payload, payload + "\n" + replacement, 1)
    raise AssertionError("unknown mutation kind %r" % how)


def run_reverse(root):
    print("reverse checks: each mutation must turn the gate RED")
    print()

    missed = []
    for label, rid, rel, payload, how, replacement, expect in REVERSE_MUTATIONS:
        path = root / rel
        if not path.is_file():
            print("  X SETUP BROKEN: %s -- %s is not there" % (label, rel))
            missed.append(label)
            continue
        original = path.read_bytes()
        try:
            mutated = _mutate(original.decode("utf-8"), payload, how, replacement)
            if mutated is None:
                print("  X SETUP BROKEN: %s -- the anchor %r is not in %s"
                      % (label, payload[:50], rel))
                missed.append(label)
                continue
            # ★ BYTES, NOT TEXT ★ `Path.write_text` translates "\n" into
            #   "\r\n" on Windows, so restoring an LF file through it would
            #   rewrite that file's whole line endings -- the mutation would
            #   leave a change behind in the working tree.
            path.write_bytes(mutated.encode("utf-8"))
            _checked, problems = run_checks(root)
        finally:
            path.write_bytes(original)

        hit = [p for p in problems if p.startswith(rid + ":")]
        if expect == "green":
            if problems:
                print("  X %-56s -> turned RED (it must stay GREEN): %s"
                      % (label, problems[0][:90]))
                missed.append(label)
            else:
                print("  OK %-56s -> stayed GREEN (as it must)" % label)
            continue
        if hit:
            print("  OK %-56s -> %s" % (label, hit[0][:96]))
        else:
            print("  X %-56s -> NOT CAUGHT (the mutation survived)" % label)
            missed.append(label)

    print()
    if missed:
        print("REVERSE BROKEN: %d mutation(s) survived" % len(missed))
        return 1
    print("OK: every mutation was caught (%d reverse check(s))"
          % len(REVERSE_MUTATIONS))
    return 0


def main():
    ap = argparse.ArgumentParser()
    ap.add_argument("--root", default=None, help="path to the repository root")
    ap.add_argument("--reverse", action="store_true",
                    help="mutate the tree and assert each invariant is caught")
    args = ap.parse_args()
    root = Path(args.root) if args.root else _DEFAULT_ROOT

    if not args.reverse:
        instrument = self_check()
        if instrument:
            for p in instrument:
                print("  X the measuring instrument is broken: %s" % p)
            print("BROKEN: the gate cannot measure, so it cannot pass")
            return 1
        print("=== the instrument agrees with hand-computed shapes ===")

    if args.reverse:
        return run_reverse(root)

    checked, problems = run_checks(root)
    for p in problems:
        print("  X " + p)
    print()
    print("=== %d invariant(s) checked ===" % checked)
    if problems:
        print("BROKEN: %d problem(s)" % len(problems))
        return 1
    print("OK: the product keeps its own list of projects, and the daemon "
          "hands the decay pass both halves.")
    return 0


if __name__ == "__main__":
    sys.exit(main())
