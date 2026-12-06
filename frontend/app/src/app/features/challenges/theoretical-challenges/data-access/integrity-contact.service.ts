import { HttpContext } from '@angular/common/http';
import { Injectable, inject } from '@angular/core';
import { Observable } from 'rxjs';

import { HttpGenericService } from '../../../../core/http';
import {
  SKIP_ERROR_TOAST,
  SKIP_SERVICE_UNAVAILABLE_RETRY,
} from '../../../../core/interceptors/auth.interceptor';
import {
  IntegrityContactHistoryItem,
  IntegrityContactRequest,
  IntegrityContactResponse,
} from './integrity-contact.models';

/** Base path of the professor's integrity queue (HU115, HU116, HU117). */
export const INTEGRITY_PATH = '/theoretical-challenge/corrections/integrity';

/**
 * Builds the endpoint that reads the contact history of an alert (HU117).
 * @param evaluationId the evaluation the alert belongs to
 * @param flagId the alert
 * @returns the `GET /corrections/integrity/{evaluation_id}/flags/{flag_id}/contacts` endpoint
 */
export const integrityContactsEndpoint = (evaluationId: string, flagId: string): string =>
  `${INTEGRITY_PATH}/${evaluationId}/flags/${flagId}/contacts`;

/**
 * Builds the endpoint that records a contact with the student behind an integrity alert (HU117).
 * @param evaluationId the evaluation the alert belongs to
 * @param flagId the alert the professor is acting on
 * @returns the `POST /corrections/integrity/{evaluation_id}/flags/{flag_id}/contact` endpoint
 */
export const integrityContactEndpoint = (evaluationId: string, flagId: string): string =>
  `${INTEGRITY_PATH}/${evaluationId}/flags/${flagId}/contact`;

/**
 * Sends the professor's message to the student behind an integrity alert (HU117). The student is never
 * sent from here: the back takes it from the delivery of the alert. Errors are not toasted, because the
 * form shows them next to the message the professor is writing.
 */
@Injectable({ providedIn: 'root' })
export class IntegrityContactService {
  private readonly httpService = inject(HttpGenericService);

  /**
   * Reads the contacts already recorded for an alert, oldest first (HU117). The form shows them, so a failure is
   * not toasted here.
   * @param evaluationId the evaluation of the alert
   * @param flagId the alert
   * @returns the contacts, oldest first
   */
  contacts(evaluationId: string, flagId: string): Observable<IntegrityContactHistoryItem[]> {
    return this.httpService.get<IntegrityContactHistoryItem[]>(
      integrityContactsEndpoint(evaluationId, flagId),
      {
        context: new HttpContext().set(SKIP_ERROR_TOAST, true),
      },
    );
  }

  /**
   * Records the contact and, when the notices are on, asks for the student's notification.
   * @param evaluationId the evaluation of the alert
   * @param flagId the alert
   * @param message the text for the student, from 1 to 500 characters
   * @returns the contact, the alert's new state and whether the notification left
   */
  contact(
    evaluationId: string,
    flagId: string,
    message: string,
  ): Observable<IntegrityContactResponse> {
    const body: IntegrityContactRequest = { message };
    return this.httpService.post<IntegrityContactResponse, IntegrityContactRequest>(
      integrityContactEndpoint(evaluationId, flagId),
      body,
      {
        context: new HttpContext()
          .set(SKIP_ERROR_TOAST, true)
          .set(SKIP_SERVICE_UNAVAILABLE_RETRY, true),
      },
    );
  }
}
