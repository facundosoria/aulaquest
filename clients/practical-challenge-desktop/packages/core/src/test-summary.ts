import type { TestSummary } from '@tpi/contracts';

/** The Maven Surefire aggregate line: `[INFO] Tests run: 3, Failures: 1, Errors: 0, Skipped: 1`. */
const SUREFIRE_TOTAL =
  /^\[(?:INFO|WARNING|ERROR)\] Tests run: (\d+), Failures: (\d+), Errors: (\d+), Skipped: (\d+)\s*$/;

/** ANSI colour codes: ESC, `[`, digits and semicolons, `m`. Built from the code point on purpose. */
const ANSI_COLOR = new RegExp(`${String.fromCharCode(27)}\\[[0-9;]*m`, 'g');

/** Removes ANSI colour codes from one line of output. */
export const stripAnsiColors = (line: string): string => line.replace(ANSI_COLOR, '');

export interface TestSummaryParser {
  /** Feeds output text; lines may be split across calls. */
  push(text: string): void;
  /** The last aggregate summary seen, if any. */
  summary(): TestSummary | undefined;
}

/**
 * Extracts `passed`/`failed`/`skipped` from Maven Surefire output (RUN-014). Per-class lines carry a
 * `- in <Class>` suffix and never match, so only the final aggregate counts. Other toolchains
 * get their own extractor (`createVitestSummaryParser` for Node); without a match no summary is
 * reported.
 *
 * UNTRUSTED: the output is written by the student's own command, so the summary is shown for
 * convenience only. It must never feed a grade or any decision (a trusted source would be the
 * Surefire XML read by the app, a later unit).
 */
export function createSurefireSummaryParser(): TestSummaryParser {
  let pending = '';
  let last: TestSummary | undefined;

  function scan(line: string): void {
    const match = SUREFIRE_TOTAL.exec(line.replace(ANSI_COLOR, ''));
    if (match === null) return;
    const [, run, failures, errors, skipped] = match.map(Number);
    if (
      run === undefined ||
      failures === undefined ||
      errors === undefined ||
      skipped === undefined
    )
      return;
    last = {
      passed: Math.max(0, run - failures - errors - skipped),
      failed: failures + errors,
      skipped,
    };
  }

  return {
    push(text) {
      const lines = (pending + text).split(/\r?\n/);
      pending = lines.pop() ?? '';
      // A single enormous line is not a summary: do not let it grow without bound.
      if (pending.length > 4096) pending = '';
      for (const line of lines) scan(line);
    },
    summary() {
      if (pending !== '') {
        scan(pending);
        pending = '';
      }
      return last;
    },
  };
}

/**
 * The count block of the Vitest default reporter, which `vitest run` prints last when it is not a
 * terminal: `      Tests  1 failed | 6 passed | 1 skipped | 1 todo (9)`. The label is `Tests` followed by
 * spaces, so `Test Files  ...` (per file) and Jest's `Tests:  ...` never match.
 */
const VITEST_TESTS_LINE = /^\s*Tests\s+(.+?)\s+\(\d+\)\s*$/;
const VITEST_COUNT = /^(\d+) ([a-z]+)$/;

/**
 * Extracts `passed`/`failed`/`skipped` from the Vitest default reporter (RUN-014). `todo` tests were
 * never run, so they count as skipped. A run that collected no tests prints `Tests  no tests` and
 * reports nothing. The template must run `vitest run` with the default reporter: a custom reporter
 * in the Vitest config changes the output and no summary is then reported (the `json` reporter also
 * writes its file into the workspace, so it is not a contract either).
 *
 * UNTRUSTED, like the Surefire one: the output is written by the student's own command.
 */
export function createVitestSummaryParser(): TestSummaryParser {
  let pending = '';
  let last: TestSummary | undefined;

  function scan(line: string): void {
    const block = VITEST_TESTS_LINE.exec(stripAnsiColors(line))?.[1];
    if (block === undefined) return;
    const counts = { passed: 0, failed: 0, skipped: 0 };
    let understood = false;
    for (const part of block.split(' | ')) {
      const count = VITEST_COUNT.exec(part);
      if (count === null) continue;
      const value = Number(count[1]);
      if (count[2] === 'passed') counts.passed += value;
      else if (count[2] === 'failed') counts.failed += value;
      else if (count[2] === 'skipped' || count[2] === 'todo') counts.skipped += value;
      else continue;
      understood = true;
    }
    if (understood) last = counts;
  }

  return {
    push(text) {
      const lines = (pending + text).split(/\r?\n/);
      pending = lines.pop() ?? '';
      // A single enormous line is not a summary: do not let it grow without bound.
      if (pending.length > 4096) pending = '';
      for (const line of lines) scan(line);
    },
    summary() {
      if (pending !== '') {
        scan(pending);
        pending = '';
      }
      return last;
    },
  };
}
