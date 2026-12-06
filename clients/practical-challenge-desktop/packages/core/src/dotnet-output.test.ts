import { describe, expect, it } from 'vitest';
import { createDotnetBuildObserver, createDotnetSummaryParser } from './dotnet-output';

describe('.NET output', () => {
  it.each([
    ['Passed! - Failed: 0, Passed: 1, Skipped: 0, Total: 1', { passed: 1, failed: 0, skipped: 0 }],
    ['Failed! - Failed: 1, Passed: 0, Skipped: 0, Total: 1', { passed: 0, failed: 1, skipped: 0 }],
  ])('preserves existing totals for %s', (output, expected) => {
    const parser = createDotnetSummaryParser();
    parser.push(output);
    expect(parser.summary()).toEqual(expected);
  });

  it.each(['\n', '\r\n', ''])('reads all-skipped VSTest totals with terminator %j', (ending) => {
    const parser = createDotnetSummaryParser();
    parser.push(`Skipped! - Failed: 0, Passed: 0, Skipped: 1, Total: 1${ending}`);
    expect(parser.summary()).toEqual({ passed: 0, failed: 0, skipped: 1 });
  });

  it('reads all-skipped totals at every chunk boundary including ANSI colours', () => {
    const output = '\u001b[33mSkipped! - Failed: 0, Passed: 0, Skipped: 1, Total: 1\u001b[0m\r\n';
    for (let split = 1; split < output.length; split += 1) {
      const parser = createDotnetSummaryParser();
      parser.push(output.slice(0, split));
      parser.push(output.slice(split));
      expect(parser.summary(), `split at ${split}`).toEqual({ passed: 0, failed: 0, skipped: 1 });
    }
  });

  it('still rejects zero tests and inconsistent totals with the skipped prefix', () => {
    const parser = createDotnetSummaryParser();
    parser.push('Skipped! - Failed: 0, Passed: 0, Skipped: 0, Total: 0\n');
    parser.push('Skipped! - Failed: 0, Passed: 0, Skipped: 2, Total: 1\n');
    expect(parser.summary()).toBeUndefined();
  });

  it('reads split VSTest totals and ignores Maven, zero tests and invalid totals', () => {
    const parser = createDotnetSummaryParser();
    parser.push('[INFO] Tests run: 1, Failures: 0, Errors: 0, Skipped: 0\n');
    parser.push('Passed! - Failed: 0, Passed: 0, Skipped: 0, Total: 0\n');
    parser.push('Passed! - Failed: 0, Passed: 2, Skipped: 0, Total: 1\n');
    parser.push('x'.repeat(10_000));
    expect(parser.summary()).toBeUndefined();
    parser.push('Failed! - Failed: 1, Pas');
    parser.push('sed: 2, Skipped: 1, Total: 4, Duration: 2 ms');
    expect(parser.summary()).toEqual({ passed: 2, failed: 1, skipped: 1 });
  });

  it.each([
    ['Solution.cs(4,41): error CS1525: Invalid expression term', 1, 'COMPILE_ERROR'],
    ['error NU1301: Unable to load the service index', 1, 'DEPENDENCY'],
    ['Build succeeded.', 0, 'SUCCESS'],
    ['No test is available.', 1, 'UNKNOWN'],
  ] as const)('classifies %s', (text, exitCode, expected) => {
    const observer = createDotnetBuildObserver();
    observer.push(text.slice(0, 12));
    observer.push(text.slice(12));
    expect(observer.observation({ exitCode, terminatedBy: 'EXIT' }).outcome).toBe(expected);
  });

  it('uses failed assertions and preserves termination causes', () => {
    const observer = createDotnetBuildObserver();
    observer.push('x'.repeat(10_000));
    observer.push('\nSolution.cs: error CS1525\n');
    for (const terminatedBy of ['TIMEOUT', 'OOM', 'CANCELLED', 'DAEMON_ERROR'] as const) {
      expect(observer.observation({ exitCode: 1, terminatedBy }).outcome).toBe(terminatedBy);
    }
    const tests = createDotnetBuildObserver();
    expect(
      tests.observation({
        exitCode: 1,
        terminatedBy: 'EXIT',
        testSummary: { passed: 0, failed: 1, skipped: 0 },
      }).outcome,
    ).toBe('TEST_FAILED');
  });
});
