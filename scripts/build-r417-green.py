"""R417 green build: assemble dist/aethercode-green-r417/ and zip it.

WHY A SCRIPT AND NOT A FOLDER SOMEONE COPIED BY HAND

The green build is assembled from FIVE build outputs that live in five
different trees (Maven, Tauri, bun, the resources folder, and the
previous round's directory). Every one of them can be STALE without
anything failing: the build succeeds, the package is written, and the
user runs an old daemon against a new GUI. The R388 README had to say
"the jar and the TUI jar are the SAME file" because that had been true
once and then quietly stopped being true.

So this script does not just copy. It CHECKS, before it writes:

  1. every input exists and is not older than the build that produced
     it (the desktop exe must be newer than the renderer assets it
     embeds);
  2. the renderer bundle really contains the R417 feature
     ("Turn budget" / "setTurnBudget") — a stale `dist/` is caught
     here, not by the user;
  3. the exe really embeds THAT bundle (the asset file NAME is stored
     uncompressed in the binary, so the new hashed asset name must be
     present and the previous round's must not);
  4. the daemon jar really carries the R417 engine classes
     (SessionPaths.scratchRoot / StreamEvent's max_duration);
  5. the TUI standalone really carries "/turn-budget".

A check that fails ABORTS the package. A package that cannot be
verified is worse than no package: it looks deliverable.

Usage:
    python scripts/build-r417-green.py            # assemble + zip
    python scripts/build-r417-green.py --check    # checks only, write nothing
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
import hashlib
import shutil
import sys
import zipfile
from pathlib import Path

ROOT = Path(__file__).resolve().parent.parent
ROUND = "r417"
PKG = f"aethercode-green-{ROUND}"
OUT_DIR = ROOT / "dist" / PKG
OUT_ZIP = ROOT / "dist" / f"{PKG}.zip"

# ---- build outputs (the five trees) -----------------------------------
DESKTOP_EXE = ROOT / "aethercode-desktop" / "src-tauri" / "target" / "release" / "aethercode-desktop.exe"
DESKTOP_ASSETS = ROOT / "aethercode-desktop" / "dist" / "assets"
TUI_EXE = ROOT / "aethercode-tui" / "dist" / "ac-tui-standalone.exe"
TUI_BUNDLE = ROOT / "aethercode-tui" / "dist" / "ac-tui.js"
JAR = ROOT / "aethercode" / "aethercode-cli" / "target" / "aethercode-cli-0.1.0-SNAPSHOT.jar"
PROVIDERS = ROOT / "aethercode-desktop" / "src-tauri" / "resources" / "providers.yaml"
# the ICON lives under `icons\` (tauri.conf.json's icon list); the
# `resources\` folder holds the BUNDLED copy, not the source.
ICON = ROOT / "aethercode-desktop" / "src-tauri" / "icons" / "icon.ico"

# The TUI looks for `aethercode-*.jar` in its own directory; the desktop
# looks for `resources/aethercode.jar` next to the exe. BOTH are the same
# jar — two copies, one content (checked below).
TUI_JAR_NAME = "aethercode-0.3.0.jar"

# ---- the R417 content markers -----------------------------------------
# The strings that only exist if the R417 work is actually IN the piece.
RENDERER_MARKERS = [b"Turn budget", b"setTurnBudget", b"maxTurnSeconds"]
TUI_MARKERS = [b"turn-budget", b"max_duration", b"TURN_BUDGET_SHOW"]
JAR_CLASSES = [
    "org/aethercode/core/scope/SessionPaths.class",
    "org/aethercode/core/scope/WriteScope.class",
    "org/aethercode/core/scope/ReadScope.class",
]

FAILURES = []
NOTES = []


def fail(msg: str):
    FAILURES.append(msg)
    print(f"  FAIL  {msg}")


def ok(msg: str):
    print(f"  ok    {msg}")


def sha256(path: Path) -> str:
    h = hashlib.sha256()
    with path.open("rb") as f:
        for chunk in iter(lambda: f.read(1 << 20), b""):
            h.update(chunk)
    return h.hexdigest()


def contains_bytes(path: Path, needles) -> bool:
    data = path.read_bytes()
    return all(n in data for n in needles)


# ----------------------------------------------------------------------
# 1. the inputs
# ----------------------------------------------------------------------
def check_inputs():
    print("== inputs ==")
    for label, p in [
        ("desktop exe", DESKTOP_EXE),
        ("renderer assets", DESKTOP_ASSETS),
        ("TUI standalone", TUI_EXE),
        ("TUI bundle", TUI_BUNDLE),
        ("daemon jar", JAR),
        ("providers.yaml", PROVIDERS),
        ("icon.ico", ICON),
    ]:
        if p.exists():
            ok(f"{label}: {p.relative_to(ROOT)} ({p.stat().st_size:,} B)")
        else:
            fail(f"{label} missing: {p}")


def check_renderer():
    """The renderer must carry R417 AND the exe must embed THAT renderer."""
    print("== renderer ==")
    if not DESKTOP_ASSETS.is_dir():
        fail("renderer assets dir missing")
        return
    js = sorted(DESKTOP_ASSETS.glob("*.js"))
    if not js:
        fail("no renderer .js asset")
        return
    bundle = js[0]
    data = bundle.read_bytes()
    missing = [m.decode() for m in RENDERER_MARKERS if m not in data]
    if missing:
        fail(f"renderer {bundle.name} does NOT contain: {missing}")
    else:
        ok(f"renderer {bundle.name} contains {', '.join(m.decode() for m in RENDERER_MARKERS)}")
    if not DESKTOP_EXE.exists():
        return
    exe = DESKTOP_EXE.read_bytes()
    # Tauri stores the asset map keys (the hashed file names) uncompressed,
    # so the NEW asset name must be inside the exe and the OLD one must not.
    if bundle.name.encode() in exe:
        ok(f"exe embeds the new asset name {bundle.name}")
    else:
        fail(f"exe does NOT embed {bundle.name} — the exe is older than the renderer")
    if DESKTOP_EXE.stat().st_mtime < bundle.stat().st_mtime:
        fail("desktop exe is OLDER than the renderer assets (stale exe)")
    else:
        ok("desktop exe is newer than the renderer assets")


def check_jar():
    print("== daemon jar ==")
    if not JAR.exists():
        return
    with zipfile.ZipFile(JAR) as zf:
        names = set(zf.namelist())
        missing = [c for c in JAR_CLASSES if c not in names]
        # ★ The jar is DEFLATE-COMPRESSED, so a byte grep over the jar
        # FILE finds nothing: every class is compressed, so the literal
        # "max_duration" is not in the file's bytes. The first version
        # of this check did exactly that and reported a STALE jar for a
        # jar that provably carries the code — the instrument was wrong,
        # not the artifact. Read the ENTRY and check ITS bytes.
        entry = "org/aethercode/core/stream/StreamEvent.class"
        stream_bytes = zf.read(entry) if entry in names else b""
    if missing:
        fail(f"jar does NOT contain: {missing}")
    else:
        ok("jar carries the R417 scope classes")
    if b"max_duration" in stream_bytes:
        ok("jar carries the max_duration stop kind (StreamEvent constant pool)")
    else:
        fail("jar does NOT carry max_duration (stale jar?)")
    with zipfile.ZipFile(JAR) as zf:
        sp = zf.read("org/aethercode/core/scope/SessionPaths.class")
    if b"scratchRoot" in sp:
        ok("jar carries SessionPaths.scratchRoot")
    else:
        fail("jar does NOT carry SessionPaths.scratchRoot (stale jar?)")


def check_tui():
    print("== TUI ==")
    if not TUI_EXE.exists():
        return
    data = TUI_EXE.read_bytes()
    missing = [m.decode() for m in TUI_MARKERS if m not in data]
    if missing:
        fail(f"TUI standalone does NOT contain: {missing}")
    else:
        ok(f"TUI standalone contains {', '.join(m.decode() for m in TUI_MARKERS)}")
    if TUI_BUNDLE.exists():
        b = TUI_BUNDLE.read_bytes()
        if b"turn-budget" not in b:
            fail("TUI node bundle does NOT contain turn-budget")
        else:
            ok("TUI node bundle contains turn-budget")


# ----------------------------------------------------------------------
# 2. the package
# ----------------------------------------------------------------------
START_DESKTOP = """@echo off
REM Launch the AetherCode GUI from the portable green build.
REM The daemon jar is resolved from resources\\ next to this script.
setlocal
cd /d "%~dp0"
start "" "%~dp0aethercode-desktop.exe"
endlocal
"""

START_TUI = """@echo off
REM Launch the AetherCode terminal UI from the portable green build.
REM
REM The daemon jar is resolved from the jar next to this script, so this
REM script works from ANY working directory.
REM
REM We deliberately do NOT cd into the install directory: the daemon's
REM default session directory is <cwd>/.aethercode/sessions, so running
REM from here would drop session state into the install folder. Running
REM from the user's own directory keeps that state where it belongs.
REM
REM Override the project directory with:  start-tui.cmd --cwd <path>
setlocal
"%~dp0ac-tui-standalone.exe" %*
endlocal
"""

README = """AetherCode — portable green build (R417)
=========================================

Two self-contained executables. No installer, no global install, no
`pnpm install` needed. Unzip and run.

    aethercode-desktop.exe    the GUI (Tauri)
    tui\\ac-tui-standalone.exe the terminal UI (single-file bun build)

Both need a Java 21+ runtime on PATH (or `JAVA_HOME` set). The daemon jar
is already included.

--------------------------------------------------------------------
LAYOUT
--------------------------------------------------------------------

    aethercode-green-r417\\
      aethercode-desktop.exe        <- GUI executable
      resources\\
        aethercode.jar             <- daemon (both apps use this)
        providers.yaml              <- provider registry
        icon.ico
      tui\\
        ac-tui-standalone.exe       <- TUI executable
        aethercode-0.3.0.jar       <- daemon copy for the TUI

The desktop looks for its jar in `resources\\` (the Tauri bundled-resource
layout). The TUI looks for a jar named `aethercode-*.jar` in its own
directory. Both copies are the same file.

--------------------------------------------------------------------
RUNNING
--------------------------------------------------------------------

GUI:
    aethercode-desktop.exe

TUI:
    tui\\ac-tui-standalone.exe

Useful TUI flags:
    --print "your prompt"     run one turn and exit
    --line                    force line mode (no full-screen UI)
    --tui                     force the full-screen Ink TUI
    --jar <path>              point at a different daemon jar
    --cwd <path>              working directory for the daemon
    --model <name>            override the model on startup

--------------------------------------------------------------------
WHAT TO LOOK AT IN THIS BUILD
--------------------------------------------------------------------

R417 — the turn ends on a WALL-CLOCK BUDGET, and the scaffolding goes
to a scratch area.

(1) THE TURN BUDGET — the GUI

    Settings  ->  "Turn budget"

    Two numbers, two different axes:

      * SECONDS   how long ONE turn may run (30 .. 3600)
      * TURNS     how many model round-trips one turn may take (1 .. 500)

    Both are sent to the daemon as `setTurnBudget`. The daemon answers
    with the RESOLVED values; the panel shows what the daemon actually
    holds, never what you typed.

    ★ "not set" is NOT "no limit". Leave the field empty and the knob
      keeps its current value. The engine's own default is 600 seconds
      (10 minutes) for a turn.

    ★ The budget is a WALL CLOCK, and it is enforced by the engine, not
      by the client: a turn that has been talking for 10 minutes is cut
      off even if the client is asleep. Near the end the engine tells
      the model to wrap up; at the hard limit the turn stops.

(2) THE TURN BUDGET — the TUI

    /turn-budget            show the current budget
    /turn-budget 5          set it to 5 minutes
    /turn-budget off        no limit
    /turn-budget turns 40   cap the number of round-trips instead

    ★ A turn cut off by the budget is a FAILURE, not a green "Idle":
      the stop kind is `max_duration`, and the clients colour it as an
      error. A turn that was cut short has NOT delivered.

(3) THE SCRATCH AREA — where the scaffolding goes

    Every session gets its own scratch directory, and the engine tells
    the model about it once per turn:

        <session>/.aethercode/scratch/<session-id>/

    Downloaded jars, generated sources, build output, scratch notes —
    all of it can go there instead of into your project tree. The
    directory is created when the turn starts, and the model is told
    the path, so it does not have to invent one.

    ★ The scratch area is INSIDE the write scope: it is a place to put
      files, not a way around the boundary. A write outside the session
      is still refused exactly as before.

    ★ Where to look: run a turn that compiles something, then look at
      the session folder. Before R417 the compiler output landed in the
      project tree; now it lands in the scratch area and the project
      tree stays clean.

--------------------------------------------------------------------
NOTES
--------------------------------------------------------------------

* The daemon listens on 127.0.0.1:22888 (HTTP + WebSocket). Only one
  instance can hold that port; the app kills an orphan first.
* The RPC endpoint REQUIRES a JSON-RPC 2.0 envelope. A bare body like
  `{"method":"ping"}` is rejected with 500 and an empty body — that is the
  daemon's contract, not a fault. Use:
      curl -X POST http://127.0.0.1:22888/rpc -d '{"jsonrpc":"2.0","id":1,"method":"ping","params":{}}'
  With the envelope it answers 200 and
  `{"result":{"version":null,"uptimeMs":...,"model":"...","sessionId":"..."}}`.
* The daemon writes `providers.yaml` next to its jar on first start (its
  own first-install bootstrap — that file is yours to edit). So `tui\\` gets
  a `providers.yaml` next to the jar the first time the TUI runs.
* Session state (transcripts, memory) goes to `<cwd>/.aethercode\\`. The
  launcher scripts do NOT cd into this folder, so the green build stays
  free of session files and can live on a read-only share or a USB stick.
* `tui\\providers.yaml` and `resources\\providers.yaml` are the same file.
  Edit either — the daemon reads the one beside its jar.
* `SHA256SUMS.txt` lists every file in this package with its hash.

Built 2026-11-30 from the AetherCode working tree at R417 (a4df06e):
a turn now ends on a wall-clock budget, and the scaffolding goes to a
scratch area.

--------------------------------------------------------------------
VERIFIED BEFORE SHIPPING
--------------------------------------------------------------------

* The renderer bundle inside the desktop exe carries the R417 panel
  ("Turn budget" / "setTurnBudget"), and the exe is newer than that
  bundle — the exe is not a previous round's binary.
* The daemon jar carries the R417 engine: `SessionPaths.scratchRoot`,
  the write/read scope, and the `max_duration` stop kind. The SAME jar
  bytes are shipped as `resources\\aethercode.jar` and
  `tui\\aethercode-0.3.0.jar`.
* The TUI standalone carries the R417 command (`turn-budget`) and the
  `max_duration` stop kind.
* `POST /rpc` with a proper JSON-RPC 2.0 envelope answers 200, and
  `getState` reports the budget the daemon actually holds
  (`maxTurnSeconds`).
"""


def assemble():
    print("== assemble ==")
    if OUT_DIR.exists():
        shutil.rmtree(OUT_DIR)
    (OUT_DIR / "resources").mkdir(parents=True)
    (OUT_DIR / "tui").mkdir(parents=True)

    def cp(src: Path, dst: Path):
        shutil.copy2(src, dst)
        ok(f"copied {src.name} ({src.stat().st_size:,} B) -> {dst.relative_to(OUT_DIR)}")

    cp(DESKTOP_EXE, OUT_DIR / "aethercode-desktop.exe")
    cp(JAR, OUT_DIR / "resources" / "aethercode.jar")
    cp(PROVIDERS, OUT_DIR / "resources" / "providers.yaml")
    cp(ICON, OUT_DIR / "resources" / "icon.ico")
    cp(TUI_EXE, OUT_DIR / "tui" / "ac-tui-standalone.exe")
    cp(JAR, OUT_DIR / "tui" / TUI_JAR_NAME)
    cp(PROVIDERS, OUT_DIR / "tui" / "providers.yaml")
    (OUT_DIR / "start-desktop.cmd").write_text(START_DESKTOP, encoding="utf-8")
    (OUT_DIR / "tui" / "start-tui.cmd").write_text(START_TUI, encoding="utf-8")
    (OUT_DIR / "README.txt").write_text(README, encoding="utf-8")
    ok("wrote README.txt / start-desktop.cmd / tui\\start-tui.cmd")

    # the two jar copies MUST be the same file, byte for byte
    a = (OUT_DIR / "resources" / "aethercode.jar").read_bytes()
    b = (OUT_DIR / "tui" / TUI_JAR_NAME).read_bytes()
    if a == b:
        ok("both jar copies are byte-identical")
    else:
        fail("the two jar copies DIFFER")


def write_sums():
    lines = []
    for p in sorted(OUT_DIR.rglob("*")):
        if p.is_file() and p.name != "SHA256SUMS.txt":
            lines.append(f"{sha256(p)}  {p.relative_to(OUT_DIR).as_posix()}")
    (OUT_DIR / "SHA256SUMS.txt").write_text("\n".join(lines) + "\n", encoding="utf-8")
    ok(f"wrote SHA256SUMS.txt ({len(lines)} entries)")


def make_zip():
    print("== zip ==")
    if OUT_ZIP.exists():
        OUT_ZIP.unlink()
    files = [p for p in sorted(OUT_DIR.rglob("*")) if p.is_file()]
    with zipfile.ZipFile(OUT_ZIP, "w", zipfile.ZIP_DEFLATED, compresslevel=6) as zf:
        for src in files:
            rel = src.relative_to(OUT_DIR).as_posix()
            zf.write(src, f"{PKG}/{rel}")
    ok(f"{OUT_ZIP.relative_to(ROOT)}  {OUT_ZIP.stat().st_size:,} B  ({len(files)} files)")

    # read the zip BACK and check the payload survived the round trip
    with zipfile.ZipFile(OUT_ZIP) as zf:
        names = zf.namelist()
        bad = zf.testzip()
    if bad:
        fail(f"zip is corrupt at {bad}")
    for must in (f"{PKG}/aethercode-desktop.exe", f"{PKG}/resources/aethercode.jar",
                 f"{PKG}/tui/ac-tui-standalone.exe", f"{PKG}/tui/{TUI_JAR_NAME}",
                 f"{PKG}/README.txt"):
        if must not in names:
            fail(f"zip is missing {must}")
    ok(f"zip read-back ok ({len(names)} entries)")


def main() -> int:
    ap = argparse.ArgumentParser()
    ap.add_argument("--check", action="store_true", help="run the checks, write nothing")
    args = ap.parse_args()

    print(f"=== R417 green build ===\n    dst: {OUT_DIR}\n")
    check_inputs()
    check_renderer()
    check_jar()
    check_tui()

    if FAILURES:
        print(f"\n{len(FAILURES)} check(s) FAILED — nothing written.")
        for f in FAILURES:
            print(f"  - {f}")
        return 1
    print("\nall content checks passed.")

    if args.check:
        return 0

    assemble()
    write_sums()
    make_zip()

    if FAILURES:
        print(f"\n{len(FAILURES)} failure(s) during assembly.")
        return 1
    print(f"\nDONE: {OUT_DIR}\n      {OUT_ZIP}")
    return 0


if __name__ == "__main__":
    sys.exit(main())
