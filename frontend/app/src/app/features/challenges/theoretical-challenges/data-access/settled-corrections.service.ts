import { HttpResourceRef } from '@angular/common/http';
import { Injectable, inject } from '@angular/core';

import { Observable, catchError, concatMap, from, map, of, tap, throwError, toArray } from 'rxjs';

import { HttpGenericService } from '../../../../core/http';
import { CohortContextFacade } from '../../../courses/data-access/cohort-context.facade';
import { inlineErrors } from '../../data-access/challenge-error-message';
import { CorrectionHistoryEntry, SettledCorrection } from './manual-correction.models';
import { correctionHistoryEndpoint, settleCorrectionEndpoint } from './manual-correction.service';
import {
  BULK_BATCH_SIZE,
  aggregateBulkResults,
  chunkCorrectionIds,
} from './settled-corrections-bulk';
import {
  BulkRectifyRequest,
  BulkRectifyResponse,
  SettledCorrectionAnswer,
  SettledVersion,
} from './settled-corrections.models';

export const BULK_CORRECTIONS_ENDPOINT = '/theoretical-challenge/corrections/bulk';

export interface BulkRectifyPartialFailure {
  readonly cause: unknown;
  readonly partialResponse: BulkRectifyResponse;
  readonly completedIds: readonly string[];
  readonly remainingIds: readonly string[];
}

@Injectable({ providedIn: 'root' })
export class SettledCorrectionsService {
  private readonly http = inject(HttpGenericService);
  private readonly cohortContext = inject(CohortContextFacade);

  settle(correctionId: string, points: number, reason: string): Observable<SettledCorrection> {
    return this.http.post<SettledCorrection>(
      settleCorrectionEndpoint(correctionId),
      { points, reason: reason.trim() },
      { context: inlineErrors() },
    );
  }

  postBulk(request: BulkRectifyRequest): Observable<BulkRectifyResponse> {
    return this.http.post<BulkRectifyResponse>(BULK_CORRECTIONS_ENDPOINT, request, {
      context: inlineErrors(),
    });
  }

  bulkRectify(
    payload: Omit<BulkRectifyRequest, 'correctionIds'> & { correctionIds: readonly string[] },
    onProgress?: (completed: number, total: number) => void,
    chunkSize = BULK_BATCH_SIZE,
  ): Observable<BulkRectifyResponse> {
    const chunks = chunkCorrectionIds(payload.correctionIds, chunkSize);
    if (chunks.length === 0) {
      return of({ total: 0, updated: 0, unchanged: 0, failed: 0, results: [] });
    }

    let completedCount = 0;
    const totalCount = payload.correctionIds.length;
    let accumulated: BulkRectifyResponse = {
      total: 0,
      updated: 0,
      unchanged: 0,
      failed: 0,
      results: [],
    };
    const completedIds: string[] = [];

    return from(chunks).pipe(
      concatMap(chunk => {
        const batchRequest: BulkRectifyRequest = {
          contentId: payload.contentId,
          questionId: payload.questionId,
          correctionIds: chunk,
          mode: payload.mode,
          points: payload.points,
          reason: payload.reason.trim(),
        };
        return this.postBulk(batchRequest).pipe(
          tap(response => {
            accumulated = aggregateBulkResults([accumulated, response]);
            completedCount += chunk.length;
            completedIds.push(...chunk);
            onProgress?.(completedCount, totalCount);
          }),
          catchError(error => {
            const remainingIds = payload.correctionIds.slice(completedCount);
            return throwError((): BulkRectifyPartialFailure => ({
              cause: error,
              partialResponse: accumulated,
              completedIds: [...completedIds],
              remainingIds,
            }));
          }),
        );
      }),
      toArray(),
      map(() => accumulated),
    );
  }

  history(
    correctionId: () => string | undefined,
  ): HttpResourceRef<CorrectionHistoryEntry[] | undefined> {
    return this.http.resource<CorrectionHistoryEntry[]>(() => {
      const id = correctionId();
      return id ? { url: correctionHistoryEndpoint(id), context: inlineErrors() } : undefined;
    });
  }

  /**
   * The versions of the quiz of a challenge that have attempts in the course, read from the quiz service.
   * @param challengeId the challenge
   * @param cohortId the course; without it there is nothing to read
   * @returns the versions, newest first
   */
  versions(
    challengeId: () => string | undefined,
    cohortId: () => string | undefined,
  ): HttpResourceRef<SettledVersion[] | undefined> {
    return this.http.resource<SettledVersion[]>(() => {
      const challenge = challengeId();
      const course = cohortId();
      return challenge && course
        ? {
            url: '/theoretical-challenge/corrections/settled/versions',
            params: { challenge_id: challenge, cohortId: course },
            context: inlineErrors(),
          }
        : undefined;
    });
  }

  resource(
    contentId: () => string | undefined,
    cohortId: () => string | undefined = () => this.cohortContext.cohort()?.id,
  ): HttpResourceRef<SettledCorrectionAnswer[] | undefined> {
    return this.http.resource<SettledCorrectionAnswer[]>(() => {
      const id = contentId();
      const course = cohortId();
      return id
        ? {
            url: '/theoretical-challenge/corrections/settled',
            params: {
              content_id: id,
              ...(course ? { cohortId: course } : {}),
            },
            context: inlineErrors(),
          }
        : undefined;
    });
  }
}
