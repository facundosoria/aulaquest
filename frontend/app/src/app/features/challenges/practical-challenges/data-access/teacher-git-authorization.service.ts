import { Injectable, inject } from '@angular/core';

import { Observable, map } from 'rxjs';

import { HttpGenericService, skipErrorToast } from '../../../../core/http';

import {
  TeacherGitAuthorization,
  TeacherGitAuthorizationRequest,
  TeacherGitAuthorizationSummary,
  normalizeTeacherGitAuthorization,
} from './teacher-git-authorization.models';
import { PRACTICAL_CHALLENGE_API_PATH } from './practical-challenges.service';

export const teacherGitAuthorizationsEndpoint = (challengeId: string): string =>
  `${PRACTICAL_CHALLENGE_API_PATH}/challenges/${encodeURIComponent(challengeId)}/git-local/authorizations`;

export const teacherGitAuthorizationEndpoint = (
  challengeId: string,
  authorizationId: string,
): string =>
  `${teacherGitAuthorizationsEndpoint(challengeId)}/${encodeURIComponent(authorizationId)}`;

@Injectable({ providedIn: 'root' })
export class TeacherGitAuthorizationService {
  private readonly http = inject(HttpGenericService);

  create(
    challengeId: string,
    request: TeacherGitAuthorizationRequest,
  ): Observable<TeacherGitAuthorization> {
    return (
      this.http
        // The local clone panel shows a failed authorization (cloneError).
        .post<TeacherGitAuthorization>(teacherGitAuthorizationsEndpoint(challengeId), request, {
          context: skipErrorToast(),
        })
        .pipe(map(normalizeTeacherGitAuthorization))
    );
  }

  list(challengeId: string): Observable<readonly TeacherGitAuthorizationSummary[]> {
    return this.http.get<readonly TeacherGitAuthorizationSummary[]>(
      teacherGitAuthorizationsEndpoint(challengeId),
    );
  }

  revoke(challengeId: string, authorizationId: string): Observable<void> {
    return this.http.delete<void>(teacherGitAuthorizationEndpoint(challengeId, authorizationId));
  }
}
