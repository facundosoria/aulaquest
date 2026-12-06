import type { BuildOutcome, TestSummary } from '@tpi/contracts';
import type { BuildObserver, MavenBuildObserverInput } from './build-classification';
import { stripAnsiColors, type TestSummaryParser } from './test-summary';

/** English VSTest console totals. Informational student output, never grading evidence. */
export function createDotnetSummaryParser(): TestSummaryParser {
  let pending = '';
  let last: TestSummary | undefined;
  function scan(raw: string): void {
    const match =
      /^(?:Passed!|Failed!|Skipped!)\s+- Failed:\s*(\d+), Passed:\s*(\d+), Skipped:\s*(\d+), Total:\s*(\d+)\b/.exec(
        stripAnsiColors(raw).trim(),
      );
    if (match === null) return;
    const [failed, passed, skipped, total] = match.slice(1).map(Number);
    if (
      failed === undefined ||
      passed === undefined ||
      skipped === undefined ||
      total === undefined
    )
      return;
    if (
      ![failed, passed, skipped, total].every(Number.isSafeInteger) ||
      total <= 0 ||
      failed + passed + skipped !== total
    )
      return;
    last = { passed, failed, skipped };
  }
  return {
    push(text) {
      const lines = (pending + text).split(/\r?\n/);
      pending = lines.pop() ?? '';
      if (pending.length > 4096) pending = '';
      for (const line of lines) scan(line);
    },
    summary() {
      scan(pending);
      pending = '';
      return last;
    },
  };
}

/** .NET compiler/restore failures, kept distinct from failed assertions and engine failures. */
export function createDotnetBuildObserver(): BuildObserver {
  let pending = '';
  let compileError = false;
  let dependencyError = false;
  function scan(raw: string): void {
    const line = stripAnsiColors(raw);
    if (/\berror CS\d{4}\b/.test(line)) compileError = true;
    if (/\berror NU\d{4}\b/.test(line)) dependencyError = true;
  }
  function classify(input: MavenBuildObserverInput): BuildOutcome {
    if (input.terminatedBy !== 'EXIT') return input.terminatedBy;
    if (dependencyError) return 'DEPENDENCY';
    if (compileError) return 'COMPILE_ERROR';
    if ((input.testSummary?.failed ?? 0) > 0) return 'TEST_FAILED';
    if (input.exitCode === 0) return 'SUCCESS';
    return 'UNKNOWN';
  }
  return {
    push(text) {
      const lines = (pending + text).split(/\r?\n/);
      pending = lines.pop() ?? '';
      if (pending.length > 4096) pending = '';
      for (const line of lines) scan(line);
    },
    observation(input) {
      scan(pending);
      pending = '';
      const evidence = dependencyError
        ? ['DEPENDENCY_FAILURE']
        : compileError
          ? ['COMPILATION_ERROR']
          : ['NO_MARKERS'];
      return { outcome: classify(input), evidence };
    },
  };
}
