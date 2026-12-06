import { describe, expect, it } from 'vitest';
import { createSurefireSummaryParser, createVitestSummaryParser } from './test-summary';

// Captured from `vitest run` 5.0.3 in the node:22 toolchain (not a terminal), colours as printed.
const VITEST_PASSING = [
  '\n> hello-node@1.0.0 test\n> vitest run\n\n',
  '\u001b[1m\u001b[30m\u001b[46m RUN \u001b[49m\u001b[39m\u001b[22m \u001b[36mv5.0.3 \u001b[39m\u001b[90m/workspace\u001b[39m\n\n',
  ' \u001b[32m✓\u001b[39m src/greeter.test.ts \u001b[2m(\u001b[22m\u001b[2m2 tests\u001b[22m\u001b[2m)\u001b[22m\u001b[32m 4\u001b[2mms\u001b[22m\u001b[39m\n\n',
  '\u001b[2m Test Files \u001b[22m \u001b[1m\u001b[32m1 passed\u001b[39m\u001b[22m\u001b[90m (1)\u001b[39m\n',
  '\u001b[2m      Tests \u001b[22m \u001b[1m\u001b[32m2 passed\u001b[39m\u001b[22m\u001b[90m (2)\u001b[39m\n',
  '\u001b[2m   Start at \u001b[22m 04:40:51\n',
].join('');
const VITEST_MIXED = [
  ' FAIL  src/mix.test.ts > mix > bad\nAssertionError: expected 1 to be 2 // Object.is equality\n\n',
  ' Test Files  2 failed | 1 passed (3)\n',
  '      Tests  1 failed | 6 passed | 1 skipped | 1 todo (9)\n',
  '   Start at  04:41:03\n',
].join('');

describe('createSurefireSummaryParser', () => {
  it('reports the aggregate line and ignores per-class lines', () => {
    const parser = createSurefireSummaryParser();
    parser.push(
      '[INFO] Tests run: 2, Failures: 0, Errors: 0, Skipped: 0, Time elapsed: 0.1 s - in a.AppTest\n',
    );
    parser.push(
      '[INFO] Results:\n[INFO] \n[WARNING] Tests run: 5, Failures: 1, Errors: 1, Skipped: 1\n',
    );
    expect(parser.summary()).toEqual({ passed: 2, failed: 2, skipped: 1 });
  });

  it('handles lines split across chunks, colours and a missing trailing newline', () => {
    const parser = createSurefireSummaryParser();
    parser.push('\u001b[1;34m[INFO]\u001b[m Tests run: 3, Fail');
    parser.push('ures: 0, Errors: 0, Skipped: 0');
    expect(parser.summary()).toEqual({ passed: 3, failed: 0, skipped: 0 });
  });

  it('reports nothing when there is no summary', () => {
    const parser = createSurefireSummaryParser();
    parser.push('hello\nworld\n');
    parser.push('x'.repeat(10_000));
    expect(parser.summary()).toBeUndefined();
  });

  it('ignores Vitest output (the Maven path is not shared with the Node one)', () => {
    const parser = createSurefireSummaryParser();
    parser.push(VITEST_MIXED);
    expect(parser.summary()).toBeUndefined();
  });
});

describe('createVitestSummaryParser', () => {
  it('reads the count block of the default reporter, with its colours', () => {
    const parser = createVitestSummaryParser();
    parser.push(VITEST_PASSING);
    expect(parser.summary()).toEqual({ passed: 2, failed: 0, skipped: 0 });
  });

  it('counts failed, skipped and todo tests (todo never ran, so it is skipped)', () => {
    const parser = createVitestSummaryParser();
    parser.push(VITEST_MIXED);
    expect(parser.summary()).toEqual({ passed: 6, failed: 1, skipped: 2 });
  });

  it('accepts a block with only some of the counts', () => {
    const parser = createVitestSummaryParser();
    parser.push('      Tests  3 failed (3)\n');
    expect(parser.summary()).toEqual({ passed: 0, failed: 3, skipped: 0 });
  });

  it('handles lines split across chunks and a missing trailing newline', () => {
    const parser = createVitestSummaryParser();
    parser.push('      Tests  1 fail');
    parser.push('ed | 4 passed (5)');
    expect(parser.summary()).toEqual({ passed: 4, failed: 1, skipped: 0 });
  });

  it('keeps the last block when the command runs Vitest more than once', () => {
    const parser = createVitestSummaryParser();
    parser.push('      Tests  1 failed (1)\n      Tests  1 passed (1)\n');
    expect(parser.summary()).toEqual({ passed: 1, failed: 0, skipped: 0 });
  });

  it('ignores the per-file block, Jest style lines, a run without tests and plain output', () => {
    const parser = createVitestSummaryParser();
    parser.push(' Test Files  2 failed | 1 passed (3)\n');
    parser.push('Tests:       1 failed, 2 passed, 3 total\n');
    parser.push('      Tests  no tests\n');
    parser.push('Tests  are great (2)\n');
    parser.push('x'.repeat(10_000));
    expect(parser.summary()).toBeUndefined();
  });

  it('ignores the Maven aggregate line', () => {
    const parser = createVitestSummaryParser();
    parser.push('[INFO] Tests run: 3, Failures: 0, Errors: 0, Skipped: 0\n');
    expect(parser.summary()).toBeUndefined();
  });
});
