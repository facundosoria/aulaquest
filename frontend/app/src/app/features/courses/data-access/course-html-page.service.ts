import { Injectable, inject } from '@angular/core';
import { Observable, catchError, from, map, of, switchMap, throwError } from 'rxjs';

import {
  ContentRelinkService,
  LinkedNode,
} from '../../roadmap/data-access/content-relink/content-relink.service';
import { CourseContent } from './course-content.models';
import { CourseContentService } from './course-content.service';
import { interactiveHtmlDocument } from './interactive-html';
import {
  HTML_PAGE_MIME,
  htmlPageDocument,
  htmlPageFileName,
  htmlPageFragment,
  renderHtmlPage,
  sanitizeHtmlPage,
} from './html-page';

/** The part of `fetch` reading a page needs, so tests can pass a fake. */
export type HtmlPageFetch = (url: string, init: RequestInit) => Promise<Response>;

/**
 * Publishes and reads the HTML pages of a section. A page is an `.html` FILE content: it goes
 * through the same three steps as any file (ask for the URL, PUT the bytes, confirm), already
 * sanitized and wrapped in a document that blocks scripts.
 */
@Injectable({ providedIn: 'root' })
export class CourseHtmlPageService {
  private readonly contents = inject(CourseContentService);
  private readonly relink = inject(ContentRelinkService);
  /** Overridable in tests; the storage is read without the app's cookies. */
  fetchFn: HtmlPageFetch = (url, init) => fetch(url, init);

  /**
   * Saves the page in a section or at course level. If the upload fails the pending record is
   * deleted on a best-effort basis, as with any file.
   */
  publish(
    courseCohortId: string,
    courseSectionId: string | undefined,
    title: string,
    fragment: string,
  ): Observable<CourseContent> {
    const document = htmlPageDocument(sanitizeHtmlPage(fragment).html, title);
    const file = new File([document], htmlPageFileName(title), { type: HTML_PAGE_MIME });
    return this.contents
      .create(courseCohortId, {
        type: 'FILE',
        title,
        courseSectionId,
        fileName: file.name,
        contentType: HTML_PAGE_MIME,
        size: file.size,
      })
      .pipe(
        switchMap(created => {
          const upload = created.upload;
          if (!upload) {
            return throwError(() => new Error('The backend did not return an upload URL.'));
          }
          const id = created.content.id;
          return this.contents.uploadBytes(upload.uploadUrl, file, upload.contentType).pipe(
            catchError((error: unknown) =>
              this.contents.deleteContent(id, { quiet: true }).pipe(
                catchError(() => of(undefined)),
                switchMap(() => throwError(() => error)),
              ),
            ),
            switchMap(() => this.contents.confirm(id)),
          );
        }),
      );
  }

  /**
   * Replaces a saved page with a new version in the same location, and moves every reading node
   * that showed the old one to the new one:
   * 1. the new version is uploaded (nothing else changes if that fails);
   * 2. the nodes are pointed at it (if that fails they go back to the old one and the new version
   *    is deleted, so the course stays as it was; an {@link HtmlPageReplaceError} says what of
   *    that undo did not work);
   * 3. the old version is deleted; if that fails the save still counts and it is reported.
   *
   * The cleanups never show the global toast: the editor explains the outcome in one message.
   */
  replace(
    courseCohortId: string,
    courseSectionId: string | undefined,
    previousContentId: string,
    title: string,
    fragment: string,
  ): Observable<HtmlPageReplacement> {
    return this.relink.nodesLinking(courseCohortId, previousContentId).pipe(
      switchMap(nodes =>
        this.publish(courseCohortId, courseSectionId, title, fragment).pipe(
          switchMap(content =>
            this.relink
              .link(nodes, content.id)
              .pipe(
                catchError((error: unknown) =>
                  this.undoRelink(nodes, previousContentId, content.id, error),
                ),
              )
              .pipe(
                switchMap(moved =>
                  this.contents.deleteContent(previousContentId, { quiet: true }).pipe(
                    map((): HtmlPageReplacement => ({
                      content,
                      relinkedNodes: moved.length,
                      previousRemoved: true,
                    })),
                    catchError(() =>
                      of<HtmlPageReplacement>({
                        content,
                        relinkedNodes: moved.length,
                        previousRemoved: false,
                      }),
                    ),
                  ),
                ),
              ),
          ),
        ),
      ),
    );
  }

  /**
   * Puts the nodes back on the old page after moving them failed, then fails with what could not
   * be undone. The new version is deleted only once every node is back: a node still on it would
   * show a deleted page.
   */
  private undoRelink(
    nodes: readonly LinkedNode[],
    previousContentId: string,
    newContentId: string,
    failure: unknown,
  ): Observable<never> {
    return this.relink.link(nodes, previousContentId).pipe(
      switchMap(() =>
        this.contents.deleteContent(newContentId, { quiet: true }).pipe(
          map(() => true),
          catchError(() => of(false)),
        ),
      ),
      map(newVersionRemoved => ({ nodesRestored: true, newVersionRemoved })),
      catchError(() => of({ nodesRestored: false, newVersionRemoved: false })),
      switchMap(undo =>
        throwError(
          () => new HtmlPageReplaceError(failure, undo.nodesRestored, undo.newVersionRemoved),
        ),
      ),
    );
  }

  /** The code of a saved page, as the editor works with it: the body, with its styles. */
  source(courseContentId: string): Observable<string> {
    return this.read(courseContentId).pipe(map(text => htmlPageFragment(text)));
  }

  /** Reads an interactive document without removing its inline scripts. */
  sourceInteractive(courseContentId: string): Observable<string> {
    return this.read(courseContentId);
  }

  /**
   * The page ready to show in a sandboxed frame, sanitized again on the way in.
   */
  render(courseContentId: string, title: string): Observable<string> {
    return this.read(courseContentId).pipe(map(text => renderHtmlPage(text, title)));
  }

  /** Reads an interactive activity without sanitizing its inline code, then applies its CSP. */
  renderInteractive(courseContentId: string): Observable<string> {
    return this.read(courseContentId).pipe(map(interactiveHtmlDocument));
  }

  /**
   * Reads the stored file with an `attachment` URL, so that URL opened on its own downloads the
   * file instead of showing it.
   */
  private read(courseContentId: string): Observable<string> {
    return this.contents.getDownloadUrl(courseContentId, false, { quiet: true }).pipe(
      switchMap(download =>
        from(
          this.fetchFn(download.url, { credentials: 'omit' }).then(response => {
            if (!response.ok) {
              throw new Error(`The page could not be read (status ${response.status}).`);
            }
            return response.text();
          }),
        ),
      ),
    );
  }
}

/** Outcome of {@link CourseHtmlPageService.replace}. */
export interface HtmlPageReplacement {
  content: CourseContent;
  /** Reading nodes that now show the new version. */
  relinkedNodes: number;
  /** False when the old version could not be deleted and still sits in the section. */
  previousRemoved: boolean;
}

/**
 * Failure of {@link CourseHtmlPageService.replace} once the new version was saved: its nodes
 * could not be moved to it. Says which part of the undo did not work, so the screen can tell the
 * professor what was left behind.
 */
export class HtmlPageReplaceError extends Error {
  constructor(
    /** The error that stopped the nodes from moving. */
    public readonly failure: unknown,
    /** False when some nodes could not go back to the old page; the new version is then kept. */
    public readonly nodesRestored: boolean,
    /** False when the new version could not be deleted and still sits in the section. */
    public readonly newVersionRemoved: boolean,
  ) {
    super('The reading nodes could not be moved to the new version of the page.', {
      cause: failure,
    });
    this.name = 'HtmlPageReplaceError';
  }
}
