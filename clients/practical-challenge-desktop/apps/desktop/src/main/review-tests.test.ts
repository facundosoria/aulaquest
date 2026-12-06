import { describe, expect, it } from 'vitest';
import { createTestsCollector, parseTestLine, parseTestPlan } from './review-tests';
import type { ReviewTestsView } from '../shared/ipc';

describe('review tests output', () => {
  it('reads TAP pass, fail and plan lines', () => {
    expect(parseTestPlan('1..4')).toBe(4);
    expect(parseTestPlan('not a plan')).toBeUndefined();
    expect(parseTestLine('ok 1 - lists the seed tasks')).toEqual({
      status: 'pass',
      name: 'lists the seed tasks',
    });
    expect(parseTestLine('not ok 3 - rejects a negative grade')).toEqual({
      status: 'fail',
      name: 'rejects a negative grade',
    });
    expect(parseTestLine('  ✓ greets the given name 12ms')).toEqual({
      status: 'pass',
      name: 'greets the given name',
    });
  });

  it('moves progress as components report their tests and turns red on a failure', () => {
    const views: ReviewTestsView[] = [];
    const collector = createTestsCollector((view) => views.push(view));

    collector.beginRun('api');
    collector.push('1..2\n');
    collector.push('ok 1 - first\n');
    collector.push('ok 2 - second\n');
    collector.endRun('api', 0);

    collector.beginRun('java-backend');
    collector.push('1..2\nnot ok 1 - breaks\n');
    collector.endRun('java-backend', 1);
    collector.finish();

    const last = views.at(-1);
    expect(last).toMatchObject({ kind: 'failed', passed: 2, failed: 1, total: 4 });
    expect(last?.tests.map((test) => test.status)).toEqual(['pass', 'pass', 'fail']);
    const middle = views.find((view) => view.total === 4 && view.passed === 2);
    expect(middle?.kind).toBe('running');
  });

  it('reports a component without parsable output as one synthetic test', () => {
    const views: ReviewTestsView[] = [];
    const collector = createTestsCollector((view) => views.push(view));
    collector.beginRun('web');
    collector.push('some output without test lines\n');
    collector.endRun('web', 1);
    collector.finish();
    expect(views.at(-1)).toMatchObject({
      kind: 'failed',
      failed: 1,
      tests: [{ name: 'Component tests', component: 'web', status: 'fail' }],
    });
  });

  it('marks a non-zero exit as a failure even when every parsed test passed', () => {
    const views: ReviewTestsView[] = [];
    const collector = createTestsCollector((view) => views.push(view));
    collector.beginRun('api');
    collector.push('ok 1 - first\n');
    collector.endRun('api', 2);
    collector.finish();

    expect(views.at(-1)).toMatchObject({ kind: 'failed', passed: 1, failed: 1 });
    expect(views.at(-1)?.tests).toContainEqual({
      id: 'api:error',
      name: 'Tests failed',
      component: 'api',
      status: 'fail',
    });
  });

  it('reads the last line when the runner exits without a trailing newline', () => {
    const views: ReviewTestsView[] = [];
    const collector = createTestsCollector((view) => views.push(view));
    collector.beginRun('web');
    collector.push('ok 1 - last line without eol');
    collector.endRun('web', 0);
    collector.finish();

    expect(views.at(-1)?.tests).toEqual([
      {
        id: 'web:last line without eol',
        name: 'last line without eol',
        component: 'web',
        status: 'pass',
      },
    ]);
  });

  it('treats a runner without test files as no tests, not as a failure', () => {
    const views: ReviewTestsView[] = [];
    const collector = createTestsCollector((view) => views.push(view));
    collector.beginRun('web');
    collector.push('No test files found, exiting with code 1\n');
    collector.endRun('web', 1);
    collector.finish();
    expect(views.at(-1)).toMatchObject({ kind: 'done', passed: 0, failed: 0, tests: [] });
  });

  it('shows Maven Surefire classes and marks the failed one', () => {
    const views: ReviewTestsView[] = [];
    const collector = createTestsCollector((view) => views.push(view));
    collector.beginRun('api');
    collector.push('[INFO] Running ar.edu.utn.student.StudentServiceVisibleTest\n');
    expect(views.at(-1)?.tests[0]).toMatchObject({
      name: 'ar.edu.utn.student.StudentServiceVisibleTest',
      status: 'running',
    });
    collector.push('[ERROR] Tests run: 3, Failures: 2, Errors: 0, Skipped: 0, Time elapsed: 1 s\n');
    collector.endRun('api', 1);
    collector.finish();
    expect(views.at(-1)).toMatchObject({
      kind: 'failed',
      failed: 1,
      tests: [
        {
          name: 'ar.edu.utn.student.StudentServiceVisibleTest',
          component: 'api',
          status: 'fail',
        },
      ],
    });

    // A repeated Surefire summary updates the class it already reported; it must not add a second
    // artificial "Maven tests" row.
    collector.push('[INFO] Tests run: 3, Failures: 2, Errors: 0, Skipped: 0, Time elapsed: 1 s\n');
    expect(views.at(-1)?.tests).toHaveLength(1);
  });
});
