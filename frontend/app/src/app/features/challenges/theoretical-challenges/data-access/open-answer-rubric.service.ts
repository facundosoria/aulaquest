import { Injectable, inject } from '@angular/core';
import { HttpContext } from '@angular/common/http';
import { Observable } from 'rxjs';

import { HttpGenericService } from '../../../../core/http';
import { SKIP_ERROR_TOAST } from '../../../../core/interceptors/auth.interceptor';

import {
  OpenAnswerRubricCatalog,
  RubricSuggestion,
  RubricSuggestionRequest,
} from './open-answer-rubric.models';
import { LLM_API_PATH } from './question-generator.service';

/** The catalog of predefined rubrics for open questions. */
export const OPEN_ANSWER_RUBRICS_PATH = `${LLM_API_PATH}/open-answer-rubrics`;

/**
 * Builds the endpoint of the rubric assistant of a course.
 * @param courseCohortId the course the question belongs to (it decides whether the AI is used)
 * @returns the `POST /llm/v1/courses/{courseCohortId}/open-answer-rubric-suggestions` endpoint
 */
export const rubricSuggestionsEndpoint = (courseCohortId: string): string =>
  `${LLM_API_PATH}/courses/${encodeURIComponent(courseCohortId)}/open-answer-rubric-suggestions`;

/**
 * The rubrics of open questions in llm-service (L5): the predefined ones and the assistant that
 * improves the one the professor wrote. The screen shows the failure of each call next to the
 * field, so none of them raises the global error toast.
 */
@Injectable({ providedIn: 'root' })
export class OpenAnswerRubricService {
  private readonly httpService = inject(HttpGenericService);

  /**
   * The predefined rubrics.
   * @returns the catalog; the one with `default: true` is the one offered on a new question
   */
  list(): Observable<OpenAnswerRubricCatalog> {
    return this.httpService.get<OpenAnswerRubricCatalog>(OPEN_ANSWER_RUBRICS_PATH, {
      context: new HttpContext().set(SKIP_ERROR_TOAST, true),
    });
  }

  /**
   * Asks the assistant for a rubric. It takes around 15 seconds, so the caller can cancel by
   * unsubscribing.
   * @param courseCohortId the course the question belongs to
   * @param request the statement and, if any, the rubric to improve
   * @returns the proposal; errors with 400 (a text breaks a rule), 409 `ai_disabled`, 429 and 503
   */
  suggest(courseCohortId: string, request: RubricSuggestionRequest): Observable<RubricSuggestion> {
    return this.httpService.post<RubricSuggestion, RubricSuggestionRequest>(
      rubricSuggestionsEndpoint(courseCohortId),
      request,
      { context: new HttpContext().set(SKIP_ERROR_TOAST, true) },
    );
  }
}
