import { findMissingGradingSelectors } from '../auto-grading/data-access/grading-selector-check';

import { httpStatus } from './attempt-workspace.state';
import { BugFixBaseline, BugFixPreview } from './challenge-authoring.models';
import { WorkspaceFileDto } from './practical-challenges.models';
import { previewExecutionErrorKey } from './preview-execution-error';
import { WriteHttpError, WriteHttpResponseError, writeHttpFailure } from './write-http-error';

/** How often a pending run against the original code is read again, in milliseconds. */
export const BUG_FIX_BASELINE_POLL_MS = 4000;

/** Stop waiting after five minutes and let the professor retry a missing or stuck run. */
export const BUG_FIX_BASELINE_TIMEOUT_MS = 5 * 60 * 1000;

/** Where the grading configuration of a draft sits, inside the private tests wrapper. */
export const BUG_FIX_GRADING_PATH = 'tests/grading.yml';

/** Source root of the private Java tests, inside the wrapper. */
const PRIVATE_JAVA_ROOT = 'tests/src/test/java/';

/**
 * Private tests of one component of a composed draft (`tests/components/<id>/...`): the Java tests of a stack or
 * console backend under `src/test/java/`, and the Vitest files of a graded frontend under `tests/hidden/`. The
 * backend moves the classic hidden tests of a stack template here and accepts them in a draft preview.
 */
const PRIVATE_COMPONENT_TEST =
  /^tests\/components\/[^/]+\/(?:src\/test\/java\/.+\.java|tests\/hidden\/.+\.(?:test|spec)\.[mc]?[jt]s)$/i;

/** Source root of the private TypeScript tests, inside the wrapper. */
const PRIVATE_TYPESCRIPT_ROOT = 'tests/hidden/';

/** Source root of the private C# tests, inside the wrapper. */
const PRIVATE_CSHARP_ROOT = 'tests/hidden/';

/** Source root of the private JavaScript tests, inside the wrapper. */
const PRIVATE_JAVASCRIPT_ROOT = 'tests/hidden/';

/** Most files a draft preview may send, as the backend accepts them. */
export const BUG_FIX_PREVIEW_MAX_FILES = 100;

/** Most UTF-8 bytes of source a draft preview may send, as the backend accepts them. */
export const BUG_FIX_PREVIEW_MAX_BYTES = 512 * 1024;

/** Dictionary prefix of the notices. */
const KEY = 'practicalAuthoringV2.bugFixBaseline';

/** Recovery copy shared by completed previews and authoritative save refusals. */
const EXECUTION_ERRORS: Readonly<Record<string, string>> = {
  BUG_FIX_PREVIEW_COMPILATION_FAILED: 'previewCompilationFailed',
  BUG_FIX_PREVIEW_NO_PRIVATE_TESTS: 'previewNoPrivateTests',
  BUG_FIX_PREVIEW_NO_TESTS: 'errors.noTests',
  BUG_FIX_PREVIEW_EXECUTION_INCOMPLETE: 'errors.executionIncomplete',
  BUG_FIX_PREVIEW_TIMEOUT: 'errors.timeout',
  BUG_FIX_PREVIEW_EXECUTION_UNAVAILABLE: 'errors.executionUnavailable',
  BUG_FIX_PREVIEW_GRADING_UNAVAILABLE: 'previewGradingUnavailable',
  BUG_FIX_PREVIEW_GRADING_INVALID: 'previewGradingInvalid',
  BUG_FIX_PREVIEW_TOO_LARGE: 'errors.tooLarge',
  BUG_FIX_PREVIEW_LANGUAGE_UNSUPPORTED: 'errors.languageUnsupported',
};

function normalizedCode(code: string | null | undefined): string | undefined {
  return code
    ?.split('/')
    .pop()
    ?.toUpperCase()
    .replaceAll('-', '_')
    .replace(/^PRACTICAL_/, '');
}

function requestCode(failure: unknown): string | undefined {
  const details = failure instanceof WriteHttpError ? failure : writeHttpFailure(failure)?.details;
  return normalizedCode(details?.code ?? details?.type);
}

/** Recovers from transport, permission, version and protocol errors without exposing server text. */
export function bugFixAuthoringRequestProblem(
  failure: unknown,
  fallback: string,
  files?: readonly WorkspaceFileDto[],
): string {
  const code = requestCode(failure);
  if (
    code === EXECUTION_INCOMPLETE &&
    bugFixExecutionIncompleteMissing(failure, files).length > 0
  ) {
    return `${KEY}.errors.executionIncompleteMissingSelectors`;
  }
  const keys: Readonly<Record<string, string>> = {
    TEST_SOURCE_MISPLACED: 'saveGate.misplaced',
    MISPLACED_TEST_SOURCE: 'saveGate.misplaced',
    CHALLENGE_CONTENT_INCOMPLETE: 'saveGate.incomplete',
    INCOMPLETE_CHALLENGE_CONTENT: 'saveGate.incomplete',
    WORKSPACE_PATH_INVALID: 'errors.invalidPath',
    INVALID_WORKSPACE_PATH: 'errors.invalidPath',
    VALIDATION_ERROR: 'errors.invalidDraft',
    REPOSITORY_CONFLICT: 'errors.versionConflict',
    TEMPLATE_COMMIT_INCOMPLETE: 'errors.partialSave',
    WORKSPACE_NOT_CONFIGURED: 'errors.repositoryUnavailable',
    BUG_FIX_TEMPLATE_NOT_SAVED: 'errors.notSaved',
    NOT_BUG_FIXING_CHALLENGE: 'errors.wrongChallengeType',
  };
  const key = code ? (EXECUTION_ERRORS[code] ?? keys[code]) : undefined;
  if (key) return `${KEY}.${key}`;
  if (failure instanceof WriteHttpResponseError) return `${KEY}.errors.unconfirmed`;
  switch (httpStatus(failure)) {
    case 0:
      return `${KEY}.errors.connection`;
    case 401:
      return `${KEY}.errors.sessionExpired`;
    case 403:
      return `${KEY}.errors.forbidden`;
    case 404:
      return `${KEY}.errors.notFound`;
    case 408:
    case 504:
      return `${KEY}.errors.timeout`;
    case 409:
    case 412:
      return `${KEY}.errors.versionConflict`;
    case 413:
      return `${KEY}.errors.tooLarge`;
    case 429:
      return `${KEY}.errors.rateLimited`;
    case 500:
    case 502:
    case 503:
      return `${KEY}.errors.serviceUnavailable`;
    default:
      return fallback;
  }
}

/**
 * Text for a failed read of the template files. A lapsed session and a denied permission say what
 * happened, but the rest of {@link bugFixAuthoringRequestProblem} speaks of a draft or of saving,
 * which a read has neither of, so every other failure keeps the plain load error.
 */
export function bugFixAuthoringReadProblem(failure: unknown, fallback: string): string {
  switch (httpStatus(failure)) {
    case 401:
      return `${KEY}.errors.sessionExpired`;
    case 403:
      return `${KEY}.errors.forbidden`;
    default:
      return fallback;
  }
}

/**
 * Component a refusal names, for the messages that interpolate it. The backend puts it in the problem body as
 * `component` (or `details.component`).
 * @param failure rejection of a preview or save request
 * @returns the component id, or undefined when the problem does not carry one
 */
export function bugFixRequestProblemComponent(failure: unknown): string | undefined {
  const details = failure instanceof WriteHttpError ? failure : writeHttpFailure(failure)?.details;
  const component = details?.component?.trim();
  return component === '' ? undefined : component;
}

/** Text parameters of a mapped problem key, for the translator. */
export type BugFixRequestProblemParams = { component: string } | { selectors: string };

/** Incomplete execution error code normalized from backend failures. */
const EXECUTION_INCOMPLETE = 'BUG_FIX_PREVIEW_EXECUTION_INCOMPLETE';

/** Private tests of a component that the evaluation does not select (named or not, depending on the body). */
const HIDDEN_TESTS_UNSELECTED = 'HIDDEN_TESTS_OF_UNSELECTED_COMPONENT';

/**
 * Missing selectors to surface when a request fails with `BUG_FIX_PREVIEW_EXECUTION_INCOMPLETE`:
 * prefers the structured `missingSelectors` sent by the backend and falls back to scanning the
 * draft's `tests/grading.yml` against its test files when the backend omits them.
 * @param failure rejection of a preview or save request
 * @param files current draft files, used as fallback when the error carries no selectors
 * @returns missing selectors in display order, or an empty array when none apply
 */
export function bugFixExecutionIncompleteMissing(
  failure: unknown,
  files?: readonly WorkspaceFileDto[],
): readonly string[] {
  if (requestCode(failure) !== EXECUTION_INCOMPLETE) {
    return [];
  }
  const details = failure instanceof WriteHttpError ? failure : writeHttpFailure(failure)?.details;
  const fromBackend = details?.missingSelectors?.map(item => item.trim()).filter(Boolean) ?? [];
  if (fromBackend.length > 0) {
    return fromBackend;
  }
  return files && files.length > 0 ? findMissingGradingSelectors(files) : [];
}

/**
 * Text parameters of a mapped problem key, for the pages to pass to the translator.
 * @param failure rejection of a preview or save request
 * @param files current draft files, used when `failure` has no backend `missingSelectors`
 * @returns `{ component }` or `{ selectors }` when the resolved key interpolates it, otherwise undefined
 */
export function bugFixRequestProblemParams(
  failure: unknown,
  files?: readonly WorkspaceFileDto[],
): BugFixRequestProblemParams | undefined {
  const code = requestCode(failure);
  if (code === EXECUTION_INCOMPLETE) {
    const missing = bugFixExecutionIncompleteMissing(failure, files);
    return missing.length > 0 ? { selectors: missing.join(', ') } : undefined;
  }
  if (code !== HIDDEN_TESTS_UNSELECTED) return undefined;
  const component = bugFixRequestProblemComponent(failure);
  return component ? { component } : undefined;
}

function hiddenTestsUnselectedKey(failure: unknown): string {
  return `${KEY}.${bugFixRequestProblemComponent(failure) ? 'hiddenTestsUnselected' : 'hiddenTestsUnselectedUnnamed'}`;
}

/** Maps authoritative save refusals to localized recovery instructions. */
export function bugFixSaveRequestProblem(
  failure: unknown,
  files?: readonly WorkspaceFileDto[],
): string | undefined {
  const code = requestCode(failure);
  switch (code) {
    case 'BUG_FIX_PREVIEW_REQUIRED':
      return `${KEY}.saveGate.required`;
    case 'BUG_FIX_PREVIEW_STALE':
      return `${KEY}.saveGate.stale`;
    case 'BUG_FIX_PREVIEW_PENDING':
      return `${KEY}.saveGate.pending`;
    case 'BUG_FIX_PREVIEW_INVALID':
      return httpStatus(failure) === 400 ? `${KEY}.errors.invalidDraft` : `${KEY}.saveGate.invalid`;
    case 'BUG_FIX_PREVIEW_FAILED':
      return `${KEY}.saveGate.failed`;
    case 'BUG_FIX_PREVIEW_COMPILATION_FAILED':
      return `${KEY}.saveGate.compilationFailed`;
    case 'BUG_FIX_PREVIEW_GRADING_INVALID':
      return `${KEY}.previewGradingInvalid`;
    case 'TEST_SOURCE_MISPLACED':
    case 'MISPLACED_TEST_SOURCE':
      return `${KEY}.saveGate.misplaced`;
    case 'CHALLENGE_CONTENT_INCOMPLETE':
    case 'INCOMPLETE_CHALLENGE_CONTENT':
      return `${KEY}.saveGate.incomplete`;
    case 'GRADING_SUITE_SPANS_COMPONENTS':
      return `${KEY}.saveGate.suiteSpansComponents`;
    case 'GRADING_SUITE_WITHOUT_COMPONENT':
      return `${KEY}.saveGate.suiteWithoutComponent`;
    case 'GRADING_SUITE_IN_SUPPORT_COMPONENT':
      return `${KEY}.saveGate.suiteInSupportComponent`;
    case 'GRADING_SUITE_MAP_UNWRITABLE':
      return `${KEY}.saveGate.suiteMapUnwritable`;
    case HIDDEN_TESTS_UNSELECTED:
      return hiddenTestsUnselectedKey(failure);
    default:
      return bugFixAuthoringRequestProblem(failure, 'practicalAuthoringV2.saveError', files);
  }
}

/** Maps stable preview rejection codes to recovery instructions in the active language. */
export function bugFixPreviewRequestProblem(
  failure: unknown,
  files?: readonly WorkspaceFileDto[],
): string {
  const code = requestCode(failure);
  if (code === 'TEST_SOURCE_MISPLACED' || code === 'MISPLACED_TEST_SOURCE') {
    return `${KEY}.previewMisplaced`;
  }
  switch (code) {
    case 'GRADING_SUITE_SPANS_COMPONENTS':
      return `${KEY}.previewSuiteSpansComponents`;
    case 'GRADING_SUITE_WITHOUT_COMPONENT':
      return `${KEY}.previewSuiteWithoutComponent`;
    case 'GRADING_SUITE_IN_SUPPORT_COMPONENT':
      return `${KEY}.previewSuiteInSupportComponent`;
    case 'GRADING_SUITE_MAP_UNWRITABLE':
      return `${KEY}.previewSuiteMapUnwritable`;
    case HIDDEN_TESTS_UNSELECTED:
      return hiddenTestsUnselectedKey(failure);
  }
  return bugFixAuthoringRequestProblem(
    failure,
    httpStatus(failure) === 400 ? `${KEY}.previewRejected` : `${KEY}.previewRequestFailed`,
    files,
  );
}

export interface BugFixRunStatusView {
  readonly labelKey: string;
  readonly tone: 'primary' | 'gold' | 'success' | 'danger' | 'neutral';
  readonly appearance: 'soft' | 'outline';
}

/**
 * Maps the saved validation (the run against the original code that opens the attempts) to
 * localized badge data. A draft preview never changes it: the backend keeps both apart.
 * @param baseline the last saved run, or null when there is none
 * @param notRun whether the template was never saved, so there is no run
 * @param loadFailed whether reading the run failed
 * @param awaitingRun whether a save or retry is still waiting for its own run
 * @returns the badge of the saved validation
 */
export function bugFixRunStatus(
  baseline: BugFixBaseline | null,
  notRun: boolean,
  loadFailed: boolean,
  awaitingRun = false,
): BugFixRunStatusView {
  if (awaitingRun && !loadFailed) return statusView('PENDING');
  if (!baseline) {
    return {
      labelKey: `${KEY}.status.${loadFailed && !notRun ? 'UNAVAILABLE' : 'NOT_RUN'}`,
      tone: 'neutral',
      appearance: 'outline',
    };
  }
  return statusView(baseline.status);
}

/**
 * Maps the last preview of the draft to localized badge data, apart from the saved validation.
 * @param preview the last preview, or null when there is none
 * @param loadFailed whether reading the preview failed
 * @returns the badge of the draft preview, or null when no preview was requested
 */
export function bugFixPreviewStatus(
  preview: BugFixPreview | null,
  loadFailed: boolean,
): BugFixRunStatusView | null {
  if (loadFailed) {
    return { labelKey: `${KEY}.status.UNAVAILABLE`, tone: 'neutral', appearance: 'outline' };
  }
  return preview ? statusView(preview.status) : null;
}

function statusView(status: BugFixBaseline['status']): BugFixRunStatusView {
  switch (status) {
    case 'PENDING':
      return { labelKey: `${KEY}.status.PENDING`, tone: 'primary', appearance: 'soft' };
    case 'READY':
      return { labelKey: `${KEY}.status.READY`, tone: 'success', appearance: 'soft' };
    case 'INVALID':
      return { labelKey: `${KEY}.status.INVALID`, tone: 'gold', appearance: 'soft' };
    case 'FAILED':
      return { labelKey: `${KEY}.status.FAILED`, tone: 'danger', appearance: 'soft' };
  }
}

/** Normalizes a repository path the way the backend reads it. */
const normalizePath = (path: string): string => path.replaceAll('\\', '/');

/** Whether a draft path belongs to the private tests wrapper. */
const isPrivatePath = (path: string): boolean =>
  normalizePath(path).toLowerCase().startsWith('tests/');

/** Whether a draft path is a test source outside the wrapper: the Maven test tree. */
const isVisibleTestPath = (path: string): boolean =>
  `/${normalizePath(path).toLowerCase()}`.includes('/src/test/');

/** What a draft needs, by language: the sources it counts, where the tests live and the notices it uses. */
interface DraftShape {
  /** Whether the path is a production source: of the language, outside the wrapper and not a test. */
  readonly isProduction: (path: string) => boolean;
  /** Whether the path is a private test source of the language. */
  readonly isPrivateTest: (path: string) => boolean;
  /** Dictionary suffix of the notice when no production source exists. */
  readonly sourceKey: string;
  /** Dictionary suffix of the notice when no private test exists. */
  readonly privateTestsKey: string;
}

const TYPESCRIPT_SOURCE = /\.(?:ts|mts|cts)$/i;

/** A source named like a test of the language: it is a test input wherever it sits. */
const TYPESCRIPT_TEST_NAME = /\.(?:test|spec)\.[mc]?ts$/i;

const JAVA_SHAPE: DraftShape = {
  isProduction: path =>
    normalizePath(path).endsWith('.java') && !isPrivatePath(path) && !isVisibleTestPath(path),
  isPrivateTest: path =>
    (normalizePath(path).startsWith(PRIVATE_JAVA_ROOT) && normalizePath(path).endsWith('.java')) ||
    PRIVATE_COMPONENT_TEST.test(normalizePath(path)),
  sourceKey: 'java',
  privateTestsKey: 'privateTests',
};

/** The layout of the TypeScript base template: sources in `src/`, `visible/` and the wrapper's `hidden/`. */
const TYPESCRIPT_SHAPE: DraftShape = {
  isProduction: path => {
    const normalized = normalizePath(path).toLowerCase();
    return (
      TYPESCRIPT_SOURCE.test(normalized) &&
      !normalized.endsWith('.d.ts') &&
      !isPrivatePath(path) &&
      !normalized.startsWith('visible/') &&
      !TYPESCRIPT_TEST_NAME.test(normalized)
    );
  },
  isPrivateTest: path =>
    normalizePath(path).startsWith(PRIVATE_TYPESCRIPT_ROOT) && TYPESCRIPT_SOURCE.test(path),
  sourceKey: 'typescript',
  privateTestsKey: 'privateTestsTypescript',
};

const CSHARP_SOURCE = /\.cs$/i;

/** A source named like a test of the language: it is a test input wherever it sits. */
const CSHARP_TEST_NAME = /Tests?\.cs$/i;

/** The layout of the C# base template: sources in `src/Exercise/`, `visible/` and the wrapper's `hidden/`. */
const CSHARP_SHAPE: DraftShape = {
  isProduction: path => {
    const normalized = normalizePath(path).toLowerCase();
    return (
      CSHARP_SOURCE.test(normalized) &&
      !isPrivatePath(path) &&
      !normalized.startsWith('visible/') &&
      !CSHARP_TEST_NAME.test(normalized)
    );
  },
  isPrivateTest: path =>
    normalizePath(path).startsWith(PRIVATE_CSHARP_ROOT) && CSHARP_SOURCE.test(path),
  sourceKey: 'csharp',
  privateTestsKey: 'privateTestsCsharp',
};

const JAVASCRIPT_SOURCE = /\.(?:js|mjs|cjs)$/i;

/** A source named like a test of the language: it is a test input wherever it sits. */
const JAVASCRIPT_TEST_NAME = /\.(?:test|spec)\.[mc]?js$/i;

/**
 * The layout of the JavaScript base template: sources in `src/`, `visible/` and the wrapper's `hidden/`. Like the
 * backend, any script outside the visible tree, the wrapper and the test names counts as production code.
 */
const JAVASCRIPT_SHAPE: DraftShape = {
  isProduction: path => {
    const normalized = normalizePath(path).toLowerCase();
    return (
      JAVASCRIPT_SOURCE.test(normalized) &&
      !isPrivatePath(path) &&
      !normalized.startsWith('visible/') &&
      !JAVASCRIPT_TEST_NAME.test(normalized)
    );
  },
  isPrivateTest: path =>
    normalizePath(path).startsWith(PRIVATE_JAVASCRIPT_ROOT) && JAVASCRIPT_SOURCE.test(path),
  sourceKey: 'javascript',
  privateTestsKey: 'privateTestsJavascript',
};

/** The draft shape of a language; Java, the language of every challenge before this one, is the default. */
function draftShapeOf(language: string | null | undefined): DraftShape {
  switch (language?.toUpperCase()) {
    case 'TYPESCRIPT':
      return TYPESCRIPT_SHAPE;
    case 'CSHARP':
      return CSHARP_SHAPE;
    case 'JAVASCRIPT':
      return JAVASCRIPT_SHAPE;
    default:
      return JAVA_SHAPE;
  }
}

/**
 * Checks a draft preview against what the backend needs, so the professor is told what to change
 * instead of a generic failure: between 1 and 100 files, at most 512 KiB, at least one production
 * source of the language, one private test under its private tree (`tests/src/test/java/` for Java,
 * `tests/hidden/` for TypeScript, JavaScript and C#) and a non-blank `tests/grading.yml`.
 * Production packages that merely contain a `tests` directory count as production code.
 * @param files the complete draft files the preview would send
 * @param language the language of the challenge; Java when it is not given
 * @returns the dictionary key of the problem, or null when the backend accepts the files
 */
export function bugFixPreviewProblem(
  files: readonly WorkspaceFileDto[],
  language?: string | null,
): string | null {
  const shape = draftShapeOf(language);
  if (files.length === 0 || files.length > BUG_FIX_PREVIEW_MAX_FILES) {
    return `${KEY}.previewLimits.files`;
  }
  const encoder = new TextEncoder();
  const bytes = files.reduce((total, file) => total + encoder.encode(file.content).length, 0);
  if (bytes > BUG_FIX_PREVIEW_MAX_BYTES) return `${KEY}.previewLimits.size`;
  if (!files.some(file => shape.isProduction(file.path)))
    return `${KEY}.previewLimits.${shape.sourceKey}`;
  if (!files.some(file => shape.isPrivateTest(file.path))) {
    return `${KEY}.previewLimits.${shape.privateTestsKey}`;
  }
  const grading = files.some(
    file =>
      normalizePath(file.path).toLowerCase() === BUG_FIX_GRADING_PATH && file.content.trim() !== '',
  );
  return grading ? null : `${KEY}.previewLimits.grading`;
}

/**
 * A stable fingerprint of the files a preview was requested with: the same files in any order and
 * with either path separator give the same key, any edit gives another. Comparing it with the
 * current editor files tells whether a result still refers to what the editor holds.
 * @param files the files of a snapshot
 * @returns the fingerprint
 */
export function bugFixSnapshotKey(files: readonly WorkspaceFileDto[]): string {
  return JSON.stringify(
    files
      .map(file => [normalizePath(file.path), file.content] as const)
      .sort(([left], [right]) => (left < right ? -1 : left > right ? 1 : 0)),
  );
}

/** A toast that tells how the run of the tests against the original code ended. */
export interface BugFixBaselineNotice {
  /** Identity of what it tells: the same run and outcome is told once. */
  readonly key: string;
  readonly kind: 'success' | 'warning' | 'error';
  readonly titleKey: string;
  readonly detailKey: string;
  readonly params: Readonly<Record<string, string | number>>;
}

/**
 * What to tell the professor about the last run against the original code of a bug-fixing
 * challenge: green when the tests detect the bug, a warning when none does, an error when the run
 * or its read failed. A run still pending, or none at all, tells nothing yet.
 * @param baseline the last run, or null when there is none
 * @param loadFailed whether reading the run failed
 * @returns the notice, or null when there is nothing to tell
 */
export function bugFixBaselineNotice(
  baseline: BugFixBaseline | null,
  loadFailed: boolean,
  files?: readonly WorkspaceFileDto[],
): BugFixBaselineNotice | null {
  if (loadFailed) {
    return notice('LOAD_FAILED', 'error', 'LOAD_FAILED', {});
  }
  if (!baseline || baseline.status === 'PENDING') return null;
  const key = `${baseline.baselineId}:${baseline.status}`;
  switch (baseline.status) {
    case 'READY':
      return notice(key, 'success', 'READY', {
        passing: baseline.passingTests.length,
        failing: baseline.failingTests.length,
      });
    case 'INVALID':
      return notice(key, 'warning', 'INVALID', {});
    default: {
      const missing = executionIncompleteNoticeMissing(baseline.errorCode, files);
      if (missing.length > 0) {
        return {
          ...notice(key, 'error', 'FAILED', { selectors: missing.join(', ') }),
          detailKey: `${KEY}.errors.executionIncompleteMissingSelectors`,
        };
      }
      return {
        ...notice(key, 'error', 'FAILED', {}),
        detailKey: `${KEY}.${EXECUTION_ERRORS[normalizedCode(baseline.errorCode) ?? ''] ?? 'body.FAILED'}`,
      };
    }
  }
}

/** Uses app translations for preview outcomes instead of displaying backend-owned reason text. */
export function bugFixPreviewNotice(
  preview: BugFixPreview | null,
  files?: readonly WorkspaceFileDto[],
): BugFixBaselineNotice | null {
  if (!preview || preview.status === 'PENDING') return null;
  const key = `${preview.previewId}:${preview.status}`;
  switch (preview.status) {
    case 'READY':
      return {
        key,
        kind: 'success',
        titleKey: `${KEY}.previewFinished`,
        detailKey: `${KEY}.previewSummary`,
        params: { passing: preview.passingTests.length, failing: preview.failingTests.length },
      };
    case 'INVALID':
      return {
        key,
        kind: 'warning',
        titleKey: `${KEY}.previewInvalidTitle`,
        detailKey: onlyVisibleFail(preview)
          ? `${KEY}.previewInvalidVisibleOnly`
          : `${KEY}.previewInvalid`,
        params: {},
      };
    default: {
      const missing = executionIncompleteNoticeMissing(preview.errorCode, files);
      if (missing.length > 0) {
        return {
          key,
          kind: 'error',
          titleKey: `${KEY}.previewFailedTitle`,
          detailKey: `${KEY}.errors.executionIncompleteMissingSelectors`,
          params: { selectors: missing.join(', ') },
        };
      }
      return {
        key,
        kind: 'error',
        titleKey: `${KEY}.previewFailedTitle`,
        detailKey:
          previewExecutionErrorKey(preview.errorCode) ??
          `${KEY}.${EXECUTION_ERRORS[normalizedCode(preview.errorCode) ?? ''] ?? 'previewFailed'}`,
        params: {},
      };
    }
  }
}

function executionIncompleteNoticeMissing(
  errorCode: string | null | undefined,
  files?: readonly WorkspaceFileDto[],
): readonly string[] {
  if (normalizedCode(errorCode) !== EXECUTION_INCOMPLETE || !files || files.length === 0) {
    return [];
  }
  return findMissingGradingSelectors(files);
}

/** Whether a preview failed only in tests visible to students, which prove nothing about the bug. */
function onlyVisibleFail(preview: BugFixPreview): boolean {
  return (preview.visibleTests?.failing.length ?? 0) > 0 && !preview.privateTests?.failing.length;
}

function notice(
  key: string,
  kind: BugFixBaselineNotice['kind'],
  outcome: string,
  params: Record<string, string | number>,
): BugFixBaselineNotice {
  return {
    key,
    kind,
    titleKey: `${KEY}.title.${outcome}`,
    detailKey: `${KEY}.body.${outcome}`,
    params,
  };
}
