import { HttpContext, type HttpResourceRef } from '@angular/common/http';
import { Injectable, type Signal, inject } from '@angular/core';

import type { Observable } from 'rxjs';

import { HttpGenericService, skipErrorToast } from '../../../../core/http';
import { SKIP_CASE_CONVERSION } from '../../../../core/interceptors/case-converter.interceptor';
import type {
  ExternalInvitation,
  ExternalInvitationAccepted,
  ExternalInvitationChannel,
  ManagedCourse,
} from '../models/external-invitations.model';

const INVITATIONS_PATH = '/notifications/external-invitations';
/**
 * Bodies keep the snake_case of the wire. The invitation list, the manager and the bell show (or
 * absorb) their own failures, so the global toast is skipped. A new context per call, because the
 * interceptor writes to it.
 */
function invitationsRequestOptions(): { context: HttpContext } {
  return { context: skipErrorToast(new HttpContext().set(SKIP_CASE_CONVERSION, true)) };
}

/**
 * Invitation centre: pending course-group invites for a student, and the courses whose
 * groups a professor manages. Bodies stay snake_case to match the Jackson wire.
 */
@Injectable({ providedIn: 'root' })
export class ExternalInvitationsService {
  private readonly http = inject(HttpGenericService);

  /** Pending invitations of the caller; nothing is asked while `enabled` is false. */
  pending(enabled: Signal<boolean>): HttpResourceRef<readonly ExternalInvitation[] | undefined> {
    return this.http.resource<readonly ExternalInvitation[]>(() =>
      enabled()
        ? { url: INVITATIONS_PATH, context: invitationsRequestOptions().context }
        : undefined,
    );
  }

  /** Courses the caller teaches, with their groups; nothing is asked while `enabled` is false. */
  managedCourses(enabled: Signal<boolean>): HttpResourceRef<readonly ManagedCourse[] | undefined> {
    return this.http.resource<readonly ManagedCourse[]>(() =>
      enabled()
        ? { url: `${INVITATIONS_PATH}/courses`, context: invitationsRequestOptions().context }
        : undefined,
    );
  }

  /** Accepts the invite of a course group; answers with the link to open. */
  accept(
    courseId: string,
    channel: ExternalInvitationChannel,
  ): Observable<ExternalInvitationAccepted> {
    return this.http.post<ExternalInvitationAccepted, Record<string, never>>(
      `${INVITATIONS_PATH}/${encodeURIComponent(courseId)}/${channel.toLowerCase()}/accept`,
      {},
      invitationsRequestOptions(),
    );
  }

  /** Declines the invite of a course group. */
  decline(courseId: string, channel: ExternalInvitationChannel): Observable<void> {
    return this.http.post<void, Record<string, never>>(
      `${INVITATIONS_PATH}/${encodeURIComponent(courseId)}/${channel.toLowerCase()}/decline`,
      {},
      invitationsRequestOptions(),
    );
  }
}
