import { HttpContext, HttpResourceRef } from '@angular/common/http';
import { Injectable, ResourceRef, inject } from '@angular/core';
import { rxResource } from '@angular/core/rxjs-interop';

import { EMPTY, Observable, catchError, expand, map, of, reduce, tap, throwError } from 'rxjs';

import { HttpGenericService } from '../../../../core/http';
import { I18nPort } from '../../../../core/i18n';
import { SKIP_ERROR_TOAST } from '../../../../core/interceptors/auth.interceptor';
import { httpStatusOf } from '../../../../core/models/problem-details.model';

import { MyAttempt, MyAttemptsWirePage } from '../../data-access/my-attempts.models';
import { PRACTICAL_CHALLENGE_API_PATH } from '../../practical-challenges/data-access/practical-challenges.service';
import { PracticalChallengeDetail } from '../../practical-challenges/data-access/practical-challenges.models';
import {
  AttemptHistoryRow,
  ChallengeAttemptList,
  ChallengeProgress,
  Correction,
  CountedAttemptRef,
  CourseProgressWirePage,
  MotorAttemptReview,
  NodeCountedAttempt,
  SubmissionDiff,
  SubmissionFiles,
  SubmissionMetadata,
} from './attempt-feedback.models';
import { attemptsOfChallenge, historyOfChallenge, toNumber } from './attempt-feedback.rules';
import { AiEvaluation } from './ai-evaluation.models';
import { AiUsageFeedback } from './ai-usage-feedback.models';

/** Motor's largest page for both listings. */
const PAGE_SIZE = 48;
/** Upper bound of pages read while looking for one challenge, so the loop always ends. */
const MAX_PAGES = 20;
const CACHE_TTL_MS = 30_000;
const MAX_CACHED_READS = 48;

const encode = (value: string): string => encodeURIComponent(value);

/** Identity of one counted attempt read, shared by its cache and its unavailable answer. */
const countedAttemptKey = (ref: CountedAttemptRef): string =>
  `${ref.courseId}:${ref.studentId ?? 'me'}:${ref.nodeId}:${ref.challengeId}`;

/** A 403 or a 404 says this caller cannot read it: another read would answer the same. */
const isUnavailable = (error: unknown): boolean => {
  const status = httpStatusOf(error);
  return status === 403 || status === 404;
};

/**
 * The review page explains every failure of its reads itself (the review states, the AI
 * evaluation callout, the code viewer with Retry), so the global toast stays off.
 */
const quiet = (): HttpContext => new HttpContext().set(SKIP_ERROR_TOAST, true);

/**
 * Data source of the practical review screen. The page talks only to this service.
 *
 * Sources (issue #316 of the engine):
 * - Motor: the composed review (academic result plus the technical detail of the correction that
 *   set it, read by its `correction_id`, never the latest), the attempt that counts for the
 *   roadmap node, the student's own attempt list and the course progress.
 * - Practical, through the gateway: the submission metadata, its files and the AI-use evaluation.
 *
 * Practical travels snake_case, so every request goes through the shared case converter.
 */
@Injectable({ providedIn: 'root' })
export class AttemptFeedbackService {
  private readonly http = inject(HttpGenericService);
  private readonly i18n = inject(I18nPort);
  /** Optional highlighting metadata; its failure never blocks the submission. */
  challenge(
    challenge_id: () => string | undefined,
  ): HttpResourceRef<PracticalChallengeDetail | undefined> {
    return this.http.resource<PracticalChallengeDetail>(() => {
      const id = challenge_id();
      return id
        ? {
            url: `${PRACTICAL_CHALLENGE_API_PATH}/challenges/${encode(id)}`,
            context: new HttpContext().set(SKIP_ERROR_TOAST, true),
          }
        : undefined;
    });
  }
  /** Page-scoped, short-lived snapshots; never persisted or shared between signed-in people. */
  private readonly cache = new Map<string, { value: unknown; expiresAt: number }>();
  /**
   * Counted attempts this caller may not read (403/404). A denial is an answer, not a transient
   * failure: asking again on every reload of the page only repeats the same refused request.
   */
  private readonly unavailableCounted = new Set<string>();

  clearCache(): void {
    this.cache.clear();
    this.unavailableCounted.clear();
  }

  /** Read on demand through Practical; service credentials never reach the browser. */
  aiEvaluation(attemptId: () => string | undefined): HttpResourceRef<AiEvaluation | undefined> {
    return this.http.resource<AiEvaluation>(() => {
      const id = attemptId();
      return id
        ? {
            url: `${PRACTICAL_CHALLENGE_API_PATH}/attempts/${encode(id)}/ai-evaluation`,
            context: quiet(),
          }
        : undefined;
    });
  }

  /**
   * The formative feedback on how the student used the AI. Practical answers 404 while the attempt
   * is open, to another student or when it does not exist; the page then shows nothing.
   */
  aiUsageFeedback(
    attemptId: () => string | undefined,
  ): HttpResourceRef<AiUsageFeedback | undefined> {
    return this.http.resource<AiUsageFeedback>(() => {
      const id = attemptId();
      return id
        ? {
            url: `${PRACTICAL_CHALLENGE_API_PATH}/attempts/${encode(id)}/ai-usage-feedback`,
            context: quiet(),
          }
        : undefined;
    });
  }

  private remember<T>(
    key: string,
    load: () => Observable<T>,
    cacheable: (value: T) => boolean = () => true,
  ): Observable<T> {
    const cached = this.cache.get(key);
    if (cached && cached.expiresAt > Date.now()) return of(cached.value as T);
    this.cache.delete(key);
    return load().pipe(
      tap(value => {
        if (!cacheable(value)) return;
        if (this.cache.size >= MAX_CACHED_READS) {
          const oldest = this.cache.keys().next().value;
          if (oldest !== undefined) this.cache.delete(oldest);
        }
        this.cache.set(key, { value, expiresAt: Date.now() + CACHE_TTL_MS });
      }),
    );
  }

  /**
   * Review composed by Motor: the academic result and the technical detail of the same
   * correction that set it. 404/403 mean it is not available to this student. Sends the UI
   * language as `Accept-Language`, which Motor forwards to Practical, and reads the language
   * signal inside the request so a language change reads the review again in the new language.
   * Only a closed review with its feedback is cached: a hidden, pending or unavailable one may change.
   */
  review(attemptId: () => string | undefined): ResourceRef<MotorAttemptReview | undefined> {
    return rxResource({
      params: () => {
        const id = attemptId();
        return id ? { id, locale: this.i18n.locale() } : undefined;
      },
      stream: ({ params }) =>
        this.remember(
          `review:${params.id}:${params.locale}`,
          () =>
            this.http.get<MotorAttemptReview>(
              `/engine-challenge/attempts/${encode(params.id)}/review`,
              {
                headers: { 'Accept-Language': params.locale },
                context: quiet(),
              },
            ),
          // A corrected attempt still waiting for its AI-use evaluation closes in place.
          value => value.feedbackState === 'AVAILABLE' && value.result?.status !== 'SUBMITTED',
        ),
    });
  }

  /**
   * One stored correction read by its id, as Practical keeps it. The review composes the academic
   * result and the generic technical detail through Motor; this read recovers the deterministic
   * refactoring evidence without depending on the composed review forwarding it. The id comes from
   * the review, so the block always describes the correction that set the grade. 404/403 mean it is
   * not available to this caller. Only a `COMPLETED` answer is cached: a pending one may complete
   * in place.
   */
  correction(
    target: () => { attemptId: string; correctionId: string } | undefined,
  ): ResourceRef<Correction | undefined> {
    return rxResource({
      params: () => {
        const ref = target();
        return ref ? { ...ref, locale: this.i18n.locale() } : undefined;
      },
      stream: ({ params }) =>
        this.remember(
          `correction:${params.attemptId}:${params.correctionId}:${params.locale}`,
          () =>
            this.http.get<Correction>(
              `${PRACTICAL_CHALLENGE_API_PATH}/attempts/${encode(params.attemptId)}/corrections/${encode(params.correctionId)}`,
              {
                headers: { 'Accept-Language': params.locale },
                context: new HttpContext().set(SKIP_ERROR_TOAST, true),
              },
            ),
          value => value.status === 'COMPLETED',
        ),
    });
  }

  /**
   * Latest stored correction of an attempt, as Practical keeps it. It is the fallback for the
   * deterministic refactoring evidence when Motor returns no correction id (LLM publications) or
   * the id it returned is not readable. Only a `COMPLETED` answer is cached.
   */
  latestCorrection(attemptId: () => string | undefined): ResourceRef<Correction | undefined> {
    return rxResource({
      params: () => {
        const id = attemptId();
        return id ? { id, locale: this.i18n.locale() } : undefined;
      },
      stream: ({ params }) =>
        this.remember(
          `correction-latest:${params.id}:${params.locale}`,
          () =>
            this.http.get<Correction>(
              `${PRACTICAL_CHALLENGE_API_PATH}/attempts/${encode(params.id)}/correction`,
              {
                headers: { 'Accept-Language': params.locale },
                context: new HttpContext().set(SKIP_ERROR_TOAST, true),
              },
            ),
          value => value.status === 'COMPLETED',
        ),
    });
  }

  /**
   * Attempt that counts for the roadmap node of the reviewed attempt, by the challenge rule, with
   * the attempts left (Motor). Not read for attempts opened without a node. Only a `COUNTED`
   * answer is cached: a pending or in-progress one changes as soon as the correction lands.
   * A 403/404 answers that this caller cannot read it, so it is not asked again until the page
   * clears the cache on an explicit refresh.
   */
  countedAttempt(
    ref: () => CountedAttemptRef | undefined,
  ): ResourceRef<NodeCountedAttempt | undefined> {
    return rxResource({
      params: ref,
      stream: ({ params }) => {
        const key = countedAttemptKey(params);
        if (this.unavailableCounted.has(key)) return of(undefined);
        return this.remember(
          `counted:${key}`,
          () =>
            this.http
              .get<NodeCountedAttempt>(
                `/engine-challenge/courses/${encode(params.courseId)}/students/` +
                  `${params.studentId ? encode(params.studentId) : 'me'}/nodes/` +
                  `${encode(params.nodeId)}/challenges/${encode(params.challengeId)}/counted-attempt`,
                { context: quiet() },
              )
              .pipe(
                catchError((error: unknown) => {
                  if (isUnavailable(error)) this.unavailableCounted.add(key);
                  return throwError(() => error);
                }),
              ),
          value => value.state === 'COUNTED',
        );
      },
    });
  }

  /** Metadata of the frozen submission (Practical). Independent of the correction and of Git. */
  submission(attemptId: () => string | undefined): ResourceRef<SubmissionMetadata | undefined> {
    return rxResource({
      params: attemptId,
      stream: ({ params }) =>
        this.remember(`submission:${params}`, () =>
          this.http.get<SubmissionMetadata>(
            `${PRACTICAL_CHALLENGE_API_PATH}/attempts/${encode(params)}/submission`,
            { context: quiet() },
          ),
        ),
    });
  }

  /** Files of the frozen submission (Practical). Read-only text; loaded only on demand. */
  files(attemptId: () => string | undefined): ResourceRef<SubmissionFiles | undefined> {
    return rxResource({
      params: attemptId,
      stream: ({ params }) =>
        this.remember(`files:${params}`, () =>
          this.http.get<SubmissionFiles>(
            `${PRACTICAL_CHALLENGE_API_PATH}/attempts/${encode(params)}/submission/files`,
            { context: quiet() },
          ),
        ),
    });
  }

  /** Changes of the frozen submission against its starting template (Practical). On demand. */
  diff(attemptId: () => string | undefined): ResourceRef<SubmissionDiff | undefined> {
    return rxResource({
      params: attemptId,
      stream: ({ params }) =>
        this.remember(`diff:${params}`, () =>
          this.http.get<SubmissionDiff>(
            `${PRACTICAL_CHALLENGE_API_PATH}/attempts/${encode(params)}/submission/diff`,
            { context: quiet() },
          ),
        ),
    });
  }

  /**
   * The student's practical attempts of one challenge, read from the own-attempt list and
   * filtered by challenge and course. `null` when the list has none for that pair.
   */
  challengeAttempts(
    target: () => { challengeId: string; courseId: string } | undefined,
  ): ResourceRef<ChallengeAttemptList | null | undefined> {
    return rxResource({
      params: target,
      stream: ({ params }) =>
        this.remember(`history:${params.courseId}:${params.challengeId}`, () =>
          this.allOwnAttempts().pipe(
            map(attempts => attemptsOfChallenge(attempts, params.challengeId, params.courseId)),
          ),
        ),
    });
  }

  /**
   * The attempts of one challenge of one student, from Motor's history. Only the teacher route
   * uses it: Motor accepts a professor assigned to the course with an explicit `studentId`, and
   * the own-attempt list above answers `STUDENT` only. `null` when the history is empty. Another
   * professor gets a 403 on purpose, which the page shows as history not available: no toast.
   */
  studentChallengeAttempts(
    target: () => { challengeId: string; courseId: string; studentId: string } | undefined,
  ): ResourceRef<ChallengeAttemptList | null | undefined> {
    return rxResource({
      params: target,
      stream: ({ params }) =>
        this.remember(`history:${params.courseId}:${params.challengeId}:${params.studentId}`, () =>
          this.http
            .get<AttemptHistoryRow[]>(
              `/engine-challenge/challenges/${encode(params.challengeId)}/attempts?courseId=${encode(params.courseId)}&studentId=${encode(params.studentId)}`,
              { context: quiet() },
            )
            .pipe(map(rows => historyOfChallenge(rows, params.courseId))),
        ),
    });
  }

  /**
   * Attempts left and counted score of the challenge, from Motor's course progress. `null`
   * when the progress does not list the challenge. With a `studentId` (teacher route) the
   * progress is the one of that student; without it, the one of the signed-in student. A professor
   * not assigned to the course gets a 403, which the page shows as data not available: no toast.
   */
  progress(
    target: () => { courseId: string; challengeId: string; studentId?: string } | undefined,
  ): ResourceRef<ChallengeProgress | null | undefined> {
    return rxResource({
      params: target,
      stream: ({ params }) =>
        this.remember(
          `progress:${params.courseId}:${params.challengeId}:${params.studentId ?? ''}`,
          () =>
            this.courseProgress(params.courseId, params.studentId).pipe(
              map(rows => {
                const row = rows.find(item => item.challengeId === params.challengeId);
                return row
                  ? {
                      attemptsUsed: toNumber(row.attemptsUsed),
                      attemptsLeft: toNumber(row.attemptsLeft),
                      countedScore: toNumber(row.countedScore),
                    }
                  : null;
              }),
            ),
        ),
    });
  }

  private allOwnAttempts(): Observable<MyAttempt[]> {
    const page = (index: number): Observable<MyAttemptsWirePage> =>
      this.http.get<MyAttemptsWirePage>(
        `/engine-challenge/attempts/me?page=${index}&size=${PAGE_SIZE}&type=PRACTICAL`,
        { context: quiet() },
      );
    return page(0).pipe(
      expand(current =>
        current.page + 1 < current.totalPages && current.page + 1 < MAX_PAGES
          ? page(current.page + 1)
          : EMPTY,
      ),
      reduce((all: MyAttempt[], current) => [...all, ...current.content], []),
    );
  }

  private courseProgress(
    courseId: string,
    studentId?: string,
  ): Observable<CourseProgressWirePage['content']> {
    const student = studentId ? `studentId=${encode(studentId)}&` : '';
    const page = (index: number): Observable<CourseProgressWirePage> =>
      this.http.get<CourseProgressWirePage>(
        `/engine-challenge/courses/${encode(courseId)}/progress?${student}page=${index}&size=${PAGE_SIZE}`,
        { context: quiet() },
      );
    return page(0).pipe(
      expand(current =>
        current.page + 1 < current.totalPages && current.page + 1 < MAX_PAGES
          ? page(current.page + 1)
          : EMPTY,
      ),
      reduce((all: CourseProgressWirePage['content'], current) => [...all, ...current.content], []),
    );
  }
}
