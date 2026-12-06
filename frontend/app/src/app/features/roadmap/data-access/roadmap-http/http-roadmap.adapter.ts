import type {
  RoadmapLayoutDocument,
  VersionedRoadmapLayout,
} from '../../domain/roadmap-layout.models';
import { HttpContext, HttpErrorResponse } from '@angular/common/http';
import { Injectable, inject } from '@angular/core';

import {
  Observable,
  catchError,
  concatMap,
  from,
  map,
  of,
  switchMap,
  tap,
  throwError,
  toArray,
} from 'rxjs';

import { pollUntil } from '../../../../core/http/polling';
import { skipErrorToast } from '../../../../core/http/http-context-tokens';
import {
  HttpGenericService,
  type RequestOptions,
} from '../../../../core/http/http-generic.service';
import { SKIP_ERROR_TOAST } from '../../../../core/interceptors/auth.interceptor';
import { ApiResponse } from '../../../../core/models/api-response.model';
import { ApiError } from '../../../../core/models/problem-details.model';
import {
  Activity,
  type BoundaryText,
  CONTENT_LINK_FAILED,
  Connection,
  CourseMaterials,
  CourseSummary,
  GroupOption,
  type ItemEffect,
  MaterialSection,
  NewActivity,
  NodeAiMode,
  NewSection,
  NodeDetail,
  NodeEditLogEntry,
  NodeRules,
  RuleGroup,
  CatalogRelationType,
  PrerequisiteMode,
  Progress,
  Roadmap,
  RoadmapRelation,
  Section,
  SectionMaterials,
  SectionReadingProgress,
  Student,
  StudentLevel,
  activitiesOf,
  sortOrderOf,
  withSubsections,
} from '../roadmap/roadmap.models';
import type { Biome } from '../roadmap/biomes';
import { flatRule, needsRuleTree, ruleLeaves } from '../../domain/rule-tree';
import {
  RoadmapDataPort,
  type NewTypedRelation,
  type RelationPatch,
  type RoadmapReadOptions,
} from '../roadmap/roadmap-data.port';
import { CATALOG_TO_WIRE_RELATION } from '../roadmap/generic-graph.models';
import type { RoadmapFieldError } from '../roadmap/roadmap-error-message';
import { RoadmapSelection } from '../roadmap/roadmap-selection';
import { BadgeAwardAnnouncer } from '../badges/badge-award-announcer';
import {
  BackendAiUsageRequest,
  BackendAvailabilityRequest,
  BackendContentLinkRequest,
  BackendContentRead,
  BackendCourseMaterials,
  BackendNodeDetail,
  BackendNodeResponse,
  BackendRoadmapResponse,
  BackendSyncJobResponse,
  BackendRulesResponse,
  BackendSectionResponse,
  BackendStudentLevel,
  BackendStudentProgress,
} from './backend-roadmap.dto';
import { CoursesContent, toLinkableMaterials } from './courses-material';
import {
  availabilityOf,
  backendSectionToSection,
  backendCourseMaterialsToCourseMaterials,
  backendNodeDetailToNodeDetail,
  backendLevelToStudentLevel,
  backendNodeToActivity,
  backendProgressToProgress,
  backendRoadmapToRoadmap,
  backendRulesToNodeRules,
  effectiveModeOf,
  toBackendNodeBody,
  toBackendNodePatchBody,
  toBackendRuleTreeBody,
  toBackendSectionRulesBody,
  fromBackendBiome,
  nodePatchFor,
  toBackendSectionBody,
} from './roadmap-mapper';
import type {
  BackendTypedRelationPatch,
  BackendTypedRelationRequest,
  BackendTypedRelationResponse,
} from './backend-graph-view.dto';
import { backendRelationToRoadmapRelation } from './graph-view.mapper';

/**
 * API prefix under `environment.apiUrl`. The gateway routes `/api/{name}/**`
 * without rewriting, so roadmap lives at `/api/roadmap/**` (tech-debt D3
 * tracks the local `/api/roadmap` proxy entry).
 */
const ROADMAP_API_PREFIX = '/roadmap';

/** Courses (`tpi-course`) lives at `/api/course/**`; Roadmap only reads from it (HU-04). */
const COURSES_API_PREFIX = '/course';

/**
 * Error thrown by the HTTP adapter. `code` is the service's own problem+json
 * `code` (e.g. `ROADMAP_COURSES_SECTION_ORDER_INVALID`) or, when the body only
 * carries a gateway `type`, its suffix (e.g. `access-denied`, `route-not-found`),
 * which passes through untouched for the global handler.
 */
export class RoadmapApiError extends Error {
  readonly status: number;
  readonly code: string;
  /** The backend's own `detail` (Spanish), kept apart from the technical `message`. */
  readonly detail?: string;
  /** `code` member of the problem+json (e.g. `VALIDATION_ERROR`, `ROADMAP_NODE_NOT_FOUND`). */
  readonly backendCode?: string;
  /** Contract values used by the central error dictionary. */
  readonly params: Record<string, unknown>;
  /** `errors[]` of a validation problem: which field failed and why. */
  readonly fieldErrors: readonly RoadmapFieldError[];
  /** `trace_id` the backend stamps on the problem, to correlate a failure with its logs. */
  readonly traceId?: string;
  /** Groups to choose from, in the 400 `group.selection-required` (HU-44, T-33.1). */
  readonly availableGroups?: GroupOption[];

  constructor(
    operation: string,
    status: number,
    code: string,
    message: string,
    extra: {
      detail?: string;
      backendCode?: string;
      params?: Record<string, unknown>;
      fieldErrors?: RoadmapFieldError[];
      traceId?: string;
      availableGroups?: GroupOption[];
    } = {},
  ) {
    super(`Roadmap ${operation} failed: ${message}`);
    this.name = 'RoadmapApiError';
    this.status = status;
    this.code = code;
    this.detail = extra.detail;
    this.backendCode = extra.backendCode;
    this.params = extra.params ?? {};
    this.fieldErrors = extra.fieldErrors ?? [];
    this.traceId = extra.traceId;
    this.availableGroups = extra.availableGroups;
  }
}

/**
 * Options of a read that can carry the student's group (T-33.1): the `group_id` when there is one,
 * and `SKIP_ERROR_TOAST` when the screen explains a failure itself. Undefined when neither applies.
 */
function groupRequestOptions(
  groupId: string | undefined,
  quiet: boolean,
): RequestOptions | undefined {
  if (!groupId && !quiet) return undefined;
  return {
    ...(groupId ? { params: { group_id: groupId } } : {}),
    ...(quiet ? { context: new HttpContext().set(SKIP_ERROR_TOAST, true) } : {}),
  };
}

/**
 * Options of a write, and of the reads and the sync whose failure the screen already shows: the
 * store reports a failed write in its own toast, which says what failed, and the sync and the
 * materials show theirs next to the units. The interceptor must not add a second message.
 */
function quietRequest(): RequestOptions {
  return { context: skipErrorToast() };
}

/** The read of the roadmap a write makes first: its failure is the write's failure. */
const QUIET_READ: RoadmapReadOptions = { quiet: true };

/** Polling of the asynchronous sync job: one second, up to five minutes. */
const SYNC_POLL_MS = 1000;
const SYNC_MAX_POLLS = 300;
const SYNC_TIMEOUT_MS = 300_000;

/** Groups of a `group.selection-required` body, in either case the interceptor left them. */
function availableGroupsOf(body: Record<string, unknown> | undefined): GroupOption[] | undefined {
  const raw = body?.['availableGroups'] ?? body?.['available_groups'];
  if (!Array.isArray(raw)) return undefined;
  return raw
    .filter(
      (group): group is { id: string; name: string } =>
        typeof group === 'object' &&
        group !== null &&
        typeof (group as { id?: unknown }).id === 'string' &&
        typeof (group as { name?: unknown }).name === 'string',
    )
    .map(group => ({ id: group.id, name: group.name }));
}

/** Prefix of every gateway problem+json `type` (see the gateway contract skill). */
const PROBLEM_TYPE_PREFIX = 'https://tpi.utn.frc/errors/';

function problemBody(error: unknown):
  | ({
      type?: unknown;
      title?: unknown;
      detail?: unknown;
      code?: unknown;
      errors?: unknown;
      traceId?: unknown;
    } & Record<string, unknown>)
  | undefined {
  // The global auth interceptor turns a problem+json error into `ApiError`, with the body in
  // `problem`: read it there too, or the groups of a 400 never reach the store (T-33.1).
  if (error instanceof ApiError) {
    return error.problem as unknown as Record<string, unknown>;
  }
  if (error instanceof HttpErrorResponse) {
    const body: unknown = error.error;
    if (typeof body === 'object' && body !== null) {
      return body as Record<string, unknown>;
    }
  }
  return undefined;
}

/**
 * `code` of a failed request. The service stamps its own `code` and leaves `type` as
 * `about:blank`; the gateway, instead, only fills `type`, so its slug is used then.
 */
function errorCode(rawType: string, bodyCode: unknown): string {
  if (rawType.startsWith(PROBLEM_TYPE_PREFIX)) {
    return rawType.slice(PROBLEM_TYPE_PREFIX.length);
  }
  if (typeof bodyCode === 'string' && bodyCode.length > 0) {
    return bodyCode;
  }
  return rawType || 'unknown';
}

/** `forcedCode` marks a partial failure; the original code remains available for recovery copy. */
export function toRoadmapApiError(
  operation: string,
  error: unknown,
  forcedCode?: string,
): RoadmapApiError {
  const body = problemBody(error);
  const status =
    error instanceof HttpErrorResponse
      ? error.status
      : typeof body?.['status'] === 'number'
        ? body['status']
        : 0;
  const rawType = typeof body?.type === 'string' ? body.type : '';
  const code = forcedCode ?? errorCode(rawType, body?.code);
  // The interceptor camelCases every response and error body, so the service's `trace_id`
  // reaches this adapter as `traceId`.
  const traceId = typeof body?.traceId === 'string' ? body.traceId : undefined;
  const message = 'The roadmap request could not be completed';
  return new RoadmapApiError(operation, status, code, message, {
    // Keep structured diagnostics, never arbitrary transport or server text.
    backendCode:
      typeof body?.code === 'string'
        ? body.code
        : forcedCode
          ? errorCode(rawType, undefined)
          : undefined,
    params:
      typeof body?.['params'] === 'object' &&
      body['params'] !== null &&
      !Array.isArray(body['params'])
        ? (body['params'] as Record<string, unknown>)
        : {},
    fieldErrors: fieldErrorsOf(body?.errors),
    traceId,
    availableGroups: availableGroupsOf(body),
  });
}

/** Reads the `errors[]` of a validation problem, skipping anything that is not a field error. */
function fieldErrorsOf(raw: unknown): RoadmapFieldError[] {
  if (!Array.isArray(raw)) return [];
  return raw.flatMap((item: unknown): RoadmapFieldError[] => {
    if (typeof item !== 'object' || item === null) return [];
    const { field, code, params } = item as { field?: unknown; code?: unknown; params?: unknown };
    if (typeof field !== 'string' || typeof code !== 'string') return [];
    const safeParams =
      typeof params === 'object' && params !== null ? (params as Record<string, unknown>) : {};
    return [{ field, code, params: safeParams }];
  });
}

/**
 * HTTP implementation of `RoadmapDataPort` against `tpi-roadmap`.
 * Registered by the production providers in `roadmap.providers.ts`. In-memory data is limited
 * to explicitly configured tests/demos. Name translation lives in `roadmap-mapper.ts`.
 */
@Injectable()
export class HttpRoadmapAdapter extends RoadmapDataPort {
  loadLayout(id: string): Observable<VersionedRoadmapLayout | null> {
    return this.http
      .getResponse<RoadmapLayoutDocument>(
        `${ROADMAP_API_PREFIX}/roadmaps/${encodeURIComponent(id)}/layout`,
        {
          context: new HttpContext().set(SKIP_ERROR_TOAST, true),
        },
      )
      .pipe(
        map(response => {
          const etag = response.headers.get('ETag');
          if (!response.body || !etag) throw new Error('Layout response lacks body or ETag');
          return { document: response.body, etag };
        }),
        catchError((error: unknown) =>
          error && typeof error === 'object' && 'status' in error && error.status === 404
            ? of(null)
            : throwError(() => error),
        ),
      );
  }

  saveLayout(
    id: string,
    document: RoadmapLayoutDocument,
    etag: string,
  ): Observable<VersionedRoadmapLayout> {
    return this.http
      .putResponse<RoadmapLayoutDocument>(
        `${ROADMAP_API_PREFIX}/roadmaps/${encodeURIComponent(id)}/layout`,
        document,
        {
          headers: { 'If-Match': etag },
          context: new HttpContext().set(SKIP_ERROR_TOAST, true),
        },
      )
      .pipe(
        map(response => {
          const next = response.headers.get('ETag');
          if (!response.body || !next) throw new Error('Layout response lacks body or ETag');
          return { document: response.body, etag: next };
        }),
      );
  }

  resetLayout(id: string, etag: string): Observable<void> {
    return this.http.delete<void>(
      `${ROADMAP_API_PREFIX}/roadmaps/${encodeURIComponent(id)}/layout`,
      {
        headers: { 'If-Match': etag },
        context: new HttpContext().set(SKIP_ERROR_TOAST, true),
      },
    );
  }

  private readonly http = inject(HttpGenericService);
  private readonly selection = inject(RoadmapSelection, { optional: true });
  private readonly badgeAwards = inject(BadgeAwardAnnouncer);

  /**
   * Real id of each course's roadmap, as `GET /roadmaps/{id}` and `GET /courses/{id}` answer it.
   * Typed relations are roadmap-scoped (`/roadmaps/{roadmapId}/relations`) while the port works by
   * course, so the adapter remembers the id of the roadmap it last read for that course.
   */
  private readonly roadmapIds = new Map<string, string>();

  /**
   * Path of the roadmap a course-scoped call works on: the one picked for the teacher map
   * (`GET /roadmaps/{id}`, T-57.3) when it belongs to this course, else the primary one
   * (`GET /courses/{id}`). Every mutation that re-reads the roadmap goes through `getRoadmap`.
   */
  private roadmapPath(courseCohortId: string): string {
    const roadmapId = this.selection?.roadmapIdFor(courseCohortId);
    return roadmapId
      ? `${ROADMAP_API_PREFIX}/roadmaps/${roadmapId}`
      : `${ROADMAP_API_PREFIX}/courses/${courseCohortId}`;
  }

  /**
   * Id of the roadmap the typed-relation endpoints are scoped to: the one last read for this
   * course, or the one the teacher picked. Null before the roadmap was ever read, so the caller
   * answers 404 instead of inventing a path.
   */
  private roadmapIdOf(courseCohortId: string): string | null {
    // The selection is what the page is showing: a recently switched roadmap must win over the
    // id cached by the last read, or the write lands on the roadmap the teacher just left.
    return (
      this.selection?.roadmapIdFor(courseCohortId) ?? this.roadmapIds.get(courseCohortId) ?? null
    );
  }

  /**
   * Catches HTTP failures and rethrows them as `RoadmapApiError`. An error an inner step already
   * translated goes through as it is, so its status and code are not lost.
   */
  private fail<T>(operation: string): (source: Observable<T>) => Observable<T> {
    return (source: Observable<T>): Observable<T> =>
      source.pipe(
        catchError((error: unknown) =>
          throwError(() =>
            error instanceof RoadmapApiError ? error : toRoadmapApiError(operation, error),
          ),
        ),
      );
  }

  override syncSections(courseCohortId: string): Observable<Roadmap> {
    // The sync is queued: the POST answers 202 with a job and the client polls it. A Gateway
    // timeout can no longer cut the work, and the unit sync does not block the response.
    return this.http
      .post<ApiResponse<BackendSyncJobResponse>>(
        `${ROADMAP_API_PREFIX}/courses/${courseCohortId}/sections/sync`,
        {},
        // The course status shows a failed sync above the units, with a retry.
        quietRequest(),
      )
      .pipe(
        map((response: ApiResponse<BackendSyncJobResponse>) => response.data),
        switchMap((job: BackendSyncJobResponse) => this.awaitSyncJob(courseCohortId, job)),
        switchMap(() => this.getRoadmap(courseCohortId, undefined, QUIET_READ)),
        this.fail('syncSections'),
      );
  }

  /**
   * Polls the sync job until it reaches a terminal state. `DONE` lets the caller read the roadmap;
   * `FAILED` becomes a `RoadmapApiError` with the job's status and code, so the store explains it
   * exactly like a synchronous failure.
   */
  private awaitSyncJob(
    courseCohortId: string,
    job: BackendSyncJobResponse,
  ): Observable<BackendSyncJobResponse> {
    if (job.status === 'FAILED') return this.failedSyncJob(job);
    if (job.status === 'DONE') return of(job);
    return pollUntil(
      () =>
        this.http
          .get<ApiResponse<BackendSyncJobResponse>>(
            `${ROADMAP_API_PREFIX}/courses/${courseCohortId}/sections/sync/${job.id}`,
            quietRequest(),
          )
          .pipe(map((response: ApiResponse<BackendSyncJobResponse>) => response.data)),
      (current: BackendSyncJobResponse) =>
        current.status === 'QUEUED' || current.status === 'RUNNING',
      {
        intervalMs: SYNC_POLL_MS,
        maxPolls: SYNC_MAX_POLLS,
        timeoutMs: SYNC_TIMEOUT_MS,
        timeoutValue: () => job,
      },
    ).pipe(
      switchMap((current: BackendSyncJobResponse) =>
        current.status === 'DONE' ? of(current) : this.failedSyncJob(current, true),
      ),
    );
  }

  /** A failed (or abandoned) job as the same error type the HTTP failures use. */
  private failedSyncJob(
    job: BackendSyncJobResponse,
    timedOut = false,
  ): Observable<BackendSyncJobResponse> {
    if (timedOut && (job.status === 'QUEUED' || job.status === 'RUNNING')) {
      return throwError(
        () =>
          new RoadmapApiError(
            'syncSections',
            504,
            'SYNC_TIMEOUT',
            'The roadmap request could not be completed',
            {},
          ),
      );
    }
    return throwError(
      () =>
        new RoadmapApiError(
          'syncSections',
          job.lastErrorStatus ?? 500,
          job.lastErrorCode ?? 'INTERNAL_ERROR',
          'The roadmap request could not be completed',
          {},
        ),
    );
  }

  override getRoadmap(
    courseCohortId: string,
    groupId?: string,
    options?: RoadmapReadOptions,
  ): Observable<Roadmap> {
    return this.http
      .get<ApiResponse<BackendRoadmapResponse>>(
        this.roadmapPath(courseCohortId),
        groupRequestOptions(groupId, options?.quiet === true),
      )
      .pipe(
        map((response: ApiResponse<BackendRoadmapResponse>) => {
          // Typed relations are roadmap-scoped: remember the id of the roadmap just read.
          this.roadmapIds.set(courseCohortId, response.data.id);
          return backendRoadmapToRoadmap(courseCohortId, response.data);
        }),
        this.fail('getRoadmap'),
      );
  }

  override addSection(
    courseCohortId: string,
    dto: NewSection,
    sortOrder?: number,
  ): Observable<Section> {
    return this.getRoadmap(courseCohortId, undefined, QUIET_READ).pipe(
      // The backend creates the roadmap on the first section (GraphService.createSection):
      // a course with none yet 404s here, and that means 0 existing sections, not a failure.
      catchError((error: unknown) =>
        error instanceof RoadmapApiError && error.status === 404
          ? of({ sections: [] } as Pick<Roadmap, 'sections'>)
          : throwError(() => error),
      ),
      switchMap(roadmap =>
        this.http.post<ApiResponse<BackendSectionResponse>>(
          `${this.roadmapPath(courseCohortId)}/sections`,
          toBackendSectionBody(
            dto.name,
            sortOrder ?? roadmap.sections.length + 1,
            dto.biome,
            {},
            dto.parentSectionId,
          ),
          quietRequest(),
        ),
      ),
      // POST /sections returns the created section itself, not the whole roadmap.
      map((response: ApiResponse<BackendSectionResponse>) => {
        const created = response.data;
        return {
          id: created.id,
          name: created.name,
          xpThreshold: dto.xpThreshold,
          order: created.sortOrder,
          activities: created.nodes.map(backendNodeToActivity),
          // What the backend stored, not what was asked: it is what every student will see
          biome: fromBackendBiome(created.biome),
          ...availabilityOf(created),
          ...(created.parentSectionId ? { parentSectionId: created.parentSectionId } : {}),
        };
      }),
      this.fail('addSection'),
    );
  }

  override updateSection(
    courseCohortId: string,
    sectionId: string,
    dto: NewSection,
  ): Observable<Section> {
    return this.getRoadmap(courseCohortId, undefined, QUIET_READ).pipe(
      switchMap((roadmap: Roadmap) => {
        // A zone at any depth is edited the same way as a unit (HU-58)
        const current = withSubsections(roadmap.sections).find(
          (section: Section) => section.id === sectionId,
        );
        if (!current) {
          return throwError(
            () => new RoadmapApiError('updateSection', 404, 'section.not-found', sectionId),
          );
        }
        return this.http.put<ApiResponse<BackendSectionResponse>>(
          `${ROADMAP_API_PREFIX}/sections/${sectionId}`,
          // Full replacement: without a biome in the edit, keep the one it has
          toBackendSectionBody(dto.name, current.order, dto.biome ?? current.biome, current),
          quietRequest(),
        );
      }),
      // PUT /sections/{id} returns the updated section itself, not the whole roadmap.
      map((response: ApiResponse<BackendSectionResponse>) => {
        const saved = response.data;
        return {
          id: saved.id,
          name: saved.name,
          xpThreshold: dto.xpThreshold,
          order: saved.sortOrder,
          activities: saved.nodes.map(backendNodeToActivity),
          biome: fromBackendBiome(saved.biome),
          ...availabilityOf(saved),
          ...(saved.parentSectionId ? { parentSectionId: saved.parentSectionId } : {}),
        };
      }),
      this.fail('updateSection'),
    );
  }

  override updateSectionVisibility(
    _courseCohortId: string,
    sectionId: string,
    isVisible: boolean,
  ): Observable<Section> {
    return this.http
      .patch<ApiResponse<BackendSectionResponse>>(
        `${ROADMAP_API_PREFIX}/sections/${sectionId}`,
        { isVisible },
        quietRequest(),
      )
      .pipe(
        map((response: ApiResponse<BackendSectionResponse>) =>
          backendSectionToSection(response.data),
        ),
        this.fail('updateSectionVisibility'),
      );
  }

  override removeSection(courseCohortId: string, sectionId: string): Observable<void> {
    void courseCohortId;
    return this.http
      .delete<void>(`${ROADMAP_API_PREFIX}/sections/${sectionId}`, quietRequest())
      .pipe(this.fail('removeSection'));
  }

  override moveSection(
    courseCohortId: string,
    sectionId: string,
    direction: 'up' | 'down',
  ): Observable<void> {
    return this.getRoadmap(courseCohortId, undefined, QUIET_READ).pipe(
      switchMap((roadmap: Roadmap) => {
        const allSections = withSubsections(roadmap.sections);
        const currentSection = allSections.find(section => section.id === sectionId);
        const siblings = currentSection?.parentSectionId
          ? (allSections.find(section => section.id === currentSection.parentSectionId)
              ?.subsections ?? [])
          : roadmap.sections;
        const ordered = [...siblings].sort((a: Section, b: Section) => a.order - b.order);
        const index = ordered.findIndex((section: Section) => section.id === sectionId);
        const neighbor = direction === 'up' ? ordered[index - 1] : ordered[index + 1];
        if (index < 0 || !neighbor) {
          return throwError(
            () => new RoadmapApiError('moveSection', 400, 'section.cannot-move', sectionId),
          );
        }
        const current = ordered[index];
        return this.http
          .put<ApiResponse<BackendSectionResponse>>(
            `${ROADMAP_API_PREFIX}/sections/${sectionId}`,
            // A move is a PUT too (full replacement): send the biome so it is not lost
            toBackendSectionBody(current.name, neighbor.order, current.biome, current),
            quietRequest(),
          )
          .pipe(map((): void => undefined));
      }),
      this.fail('moveSection'),
    );
  }

  override reorderSections(courseCohortId: string, orderedIds: string[]): Observable<void> {
    return this.getRoadmap(courseCohortId, undefined, QUIET_READ).pipe(
      switchMap((roadmap: Roadmap) => {
        const allSections = withSubsections(roadmap.sections);
        const first = allSections.find(section => section.id === orderedIds[0]);
        if (first?.parentSectionId) {
          const parent = allSections.find(section => section.id === first.parentSectionId);
          const siblings = [...(parent?.subsections ?? [])].sort((a, b) => a.order - b.order);
          if (
            siblings.length !== orderedIds.length ||
            orderedIds.some(id => !siblings.some(section => section.id === id))
          ) {
            return throwError(
              () =>
                new RoadmapApiError(
                  'reorderSections',
                  400,
                  'section.cannot-move',
                  'Invalid siblings',
                ),
            );
          }
          const index = orderedIds.findIndex((id, position) => siblings[position]?.id !== id);
          if (index < 0) return of(void 0);
          const moved = siblings.find(section => section.id === orderedIds[index]);
          if (!moved) return of(void 0);
          return this.http
            .patch<ApiResponse<BackendSectionResponse>>(
              `${ROADMAP_API_PREFIX}/sections/${moved.id}`,
              { sortOrder: siblings[index].order },
              quietRequest(),
            )
            .pipe(map((): void => undefined));
        }
        const rootSiblings = [...roadmap.sections].sort((a, b) => a.order - b.order);
        const changed = orderedIds.filter((id, index) => rootSiblings[index]?.id !== id);
        if (orderedIds.length === rootSiblings.length && changed.length === 2) {
          const index = orderedIds.findIndex((id, position) => rootSiblings[position]?.id !== id);
          const moved = rootSiblings.find(section => section.id === orderedIds[index]);
          if (moved && rootSiblings.some(section => section.id === changed[1])) {
            return this.http
              .patch<ApiResponse<BackendSectionResponse>>(
                `${ROADMAP_API_PREFIX}/sections/${moved.id}`,
                { sortOrder: rootSiblings[index].order },
                quietRequest(),
              )
              .pipe(map((): void => undefined));
          }
        }
        const sectionsById = new Map(roadmap.sections.map(s => [s.id, s]));
        const updates: { id: string; name: string; newOrder: number; biome?: Biome }[] = [];
        orderedIds.forEach((id, index) => {
          const section = sectionsById.get(id);
          const newOrder = index + 1;
          if (section && section.order !== newOrder) {
            updates.push({
              id: section.id,
              name: section.name,
              newOrder,
              biome: section.biome,
            });
          }
        });
        if (updates.length === 0) return of(void 0);
        return from(updates).pipe(
          concatMap(update =>
            this.http.put<ApiResponse<BackendSectionResponse>>(
              `${ROADMAP_API_PREFIX}/sections/${update.id}`,
              toBackendSectionBody(update.name, update.newOrder, update.biome),
              quietRequest(),
            ),
          ),
          toArray(),
          map((): void => undefined),
        );
      }),
      this.fail('reorderSections'),
    );
  }

  override addActivity(
    courseCohortId: string,
    sectionId: string,
    dto: NewActivity,
    sortOrder?: number,
    rule?: RuleGroup,
  ): Observable<Activity> {
    const linksContent = dto.type === 'theory' && !!dto.contentId;
    // The roadmap refuses an available CONTENT node without material (409
    // ROADMAP_CONTENT_REQUIRED), and the material is linked only after the node exists. So the
    // node is created not startable and enabled once its material is linked.
    const enableAfterLink = linksContent && dto.available !== false;
    const initialAvailable = enableAfterLink ? false : dto.available;
    return this.getRoadmap(courseCohortId, undefined, QUIET_READ).pipe(
      switchMap((roadmap: Roadmap) => {
        // A unit or one of its subsections (HU-58)
        const section = withSubsections(roadmap.sections).find(
          (entry: Section) => entry.id === sectionId,
        );
        if (!section) {
          return throwError(
            () => new RoadmapApiError('addActivity', 404, 'section.not-found', sectionId),
          );
        }
        return this.http.post<ApiResponse<BackendNodeResponse>>(
          `${ROADMAP_API_PREFIX}/sections/${sectionId}/nodes`,
          {
            ...toBackendNodeBody(dto, sortOrder ?? section.activities.length + 1),
            ...(rule ? toBackendRuleTreeBody(rule) : {}),
            // Read only on the create, in the same transaction as the rule: a node that has to
            // wait is never startable, not even between two requests.
            ...(initialAvailable !== undefined ? { available: initialAvailable } : {}),
          },
          quietRequest(),
        );
      }),
      // POST /nodes returns the created node itself, not the whole roadmap.
      map((response: ApiResponse<BackendNodeResponse>) => ({
        ...backendNodeToActivity(response.data),
        sectionId: response.data.sectionId ?? sectionId,
      })),
      // The material travels on its own endpoint (HU-04), once the node exists.
      switchMap((created: Activity) => {
        if (!(created.type === 'theory' && dto.contentId)) {
          return of(created);
        }
        return this.linkContent(created.id, dto.contentId).pipe(
          map(linked => ({ ...linked, sectionId: created.sectionId })),
          // Enabled only after its material is linked (see enableAfterLink above).
          switchMap(linked =>
            enableAfterLink
              ? this.enableLinkedNode(created.id).pipe(
                  map(enabled => ({ ...enabled, sectionId: created.sectionId })),
                )
              : of(linked),
          ),
          catchError((error: unknown) =>
            throwError(() =>
              Object.assign(error instanceof Error ? error : new Error('Content link failed'), {
                createdActivity: created,
              }),
            ),
          ),
        );
      }),
      this.fail('addActivity'),
    );
  }

  override cloneChallengeActivity(
    destinationCohortId: string,
    sectionId: string,
    sourceCohortId: string,
    sourceNodeId: string,
    dto: NewActivity,
    sortOrder?: number,
  ): Observable<Activity> {
    return this.getRoadmap(destinationCohortId, undefined, QUIET_READ).pipe(
      switchMap((roadmap: Roadmap) => {
        const section = withSubsections(roadmap.sections).find(entry => entry.id === sectionId);
        if (!section) {
          return throwError(
            () =>
              new RoadmapApiError('cloneChallengeActivity', 404, 'section.not-found', sectionId),
          );
        }
        return this.http.post<ApiResponse<BackendNodeResponse>>(
          `${ROADMAP_API_PREFIX}/sections/${sectionId}/nodes/clone`,
          {
            source_course_id: sourceCohortId,
            source_node_id: sourceNodeId,
            node: toBackendNodeBody(dto, sortOrder ?? section.activities.length + 1),
          },
          quietRequest(),
        );
      }),
      map((response: ApiResponse<BackendNodeResponse>) => ({
        ...backendNodeToActivity(response.data),
        sectionId: response.data.sectionId ?? sectionId,
      })),
      this.fail('cloneChallengeActivity'),
    );
  }

  override updateBoundaryText(
    courseCohortId: string,
    sectionId: string,
    activityId: string,
    text: BoundaryText,
  ): Observable<Activity> {
    void courseCohortId;
    void sectionId;
    return this.http
      .patch<ApiResponse<BackendNodeResponse>>(
        `${ROADMAP_API_PREFIX}/nodes/${activityId}`,
        toBackendNodePatchBody({ name: text.name, description: text.description }),
        quietRequest(),
      )
      .pipe(
        map((response: ApiResponse<BackendNodeResponse>) => backendNodeToActivity(response.data)),
        this.fail('updateBoundaryText'),
      );
  }

  override restoreBoundaries(courseCohortId: string, sectionId: string): Observable<Activity[]> {
    void courseCohortId;
    return this.http
      .post<ApiResponse<BackendNodeResponse[]>>(
        `${ROADMAP_API_PREFIX}/sections/${sectionId}/boundaries`,
        {},
        quietRequest(),
      )
      .pipe(
        map((response: ApiResponse<BackendNodeResponse[]>) =>
          (response.data ?? []).map(backendNodeToActivity),
        ),
        this.fail('restoreBoundaries'),
      );
  }

  override updateActivity(
    courseCohortId: string,
    sectionId: string,
    activityId: string,
    dto: NewActivity,
  ): Observable<Activity> {
    void sectionId;
    // Material linked before the edit, to call the content endpoint only when it changes (HU-04).
    let previousContentId: string | undefined;
    return this.getRoadmap(courseCohortId, undefined, QUIET_READ).pipe(
      switchMap((roadmap: Roadmap) => {
        const activities = activitiesOf(roadmap.sections);
        const index = activities.findIndex((activity: Activity) => activity.id === activityId);
        const current = activities[index];
        if (index < 0 || !current) {
          return throwError(
            () => new RoadmapApiError('updateActivity', 404, 'node.not-found', activityId),
          );
        }
        previousContentId = current.contentId;
        // The window and the challenge limits are only writable as a whole (`replaceBoundaries`):
        // the full PUT replaces the node, and a side the edit does not carry is «sin límite».
        // Every other edit is a PATCH with just the fields that changed, which leaves them alone.
        if (dto.replaceBoundaries) {
          return this.http
            .put<ApiResponse<BackendNodeResponse>>(
              `${ROADMAP_API_PREFIX}/nodes/${activityId}`,
              toBackendNodeBody(
                {
                  ...dto,
                  livesPolicy: dto.livesPolicy ?? current.livesPolicy,
                  // Everything replaced travels as the edit says it: a missing challenge, icon,
                  // window or limit is what the full contract reads as «cleared».
                  positionX: dto.positionX ?? current.positionX,
                  positionY: dto.positionY ?? current.positionY,
                  biome: dto.biome ?? current.biome,
                },
                sortOrderOf(current, index),
              ),
              quietRequest(),
            )
            .pipe(
              map((response: ApiResponse<BackendNodeResponse>) =>
                backendNodeToActivity(response.data),
              ),
            );
        }
        const patch = nodePatchFor(dto, current);
        if (Object.keys(patch).length === 0) return of(current);
        return this.http
          .patch<ApiResponse<BackendNodeResponse>>(
            `${ROADMAP_API_PREFIX}/nodes/${activityId}`,
            toBackendNodePatchBody(patch),
            quietRequest(),
          )
          .pipe(
            map((response: ApiResponse<BackendNodeResponse>) =>
              backendNodeToActivity(response.data),
            ),
          );
      }),
      switchMap((saved: Activity) => {
        const contentId = dto.contentId;
        const changed = contentId !== undefined && (contentId ?? undefined) !== previousContentId;
        return saved.type === 'theory' && changed
          ? this.linkContent(saved.id, contentId)
          : of(saved);
      }),
      this.fail('updateActivity'),
    );
  }

  /**
   * Links a content node to a Courses material, or unlinks it with null (HU-04) — mirrors
   * PATCH /nodes/{nodeId}/content. The backend rejects a material that is not published in the
   * Courses section of the unit. It runs once the node is saved, so a failure here is reported
   * with `CONTENT_LINK_FAILED`: the caller must not treat it as "nothing was saved".
   */
  private linkContent(nodeId: string, contentId: string | null): Observable<Activity> {
    const body: BackendContentLinkRequest = { contentId };
    return this.http
      .patch<ApiResponse<BackendNodeResponse>>(
        `${ROADMAP_API_PREFIX}/nodes/${nodeId}/content`,
        body,
        quietRequest(),
      )
      .pipe(
        map((response: ApiResponse<BackendNodeResponse>) => backendNodeToActivity(response.data)),
        catchError((error: unknown) =>
          throwError(() => toRoadmapApiError('linkContent', error, CONTENT_LINK_FAILED)),
        ),
      );
  }

  /**
   * Makes a content node available once its material is linked — mirrors
   * PATCH /nodes/{nodeId}/availability with `available: true`. The node is already saved, so a
   * failure here is reported with `CONTENT_LINK_FAILED` like the link itself. `updateAvailability`
   * is not reused: its `fail()` handler would wrap the error a second time.
   */
  private enableLinkedNode(nodeId: string): Observable<Activity> {
    const body: BackendAvailabilityRequest = { available: true };
    return this.http
      .patch<ApiResponse<BackendNodeResponse>>(
        `${ROADMAP_API_PREFIX}/nodes/${nodeId}/availability`,
        body,
        quietRequest(),
      )
      .pipe(
        map((response: ApiResponse<BackendNodeResponse>) => backendNodeToActivity(response.data)),
        catchError((error: unknown) =>
          throwError(() => toRoadmapApiError('updateAvailability', error, CONTENT_LINK_FAILED)),
        ),
      );
  }

  override removeActivity(
    courseCohortId: string,
    sectionId: string,
    activityId: string,
  ): Observable<void> {
    void courseCohortId;
    void sectionId;
    return this.http
      .delete<void>(`${ROADMAP_API_PREFIX}/nodes/${activityId}`, quietRequest())
      .pipe(this.fail('removeActivity'));
  }

  override moveActivity(
    courseCohortId: string,
    sectionId: string,
    activityId: string,
    direction: 'up' | 'down',
  ): Observable<void> {
    return this.getRoadmap(courseCohortId, undefined, QUIET_READ).pipe(
      switchMap((roadmap: Roadmap) => {
        // Only the node's own unit takes part: `sortOrder` is per unit, so resolving the node in a
        // global list would target the order of a node of another unit and make the move jump.
        const section = withSubsections(roadmap.sections).find((s: Section) => s.id === sectionId);
        const siblings = section?.activities ?? [];
        const index = siblings.findIndex((activity: Activity) => activity.id === activityId);
        const neighborIndex = direction === 'up' ? index - 1 : index + 1;
        const neighbor = siblings[neighborIndex];
        if (index < 0 || !neighbor) {
          return throwError(
            () => new RoadmapApiError('moveActivity', 400, 'node.cannot-move', activityId),
          );
        }
        // T-41.1: PATCH parcial con solo sortOrder — no toca livesPolicy. The target is the
        // neighbor's own order (1-based, may have gaps after a delete), so the move lands exactly
        // one step even when the sibling orders are not contiguous.
        const from = sortOrderOf(siblings[index], index);
        const targetOrder = sortOrderOf(neighbor, neighborIndex);
        const to =
          direction === 'up'
            ? from > targetOrder
              ? targetOrder
              : targetOrder - 1
            : from > targetOrder
              ? targetOrder + 1
              : targetOrder;
        if (to === from || to < 1) return of(undefined);
        return this.http
          .patch<ApiResponse<BackendNodeResponse>>(
            `${ROADMAP_API_PREFIX}/nodes/${activityId}`,
            toBackendNodePatchBody({ sortOrder: to }),
            quietRequest(),
          )
          .pipe(map((): void => undefined));
      }),
      this.fail('moveActivity'),
    );
  }

  /**
   * Moves a node next to another one of its unit, before or after it (PATCH /nodes/{id} with
   * `sort_order`). The backend shifts the siblings; the target node's own `sort_order` is used, so
   * it works even when it has gaps after a delete.
   */
  override reorderActivity(
    courseCohortId: string,
    sectionId: string,
    activityId: string,
    targetActivityId: string,
    before: boolean,
  ): Observable<void> {
    return this.getRoadmap(courseCohortId, undefined, QUIET_READ).pipe(
      switchMap((roadmap: Roadmap) => {
        const section = withSubsections(roadmap.sections).find((s: Section) => s.id === sectionId);
        const activities = section ? section.activities : activitiesOf(roadmap.sections);
        const draggedIndex = activities.findIndex((a: Activity) => a.id === activityId);
        const targetIndex = activities.findIndex((a: Activity) => a.id === targetActivityId);
        const dragged = activities[draggedIndex];
        const target = activities[targetIndex];
        if (!dragged || !target) {
          return throwError(
            () => new RoadmapApiError('reorderActivity', 404, 'node.not-found', activityId),
          );
        }
        const from = sortOrderOf(dragged, draggedIndex);
        const targetOrder = sortOrderOf(target, targetIndex);
        const to = before
          ? from > targetOrder
            ? targetOrder
            : targetOrder - 1
          : from > targetOrder
            ? targetOrder + 1
            : targetOrder;
        if (to === from || to < 1) return of(undefined);
        return this.http
          .patch<ApiResponse<BackendNodeResponse>>(
            `${ROADMAP_API_PREFIX}/nodes/${activityId}`,
            toBackendNodePatchBody({ sortOrder: to }),
            quietRequest(),
          )
          .pipe(map((): void => undefined));
      }),
      this.fail('reorderActivity'),
    );
  }

  /**
   * Exchanges the place of two siblings: two PATCH /nodes/{id} with the `sort_order` of the other
   * one. The rest of the unit keeps its order, which is what dropping a node on a sibling means.
   */
  override swapActivityOrder(
    courseCohortId: string,
    sectionId: string,
    firstActivityId: string,
    secondActivityId: string,
  ): Observable<void> {
    return this.getRoadmap(courseCohortId, undefined, QUIET_READ).pipe(
      switchMap((roadmap: Roadmap) => {
        const section = withSubsections(roadmap.sections).find((s: Section) => s.id === sectionId);
        const activities = section?.activities ?? [];
        const firstIndex = activities.findIndex((a: Activity) => a.id === firstActivityId);
        const secondIndex = activities.findIndex((a: Activity) => a.id === secondActivityId);
        const first = activities[firstIndex];
        const second = activities[secondIndex];
        if (!first || !second || firstIndex === secondIndex) {
          return throwError(
            () => new RoadmapApiError('swapActivityOrder', 404, 'node.not-found', firstActivityId),
          );
        }
        const firstOrder = sortOrderOf(first, firstIndex);
        const secondOrder = sortOrderOf(second, secondIndex);
        if (firstOrder === secondOrder) return of(undefined);
        return this.http
          .patch<ApiResponse<BackendNodeResponse>>(
            `${ROADMAP_API_PREFIX}/nodes/${firstActivityId}`,
            toBackendNodePatchBody({ sortOrder: secondOrder }),
            quietRequest(),
          )
          .pipe(
            switchMap(() =>
              this.http.patch<ApiResponse<BackendNodeResponse>>(
                `${ROADMAP_API_PREFIX}/nodes/${secondActivityId}`,
                toBackendNodePatchBody({ sortOrder: firstOrder }),
                quietRequest(),
              ),
            ),
            map((): void => undefined),
          );
      }),
      this.fail('swapActivityOrder'),
    );
  }

  /**
   * Moves a node to another unit — mirrors PATCH /nodes/{id}/section with `section_id` (added by
   * the backend). The node is appended at the end of the destination unit.
   */
  override moveActivityToSection(
    courseCohortId: string,
    activityId: string,
    sectionId: string,
  ): Observable<void> {
    void courseCohortId;
    return this.http
      .patch<ApiResponse<BackendNodeResponse>>(
        `${ROADMAP_API_PREFIX}/nodes/${activityId}/section`,
        { sectionId },
        quietRequest(),
      )
      .pipe(
        map((): void => undefined),
        this.fail('moveActivityToSection'),
      );
  }

  /**
   * Marks a node available or not (T-41.3) — mirrors PATCH /nodes/{nodeId}/availability.
   */
  override updateAvailability(
    courseCohortId: string,
    nodeId: string,
    available: boolean,
  ): Observable<Activity> {
    void courseCohortId;
    const body: BackendAvailabilityRequest = { available };
    return this.http
      .patch<ApiResponse<BackendNodeResponse>>(
        `${ROADMAP_API_PREFIX}/nodes/${nodeId}/availability`,
        body,
        quietRequest(),
      )
      .pipe(
        map((response: ApiResponse<BackendNodeResponse>) => backendNodeToActivity(response.data)),
        this.fail('updateAvailability'),
      );
  }

  /**
   * Turns the platform AI on or off for one node — mirrors PATCH /nodes/{nodeId}/ai. The body key
   * becomes `uses_ai` on the wire through the case converter.
   */
  override updateAiUsage(
    courseCohortId: string,
    nodeId: string,
    usesAi: boolean | null,
    mode?: NodeAiMode,
  ): Observable<Activity> {
    void courseCohortId;
    const body: BackendAiUsageRequest = {
      usesAi,
      aiMode: usesAi ? (mode?.aiMode ?? null) : null,
      agentLevel: usesAi && mode?.aiMode === 'AGENT' ? (mode.agentLevel ?? null) : null,
    };
    return this.http
      .patch<ApiResponse<BackendNodeResponse>>(
        `${ROADMAP_API_PREFIX}/nodes/${nodeId}/ai`,
        body,
        quietRequest(),
      )
      .pipe(
        map((response: ApiResponse<BackendNodeResponse>) => backendNodeToActivity(response.data)),
        this.fail('updateAiUsage'),
      );
  }

  override updateItemEffects(
    courseCohortId: string,
    nodeId: string,
    effects: readonly ItemEffect[] | null,
  ): Observable<Activity> {
    void courseCohortId;
    // The case converter turns this key into `allowed_item_effects` on the wire.
    return this.http
      .patch<ApiResponse<BackendNodeResponse>>(
        `${ROADMAP_API_PREFIX}/nodes/${nodeId}/allowed-item-effects`,
        { allowedItemEffects: effects === null ? null : [...effects] },
        quietRequest(),
      )
      .pipe(
        map((response: ApiResponse<BackendNodeResponse>) => backendNodeToActivity(response.data)),
        this.fail('updateItemEffects'),
      );
  }

  /**
   * HU-04, T-04.3: reads from Courses the files each unit or subsection can link to its content
   * nodes. A section the backend links to Courses (`courseSectionId`, HU-58) is paired by that id;
   * else a unit is paired by name with the sections of the cohort. Then one call per paired
   * section lists its content. Answers are bare Courses payloads, not `ApiResponse`.
   */
  override listSectionMaterials(
    courseCohortId: string,
    sections: MaterialSection[],
  ): Observable<Record<string, SectionMaterials>> {
    const cohortUrl = `${COURSES_API_PREFIX}/course-cohorts/${courseCohortId}`;
    // The editor shows a failure next to the material selector, with a retry.
    return this.http
      .get<CoursesContent[]>(`${cohortUrl}/contents?include_sections=true`, quietRequest())
      .pipe(
        map((contents: CoursesContent[]) =>
          Object.fromEntries(
            sections.map(section => [
              section.id,
              { matched: true, materials: toLinkableMaterials(contents ?? []) },
            ]),
          ),
        ),
        this.fail('listSectionMaterials'),
      );
  }

  override moveNode(
    courseCohortId: string,
    sectionId: string,
    activityId: string,
    x: number,
    y: number,
  ): Observable<void> {
    void courseCohortId;
    void sectionId;
    void activityId;
    void x;
    void y;
    // Tech-debt D4: node position has no backend counterpart yet.
    return throwError(
      () => new RoadmapApiError('moveNode', 501, 'node.position-local-only', activityId),
    );
  }

  /**
   * The backend has no connections endpoint: adding an edge means replacing
   * the destination node's rules with the origin appended.
   */
  override addConnection(
    courseCohortId: string,
    nodeOriginId: string,
    nodeDestinationId: string,
  ): Observable<Connection> {
    return this.getRoadmap(courseCohortId, undefined, QUIET_READ).pipe(
      switchMap((roadmap: Roadmap) => {
        const activities = activitiesOf(roadmap.sections);
        const destination = activities.find(
          (activity: Activity) => activity.id === nodeDestinationId,
        );
        if (!destination) {
          return throwError(
            () => new RoadmapApiError('addConnection', 404, 'node.not-found', nodeDestinationId),
          );
        }
        if (destination.rule && needsRuleTree(destination.rule)) {
          // Adding an edge rewrites the rules as a flat list, which would drop the groups.
          return throwError(
            () =>
              new RoadmapApiError(
                'addConnection',
                409,
                'node.rule-combined',
                `${nodeDestinationId} has combined rules: edit them in the rules editor`,
              ),
          );
        }
        const origins = roadmap.connections
          .filter((connection: Connection) => connection.nodeDestinationId === nodeDestinationId)
          .map((connection: Connection) => connection.nodeOriginId);
        return this.updateRules(courseCohortId, nodeDestinationId, effectiveModeOf(destination), [
          ...origins,
          nodeOriginId,
        ]).pipe(
          map((): Connection => ({
            id: `${nodeOriginId}->${nodeDestinationId}`,
            nodeOriginId,
            nodeDestinationId,
          })),
        );
      }),
      this.fail('addConnection'),
    );
  }

  /**
   * Connection ids are synthesized as `originId->destinationId` (see the
   * mapper): removing an edge means replacing the rules without the origin.
   */
  override removeConnection(courseCohortId: string, connectionId: string): Observable<void> {
    const separator = connectionId.indexOf('->');
    if (separator < 0) {
      return throwError(
        () => new RoadmapApiError('removeConnection', 400, 'connection.invalid-id', connectionId),
      );
    }
    const nodeOriginId = connectionId.slice(0, separator);
    const nodeDestinationId = connectionId.slice(separator + 2);
    return this.getRoadmap(courseCohortId, undefined, QUIET_READ).pipe(
      switchMap((roadmap: Roadmap) => {
        const activities = activitiesOf(roadmap.sections);
        const destination = activities.find(
          (activity: Activity) => activity.id === nodeDestinationId,
        );
        if (!destination) {
          return throwError(
            () => new RoadmapApiError('removeConnection', 404, 'node.not-found', nodeDestinationId),
          );
        }
        if (destination.rule && needsRuleTree(destination.rule)) {
          return throwError(
            () =>
              new RoadmapApiError(
                'removeConnection',
                409,
                'node.rule-combined',
                `${nodeDestinationId} has combined rules: edit them in the rules editor`,
              ),
          );
        }
        const remaining = roadmap.connections
          .filter((connection: Connection) => connection.nodeDestinationId === nodeDestinationId)
          .map((connection: Connection) => connection.nodeOriginId)
          .filter((originId: string) => originId !== nodeOriginId);
        return this.updateRules(
          courseCohortId,
          nodeDestinationId,
          effectiveModeOf(destination),
          remaining,
        ).pipe(map((): void => undefined));
      }),
      this.fail('removeConnection'),
    );
  }

  /**
   * Typed relation (HU-65): POST /roadmaps/{roadmapId}/relations, with the roadmap of the course
   * read last. Only the four informative types go through here; `requires` is a rule, so the
   * backend would answer 400 `relation.requires-uses-rules` and the front refuses first.
   */
  override addRelation(
    courseCohortId: string,
    relation: NewTypedRelation,
  ): Observable<RoadmapRelation> {
    if (relation.relationType === 'REQUIRES') {
      return throwError(
        () =>
          new RoadmapApiError(
            'addRelation',
            400,
            'relation.requires-uses-rules',
            'requires comes from the node or unit rules',
          ),
      );
    }
    const wireRelationType = CATALOG_TO_WIRE_RELATION[relation.relationType];
    if (!wireRelationType) {
      return throwError(
        () =>
          new RoadmapApiError('addRelation', 400, 'relation.type-unknown', relation.relationType),
      );
    }
    const roadmapId = this.roadmapIdOf(courseCohortId);
    if (!roadmapId) {
      return throwError(
        () => new RoadmapApiError('addRelation', 404, 'roadmap.not-found-by-id', courseCohortId),
      );
    }
    // The case converter turns these keys into source_id / target_id / relation_type on the wire.
    const body: BackendTypedRelationRequest = {
      sourceId: relation.sourceId,
      targetId: relation.targetId,
      relationType: wireRelationType,
      ...(relation.label ? { label: relation.label } : {}),
    };
    return this.http
      .post<ApiResponse<BackendTypedRelationResponse>>(
        `${ROADMAP_API_PREFIX}/roadmaps/${roadmapId}/relations`,
        body,
        quietRequest(),
      )
      .pipe(
        map((response: ApiResponse<BackendTypedRelationResponse>) => {
          const created = backendRelationToRoadmapRelation(response.data);
          if (!created) {
            throw new RoadmapApiError(
              'addRelation',
              400,
              'relation.type-unknown',
              response.data.relationType,
            );
          }
          return created;
        }),
        this.fail('addRelation'),
      );
  }

  /**
   * Edits a typed relation — mirror of PATCH /roadmaps/{roadmapId}/relations/{relationId}. Only
   * the fields present in the patch travel; `requires` is refused, as it belongs to the rules.
   */
  override updateRelation(
    courseCohortId: string,
    relationId: string,
    patch: RelationPatch,
  ): Observable<RoadmapRelation> {
    if (patch.relationType === 'REQUIRES') {
      return throwError(
        () =>
          new RoadmapApiError(
            'updateRelation',
            400,
            'relation.requires-uses-rules',
            'requires comes from the node or unit rules',
          ),
      );
    }
    const roadmapId = this.roadmapIdOf(courseCohortId);
    if (!roadmapId) {
      return throwError(
        () => new RoadmapApiError('updateRelation', 404, 'roadmap.not-found-by-id', courseCohortId),
      );
    }
    const body: BackendTypedRelationPatch = {};
    if (patch.relationType) body.relationType = CATALOG_TO_WIRE_RELATION[patch.relationType];
    if (patch.label !== undefined) body.label = patch.label ?? '';
    if (patch.visible !== undefined) body.visible = patch.visible;
    return this.http
      .patch<ApiResponse<BackendTypedRelationResponse>>(
        `${ROADMAP_API_PREFIX}/roadmaps/${roadmapId}/relations/${encodeURIComponent(relationId)}`,
        body,
        quietRequest(),
      )
      .pipe(
        map((response: ApiResponse<BackendTypedRelationResponse>) => {
          const updated = backendRelationToRoadmapRelation(response.data);
          if (!updated) {
            throw new RoadmapApiError(
              'updateRelation',
              400,
              'relation.type-unknown',
              response.data.relationType,
            );
          }
          return updated;
        }),
        this.fail('updateRelation'),
      );
  }

  /** DELETE /roadmaps/{roadmapId}/relations/{relationId}: logical removal, 204 with no body. */
  override removeRelation(courseCohortId: string, relationId: string): Observable<void> {
    const roadmapId = this.roadmapIdOf(courseCohortId);
    if (!roadmapId) {
      return throwError(
        () => new RoadmapApiError('removeRelation', 404, 'roadmap.not-found-by-id', courseCohortId),
      );
    }
    return this.http
      .delete<void>(
        `${ROADMAP_API_PREFIX}/roadmaps/${roadmapId}/relations/${encodeURIComponent(relationId)}`,
        quietRequest(),
      )
      .pipe(this.fail('removeRelation'));
  }

  /** PUT /roadmaps/{roadmapId}/hidden-relation-types: the full list of hidden types replaces the old one. */
  override setHiddenRelationTypes(
    courseCohortId: string,
    types: readonly CatalogRelationType[],
  ): Observable<void> {
    const roadmapId = this.roadmapIdOf(courseCohortId);
    if (!roadmapId) {
      return throwError(
        () =>
          new RoadmapApiError(
            'setHiddenRelationTypes',
            404,
            'roadmap.not-found-by-id',
            courseCohortId,
          ),
      );
    }
    // The case converter turns `hiddenTypes` into `hidden_types` on the wire. The store says a
    // failure in its own toast, so the global one would repeat it.
    return this.http
      .put<unknown>(
        `${ROADMAP_API_PREFIX}/roadmaps/${roadmapId}/hidden-relation-types`,
        { hiddenTypes: types.map(type => CATALOG_TO_WIRE_RELATION[type]) },
        quietRequest(),
      )
      .pipe(
        map(() => undefined),
        this.fail('setHiddenRelationTypes'),
      );
  }

  /** Unit rules (PATCH /sections/{sectionId}/rules): the units to complete before this one. */
  override updateSectionRules(
    courseCohortId: string,
    sectionId: string,
    mode: PrerequisiteMode,
    prerequisiteSectionIds: string[],
  ): Observable<void> {
    void courseCohortId;
    return this.http
      .patch<unknown>(
        `${ROADMAP_API_PREFIX}/sections/${sectionId}/rules`,
        toBackendSectionRulesBody(mode, prerequisiteSectionIds),
        quietRequest(),
      )
      .pipe(
        map((): void => undefined),
        this.fail('updateSectionRules'),
      );
  }

  /** Unit rule tree (PATCH /sections/{sectionId}/rules with `{ rule }`): units plus a minimum XP. */
  override updateSectionRuleTree(
    courseCohortId: string,
    sectionId: string,
    rule: RuleGroup,
  ): Observable<void> {
    void courseCohortId;
    return this.http
      .patch<unknown>(
        `${ROADMAP_API_PREFIX}/sections/${sectionId}/rules`,
        toBackendRuleTreeBody(rule),
        quietRequest(),
      )
      .pipe(
        map((): void => undefined),
        this.fail('updateSectionRuleTree'),
      );
  }

  override updateRules(
    courseCohortId: string,
    nodeId: string,
    mode: PrerequisiteMode,
    prerequisiteNodeIds: string[],
  ): Observable<NodeRules> {
    void courseCohortId;
    return this.http
      .patch<ApiResponse<BackendRulesResponse>>(
        `${ROADMAP_API_PREFIX}/nodes/${nodeId}/rules`,
        // The live backend rejects the flat body (`ROADMAP_RULE_REQUEST_INCOMPLETE`); the same
        // rule is accepted as a one-level tree, which is what the flat rule is.
        toBackendRuleTreeBody(flatRule(mode, prerequisiteNodeIds)),
        quietRequest(),
      )
      .pipe(
        map((response: ApiResponse<BackendRulesResponse>) =>
          backendRulesToNodeRules(nodeId, response.data, prerequisiteNodeIds),
        ),
        this.fail('updateRules'),
      );
  }

  /** Rule tree (PATCH /nodes/{nodeId}/rules with `{ rule }`): nested AND / OR groups of nodes. */
  override updateRuleTree(
    courseCohortId: string,
    nodeId: string,
    rule: RuleGroup,
  ): Observable<NodeRules> {
    void courseCohortId;
    return this.http
      .patch<ApiResponse<BackendRulesResponse>>(
        `${ROADMAP_API_PREFIX}/nodes/${nodeId}/rules`,
        toBackendRuleTreeBody(rule),
        quietRequest(),
      )
      .pipe(
        map((response: ApiResponse<BackendRulesResponse>) =>
          backendRulesToNodeRules(nodeId, response.data, ruleLeaves(rule)),
        ),
        this.fail('updateRuleTree'),
      );
  }

  /**
   * Tech-debt D6: course listing comes from Courses (Topic 02), not roadmap.
   */
  override listCourses(): Observable<CourseSummary[]> {
    return throwError(
      () => new RoadmapApiError('listCourses', 501, 'courses.not-owned-by-roadmap', 'listCourses'),
    );
  }

  /** Tech-debt D6: courses are created in Courses (Topic 02); Roadmap never creates them. */
  override createCourse(name: string): Observable<CourseSummary> {
    return throwError(
      () => new RoadmapApiError('createCourse', 501, 'courses.not-owned-by-roadmap', name),
    );
  }

  /** Tech-debt D6: courses are removed in Courses (Topic 02), not in roadmap. */
  override removeCourse(courseCohortId: string): Observable<void> {
    return throwError(
      () =>
        new RoadmapApiError('removeCourse', 501, 'courses.not-owned-by-roadmap', courseCohortId),
    );
  }

  /**
   * Student's XP, current lives and per-node status (`NodeProgressService`, T-03.5).
   * `studentId` must be a real backend UUID enrolled in the course (`student_course`):
   * a student with no enrollment row gets 403 `student.not-enrolled`.
   */
  override getProgress(
    studentId: string,
    courseCohortId: string,
    groupId?: string,
  ): Observable<Progress> {
    return this.http
      .get<ApiResponse<BackendStudentProgress>>(
        `${this.roadmapPath(courseCohortId)}/students/${studentId}/progress`,
        // Only students read it, and their screens absorb a failure (the store keeps `undefined`):
        // a 400 asking to pick a group must not also raise the global error toast (T-33.1).
        groupRequestOptions(groupId, true),
      )
      .pipe(
        map((response: ApiResponse<BackendStudentProgress>) =>
          backendProgressToProgress(response.data),
        ),
        this.fail('getProgress'),
      );
  }

  /**
   * HU-38: level of the authenticated student (`LevelController.myLevel`, `hasRole('STUDENT')`:
   * teachers/admins and students not enrolled in the course get 403).
   */
  override getMyLevel(courseCohortId: string): Observable<StudentLevel> {
    return this.http
      .get<ApiResponse<BackendStudentLevel>>(
        `${this.roadmapPath(courseCohortId)}/students/me/level`,
        groupRequestOptions(undefined, true),
      )
      .pipe(
        map((response: ApiResponse<BackendStudentLevel>) =>
          backendLevelToStudentLevel(response.data),
        ),
        this.fail('getMyLevel'),
      );
  }

  override getSectionReadingProgress(
    studentId: string,
    courseCohortId: string,
    sectionId: string,
  ): Observable<SectionReadingProgress> {
    void studentId;
    return this.http
      .get<ApiResponse<SectionReadingProgress>>(
        `${this.roadmapPath(courseCohortId)}/sections/${sectionId}/reading-progress`,
        // The page absorbs 403/404 (not enrolled, section not theirs) as «no reading data» and
        // shows its own retry for the rest, so the interceptor must not add a global toast.
        groupRequestOptions(undefined, true),
      )
      .pipe(
        map((response: ApiResponse<SectionReadingProgress>) => response.data),
        this.fail('getSectionReadingProgress'),
      );
  }

  /**
   * Tech-debt D6: progress lives in Bank (Topic 08), not roadmap.
   */
  override registerProgress(
    studentId: string,
    courseCohortId: string,
    earnedXp: number,
    nodeId?: string,
    lives?: number,
  ): Observable<Progress> {
    void studentId;
    void courseCohortId;
    void earnedXp;
    void nodeId;
    void lives;
    return throwError(
      () =>
        new RoadmapApiError('registerProgress', 501, 'progress.not-owned-by-roadmap', studentId),
    );
  }

  /** GET /nodes/{nodeId}/edit-log: the edits of the node, the most recent first (HU-41 CA6). */
  override getNodeEditLog(nodeId: string): Observable<NodeEditLogEntry[]> {
    return this.http
      .get<ApiResponse<NodeEditLogEntry[]>>(`${ROADMAP_API_PREFIX}/nodes/${nodeId}/edit-log`)
      .pipe(
        map(response => response.data),
        this.fail('getNodeEditLog'),
      );
  }

  /**
   * HU-05: detail of a content node, visible only if its unit is unlocked for the student.
   * The backend takes the student from the Gateway principal (`hasRole('STUDENT')` only).
   * A locked node comes back as `{ id, status: 'LOCKED' }`; a node of another course answers
   * 403 `node.out-of-course` and a non-content node 409 `node.not-content`. Some backend versions
   * answer a closed availability window with 403 `ROADMAP_DATE_RESTRICTED` instead of the locked
   * representation; normalize that expected access state here so every reader sees the same
   * locked node. Quiet: both readers explain actual failures themselves.
   */
  override getNodeDetail(courseCohortId: string, nodeId: string): Observable<NodeDetail> {
    return this.http
      .get<ApiResponse<BackendNodeDetail>>(
        `${this.roadmapPath(courseCohortId)}/nodes/${nodeId}`,
        quietRequest(),
      )
      .pipe(
        map((response: ApiResponse<BackendNodeDetail>) =>
          backendNodeDetailToNodeDetail(response.data),
        ),
        catchError((error: unknown) => {
          const failure =
            error instanceof RoadmapApiError ? error : toRoadmapApiError('getNodeDetail', error);
          return failure.backendCode === 'ROADMAP_DATE_RESTRICTED' ||
            failure.code === 'ROADMAP_DATE_RESTRICTED' ||
            failure.code === 'date.restricted'
            ? of({ id: nodeId, status: 'locked' as const })
            : throwError(() => failure);
        }),
      );
  }

  /**
   * T-46.2: theory material of the course grouped by unit. The backend takes the student from the
   * Gateway principal (`hasRole('STUDENT')` only); a student who is not enrolled gets 403
   * `student.not-enrolled`. It degrades to `NOT_AVAILABLE` per material when Courses fails, still 200.
   */
  override getUnitMaterials(courseCohortId: string): Observable<CourseMaterials> {
    return this.http
      .get<ApiResponse<BackendCourseMaterials>>(`${this.roadmapPath(courseCohortId)}/materials`)
      .pipe(
        map((response: ApiResponse<BackendCourseMaterials>) =>
          backendCourseMaterialsToCourseMaterials(courseCohortId, response.data),
        ),
        this.fail('getUnitMaterials'),
      );
  }

  /**
   * HU-06: marks a content node as read. The backend takes the student from the
   * Gateway principal, not from the body (`hasRole('STUDENT')` only — ADMIN/PROFESSOR
   * get 403 here even though they can read `getProgress`). Idempotent (CA2): repeating
   * it returns the same reading. Refetches progress afterward since the endpoint only
   * confirms the reading, not the node's new status.
   */
  override markContentRead(
    studentId: string,
    courseCohortId: string,
    nodeId: string,
  ): Observable<Progress> {
    return this.http
      .post<ApiResponse<BackendContentRead>>(
        `${ROADMAP_API_PREFIX}/nodes/${nodeId}/read`,
        {},
        quietRequest(),
      )
      .pipe(
        tap(response => this.badgeAwards.announce(courseCohortId, response.data?.awardedBadgeIds)),
        switchMap(() => this.getProgress(studentId, courseCohortId)),
        this.fail('markContentRead'),
      );
  }

  /**
   * Tech-debt D6: students come from Identity, not roadmap.
   */
  override getStudents(courseCohortId: string): Observable<Student[]> {
    void courseCohortId;
    return throwError(
      () => new RoadmapApiError('getStudents', 501, 'students.not-owned-by-roadmap', 'getStudents'),
    );
  }
}
