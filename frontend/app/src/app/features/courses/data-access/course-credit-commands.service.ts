import { HttpContext } from '@angular/common/http';
import { Injectable, inject, signal } from '@angular/core';

import { type Observable, tap, throwError, catchError, finalize, timeout } from 'rxjs';

import { errorBody } from '../../../core/http/user-error-message';
import { HttpGenericService } from '../../../core/http';
import { SKIP_ERROR_TOAST, httpStatusOf } from '../../../core/interceptors/auth.interceptor';

import type { CreditBulkTopUpResult, CreditTopUpResult } from './course-ai-credit.models';

/**
 * A professor's top-up: credits added to what each chosen student already has. Replacing a
 * student's total (`credit-allocation`) is deliberately not offered, so credits a student got
 * elsewhere are never overwritten by the course.
 */
export interface CourseCreditCommand {
  subjectId: string;
  cohortId: string;
  studentIds: readonly string[];
  credits: string;
  reason: string;
}

/**
 * Limits of the credit commands in the llm-service contract (`CreditTopUpInput` and
 * `CreditBulkTopUpInput`): credits as a positive multiple of 10 of up to 13 digits, a reason of up
 * to 500 characters and up to 500 students in one atomic bulk operation.
 */
export const CREDIT_COMMAND_LIMITS = { digits: 13, reason: 500, recipients: 500 } as const;

/** Wait for a command answer, as the ADMIN budget does; past it the outcome is unknown. */
export const CREDIT_COMMAND_TIMEOUT_MS = 30_000;

/** Positive multiple of 10, without separators nor leading zeros, of up to 13 digits. */
export function isValidCreditAllocation(value: string): boolean {
  return /^[1-9][0-9]{0,11}0(?![\s\S])/.test(value);
}

/**
 * Whether the comments fit the contract: required in a top-up (`CreditTopUpInput.reason`,
 * minLength 1) and never over 500 characters.
 */
export function isValidCreditReason(value: string): boolean {
  const reason = value.trim();
  return !!reason && reason.length <= CREDIT_COMMAND_LIMITS.reason;
}

/** Credit commands only. Their results never replace the authoritative credit GETs. */
@Injectable({ providedIn: 'root' })
export class CourseCreditCommandsService {
  private readonly http = inject(HttpGenericService);
  /** Retain uncertain operations across page navigation; identity is part of every key. */
  private readonly keys = new Map<string, string>();

  private readonly revision = signal(0);
  private readonly operations = new Map<string, Readonly<CourseCreditCommand>>();
  private readonly inFlight = new Set<string>();
  /** Retain immutable unresolved operations across page navigation. */
  pending(subjectId: string, cohortId: string): Readonly<CourseCreditCommand> | undefined {
    this.revision();
    return this.operations.get(JSON.stringify([subjectId, cohortId]));
  }
  execute(command: CourseCreditCommand): Observable<CreditTopUpResult | CreditBulkTopUpResult> {
    const ids = [...new Set(command.studentIds)].sort();
    if (
      !command.subjectId ||
      !command.cohortId ||
      !ids.length ||
      ids.length > CREDIT_COMMAND_LIMITS.recipients ||
      !isValidCreditAllocation(command.credits) ||
      !isValidCreditReason(command.reason)
    )
      return throwError(() => new Error('Credit command unavailable or invalid'));
    command = Object.freeze({
      ...command,
      reason: command.reason.trim(),
      studentIds: Object.freeze(ids),
    });
    const scope = JSON.stringify([command.subjectId, command.cohortId]);
    const fingerprint = JSON.stringify(command);
    const pending = this.operations.get(scope);
    if (this.inFlight.has(scope) || (pending && JSON.stringify(pending) !== fingerprint))
      return throwError(() => new Error('Unresolved credit operation'));
    this.operations.set(scope, command);
    this.revision.update(value => value + 1);
    this.inFlight.add(scope);
    const key = this.keys.get(fingerprint) ?? crypto.randomUUID();
    this.keys.set(fingerprint, key);
    const base = `/llm/courses/${encodeURIComponent(command.cohortId)}/ai-budget/students`;
    const body = { credits: command.credits, reason: command.reason };
    const options = {
      headers: { 'Idempotency-Key': key },
      context: new HttpContext().set(SKIP_ERROR_TOAST, true),
    };
    const request: Observable<CreditTopUpResult | CreditBulkTopUpResult> =
      ids.length === 1
        ? this.http.post<CreditTopUpResult>(
            base + '/' + encodeURIComponent(ids[0]) + '/top-ups/credits',
            body,
            options,
          )
        : this.http.post<CreditBulkTopUpResult>(
            base + '/bulk/top-ups/credits',
            { ...body, studentIds: ids },
            options,
          );
    const clear = (): void => {
      this.keys.delete(fingerprint);
      this.operations.delete(scope);
      this.revision.update(value => value + 1);
    };
    return request.pipe(
      // A timeout has no status: the operation stays pending with its key, like a network failure.
      timeout(CREDIT_COMMAND_TIMEOUT_MS),
      tap(() => clear()),
      catchError((error: unknown) => {
        // Network and server failures can follow a committed payment. Keep its exact payload/key.
        // In the app the auth interceptor rethrows a problem body as ApiError, whose status is in
        // `problem.status`: httpStatusOf reads it there and in a bare HttpErrorResponse alike.
        const status = httpStatusOf(error);
        if (
          status !== null &&
          status > 0 &&
          status < 500 &&
          (status !== 409 ||
            errorBody(error)?.['code'] === 'LLM_ALLOCATION_EXCEEDS_BUDGET' ||
            errorBody(error)?.['error'] === 'budget_exceeded')
        )
          clear();
        return throwError(() => error);
      }),
      finalize(() => this.inFlight.delete(scope)),
    );
  }
}
