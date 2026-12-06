import type { BuildObservation, BuildOutcome, RunTermination, TestSummary } from '@tpi/contracts';
import { stripAnsiColors } from './test-summary';

/** `[INFO] --- compiler:3.13.0:testCompile (default-testCompile) @ module ---` */
const MOJO = /^\[INFO\] --- ([^\s(]+) \([^)]*\) @ /;
const NOTHING_TO_COMPILE = /^\[INFO\] Nothing to compile/;
const COMPILATION_ERROR = /^\[ERROR\] COMPILATION ERROR/;
const DEPENDENCY_FAILURE =
  /^\[ERROR\] (?:Failed to execute goal[^\n]*(?:Could not resolve|Could not transfer|Non-resolvable|Could not find artifact)|Could not resolve dependencies|Could not transfer artifact|Non-resolvable parent POM|Plugin [^\n]+ not found)/;
const TEST_FAILURE =
  /^\[ERROR\] Tests run: \d+, Failures: [1-9]\d*, Errors: \d+|^\[ERROR\] Tests run: \d+, Failures: \d+, Errors: [1-9]\d*/;
const BUILD_FAILURE = /^\[ERROR\] BUILD FAILURE/;
const BUILD_SUCCESS = /^\[INFO\] BUILD SUCCESS/;

export interface MavenBuildObserverInput {
  readonly exitCode: number | null;
  readonly terminatedBy: RunTermination;
  readonly testSummary?: TestSummary;
}

export interface MavenBuildObserver {
  /** Scans output as it arrives; a marker split across chunks is matched once its line completes. */
  push(text: string): void;
  observation(input: MavenBuildObserverInput): BuildObservation;
}

/**
 * Observes Maven's own phase/plugin markers. `mvn test` also compiles, so a compilation error is
 * attributed to the goal that was running (compile vs testCompile) instead of treating every
 * non-zero exit as a compilation failure.
 */
export function createMavenBuildObserver(): MavenBuildObserver {
  let pending = '';
  let lastGoal: string | undefined;
  let compilationError: 'CODE' | 'TEST' | undefined;
  let sawNothingToCompile = false;
  let sawDependency = false;
  let sawTestFailure = false;
  let sawBuildSuccess = false;
  let sawBuildFailure = false;

  const scan = (line: string): void => {
    const mojo = MOJO.exec(line);
    if (mojo !== null) {
      lastGoal = mojo[1];
      return;
    }
    if (NOTHING_TO_COMPILE.test(line)) {
      sawNothingToCompile = true;
      return;
    }
    if (COMPILATION_ERROR.test(line)) {
      compilationError ??= lastGoal?.endsWith(':testCompile') === true ? 'TEST' : 'CODE';
      return;
    }
    if (DEPENDENCY_FAILURE.test(line)) {
      sawDependency = true;
      return;
    }
    if (TEST_FAILURE.test(line)) {
      sawTestFailure = true;
      return;
    }
    if (BUILD_FAILURE.test(line)) {
      sawBuildFailure = true;
      return;
    }
    if (BUILD_SUCCESS.test(line)) {
      sawBuildSuccess = true;
    }
  };

  function classify(input: MavenBuildObserverInput): BuildOutcome {
    switch (input.terminatedBy) {
      case 'TIMEOUT':
        return 'TIMEOUT';
      case 'OOM':
        return 'OOM';
      case 'CANCELLED':
        return 'CANCELLED';
      case 'DAEMON_ERROR':
        return 'DAEMON_ERROR';
      default:
        break;
    }
    if (input.exitCode === 0) return sawNothingToCompile ? 'UP_TO_DATE' : 'SUCCESS';
    if (compilationError === 'TEST') return 'TEST_COMPILE_ERROR';
    if (compilationError === 'CODE') return 'COMPILE_ERROR';
    if (sawDependency) return 'DEPENDENCY';
    if (sawTestFailure || (input.testSummary?.failed ?? 0) > 0) return 'TEST_FAILED';
    return 'UNKNOWN';
  }

  return {
    push(text: string): void {
      pending += text;
      for (;;) {
        const newline = pending.indexOf('\n');
        if (newline < 0) break;
        scan(pending.slice(0, newline).trimEnd());
        pending = pending.slice(newline + 1);
      }
      // Keep only a bounded tail for a line that has not completed yet.
      if (pending.length > 4096) pending = pending.slice(-4096);
    },

    observation(input: MavenBuildObserverInput): BuildObservation {
      const evidence: string[] = [];
      const add = (id: string): void => {
        if (!evidence.includes(id) && evidence.length < 8) evidence.push(id);
      };
      if (compilationError !== undefined) {
        add(compilationError === 'TEST' ? 'TEST_COMPILATION_ERROR' : 'COMPILATION_ERROR');
      }
      if (sawDependency) add('DEPENDENCY_FAILURE');
      if (sawTestFailure) add('SUREFIRE_FAILURE');
      if (sawNothingToCompile) add('NOTHING_TO_COMPILE');
      if (sawBuildSuccess) add('BUILD_SUCCESS');
      if (sawBuildFailure) add('BUILD_FAILURE');
      const outcome = classify(input);
      if (evidence.length === 0) add(input.exitCode === 0 ? 'EXIT_ZERO' : 'NO_MARKERS');
      return {
        outcome,
        ...(lastGoal === undefined ? {} : { lastGoal }),
        evidence,
      };
    },
  };
}

/** Both toolchain families hand the runner the same observer: it holds one per run. */
export type BuildObserver = MavenBuildObserver;

/** `src/a.ts(3,5): error TS2322: ...` (plain) and `src/a.ts:3:5 - error TS2322: ...` (pretty). */
const TYPESCRIPT_ERROR = /\berror TS\d{4,5}\b/;
/**
 * `npm error code E404` (npm 7+ prints `npm error`, npm 6 and older `npm ERR!`). Registry and
 * network failures only: a script that exits non-zero is not a dependency problem. `E403` is what
 * the egress proxy answers for a host outside the allowlist.
 */
const NPM_DEPENDENCY_FAILURE =
  /^npm (?:ERR!|error) code (?:E404|E403|ENOTFOUND|ETIMEDOUT|ECONNRESET|ECONNREFUSED|EAI_AGAIN|ETARGET)\b/;
/** `FAIL  src/a.test.ts > suite > test`, also printed for a test file that cannot be loaded. */
const VITEST_FAIL = /^\s*FAIL\s/;
/** `Test Files  1 failed | 2 passed (3)` and `Tests  1 failed | 6 passed (9)`. */
const VITEST_FAILED_COUNT = /^\s*(?:Test Files|Tests)\s+(?:.*\| )?[1-9]\d* failed\b/;

/**
 * The Node counterpart of `createMavenBuildObserver`: classifies `npm`/`npx` runs from what the tools
 * print, reusing the existing `BuildOutcome` values (TypeScript errors are `COMPILE_ERROR`, npm
 * registry failures `DEPENDENCY`, Vitest failures `TEST_FAILED`). There is no Maven goal to report,
 * so `lastGoal` is never set. A non-zero exit without any marker stays `UNKNOWN`.
 */
export function createNodeBuildObserver(): BuildObserver {
  let pending = '';
  let sawTypescriptError = false;
  let sawDependency = false;
  let sawTestFailure = false;

  const scan = (rawLine: string): void => {
    const line = stripAnsiColors(rawLine);
    if (NPM_DEPENDENCY_FAILURE.test(line)) sawDependency = true;
    else if (TYPESCRIPT_ERROR.test(line)) sawTypescriptError = true;
    else if (VITEST_FAIL.test(line) || VITEST_FAILED_COUNT.test(line)) sawTestFailure = true;
  };

  function classify(input: MavenBuildObserverInput): BuildOutcome {
    switch (input.terminatedBy) {
      case 'TIMEOUT':
        return 'TIMEOUT';
      case 'OOM':
        return 'OOM';
      case 'CANCELLED':
        return 'CANCELLED';
      case 'DAEMON_ERROR':
        return 'DAEMON_ERROR';
      default:
        break;
    }
    if (input.exitCode === 0) return 'SUCCESS';
    if (sawTypescriptError) return 'COMPILE_ERROR';
    if (sawDependency) return 'DEPENDENCY';
    if (sawTestFailure || (input.testSummary?.failed ?? 0) > 0) return 'TEST_FAILED';
    return 'UNKNOWN';
  }

  return {
    push(text: string): void {
      pending += text;
      for (;;) {
        const newline = pending.indexOf('\n');
        if (newline < 0) break;
        scan(pending.slice(0, newline).trimEnd());
        pending = pending.slice(newline + 1);
      }
      // Keep only a bounded tail for a line that has not completed yet.
      if (pending.length > 4096) pending = pending.slice(-4096);
    },

    observation(input: MavenBuildObserverInput): BuildObservation {
      // A last line without a newline (npm prints its code line with one, but a cut stream may not).
      if (pending.trim() !== '') {
        scan(pending.trimEnd());
        pending = '';
      }
      const evidence: string[] = [];
      if (sawTypescriptError) evidence.push('COMPILATION_ERROR');
      if (sawDependency) evidence.push('DEPENDENCY_FAILURE');
      if (sawTestFailure) evidence.push('VITEST_FAILURE');
      const outcome = classify(input);
      if (evidence.length === 0) evidence.push(input.exitCode === 0 ? 'EXIT_ZERO' : 'NO_MARKERS');
      return { outcome, evidence };
    },
  };
}
