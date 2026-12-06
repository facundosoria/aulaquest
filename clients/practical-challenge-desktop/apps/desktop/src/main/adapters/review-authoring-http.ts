import {
  API_BASE_PATH,
  ASSESSMENT_CONTRACT_HEADER,
  ASSESSMENT_CONTRACT_VERSION,
} from '@tpi/contracts';

import type {
  ReviewAuthoringComment,
  ReviewAuthoringCommentEdit,
  ReviewAuthoringCommentInput,
  ReviewAuthoringPort,
  ReviewAuthoringState,
  ReviewAuthoringTestCase,
  ReviewSessionStatus,
} from '../../shared/review-authoring';

/** Closed set the code window can word without echoing a backend message. */
export type ReviewAuthoringFailure =
  'network' | 'unauthorized' | 'conflict' | 'invalid' | 'unavailable';

export class ReviewAuthoringError extends Error {
  constructor(readonly kind: ReviewAuthoringFailure) {
    super(`Review authoring failed: ${kind}`);
    this.name = 'ReviewAuthoringError';
  }
}

export interface HttpReviewAuthoringDeps {
  /** Gateway base without a trailing slash. */
  readonly baseUrl: string;
  readonly attemptId: string;
  /** Review token: it stays in the main process. */
  readonly token: string;
  readonly fetch?: typeof fetch;
  readonly timeoutMs?: number;
}

const reviewPath = (attemptId: string): string =>
  `${API_BASE_PATH}/public/review/attempts/${encodeURIComponent(attemptId)}/review`;

const textOf = (value: unknown): string | null =>
  typeof value === 'string' && value.trim() !== '' ? value : null;

const integerOf = (value: unknown): number | null =>
  typeof value === 'number' && Number.isInteger(value) && value >= 0 ? value : null;

const recordOf = (value: unknown): Record<string, unknown> | null =>
  value !== null && typeof value === 'object' && !Array.isArray(value)
    ? (value as Record<string, unknown>)
    : null;

function commentOf(value: unknown): ReviewAuthoringComment | null {
  const record = recordOf(value);
  if (record === null) return null;
  const commentId = textOf(record['comment_id'] ?? record['commentId']);
  const path = textOf(record['path']);
  const startLine = integerOf(record['start_line'] ?? record['startLine']);
  const endLine = integerOf(record['end_line'] ?? record['endLine']);
  const body = textOf(record['body']);
  if (commentId === null || path === null || startLine === null || endLine === null) {
    return null;
  }
  if (body === null || startLine < 1 || endLine < startLine) return null;
  const suggestion = textOf(record['suggestion']);
  return { commentId, path, startLine, endLine, body, suggestion };
}

const TEST_STATUSES = new Set(['PASSED', 'FAILED', 'SKIPPED', 'UNKNOWN']);

function testOf(value: unknown): ReviewAuthoringTestCase | null {
  const record = recordOf(value);
  if (record === null) return null;
  const name = textOf(record['name']);
  if (name === null) return null;
  const rawStatus = record['status'];
  const status =
    typeof rawStatus === 'string' && TEST_STATUSES.has(rawStatus) ? rawStatus : 'UNKNOWN';
  const durationMs = integerOf(record['duration_ms'] ?? record['durationMs']);
  return {
    name,
    status: status as ReviewAuthoringTestCase['status'],
    durationMs,
    message: textOf(record['message']),
  };
}

function stateOf(value: unknown): ReviewAuthoringState | null {
  const record = recordOf(value);
  if (record === null) return null;
  const rawComments = record['comments'];
  const comments = Array.isArray(rawComments)
    ? rawComments
        .map(commentOf)
        .filter((comment): comment is ReviewAuthoringComment => comment !== null)
    : [];
  const rawTests = record['tests'];
  const tests = Array.isArray(rawTests)
    ? rawTests.map(testOf).filter((test): test is ReviewAuthoringTestCase => test !== null)
    : [];
  return {
    comments,
    summary: textOf(record['summary']) ?? '',
    published: record['published'] === true,
    publishedAt: textOf(record['published_at'] ?? record['publishedAt']),
    tests,
    templateDiff: textOf(record['template_diff'] ?? record['templateDiff']),
    templateDiffTruncated: record['template_diff_truncated'] === true,
  };
}

function sessionStatusOf(value: unknown): ReviewSessionStatus | null {
  const record = recordOf(value);
  if (record === null) return null;
  const active = record['active'] === true;
  const expiresAt = textOf(record['expires_at'] ?? record['expiresAt']);
  const extendableAt = textOf(record['extendable_at'] ?? record['extendableAt']);
  const maxExpiresAt = textOf(record['max_expires_at'] ?? record['maxExpiresAt']);
  return {
    active,
    expiresAt: active ? expiresAt : null,
    extendableAt: active ? extendableAt : null,
    canExtend: active && record['can_extend'] === true,
    maxExpiresAt: active ? maxExpiresAt : null,
  };
}

const commentBody = (input: ReviewAuthoringCommentInput): Record<string, unknown> => ({
  path: input.path,
  start_line: input.startLine,
  end_line: input.endLine,
  body: input.body,
  suggestion: input.suggestion,
});

/** Maps an HTTP status to the closed set the screen knows how to word. */
function failureOf(status: number): ReviewAuthoringFailure {
  if (status === 401 || status === 403) return 'unauthorized';
  if (status === 404 || status === 410) return 'unavailable';
  if (status === 409) return 'conflict';
  if (status >= 500) return 'unavailable';
  return 'invalid';
}

/**
 * `ReviewAuthoringPort` over the public review session routes. The review token goes in the
 * Authorization header of every call and is never exposed to the renderer. A redirect is refused
 * for the same reason: the token must not travel to another origin.
 */
export function createHttpReviewAuthoring(deps: HttpReviewAuthoringDeps): ReviewAuthoringPort {
  const doFetch = deps.fetch ?? fetch;
  const timeoutMs = deps.timeoutMs ?? 15_000;
  const base = deps.baseUrl.replace(/\/+$/, '');
  const basePath = `${base}${reviewPath(deps.attemptId)}`;

  const call = async (path: string, init: RequestInit): Promise<unknown> => {
    const headers = new Headers(init.headers);
    headers.set('Accept', 'application/json');
    headers.set('Authorization', `Bearer ${deps.token}`);
    headers.set(ASSESSMENT_CONTRACT_HEADER, ASSESSMENT_CONTRACT_VERSION);
    if (init.body !== undefined) headers.set('Content-Type', 'application/json');
    let response: Response;
    try {
      response = await doFetch(path, {
        ...init,
        headers,
        redirect: 'error',
        signal: AbortSignal.timeout(timeoutMs),
      });
    } catch {
      throw new ReviewAuthoringError('network');
    }
    if (!response.ok) throw new ReviewAuthoringError(failureOf(response.status));
    if (response.status === 204) return null;
    try {
      return await response.json();
    } catch {
      throw new ReviewAuthoringError('invalid');
    }
  };

  return {
    async state() {
      const parsed = stateOf(await call(basePath, { method: 'GET' }));
      if (parsed === null) throw new ReviewAuthoringError('invalid');
      return parsed;
    },
    async session() {
      const parsed = sessionStatusOf(await call(`${basePath}/session`, { method: 'GET' }));
      if (parsed === null) throw new ReviewAuthoringError('invalid');
      return parsed;
    },
    async extend() {
      const parsed = sessionStatusOf(await call(`${basePath}/session/extend`, { method: 'POST' }));
      if (parsed === null) throw new ReviewAuthoringError('invalid');
      return parsed;
    },
    async revoke() {
      await call(`${basePath}/session`, { method: 'DELETE' });
    },
    async addComment(input) {
      const parsed = commentOf(
        await call(`${basePath}/comments`, {
          method: 'POST',
          body: JSON.stringify(commentBody(input)),
        }),
      );
      if (parsed === null) throw new ReviewAuthoringError('invalid');
      return parsed;
    },
    async editComment(commentId, input: ReviewAuthoringCommentEdit) {
      const parsed = commentOf(
        await call(`${basePath}/comments/${encodeURIComponent(commentId)}`, {
          method: 'PATCH',
          body: JSON.stringify(commentBody(input)),
        }),
      );
      if (parsed === null) throw new ReviewAuthoringError('invalid');
      return parsed;
    },
    async deleteComment(commentId) {
      await call(`${basePath}/comments/${encodeURIComponent(commentId)}`, { method: 'DELETE' });
    },
    async saveDraft(summary) {
      const parsed = stateOf(
        await call(`${basePath}/draft`, {
          method: 'POST',
          body: JSON.stringify({ summary }),
        }),
      );
      if (parsed === null) throw new ReviewAuthoringError('invalid');
      return parsed;
    },
  };
}
