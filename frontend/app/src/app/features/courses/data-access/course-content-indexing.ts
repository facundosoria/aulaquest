/**
 * What a teacher is told when the AI tutor cannot use a material yet.
 *
 * Pure rules, without Angular: the roadmap list and the resource wizard in edit mode read the same
 * answer. The texts live in the dictionaries; here only their keys are chosen.
 */

import type { SectionResource } from '../../roadmap/embeds/section-nodes/section-resource';
import type { CourseContent } from './course-content.models';

/** Indexing state of a resource as the embedded lists receive it. */
export interface ContentIndexing {
  readonly status: 'pending' | 'failed';
  /** The code llm-service reported; only meaningful with `failed`. */
  readonly reason: string | null;
}

/** The part of a resource that decides which action fixes it. */
export type IndexingResourceKind = Pick<SectionResource, 'kind' | 'repository'>;

/** What the teacher can do about a failed material. */
export type IndexingAction =
  'reupload' | 'changeLink' | 'changeRepositorySelection' | 'contactSupport' | 'generic';

/** What the teacher sees under a resource the AI tutor could not use. */
export interface TeacherIndexingNotice {
  /** Dictionary key of the reason. */
  readonly reasonKey: string;
  /** The fix to suggest. */
  readonly action: IndexingAction;
}

/** The reasons llm-service reports, closed on purpose: a new code falls back to `unknown`. */
const REASON_KEY_BY_CODE: Readonly<Record<string, string>> = {
  INVALID_FILE: 'roadmapNodes.indexing.reason.invalidFile',
  HASH_MISMATCH: 'roadmapNodes.indexing.reason.hashMismatch',
  UNSUPPORTED_MEDIA_TYPE: 'roadmapNodes.indexing.reason.unsupportedMediaType',
  SIZE_LIMIT_EXCEEDED: 'roadmapNodes.indexing.reason.sizeLimitExceeded',
  QUALITY_CHECK_FAILED: 'roadmapNodes.indexing.reason.qualityCheckFailed',
  OBJECT_NOT_FOUND: 'roadmapNodes.indexing.reason.objectNotFound',
  OBJECT_ACCESS_DENIED: 'roadmapNodes.indexing.reason.objectAccessDenied',
  EMBEDDING_UNAVAILABLE: 'roadmapNodes.indexing.reason.embeddingUnavailable',
};

const UNKNOWN_REASON_KEY = 'roadmapNodes.indexing.reason.unknown';

/** Reasons that are the platform's problem, whatever the kind of material: only support fixes them. */
const SUPPORT_CODES: ReadonlySet<string> = new Set([
  'OBJECT_ACCESS_DENIED',
  'EMBEDDING_UNAVAILABLE',
]);

/**
 * The indexing state a list row carries, or undefined when there is nothing to tell: the content
 * is not announced, is already indexed, or the backend sent a status this app does not know.
 */
export function indexingOf(
  content: Pick<CourseContent, 'indexingStatus' | 'indexingFailureReason'>,
): ContentIndexing | undefined {
  switch (content.indexingStatus) {
    case 'PENDING':
      return { status: 'pending', reason: null };
    case 'FAILED':
      return { status: 'failed', reason: content.indexingFailureReason ?? null };
    default:
      return undefined;
  }
}

/**
 * Notice for the teacher, only when the material failed: null when it is not announced
 * (`indexing` absent) or still being prepared, since a pending material needs nothing from them.
 *
 * HTML pages and Markdown files are files for Courses (it announces `text/html` and
 * `text/markdown`), so their reason is told like any other file's.
 */
export function teacherNoticeOf(
  indexing: ContentIndexing | null | undefined,
  resource: IndexingResourceKind,
): TeacherIndexingNotice | null {
  if (indexing?.status !== 'failed') return null;

  const code = indexing.reason ?? '';
  const reasonKey = REASON_KEY_BY_CODE[code];
  if (!reasonKey) {
    return { reasonKey: UNKNOWN_REASON_KEY, action: 'generic' };
  }
  return { reasonKey, action: actionOf(code, resource) };
}

function actionOf(code: string, resource: IndexingResourceKind): IndexingAction {
  if (SUPPORT_CODES.has(code)) return 'contactSupport';
  if (resource.repository) return 'changeRepositorySelection';
  return resource.kind === 'FILE' ? 'reupload' : 'changeLink';
}
