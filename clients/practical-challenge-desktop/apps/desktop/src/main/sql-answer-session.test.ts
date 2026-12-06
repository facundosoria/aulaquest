import { describe, expect, it, vi } from 'vitest';
import {
  createSqlAnswerSession,
  type SqlAnswerWorkspace,
  type SqlPushOutcome,
  type SqlSubmitReceipt,
} from './sql-answer-session';

const SHA_A = 'a'.repeat(40);
const SHA_B = 'b'.repeat(40);

function setup(options: { closed?: boolean } = {}) {
  let closed = options.closed ?? false;
  let text = '-- starter';
  const pushes: SqlPushOutcome[] = [];
  const writeDraft = vi.fn((next: string) => {
    text = next;
    return Promise.resolve();
  });
  const commitAndPush = vi.fn(() =>
    Promise.resolve(pushes.shift() ?? ({ kind: 'saved', commitSha: SHA_A } as const)),
  );
  const resolveConflict = vi.fn((choice: 'keep-mine' | 'take-remote') =>
    Promise.resolve({
      text: choice === 'take-remote' ? '-- remote' : text,
      push: { kind: 'saved', commitSha: SHA_B } satisfies SqlPushOutcome,
    }),
  );
  const workspace: SqlAnswerWorkspace = {
    read: () => Promise.resolve(text),
    writeDraft: (next) => writeDraft(next),
    commitAndPush: () => commitAndPush(),
    resolveConflict: (choice) => resolveConflict(choice),
  };
  const submitToServer = vi.fn<() => Promise<SqlSubmitReceipt>>(() =>
    Promise.resolve({ submittedSha: SHA_A, alreadyFrozen: false }),
  );
  const session = createSqlAnswerSession({ workspace, submitToServer, isClosed: () => closed });
  return {
    session,
    writeDraft,
    commitAndPush,
    resolveConflict,
    submitToServer,
    pushes,
    close: () => {
      closed = true;
    },
  };
}

describe('SQL answer kept in Git', () => {
  it('opens with the text of the file and starts without unsaved changes', async () => {
    const { session } = setup();
    expect(await session.open()).toBe('-- starter');
    expect(session.hasUnsavedChanges()).toBe(false);
  });

  it('marks unsaved changes on edit and keeps the draft in the working tree', async () => {
    const { session, writeDraft } = setup();
    await session.edit('SELECT 1');
    expect(session.hasUnsavedChanges()).toBe(true);
    expect(writeDraft).toHaveBeenCalledWith('SELECT 1');
  });

  it('saving is a commit and a push, and clears the unsaved mark', async () => {
    const { session, commitAndPush } = setup();
    await session.edit('SELECT 1');
    expect(await session.save()).toEqual({ kind: 'saved', commitSha: SHA_A });
    expect(commitAndPush).toHaveBeenCalledTimes(1);
    expect(session.hasUnsavedChanges()).toBe(false);
    expect(session.lastSavedSha()).toBe(SHA_A);
  });

  it('shares one commit and push between two saves in a row', async () => {
    const { session, commitAndPush } = setup();
    await session.edit('SELECT 1');
    const [first, second] = await Promise.all([session.save(), session.save()]);
    expect(first).toEqual(second);
    expect(commitAndPush).toHaveBeenCalledTimes(1);
  });

  it('keeps the unsaved mark when the push cannot be confirmed', async () => {
    const { session, pushes } = setup();
    pushes.push({ kind: 'unreachable' });
    await session.edit('SELECT 1');
    expect(await session.save()).toEqual({ kind: 'unreachable' });
    expect(session.hasUnsavedChanges()).toBe(true);
    expect(session.lastSavedSha()).toBeUndefined();
  });

  it('hands the remote text of a conflict to the screen, on save and on submit', async () => {
    const { session, pushes } = setup();
    pushes.push({ kind: 'conflict', remoteText: 'SELECT remote' });
    await session.edit('SELECT 1');
    expect(await session.save()).toEqual({ kind: 'conflict', remoteText: 'SELECT remote' });

    pushes.push({ kind: 'conflict', remoteText: 'SELECT remote' });
    expect(await session.submit()).toEqual({
      kind: 'not-saved',
      reason: 'conflict',
      remoteText: 'SELECT remote',
    });
  });

  it('never overwrites on a conflict: it reports it and leaves the choice to the student', async () => {
    const { session, pushes, resolveConflict } = setup();
    pushes.push({ kind: 'conflict' });
    await session.edit('SELECT 1');
    expect(await session.save()).toEqual({ kind: 'conflict' });
    expect(session.hasUnsavedChanges()).toBe(true);
    expect(resolveConflict).not.toHaveBeenCalled();
  });

  it('resolves a conflict only when asked, in the way asked', async () => {
    const { session, pushes, resolveConflict } = setup();
    pushes.push({ kind: 'conflict' });
    await session.edit('SELECT 1');
    await session.save();

    const resolved = await session.resolveConflict('take-remote');

    expect(resolveConflict).toHaveBeenCalledWith('take-remote');
    expect(resolved.text).toBe('-- remote');
    expect(resolved.saved).toEqual({ kind: 'saved', commitSha: SHA_B });
    expect(session.hasUnsavedChanges()).toBe(false);
  });

  it('submitting saves, pushes and then freezes, and shows the pinned commit', async () => {
    const { session, submitToServer, commitAndPush } = setup();
    await session.edit('SELECT 1');

    const result = await session.submit();

    expect(result).toEqual({ kind: 'submitted', commitSha: SHA_A, alreadyFrozen: false });
    const pushOrder = commitAndPush.mock.invocationCallOrder[0] ?? 0;
    const submitOrder = submitToServer.mock.invocationCallOrder[0] ?? 0;
    expect(pushOrder).toBeLessThan(submitOrder);
  });

  it('does not freeze anything when the save did not go through', async () => {
    const { session, submitToServer, pushes } = setup();
    pushes.push({ kind: 'conflict' });
    await session.edit('SELECT 1');
    expect(await session.submit()).toEqual({ kind: 'not-saved', reason: 'conflict' });

    pushes.push({ kind: 'unreachable' });
    expect(await session.submit()).toEqual({ kind: 'not-saved', reason: 'unreachable' });
    expect(submitToServer).not.toHaveBeenCalled();
  });

  it('reports a server that froze another commit than the one saved', async () => {
    const { session, submitToServer } = setup();
    submitToServer.mockResolvedValue({ submittedSha: SHA_B, alreadyFrozen: false });
    await session.edit('SELECT 1');
    expect(await session.submit()).toEqual({
      kind: 'submitted-other-commit',
      commitSha: SHA_B,
      savedSha: SHA_A,
    });
  });

  it('keeps everything and allows another try when the server did not freeze', async () => {
    const { session, submitToServer } = setup();
    submitToServer.mockRejectedValueOnce(new Error('503'));
    await session.edit('SELECT 1');
    expect(await session.submit()).toEqual({ kind: 'failed' });
    expect(session.lastSavedSha()).toBe(SHA_A);

    expect(await session.submit()).toEqual({
      kind: 'submitted',
      commitSha: SHA_A,
      alreadyFrozen: false,
    });
  });

  it('treats a repeated submit as the existing freeze', async () => {
    const { session, submitToServer } = setup();
    submitToServer.mockResolvedValue({ submittedSha: SHA_A, alreadyFrozen: true });
    expect(await session.submit()).toEqual({
      kind: 'submitted',
      commitSha: SHA_A,
      alreadyFrozen: true,
    });
  });

  it('a freeze without a commit is not a delivery', async () => {
    const { session, submitToServer } = setup();
    submitToServer.mockResolvedValue({ submittedSha: undefined, alreadyFrozen: false });
    expect(await session.submit()).toEqual({ kind: 'failed' });
  });

  it('writes nothing and pushes nothing once the attempt is closed', async () => {
    const { session, writeDraft, commitAndPush, close } = setup();
    close();
    await session.edit('SELECT 1');
    expect(await session.save()).toEqual({ kind: 'closed' });
    expect(await session.submit()).toEqual({ kind: 'not-saved', reason: 'closed' });
    expect(writeDraft).not.toHaveBeenCalled();
    expect(commitAndPush).not.toHaveBeenCalled();
  });

  // Regresión del review de #93: editar mientras el push está en vuelo no puede marcar lo nuevo como guardado.
  it('keeps the newer edit as unsaved when it happened while the push was pending', async () => {
    const { session, commitAndPush } = setup();
    let finish: (outcome: SqlPushOutcome) => void = () => undefined;
    commitAndPush.mockImplementationOnce(
      () =>
        new Promise<SqlPushOutcome>((done) => {
          finish = done;
        }),
    );
    await session.edit('SELECT 1');
    const saving = session.save();

    await session.edit('SELECT 2');
    finish({ kind: 'saved', commitSha: SHA_A });
    await saving;

    expect(session.lastSavedSha()).toBe(SHA_A);
    expect(session.hasUnsavedChanges()).toBe(true);
  });

  it('a save asked after a newer edit waits for the pending push and pushes again', async () => {
    const { session, commitAndPush } = setup();
    let finish: (outcome: SqlPushOutcome) => void = () => undefined;
    commitAndPush.mockImplementationOnce(
      () =>
        new Promise<SqlPushOutcome>((done) => {
          finish = done;
        }),
    );
    commitAndPush.mockImplementationOnce(() =>
      Promise.resolve({ kind: 'saved', commitSha: SHA_B }),
    );
    await session.edit('SELECT 1');
    const first = session.save();
    await session.edit('SELECT 2');
    const second = session.save();

    finish({ kind: 'saved', commitSha: SHA_A });

    expect(await first).toEqual({ kind: 'saved', commitSha: SHA_A });
    expect(await second).toEqual({ kind: 'saved', commitSha: SHA_B });
    expect(commitAndPush).toHaveBeenCalledTimes(2);
    expect(session.hasUnsavedChanges()).toBe(false);
  });

  it('does not resolve a conflict once the attempt is closed, whichever the choice', async () => {
    const { session, resolveConflict, close } = setup();
    close();

    for (const choice of ['keep-mine', 'take-remote'] as const) {
      const resolved = await session.resolveConflict(choice);
      expect(resolved.saved).toEqual({ kind: 'closed' });
    }

    expect(resolveConflict).not.toHaveBeenCalled();
  });

  it('keeps the unsaved mark when text was typed while a conflict was being resolved', async () => {
    const { session, resolveConflict } = setup();
    let finish: () => void = () => undefined;
    resolveConflict.mockImplementationOnce(
      () =>
        new Promise((done) => {
          finish = () => {
            done({ text: 'mine', push: { kind: 'saved', commitSha: SHA_B } as const });
          };
        }),
    );
    const resolving = session.resolveConflict('keep-mine');

    await session.edit('SELECT newer');
    finish();
    await resolving;

    expect(session.hasUnsavedChanges()).toBe(true);
  });
});
