/**
 * Domain models for the Virtual Peer Code Review (VPCR) practical challenge.
 *
 * The wire contract is snake_case. The application's case converter maps request bodies to
 * snake_case and response/error bodies to camelCase, so these models are camelCase throughout.
 */

export const VPCR_LANGUAGES = ['JAVA', 'JAVASCRIPT', 'TYPESCRIPT', 'CSHARP', 'SQL'] as const;

export type VpcrContentStatus = 'DRAFT' | 'READY';
export type VpcrDecision = 'APPROVE' | 'REQUEST_CHANGES' | 'COMMENT_ONLY';
export type VpcrSeverity = 'BLOCKER' | 'MAJOR' | 'MINOR' | 'SUGGESTION';
export type VpcrSide = 'OLD' | 'NEW';
export type VpcrTargetType = 'FILE' | 'PR_MESSAGE';
export type VpcrPrPart = 'TITLE' | 'DESCRIPTION' | 'BRANCH' | 'GENERAL';
export type VpcrBranchRole = 'SOURCE' | 'TARGET';
export type VpcrFileStatus = 'ADDED' | 'DELETED' | 'MODIFIED' | 'UNCHANGED';
export type VpcrDiffLineKind = 'ADD' | 'DEL' | 'CTX';
export type VpcrPrState = 'OPEN' | 'DRAFT' | 'MERGED' | 'CLOSED';
export type VpcrLanguage = (typeof VPCR_LANGUAGES)[number];

export const DEFAULT_VPCR_LANGUAGE: VpcrLanguage = 'JAVA';

export const VPCR_DECISIONS: readonly VpcrDecision[] = [
  'APPROVE',
  'REQUEST_CHANGES',
  'COMMENT_ONLY',
];
export const VPCR_SEVERITIES: readonly VpcrSeverity[] = ['BLOCKER', 'MAJOR', 'MINOR', 'SUGGESTION'];
export const VPCR_SIDES: readonly VpcrSide[] = ['OLD', 'NEW'];
export const VPCR_TARGET_TYPES: readonly VpcrTargetType[] = ['FILE', 'PR_MESSAGE'];
export const VPCR_PR_PARTS: readonly VpcrPrPart[] = ['TITLE', 'DESCRIPTION', 'BRANCH', 'GENERAL'];
export const VPCR_BRANCH_ROLES: readonly VpcrBranchRole[] = ['SOURCE', 'TARGET'];
export const VPCR_PR_STATES: readonly VpcrPrState[] = ['OPEN', 'DRAFT', 'MERGED', 'CLOSED'];
export const VPCR_LANGUAGE_EXTENSIONS: Readonly<Record<VpcrLanguage, readonly string[]>> = {
  JAVA: ['.java'],
  JAVASCRIPT: ['.js', '.mjs', '.cjs', '.jsx'],
  TYPESCRIPT: ['.ts', '.mts', '.cts', '.tsx'],
  CSHARP: ['.cs', '.csx'],
  SQL: ['.sql'],
};

export const VPCR_MAX_FILES = 10;
export const VPCR_MAX_FILE_BYTES = 128 * 1024;
export const VPCR_MAX_FILE_LINES = 1000;
export const VPCR_MAX_PATH_LENGTH = 512;
export const VPCR_MAX_COMMENTS = 50;
export const VPCR_MAX_BODY_CHARS = 2000;
export const VPCR_MAX_SUGGESTED_FIX_CHARS = 2000;
export const VPCR_MAX_SUMMARY_CHARS = 1000;

export const isVpcrLanguage = (value: unknown): value is VpcrLanguage =>
  typeof value === 'string' && (VPCR_LANGUAGES as readonly string[]).includes(value);

export interface VpcrPullRequest {
  readonly number: number | null;
  readonly title: string | null;
  readonly description: string | null;
  readonly author: string | null;
  readonly state: VpcrPrState | null;
  readonly headBranch: string | null;
  readonly baseBranch: string | null;
}

export interface VpcrFileInput {
  readonly path: string;
  readonly originalContent: string | null;
  readonly modifiedContent: string | null;
}

export interface VpcrExpectedFindingAnchorInput {
  readonly side: VpcrSide;
  readonly startLine: number;
  readonly endLine: number;
  readonly diffHash: string;
  readonly fingerprint: string;
}

export interface VpcrExpectedFindingInput {
  readonly title: string;
  readonly severity: VpcrSeverity;
  readonly filePath: string;
  readonly anchors: readonly VpcrExpectedFindingAnchorInput[];
  readonly explanation: string | null;
}

export interface VpcrReviewChallengeRequest {
  readonly title: string | null;
  readonly statement: string | null;
  readonly pullRequest: VpcrPullRequest | null;
  readonly conventions: readonly string[];
  readonly language: VpcrLanguage;
  readonly lockVersion: number | null;
  readonly files: readonly VpcrFileInput[];
  readonly expectedFindings: readonly VpcrExpectedFindingInput[] | null;
}

export interface VpcrReviewCommentInput {
  readonly filePath: string | null;
  readonly targetType: VpcrTargetType;
  readonly startLine: number | null;
  readonly endLine: number | null;
  readonly side: VpcrSide | null;
  readonly prPart: VpcrPrPart | null;
  readonly branchRole: VpcrBranchRole | null;
  readonly severity: VpcrSeverity;
  readonly body: string;
  readonly suggestedFix: string | null;
}

export interface VpcrReviewSubmissionRequest {
  readonly summary: string | null;
  readonly decision: VpcrDecision;
  readonly comments: readonly VpcrReviewCommentInput[];
}

export interface VpcrChallengeValidationProblem {
  readonly index: number | null;
  readonly field: string | null;
  readonly message: string | null;
}

export interface VpcrAnchorInput {
  readonly filePath: string;
  readonly side: VpcrSide;
  readonly startLine: number;
  readonly endLine: number;
}

export interface VpcrAnchorPreviewRequest {
  readonly content: VpcrReviewChallengeRequest;
  readonly anchor: VpcrAnchorInput;
}

export interface VpcrAnchorPreviewResponse {
  readonly diffHash: string;
  readonly fingerprint: string | null;
  readonly valid: boolean;
  readonly problems: readonly VpcrChallengeValidationProblem[];
}

export interface VpcrExpectedFindingAnchor {
  readonly side: VpcrSide | null;
  readonly startLine: number | null;
  readonly endLine: number | null;
  readonly diffHash: string | null;
  readonly fingerprint: string | null;
  readonly stale: boolean | null;
}

export interface VpcrExpectedFindingResponse {
  readonly title: string | null;
  readonly severity: VpcrSeverity | null;
  readonly filePath: string | null;
  readonly anchors: readonly VpcrExpectedFindingAnchor[];
  readonly explanation: string | null;
}

export interface VpcrReviewChallengeAuthoringResponse {
  readonly title: string | null;
  readonly statement: string | null;
  readonly language: string | null;
  readonly pullRequest: VpcrPullRequest | null;
  readonly conventions: readonly string[];
  readonly files: readonly VpcrFileInput[];
  readonly contentVersionId: string | null;
  readonly versionNumber: number | null;
  readonly lockVersion: number | null;
  readonly status: VpcrContentStatus | null;
  readonly contentHash: string | null;
  readonly diffHash: string | null;
  readonly problems: readonly VpcrChallengeValidationProblem[];
  readonly warnings: readonly VpcrChallengeValidationProblem[];
  readonly expectedFindings: readonly VpcrExpectedFindingResponse[];
}

export interface VpcrContentStatusResponse {
  readonly contentReady: boolean;
  readonly versionNumber: number | null;
}

export interface VpcrDiffLine {
  readonly kind: VpcrDiffLineKind;
  readonly oldLine: number | null;
  readonly newLine: number | null;
  readonly content: string;
  readonly noNewlineAtEndOfFile: boolean;
}

export interface VpcrDiffHunk {
  readonly oldStart: number;
  readonly oldCount: number;
  readonly newStart: number;
  readonly newCount: number;
  readonly lines: readonly VpcrDiffLine[];
}

export interface VpcrDiffFile {
  readonly path: string;
  readonly status: VpcrFileStatus;
  readonly additions: number;
  readonly deletions: number;
  readonly hunks: readonly VpcrDiffHunk[];
}

export interface VpcrReviewChallengePreviewResponse {
  readonly files: readonly VpcrDiffFile[];
  readonly warnings: readonly string[];
  readonly diffHash: string | null;
}

export interface VpcrSubmissionLimits {
  readonly maxComments: number;
  readonly maxBodyChars: number;
  readonly maxSuggestedFixChars: number;
  readonly maxSummaryChars: number;
}

export interface VpcrDiffResponse {
  readonly files: readonly VpcrDiffFile[];
}

export interface VpcrReviewContentStudentResponse {
  readonly contentVersionId: string | null;
  readonly title: string | null;
  readonly statement: string | null;
  readonly language: string | null;
  readonly pullRequest: VpcrPullRequest | null;
  readonly conventions: readonly string[];
  readonly severityScale: readonly VpcrSeverity[];
  readonly limits: VpcrSubmissionLimits;
  readonly diff: VpcrDiffResponse;
}

export interface VpcrReviewCommentResponse {
  readonly id: string | null;
  readonly position: number | null;
  readonly filePath: string | null;
  readonly targetType: VpcrTargetType | null;
  readonly startLine: number | null;
  readonly endLine: number | null;
  readonly side: VpcrSide | null;
  readonly prPart: VpcrPrPart | null;
  readonly branchRole: VpcrBranchRole | null;
  readonly severity: VpcrSeverity | null;
  readonly body: string | null;
  readonly suggestedFix: string | null;
}

export interface VpcrReviewSubmissionGrade {
  readonly quality: number | string | null;
  readonly source: string | null;
  readonly gradedAt: string | null;
}

export interface VpcrReviewSubmissionResponse {
  readonly id: string | null;
  readonly submissionId: string | null;
  readonly attemptId: string | null;
  readonly summary: string | null;
  readonly decision: VpcrDecision | null;
  readonly submittedAt: string | null;
  readonly status: string | null;
  readonly comments: readonly VpcrReviewCommentResponse[];
  readonly grade?: VpcrReviewSubmissionGrade | null;
}

export interface VpcrAuthoringForm {
  readonly title: string;
  readonly statement: string;
  readonly language: VpcrLanguage;
  readonly pullRequest: VpcrPullRequest;
  readonly conventions: readonly string[];
  readonly files: readonly VpcrFileInput[];
}

export interface VpcrExpectedFindingDraft {
  readonly id: string;
  readonly title: string;
  readonly severity: VpcrSeverity;
  readonly filePath: string;
  readonly explanation: string;
  readonly anchors: readonly VpcrExpectedFindingAnchorInput[];
}

export interface VpcrCommentDraft {
  readonly targetType: VpcrTargetType;
  readonly filePath: string;
  readonly side: VpcrSide;
  readonly startLine: number;
  readonly endLine: number;
  readonly prPart: VpcrPrPart;
  readonly branchRole: VpcrBranchRole | null;
  readonly severity: VpcrSeverity;
  readonly body: string;
  readonly suggestedFix: string;
}

export const VPCR_COMMENT_DEFAULT: VpcrCommentDraft = {
  targetType: 'FILE',
  filePath: '',
  side: 'NEW',
  startLine: 1,
  endLine: 1,
  prPart: 'GENERAL',
  branchRole: null,
  severity: 'MAJOR',
  body: '',
  suggestedFix: '',
};
export const isVpcrDecision = (value: unknown): value is VpcrDecision =>
  typeof value === 'string' && (VPCR_DECISIONS as readonly string[]).includes(value);

export const isVpcrSeverity = (value: unknown): value is VpcrSeverity =>
  typeof value === 'string' && (VPCR_SEVERITIES as readonly string[]).includes(value);

export const isVpcrSide = (value: unknown): value is VpcrSide =>
  typeof value === 'string' && (VPCR_SIDES as readonly string[]).includes(value);

export const isVpcrTargetType = (value: unknown): value is VpcrTargetType =>
  typeof value === 'string' && (VPCR_TARGET_TYPES as readonly string[]).includes(value);

export const isVpcrPrPart = (value: unknown): value is VpcrPrPart =>
  typeof value === 'string' && (VPCR_PR_PARTS as readonly string[]).includes(value);

export const isVpcrBranchRole = (value: unknown): value is VpcrBranchRole =>
  typeof value === 'string' && (VPCR_BRANCH_ROLES as readonly string[]).includes(value);

export const isVpcrPrState = (value: unknown): value is VpcrPrState =>
  typeof value === 'string' && (VPCR_PR_STATES as readonly string[]).includes(value);

export const normalizeLineEndings = (value: string | null): string | null =>
  value === null ? null : value.replace(/\r\n/g, '\n').replace(/\r/g, '\n');

export const vpcrFileByteLength = (value: string | null): number =>
  value === null ? 0 : new TextEncoder().encode(value).length;

export const vpcrFileLineCount = (value: string | null): number => {
  const normalized = normalizeLineEndings(value);
  if (!normalized) return 0;
  const parts = normalized.split('\n');
  return normalized.endsWith('\n') ? Math.max(0, parts.length - 1) : parts.length;
};

export const isVpcrFileChanged = (file: VpcrFileInput): boolean =>
  normalizeLineEndings(file.originalContent) !== normalizeLineEndings(file.modifiedContent);

export const isSafeVpcrPath = (
  path: string,
  language: VpcrLanguage = DEFAULT_VPCR_LANGUAGE,
): boolean => {
  const trimmed = path.trim();
  if (!trimmed || trimmed.length > VPCR_MAX_PATH_LENGTH) return false;
  if (trimmed.startsWith('/') || /^[A-Za-z]:/.test(trimmed) || trimmed.includes('\\')) return false;
  if (trimmed.split('/').some(part => part === '' || part === '.' || part === '..')) return false;
  return VPCR_LANGUAGE_EXTENSIONS[language].some(extension =>
    trimmed.toLowerCase().endsWith(extension),
  );
};

export interface VpcrFileProblem {
  readonly path: string;
  readonly message: string;
}

export const vpcrFileProblems = (
  files: readonly VpcrFileInput[],
  language: VpcrLanguage = DEFAULT_VPCR_LANGUAGE,
): readonly VpcrFileProblem[] => {
  const problems: VpcrFileProblem[] = [];
  if (files.length === 0) problems.push({ path: '', message: 'vpcr.validation.filesRequired' });
  if (files.length > VPCR_MAX_FILES)
    problems.push({ path: '', message: 'vpcr.validation.filesLimit' });
  const paths = new Set<string>();
  for (const file of files) {
    // The path is compared trimmed: two paths that only differ in the spaces
    // around them are the same file.
    const path = file.path.trim();
    if (!isSafeVpcrPath(path, language)) {
      problems.push({ path: file.path, message: 'vpcr.validation.invalidFileExtension' });
    } else if (paths.has(path)) {
      problems.push({ path: file.path, message: 'vpcr.validation.duplicatePath' });
    }
    paths.add(path);
    if (file.originalContent === null && file.modifiedContent === null) {
      problems.push({ path: file.path, message: 'vpcr.validation.fileContentRequired' });
    }
    if (
      vpcrFileByteLength(file.originalContent) > VPCR_MAX_FILE_BYTES ||
      vpcrFileByteLength(file.modifiedContent) > VPCR_MAX_FILE_BYTES
    ) {
      problems.push({ path: file.path, message: 'vpcr.validation.fileBytes' });
    }
    if (
      vpcrFileLineCount(file.originalContent) > VPCR_MAX_FILE_LINES ||
      vpcrFileLineCount(file.modifiedContent) > VPCR_MAX_FILE_LINES
    ) {
      problems.push({ path: file.path, message: 'vpcr.validation.fileLines' });
    }
  }
  return problems;
};

/**
 * A finding the service refuses: without a title, without a file of the draft, or without a
 * single line to point at. Shared so the checklist and the ready problems never disagree.
 */
export const isIncompleteVpcrFinding = (
  finding: VpcrExpectedFindingDraft,
  draftPaths: ReadonlySet<string>,
): boolean =>
  !finding.title.trim() ||
  !finding.filePath.trim() ||
  !draftPaths.has(finding.filePath.trim()) ||
  finding.anchors.length === 0;

export const vpcrReadyProblems = (
  files: readonly VpcrFileInput[],
  findings: readonly VpcrExpectedFindingDraft[],
  hasCurrentPreview: boolean,
  language: VpcrLanguage = DEFAULT_VPCR_LANGUAGE,
): readonly string[] => {
  const problems = vpcrFileProblems(files, language).map(problem => problem.message);
  if (!files.some(isVpcrFileChanged)) problems.push('vpcr.validation.fileChangeRequired');
  if (!hasCurrentPreview) problems.push('vpcr.validation.previewRequired');
  const paths = new Set(files.map(file => file.path.trim()));
  // Every finding is validated by the service, not only the best of them: one half-written or
  // pointing at a file that is no longer in the draft refuses the publication on its own.
  if (findings.some(finding => isIncompleteVpcrFinding(finding, paths))) {
    problems.push('vpcr.validation.findingIncomplete');
  }
  const validFinding = findings.some(
    finding =>
      finding.title.trim() &&
      finding.filePath.trim() &&
      finding.anchors.length > 0 &&
      finding.anchors.every(anchor => anchor.diffHash && anchor.fingerprint),
  );
  if (!validFinding) problems.push('vpcr.validation.findingRequired');
  return [...new Set(problems)];
};

export const toVpcrCommentInput = (draft: VpcrCommentDraft): VpcrReviewCommentInput =>
  draft.targetType === 'FILE'
    ? {
        filePath: draft.filePath,
        targetType: 'FILE',
        startLine: draft.startLine,
        endLine: draft.endLine,
        side: draft.side,
        prPart: null,
        branchRole: null,
        severity: draft.severity,
        body: draft.body,
        suggestedFix: draft.suggestedFix.trim() || null,
      }
    : {
        filePath: null,
        targetType: 'PR_MESSAGE',
        startLine: null,
        endLine: null,
        side: null,
        prPart: draft.prPart,
        branchRole: draft.prPart === 'BRANCH' ? draft.branchRole : null,
        severity: draft.severity,
        body: draft.body,
        suggestedFix: draft.suggestedFix.trim() || null,
      };

export const vpcrCommentProblems = (
  draft: VpcrCommentDraft,
  limits: VpcrSubmissionLimits,
): readonly string[] => {
  const problems: string[] = [];
  if (!draft.body.trim()) problems.push('vpcr.validation.commentBodyRequired');
  if (draft.body.length > limits.maxBodyChars) problems.push('vpcr.validation.commentBodyLimit');
  if (draft.suggestedFix.length > limits.maxSuggestedFixChars)
    problems.push('vpcr.validation.suggestedFixLimit');
  if (draft.targetType === 'FILE') {
    if (!draft.filePath.trim()) problems.push('vpcr.validation.fileRequired');
    if (!Number.isInteger(draft.startLine) || draft.startLine < 1)
      problems.push('vpcr.validation.startLineRequired');
    if (!Number.isInteger(draft.endLine) || draft.endLine < draft.startLine)
      problems.push('vpcr.validation.endLineRequired');
    if (!isVpcrSide(draft.side)) problems.push('vpcr.validation.sideRequired');
  } else {
    if (!isVpcrPrPart(draft.prPart)) problems.push('vpcr.validation.prPartRequired');
    if (draft.prPart === 'BRANCH' && !isVpcrBranchRole(draft.branchRole))
      problems.push('vpcr.validation.branchRoleRequired');
  }
  return problems;
};
