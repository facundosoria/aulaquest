import { HttpContext } from '@angular/common/http';
import { Injectable, inject } from '@angular/core';

import { Observable } from 'rxjs';

import { HttpGenericService } from '../../../../core/http';
import { SKIP_ERROR_TOAST } from '../../../../core/interceptors/auth.interceptor';

import { challengeEndpoint } from './practical-challenges.service';
import {
  SokobanAttemptState,
  SokobanDirection,
  SokobanGateAttemptRequest,
  SokobanGateAttemptResult,
} from './sokoban.models';

/**
 * Base endpoint of the Sokoban minigame of a challenge.
 * @param challengeId challenge identifier
 * @returns the Sokoban endpoint
 */
export const sokobanEndpoint = (challengeId: string): string =>
  `${challengeEndpoint(challengeId)}/sokoban`;

/**
 * Endpoint of the level as the student sees it (no patterns).
 * @param challengeId challenge identifier
 * @returns the public level endpoint
 */
export const sokobanPublicLevelEndpoint = (challengeId: string): string =>
  `${sokobanEndpoint(challengeId)}/level/public`;

/**
 * Endpoint of the attempt of the signed-in student.
 * @param challengeId challenge identifier
 * @returns the attempt endpoint
 */
export const sokobanAttemptEndpoint = (challengeId: string): string =>
  `${sokobanEndpoint(challengeId)}/attempt`;

/**
 * Endpoint that attempts a gate with a snippet.
 * @param challengeId challenge identifier
 * @param gateId gate identifier
 * @returns the gate attempt endpoint
 */
export const sokobanGateAttemptEndpoint = (challengeId: string, gateId: string): string =>
  `${sokobanAttemptEndpoint(challengeId)}/gates/${gateId}/attempt`;

/**
 * Mutations of the Sokoban game. They are event-driven (a key press, a button),
 * so they are Observables; the level read is a declarative resource owned by
 * `SokobanGameStore`. Failures are handled inline by the screen, so the generic
 * error toast is skipped.
 */
@Injectable({ providedIn: 'root' })
export class SokobanApiService {
  private readonly http = inject(HttpGenericService);

  private get options(): { context: HttpContext } {
    return { context: new HttpContext().set(SKIP_ERROR_TOAST, true) };
  }

  /**
   * Starts the attempt, or returns the existing one untouched (idempotent).
   * @param challengeId challenge identifier
   * @returns the current state
   */
  start(challengeId: string): Observable<SokobanAttemptState> {
    return this.http.post<SokobanAttemptState>(
      `${sokobanAttemptEndpoint(challengeId)}/start`,
      {},
      this.options,
    );
  }

  /**
   * Applies one step. A wall or a locked gate are legitimate answers, not errors.
   * @param challengeId challenge identifier
   * @param direction the requested direction
   * @returns the state the server resolved
   */
  move(challengeId: string, direction: SokobanDirection): Observable<SokobanAttemptState> {
    return this.http.post<SokobanAttemptState, { direction: SokobanDirection }>(
      `${sokobanAttemptEndpoint(challengeId)}/move`,
      { direction },
      this.options,
    );
  }

  /**
   * Tries to open a gate. The server revalidates that the direction lands on it.
   * @param challengeId challenge identifier
   * @param gateId gate identifier
   * @param request the snippet and the direction towards the gate
   * @returns whether it passed, what is missing if not, and the new state if so
   */
  attemptGate(
    challengeId: string,
    gateId: string,
    request: SokobanGateAttemptRequest,
  ): Observable<SokobanGateAttemptResult> {
    return this.http.post<SokobanGateAttemptResult, SokobanGateAttemptRequest>(
      sokobanGateAttemptEndpoint(challengeId, gateId),
      request,
      this.options,
    );
  }

  /**
   * Returns the student to the initial layout of the level.
   * @param challengeId challenge identifier
   * @returns the reset state
   */
  reset(challengeId: string): Observable<SokobanAttemptState> {
    return this.http.post<SokobanAttemptState>(
      `${sokobanAttemptEndpoint(challengeId)}/reset`,
      {},
      this.options,
    );
  }
}
