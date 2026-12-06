import { HttpErrorResponse, HttpHeaders } from '@angular/common/http';
import { describe, expect, it } from 'vitest';

import {
  ApiError,
  ProblemDetails,
  problemTypeSlug,
} from '../../../core/models/problem-details.model';
import { toForumMutationError } from './forum-errors';

/** Problem document as `authInterceptor` receives it (keys already camelCase). */
function problem(
  status: number,
  slug: string,
  extra: Record<string, unknown> = {},
): ProblemDetails {
  return {
    type: `https://tpi.utn.edu.ar/problems/${slug}`,
    title: slug,
    status,
    detail: 'raw backend text that must never be shown',
    instance: '/api/community/cohorts/c1/forums',
    requestId: 'req-1',
    ...extra,
  };
}

function apiError(status: number, slug: string, extra: Record<string, unknown> = {}): ApiError {
  const body = problem(status, slug, extra);
  return new ApiError(body, problemTypeSlug(body));
}

function httpError(status: number, body: unknown = null): HttpErrorResponse {
  return new HttpErrorResponse({ status, error: body, headers: new HttpHeaders() });
}

describe('toForumMutationError', () => {
  describe('422 validation', () => {
    it('maps the field names to the form fields with i18n keys', () => {
      const error = toForumMutationError(
        apiError(422, 'validation-failed', {
          errors: [
            { field: 'title', message: 'must not be blank' },
            { field: 'description', message: 'invalid' },
          ],
        }),
      );

      expect(error).toEqual({
        kind: 'validation',
        fieldErrors: {
          title: 'community.forums.errors.field.title',
          description: 'community.forums.errors.field.description',
        },
        messageKey: null,
      });
    });

    it('treats display_order as an unmapped field: the form has no such field any more', () => {
      const error = toForumMutationError(
        apiError(422, 'validation-failed', { errors: [{ field: 'display_order', message: 'x' }] }),
      );

      expect(error.fieldErrors).toEqual({});
      expect(error.messageKey).toBe('community.forums.errors.validation');
    });

    it('never exposes the backend message text', () => {
      const error = toForumMutationError(
        apiError(422, 'validation-failed', {
          errors: [{ field: 'title', message: 'RAW SERVER TEXT' }],
        }),
      );

      expect(JSON.stringify(error)).not.toContain('RAW SERVER TEXT');
    });

    it('keeps the first message of a field that appears twice', () => {
      const error = toForumMutationError(
        apiError(422, 'validation-failed', {
          errors: [
            { field: 'title', message: 'a' },
            { field: 'title', message: 'b' },
          ],
        }),
      );

      expect(error.fieldErrors).toEqual({ title: 'community.forums.errors.field.title' });
    });

    it('adds the general validation message when an error is not tied to a known field', () => {
      const error = toForumMutationError(
        apiError(422, 'validation-failed', {
          errors: [
            { field: 'title', message: 'x' },
            { field: 'forumRequest', message: 'y' },
          ],
        }),
      );

      expect(error.kind).toBe('validation');
      expect(error.fieldErrors).toEqual({ title: 'community.forums.errors.field.title' });
      expect(error.messageKey).toBe('community.forums.errors.validation');
    });

    it('uses the general validation message when the 422 carries no errors list', () => {
      const error = toForumMutationError(apiError(422, 'validation-failed'));

      expect(error).toEqual({
        kind: 'validation',
        fieldErrors: {},
        messageKey: 'community.forums.errors.validation',
      });
    });

    it('reads a raw HttpErrorResponse body too', () => {
      const error = toForumMutationError(
        httpError(422, {
          type: 'https://tpi.utn.edu.ar/problems/validation-failed',
          status: 422,
          errors: [{ field: 'description', message: 'x' }],
        }),
      );

      expect(error.kind).toBe('validation');
      expect(error.fieldErrors).toEqual({
        description: 'community.forums.errors.field.description',
      });
    });

    it('ignores a malformed errors member', () => {
      const error = toForumMutationError(apiError(422, 'validation-failed', { errors: 'nope' }));

      expect(error.kind).toBe('validation');
      expect(error.fieldErrors).toEqual({});
      expect(error.messageKey).toBe('community.forums.errors.validation');
    });
  });

  describe('other statuses', () => {
    it('maps 409 community-read-only to read-only', () => {
      expect(toForumMutationError(apiError(409, 'community-read-only'))).toEqual({
        kind: 'read-only',
        fieldErrors: {},
        messageKey: 'community.forums.errors.readOnly',
      });
    });

    it('maps 409 conflict to has-posts, the refusal to delete a forum that holds posts', () => {
      const expected = {
        kind: 'has-posts',
        fieldErrors: {},
        messageKey: 'community.forums.errors.hasPosts',
      };

      expect(toForumMutationError(apiError(409, 'conflict'))).toEqual(expected);
      expect(
        toForumMutationError(
          httpError(409, { type: 'https://tpi.utn.edu.ar/problems/conflict', status: 409 }),
        ),
      ).toEqual(expected);
    });

    it('maps 409 forum-limit-reached to limit-reached, with the max the problem carries', () => {
      expect(
        toForumMutationError(apiError(409, 'forum-limit-reached', { params: { max: 40 } })),
      ).toEqual({
        kind: 'limit-reached',
        fieldErrors: {},
        messageKey: 'community.forums.errors.limitReached',
        messageParams: { max: 40 },
      });
    });

    it('falls back to 50 as the max when the limit problem carries no params', () => {
      const expected = {
        kind: 'limit-reached',
        fieldErrors: {},
        messageKey: 'community.forums.errors.limitReached',
        messageParams: { max: 50 },
      };

      expect(toForumMutationError(apiError(409, 'forum-limit-reached'))).toEqual(expected);
      expect(
        toForumMutationError(apiError(409, 'forum-limit-reached', { params: { max: 'many' } })),
      ).toEqual(expected);
      expect(
        toForumMutationError(
          httpError(409, {
            type: 'https://tpi.utn.edu.ar/problems/forum-limit-reached',
            status: 409,
          }),
        ),
      ).toEqual(expected);
    });

    it('does not mistake the limit for the refusal to delete a forum with posts', () => {
      expect(toForumMutationError(apiError(409, 'conflict')).kind).toBe('has-posts');
      expect(toForumMutationError(apiError(409, 'forum-limit-reached')).kind).toBe('limit-reached');
    });

    it('does not treat another 409 as read-only or has-posts', () => {
      const error = toForumMutationError(apiError(409, 'edit-window-expired'));

      expect(error.kind).toBe('unknown');
      expect(error.messageKey).toBe('community.forums.errors.unknown');
    });

    it('maps 403 to forbidden', () => {
      expect(toForumMutationError(apiError(403, 'access-denied'))).toEqual({
        kind: 'forbidden',
        fieldErrors: {},
        messageKey: 'community.forums.errors.forbidden',
      });
    });

    it('maps 404 to not-found', () => {
      expect(toForumMutationError(apiError(404, 'not-found'))).toEqual({
        kind: 'not-found',
        fieldErrors: {},
        messageKey: 'community.forums.errors.notFound',
      });
    });

    it.each([0, 500, 502, 503, 504])('maps status %i to unavailable', status => {
      const error = toForumMutationError(
        status === 0 ? httpError(0) : apiError(status, 'internal-error'),
      );

      expect(error).toEqual({
        kind: 'unavailable',
        fieldErrors: {},
        messageKey: 'community.forums.errors.unavailable',
      });
    });

    it.each([400, 401, 405, 418])('maps status %i to unknown', status => {
      const error = toForumMutationError(apiError(status, 'bad-request'));

      expect(error).toEqual({
        kind: 'unknown',
        fieldErrors: {},
        messageKey: 'community.forums.errors.unknown',
      });
    });

    it('maps a non-HTTP error to unknown', () => {
      const error = toForumMutationError(new Error('boom'));

      expect(error).toEqual({
        kind: 'unknown',
        fieldErrors: {},
        messageKey: 'community.forums.errors.unknown',
      });
    });

    it.each([null, undefined, 'text', 42])('maps %s to unknown', value => {
      expect(toForumMutationError(value).kind).toBe('unknown');
    });
  });
});
