import {
  VpcrBranchRole,
  VpcrCommentDraft,
  VpcrDecision,
  VpcrExpectedFindingDraft,
  VpcrFileInput,
  VpcrLanguage,
  VpcrPrState,
  VpcrSide,
  isVpcrBranchRole,
  isVpcrDecision,
  isVpcrPrPart,
  isVpcrPrState,
  isVpcrLanguage,
  isVpcrSeverity,
  isVpcrSide,
  isVpcrTargetType,
} from './review-challenge.models';

export interface VpcrStudentDraft {
  readonly schemaVersion: 1;
  readonly contentVersionId: string;
  readonly comments: readonly VpcrCommentDraft[];
  /** The comment being written, so the text is not lost when the tab is reloaded. */
  readonly pendingComment?: VpcrCommentDraft | null;
  /** The decision the student picked, or null while they have not picked one yet. */
  readonly decision: VpcrDecision | null;
  readonly summary: string;
  readonly activeFile: string;
  readonly updatedAt: string;
}

export interface VpcrAuthoringDraft {
  readonly schemaVersion: 1;
  readonly contentVersionId: string | null;
  readonly language?: VpcrLanguage;
  readonly title: string;
  readonly statement: string;
  readonly conventionsText: string;
  readonly prNumber: string;
  readonly prTitle: string;
  readonly prDescription: string;
  readonly prAuthor: string;
  readonly prState: VpcrPrState;
  readonly headBranch: string;
  readonly baseBranch: string;
  readonly files: readonly VpcrFileInput[];
  readonly findings: readonly VpcrExpectedFindingDraft[];
  readonly activeFile: string;
  readonly activeFindingId: string;
  readonly anchorSide: VpcrSide;
  readonly anchorSelection: VpcrDraftSelection | null;
  readonly updatedAt: string;
}

export interface VpcrDraftSelection {
  readonly filePath: string;
  readonly side: VpcrSide;
  readonly startLine: number;
  readonly endLine: number;
}

export type VpcrDraftReadResult<T> =
  | { readonly kind: 'draft'; readonly value: T }
  | { readonly kind: 'empty' }
  | { readonly kind: 'invalid' }
  | { readonly kind: 'unavailable' };

/** A local draft older than this is not offered anymore: it belongs to a session long gone. */
const DRAFT_TTL_MS = 30 * 24 * 60 * 60 * 1000;

export const vpcrStudentDraftKey = (attemptId: string, contentVersionId: string): string =>
  `vpcr:attempt:${attemptId}:${contentVersionId}`;

export const vpcrAuthoringDraftKey = (
  challengeId: string,
  contentVersionId: string | null,
): string => `vpcr:authoring:${challengeId}:${contentVersionId ?? 'draft'}`;

export function readVpcrStudentDraft(key: string): VpcrDraftReadResult<VpcrStudentDraft> {
  return readDraft(key, isStudentDraft);
}

export function saveVpcrStudentDraft(key: string, draft: VpcrStudentDraft): boolean {
  return writeDraft(key, draft);
}

export function clearVpcrStudentDraft(key: string): boolean {
  return clearDraft(key);
}

export function readVpcrAuthoringDraft(key: string): VpcrDraftReadResult<VpcrAuthoringDraft> {
  return readDraft(key, isAuthoringDraft);
}

export function saveVpcrAuthoringDraft(key: string, draft: VpcrAuthoringDraft): boolean {
  return writeDraft(key, draft);
}

export function clearVpcrAuthoringDraft(key: string): boolean {
  return clearDraft(key);
}

function readDraft<T extends { readonly updatedAt: string }>(
  key: string,
  isDraft: (value: unknown) => value is T,
): VpcrDraftReadResult<T> {
  if (typeof localStorage === 'undefined') return { kind: 'unavailable' };

  let serialized: string | null;
  try {
    serialized = localStorage.getItem(key);
  } catch {
    return { kind: 'unavailable' };
  }
  if (serialized === null) return { kind: 'empty' };

  let value: unknown;
  try {
    value = JSON.parse(serialized);
  } catch {
    return discardInvalidDraft(key);
  }

  if (!isDraft(value)) return discardInvalidDraft(key);
  // An expired draft is dropped with the same message as an unreadable one: it would offer
  // edits nobody is waiting for, and it only grows the storage until a save is refused.
  const written = Date.parse(value.updatedAt);
  if (!Number.isFinite(written) || Date.now() - written > DRAFT_TTL_MS) {
    return discardInvalidDraft(key);
  }
  return { kind: 'draft', value };
}

function discardInvalidDraft<T>(key: string): VpcrDraftReadResult<T> {
  try {
    localStorage.removeItem(key);
    return { kind: 'invalid' };
  } catch {
    return { kind: 'unavailable' };
  }
}

function writeDraft<T>(key: string, draft: T): boolean {
  if (typeof localStorage === 'undefined') return false;
  try {
    localStorage.setItem(key, JSON.stringify(draft));
    return true;
  } catch {
    return false;
  }
}

function clearDraft(key: string): boolean {
  if (typeof localStorage === 'undefined') return false;
  try {
    localStorage.removeItem(key);
    return true;
  } catch {
    return false;
  }
}

function isStudentDraft(value: unknown): value is VpcrStudentDraft {
  if (!isRecord(value)) return false;
  return (
    value['schemaVersion'] === 1 &&
    isNonEmptyString(value['contentVersionId']) &&
    Array.isArray(value['comments']) &&
    value['comments'].every(isStudentComment) &&
    (value['pendingComment'] === undefined ||
      value['pendingComment'] === null ||
      isStudentComment(value['pendingComment'])) &&
    (value['decision'] === null || isVpcrDecision(value['decision'])) &&
    isString(value['summary']) &&
    isString(value['activeFile']) &&
    isString(value['updatedAt'])
  );
}

function isStudentComment(value: unknown): value is VpcrCommentDraft {
  if (!isRecord(value)) return false;
  return (
    isVpcrTargetType(value['targetType']) &&
    isString(value['filePath']) &&
    isVpcrSide(value['side']) &&
    isInteger(value['startLine']) &&
    isInteger(value['endLine']) &&
    isVpcrPrPart(value['prPart']) &&
    isNullableBranchRole(value['branchRole']) &&
    isVpcrSeverity(value['severity']) &&
    isString(value['body']) &&
    isString(value['suggestedFix'])
  );
}

function isAuthoringDraft(value: unknown): value is VpcrAuthoringDraft {
  if (!isRecord(value)) return false;
  return (
    value['schemaVersion'] === 1 &&
    isNullableString(value['contentVersionId']) &&
    (value['language'] === undefined || isVpcrLanguage(value['language'])) &&
    isString(value['title']) &&
    isString(value['statement']) &&
    isString(value['conventionsText']) &&
    isString(value['prNumber']) &&
    isString(value['prTitle']) &&
    isString(value['prDescription']) &&
    isString(value['prAuthor']) &&
    isVpcrPrState(value['prState']) &&
    isString(value['headBranch']) &&
    isString(value['baseBranch']) &&
    Array.isArray(value['files']) &&
    value['files'].every(isFileInput) &&
    Array.isArray(value['findings']) &&
    value['findings'].every(isExpectedFindingDraft) &&
    isString(value['activeFile']) &&
    isString(value['activeFindingId']) &&
    isVpcrSide(value['anchorSide']) &&
    (value['anchorSelection'] === null || isDraftSelection(value['anchorSelection'])) &&
    isString(value['updatedAt'])
  );
}

function isFileInput(value: unknown): value is VpcrFileInput {
  if (!isRecord(value)) return false;
  return (
    isString(value['path']) &&
    isNullableString(value['originalContent']) &&
    isNullableString(value['modifiedContent'])
  );
}

function isExpectedFindingDraft(value: unknown): value is VpcrExpectedFindingDraft {
  if (!isRecord(value)) return false;
  return (
    isString(value['id']) &&
    isString(value['title']) &&
    isVpcrSeverity(value['severity']) &&
    isString(value['filePath']) &&
    isString(value['explanation']) &&
    Array.isArray(value['anchors']) &&
    value['anchors'].every(isFindingAnchor)
  );
}

function isFindingAnchor(value: unknown): boolean {
  if (!isRecord(value)) return false;
  return (
    isVpcrSide(value['side']) &&
    isInteger(value['startLine']) &&
    isInteger(value['endLine']) &&
    isString(value['diffHash']) &&
    isString(value['fingerprint'])
  );
}

function isDraftSelection(value: unknown): value is VpcrDraftSelection {
  if (!isRecord(value)) return false;
  return (
    isString(value['filePath']) &&
    isVpcrSide(value['side']) &&
    isInteger(value['startLine']) &&
    isInteger(value['endLine'])
  );
}

function isNullableBranchRole(value: unknown): value is VpcrBranchRole | null {
  return value === null || isVpcrBranchRole(value);
}

function isRecord(value: unknown): value is Record<string, unknown> {
  return typeof value === 'object' && value !== null && !Array.isArray(value);
}

function isString(value: unknown): value is string {
  return typeof value === 'string';
}

function isNonEmptyString(value: unknown): value is string {
  return isString(value) && value.length > 0;
}

function isNullableString(value: unknown): value is string | null {
  return value === null || isString(value);
}

function isInteger(value: unknown): value is number {
  return typeof value === 'number' && Number.isInteger(value);
}
