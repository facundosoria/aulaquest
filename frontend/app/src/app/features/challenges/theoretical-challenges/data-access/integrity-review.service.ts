import type { HttpResourceRef } from '@angular/common/http';
import { Injectable, computed, effect, inject, signal } from '@angular/core';

import { HttpGenericService, skipErrorToast, valueOr } from '../../../../core/http';
import { CohortGradesService } from '../../../courses/data-access/cohort-grades.service';
import { ChallengeResponse } from '../../types/challenge-response';

import { IntegrityReviewDetail, IntegrityReviewList } from './integrity-review.models';

export const INTEGRITY_REVIEW_PATH = '/theoretical-challenge/corrections/integrity';

/**
 * The professor's own theoretical challenges, to name each attempt and to filter by challenge:
 * our service only knows the challenge id. One page of the engine's largest size is enough for a
 * professor's catalogue; an attempt whose challenge is not on it shows a generic name.
 */
export const OWN_THEORETICAL_CHALLENGES_PATH =
  '/engine-challenge/challenges?type=THEORETICAL&includeArchived=true&page=0&size=100';

/** Reads the flagged integrity review queue and its event/snapshot detail (HU115). */
@Injectable({ providedIn: 'root' })
export class IntegrityReviewService {
  private readonly http = inject(HttpGenericService);
  readonly challengeId = signal('');
  /** The course the review is about, from the URL: without it the back lists only the quizzes with no course. */
  readonly cohortId = signal('');
  readonly page = signal(0);
  readonly size = signal(10);

  readonly list = this.http.resource<IntegrityReviewList>(() => {
    const params = new URLSearchParams({
      page: String(this.page()),
      size: String(this.size()),
      status: 'OPEN',
    });
    const challengeId = this.challengeId().trim();
    if (challengeId) params.set('challenge_id', challengeId);
    const cohortId = this.cohortId().trim();
    if (cohortId) params.set('cohortId', cohortId);
    return { url: `${INTEGRITY_REVIEW_PATH}?${params.toString()}`, context: skipErrorToast() };
  });

  /**
   * Resolving the last attempt of the last page leaves that page empty while others still hold
   * pending ones: going back to the last page that exists keeps the queue reviewable.
   */
  private readonly keepPageInRange = effect(() => {
    // A failed read makes `value()` throw: `valueOr` leaves it to the queue, which shows its error state.
    const result = valueOr(this.list, undefined);
    if (!result || result.items.length > 0 || result.total === 0) return;
    const lastPage = Math.max(0, Math.ceil(result.total / this.size()) - 1);
    if (this.page() > lastPage) this.page.set(lastPage);
  });

  readonly challenges = this.http.resource<ChallengeResponse>(
    () => OWN_THEORETICAL_CHALLENGES_PATH,
  );

  /** Challenge id to its current title; empty while the engine has not answered (or when it failed). */
  readonly challengeTitles = computed(
    () =>
      new Map(
        (this.challenges.hasValue() ? (this.challenges.value()?.content ?? []) : []).map(
          challenge => [challenge.id, challenge.title],
        ),
      ),
  );

  /** The challenges of the course, read like the gradebook does: the engine's list is the professor's, of every course. */
  private readonly courseGradebook = inject(CohortGradesService).gradebook(() => {
    const cohortId = this.cohortId().trim();
    return cohortId ? { cohortId } : undefined;
  });

  /**
   * What the challenge filter offers: with a course, the quizzes of its gradebook (also a co-teacher's, which
   * the professor's own list lacks), none while they load; without one, the professor's own.
   */
  readonly filterTitles = computed(() => {
    if (!this.cohortId().trim()) return this.challengeTitles();
    const columns = this.courseGradebook.hasValue()
      ? (this.courseGradebook.value()?.columns ?? [])
      : [];
    return new Map(
      columns
        .filter(column => column.contentType !== 'PRACTICAL')
        .map((column): [string, string] => [column.challengeId, column.title]),
    );
  });

  /**
   * The title of a challenge to name an alert: the professor's own list first, then the quizzes of the course
   * (a co-teacher's is only there).
   * @param challengeId the challenge of the alert
   * @returns its title, or undefined when neither list knows it
   */
  titleOf(challengeId: string | null): string | undefined {
    if (!challengeId) return undefined;
    return this.challengeTitles().get(challengeId) ?? this.filterTitles().get(challengeId);
  }

  detail(evaluationId: () => string): HttpResourceRef<IntegrityReviewDetail | undefined> {
    return this.http.resource<IntegrityReviewDetail>(() => {
      const id = evaluationId();
      return id
        ? { url: `${INTEGRITY_REVIEW_PATH}/${encodeURIComponent(id)}`, context: skipErrorToast() }
        : undefined;
    });
  }
}
