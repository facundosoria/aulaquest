import { HttpResourceRef } from '@angular/common/http';
import { Injectable, inject } from '@angular/core';

import { HttpGenericService } from '../../../../core/http';
import { inlineErrors } from '../../data-access/challenge-error-message';

import { APPEALS_COUNT_PATH } from './appeal-queue.service';
import { PendingAppealCount } from './appeal.models';

/**
 * Counts the appealed questions waiting for review in a theoretical challenge, across all its
 * versions: each published version is a new content, and attempts of an old one can be appealed too.
 */
@Injectable({ providedIn: 'root' })
export class AppealsCountService {
  private readonly http = inject(HttpGenericService);

  /**
   * Reactive count of the pending appeals of one challenge.
   * It uses HttpGenericService.resource() and keeps the global toast quiet on failure.
   * Without a challengeId() it sends no request.
   */
  resource(
    challengeId: () => string | undefined,
    cohortId?: () => string | undefined,
  ): HttpResourceRef<PendingAppealCount | undefined> {
    return this.http.resource<PendingAppealCount>(() => {
      const id = challengeId()?.trim();
      return id
        ? {
            url: APPEALS_COUNT_PATH,
            params: { challenge_id: id, ...(cohortId?.() ? { cohortId: cohortId()! } : {}) },
            context: inlineErrors(),
          }
        : undefined;
    });
  }
}
