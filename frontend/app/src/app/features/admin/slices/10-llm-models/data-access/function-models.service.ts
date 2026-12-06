import { HttpContext, HttpEventType, HttpHeaders, HttpResourceRef } from '@angular/common/http';
import { inject, Injectable } from '@angular/core';
import { map, Observable, throwError } from 'rxjs';

import { HttpGenericService } from '../../../../../core/http';
import { SKIP_ERROR_TOAST } from '../../../../../core/interceptors/auth.interceptor';
import {
  ChatStreamEvent,
  EmptyChatMessageError,
  LongChatMessageError,
  MAX_CHAT_MESSAGE_LENGTH,
  parseSse,
} from './chat-stream';
import {
  BackupEntry,
  BulkCourseFunctionPolicyChange,
  BulkCourseFunctionPolicyRemoval,
  BulkFunctionPolicyImpact,
  ChatModerationChain,
  CourseAgentSetting,
  CourseAssignment,
  CourseFunctionPolicy,
  EmbeddingReindexEstimate,
  CourseDeployment,
  CourseOverride,
  EvaluatorDeployment,
  FunctionMode,
  FunctionPolicy,
  FunctionPolicyChange,
  FunctionPolicyHistoryEntry,
  FunctionPolicyImpact,
  LlmFunction,
  PersonalKeyActivation,
  PersonalKeyActivationOptions,
  PersonalKeyStudentCap,
  PersonalKeyTerms,
  PersonalKeyUse,
  SingleAssignment,
  TutorChain,
} from './function-models.models';
import { CourseAiFunction } from '../../../../courses/data-access/personal-key-row.models';

/** Platform-wide assignments of llm-service, through the Gateway. */
export const MODEL_ASSIGNMENTS_BASE = '/llm/model-assignments';

/** Evaluator candidates and calibration target. */
export const EVALUATOR_MODELS_BASE = '/llm/admin/evaluator-models';

/** Per-function availability policies of the organization (ADR-032), through the Gateway. */
export const FUNCTION_POLICIES_BASE = '/llm/function-policies';

/** The data terms in force for a personal key. */
const PERSONAL_KEY_TERMS_URL = '/llm/personal-keys/terms';

/** Functions with a single platform model, without backups or calibration. */
type SingleFunction =
  | 'MODERATOR'
  | 'PRACTICAL_GRADER'
  | 'GENERATOR'
  | 'AUTHORING'
  | 'OPEN_ANSWER_GRADER'
  | 'AGENT'
  | 'EMBEDDING';

/** The screen presents safe errors for these requests, so they raise no global toast. */
const quiet = (): HttpContext => new HttpContext().set(SKIP_ERROR_TOAST, true);

/** A list response of llm-service: `{ items: [...] }`. */
interface Page<T> {
  readonly items: readonly T[];
}

const itemsOf = <T>(raw: unknown): readonly T[] => (raw as Page<T> | null)?.items ?? [];

const idempotent = (key: string): { headers: HttpHeaders; context: HttpContext } => ({
  headers: new HttpHeaders({ 'Idempotency-Key': key }),
  context: quiet(),
});

/** Only the Tutor, the Code agent and the Evaluator chain backups; the other functions have a principal only. */
const hasBackups = (fn: LlmFunction): boolean =>
  fn === 'TUTOR' || fn === 'CODE_AGENT' || fn === 'EVALUATOR';

const policyPath = (fn: LlmFunction): string => `${FUNCTION_POLICIES_BASE}/${fn.toLowerCase()}`;

const coursePath = (courseId: string): string => `/llm/courses/${encodeURIComponent(courseId)}`;

/**
 * Which model each AI function uses: platform-wide (ADMIN) and per course (its teacher or an
 * ADMIN), ADR-027. The model catalogue itself comes from the providers API.
 */
@Injectable({ providedIn: 'root' })
export class FunctionModelsService {
  private readonly http = inject(HttpGenericService);

  /**
   * The screen shows a failure itself (empty without a model, else its load error), so it raises
   * no toast.
   *
   * @param when whether to fetch (only the platform scope reads platform assignments)
   * @returns the Tutor principal and backups of the platform
   */
  tutorResource(when: () => boolean): HttpResourceRef<TutorChain | undefined> {
    return this.chainResource('TUTOR', when);
  }

  /**
   * The chain of a function with backups. The Code agent without a model answers 404, which the
   * screen takes as "disabled" (`isCodeAgentUnassigned`); the screen shows any failure itself.
   *
   * @param fn Tutor or Code agent
   * @param when whether to fetch
   * @returns the platform principal and backups of that function
   */
  chainResource(
    fn: 'TUTOR' | 'CODE_AGENT',
    when: () => boolean,
  ): HttpResourceRef<TutorChain | undefined> {
    return this.http.resource<TutorChain>(() =>
      when()
        ? { url: `${MODEL_ASSIGNMENTS_BASE}/${fn.toLowerCase()}/candidates`, context: quiet() }
        : undefined,
    );
  }

  /**
   * A function without a model answers 409 and the card shows it empty; any other failure is shown
   * by the screen, so neither raises a toast.
   *
   * @param fn Moderator, Generator or Embeddings
   * @param when whether to fetch
   * @returns the platform model of that function
   */
  singleResource(
    fn: SingleFunction,
    when: () => boolean,
  ): HttpResourceRef<SingleAssignment | undefined> {
    return this.http.resource<SingleAssignment>(() =>
      when()
        ? {
            url: `${MODEL_ASSIGNMENTS_BASE}/${fn.toLowerCase()}`,
            context: quiet(),
          }
        : undefined,
    );
  }

  /**
   * Without an assignment the chat moderation runs on the llm-service configuration and this read
   * fails: the card shows it empty, so it raises no toast.
   *
   * @param when whether to fetch (platform only)
   * @returns the principal and backup assigned to the chat moderation
   */
  chatModerationChainResource(
    when: () => boolean,
  ): HttpResourceRef<ChatModerationChain | undefined> {
    return this.http.resource<ChatModerationChain>(() =>
      when()
        ? { url: `${MODEL_ASSIGNMENTS_BASE}/social_moderation/candidates`, context: quiet() }
        : undefined,
    );
  }

  /**
   * @param principal deployment of the classifier that decides
   * @param backup deployment of the one that answers when the principal fails, if any
   * @param idempotencyKey key of this submission
   * @returns the saved chain
   */
  saveChatModeration(
    principal: string,
    backup: string | null,
    idempotencyKey: string,
  ): Observable<ChatModerationChain> {
    return this.http.put<ChatModerationChain>(
      `${MODEL_ASSIGNMENTS_BASE}/social_moderation/candidates`,
      {
        principalModelDeploymentId: principal,
        backups: backup ? [{ modelDeploymentId: backup, priority: 1 }] : [],
      },
      idempotent(idempotencyKey),
    );
  }

  /**
   * The screen shows a failure as its load error, so it raises no toast.
   *
   * @param when whether to fetch
   * @returns the evaluator in use, or null when there is none
   */
  activeEvaluatorResource(
    when: () => boolean,
  ): HttpResourceRef<EvaluatorDeployment | null | undefined> {
    return this.http.resource<EvaluatorDeployment | null>(() =>
      when() ? { url: `${EVALUATOR_MODELS_BASE}/active`, context: quiet() } : undefined,
    );
  }

  /**
   * The screen shows a failure as its load error, so it raises no toast.
   *
   * @param when whether to fetch
   * @returns the candidate waiting for calibration, or null
   */
  evaluatorCandidateResource(
    when: () => boolean,
  ): HttpResourceRef<EvaluatorDeployment | null | undefined> {
    return this.http.resource<EvaluatorDeployment | null>(() =>
      when() ? { url: `${EVALUATOR_MODELS_BASE}/calibration-target`, context: quiet() } : undefined,
    );
  }

  /**
   * The three evaluator places: the candidates that hold one, the one in use included. The screen
   * shows a failure as its load error, so it raises no toast.
   *
   * @param when whether to fetch
   * @returns the evaluator models that hold a candidate place; `undefined` until the first read
   */
  evaluatorPlacesResource(
    when: () => boolean,
  ): HttpResourceRef<readonly EvaluatorDeployment[] | undefined> {
    return this.http.resource<readonly EvaluatorDeployment[]>(
      () => (when() ? { url: EVALUATOR_MODELS_BASE, context: quiet() } : undefined),
      { parse: itemsOf<EvaluatorDeployment> },
    );
  }

  /**
   * A count the screen reads on its own: a failure only leaves the count out, so it raises no toast.
   *
   * @param when whether to fetch
   * @returns which courses override which function ("N cursos lo personalizan")
   */
  overridesResource(when: () => boolean): HttpResourceRef<readonly CourseOverride[]> {
    return this.http.resource<readonly CourseOverride[]>(
      () => (when() ? { url: '/llm/admin/course-model-overrides', context: quiet() } : undefined),
      {
        defaultValue: [],
        parse: itemsOf<CourseOverride>,
      },
    ) as HttpResourceRef<readonly CourseOverride[]>;
  }

  /**
   * Saves the platform Tutor. Every model must come from a different configured provider.
   *
   * @param principal deployment of the principal
   * @param backups deployments of the backups, in order
   * @param idempotencyKey key of this submission
   * @returns the saved chain
   */
  saveTutor(
    principal: string,
    backups: readonly string[],
    idempotencyKey: string,
  ): Observable<TutorChain> {
    return this.saveChain('TUTOR', principal, backups, idempotencyKey);
  }

  /**
   * Saves the platform chain of the Tutor or the Code agent. Every model must come from a
   * different configured provider.
   *
   * @param fn Tutor or Code agent
   * @param principal deployment of the principal
   * @param backups deployments of the backups, in order
   * @param idempotencyKey key of this submission
   * @returns the saved chain
   */
  saveChain(
    fn: 'TUTOR' | 'CODE_AGENT',
    principal: string,
    backups: readonly string[],
    idempotencyKey: string,
  ): Observable<TutorChain> {
    const entries: BackupEntry[] = backups.map((modelDeploymentId, index) => ({
      modelDeploymentId,
      priority: index + 1,
    }));
    return this.http.put<TutorChain>(
      `${MODEL_ASSIGNMENTS_BASE}/${fn.toLowerCase()}/candidates`,
      { principalModelDeploymentId: principal, backups: entries },
      idempotent(idempotencyKey),
    );
  }

  /**
   * Saves the platform Moderator, Generator or Embeddings model.
   *
   * @param fn the function
   * @param deploymentId the model
   * @param idempotencyKey key of this submission
   * @returns the saved assignment
   */
  saveSingle(
    fn: SingleFunction,
    deploymentId: string,
    idempotencyKey: string,
  ): Observable<SingleAssignment> {
    return this.http.put<SingleAssignment>(
      `${MODEL_ASSIGNMENTS_BASE}/${fn.toLowerCase()}`,
      { modelDeploymentId: deploymentId },
      idempotent(idempotencyKey),
    );
  }

  /**
   * Remove the global course agent model, leaving it off.
   *
   * @returns completes when the Agent has no model of its own
   */
  removeAgentModel(): Observable<void> {
    return this.http.delete<void>(`${MODEL_ASSIGNMENTS_BASE}/agent`, { context: quiet() });
  }

  /**
   * Read when an evaluator is proposed, to find its slot or a free one; the screen explains a
   * failure, so it raises no toast.
   *
   * @returns the evaluator candidates that hold a slot, the one in use included
   */
  listEvaluatorCandidates(): Observable<readonly EvaluatorDeployment[]> {
    return this.http
      .get<unknown>(EVALUATOR_MODELS_BASE, { context: quiet() })
      .pipe(map(itemsOf<EvaluatorDeployment>));
  }

  /**
   * Registers a model as an evaluator candidate in a slot. A held slot archives its candidate, so
   * the caller must pass a free one (see `freeEvaluatorSlot`).
   *
   * @param credentialId the provider
   * @param modelId the provider's model id
   * @param slot the candidate slot (1..3), always explicit
   * @returns the new candidate, with its `candidateSlot`
   */
  createEvaluatorCandidate(
    credentialId: string,
    modelId: string,
    slot: number,
  ): Observable<EvaluatorDeployment> {
    return this.http.post<EvaluatorDeployment>(
      `/llm/admin/provider-credentials/${encodeURIComponent(credentialId)}/deployments`,
      { modelId, slot },
      { context: quiet() },
    );
  }

  /**
   * "Guardar como candidato": the evaluator in use keeps evaluating until the candidate passes
   * the calibration. llm-service only accepts a deployment that holds a candidate slot.
   *
   * @param deploymentId the model
   * @returns the candidate
   */
  proposeEvaluator(deploymentId: string): Observable<EvaluatorDeployment> {
    return this.http.post<EvaluatorDeployment>(
      `${EVALUATOR_MODELS_BASE}/${encodeURIComponent(deploymentId)}/select-for-calibration`,
      {},
      { context: quiet() },
    );
  }

  /**
   * How many courses have an active calibration that uses a model. A failed read only leaves the
   * count out, so it raises no toast.
   *
   * @param deploymentId the model
   * @returns the number of calibrated courses that use it
   */
  calibratedCourses(deploymentId: string): Observable<number> {
    return this.http
      .get<{ courses?: number }>(
        `${EVALUATOR_MODELS_BASE}/${encodeURIComponent(deploymentId)}/calibrated-courses`,
        { context: quiet() },
      )
      .pipe(map(answer => answer?.courses ?? 0));
  }

  /**
   * "Descartar candidato".
   *
   * @param deploymentId the candidate
   * @returns completes when archived
   */
  dropEvaluatorCandidate(deploymentId: string): Observable<void> {
    return this.http.delete<void>(`${EVALUATOR_MODELS_BASE}/${encodeURIComponent(deploymentId)}`, {
      context: quiet(),
    });
  }

  /**
   * Streams an administrator test prompt to any registered model deployment. The route says
   * `evaluator-models`, but llm-service resolves any deployment id; a successful stream also marks
   * the model as verified by chat.
   *
   * `done` and `error` end the turn: the request is closed there, so a late chunk cannot change an
   * answer the screen already showed as finished.
   *
   * @param deploymentId the registered model
   * @param message what to ask it; an empty or over-long message never reaches llm-service
   * @returns the provider text as it arrives, then `done` (with token usage if the stream sends it)
   *          or `error` when the provider fails
   */
  chatStream(deploymentId: string, message: string): Observable<ChatStreamEvent> {
    const text = message.trim();
    if (!text) {
      return throwError(() => new EmptyChatMessageError());
    }
    if (text.length > MAX_CHAT_MESSAGE_LENGTH) {
      return throwError(() => new LongChatMessageError(MAX_CHAT_MESSAGE_LENGTH));
    }
    return new Observable<ChatStreamEvent>(subscriber => {
      let pending = '';
      let consumed = 0;
      let lastType: ChatStreamEvent['type'] | null = null;
      let finished = false;
      /** `done` and `error` end the turn: nothing that arrives afterwards may change the answer. */
      const completeTurn = (): void => {
        if (finished) {
          return;
        }
        finished = true;
        subscriber.complete();
      };
      const emit = (): void => {
        const parsed = parseSse(pending, lastType);
        pending = parsed.rest;
        lastType = parsed.lastType;
        for (const event of parsed.events) {
          if (finished) {
            return;
          }
          subscriber.next(event);
          if (event.type !== 'delta') {
            completeTurn();
            return;
          }
        }
      };
      const subscription = this.http
        .postTextStream(
          `${EVALUATOR_MODELS_BASE}/${encodeURIComponent(deploymentId)}/chat/stream`,
          { message: text },
          { context: quiet(), headers: { Accept: 'text/event-stream' } },
        )
        .subscribe({
          next: event => {
            if (finished) {
              return;
            }
            if (event.type === HttpEventType.DownloadProgress) {
              // The progress carries the whole text decoded so far: only the new tail is parsed.
              // A shorter report (a redirection, a re-decode) must not move the offset backwards,
              // or the bytes in between would be read twice.
              if (event.partialText !== undefined && event.partialText.length > consumed) {
                pending += event.partialText.slice(consumed);
                consumed = event.partialText.length;
                emit();
              }
              return;
            }
            if (event.type === HttpEventType.Response) {
              if (typeof event.body === 'string') {
                const tail = event.body.slice(consumed);
                consumed = event.body.length;
                if (tail) {
                  pending += tail;
                }
              }
              // The last event may arrive without its closing blank line.
              if (pending.trim()) {
                pending += '\n\n';
                emit();
              }
            }
          },
          error: error => {
            if (!finished) {
              finished = true;
              subscriber.error(error);
            }
          },
          complete: () => completeTurn(),
        });
      return () => subscription.unsubscribe();
    });
  }

  /**
   * @param courseId course (cohort) id; re-fetches when it changes
   * @returns what the course uses for each function, its own or the platform's
   */
  courseAssignmentsResource(
    courseId: () => string | undefined,
  ): HttpResourceRef<readonly CourseAssignment[]> {
    return this.http.resource<readonly CourseAssignment[]>(
      () => {
        const id = courseId();
        return id ? { url: `${coursePath(id)}/model-assignments`, context: quiet() } : undefined;
      },
      { defaultValue: [], parse: itemsOf<CourseAssignment> },
    ) as HttpResourceRef<readonly CourseAssignment[]>;
  }

  /**
   * Both screens that read it show a failure themselves, so it raises no toast.
   *
   * @param courseId course (cohort) id
   * @returns every model the course may pick: platform ones and its own keys' ones
   */
  courseDeploymentsResource(
    courseId: () => string | undefined,
  ): HttpResourceRef<readonly CourseDeployment[]> {
    return this.http.resource<readonly CourseDeployment[]>(
      () => {
        const id = courseId();
        return id ? { url: `${coursePath(id)}/model-deployments`, context: quiet() } : undefined;
      },
      { defaultValue: [], parse: itemsOf<CourseDeployment> },
    ) as HttpResourceRef<readonly CourseDeployment[]>;
  }

  /**
   * "Personalizar para este curso". A course evaluator stays pending until its calibration.
   *
   * @param courseId the course
   * @param fn the function
   * @param principal deployment of the principal
   * @param backups deployments of the backups (sent for every function with backups, see `hasBackups`)
   * @returns the function as it stands
   */
  saveForCourse(
    courseId: string,
    fn: LlmFunction,
    principal: string,
    backups: readonly string[],
  ): Observable<CourseAssignment> {
    return this.http.put<CourseAssignment>(
      `${coursePath(courseId)}/model-assignments/${fn.toLowerCase()}`,
      {
        principalModelDeploymentId: principal,
        ...(hasBackups(fn) && {
          backups: backups.map((modelDeploymentId, index) => ({
            modelDeploymentId,
            priority: index + 1,
          })),
        }),
      },
      { context: quiet() },
    );
  }

  /**
   * "Tu key en este curso": my generator activation and the course tutor activation.
   *
   * @param courseId course (cohort) id
   * @returns the activations visible to me
   */
  personalKeysResource(
    courseId: () => string | undefined,
  ): HttpResourceRef<readonly PersonalKeyActivation[]> {
    return this.http.resource<readonly PersonalKeyActivation[]>(
      () => {
        const id = courseId();
        return id ? { url: `${coursePath(id)}/personal-keys`, context: quiet() } : undefined;
      },
      { defaultValue: [], parse: itemsOf<PersonalKeyActivation> },
    ) as HttpResourceRef<readonly PersonalKeyActivation[]>;
  }

  /**
   * "Reindexar al activar": how many chunks the course would re-embed with the new embedding key.
   * Quiet: the drawer says a failed read itself.
   *
   * @param courseId course (cohort) id
   * @param when whether to fetch (only where the embedding use is on screen with keys)
   * @returns the size of the index and the model it is tied to now
   */
  embeddingReindexEstimateResource(
    courseId: () => string | undefined,
    when: () => boolean,
  ): HttpResourceRef<EmbeddingReindexEstimate | undefined> {
    return this.http.resource<EmbeddingReindexEstimate>(() => {
      const id = courseId();
      return id && when()
        ? { url: `${coursePath(id)}/personal-keys/embedding/reindex-estimate`, context: quiet() }
        : undefined;
    });
  }

  /**
   * "Estado de la IA del curso": read only, the screen shows a load failure itself.
   *
   * @param courseId course (cohort) id
   * @returns how each AI function stands in the course for the teacher looking at it
   */
  courseAiFunctionsResource(
    courseId: () => string | undefined,
  ): HttpResourceRef<readonly CourseAiFunction[]> {
    return this.http.resource<readonly CourseAiFunction[]>(
      () => {
        const id = courseId();
        return id ? { url: `${coursePath(id)}/ai-functions`, context: quiet() } : undefined;
      },
      { defaultValue: [], parse: itemsOf<CourseAiFunction> },
    ) as HttpResourceRef<readonly CourseAiFunction[]>;
  }

  /**
   * The card shows a load failure itself, so it raises no toast.
   *
   * @param when whether to fetch (only an ADMIN with `manageAiModels` reads the policies)
   * @returns the policy of every function of the organization; a function without a row is not listed
   */
  policiesResource(when: () => boolean): HttpResourceRef<readonly FunctionPolicy[]> {
    return this.http.resource<readonly FunctionPolicy[]>(
      () => (when() ? { url: FUNCTION_POLICIES_BASE, context: quiet() } : undefined),
      { defaultValue: [], parse: itemsOf<FunctionPolicy> },
    ) as HttpResourceRef<readonly FunctionPolicy[]>;
  }

  /** Lists the active course exceptions for one function. */
  coursePoliciesResource(
    fn: () => LlmFunction | undefined,
    when: () => boolean = () => true,
  ): HttpResourceRef<readonly CourseFunctionPolicy[]> {
    return this.http.resource<readonly CourseFunctionPolicy[]>(
      () => {
        const target = fn();
        return target && when()
          ? { url: `${policyPath(target)}/courses`, context: quiet() }
          : undefined;
      },
      { defaultValue: [], parse: itemsOf<CourseFunctionPolicy> },
    ) as HttpResourceRef<readonly CourseFunctionPolicy[]>;
  }

  /** Reads one course exception, or skips the request until the editor is opened. */
  coursePolicyResource(
    fn: () => LlmFunction | undefined,
    courseId: () => string | undefined,
    when: () => boolean = () => true,
  ): HttpResourceRef<CourseFunctionPolicy | undefined> {
    return this.http.resource<CourseFunctionPolicy>(() => {
      const target = fn();
      const course = courseId();
      return target && course && when()
        ? { url: `${policyPath(target)}/courses/${encodeURIComponent(course)}`, context: quiet() }
        : undefined;
    });
  }

  /** Saves a full policy exception for a course. */
  saveCoursePolicy(
    fn: LlmFunction,
    courseId: string,
    change: FunctionPolicyChange & { readonly version: number },
    idempotencyKey: string,
  ): Observable<CourseFunctionPolicy> {
    return this.http.put<CourseFunctionPolicy>(
      `${policyPath(fn)}/courses/${encodeURIComponent(courseId)}`,
      change,
      idempotent(idempotencyKey),
    );
  }

  /** Simulates a mode change in a single course. */
  coursePolicyImpact(
    fn: LlmFunction,
    courseId: string,
    mode: FunctionMode,
  ): Observable<FunctionPolicyImpact> {
    return this.http.get<FunctionPolicyImpact>(
      `${policyPath(fn)}/courses/${encodeURIComponent(courseId)}/impact`,
      { params: { mode }, context: quiet() },
    );
  }

  /** Removes a course exception or schedules its removal. */
  removeCoursePolicy(
    fn: LlmFunction,
    courseId: string,
    body: {
      readonly reason: string;
      readonly effectiveAt?: string;
      readonly version: number;
      readonly acknowledgeDependents?: boolean;
    },
  ): Observable<CourseFunctionPolicy> {
    const options = { body, context: quiet() };
    return this.http.delete<CourseFunctionPolicy>(
      `${policyPath(fn)}/courses/${encodeURIComponent(courseId)}`,
      options,
    );
  }

  /** Atomically applies one exception to several courses. */
  saveCoursePolicies(
    fn: LlmFunction,
    change: BulkCourseFunctionPolicyChange,
    idempotencyKey: string,
  ): Observable<{ readonly items: readonly CourseFunctionPolicy[] }> {
    const { courseIds, ...body } = change;
    return this.http.put<{ readonly items: readonly CourseFunctionPolicy[] }>(
      `${policyPath(fn)}/courses`,
      { ...body, course_ids: courseIds },
      idempotent(idempotencyKey),
    );
  }

  /** Atomically removes exceptions from several courses. */
  removeCoursePolicies(
    fn: LlmFunction,
    change: BulkCourseFunctionPolicyRemoval,
    idempotencyKey: string,
  ): Observable<{ readonly items: readonly CourseFunctionPolicy[] }> {
    const { courseIds, ...body } = change;
    return this.http.post<{ readonly items: readonly CourseFunctionPolicy[] }>(
      `${policyPath(fn)}/courses/removals`,
      { ...body, course_ids: courseIds },
      idempotent(idempotencyKey),
    );
  }

  /** Simulates a mode change for a set of courses before applying it. */
  bulkCoursePolicyImpact(
    fn: LlmFunction,
    courseIds: readonly string[],
    mode: FunctionMode,
  ): Observable<BulkFunctionPolicyImpact> {
    return this.http
      .post<{
        readonly total: FunctionPolicyImpact;
        readonly perCourse?: BulkFunctionPolicyImpact['perCourse'];
      }>(`${policyPath(fn)}/courses/impact`, { course_ids: courseIds, mode }, { context: quiet() })
      .pipe(map(({ total, perCourse }) => ({ ...total, perCourse })));
  }

  /**
   * Changes the mode and the fallback of a function. `ORGANIZATION` applies at once; the other
   * modes take the effective date of the body (+7 days when omitted). The screen explains a
   * failure (`LLM_FUNCTION_POLICY_INVALID`, `LLM_FUNCTION_POLICY_DEPENDENTS_UNACKNOWLEDGED`), so it
   * raises no toast.
   *
   * @param fn the function
   * @param change the new mode, fallback and reason
   * @param idempotencyKey key of this submission
   * @returns the resulting policy
   */
  savePolicy(
    fn: LlmFunction,
    change: FunctionPolicyChange,
    idempotencyKey: string,
  ): Observable<FunctionPolicy> {
    return this.http.put<FunctionPolicy>(policyPath(fn), change, idempotent(idempotencyKey));
  }

  /**
   * What changing a function to `mode` would do, before saving. A failure only leaves the dialog
   * without numbers, so it raises no toast.
   *
   * @param fn the function
   * @param mode the mode to simulate
   * @returns courses, dependent functions and teacher keys the change reaches
   */
  policyImpact(fn: LlmFunction, mode: FunctionMode): Observable<FunctionPolicyImpact> {
    return this.http.get<FunctionPolicyImpact>(`${policyPath(fn)}/impact`, {
      params: { mode },
      context: quiet(),
    });
  }

  /**
   * Cancels the scheduled change of a function. The policy row stays: the back clears the pending
   * fields and records `CANCELLED` in the history.
   *
   * @param fn the function
   * @returns the policy without a pending change
   */
  cancelPendingPolicy(fn: LlmFunction): Observable<FunctionPolicy> {
    return this.http.delete<FunctionPolicy>(`${policyPath(fn)}/pending`, { context: quiet() });
  }

  /**
   * @param fn the function, or `undefined` to skip the read
   * @param when whether to fetch
   * @returns the insert-only history of the function's policy
   */
  policyHistoryResource(
    fn: () => LlmFunction | undefined,
    when: () => boolean = () => true,
    courseId: () => string | null = () => null,
  ): HttpResourceRef<readonly FunctionPolicyHistoryEntry[]> {
    return this.http.resource<readonly FunctionPolicyHistoryEntry[]>(
      () => {
        const target = fn();
        const course = courseId();
        return target && when()
          ? {
              url: course
                ? `${policyPath(target)}/courses/${encodeURIComponent(course)}/history`
                : `${policyPath(target)}/history`,
              context: quiet(),
            }
          : undefined;
      },
      { defaultValue: [], parse: itemsOf<FunctionPolicyHistoryEntry> },
    ) as HttpResourceRef<readonly FunctionPolicyHistoryEntry[]>;
  }

  /**
   * Whether students can chat with the course agent about course material.
   * On when the course never turned it off.
   *
   * @param courseId the course, or `undefined` to skip the read
   */
  courseAgentResource(courseId: () => string | undefined): HttpResourceRef<CourseAgentSetting> {
    return this.http.resource<CourseAgentSetting>(
      () => {
        const id = courseId();
        return id ? { url: `${coursePath(id)}/agent`, context: quiet() } : undefined;
      },
      { defaultValue: { enabled: false } },
    ) as HttpResourceRef<CourseAgentSetting>;
  }

  /**
   * Turns the course agent chat on or off.
   *
   * @param courseId the course
   * @param enabled whether it answers in the course
   */
  setCourseAgent(courseId: string, enabled: boolean): Observable<CourseAgentSetting> {
    return this.http.put<CourseAgentSetting>(`${coursePath(courseId)}/agent`, { enabled });
  }

  /**
   * Activates a model of one of my personal keys for my generator or for the course tutor (the
   * last tutor activation of the course replaces the previous one).
   *
   * @param courseId the course
   * @param use generator or tutor
   * @param modelDeploymentId registered chat model of one of my keys
   * @param options the terms version I accept, the optional student cap and the replace confirmation
   * @returns the activation as it stays
   */
  activatePersonalKey(
    courseId: string,
    use: PersonalKeyUse,
    modelDeploymentId: string,
    options: PersonalKeyActivationOptions,
  ): Observable<PersonalKeyActivation> {
    return this.http.put<PersonalKeyActivation>(
      `${coursePath(courseId)}/personal-keys/${use}`,
      { modelDeploymentId, ...options },
      { context: quiet() },
    );
  }

  /**
   * The terms of use of the data of a personal key, in force now.
   *
   * @returns the version to accept and its text
   */
  personalKeyTerms(): Observable<PersonalKeyTerms> {
    return this.http.get<PersonalKeyTerms>(PERSONAL_KEY_TERMS_URL, { context: quiet() });
  }

  /**
   * Changes the per-student cap of my activation (only its owner; not for the generator or
   * authoring).
   *
   * @param courseId the course
   * @param use the use of the key
   * @param cap the new cap; a `null` amount removes it
   * @returns the activation as it stays
   */
  updatePersonalKeyStudentCap(
    courseId: string,
    use: PersonalKeyUse,
    cap: PersonalKeyStudentCap,
  ): Observable<PersonalKeyActivation> {
    return this.http.patch<PersonalKeyActivation>(
      `${coursePath(courseId)}/personal-keys/${use}/student-cap`,
      cap,
      { context: quiet() },
    );
  }

  /**
   * @param when whether to fetch (only a teacher with personal keys needs the terms)
   * @returns the data terms in force; a teacher accepts their version to activate a key
   */
  personalKeyTermsResource(when: () => boolean): HttpResourceRef<PersonalKeyTerms | undefined> {
    return this.http.resource<PersonalKeyTerms>(() =>
      when() ? { url: PERSONAL_KEY_TERMS_URL, context: quiet() } : undefined,
    );
  }

  /**
   * Stops using a personal key: my generator, or the course tutor whoever activated it.
   *
   * @param courseId the course
   * @param use generator or tutor
   * @returns completes when nothing is activated any more
   */
  deactivatePersonalKey(courseId: string, use: PersonalKeyUse): Observable<unknown> {
    return this.http.delete<unknown>(`${coursePath(courseId)}/personal-keys/${use}`, {
      context: quiet(),
    });
  }

  /**
   * "Probar": a real inference with my personal key that reopens it if it was suspended. If the
   * provider fails its error comes back and the key stays as it was.
   *
   * @param courseId the course
   * @param use the use of the key
   * @returns the activation as it stays
   */
  probePersonalKey(courseId: string, use: PersonalKeyUse): Observable<PersonalKeyActivation> {
    return this.http.post<PersonalKeyActivation>(
      `${coursePath(courseId)}/personal-keys/${use}/probe`,
      {},
      { context: quiet() },
    );
  }

  /**
   * "Volver a la configuración global".
   *
   * @param courseId the course
   * @param fn the function
   * @returns the function, now with `source: GLOBAL`
   */
  resetForCourse(courseId: string, fn: LlmFunction): Observable<CourseAssignment> {
    return this.http.delete<CourseAssignment>(
      `${coursePath(courseId)}/model-assignments/${fn.toLowerCase()}`,
      { context: quiet() },
    );
  }
}
