import { HttpContext, HttpResourceRef } from '@angular/common/http';
import { inject, Injectable } from '@angular/core';
import { map, Observable } from 'rxjs';

import { HttpGenericService } from '../../../../../core/http';
import { SKIP_ERROR_TOAST } from '../../../../../core/interceptors/auth.interceptor';
import {
  PracticalGraderModel,
  PracticalGraderModelsAnswer,
  PracticalGraderModelsRequest,
  practicalGraderListOf,
} from './practical-grader-models.models';

const PRACTICAL_GRADER_MODELS_URL = '/llm/admin/practical-grader-models';

/** The screen shows these failures itself, so they raise no global toast. */
const quiet = (): HttpContext => new HttpContext().set(SKIP_ERROR_TOAST, true);

/** The models the organization admits for grading practical challenges with AI. */
@Injectable({ providedIn: 'root' })
export class PracticalGraderModelsService {
  private readonly http = inject(HttpGenericService);

  /**
   * "Apto para corregir": an empty list admits any chat model.
   *
   * @param when whether to fetch
   * @returns the list as the organization saved it
   */
  resource(when: () => boolean): HttpResourceRef<PracticalGraderModelsAnswer> {
    return this.http.resource<PracticalGraderModelsAnswer>(() =>
      when() ? { url: PRACTICAL_GRADER_MODELS_URL, context: quiet() } : undefined,
    );
  }

  /**
   * The same list as a teacher reads it: the admin endpoint needs the catalog permission, this one
   * is open to whoever can read the course's personal keys. An empty list admits any chat model.
   *
   * @param courseId the course the teacher picks a key for; nothing is read without it
   * @returns the list as the organization saved it
   */
  courseResource(courseId: () => string | undefined): HttpResourceRef<PracticalGraderModelsAnswer> {
    return this.http.resource<PracticalGraderModelsAnswer>(() => {
      const id = courseId();
      return id
        ? {
            url: `/llm/courses/${encodeURIComponent(id)}/practical-grader-models`,
            context: quiet(),
          }
        : undefined;
    });
  }

  /**
   * Replaces the whole list of the organization.
   *
   * @param models the models admitted for grading; empty admits any chat model
   * @returns the list as saved
   */
  save(models: readonly PracticalGraderModel[]): Observable<readonly PracticalGraderModel[]> {
    return this.http
      .put<PracticalGraderModelsAnswer, PracticalGraderModelsRequest>(
        PRACTICAL_GRADER_MODELS_URL,
        { models },
        { context: quiet() },
      )
      .pipe(map(practicalGraderListOf));
  }
}
