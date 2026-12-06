import { Injectable, inject } from '@angular/core';
import {
  Observable,
  catchError,
  concatMap,
  defer,
  from,
  last,
  map,
  of,
  switchMap,
  tap,
  throwError,
  timer,
  toArray,
} from 'rxjs';

import { I18nPort } from '../../../../core/i18n';
import { skipErrorToast } from '../../../../core/http';

import {
  AiQuizDraft,
  AiQuizError,
  AiQuizProgress,
  AiQuizResult,
  uniqueByVersion,
} from './ai-quiz.rules';
import { canApproveQuestion } from './draft-review.rules';
import {
  DraftView,
  GenerationRequest,
  GenerationRequestPayload,
} from './question-generator.models';
import { nextPollDelay } from './question-generator.rules';
import { QuestionGeneratorService } from './question-generator.service';
import {
  ImportResult,
  QuestionImportService,
  importFailureReason,
  importableQuestions,
  toImportedItem,
} from './question-import';
import { TheoryItem } from './theory-bank.models';

/**
 * Builds the questions of a whole quiz from one request, in two moves with the professor between
 * them: {@link generate} asks and follows the request up to its draft, and {@link addApproved}
 * imports into the bank only what the professor approved. Nothing generated is approved without a
 * person, so a wrong question never reaches the bank or the students unseen.
 *
 * It calls the same endpoints as the generator and the draft review pages. It does not create the
 * quiz: the composer adds the bank questions and the professor saves it.
 */
@Injectable({ providedIn: 'root' })
export class AiQuizService {
  private readonly generator = inject(QuestionGeneratorService);
  private readonly importer = inject(QuestionImportService);
  private readonly i18n = inject(I18nPort);

  /**
   * Asks the generator and follows the request until its draft is ready, reviewing nothing.
   * Unsubscribing stops the checks; the request already made keeps going in llm-service, and asking
   * again with the same key picks it up.
   * @param cohortId the course the questions are for, where they land in the bank
   * @param payload what to generate
   * @param idempotencyKey one key per submission: the same key again returns the same request
   * @param report called at each step with where the flow is
   * @returns the draft to review, or an error naming the step that failed
   */
  generate(
    cohortId: string,
    payload: GenerationRequestPayload,
    idempotencyKey: string,
    report: (progress: AiQuizProgress) => void,
  ): Observable<AiQuizDraft> {
    report({ stage: 'requesting', done: 0, total: 0 });
    return this.generator.createRequest(cohortId, payload, idempotencyKey).pipe(
      switchMap(created => this.follow(cohortId, created, report)),
      switchMap(request => this.generator.fetchDraft(cohortId, request.id)),
      switchMap(draft => {
        const requestId = draft.generationRequestId;
        // Nothing that could be approved: a review would only show failures.
        return draft.questions.some(canApproveQuestion)
          ? of<AiQuizDraft>({ requestId, draft })
          : throwError(() => new AiQuizError('nothing', requestId));
      }),
    );
  }

  /**
   * Imports into the bank the questions the professor approved and leaves the rest out: the pending
   * ones are discarded first, because llm-service does not approve a set with pending questions.
   * @param cohortId the course of the request
   * @param requestId the request whose draft the professor reviewed
   * @param report called at each step with where the flow is
   * @returns the bank questions, or an error naming the step that failed
   */
  addApproved(
    cohortId: string,
    requestId: string,
    report: (progress: AiQuizProgress) => void,
  ): Observable<AiQuizResult> {
    return this.generator.fetchDraft(cohortId, requestId).pipe(
      switchMap(draft => this.closeReview(cohortId, requestId, draft, report)),
      switchMap(approved => {
        const skipped = approved.questions.filter(
          question => question.reviewStatus !== 'APPROVED',
        ).length;
        return this.importApproved(cohortId, requestId, approved, skipped, report);
      }),
    );
  }

  /** Checks the request until it is ready; a failed one ends the flow with its failure code. */
  private follow(
    cohortId: string,
    created: GenerationRequest,
    report: (progress: AiQuizProgress) => void,
  ): Observable<GenerationRequest> {
    const startedAt = Date.now();
    const settle = (request: GenerationRequest): Observable<GenerationRequest> => {
      if (request.status === 'READY') {
        return of(request);
      }
      if (request.status === 'FAILED') {
        return throwError(() => new AiQuizError('generation', request.id, request.failureCode));
      }
      report({ stage: 'generating', done: 0, total: 0 });
      return timer(nextPollDelay(Date.now() - startedAt)).pipe(
        switchMap(() => this.generator.fetchRequest(cohortId, request.id)),
        switchMap(settle),
      );
    };
    return defer(() => settle(created));
  }

  /**
   * Ends the professor's review: discards the questions left pending (E6) and approves the set (E8).
   * A draft already approved, by an earlier attempt, is imported as it is.
   */
  private closeReview(
    cohortId: string,
    requestId: string,
    draft: DraftView,
    report: (progress: AiQuizProgress) => void,
  ): Observable<DraftView> {
    if (draft.status !== 'IN_REVIEW') {
      return of(draft);
    }
    if (!draft.questions.some(question => question.reviewStatus === 'APPROVED')) {
      return throwError(() => new AiQuizError('nothing', requestId));
    }
    const pending = draft.questions.filter(question => question.reviewStatus === 'PENDING');
    let done = 0;
    report({ stage: 'reviewing', done, total: pending.length });
    const failedAs =
      (kind: 'review' | 'approval') =>
      (error: unknown): Observable<never> =>
        throwError(() => new AiQuizError(kind, requestId, undefined, error));
    const discarded$: Observable<unknown> = pending.length
      ? from(pending).pipe(
          concatMap(question =>
            this.generator.reviewQuestion(cohortId, requestId, question.id, 'DISCARDED', {
              context: skipErrorToast(),
            }),
          ),
          tap(() => report({ stage: 'reviewing', done: ++done, total: pending.length })),
          last(),
        )
      : of(undefined);
    return discarded$.pipe(
      catchError(failedAs('review')),
      switchMap(() =>
        this.generator
          .approveDraft(cohortId, requestId, {}, { context: skipErrorToast() })
          .pipe(catchError(failedAs('approval'))),
      ),
    );
  }

  /** Imports the approved questions (HU84: repeating it never duplicates) and collects the bank items. */
  private importApproved(
    cohortId: string,
    requestId: string,
    draft: DraftView,
    skipped: number,
    report: (progress: AiQuizProgress) => void,
  ): Observable<AiQuizResult> {
    const questions = importableQuestions(draft);
    const t = (key: string, params?: Record<string, string | number>): string =>
      this.i18n.t(key, params);
    let done = 0;
    report({ stage: 'importing', done, total: questions.length });
    return from(questions).pipe(
      concatMap(question => {
        const request = toImportedItem(question, requestId, { courseCohortId: cohortId });
        const outcome: Observable<{ result: ImportResult; item?: TheoryItem }> = request
          ? this.importer.importItem(request, cohortId, { context: skipErrorToast() }).pipe(
              map(({ item, created, outsideCourse }) => ({
                item,
                result: {
                  position: question.position,
                  outcome: created ? ('created' as const) : ('existing' as const),
                  outsideCourse,
                },
              })),
              catchError((error: unknown) =>
                of({
                  result: {
                    position: question.position,
                    outcome: 'failed' as const,
                    reason: importFailureReason(error, t),
                  },
                }),
              ),
            )
          : of({
              result: {
                position: question.position,
                outcome: 'unsupported' as const,
                reason: t('theoretical.draftReview.importErrors.unsupported'),
              },
            });
        return outcome.pipe(
          tap(() => report({ stage: 'importing', done: ++done, total: questions.length })),
        );
      }),
      toArray(),
      switchMap(lines => {
        const items = uniqueByVersion(lines.flatMap(line => (line.item ? [line.item] : [])));
        if (items.length === 0) {
          return throwError(() => new AiQuizError('importAll', requestId));
        }
        return of<AiQuizResult>({
          requestId,
          items,
          imports: lines.map(line => line.result),
          skipped,
        });
      }),
    );
  }
}
