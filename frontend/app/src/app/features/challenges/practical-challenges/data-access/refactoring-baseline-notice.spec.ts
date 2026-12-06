import { describe, expect, it } from 'vitest';

import {
  RefactoringBaseline,
  RefactoringBaselineStatus,
  RefactoringMetrics,
  RefactoringPreview,
} from './challenge-authoring.models';
import { ChallengeAuthoringWriteError } from './challenge-authoring.service';
import {
  refactoringBaselineMatchesCommits,
  refactoringBaselineNotice,
  refactoringMetricsComparison,
  refactoringPreviewNotice,
  refactoringDraftPreviewProblem,
  refactoringPreviewProblem,
  refactoringPreviewRequestProblem,
  refactoringPreviewStatus,
  refactoringRunRequestProblem,
  refactoringRunStatus,
  refactoringSaveRequestProblem,
} from './refactoring-baseline-notice';
import { languageDefinition } from './language-registry';

const METRICS: RefactoringMetrics = {
  complexityScore: 45,
  styleScore: 70,
  cyclomaticComplexity: 12,
  maxNestingDepth: 3,
  complexityIssueCount: 4,
  styleIssueCount: 1,
};

const DRAFT_METRICS: RefactoringMetrics = {
  complexityScore: 52.5,
  styleScore: 70,
  cyclomaticComplexity: 10,
  maxNestingDepth: 3,
  complexityIssueCount: 2,
  styleIssueCount: 1,
};

const baseline = (
  status: RefactoringBaselineStatus,
  overrides: Partial<RefactoringBaseline> = {},
): RefactoringBaseline => ({
  baselineId: 'baseline-1',
  status,
  templateCommitSha: 'a'.repeat(40),
  testsCommitSha: 'b'.repeat(40),
  failingTests: [],
  passingTests: ['ar.edu.utn.MainTest#works'],
  metrics: METRICS,
  reason: null,
  requestedAt: '2026-10-21T12:00:00Z',
  completedAt: null,
  ...overrides,
});

const preview = (
  status: RefactoringBaselineStatus,
  overrides: Partial<RefactoringPreview> = {},
): RefactoringPreview => ({
  previewId: 'preview-1',
  status,
  metrics: DRAFT_METRICS,
  baselineMetrics: METRICS,
  complexityImprovementPct: 16.67,
  styleRegressionPct: 0,
  minComplexityImprovementPct: 10,
  maxStyleRegressionPct: 0,
  failingTests: [],
  passingTests: ['ar.edu.utn.MainTest#works'],
  reason: null,
  requestedAt: '2026-10-21T12:00:00Z',
  completedAt: null,
  ...overrides,
});

describe('refactoringBaselineNotice', () => {
  it('tells in green that the starter is valid and its metrics are frozen', () => {
    expect(refactoringBaselineNotice(baseline('READY'), false)).toEqual({
      key: 'baseline-1:READY',
      kind: 'success',
      titleKey: 'practicalAuthoringV2.refactoringBaseline.title.READY',
      detailKey: 'practicalAuthoringV2.refactoringBaseline.body.READY',
      params: { passing: 1, failing: 0 },
    });
  });

  it('warns when the suite or the analyzer rejects the starter', () => {
    expect(refactoringBaselineNotice(baseline('INVALID'), false)).toMatchObject({
      key: 'baseline-1:INVALID',
      kind: 'warning',
      titleKey: 'practicalAuthoringV2.refactoringBaseline.title.INVALID',
      detailKey: 'practicalAuthoringV2.refactoringBaseline.body.INVALID',
    });
  });

  it('uses the localized message of the stable terminal category', () => {
    expect(
      refactoringBaselineNotice(baseline('INVALID', { reasonCategory: 'OMITTED_TESTS' }), false),
    ).toMatchObject({
      detailKey: 'practicalAuthoringV2.refactoringBaseline.reason.OMITTED_TESTS',
    });
    expect(
      refactoringBaselineNotice(
        baseline('FAILED', { reasonCategory: 'COMPILATION_FAILED' }),
        false,
      ),
    ).toMatchObject({
      detailKey: 'practicalAuthoringV2.refactoringBaseline.reason.COMPILATION_FAILED',
    });
  });

  it('reports a failed run with its detail and a failed read', () => {
    expect(
      refactoringBaselineNotice(baseline('FAILED', { reason: 'does not compile' }), false),
    ).toMatchObject({
      kind: 'error',
      detailKey: 'practicalAuthoringV2.refactoringBaseline.body.FAILED',
      params: {},
    });
    expect(refactoringBaselineNotice(null, true)).toMatchObject({
      key: 'LOAD_FAILED',
      kind: 'error',
      titleKey: 'practicalAuthoringV2.refactoringBaseline.title.LOAD_FAILED',
    });
  });

  it('tells nothing while the run is pending or when there is none', () => {
    expect(refactoringBaselineNotice(baseline('PENDING'), false)).toBeNull();
    expect(refactoringBaselineNotice(null, false)).toBeNull();
  });

  it('warns that the run belongs to other commits and that the caller cannot read it', () => {
    expect(refactoringBaselineNotice(baseline('READY'), false, true)).toMatchObject({
      key: 'baseline-1:STALE',
      kind: 'warning',
      titleKey: 'practicalAuthoringV2.refactoringBaseline.title.STALE',
      detailKey: 'practicalAuthoringV2.refactoringBaseline.body.STALE',
    });
    expect(refactoringBaselineNotice(null, true, false, true)).toMatchObject({
      key: 'FORBIDDEN',
      kind: 'warning',
      titleKey: 'practicalAuthoringV2.refactoringBaseline.title.FORBIDDEN',
      detailKey: 'practicalAuthoringV2.refactoringBaseline.body.FORBIDDEN',
    });
  });
});

describe('refactoring baseline helpers', () => {
  it('does not accept a run without identity hash when a commit is unknown', () => {
    const run = baseline('READY');
    expect(refactoringBaselineMatchesCommits(run, null, null)).toBe(false);
    expect(refactoringBaselineMatchesCommits(run, run.templateCommitSha, null)).toBe(false);
    expect(refactoringBaselineMatchesCommits(run, null, run.testsCommitSha)).toBe(false);
  });

  it('keeps the legacy commit fallback when both commits are known', () => {
    const run = baseline('READY');
    expect(refactoringBaselineMatchesCommits(run, run.templateCommitSha, run.testsCommitSha)).toBe(
      true,
    );
    expect(refactoringBaselineMatchesCommits(run, 'other', run.testsCommitSha)).toBe(false);
    expect(refactoringBaselineMatchesCommits(run, run.templateCommitSha, 'other')).toBe(false);
  });

  it('uses the identity hash even when the commit headers are missing', () => {
    const run = baseline('READY', { sourceHash: 'source-hash' });
    expect(refactoringBaselineMatchesCommits(run, null, null, 'source-hash')).toBe(true);
    expect(refactoringBaselineMatchesCommits(run, null, null, 'other-hash')).toBe(false);
    expect(refactoringBaselineMatchesCommits(run, null, 'other-tests', 'source-hash')).toBe(false);
  });

  it('maps run refusals by their stable code instead of a generic message', () => {
    const error = (status: number, code: string): ChallengeAuthoringWriteError =>
      new ChallengeAuthoringWriteError(status, 'Failed', {
        code,
        type: undefined,
        title: undefined,
        detail: undefined,
        retryAfter: undefined,
      });

    expect(
      refactoringRunRequestProblem(error(409, 'PRACTICAL_REFACTORING_TEMPLATE_NOT_SAVED')),
    ).toBe('practicalAuthoringV2.refactoringBaseline.runTemplateNotSaved');
    expect(
      refactoringRunRequestProblem(error(403, 'PRACTICAL_REFACTORING_BASELINE_FORBIDDEN')),
    ).toBe('practicalAuthoringV2.refactoringBaseline.runForbidden');
    expect(
      refactoringRunRequestProblem(error(409, 'PRACTICAL_REFACTORING_BASELINE_NOT_FOUND')),
    ).toBe('practicalAuthoringV2.refactoringBaseline.runNotFound');
    expect(refactoringRunRequestProblem(error(409, 'PRACTICAL_NOT_REFACTORING_CHALLENGE'))).toBe(
      'practicalAuthoringV2.refactoringBaseline.runNotRefactoring',
    );
  });

  it('maps preview refusals by their stable code', () => {
    const error = (status: number, code: string): ChallengeAuthoringWriteError =>
      new ChallengeAuthoringWriteError(status, 'Failed', {
        code,
        type: undefined,
        title: undefined,
        detail: undefined,
        retryAfter: undefined,
      });

    expect(
      refactoringPreviewRequestProblem(error(409, 'PRACTICAL_REFACTORING_BASELINE_NOT_READY')),
    ).toBe('practicalAuthoringV2.refactoringBaseline.previewBaselineNotReady');
    expect(
      refactoringPreviewRequestProblem(
        error(409, 'PRACTICAL_REFACTORING_PREVIEW_LANGUAGE_UNSUPPORTED'),
      ),
    ).toBe('practicalAuthoringV2.refactoringBaseline.previewLanguageUnsupported');
    expect(
      refactoringPreviewRequestProblem(error(400, 'PRACTICAL_REFACTORING_PREVIEW_INVALID')),
    ).toBe('practicalAuthoringV2.refactoringBaseline.previewRejected');
    expect(
      refactoringPreviewRequestProblem(error(403, 'PRACTICAL_REFACTORING_BASELINE_FORBIDDEN')),
    ).toBe('practicalAuthoringV2.refactoringBaseline.previewForbidden');
  });

  it('names the refactoring policy when the save is incomplete', () => {
    const failure = new ChallengeAuthoringWriteError(400, 'Incomplete', {
      code: 'PRACTICAL_CHALLENGE_CONTENT_INCOMPLETE',
      type: undefined,
      title: undefined,
      detail: undefined,
      retryAfter: undefined,
    });

    expect(refactoringSaveRequestProblem(failure)).toBe(
      'practicalAuthoringV2.refactoringBaseline.saveIncomplete',
    );
  });
});

describe('refactoringPreviewNotice', () => {
  it('tells in green how many regression tests pass with the draft', () => {
    expect(refactoringPreviewNotice(preview('READY'))).toEqual({
      key: 'preview-1:READY',
      kind: 'success',
      titleKey: 'practicalAuthoringV2.refactoringBaseline.previewFinished',
      detailKey: 'practicalAuthoringV2.refactoringBaseline.previewSummary',
      params: { passing: 1, failing: 0 },
    });
  });

  it('warns with its own copy when the draft does not pass the suite', () => {
    expect(
      refactoringPreviewNotice(preview('INVALID', { failingTests: ['T#fails'] })),
    ).toMatchObject({
      key: 'preview-1:INVALID',
      kind: 'warning',
      titleKey: 'practicalAuthoringV2.refactoringBaseline.previewInvalidTitle',
      detailKey: 'practicalAuthoringV2.refactoringBaseline.previewInvalid',
      params: {},
    });
  });

  it('uses localized generic copy for execution failures', () => {
    expect(
      refactoringPreviewNotice(preview('FAILED', { reason: 'Compilation failed' })),
    ).toMatchObject({
      kind: 'error',
      titleKey: 'practicalAuthoringV2.refactoringBaseline.previewFailedTitle',
      detailKey: 'practicalAuthoringV2.refactoringBaseline.previewFailed',
      params: {},
    });
  });

  it('tells nothing while the preview is pending or when there is none', () => {
    expect(refactoringPreviewNotice(preview('PENDING'))).toBeNull();
    expect(refactoringPreviewNotice(null)).toBeNull();
  });
});

describe('refactoringRunStatus', () => {
  it('maps backend statuses to localized labels and kit tones', () => {
    expect(refactoringRunStatus(baseline('READY'), false, false)).toMatchObject({
      labelKey: 'practicalAuthoringV2.refactoringBaseline.status.READY',
      tone: 'success',
    });
    expect(refactoringRunStatus(baseline('INVALID'), false, false)).toMatchObject({
      labelKey: 'practicalAuthoringV2.refactoringBaseline.status.INVALID',
      tone: 'gold',
    });
    expect(refactoringRunStatus(baseline('FAILED'), false, false)).toMatchObject({
      labelKey: 'practicalAuthoringV2.refactoringBaseline.status.FAILED',
      tone: 'danger',
    });
    expect(refactoringRunStatus(baseline('PENDING'), false, false)).toMatchObject({
      labelKey: 'practicalAuthoringV2.refactoringBaseline.status.PENDING',
      tone: 'primary',
    });
  });

  it('distinguishes a missing run from a failed status read', () => {
    expect(refactoringRunStatus(null, true, false)).toMatchObject({
      labelKey: 'practicalAuthoringV2.refactoringBaseline.status.NOT_RUN',
      tone: 'neutral',
    });
    expect(refactoringRunStatus(null, false, true)).toMatchObject({
      labelKey: 'practicalAuthoringV2.refactoringBaseline.status.UNAVAILABLE',
      tone: 'neutral',
    });
  });

  it('shows a pending run while a save waits for its own validation', () => {
    expect(refactoringRunStatus(null, false, false, true)).toMatchObject({
      labelKey: 'practicalAuthoringV2.refactoringBaseline.status.PENDING',
      tone: 'primary',
    });
  });

  it('marks a delayed run and an outdated run without treating them as errors', () => {
    expect(refactoringRunStatus(null, false, false, true, true)).toMatchObject({
      labelKey: 'practicalAuthoringV2.refactoringBaseline.status.PENDING_DELAYED',
      tone: 'gold',
    });
    expect(refactoringRunStatus(baseline('READY'), false, false, false, false, true)).toMatchObject(
      {
        labelKey: 'practicalAuthoringV2.refactoringBaseline.status.STALE',
        tone: 'gold',
      },
    );
  });

  it('shows a forbidden run instead of claiming it never ran', () => {
    expect(refactoringRunStatus(null, true, false, false, false, false, true)).toMatchObject({
      labelKey: 'practicalAuthoringV2.refactoringBaseline.status.FORBIDDEN',
      tone: 'gold',
    });
  });
});

describe('refactoringPreviewStatus', () => {
  it('shows the draft preview apart, without a badge when none was run', () => {
    expect(refactoringPreviewStatus(null, false)).toBeNull();
    expect(refactoringPreviewStatus(preview('READY'), false)).toMatchObject({
      labelKey: 'practicalAuthoringV2.refactoringBaseline.draftStatus.READY',
      tone: 'success',
    });
  });

  it('says the preview is unavailable when its read failed', () => {
    expect(refactoringPreviewStatus(null, true)).toMatchObject({
      labelKey: 'practicalAuthoringV2.refactoringBaseline.status.UNAVAILABLE',
      tone: 'neutral',
    });
  });
});

describe('refactoringPreviewProblem', () => {
  const file = (path: string, content = 'class A {}'): { path: string; content: string } => ({
    path,
    content,
  });
  const java = languageDefinition('JAVA');
  const javascript = languageDefinition('JAVASCRIPT');

  it('accepts Java sources within the backend limits', () => {
    expect(refactoringPreviewProblem([file('src/A.java'), file('README.md')], java)).toBeNull();
  });

  it('accepts JavaScript sources within the backend limits', () => {
    expect(
      refactoringPreviewProblem([file('src/index.js'), file('README.md')], javascript),
    ).toBeNull();
  });

  it('rejects no files or more than 100', () => {
    expect(refactoringPreviewProblem([], java)).toMatchObject({
      key: 'practicalAuthoringV2.refactoringBaseline.previewLimits.files',
    });
    expect(
      refactoringPreviewProblem(
        Array.from({ length: 101 }, (_, index) => file(`src/A${index}.java`)),
        java,
      ),
    ).toMatchObject({ key: 'practicalAuthoringV2.refactoringBaseline.previewLimits.files' });
  });

  it('rejects more than 512 KiB of UTF-8 source', () => {
    expect(
      refactoringPreviewProblem([file('src/A.java', 'ñ'.repeat(256 * 1024 + 1))], java),
    ).toMatchObject({ key: 'practicalAuthoringV2.refactoringBaseline.previewLimits.size' });
  });

  it('rejects a draft without source files for the challenge language', () => {
    expect(refactoringPreviewProblem([file('README.md')], java)).toMatchObject({
      key: 'practicalAuthoringV2.refactoringBaseline.previewLimits.source',
    });
    expect(refactoringPreviewProblem([file('src/A.java')], javascript)).toMatchObject({
      key: 'practicalAuthoringV2.refactoringBaseline.previewLimits.source',
    });
  });

  it('rejects a production path whose folder is named tests, as the backend does', () => {
    expect(
      refactoringPreviewProblem(
        [file('src/A.java'), file('src/main/java/app/tests/Helper.java')],
        java,
      ),
    ).toMatchObject({
      key: 'practicalAuthoringV2.refactoringBaseline.previewTestPath',
      params: { path: 'src/main/java/app/tests/Helper.java' },
    });
    expect(
      refactoringPreviewProblem([file('src/index.js'), file('src/tests/helper.js')], javascript),
    ).toMatchObject({
      key: 'practicalAuthoringV2.refactoringBaseline.previewTestPath',
      params: { path: 'src/tests/helper.js' },
    });
  });

  it('rejects an unsafe path before sending it', () => {
    expect(refactoringPreviewProblem([file('src/A.java'), file('../A.java')], java)).toMatchObject({
      key: 'practicalAuthoringV2.refactoringBaseline.previewUnsafePath',
      params: { path: '../A.java' },
    });
  });
});

describe('refactoringMetricsComparison', () => {
  it('reports no metrics until a baseline or a preview exists', () => {
    const comparison = refactoringMetricsComparison(null, null);

    expect(comparison.hasMetrics).toBe(false);
    expect(comparison.rows.map(row => row.key)).toEqual([
      'complexityScore',
      'styleScore',
      'cyclomaticComplexity',
      'maxNestingDepth',
      'complexityIssueCount',
      'styleIssueCount',
    ]);
    expect(comparison.rows.every(row => row.baseline === null && row.draft === null)).toBe(true);
    expect(comparison.complexityImprovementMet).toBeNull();
    expect(comparison.styleRegressionMet).toBeNull();
  });

  it('uses the saved baseline metrics when there is no preview yet', () => {
    const comparison = refactoringMetricsComparison(baseline('READY'), null);

    expect(comparison.hasMetrics).toBe(true);
    expect(comparison.hasBaseline).toBe(true);
    expect(comparison.rows.find(row => row.key === 'complexityScore')?.baseline).toBe(45);
    expect(comparison.rows.every(row => row.draft === null)).toBe(true);
  });

  it('does not present an INVALID baseline as a frozen baseline', () => {
    const comparison = refactoringMetricsComparison(
      baseline('INVALID'),
      preview('INVALID', { baselineMetrics: null }),
    );

    expect(comparison.hasBaseline).toBe(false);
    expect(comparison.rows.find(row => row.key === 'complexityScore')?.baseline).toBeNull();
    expect(comparison.rows.find(row => row.key === 'complexityScore')?.draft).toBe(52.5);
  });

  it('lets the preview baseline win and compares the draft against the thresholds', () => {
    const comparison = refactoringMetricsComparison(
      baseline('READY', { metrics: { ...METRICS, complexityScore: 20 } }),
      preview('READY'),
    );

    expect(comparison.rows.find(row => row.key === 'complexityScore')?.baseline).toBe(45);
    expect(comparison.rows.find(row => row.key === 'complexityScore')?.draft).toBe(52.5);
    expect(comparison.complexityImprovementPct).toBe(16.67);
    expect(comparison.minComplexityImprovementPct).toBe(10);
    expect(comparison.complexityImprovementMet).toBe(true);
    expect(comparison.styleRegressionPct).toBe(0);
    expect(comparison.maxStyleRegressionPct).toBe(0);
    expect(comparison.styleRegressionMet).toBe(true);
  });

  it('marks a draft that misses the policy thresholds', () => {
    const comparison = refactoringMetricsComparison(
      null,
      preview('READY', {
        complexityImprovementPct: 4,
        styleRegressionPct: 3,
        minComplexityImprovementPct: 10,
        maxStyleRegressionPct: 2,
      }),
    );

    expect(comparison.complexityImprovementMet).toBe(false);
    expect(comparison.styleRegressionMet).toBe(false);
  });

  it('cannot evaluate a threshold the backend did not report', () => {
    const comparison = refactoringMetricsComparison(
      null,
      preview('PENDING', {
        complexityImprovementPct: null,
        minComplexityImprovementPct: null,
        styleRegressionPct: null,
        maxStyleRegressionPct: null,
      }),
    );

    expect(comparison.complexityImprovementMet).toBeNull();
    expect(comparison.styleRegressionMet).toBeNull();
  });

  it('does not fall back to the saved baseline when the preview has none', () => {
    const comparison = refactoringMetricsComparison(
      baseline('READY'),
      preview('READY', { baselineMetrics: null }),
    );

    expect(comparison.hasBaseline).toBe(false);
    expect(comparison.hasMetrics).toBe(true);
    expect(comparison.rows.find(row => row.key === 'complexityScore')?.baseline).toBeNull();
    expect(comparison.rows.find(row => row.key === 'complexityScore')?.draft).toBe(52.5);
  });
});

describe('refactoring preview stage failures', () => {
  it.each([
    ['GIT_CONFIGURATION', 'gitConfiguration'],
    ['SNAPSHOT_CREATION', 'snapshotCreation'],
    ['SNAPSHOT_PERSISTENCE', 'snapshotPersistence'],
    ['SANDBOX_DISPATCH', 'sandboxDispatch'],
  ])('explains %s without displaying server diagnostics', (stage, key) => {
    const notice = refactoringPreviewNotice(
      preview('FAILED', {
        errorCode: 'PRACTICAL_PREVIEW_' + stage + '_FAILED',
        reason: 'private diagnostics',
      }),
    );
    expect(notice?.detailKey).toBe('practicalAuthoringV2.previewErrors.' + key);
    expect(JSON.stringify(notice)).not.toContain('private diagnostics');
  });
});

describe('refactoringDraftPreviewProblem', () => {
  const file = (path: string, content = 'class A {}'): { path: string; content: string } => ({
    path,
    content,
  });
  const java = languageDefinition('JAVA');
  const typescript = languageDefinition('TYPESCRIPT');
  const csharp = languageDefinition('CSHARP');

  it('accepts the complete draft, tests and configuration included', () => {
    expect(
      refactoringDraftPreviewProblem(
        [
          file('pom.xml'),
          file('src/main/java/A.java'),
          file('src/test/java/ATest.java'),
          file('tests/src/test/java/ar/edu/utn/hidden/ATest.java'),
          file('tests/grading.yml', 'x'),
          file('tests/refactoring.yml', 'x'),
        ],
        java,
      ),
    ).toBeNull();
  });

  it('accepts a complete TypeScript draft with its compiler configuration', () => {
    expect(
      refactoringDraftPreviewProblem(
        [
          file('package.json'),
          file('tsconfig.json'),
          file('src/index.ts'),
          file('tests/hidden/index.test.ts'),
          file('tests/grading.yml', 'x'),
          file('tests/refactoring.yml', 'x'),
        ],
        typescript,
      ),
    ).toBeNull();
  });

  it('rejects a TypeScript draft without its compiler configuration', () => {
    expect(
      refactoringDraftPreviewProblem(
        [
          file('package.json'),
          file('src/index.ts'),
          file('tests/hidden/index.test.ts'),
          file('tests/grading.yml', 'x'),
          file('tests/refactoring.yml', 'x'),
        ],
        typescript,
      )?.params,
    ).toEqual({ path: 'tsconfig.json' });
  });

  it('accepts a complete C# draft with its private project and locks', () => {
    expect(
      refactoringDraftPreviewProblem(
        [
          file('src/Exercise/Exercise.csproj'),
          file('src/Exercise/Solution.cs'),
          file('global.json'),
          file('NuGet.Config'),
          file('src/Exercise/packages.lock.json'),
          file('visible/VisibleTests.csproj'),
          file('visible/packages.lock.json'),
          file('tests/hidden/HiddenTests.csproj'),
          file('tests/hidden/packages.lock.json'),
          file('tests/hidden/AdditionTests.cs'),
          file('tests/grading.yml', 'x'),
          file('tests/refactoring.yml', 'x'),
        ],
        csharp,
      ),
    ).toBeNull();
  });

  it('rejects a C# draft without its private project', () => {
    expect(
      refactoringDraftPreviewProblem(
        [
          file('src/Exercise/Exercise.csproj'),
          file('src/Exercise/Solution.cs'),
          file('global.json'),
          file('NuGet.Config'),
          file('src/Exercise/packages.lock.json'),
          file('visible/VisibleTests.csproj'),
          file('visible/packages.lock.json'),
          file('tests/hidden/packages.lock.json'),
          file('tests/hidden/AdditionTests.cs'),
          file('tests/grading.yml', 'x'),
          file('tests/refactoring.yml', 'x'),
        ],
        csharp,
      )?.params,
    ).toEqual({ path: 'tests/hidden/HiddenTests.csproj' });
  });

  it('checks the descriptor under the backend component root', () => {
    expect(
      refactoringDraftPreviewProblem(
        [
          file('components/api/pom.xml'),
          file('components/api/src/main/java/A.java'),
          file('tests/src/test/java/ar/edu/utn/hidden/ATest.java'),
          file('tests/grading.yml', 'x'),
          file('tests/refactoring.yml', 'x'),
        ],
        java,
        'components/api',
      ),
    ).toBeNull();
    expect(
      refactoringDraftPreviewProblem(
        [file('pom.xml'), file('components/api/src/main/java/A.java')],
        java,
        'components/api',
      )?.params,
    ).toEqual({ path: 'components/api/pom.xml' });
  });

  it('accepts a private test under the backend component', () => {
    expect(
      refactoringDraftPreviewProblem(
        [
          file('components/api/pom.xml'),
          file('components/api/src/main/java/A.java'),
          file('tests/components/api/src/test/java/ar/edu/utn/hidden/ATest.java'),
          file('tests/grading.yml', 'x'),
          file('tests/refactoring.yml', 'x'),
        ],
        java,
        'components/api',
      ),
    ).toBeNull();
  });

  it('reports a missing private test', () => {
    expect(
      refactoringDraftPreviewProblem(
        [file('pom.xml'), file('src/main/java/A.java'), file('tests/grading.yml', 'x')],
        java,
      )?.params,
    ).toEqual({ path: 'tests/src/test/java/ar/edu/utn/hidden/' });
  });

  it('does not count a private test as the production source', () => {
    expect(
      refactoringDraftPreviewProblem(
        [
          file('pom.xml'),
          file('tests/src/test/java/ar/edu/utn/hidden/ATest.java'),
          file('tests/grading.yml', 'x'),
          file('tests/refactoring.yml', 'x'),
        ],
        java,
      )?.key,
    ).toContain('previewLimits.source');
  });

  it('requires the production source under the backend component', () => {
    expect(
      refactoringDraftPreviewProblem(
        [
          file('components/api/pom.xml'),
          file('tests/components/api/src/test/java/ar/edu/utn/hidden/ATest.java'),
          file('tests/grading.yml', 'x'),
          file('tests/refactoring.yml', 'x'),
        ],
        java,
        'components/api',
      )?.key,
    ).toContain('previewLimits.source');
  });

  it('still rejects unsafe paths, oversized drafts and drafts without sources', () => {
    expect(refactoringDraftPreviewProblem([file('../A.java')], java)?.key).toContain(
      'previewUnsafePath',
    );
    expect(
      refactoringDraftPreviewProblem([file('src/A.java', 'x'.repeat(600 * 1024))], java)?.key,
    ).toContain('previewLimits.size');
    expect(
      refactoringDraftPreviewProblem([file('pom.xml'), file('README.md')], java)?.key,
    ).toContain('previewLimits.source');
  });
});
