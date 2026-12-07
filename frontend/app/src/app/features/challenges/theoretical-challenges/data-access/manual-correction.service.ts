import { HttpResourceRef } from '@angular/common/http';
import { Injectable, InjectionToken, computed, inject } from '@angular/core';
import { Observable } from 'rxjs';

import { HttpGenericService, valueOr, withSkipErrorToast } from '../../../../core/http';
import { CohortContextFacade } from '../../../courses/data-access/cohort-context.facade';
import { skipErrorToast } from '../../../../core/interceptors/auth.interceptor';
import { ChallengeResponse } from '../../types/challenge-response';

import { OWN_THEORETICAL_CHALLENGES_PATH } from './integrity-review.service';
import {
  AcceptSuggestionRequest,
  CorrectionHistoryEntry,
  PendingByContent,
  PendingCorrection,
  Reanalysis,
  ReanalyzeRequest,
  SettleCorrectionRequest,
  SettledCorrection,
} from './manual-correction.models';

/** Base path of the professor's manual correction queue (HU36). */
export const CORRECTIONS_PATH = '/theoretical-challenge/corrections';

/** The professor's pending open answers, oldest first (HU36 CA1). */
export const PENDING_CORRECTIONS_PATH = `${CORRECTIONS_PATH}/pending`;

/**
 * HU123: the queue with the answers already graded, each in its place, so the
 * professor sees the progress and every answer keeps its number after a reload.
 */
export const QUEUE_WITH_GRADED_PATH = `${PENDING_CORRECTIONS_PATH}?include_graded=true`;

/** How many answers wait in each of the professor's contents (HU36 extra). */
export const PENDING_BY_CONTENT_PATH = `${PENDING_CORRECTIONS_PATH}/count`;

/**
 * Builds the endpoint that settles one open answer (HU36 CA2).
 * @param correctionId the answer to grade, as the queue returned it
 * @returns the `POST /corrections/{id}` endpoint
 */
export const settleCorrectionEndpoint = (correctionId: string): string =>
  `${CORRECTIONS_PATH}/${correctionId}`;

/**
 * Builds the endpoint that settles an answer with its Servicio de LLM / Inteligencia Artificial suggestion (HU91, HU123).
 * @param correctionId the answer to grade, as the queue returned it
 * @returns the `POST /corrections/{id}/accept-suggestion` endpoint
 */
export const acceptSuggestionEndpoint = (correctionId: string): string =>
  `${CORRECTIONS_PATH}/${correctionId}/accept-suggestion`;

/**
 * Builds the endpoint that asks the AI for a new analysis of an answer's suggestion.
 * @param correctionId the answer, as the queue returned it
 * @returns the `POST /corrections/{id}/reanalyze` endpoint
 */
export const reanalyzeEndpoint = (correctionId: string): string =>
  `${CORRECTIONS_PATH}/${correctionId}/reanalyze`;

/**
 * The longest context for the AI the screen accepts: the limit of its field. The backend rejects a
 * longer one; this service only trims it.
 */
export const MAX_REANALYSIS_CONTEXT_LENGTH = 1000;

/**
 * The feedback as it travels: trimmed, and left out when blank.
 * @param feedback what the professor wrote, if anything
 * @returns the body fragment with the feedback, or an empty one
 */
const feedbackOf = (feedback: string | null | undefined): { teacherFeedback?: string } => {
  const text = feedback?.trim();
  return text ? { teacherFeedback: text } : {};
};

/**
 * Builds the endpoint that retrieves the audit history of an open answer (HU34).
 * @param correctionId the answer whose history is requested
 * @returns the `GET /corrections/{id}/history` endpoint
 */
export const correctionHistoryEndpoint = (correctionId: string): string =>
  `${CORRECTIONS_PATH}/${correctionId}/history`;

/**
 * Whether the service already answers the correction history (HU34). The back
 * does not implement `GET /corrections/{id}/history` yet, so the "Historial"
 * action stays hidden instead of failing; switch the default to `true` when it ships.
 */
export const CORRECTION_HISTORY_AVAILABLE = new InjectionToken<boolean>(
  'CORRECTION_HISTORY_AVAILABLE',
  { factory: (): boolean => false },
);

/** The correction queue of one course and how many answers wait in each of its contents. */
export interface CourseCorrections {
  /** The course queue, graded answers included (HU123), each with its student (D25). */
  readonly queue: HttpResourceRef<PendingCorrection[] | undefined>;
  readonly pendingByContent: HttpResourceRef<PendingByContent[] | undefined>;
}

/** The `cohortId=` query of a course, or undefined without one: then nothing is read. */
const courseQuery = (cohortId: string | undefined): string | undefined =>
  cohortId ? `cohortId=${encodeURIComponent(cohortId)}` : undefined;

/**
 * Access to the professor's manual correction queue. The queue is anonymous
 * (HU56): nothing here reads or sends who the student is.
 */
@Injectable({ providedIn: 'root' })
export class ManualCorrectionService {
  private readonly httpService = inject(HttpGenericService);
  private readonly cohortContext = inject(CohortContextFacade);
  private readonly cohortQuery = (): string => {
    const id = this.cohortContext.cohort()?.id;
    return id ? `&cohortId=${encodeURIComponent(id)}` : '';
  };

  /** The pending open answers of the professor's contents, oldest first. */
  readonly pending = this.httpService.resource<PendingCorrection[]>(() => ({
    url: `${QUEUE_WITH_GRADED_PATH}${this.cohortQuery()}`,
    context: skipErrorToast(),
  }));

  /** How many answers wait in each content. */
  readonly pendingByContent = this.httpService.resource<PendingByContent[]>(() => ({
    url: `${PENDING_BY_CONTENT_PATH}${this.cohortQuery().replace('&', '?')}`,
    context: skipErrorToast(),
  }));

  /**
   * HU123: the professor's theoretical challenges, to name each group of the
   * queue. Our service only knows the challenge id, so the name comes from the
   * engine; it is asked only once some answer carries one.
   */
  private readonly challenges = this.httpService.resource<ChallengeResponse>(() =>
    (valueOr(this.pending, undefined) ?? []).some(item => item.challengeId)
      ? withSkipErrorToast(OWN_THEORETICAL_CHALLENGES_PATH)
      : undefined,
  );

  /**
   * HU123: each challenge by id, with its title and the period it was open to take; empty
   * while the engine has not answered.
   */
  readonly challengesById = computed(
    () =>
      new Map(
        (valueOr(this.challenges, undefined)?.content ?? []).map(challenge => [
          challenge.id,
          challenge,
        ]),
      ),
  );

  /**
   * The queue and its counts of one course, for a screen outside the course pages (the submission
   * tracking), where the course context may not be loaded. Nothing is read without a course. Call it
   * in an injection context.
   * @param cohortId the course, read again whenever it changes
   * @returns both reads of the course
   */
  courseCorrections(cohortId: () => string | undefined): CourseCorrections {
    return {
      queue: this.courseQueue(cohortId),
      pendingByContent: this.httpService.resource<PendingByContent[]>(() => {
        const course = courseQuery(cohortId());
        return course
          ? { url: `${PENDING_BY_CONTENT_PATH}?${course}`, context: skipErrorToast() }
          : undefined;
      }),
    };
  }

  /**
   * The queue of one course, graded answers included, each with its Servicio de LLM / Inteligencia Artificial suggestion (HU91,
   * HU123): for a screen outside the queue that only needs the answers, such as the professor's
   * view of one attempt. Nothing is read without a course. Call it in an injection context.
   * @param cohortId the course, read again whenever it changes
   * @returns the read of the course queue
   */
  courseQueue(cohortId: () => string | undefined): CourseCorrections['queue'] {
    return this.httpService.resource<PendingCorrection[]>(() => {
      const course = courseQuery(cohortId());
      return course
        ? { url: `${QUEUE_WITH_GRADED_PATH}&${course}`, context: skipErrorToast() }
        : undefined;
    });
  }

  /**
   * Settles the grade of one open answer. Grading is an imperative mutation,
   * so it stays an Observable. The correction page shows its own error, so the global toast
   * stays quiet.
   * @param correctionId the answer to grade
   * @param points the grade out of 100
   * @param reason the mandatory reason when re-grading an already settled score (HU34)
   * @param teacherFeedback HU123: what the student reads; blank, a re-grade keeps the previous one
   * @returns the settled grade
   */
  settle(
    correctionId: string,
    points: number,
    reason?: string | null,
    teacherFeedback?: string | null,
  ): Observable<SettledCorrection> {
    const payload: SettleCorrectionRequest = {
      ...(reason != null && reason.trim().length > 0
        ? { points, reason: reason.trim() }
        : { points }),
      ...feedbackOf(teacherFeedback),
    };
    return this.httpService.post<SettledCorrection, SettleCorrectionRequest>(
      settleCorrectionEndpoint(correctionId),
      payload,
      { context: skipErrorToast() },
    );
  }

  /**
   * Settles the grade Servicio de LLM / Inteligencia Artificial suggests (HU123). The service answers 409 when
   * the answer has no suggestion, already has a grade or its deadline passed. Like
   * {@link settle}, the page shows its own error, so the global toast stays quiet.
   * @param correctionId the answer to grade
   * @param teacherFeedback what the student reads; blank, the student sees no text
   * @returns the settled grade
   */
  acceptSuggestion(
    correctionId: string,
    teacherFeedback?: string | null,
  ): Observable<SettledCorrection> {
    return this.httpService.post<SettledCorrection, AcceptSuggestionRequest>(
      acceptSuggestionEndpoint(correctionId),
      feedbackOf(teacherFeedback),
      { context: skipErrorToast() },
    );
  }

  /**
   * Asks the AI for a new analysis of an answer's suggestion. The service only registers it (202)
   * and a sweep runs it, so the queue says when it ends. Like {@link settle}, the page shows its
   * own error, so the global toast stays quiet.
   * @param correctionId the answer
   * @param teacherContext what the AI should keep in mind; trimmed, and left out when blank
   * @returns the new analysis, already `REQUESTED`
   */
  reanalyze(correctionId: string, teacherContext?: string | null): Observable<Reanalysis> {
    const context = teacherContext?.trim();
    return this.httpService.post<Reanalysis, ReanalyzeRequest>(
      reanalyzeEndpoint(correctionId),
      context ? { teacherContext: context } : {},
      { context: skipErrorToast() },
    );
  }

  /**
   * Retrieves the full audit history of an open answer (HU34).
   * @param correctionId the answer whose history is requested
   * @returns an Observable of the history entries in chronological order
   */
  history(correctionId: string): Observable<CorrectionHistoryEntry[]> {
    return this.httpService.get<CorrectionHistoryEntry[]>(correctionHistoryEndpoint(correctionId), {
      context: skipErrorToast(),
    });
  }

  /** Reloads the queue and the counts after a grade is settled. */
  reload(): void {
    this.pending.reload();
    this.pendingByContent.reload();
  }
}
