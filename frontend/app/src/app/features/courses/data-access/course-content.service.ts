import { HttpContext, HttpResourceRef } from '@angular/common/http';
import { Injectable, ResourceRef, inject } from '@angular/core';
import { rxResource } from '@angular/core/rxjs-interop';
import {
  Observable,
  catchError,
  concat,
  defer,
  filter,
  forkJoin,
  ignoreElements,
  map,
  of,
  switchMap,
  throwError,
} from 'rxjs';

import { HttpGenericService, putFileToPresignedUrl } from '../../../core/http';
import { httpStatusOf } from '../../../core/models/problem-details.model';
import { ContentRelinkService } from '../../roadmap/data-access/content-relink/content-relink.service';
import { SKIP_ERROR_TOAST } from '../../../core/interceptors/auth.interceptor';

import {
  ContentReplaceProgress,
  CourseContent,
  CourseContentCreated,
  CourseContentDownload,
  CourseContentDraft,
  CreateCourseContentRequest,
  ReplaceCourseContentRequest,
  UpdateCourseContentRequest,
  mimeTypeFor,
} from './course-content.models';
import { RepositoryFile, RepositoryFolder } from './repository-browser.models';
import { RepositoryPreview, RepositorySelectionRules } from './repository-selection.models';

/** The repository browser shows its own errors, next to what it could load. */
const QUIET = (): HttpContext => new HttpContext().set(SKIP_ERROR_TOAST, true);

/**
 * Data-access service for the academic content of a cohort (tpi-course).
 *
 * Wraps the endpoints:
 * - GET    /course/course-cohorts/{courseCohortId}/contents[?course_section_id=|?include_sections=true]
 * - GET    /course/course-sections/{courseSectionId}/contents
 * - POST   /course/course-cohorts/{courseCohortId}/contents
 * - POST   /course/course-contents/{courseContentId}/confirm
 * - GET    /course/course-contents/{courseContentId}
 * - PATCH  /course/course-contents/{courseContentId}
 * - POST   /course/course-contents/{courseContentId}/replace
 * - GET    /course/course-contents/{courseContentId}/download-url
 * - DELETE /course/course-contents/{courseContentId}
 * - GET    /course/course-contents/{courseContentId}/repository/tree[?path=]
 * - GET    /course/course-contents/{courseContentId}/repository/file?path=
 * - POST   /course/course-contents/{courseContentId}/repository/refresh
 *
 * The models are camelCase; the global case converter interceptor translates them
 * to and from the snake_case names of the contract. Query parameters are not
 * translated, so they are written in snake_case here. A file never goes through
 * the backend: it is uploaded straight to the object storage with a signed URL,
 * in three steps (ask for the URL, PUT the bytes, confirm).
 */
@Injectable({ providedIn: 'root' })
export class CourseContentService {
  private readonly httpService = inject(HttpGenericService);
  private readonly relinkService = inject(ContentRelinkService, { optional: true });

  /**
   * Declarative query resource listing the available content of a cohort. With a
   * section it lists that section's content; without it, the cohort's own; with
   * `includeSections` it lists everything at once (the cohort's own first, then
   * each section the user can open). Paused while no cohort id is available.
   *
   * @param courseCohortId Signal returning the cohort identifier (or undefined).
   * @param courseSectionId Signal returning the section identifier, or undefined for the cohort's own.
   * @param includeSections Signal returning true to list the cohort and all its sections.
   */
  listContents(
    courseCohortId: () => string | undefined,
    courseSectionId: () => string | undefined = () => undefined,
    includeSections: () => boolean = () => false,
    options: { quiet?: boolean } = {},
  ): HttpResourceRef<CourseContent[] | undefined> {
    return this.httpService.resource<CourseContent[]>(() => {
      const cohortId = courseCohortId();
      if (!cohortId) {
        return undefined;
      }
      const sectionId = courseSectionId();
      let query = '';
      if (sectionId) {
        query = `?course_section_id=${encodeURIComponent(sectionId)}`;
      } else if (includeSections()) {
        query = '?include_sections=true';
      }
      return {
        url: `/course/course-cohorts/${cohortId}/contents${query}`,
        ...(options.quiet ? { context: QUIET() } : {}),
      };
    });
  }

  /**
   * Declarative query resource listing the available content of one section. Paused
   * while the cohort or section identifier is unavailable.
   *
   * @param courseSectionId Signal returning the section identifier (or undefined).
   * @param options `quiet` skips the global toast for a screen that shows the load error itself.
   */
  listSectionContents(
    courseCohortId: () => string | undefined,
    courseSectionId: () => string | undefined,
    options: { quiet?: boolean } = {},
  ): HttpResourceRef<CourseContent[] | undefined> {
    return this.httpService.resource<CourseContent[]>(() => {
      const cohortId = courseCohortId();
      const sectionId = courseSectionId();
      if (!cohortId || !sectionId) {
        return undefined;
      }
      return {
        url: `/course/course-cohorts/${cohortId}/contents?course_section_id=${encodeURIComponent(sectionId)}`,
        ...(options.quiet ? { context: QUIET() } : {}),
      };
    });
  }

  /**
   * Query resource listing the contents of several sections at once, keyed by section id. It
   * feeds summaries, so a failure shows no toast. Paused while the cohort is unknown; without
   * sections it holds an empty record.
   *
   * @param courseCohortId Signal returning the cohort identifier (or undefined).
   * @param courseSectionIds Signal returning the identifiers of the sections to read.
   * @param options `allSections` chooses how to read, see {@link readContentsBySection}; while it
   * returns undefined (the role of the user is not known yet) nothing is requested.
   */
  listContentsBySection(
    courseCohortId: () => string | undefined,
    courseSectionIds: () => readonly string[],
    options: { allSections?: () => boolean | undefined } = {},
  ): ResourceRef<Record<string, CourseContent[]> | undefined> {
    return rxResource({
      params: () => ({
        cohortId: courseCohortId(),
        sectionIds: courseSectionIds(),
        allSections: options.allSections ? options.allSections() : false,
      }),
      stream: ({ params }) => {
        if (!params.cohortId || params.allSections === undefined) {
          return of(undefined);
        }
        return this.readContentsBySection(params.cohortId, params.sectionIds, params.allSections);
      },
    });
  }

  /**
   * Reads the contents of several sections, keyed by section id; a section without content gets
   * an empty list.
   *
   * With `allSections` it is a single request for the whole cohort, whatever the number of
   * sections. Courses answers it to the teaching staff only, so a student must read section by
   * section (one request each, in parallel). If the single request is refused (403) the sections
   * are read one by one instead, so a role the page got wrong costs requests, not content.
   *
   * @param courseCohortId Identifier of the cohort.
   * @param courseSectionIds Identifiers of the sections to read.
   * @param allSections True to read the whole cohort in one request (teaching staff only).
   */
  readContentsBySection(
    courseCohortId: string,
    courseSectionIds: readonly string[],
    allSections = false,
  ): Observable<Record<string, CourseContent[]>> {
    if (courseSectionIds.length === 0) {
      return of({});
    }
    const context = new HttpContext().set(SKIP_ERROR_TOAST, true);
    const cohortUrl = `/course/course-cohorts/${courseCohortId}/contents`;
    const sectionBySection = (): Observable<Record<string, CourseContent[]>> =>
      forkJoin(
        courseSectionIds.map(sectionId =>
          this.httpService
            .get<CourseContent[]>(
              `${cohortUrl}?course_section_id=${encodeURIComponent(sectionId)}`,
              { context },
            )
            .pipe(map(contents => [sectionId, contents ?? []] as const)),
        ),
      ).pipe(map(entries => Object.fromEntries(entries)));
    if (!allSections) {
      return sectionBySection();
    }
    return this.httpService
      .get<CourseContent[]>(`${cohortUrl}?all_sections=true`, { context })
      .pipe(
        map(contents => {
          const bySection: Record<string, CourseContent[]> = Object.fromEntries(
            courseSectionIds.map(sectionId => [sectionId, []]),
          );
          for (const content of contents ?? []) {
            // The cohort's own content (no section) and sections not asked for are left out.
            if (content.courseSectionId) bySection[content.courseSectionId]?.push(content);
          }
          return bySection;
        }),
        catchError((error: unknown) =>
          httpStatusOf(error) === 403 ? sectionBySection() : throwError(() => error),
        ),
      );
  }

  /**
   * Registers content. A link or an external video is available at once; a file is
   * registered as pending and the answer carries where to upload it. Every form that publishes
   * shows the failure next to itself, so no global toast.
   *
   * @param courseCohortId Identifier of the cohort.
   * @param payload What to publish.
   */
  create(
    courseCohortId: string,
    payload: CreateCourseContentRequest,
  ): Observable<CourseContentCreated> {
    return this.httpService.post<CourseContentCreated, CreateCourseContentRequest>(
      `/course/course-cohorts/${courseCohortId}/contents`,
      payload,
      { context: QUIET() },
    );
  }

  /**
   * Step 2 of a file: PUT the bytes straight to the object storage.
   *
   * Native `fetch` on purpose: the target is another origin and must carry no
   * cookies, interceptors or Authorization header (the storage rejects a request
   * with two signatures). The Content-Type must be the one signed in step 1.
   *
   * @param uploadUrl Signed URL returned by {@link create}.
   * @param file The file to upload.
   * @param contentType The exact Content-Type returned by {@link create}.
   */
  uploadBytes(uploadUrl: string, file: File, contentType: string): Observable<void> {
    return putFileToPresignedUrl(uploadUrl, file, contentType);
  }

  /**
   * Step 3 of a file: tell the backend the object is uploaded, so it verifies it. Part of a
   * publication whose form shows the failure, so no global toast.
   *
   * @param courseContentId Identifier of the pending file.
   */
  confirm(courseContentId: string): Observable<CourseContent> {
    return this.httpService.post<CourseContent, null>(
      `/course/course-contents/${courseContentId}/confirm`,
      null,
      { context: QUIET() },
    );
  }

  /**
   * Publishes what the form collected: a file in three steps, or a link, an
   * external video or a GitHub repository in one. If the upload of a file fails, the pending record is
   * deleted on a best-effort basis so it does not wait for the server cleanup.
   *
   * @param courseCohortId Identifier of the cohort.
   * @param draft What the form collected.
   * @param courseSectionId Section to publish in; omitted for the cohort itself.
   */
  publish(
    courseCohortId: string,
    draft: CourseContentDraft,
    courseSectionId?: string,
  ): Observable<CourseContent> {
    if (draft.type === 'FILE' || draft.type === 'HTML_INTERACTIVE') {
      return this.publishFile(courseCohortId, draft, courseSectionId);
    }
    return this.create(courseCohortId, {
      type: draft.type,
      title: draft.title,
      externalUrl: draft.url,
      ...(courseSectionId ? { courseSectionId: courseSectionId } : {}),
      ...(draft.repositoryToken ? { repositoryToken: draft.repositoryToken } : {}),
      ...(draft.includePaths?.length ? { includePaths: draft.includePaths } : {}),
    }).pipe(map(created => created.content));
  }

  /**
   * Asks for a new version of a published file, link or external video, keeping its id, so the
   * roadmap nodes that read it and its position stay as they are. A link or a video is replaced at
   * once; a file answers with where to upload the new bytes and keeps the previous version
   * available until {@link confirm}. The dialogs that replace show the failure themselves.
   *
   * @param courseContentId Identifier of the content to replace.
   * @param payload The new file's metadata, or the new address.
   */
  replace(
    courseContentId: string,
    payload: ReplaceCourseContentRequest,
  ): Observable<CourseContentCreated> {
    return this.httpService.post<CourseContentCreated, ReplaceCourseContentRequest>(
      `/course/course-contents/${courseContentId}/replace`,
      payload,
      { context: QUIET() },
    );
  }

  /**
   * Replaces the file of a published content in three steps (ask for the URL, PUT the bytes,
   * confirm), telling where it is at each one. Until the confirmation the students keep reading
   * the previous version; a failed upload leaves that version untouched.
   *
   * @param courseContentId Identifier of the FILE content.
   * @param file The new file.
   * @param title New title; omitted to keep the current one.
   */
  replaceFileWithProgress(
    courseContentId: string,
    file: File,
    title?: string,
  ): Observable<ContentReplaceProgress> {
    const contentType = mimeTypeFor(file.name);
    if (!contentType) {
      return throwError(() => new Error('A file with an accepted type is required.'));
    }
    const request = this.replace(courseContentId, {
      fileName: file.name,
      contentType,
      size: file.size,
      ...(title ? { title } : {}),
    }).pipe(
      switchMap(created => {
        const upload = created.upload;
        if (!upload) {
          return throwError(() => new Error('The backend did not return an upload URL.'));
        }
        // Each step starts only once the previous one succeeded: a failed upload never confirms.
        return concat(
          of<ContentReplaceProgress>({ stage: 'uploading' }),
          defer(() => this.uploadBytes(upload.uploadUrl, file, upload.contentType)).pipe(
            ignoreElements(),
          ),
          of<ContentReplaceProgress>({ stage: 'confirming' }),
          defer(() => this.confirm(courseContentId)).pipe(
            map((content): ContentReplaceProgress => ({ stage: 'done', content })),
          ),
        );
      }),
    );
    return concat(of<ContentReplaceProgress>({ stage: 'preparing' }), request);
  }

  /**
   * Replaces the file of a published content and emits it once confirmed, with its new version.
   *
   * @param courseContentId Identifier of the FILE content.
   * @param file The new file.
   * @param title New title; omitted to keep the current one.
   */
  replaceFile(courseContentId: string, file: File, title?: string): Observable<CourseContent> {
    return this.replaceFileWithProgress(courseContentId, file, title).pipe(
      filter(
        (event): event is Extract<ContentReplaceProgress, { stage: 'done' }> =>
          event.stage === 'done',
      ),
      map(event => event.content),
    );
  }

  /** Reads one content with its description and current revision. */
  getContent(courseContentId: string): Observable<CourseContent> {
    return this.httpService.get<CourseContent>(`/course/course-contents/${courseContentId}`, {
      context: QUIET(),
    });
  }

  /**
   * Changes the title and the description of a content without replacing it, so its id and the
   * reading nodes that use it stay as they are. The revision read with {@link getContent} travels
   * as a quoted `If-Match`; a 412 means someone else saved first.
   */
  updateContent(
    courseContentId: string,
    request: UpdateCourseContentRequest,
    rowVersion: number,
  ): Observable<CourseContent> {
    return this.httpService.patch<CourseContent, UpdateCourseContentRequest>(
      `/course/course-contents/${courseContentId}`,
      request,
      { headers: { 'If-Match': `"${rowVersion}"` }, context: QUIET() },
    );
  }

  /**
   * Replaces the address of a published link or external video, which is available at once.
   *
   * @param courseContentId Identifier of the LINK or VIDEO_EXTERNAL content.
   * @param externalUrl The new address.
   * @param title New title; omitted to keep the current one.
   */
  replaceExternal(
    courseContentId: string,
    externalUrl: string,
    title?: string,
  ): Observable<CourseContent> {
    return this.replace(courseContentId, { externalUrl, ...(title ? { title } : {}) }).pipe(
      map(created => created.content),
    );
  }

  /**
   * Publishes a content of another type in place of a previous one (a link that becomes a file),
   * which the replace endpoint cannot do: it moves every reading node that used the previous
   * content to the new one and removes the previous one. If relinking fails, the new content is
   * discarded and the original stays linked. A replacement of the same type uses {@link replace}.
   */
  republishAs(
    courseCohortId: string,
    courseSectionId: string | undefined,
    previousContentId: string,
    draft: CourseContentDraft,
  ): Observable<CourseContent> {
    return this.replaceLinkedContent(courseCohortId, courseSectionId, previousContentId, draft);
  }

  /** Publishes a replacement and moves every reading node before deleting the previous content. */
  private replaceLinkedContent(
    courseCohortId: string,
    courseSectionId: string | undefined,
    previousContentId: string,
    draft: CourseContentDraft,
  ): Observable<CourseContent> {
    const relink = this.relinkService;
    if (!relink) return this.publish(courseCohortId, draft, courseSectionId);
    return this.publish(courseCohortId, draft, courseSectionId).pipe(
      switchMap(replacement =>
        relink.nodesLinking(courseCohortId, previousContentId).pipe(
          switchMap(nodes =>
            relink.link(nodes, replacement.id).pipe(
              switchMap(() =>
                this.deleteContent(previousContentId, { quiet: true }).pipe(
                  map(() => replacement),
                  // The new content is already linked; keep it if cleanup of the old object fails.
                  catchError(() => of(replacement)),
                ),
              ),
              catchError((error: unknown) =>
                relink.link(nodes, previousContentId).pipe(
                  catchError(() => of([])),
                  switchMap(() => this.deleteContent(replacement.id, { quiet: true })),
                  catchError(() => of(undefined)),
                  switchMap(() => throwError(() => error)),
                ),
              ),
            ),
          ),
          catchError((error: unknown) =>
            this.deleteContent(replacement.id, { quiet: true }).pipe(
              catchError(() => of(undefined)),
              switchMap(() => throwError(() => error)),
            ),
          ),
        ),
      ),
    );
  }

  /**
   * Asks for a short-lived URL to read a file. Never store it: ask again each time.
   *
   * @param courseContentId Identifier of the file.
   * @param inline True to show it in the page, false to download it.
   * @param options `quiet` when a load shows the failure itself (an error state); opening or
   *   downloading a file is a one-off action, so its failure is the global toast.
   */
  getDownloadUrl(
    courseContentId: string,
    inline: boolean,
    options: { quiet?: boolean } = {},
  ): Observable<CourseContentDownload> {
    const disposition = inline ? 'inline' : 'attachment';
    return this.httpService.get<CourseContentDownload>(
      `/course/course-contents/${courseContentId}/download-url?disposition=${disposition}`,
      options.quiet ? { context: QUIET() } : undefined,
    );
  }

  /**
   * Deletes content. For a file the backend deletes the object first, so with the
   * storage down the call fails and the content is kept.
   *
   * @param courseContentId Identifier of the content.
   * @param options `quiet` when the caller says the failure itself, or for a best-effort cleanup
   *   whose failure it absorbs: the person never asked for it, so it must not toast.
   */
  deleteContent(courseContentId: string, options: { quiet?: boolean } = {}): Observable<void> {
    return this.httpService.delete<void>(
      `/course/course-contents/${courseContentId}`,
      options.quiet ? { context: QUIET() } : undefined,
    );
  }

  /**
   * Declarative query resource reading one folder of a published GitHub repository, from the tree
   * saved at its pinned commit: it never reaches GitHub. Paused while no content id is available.
   *
   * @param courseContentId Signal returning the GITHUB_REPO content identifier (or undefined).
   * @param path Signal returning the folder, from the root; the empty path is the root.
   */
  repositoryFolder(
    courseContentId: () => string | undefined,
    path: () => string,
  ): HttpResourceRef<RepositoryFolder | undefined> {
    return this.httpService.resource<RepositoryFolder>(() => {
      const contentId = courseContentId();
      if (!contentId) {
        return undefined;
      }
      const folder = path();
      const query = folder ? `?path=${encodeURIComponent(folder)}` : '';
      return {
        url: `/course/course-contents/${contentId}/repository/tree${query}`,
        context: QUIET(),
      };
    });
  }

  /**
   * Declarative query resource reading one file of a published GitHub repository as text. Paused
   * while there is no content or no file to read.
   *
   * @param courseContentId Signal returning the GITHUB_REPO content identifier (or undefined).
   * @param path Signal returning the file, from the root, or null when none is open.
   */
  repositoryFile(
    courseContentId: () => string | undefined,
    path: () => string | null,
  ): HttpResourceRef<RepositoryFile | undefined> {
    return this.httpService.resource<RepositoryFile>(() => {
      const contentId = courseContentId();
      const file = path();
      if (!contentId || !file) {
        return undefined;
      }
      return {
        url: `/course/course-contents/${contentId}/repository/file?path=${encodeURIComponent(file)}`,
        context: QUIET(),
      };
    });
  }

  /**
   * Moves a published repository to the latest commit of its branch. Only teaching staff with
   * write access; the backend allows one refresh per content and minute. A private repository
   * needs the teacher's token again, since the backend did not keep it. A one-off action: its
   * failure is the global toast.
   *
   * @param courseContentId Identifier of the GITHUB_REPO content.
   * @param repositoryToken GitHub token of a private repository; omitted for a public one.
   */
  refreshRepository(courseContentId: string, repositoryToken?: string): Observable<CourseContent> {
    // The viewer toasts a failure itself: the global toast stays silent on a refresh that came
    // too soon (429) or was refused (400/403).
    return this.httpService.post<CourseContent, { repositoryToken: string } | null>(
      `/course/course-contents/${courseContentId}/repository/refresh`,
      repositoryToken ? { repositoryToken } : null,
      { context: QUIET() },
    );
  }

  /**
   * The whole tree of a repository before publishing it, so the teacher chooses what students
   * see. Nothing is saved. The screen shows its own errors.
   *
   * @param courseCohortId Cohort it would be published in.
   * @param externalUrl Link of the repository, or the permalink of a published one.
   * @param repositoryToken GitHub token of a private repository; omitted for a public one.
   */
  previewRepository(
    courseCohortId: string,
    externalUrl: string,
    repositoryToken?: string,
  ): Observable<RepositoryPreview> {
    return this.httpService.post<
      RepositoryPreview,
      { externalUrl: string; repositoryToken?: string }
    >(
      `/course/course-cohorts/${courseCohortId}/contents/repository-preview`,
      { externalUrl, ...(repositoryToken ? { repositoryToken } : {}) },
      { context: QUIET() },
    );
  }

  /**
   * The rules a published repository was published with; only teaching staff that edits it.
   *
   * @param courseContentId Identifier of the GITHUB_REPO content.
   */
  repositorySelection(courseContentId: string): Observable<RepositorySelectionRules> {
    return this.httpService.get<RepositorySelectionRules>(
      `/course/course-contents/${courseContentId}/repository/selection`,
      { context: QUIET() },
    );
  }

  /**
   * Changes what students see of a published repository, at the commit it is pinned to. It shares
   * the refresh cooldown, and a private repository needs the token again.
   *
   * @param courseContentId Identifier of the GITHUB_REPO content.
   * @param rules The new rules; empty for the whole repository.
   * @param repositoryToken GitHub token of a private repository; omitted for a public one.
   */
  updateRepositorySelection(
    courseContentId: string,
    rules: RepositorySelectionRules,
    repositoryToken?: string,
  ): Observable<CourseContent> {
    return this.httpService.put<
      CourseContent,
      RepositorySelectionRules & { repositoryToken?: string }
    >(
      `/course/course-contents/${courseContentId}/repository/selection`,
      { ...rules, ...(repositoryToken ? { repositoryToken } : {}) },
      { context: QUIET() },
    );
  }

  private publishFile(
    courseCohortId: string,
    draft: CourseContentDraft,
    courseSectionId?: string,
  ): Observable<CourseContent> {
    const file = draft.file;
    const contentType = file
      ? draft.type === 'HTML_INTERACTIVE' && /\.html?$/i.test(file.name)
        ? 'text/html'
        : mimeTypeFor(file.name)
      : null;
    if (!file || !contentType) {
      return throwError(() => new Error('A file with an accepted type is required.'));
    }
    return this.create(courseCohortId, {
      type: draft.type,
      title: draft.title,
      fileName: file.name,
      contentType: contentType,
      size: file.size,
      ...(courseSectionId ? { courseSectionId: courseSectionId } : {}),
    }).pipe(
      switchMap(created => {
        const upload = created.upload;
        if (!upload) {
          return throwError(() => new Error('The backend did not return an upload URL.'));
        }
        return this.uploadBytes(upload.uploadUrl, file, upload.contentType).pipe(
          catchError((error: unknown) => this.discardAndFail(created.content.id, error)),
          switchMap(() => this.confirm(created.content.id)),
        );
      }),
    );
  }

  // Best effort: the original error is what the caller needs, not the cleanup's. The
  // cleanup always emits once (its own failure becomes a value) so the error is rethrown.
  private discardAndFail(courseContentId: string, error: unknown): Observable<never> {
    return this.deleteContent(courseContentId, { quiet: true }).pipe(
      catchError(() => of(undefined)),
      switchMap(() => throwError(() => error)),
    );
  }
}
