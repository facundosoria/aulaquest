import { inject, Injectable } from '@angular/core';

import { catchError, concatMap, from, last, map, Observable, of, takeWhile, timer } from 'rxjs';

import { HttpGenericService, skipErrorToast } from '../../../core/http';
import { skipCaseConversion } from '../../../core/interceptors/case-converter.interceptor';
import { httpStatusOf } from '../../../core/models/problem-details.model';

import {
  AttemptEconomicBreakdownState,
  hasPendingEconomicBlocks,
  parseAttemptEconomicBreakdown,
} from './attempt-economic-breakdown.models';

/**
 * Waits before each read of the economic breakdown. The first one is zero, so a settled attempt
 * answers at once; the rest cover a slow Accounting closure without making the student reload.
 */
export const ECONOMIC_BREAKDOWN_RETRY_MS: readonly number[] = [0, 500, 1000, 1500, 2000, 3000];

export interface ResolveAttemptEconomicBreakdownOptions {
  readonly expectedRevision?: number | null;
  /**
   * Waits before each read, in order. The first entry is normally `0`, so a settled attempt
   * answers at once; with an empty list the endpoint is asked only once.
   */
  readonly retryDelaysMs?: readonly number[];
}

/** Single read without polling, for reopened old attempts or list views. */
export const LIST_ECONOMIC_BREAKDOWN_OPTIONS: ResolveAttemptEconomicBreakdownOptions = {
  retryDelaysMs: [],
};

function mapTransportFailure(error: unknown): AttemptEconomicBreakdownState {
  const status = httpStatusOf(error);
  if (status === 404) {
    return { kind: 'unavailable', reason: 'not-found', retryable: true };
  }
  if (status === 401 || status === 403) {
    return { kind: 'unavailable', reason: 'forbidden', retryable: false };
  }
  if (status === 501) {
    return { kind: 'unavailable', reason: 'unimplemented', retryable: true };
  }
  return { kind: 'error', statusCode: status, retryable: true };
}

function shouldKeepPolling(state: AttemptEconomicBreakdownState): boolean {
  if (state.kind === 'stale-revision') return true;
  return state.kind === 'parsed' && hasPendingEconomicBlocks(state.breakdown);
}

@Injectable({ providedIn: 'root' })
export class AttemptEconomicBreakdownService {
  private readonly http = inject(HttpGenericService, { optional: true });

  hasTransport(): boolean {
    return this.http !== null;
  }

  readOnce(
    attemptId: string,
    options: ResolveAttemptEconomicBreakdownOptions = {},
  ): Observable<AttemptEconomicBreakdownState> {
    const trimmedId = attemptId.trim();
    if (!trimmedId) {
      return of({ kind: 'rejected', reason: 'invalid-payload', retryable: false });
    }
    if (!this.http) {
      return of({ kind: 'unavailable', reason: 'unimplemented', retryable: true });
    }

    const endpoint = `/engine-challenge/attempts/${encodeURIComponent(trimmedId)}/economic-breakdown`;
    return this.http
      .get<unknown>(endpoint, {
        context: skipErrorToast(skipCaseConversion()), // error-toast-exempt: caller renders economic breakdown status or recoverable retry state
      })
      .pipe(
        map(dto =>
          parseAttemptEconomicBreakdown(dto, {
            expectedAttemptId: trimmedId,
            expectedRevision: options.expectedRevision ?? null,
          }),
        ),
        catchError((error: unknown) => of(mapTransportFailure(error))),
      );
  }

  resolve(
    attemptId: string,
    options: ResolveAttemptEconomicBreakdownOptions = {},
  ): Observable<AttemptEconomicBreakdownState> {
    const delays = options.retryDelaysMs ?? ECONOMIC_BREAKDOWN_RETRY_MS;
    if (delays.length === 0) {
      return this.readOnce(attemptId, options);
    }

    return from(delays).pipe(
      concatMap(delayMs =>
        (delayMs > 0 ? timer(delayMs) : of(0)).pipe(
          concatMap(() => this.readOnce(attemptId, options)),
        ),
      ),
      takeWhile(state => shouldKeepPolling(state), true),
      last(),
      map(finalState => {
        if (finalState.kind === 'parsed' && hasPendingEconomicBlocks(finalState.breakdown)) {
          return {
            kind: 'timeout',
            lastBreakdown: finalState.breakdown,
            retryable: true,
          } satisfies AttemptEconomicBreakdownState;
        }
        return finalState;
      }),
    );
  }
}
