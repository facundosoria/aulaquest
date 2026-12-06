import { describe, expect, it, vi } from 'vitest';
import type { SqlAssessmentHttp } from './adapters/sql-assessment-http';
import type { SqlLocalOutcome, SqlLocalRunner } from './adapters/sql-local-runner';
import { SqlAttemptHttpError } from './adapters/sql-http-error';
import type { ExerciseTarget } from './exercise-target';
import type { SqlAnswerWorkspace } from './sql-answer-session';
import { createSqlExerciseController } from './sql-exercise-controller';

const SHA = 'a'.repeat(40);
const SQL_TARGET: ExerciseTarget = {
  kind: 'sql',
  attemptId: 'attempt-1',
  answerPath: 'solution.sql',
};

function setup(target: ExerciseTarget = SQL_TARGET, withWorkspace = true) {
  const view = vi.fn();
  const run = vi.fn();
  const cancel = vi.fn(() => Promise.resolve());
  const http = { view, run, cancel } as unknown as SqlAssessmentHttp;
  const localRun = vi.fn<SqlLocalRunner['run']>();
  const localCancel = vi.fn(() => Promise.resolve());
  const local = {
    run: localRun,
    cancel: localCancel,
    availability: () => Promise.resolve(undefined),
    cleanOrphans: () => Promise.resolve(0),
  } as SqlLocalRunner;
  const workspace: SqlAnswerWorkspace = {
    read: () => Promise.resolve('-- starter'),
    writeDraft: () => Promise.resolve(),
    commitAndPush: () => Promise.resolve({ kind: 'saved', commitSha: SHA }),
    resolveConflict: () =>
      Promise.resolve({ text: 'x', push: { kind: 'saved', commitSha: SHA } as const }),
  };
  const submit = vi.fn(() => Promise.resolve({ submittedSha: SHA, alreadyFrozen: false }));
  const controller = createSqlExerciseController({
    target: () => Promise.resolve(target),
    http,
    local,
    workspace: () => Promise.resolve(withWorkspace ? workspace : undefined),
    submit,
  });
  return { controller, view, run, cancel, submit, localRun, localCancel };
}

describe('SQL exercise controller', () => {
  it('always uses the attempt of the paired session, never one the renderer names', async () => {
    const { controller, run, cancel } = setup();
    run.mockResolvedValue({ status: 'OK' });
    await controller.verify('SELECT 1');
    await controller.cancel();
    expect(run).toHaveBeenCalledWith('attempt-1', 'SELECT 1');
    expect(cancel).toHaveBeenCalledWith('attempt-1');
  });

  it('refuses every SQL call when the session is not an SQL one', async () => {
    const { controller, run } = setup({ kind: 'workspace' });
    expect(await controller.run('SELECT 1')).toEqual({ ok: false, status: 403 });
    expect(await controller.view()).toEqual({ ok: false, status: 403 });
    expect(run).not.toHaveBeenCalled();
  });

  it('turns an HTTP failure into data with its status and Retry-After', async () => {
    const { controller, run } = setup();
    run.mockRejectedValueOnce(new SqlAttemptHttpError(429, 12));
    expect(await controller.verify('SELECT 1')).toEqual({
      ok: false,
      status: 429,
      retryAfterSeconds: 12,
    });
  });

  it('turns any other failure into "no connection" without leaking the cause', async () => {
    const { controller, run } = setup();
    run.mockRejectedValueOnce(new Error('ECONNRESET with a secret in the message'));
    expect(await controller.verify('SELECT 1')).toEqual({ ok: false, status: 0 });
  });

  it('validates what the renderer sends', async () => {
    const { controller, run } = setup();
    expect(await controller.run({ sql: 1 })).toEqual({ ok: false, status: 400 });
    expect(await controller.verify({ sql: 1 })).toEqual({ ok: false, status: 400 });
    expect(await controller.edit(42)).toEqual({ ok: false, status: 400 });
    expect(await controller.resolveConflict('overwrite-remote')).toEqual({
      ok: false,
      status: 400,
    });
    expect(run).not.toHaveBeenCalled();
  });

  it('answers 503 for the answer file until the workspace of the session exists', async () => {
    const { controller } = setup(SQL_TARGET, false);
    expect(await controller.open()).toEqual({ ok: false, status: 503 });
    expect(await controller.save()).toEqual({ ok: false, status: 503 });
  });

  it('opens, edits and saves through the answer session', async () => {
    const { controller } = setup();
    expect(await controller.open()).toEqual({ ok: true, value: '-- starter' });
    expect(await controller.edit('SELECT 1')).toEqual({ ok: true, value: null });
    expect(controller.hasUnsavedChanges()).toBe(true);
    expect(await controller.save()).toEqual({ ok: true, value: { kind: 'saved', commitSha: SHA } });
    expect(controller.hasUnsavedChanges()).toBe(false);
  });

  it('submits through the existing delivery and then refuses more changes', async () => {
    const { controller, submit } = setup();
    await controller.edit('SELECT 1');

    const result = await controller.submit();

    expect(result).toEqual({
      ok: true,
      value: { kind: 'submitted', commitSha: SHA, alreadyFrozen: false },
    });
    expect(submit).toHaveBeenCalledTimes(1);
    expect(await controller.save()).toEqual({ ok: true, value: { kind: 'closed' } });
  });

  it('closes the attempt when Practical says it is closed (409)', async () => {
    const { controller, run } = setup();
    run.mockRejectedValueOnce(new SqlAttemptHttpError(409));
    await controller.verify('SELECT 1');
    expect(await controller.save()).toEqual({ ok: true, value: { kind: 'closed' } });
  });

  const queryView = {
    kind: 'QUERY',
    schema: 'CREATE TABLE t (a INT)',
    visible_dataset: { id: 'visible', seed: 'INSERT INTO t VALUES (1)' },
  };

  it('runs the trial on this machine with only the visible material, and never touches the server', async () => {
    const { controller, view, run, localRun } = setup();
    view.mockResolvedValue(queryView);
    const rows = {
      status: 'OK',
      columns: ['a'],
      rows: [[1]],
      row_count: 1,
      truncated: false,
      duration_ms: 3,
    };
    localRun.mockResolvedValue({ kind: 'result', run: rows } as SqlLocalOutcome);

    const result = await controller.run('SELECT a FROM t');

    expect(result).toEqual({ ok: true, value: { source: 'local', run: rows } });
    expect(localRun).toHaveBeenCalledWith(
      {
        kind: 'QUERY',
        schema: 'CREATE TABLE t (a INT)',
        visibleDataset: { id: 'visible', seed: 'INSERT INTO t VALUES (1)' },
      },
      'SELECT a FROM t',
    );
    expect(run).not.toHaveBeenCalled();
  });

  it('asks the server for the exercise only once per session', async () => {
    const { controller, view, localRun } = setup();
    view.mockResolvedValue(queryView);
    localRun.mockResolvedValue({ kind: 'failed' });
    await controller.run('SELECT 1');
    await controller.run('SELECT 2');
    expect(view).toHaveBeenCalledTimes(1);
  });

  it('says why a local trial cannot run and does not fall back to the server', async () => {
    const { controller, view, run, localRun } = setup();
    view.mockResolvedValue(queryView);
    localRun.mockResolvedValue({ kind: 'unavailable', reason: 'docker-missing' });

    expect(await controller.run('SELECT 1')).toEqual({
      ok: true,
      value: { source: 'local', unavailable: 'docker-missing' },
    });
    expect(run).not.toHaveBeenCalled();
  });

  it('verifies on the server only when asked', async () => {
    const { controller, run, localRun } = setup();
    const rows = {
      status: 'OK',
      columns: [],
      rows: [],
      row_count: 0,
      truncated: false,
      duration_ms: 1,
    };
    run.mockResolvedValue(rows);

    expect(await controller.verify('SELECT 1')).toEqual({
      ok: true,
      value: { source: 'server', run: rows },
    });
    expect(localRun).not.toHaveBeenCalled();
  });

  it('stops the local container and the server work together', async () => {
    const { controller, cancel, localCancel } = setup();
    await controller.cancel();
    expect(localCancel).toHaveBeenCalledTimes(1);
    expect(cancel).toHaveBeenCalledWith('attempt-1');
  });
});
