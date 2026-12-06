import { HttpErrorResponse } from '@angular/common/http';

import { it } from 'vitest';

import { ApiError, ProblemDetails } from '../../../core/models/problem-details.model';

import {
  challengeLoadErrorKey,
  challengeMutationErrorKey,
  challengePublicationErrorKey,
} from './challenge-page-errors';

type GitAuthoringErrorKey = (error: unknown) => string | null;

async function gitAuthoringErrorKey(): Promise<GitAuthoringErrorKey> {
  const module = (await import('./challenge-page-errors')) as unknown as {
    challengeGitAuthoringErrorKey: GitAuthoringErrorKey;
  };
  return module.challengeGitAuthoringErrorKey;
}

function problem(status: number, slug: string, code?: string): ApiError {
  return new ApiError(
    {
      status,
      type: `/errors/${slug}`,
      code,
      detail: 'SQLException at /api/internal',
    } as ProblemDetails,
    slug as ApiError['slug'],
    'Raw backend detail that must never be displayed',
  );
}

describe('challenge page errors', () => {
  it('uses the operation fallback even when an ApiError carries raw validation text', () => {
    expect(
      challengeMutationErrorKey(problem(400, 'validation'), 'challengeForm.errors.create'),
    ).toBe('challengeForm.errors.create');
    expect(
      challengeMutationErrorKey(new Error('Internal failure'), 'teacherCatalog.saveError'),
    ).toBe('teacherCatalog.saveError');
  });

  it.each([
    [401, 'sessionExpired'],
    [403, 'forbidden'],
    [400, 'invalidFilters'],
    [422, 'invalidFilters'],
    [500, 'unavailable'],
    [502, 'unavailable'],
    [503, 'unavailable'],
    [504, 'unavailable'],
  ])('classifies load status %i for both error representations', (status, reason) => {
    for (const failure of [new HttpErrorResponse({ status }), problem(status, 'unknown')]) {
      expect(challengeLoadErrorKey(failure, 'myQuizzes')).toBe(`myQuizzes.errors.${reason}`);
    }
  });

  it('distinguishes an offline response from an unknown failure', () => {
    expect(challengeLoadErrorKey(new HttpErrorResponse({ status: 0 }), 'myQuizzes')).toBe(
      'myQuizzes.errors.network',
    );
    expect(challengeLoadErrorKey(new Error('Unknown failure'), 'myQuizzes')).toBe(
      'myQuizzes.errors.generic',
    );
  });

  it('tells an archived challenge apart from a stale edit, which share the 409 edit-conflict', () => {
    expect(
      challengeMutationErrorKey(
        problem(409, 'edit-conflict', 'ENGINE_CHALLENGE_ARCHIVED'),
        'teacherCatalog.saveError',
      ),
    ).toBe('challengeForm.errors.archived');
    expect(
      challengeMutationErrorKey(
        problem(409, 'edit-conflict', 'ENGINE_CHALLENGE_STALE_VERSION'),
        'teacherCatalog.saveError',
      ),
    ).toBe('challengeForm.errors.conflict');
  });

  it('does not describe a creation refusal as an editing conflict', () => {
    expect(challengeMutationErrorKey(problem(409, 'conflict'), 'challengeForm.errors.create')).toBe(
      'challengeForm.errors.create',
    );
  });

  it('does not claim every publication conflict means missing content', () => {
    expect(challengePublicationErrorKey(new HttpErrorResponse({ status: 409 }))).toBe(
      'teacherCatalog.publication.invalidState',
    );
    expect(challengePublicationErrorKey(problem(409, 'incomplete-challenge'))).toBe(
      'teacherCatalog.publication.incomplete',
    );
    expect(
      challengePublicationErrorKey(
        new HttpErrorResponse({
          status: 409,
          error: { status: 409, type: '/errors/theoretical-content-not-ready' },
        }),
      ),
    ).toBe('teacherCatalog.publication.incomplete');
  });

  it('names the grading plan that blocks a publication instead of every conflict alike', () => {
    const refusal = problem(409, 'grading-plan-mode-conflict', 'ENGINE_GRADING_PLAN_MODE_CONFLICT');
    expect(challengePublicationErrorKey(refusal)).toBe(
      'teacherCatalog.publication.gradingPlanModeConflict',
    );
    // The raw problem body the engine answers over HTTP, without the ApiError wrapper.
    expect(
      challengePublicationErrorKey(
        new HttpErrorResponse({
          status: 409,
          error: { status: 409, code: 'ENGINE_GRADING_PLAN_MODE_CONFLICT' },
        }),
      ),
    ).toBe('teacherCatalog.publication.gradingPlanModeConflict');
    // Any other conflict keeps the generic text.
    expect(challengePublicationErrorKey(problem(409, 'conflict'))).toBe(
      'teacherCatalog.publication.invalidState',
    );
  });

  it.each([500, 502, 503, 504])('does not blame connectivity for publication status %i', status => {
    expect(challengePublicationErrorKey(problem(status, 'service-unavailable'))).toBe(
      'teacherCatalog.publication.unavailable',
    );
  });

  it('explains permission and session refusals without leaking their detail', () => {
    expect(challengePublicationErrorKey(problem(403, 'access-denied'))).toBe(
      'teacherCatalog.publication.forbidden',
    );
    expect(challengeMutationErrorKey(problem(401, 'not-authenticated'), 'fallback')).toBe(
      'challengeForm.errors.sessionExpired',
    );
  });

  it('names the Git authoring refusals by their codes, never by server text', async () => {
    const challengeGitAuthoringErrorKey = await gitAuthoringErrorKey();
    expect(
      challengeGitAuthoringErrorKey(
        problem(422, 'professor-git-not-configured', 'PRACTICAL_PROFESSOR_GIT_NOT_CONFIGURED'),
      ),
    ).toBe('challengeForm.errors.gitNotConfigured');
    expect(
      challengeGitAuthoringErrorKey(
        problem(
          503,
          'practical-authoring-eligibility-unavailable',
          'PRACTICAL_AUTHORING_ELIGIBILITY_UNAVAILABLE',
        ),
      ),
    ).toBe('challengeForm.errors.gitEligibilityUnavailable');
    expect(
      challengeGitAuthoringErrorKey(
        new HttpErrorResponse({
          status: 422,
          error: { code: 'PRACTICAL_PROFESSOR_GIT_NOT_CONFIGURED' },
        }),
      ),
    ).toBe('challengeForm.errors.gitNotConfigured');
  });

  it('explains missing course Git configuration for both error representations', async () => {
    const challengeGitAuthoringErrorKey = await gitAuthoringErrorKey();
    for (const failure of [
      problem(422, 'course-git-not-configured', 'PRACTICAL_COURSE_GIT_NOT_CONFIGURED'),
      new HttpErrorResponse({
        status: 422,
        error: { code: 'PRACTICAL_COURSE_GIT_NOT_CONFIGURED' },
      }),
    ]) {
      expect(challengeGitAuthoringErrorKey(failure)).toBe(
        'challengeForm.errors.courseGitNotConfigured',
      );
    }
  });

  it('does not turn another refusal into a Git identity problem', async () => {
    const challengeGitAuthoringErrorKey = await gitAuthoringErrorKey();
    expect(challengeGitAuthoringErrorKey(problem(422, 'unknown', 'SOMETHING_ELSE'))).toBeNull();
    expect(
      challengeGitAuthoringErrorKey(problem(503, 'identity-unavailable', 'SERVICE_UNAVAILABLE')),
    ).toBeNull();
    expect(challengeGitAuthoringErrorKey(new Error('raw detail'))).toBeNull();
  });
});
