import { describe, expect, it } from 'vitest';

import { sha256Hex } from '../../data-access/sha256-hex';

import {
  AcceptDecisionExpectation,
  AcceptedProposalResponse,
  AuthoringContextSnapshot,
  AuthoringDraftFile,
  AuthoringFileChange,
  applyAcceptedDecision,
  mergeAuthoringText,
  sameAuthoringContext,
  validateAuthoringAcceptance,
} from './practical-authoring-acceptance';

const MODIFIED_BEFORE = 'class Main {\r\n  int value = 1;\r\n}\r\n';
const MODIFIED_AFTER = 'class Main {\r\n  int value = 2; // árbol – ñandú\r\n}\r\n';
const DELETED = 'old content\n';
const CREATED = '// nuevo – ñ\r\nclass Nueva {}\r\n';
const CREATE_PATH = 'src/main/a_B.java';

async function fixtures(): Promise<{
  changes: AuthoringFileChange[];
  files: AuthoringDraftFile[];
}> {
  return {
    changes: [
      {
        path: 'src/main/Main.java',
        operation: 'MODIFY',
        beforeSha256: await sha256Hex(MODIFIED_BEFORE),
        afterContent: MODIFIED_AFTER,
      },
      {
        path: 'src/old.txt',
        operation: 'DELETE',
        beforeSha256: await sha256Hex(DELETED),
        afterContent: null,
      },
      {
        path: CREATE_PATH,
        operation: 'CREATE',
        beforeSha256: null,
        afterContent: CREATED,
      },
    ],
    files: [
      { path: 'src/main/Main.java', content: MODIFIED_BEFORE },
      { path: 'src/old.txt', content: DELETED },
    ],
  };
}

function context(overrides: Partial<AuthoringContextSnapshot> = {}): AuthoringContextSnapshot {
  return {
    challengeId: 'challenge-1',
    operationId: 'operation-1',
    proposalId: 'proposal-1',
    userId: 'user-1',
    editorGeneration: 7,
    ...overrides,
  };
}

function response(
  operations: readonly AuthoringFileChange[],
  overrides: Partial<AcceptedProposalResponse> = {},
): AcceptedProposalResponse {
  return {
    challengeId: 'challenge-1',
    operationId: 'operation-1',
    proposalId: 'proposal-1',
    status: 'ACCEPTED',
    operations,
    ...overrides,
  };
}

function expectation(
  changes: readonly AuthoringFileChange[],
  files: readonly AuthoringDraftFile[],
  selectedPaths: readonly string[],
  overrides: Partial<AcceptDecisionExpectation> = {},
): AcceptDecisionExpectation {
  return {
    challengeId: 'challenge-1',
    operationId: 'operation-1',
    proposalId: 'proposal-1',
    selectedPaths,
    proposalChanges: changes,
    draftFiles: files,
    requestedContext: context(),
    currentContext: context(),
    ...overrides,
  };
}

describe('validateAuthoringAcceptance', () => {
  it('accepts a whole valid selection', async () => {
    const { changes, files } = await fixtures();

    await expect(
      validateAuthoringAcceptance(
        changes,
        ['src/main/Main.java', 'src/old.txt', CREATE_PATH],
        files,
      ),
    ).resolves.toEqual({ ok: true });
  });

  it('requires a non-empty, unique and known selection', async () => {
    const { changes, files } = await fixtures();

    await expect(validateAuthoringAcceptance(changes, [], files)).resolves.toEqual({
      ok: false,
      failures: [{ code: 'empty-selection' }],
    });

    const result = await validateAuthoringAcceptance(
      changes,
      ['missing.java', 'missing.java'],
      files,
    );

    expect(result.ok).toBe(false);
    if (result.ok) return;
    expect(result.failures).toEqual(
      expect.arrayContaining([
        { code: 'unknown-path', path: 'missing.java' },
        { code: 'duplicate-path', path: 'missing.java' },
      ]),
    );
  });

  it('rejects a selected path that appears twice in the original proposal', async () => {
    const { changes, files } = await fixtures();

    const result = await validateAuthoringAcceptance(
      [changes[0], changes[0]],
      ['src/main/Main.java'],
      files,
    );

    expect(result).toEqual({
      ok: false,
      failures: [{ code: 'duplicate-path', path: 'src/main/Main.java' }],
    });
  });

  it('rejects a CREATE whose path already exists or collides with a folder', async () => {
    const { changes } = await fixtures();
    const created = changes[2];

    await expect(
      validateAuthoringAcceptance(
        [created],
        [CREATE_PATH],
        [{ path: CREATE_PATH, content: 'existing' }],
      ),
    ).resolves.toEqual({ ok: false, failures: [{ code: 'path-conflict', path: CREATE_PATH }] });

    await expect(
      validateAuthoringAcceptance(
        [created],
        [CREATE_PATH],
        [{ path: `${CREATE_PATH}/Nested.java`, content: 'nested' }],
      ),
    ).resolves.toEqual({ ok: false, failures: [{ code: 'path-conflict', path: CREATE_PATH }] });
  });

  it('rejects a CREATE that differs only by case from an existing draft path', async () => {
    const { changes } = await fixtures();
    const created = changes[2];

    await expect(
      validateAuthoringAcceptance(
        [created],
        [CREATE_PATH],
        [{ path: 'src/main/A_B.java', content: 'existing' }],
      ),
    ).resolves.toEqual({ ok: false, failures: [{ code: 'path-conflict', path: CREATE_PATH }] });
  });

  it('rejects selected CREATEs that collide by case or by folder prefix', async () => {
    const { files } = await fixtures();
    const upper: AuthoringFileChange = {
      path: 'src/main/New.java',
      operation: 'CREATE',
      beforeSha256: null,
      afterContent: 'class New {}',
    };
    const lower: AuthoringFileChange = {
      ...upper,
      path: 'src/main/new.java',
    };
    const parent: AuthoringFileChange = {
      path: 'src/main/Package',
      operation: 'CREATE',
      beforeSha256: null,
      afterContent: '',
    };
    const child: AuthoringFileChange = {
      path: 'src/main/package/Child.java',
      operation: 'CREATE',
      beforeSha256: null,
      afterContent: 'class Child {}',
    };

    const caseResult = await validateAuthoringAcceptance(
      [upper, lower],
      [upper.path, lower.path],
      files,
    );
    expect(caseResult.ok).toBe(false);
    if (caseResult.ok) return;
    expect(caseResult.failures).toEqual(
      expect.arrayContaining([
        { code: 'path-conflict', path: upper.path },
        { code: 'path-conflict', path: lower.path },
      ]),
    );

    const prefixResult = await validateAuthoringAcceptance(
      [parent, child],
      [parent.path, child.path],
      files,
    );
    expect(prefixResult.ok).toBe(false);
    if (prefixResult.ok) return;
    expect(prefixResult.failures).toEqual(
      expect.arrayContaining([
        { code: 'path-conflict', path: parent.path },
        { code: 'path-conflict', path: child.path },
      ]),
    );
  });

  it('applies nothing locally when a case-insensitive CREATE collision exists', async () => {
    const { changes } = await fixtures();
    const created = changes[2];
    const draftFiles = [{ path: 'src/main/A_B.java', content: 'existing' }];

    const result = await applyAcceptedDecision(
      response([created]),
      expectation([created], draftFiles, [CREATE_PATH]),
    );

    expect(result.kind).toBe('invalid');
    if (result.kind !== 'invalid') return;
    expect(result.failures).toContainEqual({ code: 'path-conflict', path: CREATE_PATH });
    expect(draftFiles).toEqual([{ path: 'src/main/A_B.java', content: 'existing' }]);
  });

  it('rejects unsafe paths without normalizing them', async () => {
    const change: AuthoringFileChange = {
      path: '../escape.java',
      operation: 'CREATE',
      beforeSha256: null,
      afterContent: 'x',
    };

    await expect(validateAuthoringAcceptance([change], ['../escape.java'], [])).resolves.toEqual({
      ok: false,
      failures: [{ code: 'unsafe-path', path: '../escape.java' }],
    });
  });

  it('reports every blocking change before applying any of them', async () => {
    const { changes } = await fixtures();
    const edited = [{ path: 'src/main/Main.java', content: 'edited after review' }];

    const result = await validateAuthoringAcceptance(
      changes,
      ['src/main/Main.java', 'src/old.txt', CREATE_PATH],
      edited,
    );

    expect(result.ok).toBe(false);
    if (result.ok) return;
    expect(result.failures).toContainEqual({
      code: 'hash-mismatch',
      path: 'src/main/Main.java',
    });
    expect(result.failures).toContainEqual({ code: 'missing-file', path: 'src/old.txt' });
  });

  it('rejects malformed operations', async () => {
    const malformed: AuthoringFileChange[] = [
      {
        path: 'created.java',
        operation: 'CREATE',
        beforeSha256: 'a'.repeat(64),
        afterContent: 'x',
      },
      { path: 'modified.java', operation: 'MODIFY', beforeSha256: null, afterContent: 'x' },
      {
        path: 'deleted.java',
        operation: 'DELETE',
        beforeSha256: 'b'.repeat(64),
        afterContent: 'not-null',
      },
    ];

    const result = await validateAuthoringAcceptance(
      malformed,
      malformed.map(c => c.path),
      [
        { path: 'modified.java', content: 'x' },
        { path: 'deleted.java', content: 'x' },
      ],
    );

    expect(result.ok).toBe(false);
    if (result.ok) return;
    expect(result.failures.filter(failure => failure.code === 'invalid-change')).toHaveLength(3);
  });
});

describe('applyAcceptedDecision', () => {
  it('applies exactly the accepted subset and preserves content bytes', async () => {
    const { changes, files } = await fixtures();
    const operations = [changes[0], changes[2]];

    const result = await applyAcceptedDecision(
      response(operations),
      expectation(
        changes,
        files,
        operations.map(change => change.path),
      ),
    );

    expect(result.kind).toBe('applied');
    if (result.kind !== 'applied') return;
    expect(result.appliedPaths).toEqual(['src/main/Main.java', CREATE_PATH]);
    expect(result.files).toEqual([
      { path: 'src/main/Main.java', content: MODIFIED_AFTER },
      { path: 'src/old.txt', content: DELETED },
      { path: CREATE_PATH, content: CREATED },
    ]);
    expect(files).toEqual([
      { path: 'src/main/Main.java', content: MODIFIED_BEFORE },
      { path: 'src/old.txt', content: DELETED },
    ]);
  });

  it('removes deleted paths and leaves the baseline input untouched', async () => {
    const { changes, files } = await fixtures();
    const accepted = [changes[1]];

    const result = await applyAcceptedDecision(
      response(accepted),
      expectation(changes, files, ['src/old.txt']),
    );

    expect(result).toEqual({
      kind: 'applied',
      files: [{ path: 'src/main/Main.java', content: MODIFIED_BEFORE }],
      appliedPaths: ['src/old.txt'],
    });
    expect(files).toHaveLength(2);
  });

  it('preserves escaped newlines in created and modified file content', async () => {
    const original = 'const old = true;';
    const modified = 'const s = "line1\\nline2";';
    const created = '{"description":"a\\nb"}';
    const changes: AuthoringFileChange[] = [
      {
        path: 'main.js',
        operation: 'MODIFY',
        beforeSha256: await sha256Hex(original),
        afterContent: modified,
      },
      { path: 'data.json', operation: 'CREATE', beforeSha256: null, afterContent: created },
    ];
    const files = [{ path: 'main.js', content: original }];
    const result = await applyAcceptedDecision(
      response(changes),
      expectation(
        changes,
        files,
        changes.map(change => change.path),
      ),
    );
    expect(result).toEqual({
      kind: 'applied',
      files: [
        { path: 'main.js', content: modified },
        { path: 'data.json', content: created },
      ],
      appliedPaths: ['main.js', 'data.json'],
    });
  });

  it('ignores a late response from another challenge, operation or user', async () => {
    const { changes, files } = await fixtures();
    const accepted = [changes[0]];
    const selected = [changes[0].path];

    await expect(
      applyAcceptedDecision(
        response(accepted, { challengeId: 'challenge-2' }),
        expectation(changes, files, selected),
      ),
    ).resolves.toEqual({ kind: 'invalid', failures: [{ code: 'mismatched-change' }] });

    await expect(
      applyAcceptedDecision(
        response(accepted, { operationId: 'operation-2' }),
        expectation(changes, files, selected),
      ),
    ).resolves.toEqual({ kind: 'invalid', failures: [{ code: 'mismatched-change' }] });

    await expect(
      applyAcceptedDecision(
        response(accepted),
        expectation(changes, files, selected, { currentContext: context({ userId: 'user-2' }) }),
      ),
    ).resolves.toEqual({ kind: 'context-changed' });

    await expect(
      applyAcceptedDecision(
        response(accepted),
        expectation(changes, files, selected, {
          currentContext: context({ editorGeneration: 8 }),
        }),
      ),
    ).resolves.toEqual({ kind: 'context-changed' });
  });

  it('rejects paths that were not selected', async () => {
    const { changes, files } = await fixtures();

    const result = await applyAcceptedDecision(
      response([changes[2]]),
      expectation(changes, files, [changes[0].path]),
    );

    expect(result).toEqual({
      kind: 'invalid',
      failures: [{ code: 'unexpected-path', path: CREATE_PATH }],
    });
  });

  it('rejects an accepted operation that differs from the reviewed proposal', async () => {
    const { changes, files } = await fixtures();
    const tampered = { ...changes[0], afterContent: 'class Main { /* other */ }' };

    const result = await applyAcceptedDecision(
      response([tampered]),
      expectation(changes, files, [tampered.path]),
    );

    expect(result.kind).toBe('invalid');
    if (result.kind !== 'invalid') return;
    expect(result.failures).toContainEqual({ code: 'mismatched-change', path: tampered.path });
  });

  it('applies nothing when a buffer changed while the decision was in flight', async () => {
    const { changes, files } = await fixtures();
    const selected = [changes[0].path];
    const edited = [{ path: 'src/main/Main.java', content: 'edited after review' }, files[1]];

    const result = await applyAcceptedDecision(
      response([changes[0]]),
      expectation(changes, edited, selected),
    );

    expect(result).toEqual({
      kind: 'invalid',
      failures: [{ code: 'hash-mismatch', path: 'src/main/Main.java' }],
    });
  });

  it('applies nothing when a selected path omitted from the response changed in flight', async () => {
    const { changes, files } = await fixtures();
    const edited = [files[0], { path: 'src/old.txt', content: 'edited after review' }];

    const result = await applyAcceptedDecision(
      response([changes[0]]),
      expectation(changes, edited, [changes[0].path, changes[1].path]),
    );

    expect(result).toEqual({
      kind: 'invalid',
      failures: [{ code: 'hash-mismatch', path: 'src/old.txt' }],
    });
  });

  it('rejects a response that is not ACCEPTED', async () => {
    const { changes, files } = await fixtures();
    const accepted = [changes[0]];

    const result = await applyAcceptedDecision(
      response(accepted, { status: 'REJECTED' }),
      expectation(changes, files, [changes[0].path]),
    );

    expect(result).toEqual({ kind: 'invalid', failures: [{ code: 'mismatched-change' }] });
  });
});

describe('repeated acceptance against a saved-only proposal', () => {
  const BASE = 'class Main {\n  void a() {}\n  void c() {}\n}\n';
  const AFTER_FIRST = 'class Main {\n  void a() { int local; }\n  void c() {}\n}\n';
  const AFTER_SECOND = 'class Main {\n  void a() {}\n  void c() {}\n  void b() {}\n}\n';
  const AFTER_BOTH = 'class Main {\n  void a() { int local; }\n  void c() {}\n  void b() {}\n}\n';

  it('merges a later proposal that repeats the accepted hunk and adds a disjoint one', async () => {
    const change: AuthoringFileChange = {
      path: 'Main.java',
      operation: 'MODIFY',
      beforeSha256: await sha256Hex(BASE),
      afterContent: AFTER_BOTH,
    };

    await expect(
      validateAuthoringAcceptance(
        [change],
        ['Main.java'],
        [{ path: 'Main.java', content: AFTER_FIRST }],
        [{ path: 'Main.java', content: BASE }],
      ),
    ).resolves.toEqual({ ok: true });
    expect(mergeAuthoringText(BASE, AFTER_FIRST, AFTER_BOTH)).toBe(AFTER_BOTH);
  });

  it('merges a later proposal onto an accepted local edit on disjoint lines', async () => {
    const change: AuthoringFileChange = {
      path: 'Main.java',
      operation: 'MODIFY',
      beforeSha256: await sha256Hex(BASE),
      afterContent: AFTER_SECOND,
    };
    const baseline = [{ path: 'Main.java', content: BASE }];
    const draft = [{ path: 'Main.java', content: AFTER_FIRST }];

    await expect(
      validateAuthoringAcceptance([change], ['Main.java'], draft, baseline),
    ).resolves.toEqual({ ok: true });
    const merged = mergeAuthoringText(BASE, AFTER_FIRST, AFTER_SECOND);
    expect(merged).toContain('int local;');
    expect(merged).toContain('void b() {}');
  });

  it('applies the merged content and preserves the previous accepted bytes', async () => {
    const change: AuthoringFileChange = {
      path: 'Main.java',
      operation: 'MODIFY',
      beforeSha256: await sha256Hex(BASE),
      afterContent: AFTER_SECOND,
    };
    const baseline = [{ path: 'Main.java', content: BASE }];
    const draft = [{ path: 'Main.java', content: AFTER_FIRST }];
    const accepted = { ...context(), challengeId: 'challenge-1' };

    const result = await applyAcceptedDecision(
      response([change]),
      expectation([change], draft, ['Main.java'], {
        baselineFiles: baseline,
        requestedContext: accepted,
        currentContext: accepted,
      }),
    );

    expect(result.kind).toBe('applied');
    if (result.kind !== 'applied') return;
    const content = result.files.find(file => file.path === 'Main.java')?.content ?? '';
    expect(content).toContain('int local;');
    expect(content).toContain('void b() {}');
  });

  it('fails closed instead of overwriting overlapping local edits', async () => {
    const theirs = 'class Main {\n  void a() { int remote; }\n  void c() {}\n}\n';
    const change: AuthoringFileChange = {
      path: 'Main.java',
      operation: 'MODIFY',
      beforeSha256: await sha256Hex(BASE),
      afterContent: theirs,
    };

    await expect(
      validateAuthoringAcceptance(
        [change],
        ['Main.java'],
        [{ path: 'Main.java', content: AFTER_FIRST }],
        [{ path: 'Main.java', content: BASE }],
      ),
    ).resolves.toEqual({ ok: false, failures: [{ code: 'merge-conflict', path: 'Main.java' }] });
  });

  it('does not delete a file whose local content diverged from the baseline', async () => {
    const change: AuthoringFileChange = {
      path: 'Main.java',
      operation: 'DELETE',
      beforeSha256: await sha256Hex(BASE),
      afterContent: null,
    };

    await expect(
      validateAuthoringAcceptance(
        [change],
        ['Main.java'],
        [{ path: 'Main.java', content: AFTER_FIRST }],
        [{ path: 'Main.java', content: BASE }],
      ),
    ).resolves.toEqual({ ok: false, failures: [{ code: 'merge-conflict', path: 'Main.java' }] });
  });

  it('treats a CREATE already applied locally as a no-op only when the bytes match', async () => {
    const change: AuthoringFileChange = {
      path: 'src/New.java',
      operation: 'CREATE',
      beforeSha256: null,
      afterContent: 'class New {}\n',
    };

    await expect(
      validateAuthoringAcceptance(
        [change],
        ['src/New.java'],
        [{ path: 'src/New.java', content: 'class New {}\n' }],
        [],
      ),
    ).resolves.toEqual({ ok: true });
    await expect(
      validateAuthoringAcceptance(
        [change],
        ['src/New.java'],
        [{ path: 'src/New.java', content: 'class Other {}\n' }],
        [],
      ),
    ).resolves.toEqual({ ok: false, failures: [{ code: 'path-conflict', path: 'src/New.java' }] });
  });
});

describe('three-way acceptance from the unsaved generating draft', () => {
  const GENERATION_BASE = 'class Main {\n  int accepted = 1;\n  void a() {}\n  void c() {}\n}\n';
  const CURRENT_DRAFT =
    'class Main {\n  int accepted = 1;\n  int postGeneration = 2;\n  void a() {}\n  void c() {}\n}\n';
  const PROPOSED =
    'class Main {\n  int accepted = 1;\n  void a() { int remote; }\n  void c() {}\n}\n';
  const MERGED =
    'class Main {\n  int accepted = 1;\n  int postGeneration = 2;\n  void a() { int remote; }\n  void c() {}\n}\n';

  const change = async (): Promise<AuthoringFileChange> => ({
    path: 'Main.java',
    operation: 'MODIFY',
    beforeSha256: await sha256Hex(GENERATION_BASE),
    afterContent: PROPOSED,
  });

  it('uses the generating draft as the merge base and keeps a later local edit', async () => {
    const operation = await change();
    const draft = [{ path: 'Main.java', content: CURRENT_DRAFT }];
    const generationBase = [{ path: 'Main.java', content: GENERATION_BASE }];

    await expect(
      validateAuthoringAcceptance([operation], ['Main.java'], draft, generationBase),
    ).resolves.toEqual({ ok: true });

    const result = await applyAcceptedDecision(
      response([operation]),
      expectation([operation], draft, ['Main.java'], { baselineFiles: generationBase }),
    );

    expect(result).toEqual({
      kind: 'applied',
      files: [{ path: 'Main.java', content: MERGED }],
      appliedPaths: ['Main.java'],
    });
  });

  it('keeps overlapping post-generation edits as a genuine conflict', async () => {
    const operation = await change();
    const overlapping =
      'class Main {\n  int accepted = 1;\n  void a() { int local; }\n  void c() {}\n}\n';

    await expect(
      validateAuthoringAcceptance(
        [operation],
        ['Main.java'],
        [{ path: 'Main.java', content: overlapping }],
        [{ path: 'Main.java', content: GENERATION_BASE }],
      ),
    ).resolves.toEqual({ ok: false, failures: [{ code: 'merge-conflict', path: 'Main.java' }] });
  });

  it('accepts the selected subset and preserves an unselected local edit', async () => {
    const main = await change();
    const other: AuthoringFileChange = {
      path: 'Other.java',
      operation: 'MODIFY',
      beforeSha256: await sha256Hex('class Other {}\n'),
      afterContent: 'class Other { int remote; }\n',
    };
    const draft = [
      { path: 'Main.java', content: CURRENT_DRAFT },
      { path: 'Other.java', content: 'class Other {} // local\n' },
    ];
    const generationBase = [
      { path: 'Main.java', content: GENERATION_BASE },
      { path: 'Other.java', content: 'class Other {}\n' },
    ];

    const result = await applyAcceptedDecision(
      response([main]),
      expectation([main, other], draft, ['Main.java'], { baselineFiles: generationBase }),
    );

    expect(result.kind).toBe('applied');
    if (result.kind !== 'applied') return;
    expect(result.files).toEqual([
      { path: 'Main.java', content: MERGED },
      { path: 'Other.java', content: 'class Other {} // local\n' },
    ]);
  });

  it('deletes only when the current draft still matches the generating base', async () => {
    const deletion: AuthoringFileChange = {
      path: 'old.txt',
      operation: 'DELETE',
      beforeSha256: await sha256Hex('old\n'),
      afterContent: null,
    };
    const generationBase = [{ path: 'old.txt', content: 'old\n' }];

    await expect(
      validateAuthoringAcceptance(
        [deletion],
        ['old.txt'],
        [{ path: 'old.txt', content: 'old\n' }],
        generationBase,
      ),
    ).resolves.toEqual({ ok: true });
    await expect(
      validateAuthoringAcceptance(
        [deletion],
        ['old.txt'],
        [{ path: 'old.txt', content: 'old\nlocal edit\n' }],
        generationBase,
      ),
    ).resolves.toEqual({ ok: false, failures: [{ code: 'merge-conflict', path: 'old.txt' }] });
  });
});

describe('sameAuthoringContext', () => {
  it('compares every identity field', () => {
    expect(sameAuthoringContext(context(), context())).toBe(true);
    expect(sameAuthoringContext(context(), context({ proposalId: null }))).toBe(false);
    expect(sameAuthoringContext(context(), context({ editorGeneration: 8 }))).toBe(false);
  });
});
