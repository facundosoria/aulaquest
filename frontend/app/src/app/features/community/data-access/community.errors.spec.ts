import { HttpErrorResponse } from '@angular/common/http';

import es from '../../../../assets/i18n/es.json';
import { ApiError, type ProblemDetails } from '../../../core/models/problem-details.model';
import {
  communityFailureCause,
  describeCommunityFailure,
  type CommunityAction,
  type CommunityFailureCause,
} from './community.errors';

const problem = (status: number, type: string, extra: object = {}): ProblemDetails => ({
  type,
  title: 'Failure',
  status,
  detail: 'detail',
  instance: '/api/community',
  requestId: 'req-1',
  ...extra,
});

/** An error as the auth interceptor throws it: an `ApiError` wrapping the problem. */
const apiError = (status: number, slug: string, extra: object = {}): ApiError =>
  new ApiError(problem(status, `https://tpi.utn.frc/errors/${slug}`, extra), slug as never);

const ACTIONS: readonly CommunityAction[] = [
  'report',
  'hide',
  'dismiss',
  'restore',
  'load',
  'publish',
];

const CAUSES: readonly CommunityFailureCause[] = [
  'offline',
  'session',
  'forbidden',
  'notFound',
  'conflict',
  'readOnly',
  'invalid',
  'tooMany',
  'unavailable',
  'server',
  'contract',
  'unexpected',
];

/** Reads a dotted key out of the Spanish dictionary, or `undefined` when it is missing. */
function spanish(key: string): unknown {
  return key
    .split('.')
    .reduce<unknown>(
      (node, part) =>
        node && typeof node === 'object' ? (node as Record<string, unknown>)[part] : undefined,
      es,
    );
}

describe('communityFailureCause', () => {
  for (const row of [
    ['community-read-only', 409, 'readOnly'],
    ['conflict', 409, 'conflict'],
    ['access-denied', 403, 'forbidden'],
    ['not-authenticated', 401, 'session'],
    ['session-closed', 401, 'session'],
    ['session-superseded', 401, 'session'],
    ['not-found', 404, 'notFound'],
    ['validation-failed', 422, 'invalid'],
    ['bad-request', 400, 'invalid'],
    ['too-many-attempts', 429, 'tooMany'],
    ['service-unavailable', 503, 'unavailable'],
    ['internal-error', 500, 'server'],
    ['route-not-found', 404, 'contract'],
    ['method-not-allowed', 405, 'contract'],
    ['unsupported-media-type', 415, 'contract'],
  ] as const) {
    const [slug, status, cause] = row;
    it(`reads the "${slug}" problem type as ${cause}`, () => {
      expect(communityFailureCause(apiError(status, slug))).toBe(cause);
    });
  }

  it('trusts the problem type over the status: a 404 route-not-found is a contract bug', () => {
    expect(communityFailureCause(apiError(404, 'route-not-found'))).toBe('contract');
    expect(communityFailureCause(apiError(404, 'not-found'))).toBe('notFound');
  });

  for (const row of [
    [0, 'offline'],
    [401, 'session'],
    [403, 'forbidden'],
    [404, 'notFound'],
    [405, 'contract'],
    [409, 'conflict'],
    [422, 'invalid'],
    [429, 'tooMany'],
    [502, 'unavailable'],
    [503, 'unavailable'],
    [504, 'unavailable'],
    [500, 'server'],
    [418, 'unexpected'],
  ] as const) {
    const [status, cause] = row;
    it(`reads a ${status} without a problem body as ${cause}`, () => {
      expect(communityFailureCause(new HttpErrorResponse({ status }))).toBe(cause);
    });
  }

  it('reads a failure that never was an HTTP response as unexpected', () => {
    expect(communityFailureCause(new Error('boom'))).toBe('unexpected');
    expect(communityFailureCause(undefined)).toBe('unexpected');
  });
});

describe('describeCommunityFailure', () => {
  it('has its own message for every action and cause, in the dictionary', () => {
    for (const action of ACTIONS) {
      for (const cause of CAUSES) {
        const key = `community.errors.${action}.${cause}`;
        expect({ key, type: typeof spanish(key) }).toEqual({ key, type: 'string' });
      }
    }
  });

  it('never reuses one message across actions for the same cause', () => {
    for (const cause of CAUSES) {
      const texts = ACTIONS.map(action => spanish(`community.errors.${action}.${cause}`));
      // hide and dismiss share the "another moderator resolved it" conflict on purpose.
      const distinct = new Set(texts);
      expect({ cause, distinct: distinct.size >= (cause === 'conflict' ? 4 : 5) }).toEqual({
        cause,
        distinct: true,
      });
    }
  });

  it('keys each failure by the action that failed', () => {
    const error = apiError(403, 'access-denied');

    expect(describeCommunityFailure(error, 'hide')).toBe('community.errors.hide.forbidden');
    expect(describeCommunityFailure(error, 'load')).toBe('community.errors.load.forbidden');
  });

  it('names the field to fix when a 422 reports one', () => {
    const blankReason = apiError(422, 'validation-failed', {
      errors: [{ field: 'reason', message: 'reason must not be blank' }],
    });
    const notes = apiError(422, 'validation-failed', {
      errors: [{ field: 'resolution_notes', message: 'too long' }],
    });
    const wrongReport = apiError(422, 'validation-failed', { errors: [{ field: 'report_id' }] });

    expect(describeCommunityFailure(blankReason, 'hide')).toBe(
      'community.errors.field.moderationReason',
    );
    expect(describeCommunityFailure(notes, 'dismiss')).toBe(
      'community.errors.field.resolutionNotes',
    );
    expect(describeCommunityFailure(wrongReport, 'hide')).toBe('community.errors.field.reportId');
  });

  it('keeps every field message in the dictionary', () => {
    for (const field of [
      'moderationReason',
      'resolutionNotes',
      'reportId',
      'action',
      'status',
      'target',
      'page',
      'search',
      'challengeId',
      'postTitle',
      'content',
      'tags',
      'postType',
      'forumId',
    ]) {
      expect({ field, type: typeof spanish(`community.errors.field.${field}`) }).toEqual({
        field,
        type: 'string',
      });
    }
  });

  it('describes publish specific failures correctly', () => {
    const resolutionError = apiError(403, 'resolution-not-allowed-yet');
    const challengeNotFound = apiError(422, 'challenge-not-found');
    const challengeNotPublished = apiError(422, 'challenge-not-published');
    const forumArchived = apiError(409, 'forum-archived');

    expect(describeCommunityFailure(resolutionError, 'publish')).toBe(
      'community.errors.publish.resolutionNotAllowed',
    );
    expect(describeCommunityFailure(challengeNotFound, 'publish')).toBe(
      'community.errors.publish.challengeNotFound',
    );
    expect(describeCommunityFailure(challengeNotPublished, 'publish')).toBe(
      'community.errors.publish.challengeNotPublished',
    );
    expect(describeCommunityFailure(forumArchived, 'publish')).toBe(
      'community.errors.publish.conflict',
    );
  });

  it('keeps other actions safe when receiving challenge slugs', () => {
    const resolutionError = apiError(403, 'resolution-not-allowed-yet');
    expect(describeCommunityFailure(resolutionError, 'load')).toBe(
      'community.errors.load.forbidden',
    );
  });

  it('falls back to the action message when a 422 names no known field', () => {
    const error = apiError(422, 'validation-failed', { errors: [{ field: 'unknown' }] });

    expect(describeCommunityFailure(error, 'hide')).toBe('community.errors.hide.invalid');
    expect(describeCommunityFailure(apiError(422, 'validation-failed'), 'dismiss')).toBe(
      'community.errors.dismiss.invalid',
    );
  });

  it('keys the moderator actions by cause', () => {
    expect(describeCommunityFailure(apiError(409, 'conflict'), 'assign')).toBe(
      'community.errors.assign.conflict',
    );
    expect(describeCommunityFailure(apiError(422, 'validation-failed'), 'assign')).toBe(
      'community.errors.assign.invalid',
    );
    expect(describeCommunityFailure(apiError(404, 'not-found'), 'revoke')).toBe(
      'community.errors.revoke.notFound',
    );
    expect(describeCommunityFailure(apiError(403, 'access-denied'), 'revoke')).toBe(
      'community.errors.revoke.forbidden',
    );
  });

  it('names the moderator fields a 422 reports', () => {
    const student = apiError(422, 'validation-failed', { errors: [{ field: 'student_user_id' }] });
    const expiry = apiError(422, 'validation-failed', { errors: [{ field: 'expires_at' }] });
    const why = apiError(422, 'validation-failed', { errors: [{ field: 'revocation_reason' }] });

    expect(describeCommunityFailure(student, 'assign')).toBe('community.errors.field.student');
    expect(describeCommunityFailure(expiry, 'assign')).toBe('community.errors.field.expiresAt');
    expect(describeCommunityFailure(why, 'revoke')).toBe('community.errors.field.revocationReason');
  });

  it('describes a lost connection per action', () => {
    const offline = new HttpErrorResponse({ status: 0 });

    expect(describeCommunityFailure(offline, 'restore')).toBe('community.errors.restore.offline');
    expect(describeCommunityFailure(offline, 'load')).toBe('community.errors.load.offline');
  });
});
