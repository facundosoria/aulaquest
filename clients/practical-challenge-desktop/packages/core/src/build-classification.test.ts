import {
  createMavenBuildObserver,
  createNodeBuildObserver,
  type MavenBuildObserver,
} from './build-classification';

import { describe, expect, it } from 'vitest';

const COMPILE_MOJO = '[INFO] --- compiler:3.13.0:compile (default-compile) @ demo ---\n';
const TEST_COMPILE_MOJO =
  '[INFO] --- compiler:3.13.0:testCompile (default-testCompile) @ demo ---\n';
const SUREFIRE_MOJO = '[INFO] --- surefire:3.2.5:test (default-test) @ demo ---\n';
const BUILD_FAILURE = '[ERROR] BUILD FAILURE\n';

function observed(
  output: string,
  input: {
    exitCode: number | null;
    terminatedBy?: 'EXIT' | 'TIMEOUT' | 'OOM' | 'CANCELLED' | 'DAEMON_ERROR';
  },
  observer: MavenBuildObserver = createMavenBuildObserver(),
) {
  observer.push(output);
  return observer.observation({
    exitCode: input.exitCode,
    terminatedBy: input.terminatedBy ?? 'EXIT',
  });
}

describe('Maven build observer', () => {
  it('classifies a clean build as success and remembers the goal it reached', () => {
    const result = observed(`${COMPILE_MOJO}[INFO] BUILD SUCCESS\n`, { exitCode: 0 });

    expect(result.outcome).toBe('SUCCESS');
    expect(result.lastGoal).toBe('compiler:3.13.0:compile');
    expect(result.evidence).toEqual(['BUILD_SUCCESS']);
  });

  it('classifies a build with nothing to compile as up to date', () => {
    const result = observed(
      '[INFO] Nothing to compile - all classes are up to date\n[INFO] BUILD SUCCESS\n',
      { exitCode: 0 },
    );

    expect(result.outcome).toBe('UP_TO_DATE');
    expect(result.evidence).toEqual(['NOTHING_TO_COMPILE', 'BUILD_SUCCESS']);
  });

  it('separates a code compilation error from a test compilation error', () => {
    const code = observed(
      `${COMPILE_MOJO}[ERROR] COMPILATION ERROR :\n[ERROR] /proj/src/main/java/Main.java:[3,1] cannot find symbol\n${BUILD_FAILURE}`,
      { exitCode: 1 },
    );
    const test = observed(
      `${TEST_COMPILE_MOJO}[ERROR] COMPILATION ERROR :\n[ERROR] /proj/src/test/java/MainTest.java:[3,1] cannot find symbol\n${BUILD_FAILURE}`,
      { exitCode: 1 },
    );

    expect(code.outcome).toBe('COMPILE_ERROR');
    expect(code.evidence).toEqual(['COMPILATION_ERROR', 'BUILD_FAILURE']);
    expect(test.outcome).toBe('TEST_COMPILE_ERROR');
    expect(test.evidence).toEqual(['TEST_COMPILATION_ERROR', 'BUILD_FAILURE']);
  });

  it('classifies a failing test run as a test failure, not as a compilation error', () => {
    const result = observed(
      `${SUREFIRE_MOJO}[ERROR] Tests run: 2, Failures: 1, Errors: 0, Skipped: 0\n${BUILD_FAILURE}`,
      { exitCode: 1 },
    );

    expect(result.outcome).toBe('TEST_FAILED');
    expect(result.evidence).toEqual(['SUREFIRE_FAILURE', 'BUILD_FAILURE']);
  });

  it('falls back to the parsed test summary when surefire output is missing', () => {
    const observer = createMavenBuildObserver();
    observer.push('some output without markers\n');
    const result = observer.observation({
      exitCode: 1,
      terminatedBy: 'EXIT',
      testSummary: { passed: 0, failed: 2, skipped: 0 },
    });

    expect(result.outcome).toBe('TEST_FAILED');
  });

  it('keeps a compilation error above a later test failure in mvn test', () => {
    const result = observed(
      `${TEST_COMPILE_MOJO}[ERROR] COMPILATION ERROR :\n[ERROR] Tests run: 1, Failures: 1, Errors: 0, Skipped: 0\n${BUILD_FAILURE}`,
      { exitCode: 1 },
    );

    expect(result.outcome).toBe('TEST_COMPILE_ERROR');
  });

  it('classifies unresolved dependencies as a dependency problem', () => {
    const result = observed(
      `[ERROR] Failed to execute goal on project demo: Could not resolve dependencies for project demo:jar:1.0: The following artifacts could not be resolved\n${BUILD_FAILURE}`,
      { exitCode: 1 },
    );

    expect(result.outcome).toBe('DEPENDENCY');
    expect(result.evidence).toEqual(['DEPENDENCY_FAILURE', 'BUILD_FAILURE']);
  });

  it('says unknown instead of guessing when no marker explains a non-zero exit', () => {
    const result = observed('some output with no maven markers\n', { exitCode: 1 });

    expect(result.outcome).toBe('UNKNOWN');
    expect(result.evidence).toEqual(['NO_MARKERS']);
    expect(result.lastGoal).toBeUndefined();
  });

  it('classifies a zero exit without markers as success', () => {
    const result = observed('quiet output\n', { exitCode: 0 });

    expect(result.outcome).toBe('SUCCESS');
    expect(result.evidence).toEqual(['EXIT_ZERO']);
  });

  it.each([
    ['TIMEOUT', 'TIMEOUT'],
    ['OOM', 'OOM'],
    ['CANCELLED', 'CANCELLED'],
    ['DAEMON_ERROR', 'DAEMON_ERROR'],
  ] as const)(
    'reports %s from how the run ended, whatever the output said',
    (terminatedBy, outcome) => {
      const result = observed('[INFO] BUILD SUCCESS\n', { exitCode: null, terminatedBy });

      expect(result.outcome).toBe(outcome);
    },
  );

  it('matches a marker that arrives split across chunks', () => {
    const observer = createMavenBuildObserver();
    observer.push('[ERROR] COMPILA');
    observer.push('TION ERROR :\n');
    observer.push(BUILD_FAILURE);

    expect(observer.observation({ exitCode: 1, terminatedBy: 'EXIT' }).outcome).toBe(
      'COMPILE_ERROR',
    );
  });

  it('de-duplicates evidence and keeps it bounded', () => {
    const observer = createMavenBuildObserver();
    observer.push('[ERROR] COMPILATION ERROR :\n[ERROR] COMPILATION ERROR :\n');
    observer.push('[ERROR] COMPILATION ERROR :\n');

    const result = observer.observation({ exitCode: 1, terminatedBy: 'EXIT' });
    expect(result.evidence).toEqual(['COMPILATION_ERROR']);
  });

  it('never lets an unfinished line grow without bound', () => {
    const observer = createMavenBuildObserver();
    observer.push('x'.repeat(10_000));
    observer.push('\n[INFO] BUILD SUCCESS\n');

    expect(observer.observation({ exitCode: 0, terminatedBy: 'EXIT' }).outcome).toBe('SUCCESS');
  });

  it('ignores Node markers: they mean nothing to the Maven observer', () => {
    const result = observed(
      'npm error code E404\nsrc/a.ts(1,1): error TS1005: x\n FAIL  src/a.test.ts\n      Tests  1 failed (1)\n',
      { exitCode: 1 },
    );

    expect(result).toEqual({ outcome: 'UNKNOWN', evidence: ['NO_MARKERS'] });
  });
});

describe('Node build observer', () => {
  const nodeObserved = (
    output: string,
    input: Parameters<typeof observed>[1],
    testSummary?: { passed: number; failed: number; skipped: number },
  ) => {
    const observer = createNodeBuildObserver();
    observer.push(output);
    return observer.observation({
      exitCode: input.exitCode,
      terminatedBy: input.terminatedBy ?? 'EXIT',
      ...(testSummary === undefined ? {} : { testSummary }),
    });
  };

  it('classifies a clean run as success', () => {
    const result = nodeObserved('added 61 packages in 3s\n', { exitCode: 0 });

    expect(result).toEqual({ outcome: 'SUCCESS', evidence: ['EXIT_ZERO'] });
  });

  it('classifies a TypeScript error, plain or pretty, as a compilation error', () => {
    const plain = nodeObserved("src/a.ts(3,5): error TS2322: Type 'string' is not assignable.\n", {
      exitCode: 2,
    });
    const pretty = nodeObserved(
      "\u001b[96msrc/a.ts\u001b[0m:\u001b[93m3\u001b[0m:5 - \u001b[91merror\u001b[0m\u001b[90m TS2322: \u001b[0mType 'string' is not assignable.\n",
      { exitCode: 2 },
    );
    const prettyWithoutColours = nodeObserved("src/a.ts:3:5 - error TS2322: Type 'x' is wrong.\n", {
      exitCode: 2,
    });

    expect(plain).toEqual({ outcome: 'COMPILE_ERROR', evidence: ['COMPILATION_ERROR'] });
    expect(pretty.outcome).toBe('COMPILE_ERROR');
    expect(prettyWithoutColours.outcome).toBe('COMPILE_ERROR');
  });

  it.each([
    'npm error code E404',
    'npm ERR! code E404',
    'npm error code ENOTFOUND',
    'npm error code ETIMEDOUT',
    'npm error code E403',
    'npm error code ECONNRESET',
  ])('classifies "%s" as a dependency problem', (line) => {
    const result = nodeObserved(`${line}\nnpm error 404 Not Found\n`, { exitCode: 1 });

    expect(result).toEqual({ outcome: 'DEPENDENCY', evidence: ['DEPENDENCY_FAILURE'] });
  });

  it('does not take any other npm error code for a dependency problem', () => {
    const result = nodeObserved('npm error code EUSAGE\nnpm error Missing script: "test"\n', {
      exitCode: 1,
    });

    expect(result.outcome).toBe('UNKNOWN');
  });

  it('classifies failing Vitest tests, and a test file that cannot be loaded, as a test failure', () => {
    const failing = nodeObserved(
      ' FAIL  src/mix.test.ts > mix > bad\n Test Files  1 failed (1)\n      Tests  1 failed | 6 passed (7)\n',
      { exitCode: 1 },
    );
    const unloadable = nodeObserved(
      " FAIL  src/broken.test.ts [ src/broken.test.ts ]\nError: Cannot find module './nope'\n",
      { exitCode: 1 },
    );

    expect(failing).toEqual({ outcome: 'TEST_FAILED', evidence: ['VITEST_FAILURE'] });
    expect(unloadable.outcome).toBe('TEST_FAILED');
  });

  it('falls back to the parsed test summary when the failure lines are missing', () => {
    const result = nodeObserved(
      'some output without markers\n',
      { exitCode: 1 },
      { passed: 0, failed: 2, skipped: 0 },
    );

    expect(result.outcome).toBe('TEST_FAILED');
  });

  it('keeps a compilation error above a dependency problem and a test failure', () => {
    const result = nodeObserved(
      'npm error code E404\n src/a.ts(1,1): error TS1005: x\n FAIL  src/a.test.ts\n',
      { exitCode: 1 },
    );

    expect(result.outcome).toBe('COMPILE_ERROR');
    expect(result.evidence).toEqual(['COMPILATION_ERROR', 'DEPENDENCY_FAILURE', 'VITEST_FAILURE']);
  });

  it('says unknown instead of guessing when no marker explains a non-zero exit', () => {
    const result = nodeObserved('Error: boom\n', { exitCode: 1 });

    expect(result).toEqual({ outcome: 'UNKNOWN', evidence: ['NO_MARKERS'] });
  });

  it.each(['TIMEOUT', 'OOM', 'CANCELLED', 'DAEMON_ERROR'] as const)(
    'reports %s whatever the output says',
    (terminatedBy) => {
      const result = nodeObserved('src/a.ts(1,1): error TS1005: x\n', {
        exitCode: null,
        terminatedBy,
      });

      expect(result.outcome).toBe(terminatedBy);
    },
  );

  it('matches a marker split across chunks, or left without its newline', () => {
    const split = createNodeBuildObserver();
    split.push('npm err');
    split.push('or code ENOTFOUND\n');
    const unfinished = createNodeBuildObserver();
    unfinished.push('npm error code ETIMEDOUT');

    expect(split.observation({ exitCode: 1, terminatedBy: 'EXIT' }).outcome).toBe('DEPENDENCY');
    expect(unfinished.observation({ exitCode: 1, terminatedBy: 'EXIT' }).outcome).toBe(
      'DEPENDENCY',
    );
  });

  it('never reports a Maven goal', () => {
    const result = nodeObserved('[INFO] --- compiler:3.13.0:compile (default-compile) @ x ---\n', {
      exitCode: 0,
    });

    expect(result).not.toHaveProperty('lastGoal');
  });

  it('never lets an unfinished line grow without bound', () => {
    const observer = createNodeBuildObserver();
    observer.push('x'.repeat(10_000));
    observer.push('\nnpm error code E404\n');

    expect(observer.observation({ exitCode: 1, terminatedBy: 'EXIT' }).outcome).toBe('DEPENDENCY');
  });
});
