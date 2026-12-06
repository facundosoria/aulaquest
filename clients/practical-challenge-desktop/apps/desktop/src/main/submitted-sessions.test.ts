import { readFileSync } from 'node:fs';
import { describe, expect, it } from 'vitest';
import {
  closesAttempt,
  createRememberSubmission,
  createSubmittedSessions,
  type SubmittedSessions,
  type SubmittedSessionsIo,
} from './submitted-sessions';

function memoryIo(initial?: string): SubmittedSessionsIo & { content: string | undefined } {
  const state = { content: initial };
  return {
    get content() {
      return state.content;
    },
    read: () =>
      state.content === undefined
        ? Promise.reject(new Error('ENOENT'))
        : Promise.resolve(state.content),
    writeAtomic: (_file, content) => {
      state.content = content;
      return Promise.resolve();
    },
  };
}

describe('submitted sessions', () => {
  it('remembers a marked session and no other', async () => {
    const store = createSubmittedSessions('f', memoryIo());
    expect(await store.isSubmitted('a')).toBe(false);
    await store.mark('a');
    expect(await store.isSubmitted('a')).toBe(true);
    expect(await store.isSubmitted('b')).toBe(false);
  });

  it('keeps only the newest sessions', async () => {
    const store = createSubmittedSessions('f', memoryIo());
    for (let i = 0; i < 25; i++) await store.mark(`s${i}`);
    expect(await store.isSubmitted('s0')).toBe(false);
    expect(await store.isSubmitted('s24')).toBe(true);
  });

  it('treats a corrupt file as no record', async () => {
    const store = createSubmittedSessions('f', memoryIo('{nope'));
    expect(await store.isSubmitted('a')).toBe(false);
    await store.mark('a');
    expect(await store.isSubmitted('a')).toBe(true);
  });
});

describe('closesAttempt', () => {
  it.each([
    [{ mode: 'MANUAL', alreadyFrozen: false }, true],
    [{ mode: 'AUTO_DEADLINE', alreadyFrozen: true }, true],
    [{ mode: 'AUTO_DEADLINE', alreadyFrozen: false }, false],
    [{ mode: 'SOMETHING_ELSE', alreadyFrozen: false }, false],
  ])('%j -> %s', (submission, expected) => {
    expect(closesAttempt(submission)).toBe(expected);
  });
});

describe('remembering a submission', () => {
  function setup(options: { failWrite?: boolean } = {}) {
    const marked: string[] = [];
    let failures = 0;
    const store: SubmittedSessions = {
      mark: (id) => {
        if (options.failWrite) return Promise.reject(new Error('disk full'));
        marked.push(id);
        return Promise.resolve();
      },
      isSubmitted: (id) => Promise.resolve(marked.includes(id)),
    };
    const remember = createRememberSubmission({
      store: () => store,
      pairedSession: () => Promise.resolve({ sessionId: 'session-1' }),
      onFailure: () => {
        failures += 1;
      },
    });
    return { marked, remember, failures: () => failures };
  }

  it('marks the session when the submit closed the attempt', async () => {
    const { marked, remember } = setup();
    await remember({ mode: 'MANUAL', alreadyFrozen: false });
    expect(marked).toEqual(['session-1']);
  });

  it('never marks a live attempt (not manual and not frozen)', async () => {
    const { marked, remember } = setup();
    await remember({ mode: 'AUTO_DEADLINE', alreadyFrozen: false });
    expect(marked).toEqual([]);
  });

  it('does not fail the submit when the mark cannot be written', async () => {
    const { remember, failures } = setup({ failWrite: true });
    await expect(remember({ mode: 'MANUAL', alreadyFrozen: false })).resolves.toBeUndefined();
    expect(failures()).toBe(1);
  });
});

describe('wiring in main/index.ts', () => {
  // index.ts cannot be loaded in a unit test (Electron). This guards the wiring by source: deleting
  // the store of the controller or either submit handler's call must fail here.
  const source = readFileSync(new URL('./index.ts', import.meta.url), 'utf8');
  const count = (needle: string): number => source.split(needle).length - 1;

  it('hands the store to the session controller', () => {
    expect(count('submittedSessions: submittedSessions(),')).toBe(1);
  });

  it('remembers the submission in both submit handlers (coding and SQL)', () => {
    expect(count('await rememberSubmission(outcome.submission);')).toBe(2);
  });

  it('uses the same condition for the cut-off as for the mark', () => {
    expect(count('closesAttempt(outcome.submission)')).toBe(2);
    expect(source).not.toContain("submission.mode === 'MANUAL'");
  });
});
