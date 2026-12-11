// Copyright (c) 2026 maijun
//
// Permission is hereby granted, free of charge, to any person obtaining a copy
// of this software and associated documentation files (the "Software"), to deal
// in the Software without restriction, including without limitation the rights
// to use, copy, modify, merge, publish, distribute, sublicense, and/or sell
// copies of the Software, and to permit persons to whom the Software is
// furnished to do so, subject to the following conditions:
//
// The above copyright notice and this permission notice shall be included in all
// copies or substantial portions of the Software.
//
// THE SOFTWARE IS PROVIDED "AS IS", WITHOUT WARRANTY OF ANY KIND, EXPRESS OR
// IMPLIED, INCLUDING BUT NOT LIMITED TO THE WARRANTIES OF MERCHANTABILITY,
// FITNESS FOR A PARTICULAR PURPOSE AND NONINFRINGEMENT. IN NO EVENT SHALL THE
// AUTHORS OR COPYRIGHT HOLDERS BE LIABLE FOR ANY CLAIM, DAMAGES OR OTHER
// LIABILITY, WHETHER IN AN ACTION OF CONTRACT, TORT OR OTHERWISE, ARISING FROM,
// OUT OF OR IN CONNECTION WITH THE SOFTWARE OR THE USE OR OTHER DEALINGS IN THE
// SOFTWARE.

// R506 - the checkpoint preview's reason is a CODE, and the TUI names it.
//
// ## What was missing
//
// The daemon used to send the reason a preview could not be computed as
// an English SENTENCE ("not restorable"). The TUI printed that sentence
// inside its own, so the TUI looked fine - but the DESKTOP, whose
// interface is Chinese, dropped the same sentence inside a Chinese one
// and the user read 不知道（not restorable）.
//
// The reason is a fact about the file; the wording belongs to whoever
// shows it. The daemon now sends a CODE (`noteStatus`) plus its
// parameter (`noteDetail`), and each renderer says what the code is
// called in its own language.
//
// ## The TUI's half of the story
//
// The TUI had a second copy of the answer: `previewFileLine` answered
// "not restorable" for EVERY unknown preview - a guess, because the file
// might have been gone, or unreadable, or a link. That literal is gone,
// and an absent code now says "unknown" with no reason at all.
//
// ## What this gate pins
//
//   * the codes are read off the wire, by their new names;
//   * each code has wording;
//   * an unknown code is carried up VERBATIM;
//   * an absent code invents nothing;
//   * the hand-written fallback copy is gone;
//   * the daemon publishes the codes, and the desktop names them too.

import { test } from "node:test";
import assert from "node:assert/strict";
import { readFileSync, readdirSync } from "node:fs";
import { dirname, join } from "node:path";
import { fileURLToPath } from "node:url";
import { codeOf } from "./strip-comments.mjs";
import { loadTsModule } from "./load-ts-module.mjs";

const here = dirname(fileURLToPath(import.meta.url));
const root = join(here, "..", "..");
const repo = join(root, "..");

const notes = await loadTsModule(root, "src/checkpointNotes.ts");
const preview = await loadTsModule(root, "src/checkpointPreview.ts");
const { previewNoteText, PREVIEW_NOTE_STATUS, PREVIEW_LINK_KIND } = notes;
const { previewFileLine, checkpointPreviewOf } = preview;

const notesSrc = readFileSync(join(root, "src", "checkpointNotes.ts"), "utf-8");
const previewSrc = readFileSync(join(root, "src", "checkpointPreview.ts"), "utf-8");
const menuSrc = readFileSync(join(root, "src", "components", "CheckpointMenu.tsx"), "utf-8");

const methodsPath = join(
  repo,
  "aethercode",
  "aethercode-protocol",
  "src",
  "main",
  "java",
  "org",
  "aethercode",
  "protocol",
  "methods",
  "AetherCodeMethods.java",
);
const methodsSrc = readFileSync(methodsPath, "utf-8");

const desktopMenuSrc = readFileSync(
  join(repo, "aethercode-desktop", "src", "components", "CheckpointMenu.tsx"),
  "utf-8",
);
const desktopNotesSrc = readFileSync(
  join(repo, "aethercode-desktop", "src", "lib", "checkpointNotes.ts"),
  "utf-8",
);

/* ================================================================== *
 * 1. The codes are read off the wire, by their new names.
 * ================================================================== */

test("the preview reads the reason CODE off the wire", () => {
  const p = checkpointPreviewOf({
    preview: [
      {
        name: "blob.bin",
        linesNow: -1,
        linesDelta: -1,
        created: false,
        known: false,
        noteStatus: "not_restorable",
        noteDetail: null,
      },
    ],
  });
  assert.equal(p.files[0].noteStatus, "not_restorable");
  assert.equal(p.files[0].noteDetail, null);
});

test("the reason's PARAMETER travels beside the code", () => {
  const p = checkpointPreviewOf({
    preview: [
      {
        name: "link.txt",
        linesNow: -1,
        linesDelta: -1,
        created: false,
        known: false,
        noteStatus: "skipped_link",
        noteDetail: "symlink",
      },
    ],
  });
  assert.equal(p.files[0].noteStatus, "skipped_link");
  assert.equal(p.files[0].noteDetail, "symlink");
});

/* ================================================================== *
 * 2. The wording, and the one rule that matters most.
 * ================================================================== */

test("each code has wording", () => {
  assert.equal(previewNoteText(PREVIEW_NOTE_STATUS.ALREADY_GONE), "already gone");
  assert.equal(previewNoteText(PREVIEW_NOTE_STATUS.UNREADABLE), "cannot be read");
  assert.match(previewNoteText(PREVIEW_NOTE_STATUS.NOT_RESTORABLE), /binary/);
  assert.match(
    previewNoteText(PREVIEW_NOTE_STATUS.SKIPPED_LINK, PREVIEW_LINK_KIND.SYMLINK),
    /symbolic link/,
  );
  assert.match(
    previewNoteText(PREVIEW_NOTE_STATUS.SKIPPED_LINK, PREVIEW_LINK_KIND.HARDLINK),
    /hard link/,
  );
});

test("an UNKNOWN code is carried up verbatim - it is never guessed", () => {
  const text = previewNoteText("future_reason");
  assert.ok(text.includes("future_reason"), "the unknown code must be shown: " + text);
  assert.ok(text.includes("unknown"), "and it must say it is unknown: " + text);
  assert.notEqual(text, previewNoteText(PREVIEW_NOTE_STATUS.ALREADY_GONE));
});

test("an ABSENT code invents nothing", () => {
  assert.equal(previewNoteText(null, null), null);
  assert.equal(previewNoteText(undefined, undefined), null);
});

/* ================================================================== *
 * 3. The line the user reads.
 * ================================================================== */

test("an unknown preview with a code shows the reason", () => {
  const line = previewFileLine({
    name: "blob.bin",
    linesNow: -1,
    linesDelta: -1,
    created: false,
    known: false,
    noteStatus: "not_restorable",
    noteDetail: null,
  });
  assert.ok(line.includes("unknown"), line);
  assert.ok(line.includes("binary"), line);
});

test("an unknown preview with NO code says 'unknown' and invents no reason", () => {
  // The old line answered "not restorable" for every unknown preview -
  // a guess, because the file might have been gone, or unreadable, or a
  // link. An absent code means "I do not know why", not "binary".
  const line = previewFileLine({
    name: "blob.bin",
    linesNow: -1,
    linesDelta: -1,
    created: false,
    known: false,
  });
  assert.ok(line.includes("unknown"), line);
  assert.ok(!line.includes("not restorable"), "the guess must be gone: " + line);
});

/* ================================================================== *
 * 4. The copies that used to be there.
 * ================================================================== */

test("the hand-written fallback copy is gone from the whole TUI", () => {
  const srcDir = join(root, "src");
  const offenders = [];
  const walk = (dir) => {
    for (const entry of readdirSync(dir, { withFileTypes: true })) {
      const full = join(dir, entry.name);
      if (entry.isDirectory()) walk(full);
      else if (/\.(ts|tsx)$/.test(entry.name)) {
        // ★ THE COMMENTS ARE NOT CODE ★ this file's own doc comment
        // explains the old sentence, and a scan that reads comments
        // would fire on the explanation of the fix.
        const text = codeOf(readFileSync(full, "utf-8"), entry.name);
        if (text.includes("not restorable")) offenders.push(full);
      }
    }
  };
  walk(srcDir);
  assert.deepEqual(
    offenders,
    [],
    "the daemon's old sentence must not survive anywhere in the TUI: " + offenders.join(", "),
  );
});

test("the preview module does not read the old `note` field", () => {
  assert.ok(
    !/fr\.note\b/.test(previewSrc),
    "the preview must read the reason code, not the sentence the daemon used to send",
  );
  assert.ok(previewSrc.includes("fr.noteStatus"), "the preview must read the code");
});

/* ================================================================== *
 * 5. The daemon publishes the codes; the desktop names them too.
 * ================================================================== */

test("the daemon publishes the reason as a code, beside its parameter", () => {
  assert.ok(methodsSrc.includes('pm.put("noteStatus"'), "the wire must carry the code");
  assert.ok(methodsSrc.includes('pm.put("noteDetail"'), "the wire must carry the parameter");
  assert.ok(
    !methodsSrc.includes('pm.put("note"'),
    "the wire must not carry a sentence nobody can translate",
  );
});

test("the desktop names the same codes", () => {
  assert.ok(desktopNotesSrc.includes("skipped_link"));
  assert.ok(desktopNotesSrc.includes("not_restorable"));
  assert.ok(
    desktopMenuSrc.includes("previewNoteText("),
    "the desktop must build its wording from the code",
  );
  assert.ok(!/f\.note\b/.test(desktopMenuSrc), "the desktop must not read the old `note` field");
});

test("the TUI's leaf module is the one that owns the wording", () => {
  // The Ink panel and the line-mode renderer both read the preview leaf
  // module; the wording lives there so the two cannot disagree.
  assert.ok(menuSrc.includes('from "../checkpointPreview.js"'));
  assert.ok(previewSrc.includes('from "./checkpointNotes.js"'));
  assert.ok(notesSrc.includes("export function previewNoteText"));
});
