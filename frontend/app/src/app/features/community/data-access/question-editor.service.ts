import { HttpContext, HttpParams, HttpResourceRef } from '@angular/common/http';
import { Injectable, inject } from '@angular/core';

import { HttpGenericService } from '../../../core/http/http-generic.service';
import { SKIP_ERROR_TOAST } from '../../../core/interceptors/auth.interceptor';
import { QuestionTag } from './question-editor.models';

const INLINE_FAILURE = { context: new HttpContext().set(SKIP_ERROR_TOAST, true) };

@Injectable({ providedIn: 'root' })
export class QuestionEditorService {
  private readonly http = inject(HttpGenericService);

  tags(
    query: () => { cohortId: string; prefix: string } | undefined,
  ): HttpResourceRef<QuestionTag[] | undefined> {
    return this.http.resource<QuestionTag[]>(() => {
      const current = query();
      return current
        ? {
            url: `/community/cohorts/${current.cohortId}/tags`,
            params: new HttpParams().set('q', current.prefix),
            context: INLINE_FAILURE.context,
          }
        : undefined;
    });
  }
}
