import { HttpResourceRef } from '@angular/common/http';
import { Injectable, inject } from '@angular/core';
import { Observable } from 'rxjs';

import { HttpGenericService, RequestOptions, skipErrorToast } from '../../../../core/http';

import {
  DraftApproval,
  DraftQuestion,
  DraftQuestionEdit,
  DraftQuestionReviewStatus,
  DraftView,
  GenerationMaterialList,
  GenerationRequest,
  GenerationRequestList,
  GenerationRequestPayload,
  GeneratorCohort,
} from './question-generator.models';

/**
 * API path of llm-service behind the gateway. `HttpGenericService` prefixes it
 * with `environment.apiUrl` (`/api`).
 */
export const LLM_API_PATH = '/llm/v1';

/** Header that makes a generation request safe to retry (E1). */
export const IDEMPOTENCY_KEY_HEADER = 'Idempotency-Key';

/** Cohorts of the signed-in user, as the courses service lists them. */
export const MY_COHORTS_PATH = '/course/course-cohorts/me';

/** Largest page of cohorts asked for: a professor teaches far fewer. */
export const MY_COHORTS_PAGE_SIZE = 100;

/** Cohort role that may use the generator; read-only professors and managers may not. */
export const GENERATOR_COHORT_ROLE = 'PROFESSOR';

/**
 * Builds the base path of the generation requests of a cohort.
 * @param cohortId the course cohort
 * @returns `/llm/v1/courses/{cohortId}/generation-requests`
 */
export const generationRequestsPath = (cohortId: string): string =>
  `${LLM_API_PATH}/courses/${encodeURIComponent(cohortId)}/generation-requests`;

/**
 * Builds the path of one generation request (E3).
 * @param cohortId the course cohort
 * @param requestId the generation request
 * @returns `/llm/v1/courses/{cohortId}/generation-requests/{requestId}`
 */
export const generationRequestPath = (cohortId: string, requestId: string): string =>
  `${generationRequestsPath(cohortId)}/${encodeURIComponent(requestId)}`;

/**
 * Builds the path of the draft of a request (E4) and of its actions (E5 to E9).
 * @param cohortId the course cohort
 * @param requestId the generation request
 * @returns `/llm/v1/courses/{cohortId}/generation-requests/{requestId}/draft`
 */
export const draftPath = (cohortId: string, requestId: string): string =>
  `${generationRequestPath(cohortId, requestId)}/draft`;

/**
 * Builds the path of one question of the draft (E5).
 * @param cohortId the course cohort
 * @param requestId the generation request
 * @param questionId the question of the current version
 * @returns `…/draft/questions/{questionId}`
 */
export const draftQuestionPath = (
  cohortId: string,
  requestId: string,
  questionId: string,
): string => `${draftPath(cohortId, requestId)}/questions/${encodeURIComponent(questionId)}`;

/**
 * Builds the path of the course material the professor can pick (E10).
 * @param cohortId the course cohort
 * @returns `/llm/v1/courses/{cohortId}/generation-material/documents`
 */
export const generationMaterialPath = (cohortId: string): string =>
  `${LLM_API_PATH}/courses/${encodeURIComponent(cohortId)}/generation-material/documents`;

/** A cohort of `GET /course/course-cohorts/me`, with the fields the generator reads. */
interface MyCohort extends GeneratorCohort {
  /** Wire: `professor_role`. Absent for a student's cohorts. */
  professorRole?: string;
}

/** Page of `GET /course/course-cohorts/me`. */
interface MyCohortPage {
  content?: MyCohort[];
}

/**
 * Keeps the cohorts where the user is a full professor: the generator rejects
 * every other cohort role with 403.
 * @param page the page the courses service returned
 * @returns the cohorts the professor can generate for
 */
export const generatorCohortsOf = (page: MyCohortPage | undefined): GeneratorCohort[] =>
  (page?.content ?? [])
    .filter(cohort => cohort.professorRole === GENERATOR_COHORT_ROLE)
    .map(({ id, courseBaseName, startDate }) => ({ id, courseBaseName, startDate }));

/**
 * Access to the question generator of llm-service (Servicio de LLM / Inteligencia Artificial). The professor
 * calls it directly through the gateway; llm-service checks that they teach the
 * cohort. Desafíos teóricos only consumes these endpoints and never stores the answers.
 */
@Injectable({ providedIn: 'root' })
export class QuestionGeneratorService {
  private readonly httpService = inject(HttpGenericService);

  /**
   * The cohorts where the signed-in user can generate questions.
   * @returns the cohorts resource, already filtered to full professors
   */
  cohortsResource(): HttpResourceRef<MyCohortPage | undefined> {
    return this.httpService.resource<MyCohortPage>(() => ({
      url: MY_COHORTS_PATH,
      params: { page: 0, size: MY_COHORTS_PAGE_SIZE },
      context: skipErrorToast(),
    }));
  }

  /**
   * The documents of a cohort that the generator can read (E10).
   * @param cohortId the selected cohort, or undefined while none is selected
   * @returns the material resource
   */
  materialResource(
    cohortId: () => string | undefined,
  ): HttpResourceRef<GenerationMaterialList | undefined> {
    return this.httpService.resource<GenerationMaterialList>(() => {
      const id = cohortId();
      return id ? { url: generationMaterialPath(id), context: skipErrorToast() } : undefined;
    });
  }

  /**
   * The professor's own generation requests of a cohort, newest first (E2).
   * @param cohortId the selected cohort, or undefined while none is selected
   * @returns the requests resource
   */
  requestsResource(
    cohortId: () => string | undefined,
  ): HttpResourceRef<GenerationRequestList | undefined> {
    return this.httpService.resource<GenerationRequestList>(() => {
      const id = cohortId();
      return id ? { url: generationRequestsPath(id), context: skipErrorToast() } : undefined;
    });
  }

  /**
   * One generation request, to follow its status (E3).
   * @param cohortId the selected cohort
   * @param requestId the followed request, or undefined while none is followed
   * @returns the request resource
   */
  requestResource(
    cohortId: () => string | undefined,
    requestId: () => string | undefined,
  ): HttpResourceRef<GenerationRequest | undefined> {
    return this.httpService.resource<GenerationRequest>(() => {
      const cohort = cohortId();
      const request = requestId();
      return cohort && request
        ? { url: generationRequestPath(cohort, request), context: skipErrorToast() }
        : undefined;
    });
  }

  /**
   * Asks for a generation (E1). The same key must be sent again when the same
   * submission is retried, so a network retry never creates a second request.
   * @param cohortId the course cohort
   * @param payload what to generate
   * @param idempotencyKey a UUID generated once per form submission
   * @returns the created request, or the existing one when the key repeats
   */
  createRequest(
    cohortId: string,
    payload: GenerationRequestPayload,
    idempotencyKey: string,
  ): Observable<GenerationRequest> {
    // HU120: the page says what failed next to the form; the global toast would repeat it in
    // generic words ("Esta acción choca con el estado actual…" for a 409).
    return this.httpService.post<GenerationRequest, GenerationRequestPayload>(
      generationRequestsPath(cohortId),
      payload,
      {
        headers: { [IDEMPOTENCY_KEY_HEADER]: idempotencyKey },
        context: skipErrorToast(),
      },
    );
  }

  /**
   * Reads one generation request once (E3). `requestResource` is for a page that shows the status;
   * the flow that builds a whole quiz follows the request in code, so it needs the value itself.
   * @param cohortId the course cohort
   * @param requestId the generation request
   * @returns the request as it is now
   */
  fetchRequest(cohortId: string, requestId: string): Observable<GenerationRequest> {
    return this.httpService.get<GenerationRequest>(generationRequestPath(cohortId, requestId), {
      context: skipErrorToast(),
    });
  }

  /**
   * Reads the latest version of a draft once (E4), for the flow that reviews it in code.
   * @param cohortId the course cohort
   * @param requestId the generation request
   * @returns the draft as it is now
   */
  fetchDraft(cohortId: string, requestId: string): Observable<DraftView> {
    return this.httpService.get<DraftView>(draftPath(cohortId, requestId), {
      context: skipErrorToast(),
    });
  }

  /**
   * The latest version of the draft of a request, or a given one (E4).
   * @param cohortId the course cohort
   * @param requestId the generation request
   * @param version the version to read, or undefined for the latest
   * @returns the draft resource
   */
  draftResource(
    cohortId: () => string | undefined,
    requestId: () => string | undefined,
    version: () => number | undefined = () => undefined,
  ): HttpResourceRef<DraftView | undefined> {
    return this.httpService.resource<DraftView>(() => {
      const cohort = cohortId();
      const request = requestId();
      if (!cohort || !request) {
        return undefined;
      }
      const wanted = version();
      // The draft review shows a failed read in its own error state.
      return wanted === undefined
        ? { url: draftPath(cohort, request), context: skipErrorToast() }
        : {
            url: draftPath(cohort, request),
            params: { version: wanted },
            context: skipErrorToast(),
          };
    });
  }

  /**
   * Edits the statement and the answer of a question (E5). Editing an approved
   * or discarded question sends it back to pending.
   * @param cohortId the course cohort
   * @param requestId the generation request
   * @param questionId the question
   * @param edit the statement and the answer fields of its type
   * @returns the edited question
   */
  editQuestion(
    cohortId: string,
    requestId: string,
    questionId: string,
    edit: DraftQuestionEdit,
  ): Observable<DraftQuestion> {
    // The draft review says a failed action itself (actionError).
    return this.httpService.patch<DraftQuestion, DraftQuestionEdit>(
      draftQuestionPath(cohortId, requestId, questionId),
      edit,
      { context: skipErrorToast() },
    );
  }

  /**
   * Approves, discards or sends back to pending a question (E6).
   * @param cohortId the course cohort
   * @param requestId the generation request
   * @param questionId the question
   * @param reviewStatus the new review state
   * @returns the reviewed question
   */
  reviewQuestion(
    cohortId: string,
    requestId: string,
    questionId: string,
    reviewStatus: DraftQuestionReviewStatus,
    options?: RequestOptions,
  ): Observable<DraftQuestion> {
    return this.httpService.put<DraftQuestion, { reviewStatus: DraftQuestionReviewStatus }>(
      `${draftQuestionPath(cohortId, requestId, questionId)}/review`,
      { reviewStatus },
      options,
    );
  }

  /**
   * Asks the model to write the question again from the same fragment (E7).
   * It waits for the model, so it can take a while; at most 3 per question.
   * @param cohortId the course cohort
   * @param requestId the generation request
   * @param questionId the question
   * @returns the rewritten question
   */
  regenerateQuestion(
    cohortId: string,
    requestId: string,
    questionId: string,
  ): Observable<DraftQuestion> {
    return this.httpService.post<DraftQuestion, Record<string, never>>(
      `${draftQuestionPath(cohortId, requestId, questionId)}/regeneration`,
      {},
      { context: skipErrorToast() },
    );
  }

  /**
   * Approves the whole set (E8). After this the version cannot change.
   * @param cohortId the course cohort
   * @param requestId the generation request
   * @param approval whether the professor accepts questions from retired material
   * @returns the approved draft
   */
  approveDraft(
    cohortId: string,
    requestId: string,
    approval: DraftApproval = {},
    options?: RequestOptions,
  ): Observable<DraftView> {
    return this.httpService.post<DraftView, DraftApproval>(
      `${draftPath(cohortId, requestId)}/approval`,
      approval,
      options,
    );
  }

  /**
   * Opens a new version, in review, from the approved one (E9).
   * @param cohortId the course cohort
   * @param requestId the generation request
   * @returns the new version
   */
  openDraftVersion(cohortId: string, requestId: string): Observable<DraftView> {
    return this.httpService.post<DraftView, Record<string, never>>(
      `${draftPath(cohortId, requestId)}/versions`,
      {},
      { context: skipErrorToast() },
    );
  }
}
