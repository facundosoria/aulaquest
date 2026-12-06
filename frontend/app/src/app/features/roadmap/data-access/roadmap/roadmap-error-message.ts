import type { I18nPort } from '../../../../core/i18n';
import {
  errorCodeMessageKey,
  resolveErrorMessage,
  toProblemDetails,
} from '../../../../core/models/problem-details.model';

/** Structured field validation from the Roadmap contract. */
export interface RoadmapFieldError {
  field: string;
  code: string;
  params: Record<string, unknown>;
}

interface RoadmapErrorDetails {
  status?: number;
  code?: string;
  backendCode?: string;
  params?: Record<string, unknown>;
  fieldErrors?: readonly RoadmapFieldError[];
}

/** Legacy type suffixes still used by the in-memory port and older gateway responses. */
const LEGACY_CODES: Readonly<Record<string, string>> = {
  'node.duplicate-name': 'ROADMAP_NODE_DUPLICATE_NAME',
  'section.duplicate-name': 'ROADMAP_SECTION_DUPLICATE_NAME',
  'node.content-unknown': 'ROADMAP_NODE_CONTENT_UNKNOWN',
  'node.content-not-published': 'ROADMAP_NODE_CONTENT_NOT_PUBLISHED',
  'node.content-section-not-synced': 'ROADMAP_NODE_CONTENT_SECTION_NOT_SYNCED',
  'node.prerequisite-cycle': 'ROADMAP_NODE_PREREQUISITE_CYCLE',
  'section.prerequisite-cycle': 'ROADMAP_SECTION_PREREQUISITE_CYCLE',
  'node.prerequisite-invalid': 'ROADMAP_NODE_PREREQUISITE_INVALID',
  'node.prerequisite-out-of-scope': 'ROADMAP_NODE_PREREQUISITE_OUT_OF_SCOPE',
  'rule.self-reference': 'ROADMAP_RULE_SELF_REFERENCE',
  'rule.optional-prerequisite': 'ROADMAP_RULE_OPTIONAL_PREREQUISITE',
  'section.prerequisite-containment': 'ROADMAP_SECTION_PREREQUISITE_CONTAINMENT',
  'rule.empty-group': 'ROADMAP_RULE_EMPTY_GROUP',
  'rule.duplicate-operand': 'ROADMAP_RULE_DUPLICATE_OPERAND',
  'rule.min-xp-negative': 'ROADMAP_RULE_MIN_XP_NEGATIVE',
  'node.retries-out-of-range': 'ROADMAP_NODE_RETRIES_OUT_OF_RANGE',
  'course.archived': 'ROADMAP_COURSE_ARCHIVED',
  'course.not-owner': 'ROADMAP_COURSE_NOT_OWNER',
  'node.unavailable': 'ROADMAP_NODE_UNAVAILABLE',
  'node.prerequisite-pending': 'ROADMAP_NODE_PREREQUISITE_PENDING',
  'section.prerequisite-pending': 'ROADMAP_SECTION_PREREQUISITE_PENDING',
  'student.not-enrolled': 'ROADMAP_STUDENT_NOT_ENROLLED',
  'date.restricted': 'ROADMAP_DATE_RESTRICTED',
  'group.restricted': 'ROADMAP_GROUP_RESTRICTED',
  'graph.availability-window-invalid': 'ROADMAP_AVAILABILITY_WINDOW_INVALID',
  // Only a backend older than tpi-roadmap#526 sends it: since then the start and end can be deleted.
  'node.boundary-required': 'ROADMAP_NODE_BOUNDARY_REQUIRED',
  'node.leaves-without-path': 'ROADMAP_NODE_LEAVES_WITHOUT_PATH',
  'node.prerequisite-duplicate': 'ROADMAP_NODE_PREREQUISITE_DUPLICATE',
  'section.prerequisite-invalid': 'ROADMAP_SECTION_PREREQUISITE_INVALID',
  'rule.too-deep': 'ROADMAP_RULE_TOO_DEEP',
  'rule.malformed': 'ROADMAP_RULE_MALFORMED',
  'rule.request-incomplete': 'ROADMAP_RULE_REQUEST_INCOMPLETE',
  'node.boundary-no-prerequisites': 'ROADMAP_NODE_BOUNDARY_NO_PREREQUISITES',
  'relation.self': 'ROADMAP_RELATION_SELF',
  'relation.duplicate': 'ROADMAP_RELATION_DUPLICATE',
  'relation.endpoints-invalid': 'ROADMAP_RELATION_ENDPOINTS_INVALID',
  'relation.requires-uses-rules': 'ROADMAP_RELATION_REQUIRES_USES_RULES',
  'node.challenge-required': 'ROADMAP_NODE_CHALLENGE_REQUIRED',
  'node.challenge-unknown': 'ROADMAP_NODE_CHALLENGE_UNKNOWN',
  'node.challenge-not-published': 'ROADMAP_NODE_CHALLENGE_NOT_PUBLISHED',
  'node.challenge-type-mismatch': 'ROADMAP_NODE_CHALLENGE_TYPE_MISMATCH',
  'node.resource-type-without-url': 'ROADMAP_NODE_RESOURCE_URL_REQUIRED',
  'node.not-found': 'ROADMAP_NODE_NOT_FOUND',
  'section.not-found': 'ROADMAP_SECTION_NOT_FOUND',
  'section.cannot-move': 'ROADMAP_SECTION_CANNOT_MOVE',
  'node.cannot-move': 'ROADMAP_NODE_CANNOT_MOVE',
  'node.rule-combined': 'ROADMAP_NODE_RULE_COMBINED',
};

function withContext(context: string, explanation: string): string {
  return context ? `${context.replace(/[.!?]$/, '')}. ${explanation}` : explanation;
}

/** Resolve backend codes through the shared dictionary, never through raw response text. */
export function roadmapErrorMessage(err: unknown, fallback: string, i18n: I18nPort): string {
  if (typeof err !== 'object' || err === null) return fallback;
  const details = err as RoadmapErrorDetails;
  const name = details.fieldErrors?.find(error => error.field === 'name');
  if (name) {
    const numberOr = (value: unknown, defaultValue: number): number =>
      typeof value === 'number' && Number.isFinite(value) ? value : defaultValue;
    return i18n.t('roadmapStore.nameLength', {
      min: numberOr(name.params['min'], 3),
      max: numberOr(name.params['max'], 80),
    });
  }
  const rawCode = details.backendCode ?? details.code ?? 'unknown';
  if (rawCode === 'section.too-deep' || rawCode === 'ROADMAP_SECTION_TOO_DEEP')
    return i18n.t('graphEditor.save.sectionTooDeep');
  if (rawCode === 'courses.not-owned-by-roadmap') return i18n.t('roadmapStore.courseManagement');
  const code = Object.hasOwn(LEGACY_CODES, rawCode) ? LEGACY_CODES[rawCode] : rawCode;
  const problem = toProblemDetails({
    status: details.status ?? 0,
    code,
    params: details.params ?? {},
  });
  if (!problem) return fallback;
  const knownCode = i18n.has(errorCodeMessageKey(code));
  if (!knownCode && details.status === 0)
    return withContext(fallback, i18n.t('roadmapStore.networkFailed'));
  if (!knownCode && details.status === undefined) return fallback;
  // Field errors are rendered locally; do not pass server detail to the shared validation exception.
  if (code === 'VALIDATION_ERROR') return withContext(fallback, i18n.t('errors.byStatus.400'));
  const message = resolveErrorMessage(i18n, problem, null);
  return message ? (knownCode ? message : withContext(fallback, message)) : fallback;
}

/** Keep the confirmed save visible when a later request fails. */
export function roadmapPartialErrorMessage(err: unknown, saved: string, i18n: I18nPort): string {
  const reason = roadmapErrorMessage(err, '', i18n);
  return reason ? withContext(saved, reason) : saved;
}
