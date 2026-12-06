import { HttpErrorResponse } from '@angular/common/http';

import { I18nPort } from '../../../core/i18n';
import {
  ApiError,
  httpStatusOf,
  problemTypeSlug,
} from '../../../core/models/problem-details.model';

/** One field-level error of a tpi-market problem+json response. */
export interface MarketFieldError {
  field: string;
  message: string;
  /** Stable code of the violation (e.g. `VALIDATION_INVALID_VALUE`), when tpi-market sends one. */
  code?: string;
}

/** The parts of a tpi-market error the Mercado screens show. */
export interface MarketProblem {
  /** HTTP status, when known. */
  status?: number;
  /** Human-readable explanation of the problem (RFC 9457 `detail`). */
  detail?: string;
  /** Field errors as sent by tpi-market, `configuration.` prefix included. */
  errors: MarketFieldError[];
}

/**
 * problem+json body fields read here. `errors` is read as unknown entries because the common
 * error contract (`{ field, code, params }`) and tpi-market (`{ field, message }`, kept while the
 * front migrates) both use that name; `fromBody` keeps only the entries with a `message`.
 */
interface MarketProblemBody {
  status?: number;
  type?: string;
  slug?: string;
  code?: string;
  error?: string;
  detail?: string;
  errors?: readonly unknown[];
}

/** One field error of the body, or none when it lacks a text `field` or `message`. */
function toFieldError(entry: unknown): MarketFieldError[] {
  if (typeof entry !== 'object' || entry === null) return [];
  const { field, message, code } = entry as Record<string, unknown>;
  if (typeof field !== 'string' || typeof message !== 'string') return [];
  return [typeof code === 'string' ? { field, message, code } : { field, message }];
}

function fromBody(body: MarketProblemBody | null | undefined, status?: number): MarketProblem {
  const errors = body?.errors;
  return {
    status: status ?? body?.status,
    detail: body?.detail,
    errors: Array.isArray(errors) ? errors.flatMap(toFieldError) : [],
  };
}

/**
 * Extracts problem type slug from an error (ApiError, ProblemDetails, HttpErrorResponse, or object with slug/type).
 */
export function extractMarketSlug(error: unknown): string | undefined {
  if (typeof error !== 'object' || error === null) {
    return undefined;
  }
  if (error instanceof ApiError) {
    const slug = error.slug ?? problemTypeSlug(error.problem);
    return slug ?? undefined;
  }
  if (error instanceof HttpErrorResponse) {
    const body =
      typeof error.error === 'object' && error.error !== null
        ? (error.error as MarketProblemBody)
        : undefined;
    if (body?.slug) return body.slug;
    if (body?.type) return body.type.split('/').pop()?.split('#').pop();
  }
  const obj = error as Record<string, unknown>;
  if (typeof obj['slug'] === 'string') return obj['slug'];
  if (typeof obj['type'] === 'string') {
    return obj['type'].split('/').pop()?.split('#').pop();
  }
  const problem = obj['problem'] as Record<string, unknown> | undefined;
  if (problem) {
    if (typeof problem['slug'] === 'string') return problem['slug'];
    if (typeof problem['type'] === 'string') {
      return problem['type'].split('/').pop()?.split('#').pop();
    }
  }
  if ('cause' in obj && obj['cause']) {
    return extractMarketSlug(obj['cause']);
  }
  return undefined;
}

/**
 * Extracts problem code from an error (ApiError, ProblemDetails, HttpErrorResponse, or object with code/error).
 */
export function extractMarketCode(error: unknown): string | undefined {
  if (typeof error !== 'object' || error === null) {
    return undefined;
  }
  if (error instanceof ApiError) {
    const raw = error.problem as unknown as Record<string, unknown>;
    return (raw['code'] as string) ?? (raw['error'] as string) ?? error.code ?? undefined;
  }
  if (error instanceof HttpErrorResponse) {
    const body =
      typeof error.error === 'object' && error.error !== null
        ? (error.error as Record<string, unknown>)
        : undefined;
    if (typeof body?.['code'] === 'string') return body['code'];
    if (typeof body?.['error'] === 'string') return body['error'];
  }
  const obj = error as Record<string, unknown>;
  if (typeof obj['code'] === 'string') return obj['code'];
  if (typeof obj['error'] === 'string') return obj['error'];
  const problem = obj['problem'] as Record<string, unknown> | undefined;
  if (problem) {
    if (typeof problem['code'] === 'string') return problem['code'];
    if (typeof problem['error'] === 'string') return problem['error'];
  }
  if ('cause' in obj && obj['cause']) {
    return extractMarketCode(obj['cause']);
  }
  return undefined;
}

/**
 * Reads a tpi-market error, whatever shape it reaches the Mercado screens in:
 * - `ApiError`: what `authInterceptor` throws for every problem+json response,
 *   so this is the usual case. The raw body lives in `problem`.
 * - `HttpErrorResponse`: a response that is not problem+json, e.g. a proxy
 *   502/504 or a network failure (status 0).
 * - Anything else is looked up in `.cause`, in case the error comes wrapped.
 */
export function marketProblemOf(error: unknown): MarketProblem | undefined {
  if (typeof error !== 'object' || error === null) {
    return undefined;
  }
  if (error instanceof ApiError) {
    // `problem` is the raw problem+json body, so tpi-market's `errors` is there too.
    const raw = error.problem as MarketProblemBody;
    return fromBody(raw, raw.status);
  }
  if (error instanceof HttpErrorResponse) {
    const body =
      typeof error.error === 'object' && error.error !== null
        ? (error.error as MarketProblemBody)
        : undefined;
    return fromBody(body, error.status);
  }
  return marketProblemOf((error as { cause?: unknown }).cause);
}

/**
 * Slugs of the 403 responses that mean "you may not manage this":
 * the Gateway/Spring `access-denied` and tpi-market's `professor-not-assigned`
 * (a professor who is not on the cohort's staff).
 */
const FORBIDDEN_SLUGS: ReadonlySet<string> = new Set(['access-denied', 'professor-not-assigned']);

/**
 * True when a tpi-market error is a genuine access-denied response.
 * An `ApiError` (thrown by `authInterceptor` for every problem+json response)
 * narrows on its `slug`, since a 403 shares the status with unrelated
 * conditions such as `pending-account` or `password-change-required`. Any
 * other shape (e.g. a raw `HttpErrorResponse` with no slug) falls back to
 * the HTTP status.
 */
export function isMarketForbidden(error: unknown): boolean {
  if (error instanceof ApiError) {
    // ErrorTypeSlug only lists the Gateway's platform slugs; tpi-market adds its own.
    const slug: string | null = error.slug;
    return slug !== null && FORBIDDEN_SLUGS.has(slug);
  }
  return marketProblemOf(error)?.status === 403;
}

/**
 * True when tpi-market answered 404: the resource does not exist or belongs to another course.
 * The screens show their "not found" state for it instead of a load failure.
 */
export function isMarketNotFound(error: unknown): boolean {
  return marketProblemOf(error)?.status === 404;
}

/** Slug of the 403 tpi-market returns for any purchase, publication or edition in a closed course. */
export const COURSE_CLOSED_SLUG = 'course-closed';

/**
 * True when tpi-market rejected the request because Courses archived the course.
 * Checked before {@link isMarketForbidden}: both are 403s, but this one is not an
 * access problem, so the screens explain the closure instead of showing "forbidden".
 */
export function isCourseClosedError(error: unknown): boolean {
  // ErrorTypeSlug only lists the Gateway's platform slugs; tpi-market adds its own.
  return error instanceof ApiError && (error.slug as string | null) === COURSE_CLOSED_SLUG;
}

/** Known problem type slugs for collective goals in tpi-market. */
export const GOAL_ERROR_SLUGS = {
  NOT_FOUND: 'goal-not-found',
  NOT_OPEN: 'goal-not-open',
  ALREADY_FUNDED: 'goal-already-funded',
  DURATION_EXCEEDED: 'goal-duration-exceeded',
  REWARD_TYPE_NOT_ALLOWED: 'reward-item-type-not-allowed',
  EDIT_NOT_ALLOWED: 'goal-edit-not-allowed',
  INVALID_PARAMETERS: 'goal-invalid-parameters',
  CONTRIBUTION_IN_PROGRESS: 'contribution-in-progress',
  CONTRIBUTION_ABOVE_STUDENT_MAX: 'contribution-above-student-max',
  FIXED_CONTRIBUTION_ALREADY_MADE: 'fixed-contribution-already-made',
  CONTRIBUTION_BELOW_MINIMUM: 'contribution-below-minimum',
  // Kept for compatibility
  ALREADY_COMPLETED: 'goal-already-completed',
  CANNOT_CANCEL: 'goal-cannot-cancel',
  HAS_CONTRIBUTIONS: 'goal-has-contributions',
  CANNOT_DISCARD: 'goal-cannot-discard',
  ALREADY_PUBLISHED: 'goal-already-published',
} as const;

/** Translation key mapping for goal problem type slugs. */
export const GOAL_SLUG_KEYS: Record<string, string> = {
  [GOAL_ERROR_SLUGS.NOT_FOUND]: 'marketplace.goals.manage.errors.goalNotFound',
  [GOAL_ERROR_SLUGS.NOT_OPEN]: 'marketplace.goals.manage.errors.goalNotOpen',
  [GOAL_ERROR_SLUGS.ALREADY_FUNDED]: 'marketplace.goals.manage.errors.goalAlreadyFunded',
  [GOAL_ERROR_SLUGS.DURATION_EXCEEDED]: 'marketplace.goals.manage.errors.goalDurationExceeded',
  [GOAL_ERROR_SLUGS.REWARD_TYPE_NOT_ALLOWED]:
    'marketplace.goals.manage.errors.rewardItemTypeNotAllowed',
  [GOAL_ERROR_SLUGS.EDIT_NOT_ALLOWED]: 'marketplace.goals.manage.errors.goalEditNotAllowed',
  [GOAL_ERROR_SLUGS.INVALID_PARAMETERS]: 'marketplace.goals.manage.errors.goalInvalidParameters',
  [GOAL_ERROR_SLUGS.CONTRIBUTION_IN_PROGRESS]:
    'marketplace.goals.manage.errors.contributionInProgress',
  [GOAL_ERROR_SLUGS.CONTRIBUTION_ABOVE_STUDENT_MAX]:
    'marketplace.goals.manage.errors.contributionAboveStudentMax',
  [GOAL_ERROR_SLUGS.FIXED_CONTRIBUTION_ALREADY_MADE]:
    'marketplace.goals.manage.errors.fixedContributionAlreadyMade',
  [GOAL_ERROR_SLUGS.CONTRIBUTION_BELOW_MINIMUM]:
    'marketplace.goals.manage.errors.contributionBelowMinimum',
  [GOAL_ERROR_SLUGS.ALREADY_COMPLETED]: 'marketplace.goals.manage.errors.goalAlreadyCompleted',
  [GOAL_ERROR_SLUGS.CANNOT_CANCEL]: 'marketplace.goals.manage.errors.goalCannotCancel',
  [GOAL_ERROR_SLUGS.HAS_CONTRIBUTIONS]: 'marketplace.goals.manage.errors.goalHasContributions',
  [GOAL_ERROR_SLUGS.CANNOT_DISCARD]: 'marketplace.goals.manage.errors.goalCannotDiscard',
  [GOAL_ERROR_SLUGS.ALREADY_PUBLISHED]: 'marketplace.goals.manage.errors.goalAlreadyPublished',
};

/** Known error codes for chests in tpi-market (MarketErrorCode). */
export const CHEST_ERROR_CODES = {
  LIMIT_REACHED: 'MARKET_CHEST_LIMIT_REACHED',
  VERSION_CONFLICT: 'MARKET_CHEST_VERSION_CONFLICT',
  STATE_CONFLICT: 'MARKET_CHEST_STATE_CONFLICT',
  NOT_FOUND: 'MARKET_CHEST_NOT_FOUND',
  INSUFFICIENT_FUNDS: 'MARKET_INSUFFICIENT_FUNDS',
} as const;

/** Known problem type slugs for chests in tpi-market. */
export const CHEST_ERROR_SLUGS = {
  LIMIT_REACHED: 'chest-limit-reached',
  VERSION_CONFLICT: 'chest-version-conflict',
  STATE_CONFLICT: 'chest-state-conflict',
  NOT_FOUND: 'chest-not-found',
  INSUFFICIENT_FUNDS: 'insufficient-funds',
} as const;

/** Dictionary keys for chest error messages under marketplace.chests.errors.* */
export const CHEST_ERROR_KEYS = {
  LIMIT_REACHED: 'marketplace.chests.errors.limitReached',
  VERSION_CONFLICT: 'marketplace.chests.errors.versionConflict',
  STATE_CONFLICT: 'marketplace.chests.errors.stateConflict',
  NOT_FOUND: 'marketplace.chests.errors.notFound',
  INSUFFICIENT_FUNDS: 'marketplace.chests.errors.insufficientFunds',
} as const;

/** Mapping from chest error code or slug to i18n key. */
export const CHEST_ERROR_MAP: Record<string, string> = {
  [CHEST_ERROR_CODES.LIMIT_REACHED]: CHEST_ERROR_KEYS.LIMIT_REACHED,
  [CHEST_ERROR_SLUGS.LIMIT_REACHED]: CHEST_ERROR_KEYS.LIMIT_REACHED,
  [CHEST_ERROR_CODES.VERSION_CONFLICT]: CHEST_ERROR_KEYS.VERSION_CONFLICT,
  [CHEST_ERROR_SLUGS.VERSION_CONFLICT]: CHEST_ERROR_KEYS.VERSION_CONFLICT,
  [CHEST_ERROR_CODES.STATE_CONFLICT]: CHEST_ERROR_KEYS.STATE_CONFLICT,
  [CHEST_ERROR_SLUGS.STATE_CONFLICT]: CHEST_ERROR_KEYS.STATE_CONFLICT,
  [CHEST_ERROR_CODES.NOT_FOUND]: CHEST_ERROR_KEYS.NOT_FOUND,
  [CHEST_ERROR_SLUGS.NOT_FOUND]: CHEST_ERROR_KEYS.NOT_FOUND,
  [CHEST_ERROR_CODES.INSUFFICIENT_FUNDS]: CHEST_ERROR_KEYS.INSUFFICIENT_FUNDS,
  [CHEST_ERROR_SLUGS.INSUFFICIENT_FUNDS]: CHEST_ERROR_KEYS.INSUFFICIENT_FUNDS,
};

/** Known error codes for auctions in tpi-market (MarketErrorCode). */
export const AUCTION_ERROR_CODES = {
  STUDENT_EXCLUDED: 'MARKET_AUCTION_BID_STUDENT_EXCLUDED',
  ATTEMPT_IN_PROGRESS: 'MARKET_AUCTION_BID_ATTEMPT_IN_PROGRESS',
} as const;

export const AUCTION_BID_STUDENT_EXCLUDED_CODE = AUCTION_ERROR_CODES.STUDENT_EXCLUDED;

/**
 * True when tpi-market answered with this business `code` under the expected HTTP `status`.
 * An error with no status (a raw body) matches on the code alone.
 */
export function isMarketCodeError(error: unknown, code: string, status: number): boolean {
  if (extractMarketCode(error) !== code) {
    return false;
  }
  const actual = httpStatusOf(error);
  return actual === null || actual === status;
}

/**
 * True when the error indicates the student was permanently excluded from bidding in this auction.
 * Distinguishes by code (MARKET_AUCTION_BID_STUDENT_EXCLUDED) under a 403 response.
 */
export function isStudentExcludedError(error: unknown): boolean {
  return isMarketCodeError(error, AUCTION_BID_STUDENT_EXCLUDED_CODE, 403);
}

/**
 * True when tpi-market refused a bid because an earlier attempt of the student is still being
 * processed: a normal in-flight bid, or the hold release of a withdrawn bid that is not done yet.
 * Matches the code (MARKET_AUCTION_BID_ATTEMPT_IN_PROGRESS) under a 409 response.
 */
export function isBidAttemptInProgressError(error: unknown): boolean {
  return isMarketCodeError(error, AUCTION_ERROR_CODES.ATTEMPT_IN_PROGRESS, 409);
}

/**
 * Resolves a chest error (by code or slug) to its user-facing translated message.
 */
export function chestErrorMessage(i18n: I18nPort, error: unknown, defaultMessage?: string): string {
  const code = extractMarketCode(error);
  if (code && CHEST_ERROR_MAP[code]) {
    return i18n.t(CHEST_ERROR_MAP[code]);
  }
  const slug = extractMarketSlug(error);
  if (slug && CHEST_ERROR_MAP[slug]) {
    return i18n.t(CHEST_ERROR_MAP[slug]);
  }
  return marketErrorMessage(
    i18n,
    error,
    defaultMessage ?? i18n.t('marketplace.errors.market.status', { status: 500 }),
  );
}

/**
 * A UUID, or a number or token labelled as an id (`id 42`, `ID: abc-1`, `#42`), anywhere in a text.
 * Technical identifiers are never shown to the user.
 */
const TECHNICAL_ID_PATTERN =
  /[0-9a-f]{8}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{12}|\bids?\b\s*[:=#]?\s*['"]?[\w-]*\d|#\d+/i;

/**
 * Whether a backend text carries a technical identifier and must not reach the screen.
 * @param text the text to check
 * @returns true when the text mentions a UUID or an id
 */
export function hasTechnicalId(text: string): boolean {
  return TECHNICAL_ID_PATTERN.test(text);
}

/**
 * Message to show for a tpi-market error: its slug when known;
 * its `detail` when there is one and it carries no technical id (otherwise `defaultMessage`,
 * so the context of the screen is kept without the id); otherwise the HTTP status, or a connection message
 * for status 0 (no response); otherwise `defaultMessage`. A non-HTTP error's own `message` is
 * never shown: it is technical and in English, and the screens are translated.
 * @param i18n translation port, read in the active language
 * @param error the caught error
 * @param defaultMessage what to show when the error says nothing
 * @returns the message to show
 */
export function marketErrorMessage(i18n: I18nPort, error: unknown, defaultMessage: string): string {
  const slug = extractMarketSlug(error);
  if (slug && GOAL_SLUG_KEYS[slug]) {
    return i18n.t(GOAL_SLUG_KEYS[slug]);
  }
  const problem = marketProblemOf(error);
  if (problem?.detail) {
    return hasTechnicalId(problem.detail) ? defaultMessage : problem.detail;
  }
  if (problem?.status === 0) {
    return i18n.t('marketplace.errors.market.connect');
  }
  if (problem?.status !== undefined) {
    return i18n.t('marketplace.errors.market.status', { status: problem.status });
  }
  return defaultMessage;
}
