import { HttpContext, HttpErrorResponse, HttpParams, HttpResourceRef } from '@angular/common/http';
import {
  Injectable,
  Signal,
  WritableSignal,
  computed,
  effect,
  inject,
  linkedSignal,
  signal,
} from '@angular/core';

import { Observable, catchError, defer, map, of, retry, switchMap, throwError, timer } from 'rxjs';

import { HttpGenericService, RequestOptions, skipErrorToast } from '../../../core/http';
import { ApiError } from '../../../core/models/problem-details.model';
import { PublicationFreezeRejectedError } from './publication-freeze-rejected.error';
import { generateUuidV4 } from '../../../core/utils/secure-random-uuid';
import { inlineErrors } from './challenge-error-message';
import {
  Challenge,
  ChallengeCatalog,
  ChallengeLookup,
  ChallengeOpening,
  ChallengeOpeningMode,
  ChallengeQueryFilters,
  ChallengeResponse,
  ChallengeStatus,
  ChallengeType,
  ChallengeVersion,
  CreateChallengeRequest,
  StartAttemptRequest,
  StartAttemptResponse,
  UpdateChallengeRequest,
  UpdateChallengeStatusRequest,
} from '../types/challenge-response';
import { ChallengePreview } from '../types/challenge-preview';
import { withWritableSettings } from '../types/challenge-settings';
import {
  BUG_FIX_BASELINE_POLL_MS,
  BUG_FIX_BASELINE_TIMEOUT_MS,
} from '../practical-challenges/data-access/bug-fix-baseline-notice';
import {
  bugFixBaselineEndpoint,
  refactoringBaselineEndpoint,
} from '../practical-challenges/data-access/challenge-authoring.service';
import {
  PublicationBaselineModality,
  PublicationBaselineReading,
  PublicationBaselineStatus,
  freezeWhenBaselineReady,
} from './publication-baseline-wait';

/** States a baseline read may report; anything else is read as unknown. */
const BASELINE_STATUSES: ReadonlySet<string> = new Set(['PENDING', 'READY', 'INVALID', 'FAILED']);

/** The practical service refuses the bug-fixing baseline of a challenge that is not bug fixing. */
const NOT_BUG_FIXING_CODE = 'PRACTICAL_NOT_BUG_FIXING_CHALLENGE';
const NOT_BUG_FIXING_SLUG = 'not-bug-fixing-challenge';

/**
 * Whether a failed read of the bug-fixing baseline means the challenge is not bug fixing, so its baseline is the
 * refactoring one. Any other failure (no permission, network) says nothing about the modality.
 */
function isNotBugFixing(error: unknown): boolean {
  if (problemCodeOf(error) === NOT_BUG_FIXING_CODE) return true;
  const type = error instanceof ApiError ? error.problem.type : null;
  return typeof type === 'string' && type.endsWith(NOT_BUG_FIXING_SLUG);
}

/** Answer of the engine to a publication freeze; only the status is read. */
interface PublicationFreezeResponse {
  status?: string;
}

/** Times a freeze that is still being confirmed is asked again before the publication fails. */
const FREEZE_PENDING_RETRIES = 5;

/** Wait between two asks of a freeze that is still being confirmed. */
const FREEZE_PENDING_DELAY_MS = 1500;

/**
 * Problem codes of the freeze route that mean the challenge has nothing to freeze: the switch is off in
 * this deployment, or the challenge is not practical. Publishing then goes on as before.
 */
const FREEZE_NOT_APPLICABLE_CODES: ReadonlySet<string> = new Set([
  'ENGINE_PUBLICATION_FREEZE_DISABLED',
  'ENGINE_PUBLICATION_FREEZE_NOT_PRACTICAL',
]);

/**
 * Whether publishing a challenge of this type asks the engine for a publication freeze first. Only a
 * practical challenge is frozen: the engine requires the freeze for that type alone
 * (`ChallengeLifecycle.requirePublishable`) and refuses it for any other with
 * `ENGINE_PUBLICATION_FREEZE_NOT_PRACTICAL` (#2431). Only a theoretical challenge skips it: the type
 * comes from the back unchecked, so an unknown or unexpected value (none, a new type, other casing)
 * still asks, and that answer, like the one of a deployment with the switch off, keeps meaning
 * "nothing to freeze". Skipping the freeze of a practical one is the mistake that matters.
 * @param type the type of the challenge, when the caller knows it
 * @returns false only for a theoretical challenge
 */
export function publicationNeedsFreeze(type: ChallengeType | undefined): boolean {
  return type !== 'THEORETICAL';
}

/** Raised while the engine has not confirmed a freeze yet, so the ask is repeated. */
class FreezePendingError extends Error {
  constructor() {
    super('The publication freeze is not confirmed yet');
    this.name = 'FreezePendingError';
  }
}

/** Stable `code` member of an engine problem, or an empty string when the error carries none. */
function problemCodeOf(error: unknown): string {
  if (error instanceof ApiError) {
    return error.code ?? '';
  }
  const body: unknown = error instanceof HttpErrorResponse ? error.error : null;
  const code = body && typeof body === 'object' ? (body as Record<string, unknown>)['code'] : null;
  return typeof code === 'string' ? code : '';
}

/** GET /challenges/{id}/summary, after the case converter. */
export interface ChallengeSummary {
  challengeId: string;
  title: string;
  type: ChallengeType;
  status: ChallengeStatus;
  difficulty: ChallengeLookup['difficulty'];
  currentVersion: number | null;
}

interface ChallengeCatalogResource {
  readonly value: WritableSignal<ChallengeResponse | undefined>;
  readonly isLoading: Signal<boolean>;
  readonly error: Signal<unknown>;
  hasValue(): boolean;
  reload(): boolean;
}

/**
 * Data-access service for the Challenges feature (Motor de desafíos - Motor de Desafíos).
 * Connects to the backend via HttpGenericService using `/engine-challenge/challenges`.
 */
@Injectable({ providedIn: 'root' })
export class ChallengesService {
  private readonly httpService = inject(HttpGenericService);
  private readonly endpoint = '/engine-challenge/challenges';
  private readonly waitingBaselines = signal<ReadonlySet<string>>(new Set());

  /**
   * Ids of the challenges whose publication is waiting for their bug-fixing or refactoring baseline to finish.
   * A page shows it so the wait reads as a validation, not as a hang (#2951). A set, so two publications that
   * wait at once never clear each other.
   */
  readonly baselinesWaiting: Signal<ReadonlySet<string>> = this.waitingBaselines.asReadonly();

  /** Creates a paginated httpResource that tracks the supplied filters. */
  getChallengesResource(
    filtersFn?: () => ChallengeQueryFilters | undefined,
    context?: HttpContext,
  ): HttpResourceRef<ChallengeResponse | undefined> {
    return this.httpService.resource<ChallengeResponse>(() => ({
      url: this.endpoint,
      params: this.buildHttpParams(filtersFn?.()),
      context,
    }));
  }

  /** Loads all matching pages only when the catalog explicitly requests local title search. */
  getCatalogResource(
    filtersFn: () => ChallengeQueryFilters | undefined,
    loadAllFn: () => boolean,
    context?: HttpContext,
  ): ChallengeCatalogResource {
    const loadAll = computed(() => {
      const filters = filtersFn();
      return !!filters && loadAllFn();
    });
    const query = computed(() => {
      const filters = filtersFn();
      return { filters, loadAll: loadAll() };
    });
    const pages = linkedSignal({
      source: query,
      computation: () => ({ nextPage: 0, responses: [] as ChallengeResponse[] }),
    });
    const nextPage = computed(() => pages().nextPage);

    let requestSeq = 0;
    let expectedLoadAll = false;
    let expectedPage = 0;

    const resource = this.httpService.resource<{
      seq: number;
      isLoadAll: boolean;
      page: number;
      response: ChallengeResponse;
    }>(
      () => {
        const { filters, loadAll } = query();
        if (!filters) return undefined;
        const page = loadAll ? nextPage() : filters.page;
        requestSeq++;
        expectedLoadAll = loadAll;
        expectedPage = page ?? 0;
        return {
          url: this.endpoint,
          params: this.buildHttpParams({ ...filters, page }),
          context,
        };
      },
      {
        parse: (raw: unknown) => ({
          seq: requestSeq,
          isLoadAll: expectedLoadAll,
          page: expectedPage,
          response: raw as ChallengeResponse,
        }),
      },
    );

    effect(() => {
      if (!query().loadAll || resource.isLoading() || resource.error()) return;
      const parsed = resource.value();
      if (parsed?.seq !== requestSeq || !parsed?.isLoadAll) return;
      const response = parsed.response;
      const current = pages();
      if (current.responses.some(page => page.page === response.page)) return;
      if (response.page !== current.nextPage) return;
      pages.set({
        nextPage: Math.min(response.page + 1, Math.max(0, response.totalPages - 1)),
        responses: [...current.responses, response],
      });
    });

    const isLoading = computed(() => {
      if (resource.error()) return false;
      if (resource.isLoading()) return true;
      const current = resource.value();
      if (current?.seq !== requestSeq) return true;
      return (
        query().loadAll &&
        pages().responses.length < Math.max(1, current?.response?.totalPages ?? 1)
      );
    });
    const value = linkedSignal(() => {
      if (resource.error()) return undefined;
      const { filters, loadAll } = query();
      if (!filters) return undefined;
      if (loadAll) {
        if (isLoading()) return undefined;
        const responses = pages().responses;
        const last = responses.at(-1);
        return last
          ? {
              ...last,
              content: responses.flatMap(page => page.content),
              page: 0,
              size: filters.size ?? last.size,
            }
          : undefined;
      }
      return resource.value()?.response;
    });

    return {
      value,
      isLoading,
      error: resource.error,
      hasValue: (): boolean => value() !== undefined,
      reload: (): boolean => {
        pages.set({ nextPage: 0, responses: [] });
        return resource.reload();
      },
    };
  }

  /**
   * Imperative GET request returning an Observable with query parameters.
   *
   * @param filters Optional pagination and search filters (page, size, status, type, difficulty, includeArchived).
   */
  getOwnChallenges(
    filters?: ChallengeQueryFilters,
    options?: RequestOptions,
  ): Observable<ChallengeResponse> {
    const params = this.buildHttpParams(filters);
    return this.httpService.get<ChallengeResponse>(this.endpoint, { ...options, params });
  }

  /**
   * Finds one challenge of the organization by id with the engine summary: one request that names
   * the current version and never calls a content service.
   *
   * @param id Challenge UUID.
   * @param options Optional request options, e.g. a context that silences the error toast.
   * @returns The challenge, or undefined when it does not exist (404). Any other failure (a 5xx,
   *   a timeout, a 403) is not "not found": it reaches the caller as an error.
   */
  findChallenge(id: string, options?: RequestOptions): Observable<ChallengeLookup | undefined> {
    // The callers tell a failure in their own words, so the global toast must not tell it twice.
    const quiet: RequestOptions = { ...options, context: skipErrorToast() };
    return this.getChallengeSummary(id, quiet).pipe(
      map((summary): ChallengeLookup => ({
        id: summary.challengeId,
        type: summary.type,
        status: summary.status,
        title: summary.title,
        difficulty: summary.difficulty,
      })),
      // Only a challenge that does not exist is "not found"; the rest is a failure to retry
      catchError((error: unknown) =>
        error instanceof HttpErrorResponse && error.status === 404
          ? of(undefined)
          : throwError(() => error),
      ),
    );
  }

  /**
   * Reads the name, lifecycle and current version of any challenge of the organization, with no
   * ownership check and no content-service call.
   */
  getChallengeSummary(id: string, options?: RequestOptions): Observable<ChallengeSummary> {
    return this.httpService.get<ChallengeSummary>(
      `${this.endpoint}/${encodeURIComponent(id)}/summary`,
      options,
    );
  }

  /** Reads the identity and type of a challenge, for callers that only need its modality. */
  getChallenge(id: string, options?: RequestOptions): Observable<ChallengeCatalog> {
    return this.httpService.get<ChallengeCatalog>(`${this.endpoint}/${id}`, options);
  }

  /**
   * Reactive identity and lifecycle lookup for a single challenge.
   * Academic content (title, instructions, material) must be read from the
   * version history or the list, never from this endpoint.
   */
  getChallengeResource(
    idFn: () => string | undefined,
    context?: HttpContext,
  ): HttpResourceRef<ChallengeCatalog | undefined> {
    return this.httpService.resource<ChallengeCatalog>(() => {
      const id = idFn();
      return id ? { url: `${this.endpoint}/${id}`, context } : undefined;
    });
  }

  /**
   * Reads the opening date of a challenge, which the catalog lookup does not carry. The edit sends
   * it back (a PUT replaces it), so the edit page waits for it.
   *
   * @param idFn Resolves the challenge UUID, or undefined while there is none.
   */
  getChallengeOpeningResource(
    idFn: () => string | undefined,
  ): HttpResourceRef<ChallengeOpening | undefined> {
    return this.httpService.resource<ChallengeOpening>(() => {
      const id = idFn();
      return id ? { url: `${this.endpoint}/${id}/opening`, context: inlineErrors() } : undefined;
    });
  }

  /**
   * Read-only preview for teaching staff (issue #302): statement, current version, material
   * reference and, for theoretical challenges, the student-facing content without correction
   * keys. It never opens an attempt.
   *
   * @param idFn Resolves the challenge UUID, or undefined while there is none.
   */
  getChallengePreviewResource(
    idFn: () => string | undefined,
  ): HttpResourceRef<ChallengePreview | undefined> {
    return this.httpService.resource<ChallengePreview>(() => {
      const id = idFn();
      return id ? { url: `${this.endpoint}/${id}/preview`, context: inlineErrors() } : undefined;
    });
  }

  /**
   * Read-only preview for teaching staff (issue #302): statement, current version, retries and
   * difficulty of any challenge, without the ownership the version history demands. It never
   * opens an attempt, so a node that links a foreign challenge resolves its data without a 403.
   *
   * @param id The challenge UUID.
   * @param options Optional request options, e.g. silencing the global toast for a lookup
   *   whose failure the caller already absorbs.
   */
  getChallengePreview(id: string, options?: RequestOptions): Observable<ChallengePreview> {
    return this.httpService.get<ChallengePreview>(`${this.endpoint}/${id}/preview`, options);
  }

  /**
   * Retrieves the versions history of a challenge.
   *
   * @param id The challenge UUID.
   * @param options Optional request options, e.g. silencing the global toast for a lookup
   *   whose failure the caller already absorbs.
   */
  getChallengeVersions(id: string, options?: RequestOptions): Observable<ChallengeVersion[]> {
    return this.httpService.get<ChallengeVersion[]>(`${this.endpoint}/${id}/versiones`, options);
  }

  /**
   * Creates a reactive httpResource ref for the versions history of a challenge.
   *
   * @param idFn Signal getter returning the challenge UUID.
   */
  getChallengeVersionsResource(
    idFn: () => string | undefined,
    context?: HttpContext,
  ): HttpResourceRef<ChallengeVersion[] | undefined> {
    return this.httpService.resource<ChallengeVersion[]>(() => {
      const id = idFn();
      if (!id) {
        return undefined;
      }
      return { url: `${this.endpoint}/${id}/versiones`, context };
    });
  }

  /**
   * Creates a new challenge.
   *
   * @param payload Challenge creation payload.
   * @param options Optional request options, e.g. silencing the global toast when the form shows
   *   the failure itself.
   * @param idempotencyKey Key of this logical creation. Repeating it with the same payload after an
   *   ambiguous failure replays the original answer instead of creating a second draft; omit it and
   *   the engine creates a new challenge every time.
   */
  createChallenge(
    payload: CreateChallengeRequest,
    options?: RequestOptions,
    idempotencyKey?: string,
  ): Observable<Challenge> {
    return this.httpService.post<Challenge>(this.endpoint, withWritableSettings(payload), {
      ...options,
      headers: idempotencyKey
        ? {
            ...(options?.headers as Record<string, string> | undefined),
            'Idempotency-Key': idempotencyKey,
          }
        : options?.headers,
    });
  }

  /** Motor provisions the workspace before returning the opened attempt. */
  startAttempt(
    challengeId: string,
    payload: StartAttemptRequest,
  ): Observable<StartAttemptResponse> {
    return this.httpService.post<StartAttemptResponse>(
      `${this.endpoint}/${challengeId}/intentos`,
      payload,
    );
  }

  /**
   * Updates an existing challenge definition (PUT /api/engine-challenge/challenges/{id}).
   *
   * @param id The challenge UUID.
   * @param payload Challenge update payload.
   * @param options Optional request options, e.g. silencing the global toast when the form shows
   *   the failure itself.
   */
  updateChallenge(
    id: string,
    payload: UpdateChallengeRequest,
    options?: RequestOptions,
  ): Observable<Challenge> {
    return this.httpService.put<Challenge>(
      `${this.endpoint}/${id}`,
      withWritableSettings(payload),
      options,
    );
  }

  /**
   * Freezes the publication of a challenge in the engine, which pins its composition with the practical
   * service. Calls POST /engine-challenge/challenges/{id}/publication/freeze.
   *
   * The engine requires this freeze before a practical challenge can be published whenever its
   * publication revision switch is on. When the switch is off, or the challenge is not practical, the
   * route answers a conflict with a code that means "there is nothing to freeze" and the publication
   * goes on as it always did. A freeze that is still being confirmed (202) is asked again with the
   * same operation id, a few times, because the engine replays the stored answer for it.
   *
   * @param id The challenge UUID.
   * @returns completes when the challenge can be published; fails with the engine problem otherwise.
   */
  freezePublication(id: string): Observable<void> {
    const operationId = generateUuidV4();
    return defer(() =>
      this.httpService.post<PublicationFreezeResponse>(
        `${this.endpoint}/${id}/publication/freeze`,
        { operation_id: operationId },
        { context: inlineErrors() },
      ),
    ).pipe(
      map(answer => {
        if (answer?.status === 'FROZEN_PENDING') {
          throw new FreezePendingError();
        }
      }),
      retry({
        count: FREEZE_PENDING_RETRIES,
        delay: (error: unknown) =>
          error instanceof FreezePendingError
            ? timer(FREEZE_PENDING_DELAY_MS)
            : throwError(() => error),
      }),
      catchError((error: unknown) => {
        if (FREEZE_NOT_APPLICABLE_CODES.has(problemCodeOf(error))) return of(undefined);
        const rejection = PublicationFreezeRejectedError.from(error);
        return throwError(() => rejection ?? error);
      }),
    );
  }

  /**
   * Updates the status of a challenge (e.g. ARCHIVED, PUBLISHED, DRAFT).
   * Calls PATCH /engine-challenge/challenges/{id}/estado. Publishing a practical challenge, or one
   * whose type the caller does not know, freezes the publication first (see {@link freezePublication}
   * and {@link publicationNeedsFreeze}).
   *
   * @param id The challenge UUID.
   * @param status The new status (e.g. 'ARCHIVED').
   * @param opening When publishing a challenge with a future opening date: `NOW` opens it right
   *   away (the engine default), `SCHEDULED` keeps it closed until that date.
   * @param options Extra request options for the status change.
   * @param type The type of the challenge, when the caller knows it: a theoretical one is published
   *   without asking for a freeze the engine would refuse.
   * @param waitForBaseline When publishing, wait for a bug-fixing or refactoring baseline still running
   *   instead of failing (#2951). A caller with its own not-ready handling (the course import) passes false.
   */
  updateChallengeStatus(
    id: string,
    status: ChallengeStatus,
    opening?: ChallengeOpeningMode,
    options?: RequestOptions,
    type?: ChallengeType,
    waitForBaseline = true,
  ): Observable<Challenge> {
    const payload: UpdateChallengeStatusRequest = opening ? { status, opening } : { status };
    // Archiving and publishing show their failure inline, so the global toast stays quiet.
    const patch$ = defer(() =>
      this.httpService.patch<Challenge>(`${this.endpoint}/${id}/estado`, payload, {
        context: inlineErrors(),
        ...options,
      }),
    );
    if (status !== 'PUBLISHED' || !publicationNeedsFreeze(type)) return patch$;
    const freeze$ = waitForBaseline
      ? freezeWhenBaselineReady(
          () => this.freezePublication(id),
          this.baselineReader(id),
          { pollMs: BUG_FIX_BASELINE_POLL_MS, timeoutMs: BUG_FIX_BASELINE_TIMEOUT_MS },
          waiting => this.markWaitingBaseline(id, waiting),
        )
      : this.freezePublication(id);
    return freeze$.pipe(switchMap(() => patch$));
  }

  /** Adds or removes a challenge from the ones whose publication waits for their baseline. */
  private markWaitingBaseline(id: string, waiting: boolean): void {
    this.waitingBaselines.update(current => {
      const next = new Set(current);
      if (waiting) next.add(id);
      else next.delete(id);
      return next;
    });
  }

  /**
   * Reads the last baseline run of a practical challenge for one wait. It asks the bug-fixing baseline first; only
   * when the practical service answers that the challenge is not bug fixing does it read the refactoring one, and
   * it keeps that modality for the rest of the wait, so later polls do not repeat a read that fails. Any other
   * failure (no permission, network) is reported as "cannot be told", which only keeps the wait going. The
   * `type` a caller knows (practical or theoretical) does not tell bug fixing from refactoring, so the modality
   * is learned from the first answer.
   * @param id the challenge UUID
   * @returns a reader for one wait: the modality and state of the last run, or null when they cannot be told
   */
  private baselineReader(id: string): () => Observable<PublicationBaselineReading | null> {
    let modality: PublicationBaselineModality = 'BUG_FIXING';
    const read = (
      readAs: PublicationBaselineModality,
    ): Observable<PublicationBaselineReading | null> =>
      // error-toast-exempt: a baseline that cannot be read only keeps the publication waiting.
      this.httpService
        .get<{ status?: unknown } | null>(
          readAs === 'BUG_FIXING' ? bugFixBaselineEndpoint(id) : refactoringBaselineEndpoint(id),
          { context: skipErrorToast() },
        )
        .pipe(
          map(baseline => {
            const value = baseline?.status;
            return typeof value === 'string' && BASELINE_STATUSES.has(value)
              ? { modality: readAs, status: value as PublicationBaselineStatus }
              : null;
          }),
        );
    return () =>
      read(modality).pipe(
        catchError((error: unknown) => {
          if (modality === 'BUG_FIXING' && isNotBugFixing(error)) {
            modality = 'REFACTORING';
            return read(modality);
          }
          return throwError(() => error);
        }),
        catchError(() => of(null)),
      );
  }

  /**
   * Serializes filter options into Angular HttpParams.
   */
  private buildHttpParams(filters?: ChallengeQueryFilters): HttpParams {
    let params = new HttpParams();
    if (!filters) {
      return params;
    }

    if (filters.page !== undefined) {
      params = params.set('page', filters.page);
    }
    if (filters.size !== undefined) {
      params = params.set('size', filters.size);
    }
    if (filters.status && filters.status !== 'ALL') {
      params = params.set('status', filters.status);
    }
    if (filters.type && filters.type !== 'ALL') {
      params = params.set('type', filters.type);
    }
    if (filters.difficulty && filters.difficulty !== 'ALL') {
      params = params.set('difficulty', filters.difficulty);
    }
    if (filters.includeArchived !== undefined) {
      params = params.set('includeArchived', filters.includeArchived);
    }
    const search = filters.search?.trim();
    if (search) {
      params = params.set('search', search);
    }
    if (filters.mandatoryOnly) {
      params = params.set('mandatoryOnly', true);
    }
    if (filters.hasContent !== undefined) {
      params = params.set('hasContent', filters.hasContent);
    }

    return params;
  }
}
