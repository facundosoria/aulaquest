import { HttpContext, HttpResourceRef } from '@angular/common/http';
import { Injectable, inject, signal } from '@angular/core';
import { EMPTY, Observable, expand, reduce } from 'rxjs';

import { HttpGenericService } from '../../../core/http';
import { skipErrorToast } from '../../../core/http/http-context-tokens';

import {
  CreateSectionRequest,
  ReorderSectionsRequest,
  SECTIONS_PAGE_SIZE,
  SectionPageResponse,
  SectionResponse,
  SectionSettingsPatchRequest,
  SectionSettingsRequest,
  SectionSettingsResponse,
  UpdateSectionRequest,
  DEFAULT_SECTION_SETTINGS_RESPONSE,
} from './section.models';

/**
 * Every call of this service is shown by the screen that made it, in one place: a load error next
 * to what failed, a form error in its modal, a one-off action in one toast with the screen's text.
 * So the global toast stays quiet. A new context per request, because the interceptor writes to it.
 */
function screenHandledErrors(): HttpContext {
  return skipErrorToast();
}

function normalizeSectionPage(raw: unknown): SectionPageResponse {
  if (typeof raw !== 'object' || raw === null) {
    return { content: [], page: 0, size: SECTIONS_PAGE_SIZE, totalElements: 0, totalPages: 0 };
  }
  const page = raw as Partial<SectionPageResponse>;
  const content = Array.isArray(page.content) ? page.content : [];
  return {
    ...page,
    content: content.map(section => ({
      ...section,
      description: section.description ?? '',
      accessState: section.accessState ?? 'AVAILABLE',
      isCompleted: section.isCompleted ?? false,
      isCompletionPrerequisite: section.isCompletionPrerequisite ?? false,
      blockedBy: Array.isArray(section.blockedBy) ? section.blockedBy : [],
      settings: section.settings ?? DEFAULT_SECTION_SETTINGS_RESPONSE,
    })),
    page: page.page ?? 0,
    size: page.size ?? SECTIONS_PAGE_SIZE,
    totalElements: page.totalElements ?? content.length,
    totalPages: page.totalPages ?? (content.length > 0 ? 1 : 0),
  };
}

/**
 * Data-access service for cohort sections (US #2197 — [el equipo del módulo]).
 *
 * Wraps the tpi-course endpoints:
 * - GET /course/course-cohorts/{courseCohortId}/sections  (paginated list)
 * - GET /course/course-sections/{courseSectionId}         (detail)
 *
 * Baja (isActive=false) sections are excluded by the backend, so the list
 * only surfaces active sections. This service is the base for the alta/edición
 * (T2), mostrar/ocultar/baja (T3) and reordenamiento (T4) tasks.
 */
@Injectable({ providedIn: 'root' })
export class SectionsService {
  private readonly httpService = inject(HttpGenericService);
  private readonly listingRevision = signal(0);

  /** Invalidates every active sections-list query after an authorization miss. */
  invalidateListingCache(): void {
    this.listingRevision.update(value => value + 1);
  }

  /**
   * Declarative query resource listing the sections of a course cohort.
   * The cohort id, page and size signals drive automatic re-fetches; the
   * request is paused (returns undefined) while no cohort id is available.
   *
   * @param courseCohortId Signal returning the cohort identifier (or undefined).
   * @param page Signal returning the zero-based page index.
   * @param size Signal returning the page size (max 50 per the backend contract).
   */
  listCohortSections(
    courseCohortId: () => string | undefined,
    page: () => number,
    size: () => number,
  ): HttpResourceRef<SectionPageResponse | undefined> {
    return this.httpService.resource<SectionPageResponse>(
      () => {
        this.listingRevision();
        const id = courseCohortId();
        if (!id) {
          return undefined;
        }
        const params = new URLSearchParams();
        params.set('page', page().toString());
        params.set('size', size().toString());
        return {
          url: `/course/course-cohorts/${id}/sections?${params.toString()}`,
          context: screenHandledErrors(),
        };
      },
      { parse: normalizeSectionPage },
    );
  }

  /**
   * Declarative query resource retrieving a single section by its identifier.
   * The request is paused (returns undefined) while no section id is available.
   *
   * @param courseSectionId Signal returning the section identifier (or undefined).
   */
  getSectionById(
    courseSectionId: () => string | undefined,
  ): HttpResourceRef<SectionResponse | undefined> {
    return this.httpService.resource<SectionResponse>(() => {
      const id = courseSectionId();
      if (!id) {
        return undefined;
      }
      return { url: `/course/course-sections/${id}`, context: screenHandledErrors() };
    });
  }

  /** Retrieves the normalized settings and concurrency revision for one section. */
  getSectionSettings(
    courseSectionId: () => string | undefined,
  ): HttpResourceRef<SectionSettingsResponse | undefined> {
    return this.httpService.resource<SectionSettingsResponse>(() => {
      const id = courseSectionId();
      return id
        ? { url: `/course/course-sections/${id}/settings`, context: screenHandledErrors() }
        : undefined;
    });
  }

  /**
   * Creates a section within a cohort. The section is hidden by default and,
   * when no orderIndex is provided, appended at the end (resolved by the backend).
   *
   * @param courseCohortId Identifier of the cohort that owns the section.
   * @param payload Section creation payload.
   */
  createSection(
    courseCohortId: string,
    payload: CreateSectionRequest,
  ): Observable<SectionResponse> {
    return this.httpService.post<SectionResponse, CreateSectionRequest>(
      `/course/course-cohorts/${courseCohortId}/sections`,
      payload,
      { context: screenHandledErrors() },
    );
  }

  /**
   * Reads one section as Courses holds it, without the declarative resource of the screens. A
   * one-off read: its failure is the caller's to show.
   *
   * @param courseSectionId Identifier of the section.
   */
  readSection(courseSectionId: string): Observable<SectionResponse> {
    return this.httpService.get<SectionResponse>(`/course/course-sections/${courseSectionId}`, {
      context: screenHandledErrors(),
    });
  }

  /**
   * Updates an existing section (title, description, visibility).
   *
   * @param courseSectionId Identifier of the section to update.
   * @param payload Section update payload.
   */
  updateSection(
    courseSectionId: string,
    payload: UpdateSectionRequest,
  ): Observable<SectionResponse> {
    return this.httpService.put<SectionResponse, UpdateSectionRequest>(
      `/course/course-sections/${courseSectionId}`,
      payload,
      { context: screenHandledErrors() },
    );
  }

  /** Replaces the complete section settings document using optimistic concurrency. */
  replaceSectionSettings(
    courseSectionId: string,
    revision: number,
    payload: SectionSettingsRequest,
  ): Observable<SectionSettingsResponse> {
    return this.httpService.put<SectionSettingsResponse, SectionSettingsRequest>(
      `/course/course-sections/${courseSectionId}/settings`,
      payload,
      {
        headers: { 'Content-Type': 'application/json', 'If-Match': `"${revision}"` },
        context: screenHandledErrors(),
      },
    );
  }

  /** Merges a partial settings document using optimistic concurrency. */
  patchSectionSettings(
    courseSectionId: string,
    revision: number,
    payload: SectionSettingsPatchRequest,
  ): Observable<SectionSettingsResponse> {
    return this.httpService.patch<SectionSettingsResponse, SectionSettingsPatchRequest>(
      `/course/course-sections/${courseSectionId}/settings`,
      payload,
      {
        headers: { 'Content-Type': 'application/json', 'If-Match': `"${revision}"` },
        context: screenHandledErrors(),
      },
    );
  }

  /**
   * Logically removes (baja) a section. Activities, progress and history are
   * preserved server-side; the section stops being shown to students and is
   * excluded from the listing.
   *
   * @param courseSectionId Identifier of the section to remove.
   */
  deleteSection(courseSectionId: string): Observable<void> {
    return this.httpService.delete<void>(`/course/course-sections/${courseSectionId}`, {
      context: screenHandledErrors(),
    });
  }

  /**
   * Marks one available section or subsection as completed for the enrolled student. A one-off
   * action: its failure is the global toast.
   */
  completeSection(courseSectionId: string): Observable<SectionResponse> {
    return this.httpService.put<SectionResponse, null>(
      `/course/course-sections/${courseSectionId}/completion`,
      null,
    );
  }

  /** Removes the current student's completion mark; a failure is the global toast. */
  uncompleteSection(courseSectionId: string): Observable<void> {
    return this.httpService.delete<void>(`/course/course-sections/${courseSectionId}/completion`);
  }

  /**
   * Retrieves every active section of a cohort by walking all pages (the list
   * endpoint caps size at 50). Used by the reorder mode, which needs the complete
   * set of active section IDs.
   *
   * @param courseCohortId Identifier of the cohort.
   */
  getAllActiveSections(courseCohortId: string): Observable<SectionResponse[]> {
    const fetchPage = (page: number): Observable<SectionPageResponse> =>
      this.httpService.get<SectionPageResponse>(
        `/course/course-cohorts/${courseCohortId}/sections?page=${page}&size=${SECTIONS_PAGE_SIZE}`,
        { context: screenHandledErrors() },
      );

    return fetchPage(0).pipe(
      expand(res => (res.page + 1 < res.totalPages ? fetchPage(res.page + 1) : EMPTY)),
      reduce((acc, res) => acc.concat(res.content ?? []), [] as SectionResponse[]),
    );
  }

  /**
   * Persists a new stable order for the active sections of a cohort. The full set
   * of active section IDs must be sent; duplicated, foreign or missing IDs
   * invalidate the whole operation with no partial writes.
   *
   * @param courseCohortId Identifier of the cohort.
   * @param orderedSectionIds Complete ordered list of active section IDs.
   */
  reorderSections(
    courseCohortId: string,
    orderedSectionIds: string[],
  ): Observable<SectionPageResponse> {
    const payload: ReorderSectionsRequest = { orderedSectionIds };
    return this.httpService.put<SectionPageResponse, ReorderSectionsRequest>(
      `/course/course-cohorts/${courseCohortId}/sections/order`,
      payload,
      { context: screenHandledErrors() },
    );
  }
}
