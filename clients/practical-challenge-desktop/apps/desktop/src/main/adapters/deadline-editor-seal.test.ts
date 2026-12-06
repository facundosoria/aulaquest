/* eslint-disable @typescript-eslint/require-await -- Async test doubles preserve their port contracts. */
import { describe, expect, it } from 'vitest';

import type { EditorSealOutcome } from '@tpi/agent';

import { createDeadlineEditorSeal, type EditorSealChannel } from './deadline-editor-seal';

const SESSION_ID = 'd9428888-122b-4a3b-8b5a-55b1e3f6a102';
const OTHER_SESSION_ID = 'd9428888-122b-4a3b-8b5a-55b1e3f6a103';

/** Records every command and answers with a scripted editor channel result. */
function channel(answer: (sessionId: string) => Promise<EditorSealOutcome | undefined>): {
  readonly agent: EditorSealChannel;
  readonly calls: string[];
} {
  const calls: string[] = [];
  return {
    calls,
    agent: {
      sealEditor: (sessionId) => {
        calls.push(sessionId);
        return answer(sessionId);
      },
    },
  };
}

describe('deadline editor seal', () => {
  it('reports the acknowledgement of the editor of the session it was asked about', async () => {
    const { agent, calls } = channel(async () => ({ kind: 'sealed', dirtyBefore: 2 }));
    const seal = createDeadlineEditorSeal({ agent });

    await expect(seal.seal(SESSION_ID)).resolves.toEqual({ kind: 'sealed', dirtyBefore: 2 });
    expect(calls).toEqual([SESSION_ID]);
  });

  it('keeps the documents an editor could not flush distinguishable from a seal', async () => {
    const { agent } = channel(async () => ({ kind: 'unsaved', dirtyBefore: 3, dirtyAfter: 1 }));
    const seal = createDeadlineEditorSeal({ agent });

    await expect(seal.seal(SESSION_ID)).resolves.toEqual({
      kind: 'unsaved',
      dirtyBefore: 3,
      dirtyAfter: 1,
    });
  });

  it('reports no editor when the session has no editor channel', async () => {
    const { agent } = channel(async () => undefined);
    const seal = createDeadlineEditorSeal({ agent });

    await expect(seal.seal(SESSION_ID)).resolves.toEqual({ kind: 'no-editor' });
  });

  it('keeps an editor that did not answer distinguishable from no editor', async () => {
    const { agent } = channel(async () => ({ kind: 'unacknowledged' }));
    const seal = createDeadlineEditorSeal({ agent });

    await expect(seal.seal(SESSION_ID)).resolves.toEqual({ kind: 'unacknowledged' });
  });

  it('never throws: a broken editor channel is unacknowledged', async () => {
    const { agent } = channel(async () => Promise.reject(new Error('control channel closed')));
    const seal = createDeadlineEditorSeal({ agent });

    await expect(seal.seal(SESSION_ID)).resolves.toEqual({ kind: 'unacknowledged' });
  });

  it('shares one command between concurrent seals and runs a new one after it settles', async () => {
    let release: ((outcome: EditorSealOutcome | undefined) => void) | undefined;
    const answer = new Promise<EditorSealOutcome | undefined>((resolve) => {
      release = resolve;
    });
    const { agent, calls } = channel(async () => answer);
    const seal = createDeadlineEditorSeal({ agent });

    const first = seal.seal(SESSION_ID);
    const second = seal.seal(SESSION_ID);
    expect(second).toBe(first);
    expect(calls).toEqual([SESSION_ID]);

    release?.({ kind: 'sealed', dirtyBefore: 1 });
    await expect(first).resolves.toEqual({ kind: 'sealed', dirtyBefore: 1 });

    // A retry after the command settled is a new command: the fixed editor command is idempotent.
    const third = seal.seal(SESSION_ID);
    expect(third).not.toBe(first);
    await expect(third).resolves.toEqual({ kind: 'sealed', dirtyBefore: 1 });
    expect(calls).toEqual([SESSION_ID, SESSION_ID]);
  });

  it('does not share a command between different sessions', async () => {
    const { agent, calls } = channel(async () => ({ kind: 'sealed', dirtyBefore: 0 }));
    const seal = createDeadlineEditorSeal({ agent });

    await Promise.all([seal.seal(SESSION_ID), seal.seal(OTHER_SESSION_ID)]);

    expect(calls).toEqual([SESSION_ID, OTHER_SESSION_ID]);
  });
});
