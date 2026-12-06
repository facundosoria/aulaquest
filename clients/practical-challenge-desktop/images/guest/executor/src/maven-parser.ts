import type { BuildObservation, BuildOutcome, TestSummary } from '@tpi/contracts';

const SUREFIRE_TEST_REGEX =
  /Tests run:\s*(\d+),\s*Failures:\s*(\d+),\s*Errors:\s*(\d+),\s*Skipped:\s*(\d+)/;

const MAVEN_PLUGIN_GOAL_REGEX = /---\s*(?:maven-)?([a-zA-Z0-9_-]+)-plugin:[^:]+:([a-zA-Z0-9_-]+)/;

/**
 * Extracts test totals (passed, failed, skipped) from Maven Surefire/Failsafe stdout chunks.
 */
export function parseTestSummary(lines: readonly string[]): TestSummary | undefined {
  let passed = 0;
  let failed = 0;
  let skipped = 0;
  let found = false;

  for (const line of lines) {
    const match = SUREFIRE_TEST_REGEX.exec(line);
    if (match) {
      found = true;
      const total = Number(match[1]);
      const failures = Number(match[2]);
      const errors = Number(match[3]);
      const skips = Number(match[4]);

      const failCount = failures + errors;
      const passCount = Math.max(0, total - failCount - skips);

      // If lines include the summary block, prefer the aggregated totals, otherwise accumulate
      if (line.includes('Results:') || line.includes('Total tests run:')) {
        passed = passCount;
        failed = failCount;
        skipped = skips;
      } else {
        passed += passCount;
        failed += failCount;
        skipped += skips;
      }
    }
  }

  if (!found) return undefined;

  return {
    passed,
    failed,
    skipped,
  };
}

/**
 * Classifies a Maven build outcome and extracts relevant goal evidence.
 */
export function classifyBuildOutcome(
  lines: readonly string[],
  exitCode: number,
  cancelled: boolean = false,
): BuildObservation {
  if (cancelled) {
    return {
      outcome: 'CANCELLED',
      evidence: ['Job was cancelled by client'],
    };
  }

  let lastGoal: string | undefined;
  const evidence: string[] = [];
  let isBuildSuccess = false;
  let isCompileError = false;
  let isTestFailure = false;

  for (const rawLine of lines) {
    const line = rawLine.trim();

    // Check last goal
    const goalMatch = MAVEN_PLUGIN_GOAL_REGEX.exec(line);
    if (goalMatch && goalMatch[1] && goalMatch[2]) {
      lastGoal = `${goalMatch[1]}:${goalMatch[2]}`;
    }

    if (line.includes('BUILD SUCCESS')) {
      isBuildSuccess = true;
      evidence.push(line);
    } else if (
      line.includes('COMPILATION ERROR') ||
      line.includes('Compilation failure') ||
      line.includes('Compiling 0 source files') ||
      (line.includes('Failed to execute goal') && line.includes('compiler'))
    ) {
      isCompileError = true;
      if (evidence.length < 10) evidence.push(line);
    } else if (
      line.includes('There are test failures') ||
      (line.includes('Failed to execute goal') && line.includes('surefire'))
    ) {
      isTestFailure = true;
      if (evidence.length < 10) evidence.push(line);
    } else if (line.startsWith('[ERROR]')) {
      if (evidence.length < 10) evidence.push(line);
    }
  }

  let outcome: BuildOutcome = 'UNKNOWN';
  if (isBuildSuccess && exitCode === 0) {
    outcome = 'SUCCESS';
  } else if (isCompileError) {
    outcome = 'COMPILE_ERROR';
  } else if (isTestFailure) {
    outcome = 'TEST_FAILED';
  } else if (exitCode === 0) {
    outcome = 'SUCCESS';
  }

  if (evidence.length === 0 && lines.length > 0) {
    evidence.push(lines[lines.length - 1] ?? '');
  }

  return {
    outcome,
    ...(lastGoal !== undefined ? { lastGoal } : {}),
    evidence: evidence.slice(0, 10),
  };
}
