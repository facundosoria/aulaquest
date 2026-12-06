import { describe, expect, it } from 'vitest';
import type { AuthoringFailure } from '@tpi/core';
import {
  describeAuthoringFailure,
  describeAuthoringSession,
  describeProfessorState,
  describeStarterForType,
  describeStarterPick,
  describeZipPick,
  pickInitialFile,
  stateAfterSuccessfulPick,
  type PublishedChallenge,
} from './professor-view';

const PUBLISHED: PublishedChallenge = {
  challengeId: 'motor-1',
  commitSha: '3f2a9c1d5e7b8a0c4d6e1f2a3b4c5d6e7f8a9b0c',
  branch: 'challenge/motor-1',
  committedAt: '2026-10-03T12:00:05Z',
  summary: { files: 6, starterFiles: 2, publicCases: 1, privateCases: 2 },
};

const CONTEXT = {
  challengeId: 'motor-1',
  courseId: 'course-1',
  title: 'Sum of two numbers',
  difficulty: 'BASIC',
  type: 'ALGORITHMS_WITH_AUTOMATIC_TESTS',
  language: 'JAVA',
} as const;

describe('describeProfessorState', () => {
  it('idle: neutral and everything usable, and says the metadata is not editable', () => {
    const view = describeProfessorState({ state: 'idle' });
    expect(view).toMatchObject({
      tone: 'neutral',
      title: 'Ready to publish',
      items: [],
      actions: { submit: true, clear: true, pickStarter: true, editCases: true },
    });
    expect(view.detail).toContain('Publish content');
    expect(view.detail).toContain('cannot be edited');
  });

  it('invalid: warns and lists the problems', () => {
    const view = describeProfessorState({
      state: 'invalid',
      problems: ['The statement is required.'],
    });
    expect(view).toMatchObject({ tone: 'warn', title: 'Check the form' });
    expect(view.items).toEqual(['The statement is required.']);
    expect(view.actions.submit).toBe(true);
  });

  it('sending is one single step and disables every control', () => {
    expect(describeProfessorState({ state: 'sending' })).toMatchObject({
      tone: 'busy',
      title: 'Publishing content…',
      detail: 'Uploading the statement, the starter code and the tests.',
      actions: { submit: false, clear: false, pickStarter: false, editCases: false },
    });
    expect(describeProfessorState({ state: 'sending', challengeId: 'motor-1' }).detail).toContain(
      'to challenge motor-1',
    );
  });

  it('ok: shows the commit and the completeness of the content', () => {
    const view = describeProfessorState({ state: 'ok', title: 'Sum', result: PUBLISHED });
    expect(view).toMatchObject({
      tone: 'ok',
      title: 'Content published',
      detail: 'The content of "Sum" is uploaded.',
    });
    expect(view.items).toEqual([
      'Challenge id: motor-1',
      'Commit 3f2a9c1 on challenge/motor-1',
      'Complete: consigna.md, 2 starter files, 1 public case and 2 private cases',
    ]);
    const single = describeProfessorState({
      state: 'ok',
      title: 'Sum',
      result: {
        ...PUBLISHED,
        summary: { files: 4, starterFiles: 1, publicCases: 1, privateCases: 1 },
      },
    });
    expect(single.items[2]).toBe(
      'Complete: consigna.md, 1 starter file, 1 public case and 1 private case',
    );
  });

  it('error: the content was not published, with the sentence of the failure', () => {
    const view = describeProfessorState({
      state: 'error',
      step: 'publish',
      failure: { reason: 'problem', status: 422, slug: 'template-incomplete' },
    });
    expect(view).toMatchObject({
      tone: 'fail',
      title: 'The content was not published',
      actions: { submit: true },
    });
    expect(view.detail).toContain('incomplete');
  });

  it('"challenge not found" is an error that says this app does not create the challenge', () => {
    const view = describeProfessorState({
      state: 'error',
      step: 'publish',
      failure: { reason: 'problem', status: 404, slug: 'challenge-not-found' },
    });
    expect(view.tone).toBe('fail');
    expect(view.detail).toContain('does not know this challenge');
    expect(view.detail).toContain('created by the web or Motor');
  });

  it('an error without a step reads the same', () => {
    expect(
      describeProfessorState({ state: 'error', failure: { reason: 'network', timedOut: false } })
        .title,
    ).toBe('The content was not published');
  });
});

describe('describeAuthoringFailure', () => {
  const cases: readonly [AuthoringFailure, RegExp][] = [
    [{ reason: 'invalid-code' }, /link is not valid/],
    [{ reason: 'no-session' }, /no professor session/],
    [{ reason: 'session-expired' }, /expired/],
    [{ reason: 'invalid-input' }, /form/],
    [
      { reason: 'invalid-content', issues: ['public-case-missing', 'statement-missing'] },
      /no public test case; the statement is empty/,
    ],
    [{ reason: 'request-too-large', maxBytes: 2 * 1024 * 1024 }, /2048 KB/],
    [{ reason: 'network', timedOut: true }, /too long/],
    [{ reason: 'network', timedOut: false }, /could not be reached/],
    [{ reason: 'invalid-response' }, /does not understand/],
    [{ reason: 'problem', status: 404, slug: 'challenge-not-found' }, /not created yet/],
    [{ reason: 'problem', status: 422, slug: 'template-incomplete' }, /needs the statement/],
    [{ reason: 'problem', status: 422, slug: 'template-invalid' }, /rejected the files/],
    [{ reason: 'problem', status: 401, slug: 'authoring-token-invalid' }, /Open a professor link/],
    [{ reason: 'problem', status: 404, slug: 'authoring-code-invalid' }, /not valid/],
    [{ reason: 'problem', status: 409, slug: 'authoring-code-used' }, /already used/],
    [{ reason: 'problem', status: 410, slug: 'authoring-code-expired' }, /expired/],
    [{ reason: 'problem', status: 429, retryAfterSec: 7 }, /in 7 seconds/],
    [{ reason: 'problem', status: 429 }, /wait a moment/i],
    [{ reason: 'problem', status: 403 }, /did not allow/],
    [{ reason: 'problem', status: 503 }, /HTTP 503/],
    [{ reason: 'problem', status: 400, slug: 'something-new' }, /HTTP 400/],
  ];

  it.each(cases)('%j', (failure, expected) => {
    expect(describeAuthoringFailure(failure)).toMatch(expected);
  });
});

describe('describeAuthoringSession', () => {
  it('shows the form only with an active session', () => {
    expect(describeAuthoringSession({ kind: 'none', devEntry: true }).showForm).toBe(false);
    expect(describeAuthoringSession({ kind: 'launching' })).toMatchObject({
      tone: 'busy',
      showForm: false,
    });
    expect(
      describeAuthoringSession({
        kind: 'active',
        role: 'PROFESSOR',
        expiresAt: '2026-10-03T13:00:00Z',
        challenge: CONTEXT,
      }),
    ).toEqual({
      tone: 'ok',
      title: 'Professor session active',
      detail: 'You can create challenges until 2026-10-03 13:00 UTC.',
      showForm: true,
    });
  });

  it('a failed launch explains why', () => {
    expect(
      describeAuthoringSession({ kind: 'failed', failure: { reason: 'invalid-code' } }),
    ).toMatchObject({ tone: 'fail', showForm: false });
  });

  it('keeps an expiry it cannot parse instead of hiding it', () => {
    expect(
      describeAuthoringSession({
        kind: 'active',
        role: 'PROFESSOR',
        expiresAt: 'soon',
        challenge: CONTEXT,
      }).detail,
    ).toContain('soon');
  });
});

describe('describeStarterPick', () => {
  it('has nothing to say about a picked file or a canceled dialog', () => {
    expect(
      describeStarterPick({ kind: 'picked', name: 'Main.java', content: 'x' }),
    ).toBeUndefined();
    expect(describeStarterPick({ kind: 'canceled' })).toBeUndefined();
  });

  it('explains every refusal', () => {
    expect(describeStarterPick({ kind: 'too-large', maxBytes: 65_536 })).toContain('64 KB');
    expect(describeStarterPick({ kind: 'invalid', reason: 'not-java' })).toBe(
      'Choose a .java file.',
    );
    expect(describeStarterPick({ kind: 'invalid', reason: 'not-text' })).toContain(
      'not a text file',
    );
    expect(describeStarterPick({ kind: 'invalid', reason: 'unreadable' })).toContain(
      'could not be read',
    );
  });
});

describe('describeZipPick', () => {
  it('a project replaces the starter and says how much it kept and left out', () => {
    const files = [
      { path: 'pom.xml', content: '<p/>' },
      { path: 'src/Main.java', content: 'class Main {}' },
    ];
    expect(describeZipPick({ kind: 'project', archive: 'p.zip', files, skipped: 0 })).toEqual({
      kind: 'load',
      files,
      note: 'Loaded 2 files from p.zip.',
    });
    expect(
      describeZipPick({ kind: 'project', archive: 'p.zip', files: files.slice(1), skipped: 3 }),
    ).toMatchObject({
      note: 'Loaded 1 file from p.zip. 3 files left out (binary or too large).',
    });
    const one = describeZipPick({
      kind: 'project',
      archive: 'p.zip',
      files: files.slice(1),
      skipped: 1,
    });
    expect(one.kind === 'load' && one.note).toContain('1 file left out');
  });

  it('a canceled dialog does nothing', () => {
    expect(describeZipPick({ kind: 'canceled' })).toEqual({ kind: 'none' });
  });

  it.each([
    ['not-a-zip', /not a valid \.zip/],
    ['unsupported', /not support/],
    ['archive-too-large', /larger than 5 MB/],
    ['too-many-entries', /more than 1000 entries/],
    ['uncompressed-too-large', /more than 25 MB/],
    ['unsafe-path', /outside the project/],
    ['symlink', /symbolic links/],
    ['encrypted', /encrypted/],
    ['too-many-files', /more than 200 files/],
    ['project-too-large', /more than 1 MB/],
    ['no-java', /No \.java file/],
    ['unreadable', /could not be read/],
  ] as const)('explains the refusal %s', (reason, expected) => {
    const outcome = describeZipPick({ kind: 'rejected', reason });
    expect(outcome.kind).toBe('message');
    expect(outcome.kind === 'message' && outcome.text).toMatch(expected);
  });
});

describe('stateAfterSuccessfulPick', () => {
  it('clears the problems of an earlier failed pick', () => {
    expect(
      stateAfterSuccessfulPick({ state: 'invalid', problems: ['Choose a .java file.'] }),
    ).toEqual({ state: 'idle' });
  });

  it.each([
    { state: 'idle' },
    { state: 'sending' },
    { state: 'ok', title: 'T', result: PUBLISHED },
    { state: 'error', failure: { reason: 'network', timedOut: false } },
  ] as const)('leaves a $state state alone', (state) => {
    expect(stateAfterSuccessfulPick(state)).toBe(state);
  });
});

describe('describeStarterForType', () => {
  it('tells a bug-fixing professor to upload the code with the bug', () => {
    expect(describeStarterForType('BUG_FIXING')).toContain('code with the bug');
  });

  it.each(['ALGORITHMS_WITH_AUTOMATIC_TESTS', 'BUG_HUNTING', 'CODE_COMPLETION'] as const)(
    'says nothing more for %s',
    (type) => {
      expect(describeStarterForType(type)).toBeUndefined();
    },
  );
});

describe('pickInitialFile', () => {
  it('prefers Main.java at the root, then in a folder, then any .java, then any file', () => {
    expect(pickInitialFile(['a/Main.java', 'Main.java', 'B.java'])).toBe('Main.java');
    expect(pickInitialFile(['pom.xml', 'src/app/Main.java', 'B.java'])).toBe('src/app/Main.java');
    expect(pickInitialFile(['pom.xml', 'src/B.java'])).toBe('src/B.java');
    expect(pickInitialFile(['pom.xml', 'README.md'])).toBe('pom.xml');
    expect(pickInitialFile([])).toBeUndefined();
  });
});
