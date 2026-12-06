import { inject, Injectable } from '@angular/core';
import { catchError, concat, defer, last, map, Observable, of, switchMap, throwError } from 'rxjs';

import {
  GoldenSetCaseInput,
  GoldenSetDetail,
  GoldenSetVersion,
  planCaseUpdates,
  ScoreCorrection,
} from './calibration.models';
import { CourseGoldenSetsService, IdempotencyKeys, mayRetry } from './course-calibration-api';

/**
 * A correction failed and its draft could not be removed afterwards: the Golden Set keeps that
 * draft, and the backend refuses another next version until a teacher removes it.
 */
export class CorrectionDraftLeftError extends Error {
  constructor(
    /** What made the correction fail in the first place. */
    readonly failure: unknown,
    /** The draft left behind. */
    readonly draft: GoldenSetVersion,
  ) {
    super(`The draft ${draft.id} of a failed correction could not be removed`);
    this.name = 'CorrectionDraftLeftError';
  }
}

/**
 * The answer to publishing the draft was lost and the version could not be read again either: it
 * may be published or still a draft, so it is not removed (removing a published version fails and
 * would wrongly report a draft left behind).
 */
export class PublishUnconfirmedError extends Error {
  constructor(
    /** The publish failure whose answer was lost. */
    readonly failure: unknown,
    /** The version that may or may not be published. */
    readonly draft: GoldenSetVersion,
  ) {
    super(`Could not confirm whether version ${draft.id} was published`);
    this.name = 'PublishUnconfirmedError';
  }
}

/** The reads and writes a correction needs, whoever owns the Golden Set (a course or the platform). */
export interface CorrectionOperations {
  /** @returns a version with its full cases */
  detail(versionId: string): Observable<GoldenSetDetail>;
  /** @returns the next draft of a published version (a retry after a lost answer reuses it) */
  nextVersion(baseVersionId: string): Observable<GoldenSetVersion>;
  /** Replaces a whole case of a draft. */
  updateCase(versionId: string, caseId: string, input: GoldenSetCaseInput): Observable<unknown>;
  publish(versionId: string): Observable<unknown>;
  /** Removes a draft. */
  remove(versionId: string): Observable<unknown>;
}

/**
 * Publishes the next version of a Golden Set with the reference scores that were corrected after a
 * run. A published version never changes: the next version is created as a draft, the corrected
 * cases are replaced with their reasons, and the draft is published. The version the run used, and
 * the runs themselves, stay as they were. When a step fails the draft is removed, so no half-done
 * version is left behind; when it cannot be removed either, the failure is a
 * `CorrectionDraftLeftError` that names the draft.
 *
 * @param operations how the owner of the Golden Set reads and writes it
 * @param baseVersionId the published version the run used
 * @param corrections the changes, on cases of that version
 * @returns the new published version (its state is the one it had as a draft)
 * @throws CorrectionDraftLeftError when a step fails and the draft cannot be removed
 * @throws PublishUnconfirmedError when it is unknown whether the draft got published
 */
export function publishCorrectedVersion(
  operations: CorrectionOperations,
  baseVersionId: string,
  corrections: readonly ScoreCorrection[],
): Observable<GoldenSetVersion> {
  if (corrections.length === 0) {
    return throwError(() => new Error('There are no corrections to publish'));
  }
  return operations.detail(baseVersionId).pipe(
    switchMap(base =>
      operations.nextVersion(baseVersionId).pipe(
        switchMap(next =>
          fillDraft(operations, next, base, corrections).pipe(
            catchError((failure: unknown) =>
              failure instanceof PublishUnconfirmedError
                ? throwError(() => failure)
                : operations.remove(next.id).pipe(
                    catchError(() => throwError(() => new CorrectionDraftLeftError(failure, next))),
                    switchMap(() => throwError(() => failure)),
                  ),
            ),
          ),
        ),
      ),
    ),
  );
}

/** Replaces the corrected cases of the draft one after the other, then publishes it. */
function fillDraft(
  operations: CorrectionOperations,
  next: GoldenSetVersion,
  base: GoldenSetDetail,
  corrections: readonly ScoreCorrection[],
): Observable<GoldenSetVersion> {
  return operations.detail(next.id).pipe(
    switchMap(draft => {
      const updates = planCaseUpdates(base, draft, corrections).map(update =>
        defer(() => operations.updateCase(next.id, update.case_id, update.input)),
      );
      return concat(...updates).pipe(last(null, null));
    }),
    switchMap(() => publishOnce(operations, next)),
    map(() => next),
  );
}

/**
 * Publishes the draft. When its answer is lost the backend may have published it anyway: the
 * version is read again, and a published one is a success that must not be rolled back. When it
 * cannot be read either, nobody knows: `PublishUnconfirmedError`, and no rollback.
 */
function publishOnce(operations: CorrectionOperations, draft: GoldenSetVersion): Observable<void> {
  return operations.publish(draft.id).pipe(
    map(() => undefined),
    catchError((failure: unknown) =>
      mayRetry(failure)
        ? operations.detail(draft.id).pipe(
            catchError(() => throwError(() => new PublishUnconfirmedError(failure, draft))),
            switchMap(version =>
              version.state === 'PUBLISHED' ? of(undefined) : throwError(() => failure),
            ),
          )
        : throwError(() => failure),
    ),
  );
}

/** The corrections of a course's Golden Set. */
@Injectable({ providedIn: 'root' })
export class GoldenSetCorrectionService {
  private readonly goldenSets = inject(CourseGoldenSetsService);
  /**
   * When the answer to `next-version` is lost, the retry sends the same key and the backend hands
   * back the draft it already created, instead of leaving it behind and refusing a second one.
   */
  private readonly nextKeys = new IdempotencyKeys();

  /**
   * @param courseId the course cohort
   * @param baseVersionId the published version the run used
   * @param corrections the teacher's changes, on cases of that version
   * @returns the new published version (its state is the one it had as a draft)
   * @throws CorrectionDraftLeftError when a step fails and the draft cannot be removed
   * @throws PublishUnconfirmedError when it is unknown whether the draft got published
   */
  publishCorrections(
    courseId: string,
    baseVersionId: string,
    corrections: readonly ScoreCorrection[],
  ): Observable<GoldenSetVersion> {
    return publishCorrectedVersion(
      {
        detail: versionId => this.goldenSets.detail(courseId, versionId),
        nextVersion: versionId =>
          this.nextKeys.send(`${courseId}:${versionId}`, key =>
            this.goldenSets.nextVersion(courseId, versionId, key),
          ),
        updateCase: (versionId, caseId, input) =>
          this.goldenSets.updateCase(courseId, versionId, caseId, input),
        publish: versionId => this.goldenSets.publish(courseId, versionId),
        remove: versionId => this.goldenSets.remove(courseId, versionId),
      },
      baseVersionId,
      corrections,
    );
  }
}
