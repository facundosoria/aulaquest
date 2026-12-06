import { HttpHeaders, HttpParams } from '@angular/common/http';
import { inject, Injectable } from '@angular/core';
import { Observable } from 'rxjs';

import { HttpGenericService, RequestOptions, skipErrorToast } from '../../../../core/http';
import { skipCaseConversion } from '../../../../core/interceptors/case-converter.interceptor';
import { coursePath } from '../course-calibration-api';
import {
  CopilotStage,
  CreateSessionBody,
  GenerateCasesBody,
  HandoffView,
  PatchDraftBody,
  RevisionBody,
  SendTurnBody,
  SessionView,
  StageBody,
  TurnAnswer,
  TurnView,
} from './copilot.models';

/**
 * A fresh Idempotency-Key for one message or one edit. Reuse the same key when retrying the SAME
 * send (the server replays the first answer); make a new one for a new message.
 */
export const newIdempotencyKey = (): string => crypto.randomUUID();

/**
 * Every copilot request: the wire casing is kept (the body is snake_case) and the global error
 * toast is skipped, because the copilot screen shows its own failures (rule #14).
 */
const quietWire = (): RequestOptions => ({ context: skipErrorToast(skipCaseConversion()) });

/** Same as `quietWire`, with the Idempotency-Key the write needs. */
const keyed = (key: string): RequestOptions => ({
  ...quietWire(),
  headers: new HttpHeaders({ 'Idempotency-Key': key }),
});

/**
 * Client of the calibration copilot (`/courses/{courseId}/calibration-copilot`, contract v1). One
 * method per operation of the contract. Every call goes without the global error toast: the
 * store turns the failure into the notice of the screen.
 */
@Injectable({ providedIn: 'root' })
export class CopilotApi {
  private readonly http = inject(HttpGenericService);

  /** @returns the base path of the copilot in a course */
  private base(courseId: string): string {
    return `${coursePath(courseId)}/calibration-copilot`;
  }

  /** @returns the path of one session */
  private sessionPath(courseId: string, sessionId: string): string {
    return `${this.base(courseId)}/sessions/${encodeURIComponent(sessionId)}`;
  }

  /**
   * Starts a session: 201 with the new one, or 200 with the active one for that course and
   * challenge (no second session).
   *
   * @param challengeId the challenge the copilot works on, or null for the whole course
   */
  createSession(courseId: string, challengeId: string | null): Observable<SessionView> {
    const body: CreateSessionBody = { challenge_id: challengeId };
    return this.http.post<SessionView, CreateSessionBody>(
      `${this.base(courseId)}/sessions`,
      body,
      quietWire(),
    );
  }

  /**
   * The active session of the course (and challenge, when there is one). Answers 404 when there
   * is none: the store then creates one.
   *
   * @param challengeId the challenge, or null to ask for the course session (no param sent)
   */
  activeSession(courseId: string, challengeId: string | null): Observable<SessionView> {
    const params = challengeId === null ? undefined : { challenge_id: challengeId };
    return this.http.get<SessionView>(`${this.base(courseId)}/sessions/active`, {
      ...quietWire(),
      params: params ? new HttpParams({ fromObject: params }) : undefined,
    });
  }

  /** The session as the server has it now (used after a revision conflict). */
  session(courseId: string, sessionId: string): Observable<SessionView> {
    return this.http.get<SessionView>(this.sessionPath(courseId, sessionId), quietWire());
  }

  /**
   * Sends a message. 202 with the copilot's turn in progress (PENDING). Sending the SAME key again
   * returns the same turn, so a retry never starts a second answer.
   *
   * @param key the Idempotency-Key of this message (see `newIdempotencyKey`)
   */
  sendTurn(
    courseId: string,
    sessionId: string,
    body: SendTurnBody,
    key: string,
  ): Observable<TurnView> {
    return this.http.post<TurnView, SendTurnBody>(
      `${this.sessionPath(courseId, sessionId)}/turns`,
      body,
      keyed(key),
    );
  }

  /**
   * One read of a turn. `session` comes only when the turn has finished (SUCCEEDED or FAILED).
   */
  turn(courseId: string, sessionId: string, turnId: string): Observable<TurnAnswer> {
    return this.http.get<TurnAnswer>(
      `${this.sessionPath(courseId, sessionId)}/turns/${encodeURIComponent(turnId)}`,
      quietWire(),
    );
  }

  /**
   * A manual edit of the draft: no model, so it does not use the turn limit. The only way to
   * change a case note (`set_case_note`).
   *
   * @param key the Idempotency-Key of this edit (see `newIdempotencyKey`)
   */
  patchDraft(
    courseId: string,
    sessionId: string,
    body: PatchDraftBody,
    key: string,
  ): Observable<SessionView> {
    return this.http.patch<SessionView, PatchDraftBody>(
      `${this.sessionPath(courseId, sessionId)}/draft`,
      body,
      keyed(key),
    );
  }

  /** Goes to a stage: back to any reached one, or to the next one when this one is complete. */
  goToStage(
    courseId: string,
    sessionId: string,
    stage: CopilotStage,
    revision: number,
  ): Observable<SessionView> {
    const body: StageBody = { stage, revision };
    return this.http.post<SessionView, StageBody>(
      `${this.sessionPath(courseId, sessionId)}/stage`,
      body,
      quietWire(),
    );
  }

  /**
   * Asks the generator for one conversation per target vector (202, one turn with progress).
   *
   * @param key the Idempotency-Key of this request (see `newIdempotencyKey`)
   */
  generateCases(
    courseId: string,
    sessionId: string,
    body: GenerateCasesBody,
    key: string,
  ): Observable<TurnView> {
    return this.http.post<TurnView, GenerateCasesBody>(
      `${this.sessionPath(courseId, sessionId)}/cases:generate`,
      body,
      keyed(key),
    );
  }

  /**
   * Rehearses one conversation (`index`) or all of them (no index), 202 with the turn in progress.
   * The scores land in `case_status[i].rehearsal_scores`, never in the bundle.
   *
   * @param key the Idempotency-Key of this request (see `newIdempotencyKey`)
   */
  rehearse(
    courseId: string,
    sessionId: string,
    revision: number,
    index?: number,
    key: string = newIdempotencyKey(),
  ): Observable<TurnView> {
    const session = this.sessionPath(courseId, sessionId);
    const path =
      index === undefined ? `${session}/cases:rehearse` : `${session}/cases/${index}:rehearse`;
    const body: RevisionBody = { revision };
    return this.http.post<TurnView, RevisionBody>(path, body, keyed(key));
  }

  /**
   * Hands the calibration over to the review by cards. Contract v1, operation 10: 200 with the id
   * of the calibration draft to review, for a course and for a challenge alike; 422 RUBRIC_BUNDLE_INVALID
   * when B3 rejects the bundle (a challenge that inherits the rubric of a course with no active
   * calibration answers it with `CHALLENGE_RUBRIC_NOT_INHERITABLE` in `errors[]`).
   */
  handoff(
    courseId: string,
    sessionId: string,
    revision: number,
    key: string = newIdempotencyKey(),
  ): Observable<HandoffView> {
    const body: RevisionBody = { revision };
    return this.http.post<HandoffView, RevisionBody>(
      `${this.sessionPath(courseId, sessionId)}/handoff`,
      body,
      keyed(key),
    );
  }

  /** Abandons the session and deletes it (204). */
  abandon(courseId: string, sessionId: string): Observable<void> {
    return this.http.delete<void>(this.sessionPath(courseId, sessionId), quietWire());
  }
}
