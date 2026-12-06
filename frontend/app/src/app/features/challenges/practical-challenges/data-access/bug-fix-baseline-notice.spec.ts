import { describe, expect, it } from 'vitest';

import en from '../../../../../assets/i18n/en.json';
import es from '../../../../../assets/i18n/es.json';
import pt from '../../../../../assets/i18n/pt.json';
import { englishI18n, portugueseI18n, spanishI18n } from '../../../../core/i18n/i18n-testing';

import {
  bugFixAuthoringReadProblem,
  bugFixAuthoringRequestProblem,
  bugFixBaselineNotice,
  bugFixExecutionIncompleteMissing,
  bugFixPreviewNotice,
  bugFixPreviewProblem,
  bugFixPreviewRequestProblem,
  bugFixPreviewStatus,
  bugFixRequestProblemParams,
  bugFixRunStatus,
  bugFixSaveRequestProblem,
  bugFixSnapshotKey,
} from './bug-fix-baseline-notice';
import { BugFixBaseline, BugFixBaselineStatus, BugFixPreview } from './challenge-authoring.models';
import { WorkspaceFileDto } from './practical-challenges.models';
import { WriteHttpError } from './write-http-error';

const run = (
  status: BugFixBaselineStatus,
  overrides: Partial<BugFixBaseline> = {},
): BugFixBaseline => ({
  baselineId: 'run-1',
  status,
  templateCommitSha: 'a'.repeat(40),
  testsCommitSha: 'b'.repeat(40),
  failingTests: ['T#divides', 'T#averages'],
  passingTests: ['T#adds'],
  reason: null,
  requestedAt: '2026-10-21T12:00:00Z',
  completedAt: null,
  ...overrides,
});

describe('bug-fixing save validation', () => {
  it.each(['REQUIRED', 'STALE', 'PENDING', 'INVALID', 'FAILED'])(
    'translates the authoritative %s save refusal without showing backend text',
    reason => {
      const failure = new WriteHttpError(409, 'Internal backend text', {
        code: `PRACTICAL_BUG_FIX_PREVIEW_${reason}`,
        type: undefined,
        title: undefined,
        detail: 'Internal backend text',
        retryAfter: undefined,
      });
      expect(bugFixSaveRequestProblem(failure)).toBe(
        `practicalAuthoringV2.bugFixBaseline.saveGate.${reason.toLowerCase()}`,
      );
    },
  );

  it.each([
    [400, 'PRACTICAL_BUG_FIX_PREVIEW_INVALID', 'errors.invalidDraft'],
    [400, 'PRACTICAL_TEST_SOURCE_MISPLACED', 'saveGate.misplaced'],
    [400, 'PRACTICAL_CHALLENGE_CONTENT_INCOMPLETE', 'saveGate.incomplete'],
    [400, 'PRACTICAL_WORKSPACE_PATH_INVALID', 'errors.invalidPath'],
    [400, 'PRACTICAL_BUG_FIX_PREVIEW_TOO_LARGE', 'errors.tooLarge'],
    [409, 'PRACTICAL_BUG_FIX_PREVIEW_COMPILATION_FAILED', 'saveGate.compilationFailed'],
    [409, 'PRACTICAL_BUG_FIX_PREVIEW_NO_PRIVATE_TESTS', 'previewNoPrivateTests'],
    [409, 'PRACTICAL_BUG_FIX_PREVIEW_NO_TESTS', 'errors.noTests'],
    [409, 'PRACTICAL_BUG_FIX_PREVIEW_EXECUTION_INCOMPLETE', 'errors.executionIncomplete'],
    [409, 'PRACTICAL_BUG_FIX_PREVIEW_TIMEOUT', 'errors.timeout'],
    [409, 'PRACTICAL_BUG_FIX_PREVIEW_EXECUTION_UNAVAILABLE', 'errors.executionUnavailable'],
    [409, 'PRACTICAL_REPOSITORY_CONFLICT', 'errors.versionConflict'],
    [409, 'PRACTICAL_TEMPLATE_COMMIT_INCOMPLETE', 'errors.partialSave'],
    [503, 'PRACTICAL_BUG_FIX_PREVIEW_GRADING_UNAVAILABLE', 'previewGradingUnavailable'],
  ])(
    'distinguishes save failure %s %s without relying on backend prose',
    (status, code, expected) => {
      const failure = new WriteHttpError(status, 'Raw technical diagnostics', {
        code,
        type: undefined,
        title: undefined,
        detail: 'Raw technical diagnostics',
        retryAfter: undefined,
      });
      const key = bugFixSaveRequestProblem(failure);
      expect(key).toBe(`practicalAuthoringV2.bugFixBaseline.${expected}`);
      expectTranslation(key!);
    },
  );

  it.each([
    ['PRACTICAL_GRADING_SUITE_SPANS_COMPONENTS', 'suiteSpansComponents'],
    ['PRACTICAL_GRADING_SUITE_WITHOUT_COMPONENT', 'suiteWithoutComponent'],
    ['PRACTICAL_GRADING_SUITE_IN_SUPPORT_COMPONENT', 'suiteInSupportComponent'],
    ['PRACTICAL_GRADING_SUITE_MAP_UNWRITABLE', 'suiteMapUnwritable'],
  ])(
    'explains the grading suite refusal %s without repeating the backend detail',
    (code, expected) => {
      const failure = new WriteHttpError(422, 'Suite backend text with folders', {
        code,
        type: undefined,
        title: undefined,
        detail: 'Suite backend text with folders',
        retryAfter: undefined,
      });
      const key = bugFixSaveRequestProblem(failure);
      expect(key).toBe(`practicalAuthoringV2.bugFixBaseline.saveGate.${expected}`);
      for (const dictionary of [es, en, pt]) {
        expect(translationOf(dictionary, key!)).not.toContain('backend text');
      }
    },
  );

  it.each([
    [0, 'connection'],
    [401, 'sessionExpired'],
    [403, 'forbidden'],
    [404, 'notFound'],
    [408, 'timeout'],
    [409, 'versionConflict'],
    [412, 'versionConflict'],
    [413, 'tooLarge'],
    [429, 'rateLimited'],
    [500, 'serviceUnavailable'],
    [502, 'serviceUnavailable'],
    [503, 'serviceUnavailable'],
    [504, 'timeout'],
  ])('offers recovery instructions for HTTP %s', (status, expected) => {
    const key = bugFixAuthoringRequestProblem(
      new WriteHttpError(status, 'Internal diagnostics'),
      'fallback',
    );
    expect(key).toBe(`practicalAuthoringV2.bugFixBaseline.errors.${expected}`);
    expectTranslation(key);
  });
});

describe('bugFixAuthoringReadProblem', () => {
  it.each([
    [401, 'sessionExpired'],
    [403, 'forbidden'],
  ])('keeps the text that fits a read for HTTP %s', (status, expected) => {
    const key = bugFixAuthoringReadProblem(
      new WriteHttpError(status, 'Internal diagnostics'),
      'fallback',
    );
    expect(key).toBe(`practicalAuthoringV2.bugFixBaseline.errors.${expected}`);
    expectTranslation(key);
  });

  it.each([0, 404, 409, 413, 429, 500, 503])(
    'keeps the plain load error for HTTP %s, whose save texts do not fit a read',
    status => {
      const key = bugFixAuthoringReadProblem(
        new WriteHttpError(status, 'Internal diagnostics'),
        'fallback',
      );
      expect(key).toBe('fallback');
    },
  );
});

function translationOf(dictionary: unknown, key: string): string {
  const value = key
    .split('.')
    .reduce<unknown>(
      (node, part) =>
        node && typeof node === 'object' ? (node as Record<string, unknown>)[part] : undefined,
      dictionary,
    );
  expect(typeof value).toBe('string');
  expect(value).not.toBe(key);
  return value as string;
}

function expectTranslation(key: string): void {
  for (const dictionary of [es, en]) translationOf(dictionary, key);
}

describe('bugFixBaselineNotice', () => {
  it('explains a post-save compilation failure without claiming the commit was rejected', () => {
    const result = bugFixBaselineNotice(
      run('FAILED', {
        errorCode: 'PRACTICAL_BUG_FIX_PREVIEW_COMPILATION_FAILED',
        reason: 'internal compiler diagnostics',
      }),
      false,
    );
    expect(result?.detailKey).toBe('practicalAuthoringV2.bugFixBaseline.previewCompilationFailed');
    expect(es.practicalAuthoringV2.bugFixBaseline.previewCompilationFailed).not.toContain(
      'No se guardó',
    );
    expect(en.practicalAuthoringV2.bugFixBaseline.previewCompilationFailed).not.toContain(
      'Nothing was saved',
    );
  });
  it('tells in green how many tests pass and how many the student must fix', () => {
    expect(bugFixBaselineNotice(run('READY'), false)).toEqual({
      key: 'run-1:READY',
      kind: 'success',
      titleKey: 'practicalAuthoringV2.bugFixBaseline.title.READY',
      detailKey: 'practicalAuthoringV2.bugFixBaseline.body.READY',
      params: { passing: 1, failing: 2 },
    });
  });

  it('warns when no test detects the bug', () => {
    expect(bugFixBaselineNotice(run('INVALID'), false)).toMatchObject({
      key: 'run-1:INVALID',
      kind: 'warning',
    });
  });

  it('reports a failed run with its detail and a failed read', () => {
    expect(
      bugFixBaselineNotice(run('FAILED', { reason: 'does not compile' }), false),
    ).toMatchObject({
      kind: 'error',
      detailKey: 'practicalAuthoringV2.bugFixBaseline.body.FAILED',
      params: {},
    });
    expect(bugFixBaselineNotice(null, true)).toMatchObject({ key: 'LOAD_FAILED', kind: 'error' });
  });

  it('tells nothing while the run is pending or when there is none', () => {
    expect(bugFixBaselineNotice(run('PENDING'), false)).toBeNull();
    expect(bugFixBaselineNotice(null, false)).toBeNull();
  });
});

describe('bugFixPreviewNotice', () => {
  const preview = (
    status: BugFixPreview['status'],
    reason: string | null = null,
  ): BugFixPreview => ({
    previewId: 'preview-1',
    status,
    failingTests: ['T#fails'],
    passingTests: ['T#passes'],
    reason,
    requestedAt: '2026-10-21T12:00:00Z',
    completedAt: null,
  });

  it('tells with its own copy that every test passes with the editor code', () => {
    expect(
      bugFixPreviewNotice(preview('INVALID', 'Every test passes with the original code')),
    ).toMatchObject({
      kind: 'warning',
      titleKey: 'practicalAuthoringV2.bugFixBaseline.previewInvalidTitle',
      detailKey: 'practicalAuthoringV2.bugFixBaseline.previewInvalid',
      params: {},
    });
  });

  it('uses localized generic copy for execution failures', () => {
    expect(bugFixPreviewNotice(preview('FAILED', 'Compilation failed'))).toMatchObject({
      kind: 'error',
      detailKey: 'practicalAuthoringV2.bugFixBaseline.previewFailed',
      params: {},
    });
  });
});

describe('bugFixRunStatus', () => {
  it('maps backend statuses to localized labels and kit tones', () => {
    expect(bugFixRunStatus(run('READY'), false, false)).toMatchObject({
      labelKey: 'practicalAuthoringV2.bugFixBaseline.status.READY',
      tone: 'success',
    });
    expect(bugFixRunStatus(run('INVALID'), false, false)).toMatchObject({
      labelKey: 'practicalAuthoringV2.bugFixBaseline.status.INVALID',
      tone: 'gold',
    });
    expect(bugFixRunStatus(run('FAILED'), false, false)).toMatchObject({
      labelKey: 'practicalAuthoringV2.bugFixBaseline.status.FAILED',
      tone: 'danger',
    });
    expect(bugFixRunStatus(run('PENDING'), false, false)).toMatchObject({
      labelKey: 'practicalAuthoringV2.bugFixBaseline.status.PENDING',
      tone: 'primary',
    });
  });

  it('distinguishes a missing run from a failed status read', () => {
    expect(bugFixRunStatus(null, true, false)).toMatchObject({
      labelKey: 'practicalAuthoringV2.bugFixBaseline.status.NOT_RUN',
      tone: 'neutral',
    });
    expect(bugFixRunStatus(null, false, true)).toMatchObject({
      labelKey: 'practicalAuthoringV2.bugFixBaseline.status.UNAVAILABLE',
      tone: 'neutral',
    });
  });
});

describe('bugFixPreviewStatus', () => {
  const preview = (status: BugFixBaselineStatus): BugFixPreview => ({
    previewId: 'preview-1',
    status,
    failingTests: [],
    passingTests: [],
    reason: null,
    requestedAt: '2026-10-21T12:01:00Z',
    completedAt: null,
  });

  it('shows the draft preview apart, without a badge when none was run', () => {
    expect(bugFixPreviewStatus(null, false)).toBeNull();
    expect(bugFixPreviewStatus(preview('READY'), false)).toMatchObject({
      labelKey: 'practicalAuthoringV2.bugFixBaseline.status.READY',
      tone: 'success',
    });
  });

  it('says the preview is unavailable when its read failed', () => {
    expect(bugFixPreviewStatus(null, true)).toMatchObject({
      labelKey: 'practicalAuthoringV2.bugFixBaseline.status.UNAVAILABLE',
      tone: 'neutral',
    });
  });
});

describe('bugFixPreviewProblem', () => {
  const file = (path: string, content = 'class A {}'): { path: string; content: string } => ({
    path,
    content,
  });
  const COMPLETE = [
    file('src/main/java/ar/edu/utn/Main.java'),
    file('src/test/java/ar/edu/utn/visible/MainVisibleTest.java'),
    file('tests/src/test/java/ar/edu/utn/hidden/MainHiddenTest.java'),
    file('tests/grading.yml', 'version: 1'),
  ];

  it('accepts a complete draft within the backend limits', () => {
    expect(bugFixPreviewProblem(COMPLETE)).toBeNull();
  });

  it('treats a production package named tests as production code', () => {
    expect(
      bugFixPreviewProblem([file('src/main/java/com/acme/tests/Main.java'), ...COMPLETE.slice(2)]),
    ).toBeNull();
  });

  it('reads backslash separators like the backend', () => {
    expect(
      bugFixPreviewProblem([
        file('src\\main\\java\\Main.java'),
        file('tests\\src\\test\\java\\HiddenTest.java'),
        file('tests\\grading.yml', 'version: 1'),
      ]),
    ).toBeNull();
  });

  it('rejects no files or more than 100', () => {
    expect(bugFixPreviewProblem([])).toBe(
      'practicalAuthoringV2.bugFixBaseline.previewLimits.files',
    );
    expect(
      bugFixPreviewProblem(Array.from({ length: 101 }, (_, index) => file(`src/A${index}.java`))),
    ).toBe('practicalAuthoringV2.bugFixBaseline.previewLimits.files');
  });

  it('rejects more than 512 KiB of UTF-8 source', () => {
    expect(bugFixPreviewProblem([file('src/A.java', 'ñ'.repeat(256 * 1024 + 1))])).toBe(
      'practicalAuthoringV2.bugFixBaseline.previewLimits.size',
    );
  });

  it('rejects a draft without production Java files', () => {
    expect(bugFixPreviewProblem([file('README.md'), ...COMPLETE.slice(1)].slice(0, 1))).toBe(
      'practicalAuthoringV2.bugFixBaseline.previewLimits.java',
    );
    expect(bugFixPreviewProblem(COMPLETE.slice(1))).toBe(
      'practicalAuthoringV2.bugFixBaseline.previewLimits.java',
    );
  });

  it('asks for a private test and a non-empty grading configuration', () => {
    expect(bugFixPreviewProblem([COMPLETE[0], COMPLETE[1], COMPLETE[3]])).toBe(
      'practicalAuthoringV2.bugFixBaseline.previewLimits.privateTests',
    );
    expect(bugFixPreviewProblem([COMPLETE[0], COMPLETE[2]])).toBe(
      'practicalAuthoringV2.bugFixBaseline.previewLimits.grading',
    );
    expect(bugFixPreviewProblem([COMPLETE[0], COMPLETE[2], file('tests/grading.yml', '  ')])).toBe(
      'practicalAuthoringV2.bugFixBaseline.previewLimits.grading',
    );
  });

  it('accepts the private tests of a Spring Boot component, where the backend moves them', () => {
    expect(
      bugFixPreviewProblem([
        file('components/api/src/main/java/ar/edu/utn/shipping/ShippingCalculator.java'),
        file('tests/components/api/src/test/java/ar/edu/utn/hidden/ShippingRulesTest.java'),
        file('tests/grading.yml', 'version: 1'),
      ]),
    ).toBeNull();
  });

  it('accepts the hidden Vitest file of a graded frontend next to a Java backend', () => {
    expect(
      bugFixPreviewProblem([
        COMPLETE[0],
        file('tests/components/web/tests/hidden/bug-fix.test.ts', 'it()'),
        COMPLETE[3],
      ]),
    ).toBeNull();
  });

  it('does not take a component file that is not a test as a private test', () => {
    expect(
      bugFixPreviewProblem([
        COMPLETE[0],
        file('tests/components/api/src/main/java/Helper.java'),
        file('tests/components/web/tests/hidden/helper.ts', ''),
        COMPLETE[3],
      ]),
    ).toBe('practicalAuthoringV2.bugFixBaseline.previewLimits.privateTests');
  });
});

describe('bugFixPreviewProblem for a TypeScript draft', () => {
  const ts = (
    path: string,
    content = 'export const a = 1;',
  ): { path: string; content: string } => ({
    path,
    content,
  });
  const COMPLETE = [
    ts('src/index.ts'),
    ts('visible/index.test.ts'),
    ts('tests/hidden/index.test.ts'),
    ts('tests/grading.yml', 'profile: node22-vitest'),
  ];
  const KEY = 'practicalAuthoringV2.bugFixBaseline.previewLimits';

  it('accepts the layout of the TypeScript template', () => {
    expect(bugFixPreviewProblem(COMPLETE, 'TYPESCRIPT')).toBeNull();
    expect(bugFixPreviewProblem(COMPLETE, 'typescript')).toBeNull();
  });

  it('is not satisfied by the Java rules, and Java is not satisfied by these', () => {
    expect(bugFixPreviewProblem(COMPLETE)).toBe(`${KEY}.java`);
    expect(bugFixPreviewProblem(COMPLETE, 'JAVA')).toBe(`${KEY}.java`);
  });

  it('asks for a TypeScript source, not counting tests, declarations or the wrapper', () => {
    expect(
      bugFixPreviewProblem(
        [
          ts('visible/index.test.ts'),
          ts('src/index.spec.ts'),
          ts('src/types.d.ts'),
          ts('tests/reference/index.ts'),
          ...COMPLETE.slice(2),
        ],
        'TYPESCRIPT',
      ),
    ).toBe(`${KEY}.typescript`);
  });

  it('asks for a private test under tests/hidden and a non-blank grading file', () => {
    expect(bugFixPreviewProblem([COMPLETE[0], COMPLETE[1], COMPLETE[3]], 'TYPESCRIPT')).toBe(
      `${KEY}.privateTestsTypescript`,
    );
    expect(
      bugFixPreviewProblem(
        [COMPLETE[0], ts('tests/other/index.test.ts'), COMPLETE[3]],
        'TYPESCRIPT',
      ),
    ).toBe(`${KEY}.privateTestsTypescript`);
    expect(bugFixPreviewProblem([COMPLETE[0], COMPLETE[2]], 'TYPESCRIPT')).toBe(`${KEY}.grading`);
  });

  it('reads backslash separators like the backend', () => {
    expect(
      bugFixPreviewProblem(
        [ts('src\\index.ts'), ts('tests\\hidden\\index.test.ts'), COMPLETE[3]],
        'TYPESCRIPT',
      ),
    ).toBeNull();
  });
});

describe('bugFixPreviewProblem for a JavaScript draft', () => {
  const js = (
    path: string,
    content = 'export const a = 1;',
  ): { path: string; content: string } => ({
    path,
    content,
  });
  const COMPLETE = [
    js('src/index.js'),
    js('visible/index.test.js'),
    js('tests/hidden/index.spec.js'),
    js('tests/grading.yml', 'profile: node22-vitest'),
  ];
  const KEY = 'practicalAuthoringV2.bugFixBaseline.previewLimits';

  it('accepts the layout of the JavaScript template, whatever the case of the language code', () => {
    expect(bugFixPreviewProblem(COMPLETE, 'JAVASCRIPT')).toBeNull();
    expect(bugFixPreviewProblem(COMPLETE, 'javascript')).toBeNull();
  });

  it('does not judge a JavaScript draft by the Java rules, which it never satisfies', () => {
    expect(bugFixPreviewProblem(COMPLETE)).toBe(`${KEY}.java`);
    expect(bugFixPreviewProblem(COMPLETE, 'JAVASCRIPT')).toBeNull();
  });

  it('asks for a JavaScript source, not counting tests or the wrapper', () => {
    expect(
      bugFixPreviewProblem(
        [
          js('visible/index.test.js'),
          js('src/index.spec.js'),
          js('src/index.test.mjs'),
          js('tests/reference/index.js'),
          ...COMPLETE.slice(2),
        ],
        'JAVASCRIPT',
      ),
    ).toBe(`${KEY}.javascript`);
  });

  it('counts a module or CommonJS source, like the backend does', () => {
    for (const path of ['src/index.mjs', 'src/index.cjs', 'src/lib/rules.js']) {
      expect(bugFixPreviewProblem([js(path), ...COMPLETE.slice(1)], 'JAVASCRIPT')).toBeNull();
    }
  });

  it('asks for a private test under tests/hidden and a non-blank grading file', () => {
    expect(bugFixPreviewProblem([COMPLETE[0], COMPLETE[1], COMPLETE[3]], 'JAVASCRIPT')).toBe(
      `${KEY}.privateTestsJavascript`,
    );
    expect(
      bugFixPreviewProblem(
        [COMPLETE[0], js('tests/other/index.spec.js'), COMPLETE[3]],
        'JAVASCRIPT',
      ),
    ).toBe(`${KEY}.privateTestsJavascript`);
    expect(bugFixPreviewProblem([COMPLETE[0], COMPLETE[2]], 'JAVASCRIPT')).toBe(`${KEY}.grading`);
  });

  it('reads backslash separators like the backend', () => {
    expect(
      bugFixPreviewProblem(
        [js('src\\index.js'), js('tests\\hidden\\index.spec.js'), COMPLETE[3]],
        'JAVASCRIPT',
      ),
    ).toBeNull();
  });
});

describe('bugFixSnapshotKey', () => {
  const a = { path: 'src/A.java', content: 'class A {}' };
  const b = { path: 'tests/grading.yml', content: 'version: 1' };

  it('ignores order and path separators but sees every edit', () => {
    const key = bugFixSnapshotKey([a, b]);

    expect(bugFixSnapshotKey([b, a])).toBe(key);
    expect(bugFixSnapshotKey([a, { ...b, path: 'tests\\grading.yml' }])).toBe(key);
    expect(bugFixSnapshotKey([a, { ...b, content: 'version: 2' }])).not.toBe(key);
    expect(bugFixSnapshotKey([a])).not.toBe(key);
  });
});

describe('bugFixPreviewNotice with visible and private tests', () => {
  const preview = (overrides: Partial<BugFixPreview>): BugFixPreview => ({
    previewId: 'p-1',
    status: 'INVALID',
    failingTests: [],
    passingTests: [],
    reason: null,
    requestedAt: '2026-10-01T12:00:00Z',
    completedAt: '2026-10-01T12:00:05Z',
    ...overrides,
  });

  it('says that only visible tests fail when no private test detects the bug', () => {
    const notice = bugFixPreviewNotice(
      preview({
        visibleTests: { failing: ['VisibleTest#a'], passing: [] },
        privateTests: { failing: [], passing: ['HiddenTest#b'] },
      }),
    );

    expect(notice?.detailKey).toBe('practicalAuthoringV2.bugFixBaseline.previewInvalidVisibleOnly');
    expectTranslation(notice!.detailKey);
  });

  it('keeps the generic message when every test passes', () => {
    expect(
      bugFixPreviewNotice(
        preview({
          visibleTests: { failing: [], passing: ['VisibleTest#a'] },
          privateTests: { failing: [], passing: ['HiddenTest#b'] },
        }),
      )?.detailKey,
    ).toBe('practicalAuthoringV2.bugFixBaseline.previewInvalid');
  });

  it.each([
    ['PRACTICAL_BUG_FIX_PREVIEW_COMPILATION_FAILED', 'previewCompilationFailed'],
    ['PRACTICAL_BUG_FIX_PREVIEW_NO_PRIVATE_TESTS', 'previewNoPrivateTests'],
    ['PRACTICAL_BUG_FIX_PREVIEW_TIMEOUT', 'errors.timeout'],
    ['UNKNOWN_NEW_ERROR', 'previewFailed'],
  ])('explains the failed execution using its stable code: %s', (errorCode, key) => {
    expect(
      bugFixPreviewNotice(preview({ status: 'FAILED', errorCode, reason: 'Untrusted diagnostics' }))
        ?.detailKey,
    ).toBe(`practicalAuthoringV2.bugFixBaseline.${key}`);
  });
  describe('preview stage failures', () => {
    it.each([
      ['GIT_CONFIGURATION', 'gitConfiguration'],
      ['SNAPSHOT_CREATION', 'snapshotCreation'],
      ['SNAPSHOT_PERSISTENCE', 'snapshotPersistence'],
      ['SANDBOX_DISPATCH', 'sandboxDispatch'],
    ])('explains %s without displaying server diagnostics', (stage, key) => {
      const notice = bugFixPreviewNotice(
        preview({
          status: 'FAILED',
          errorCode: 'PRACTICAL_PREVIEW_' + stage + '_FAILED',
          reason: 'private diagnostics',
        }),
      );
      expect(notice?.detailKey).toBe('practicalAuthoringV2.previewErrors.' + key);
      expectTranslation(notice!.detailKey);
      expect(JSON.stringify(notice)).not.toContain('private diagnostics');
    });
  });
});

describe('misplaced tests copy', () => {
  const LANGUAGE_SPECIFIC_FOLDERS = [
    'src/test/java',
    'tests/src/test/java',
    'tests/hidden',
    'tests/visible',
  ];

  it.each([
    'practicalAuthoringV2.bugFixBaseline.saveGate.misplaced',
    'practicalAuthoringV2.bugFixBaseline.previewMisplaced',
    'errors.byCode.PRACTICAL_TEST_SOURCE_MISPLACED',
  ])('stays neutral for C#, Java and JavaScript challenges: %s', key => {
    for (const dictionary of [es, en, pt]) {
      const text = translationOf(dictionary, key);
      for (const folder of LANGUAGE_SPECIFIC_FOLDERS) expect(text).not.toContain(folder);
      expect(text.toLowerCase()).toContain('test');
    }
  });

  it.each(['PRACTICAL_TEST_SOURCE_MISPLACED', 'PRACTICAL_MISPLACED_TEST_SOURCE'])(
    'maps %s to the same neutral copy whatever the challenge language',
    code => {
      const failure = new WriteHttpError(400, 'Raw backend detail', {
        code,
        type: undefined,
        title: undefined,
        detail: 'Raw backend detail',
        retryAfter: undefined,
      });
      expect(bugFixSaveRequestProblem(failure)).toBe(
        'practicalAuthoringV2.bugFixBaseline.saveGate.misplaced',
      );
      expect(bugFixPreviewRequestProblem(failure)).toBe(
        'practicalAuthoringV2.bugFixBaseline.previewMisplaced',
      );
      for (const dictionary of [es, en, pt]) {
        expect(translationOf(dictionary, bugFixSaveRequestProblem(failure)!)).not.toContain(
          'Raw backend detail',
        );
        expect(translationOf(dictionary, bugFixPreviewRequestProblem(failure))).not.toContain(
          'Raw backend detail',
        );
      }
    },
  );
});

describe('bugFixPreviewRequestProblem', () => {
  it.each([
    [400, 'PRACTICAL_TEST_SOURCE_MISPLACED', 'previewMisplaced'],
    [400, 'PRACTICAL_MISPLACED_TEST_SOURCE', 'previewMisplaced'],
    [400, 'PRACTICAL_BUG_FIX_PREVIEW_GRADING_INVALID', 'previewGradingInvalid'],
    [503, 'PRACTICAL_BUG_FIX_PREVIEW_GRADING_UNAVAILABLE', 'previewGradingUnavailable'],
    [400, 'https://example.test/problems/bug-fix-preview-grading-invalid', 'previewGradingInvalid'],
    [400, undefined, 'previewRejected'],
    [500, undefined, 'errors.serviceUnavailable'],
  ])('maps status %s and code %s to recovery copy', (status, code, key) => {
    const failure = new WriteHttpError(status, 'Untranslated server detail', {
      code,
      type: code,
      title: undefined,
      detail: undefined,
      retryAfter: undefined,
    });
    expect(bugFixPreviewRequestProblem(failure)).toBe(`practicalAuthoringV2.bugFixBaseline.${key}`);
  });
});

describe('a web stack that could not be run (no error code, backend-owned reason text)', () => {
  const STACKS_UNRESOLVED =
    'The challenge declares a web stack; its original code cannot be run without its stacks.';

  it('tells a failed baseline with the generic translated detail and never the raw reason', () => {
    const result = bugFixBaselineNotice(run('FAILED', { reason: STACKS_UNRESOLVED }), false);

    expect(result).toMatchObject({
      kind: 'error',
      detailKey: 'practicalAuthoringV2.bugFixBaseline.body.FAILED',
    });
    expect(JSON.stringify(result)).not.toContain('web stack');
    expectTranslation(result?.detailKey ?? '');
  });

  it('tells a failed preview the same way, whatever the stack text says', () => {
    const failed = {
      previewId: 'preview-1',
      status: 'FAILED',
      reason: STACKS_UNRESOLVED,
      errorCode: null,
      passingTests: [],
      failingTests: [],
    } as unknown as BugFixPreview;

    const result = bugFixPreviewNotice(failed);

    expect(result?.kind).toBe('error');
    expect(JSON.stringify(result)).not.toContain('web stack');
    expectTranslation(result?.detailKey ?? '');
    expectTranslation(result?.titleKey ?? '');
  });

  it('keeps the failure of a web challenge distinct from a compilation failure', () => {
    const web = bugFixBaselineNotice(run('FAILED', { reason: STACKS_UNRESOLVED }), false);
    const compile = bugFixBaselineNotice(
      run('FAILED', { errorCode: 'PRACTICAL_BUG_FIX_PREVIEW_COMPILATION_FAILED' }),
      false,
    );

    expect(web?.detailKey).not.toBe(compile?.detailKey);
  });

  it('tells the same run only once: the key repeats for the same run and outcome', () => {
    const first = bugFixBaselineNotice(run('FAILED', { reason: STACKS_UNRESOLVED }), false);
    const second = bugFixBaselineNotice(run('FAILED', { reason: 'another text' }), false);

    expect(second?.key).toBe(first?.key);
  });
});

describe('bugFixPreviewProblem for a C# draft', () => {
  const cs = (path: string, content = 'public class A {}'): { path: string; content: string } => ({
    path,
    content,
  });
  const COMPLETE = [
    cs('src/Exercise/Solution.cs'),
    cs('visible/AdditionTests.cs'),
    cs('tests/hidden/AdditionTests.cs'),
    cs('tests/grading.yml', 'profile: dotnet10-mstest'),
  ];
  const KEY = 'practicalAuthoringV2.bugFixBaseline.previewLimits';

  it('accepts the layout of the C# template, whatever the case of the language code', () => {
    expect(bugFixPreviewProblem(COMPLETE, 'CSHARP')).toBeNull();
    expect(bugFixPreviewProblem(COMPLETE, 'csharp')).toBeNull();
  });

  it('is not satisfied by the Java or TypeScript rules', () => {
    expect(bugFixPreviewProblem(COMPLETE, 'JAVA')).toBe(`${KEY}.java`);
    expect(bugFixPreviewProblem(COMPLETE, 'TYPESCRIPT')).toBe(`${KEY}.typescript`);
  });

  it('asks for a C# source, not counting tests, projects or the wrapper', () => {
    expect(
      bugFixPreviewProblem(
        [
          cs('src/Exercise/Exercise.csproj', '<Project/>'),
          cs('visible/AdditionTests.cs'),
          cs('src/Exercise/ExtraTests.cs'),
          cs('tests/reference/Solution.cs'),
          ...COMPLETE.slice(2),
        ],
        'CSHARP',
      ),
    ).toBe(`${KEY}.csharp`);
  });

  it('reads the extension, not any name that merely ends in "cs"', () => {
    expect(
      bugFixPreviewProblem([cs('src/Exercise/notes.specs'), ...COMPLETE.slice(1)], 'CSHARP'),
    ).toBe(`${KEY}.csharp`);
    expect(
      bugFixPreviewProblem(
        [COMPLETE[0], COMPLETE[1], cs('tests/hidden/data.docs'), COMPLETE[3]],
        'CSHARP',
      ),
    ).toBe(`${KEY}.privateTestsCsharp`);
  });

  it('asks for a private test under tests/hidden and a non-blank grading file', () => {
    expect(bugFixPreviewProblem([COMPLETE[0], COMPLETE[1], COMPLETE[3]], 'CSHARP')).toBe(
      `${KEY}.privateTestsCsharp`,
    );
    expect(
      bugFixPreviewProblem(
        [COMPLETE[0], cs('tests/hidden/HiddenTests.csproj', '<Project/>'), COMPLETE[3]],
        'CSHARP',
      ),
    ).toBe(`${KEY}.privateTestsCsharp`);
    expect(bugFixPreviewProblem([COMPLETE[0], COMPLETE[2]], 'CSHARP')).toBe(`${KEY}.grading`);
  });

  it('reads backslash separators like the backend', () => {
    expect(
      bugFixPreviewProblem(
        [cs('src\\Exercise\\Solution.cs'), cs('tests\\hidden\\AdditionTests.cs'), COMPLETE[3]],
        'CSHARP',
      ),
    ).toBeNull();
  });
});

describe('grading suite and unselected component refusals in the preview', () => {
  const refusal = (code: string, component?: string): WriteHttpError =>
    new WriteHttpError(422, 'Backend text', {
      code,
      type: undefined,
      title: undefined,
      detail: 'Backend text',
      retryAfter: undefined,
      component,
    });
  const NS = 'practicalAuthoringV2.bugFixBaseline';

  it.each([
    ['PRACTICAL_GRADING_SUITE_SPANS_COMPONENTS', 'previewSuiteSpansComponents'],
    ['PRACTICAL_GRADING_SUITE_WITHOUT_COMPONENT', 'previewSuiteWithoutComponent'],
    ['PRACTICAL_GRADING_SUITE_IN_SUPPORT_COMPONENT', 'previewSuiteInSupportComponent'],
    // Since #658 a preview refuses a suite map it cannot rewrite (issue #660).
    ['PRACTICAL_GRADING_SUITE_MAP_UNWRITABLE', 'previewSuiteMapUnwritable'],
  ])('maps %s for the draft preview', (code, key) => {
    const mapped = bugFixPreviewRequestProblem(refusal(code));
    expect(mapped).toBe(`${NS}.${key}`);
    for (const dictionary of [es, en, pt]) {
      expect(translationOf(dictionary, mapped)).not.toContain('guard');
    }
  });

  it('names the component of unselected private tests in both the preview and the save', () => {
    const failure = refusal('PRACTICAL_HIDDEN_TESTS_OF_UNSELECTED_COMPONENT', 'api');

    expect(bugFixPreviewRequestProblem(failure)).toBe(`${NS}.hiddenTestsUnselected`);
    expect(bugFixSaveRequestProblem(failure)).toBe(`${NS}.hiddenTestsUnselected`);
    expect(bugFixRequestProblemParams(failure)).toEqual({ component: 'api' });
    for (const dictionary of [es, en, pt]) {
      expect(translationOf(dictionary, `${NS}.hiddenTestsUnselected`)).toContain('{{component}}');
    }
  });

  it('uses the variant without a name when the body carries no component', () => {
    const failure = refusal('PRACTICAL_HIDDEN_TESTS_OF_UNSELECTED_COMPONENT');

    expect(bugFixPreviewRequestProblem(failure)).toBe(`${NS}.hiddenTestsUnselectedUnnamed`);
    expect(bugFixSaveRequestProblem(failure)).toBe(`${NS}.hiddenTestsUnselectedUnnamed`);
    expect(bugFixRequestProblemParams(failure)).toBeUndefined();
    for (const dictionary of [es, en, pt]) {
      expect(translationOf(dictionary, `${NS}.hiddenTestsUnselectedUnnamed`)).not.toContain('{{');
    }
  });
});

describe('missing grading selectors on BUG_FIX_PREVIEW_EXECUTION_INCOMPLETE', () => {
  const NS = 'practicalAuthoringV2.bugFixBaseline';
  const FILES: readonly WorkspaceFileDto[] = [
    {
      path: 'tests/src/test/java/ar/edu/utn/CalcTest.java',
      content: 'class CalcTest { @Test void adds() {} }',
    },
    {
      path: 'tests/grading.yml',
      content: [
        'schemaVersion: 1',
        'profile: java21-junit',
        'suites:',
        '  - id: core',
        '    points: 100',
        '    scoring: proportional',
        '    select:',
        '      classes:',
        '        - ar.edu.utn.CalcTest',
        '      methods:',
        '        - adds',
        '        - localGhostMethod',
        '',
      ].join('\n'),
    },
  ];
  const incompleteError = (missingSelectors?: readonly string[]): WriteHttpError =>
    new WriteHttpError(409, 'Raw backend message', {
      code: 'PRACTICAL_BUG_FIX_PREVIEW_EXECUTION_INCOMPLETE',
      type: undefined,
      title: undefined,
      detail: 'Raw backend message',
      retryAfter: undefined,
      missingSelectors,
    });

  it('prefers backend missingSelectors over local scanning when both exist', () => {
    const failure = incompleteError(['ar.edu.utn.CalcTest#backendReported']);

    expect(bugFixExecutionIncompleteMissing(failure, FILES)).toEqual([
      'ar.edu.utn.CalcTest#backendReported',
    ]);
    expect(bugFixSaveRequestProblem(failure, FILES)).toBe(
      `${NS}.errors.executionIncompleteMissingSelectors`,
    );
    expect(bugFixPreviewRequestProblem(failure, FILES)).toBe(
      `${NS}.errors.executionIncompleteMissingSelectors`,
    );
    expect(bugFixRequestProblemParams(failure, FILES)).toEqual({
      selectors: 'ar.edu.utn.CalcTest#backendReported',
    });
  });

  it('falls back to findMissingGradingSelectors(files) when backend omits missingSelectors', () => {
    const failure = incompleteError();

    expect(bugFixExecutionIncompleteMissing(failure, FILES)).toEqual([
      'ar.edu.utn.CalcTest#localGhostMethod',
    ]);
    expect(bugFixSaveRequestProblem(failure, FILES)).toBe(
      `${NS}.errors.executionIncompleteMissingSelectors`,
    );
    expect(bugFixPreviewRequestProblem(failure, FILES)).toBe(
      `${NS}.errors.executionIncompleteMissingSelectors`,
    );
    expect(bugFixAuthoringRequestProblem(failure, 'fallback', FILES)).toBe(
      `${NS}.errors.executionIncompleteMissingSelectors`,
    );
    expect(bugFixRequestProblemParams(failure, FILES)).toEqual({
      selectors: 'ar.edu.utn.CalcTest#localGhostMethod',
    });
  });

  it('keeps generic executionIncomplete when neither backend nor draft files report missing selectors', () => {
    const matchingFiles: readonly WorkspaceFileDto[] = [
      FILES[0],
      {
        path: 'tests/grading.yml',
        content: FILES[1].content.replace('        - localGhostMethod\n', ''),
      },
    ];
    const failure = incompleteError();

    expect(bugFixExecutionIncompleteMissing(failure, matchingFiles)).toEqual([]);
    expect(bugFixSaveRequestProblem(failure, matchingFiles)).toBe(
      `${NS}.errors.executionIncomplete`,
    );
    expect(bugFixPreviewRequestProblem(failure, matchingFiles)).toBe(
      `${NS}.errors.executionIncomplete`,
    );
    expect(bugFixRequestProblemParams(failure, matchingFiles)).toBeUndefined();
  });

  it('ignores files for unrelated error codes', () => {
    const unrelated = new WriteHttpError(409, 'Timeout', {
      code: 'PRACTICAL_BUG_FIX_PREVIEW_TIMEOUT',
      type: undefined,
      title: undefined,
      detail: 'Timeout',
      retryAfter: undefined,
      missingSelectors: ['ShouldBeIgnored#m'],
    });

    expect(bugFixExecutionIncompleteMissing(unrelated, FILES)).toEqual([]);
    expect(bugFixSaveRequestProblem(unrelated, FILES)).toBe(`${NS}.errors.timeout`);
    expect(bugFixRequestProblemParams(unrelated, FILES)).toBeUndefined();
  });

  it('supports executionIncompleteMissingSelectors in preview/baseline notices when files are given', () => {
    const previewFailure: BugFixPreview = {
      previewId: 'p-incomplete',
      status: 'FAILED',
      failingTests: [],
      passingTests: [],
      reason: null,
      errorCode: 'PRACTICAL_BUG_FIX_PREVIEW_EXECUTION_INCOMPLETE',
      requestedAt: '2026-10-21T12:00:00Z',
      completedAt: '2026-10-21T12:00:05Z',
    };
    const notice = bugFixPreviewNotice(previewFailure, FILES);
    const baseline = bugFixBaselineNotice(
      run('FAILED', { errorCode: 'PRACTICAL_BUG_FIX_PREVIEW_EXECUTION_INCOMPLETE' }),
      false,
      FILES,
    );

    expect(notice?.detailKey).toBe(`${NS}.errors.executionIncompleteMissingSelectors`);
    expect(notice?.params).toEqual({ selectors: 'ar.edu.utn.CalcTest#localGhostMethod' });
    expect(baseline?.detailKey).toBe(`${NS}.errors.executionIncompleteMissingSelectors`);
    expect(baseline?.params).toEqual({ selectors: 'ar.edu.utn.CalcTest#localGhostMethod' });
  });

  it('interpolates {{ selectors }} cleanly in es, en and pt without exposing raw placeholders', () => {
    const key = `${NS}.errors.executionIncompleteMissingSelectors`;
    const params = { selectors: 'ar.edu.utn.CalcTest#localGhostMethod' };

    for (const port of [spanishI18n(), englishI18n(), portugueseI18n()]) {
      const rendered = port.t(key, params);
      expect(rendered).toContain('ar.edu.utn.CalcTest#localGhostMethod');
      expect(rendered).not.toContain('{{');
    }
  });
});
