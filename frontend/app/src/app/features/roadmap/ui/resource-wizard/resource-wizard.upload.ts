import { Observable, catchError, concat, defer, map, of, switchMap, throwError } from 'rxjs';

import { putFileToPresignedUrlWithProgress } from '../../../../core/http/presigned-upload-progress';
import { mimeTypeFor } from '../../../courses/data-access/course-content.models';
import type { CourseContentService } from '../../../courses/data-access/course-content.service';

/**
 * What a file upload of the wizard reports, in order: the pending content exists (so it can be
 * deleted if the upload is dropped), the percentage of the bytes sent, and the content confirmed.
 */
export type ResourceUploadEvent =
  | { readonly kind: 'created'; readonly contentId: string }
  | { readonly kind: 'progress'; readonly percent: number }
  | { readonly kind: 'done'; readonly contentId: string; readonly rowVersion: number | undefined };

/**
 * Uploads a file of the wizard as a Courses file: create the pending content, PUT the bytes with
 * progress, then confirm it. It is the same steps as `CourseContentService.publish` for a file; only
 * the PUT reports progress (the course editor keeps its own). Nothing is created until subscribed.
 * If anything after creation fails, the pending content is deleted best effort and the original
 * error goes on.
 */
export function uploadResourceFile(
  contents: CourseContentService,
  courseCohortId: string,
  courseSectionId: string | undefined,
  file: File,
  title: string,
): Observable<ResourceUploadEvent> {
  return defer(() => {
    const contentType = mimeTypeFor(file.name);
    if (!contentType)
      return throwError(() => new Error('A file with an accepted type is required.'));
    return contents
      .create(courseCohortId, {
        type: 'FILE',
        title,
        fileName: file.name,
        contentType,
        size: file.size,
        ...(courseSectionId ? { courseSectionId } : {}),
      })
      .pipe(
        switchMap(created => {
          const contentId = created.content.id;
          const afterCreate$ = defer(() => {
            const upload = created.upload;
            if (!upload)
              return throwError(() => new Error('The backend did not return an upload URL.'));
            const bytes$ = putFileToPresignedUrlWithProgress(
              upload.uploadUrl,
              file,
              upload.contentType,
            ).pipe(map((percent): ResourceUploadEvent => ({ kind: 'progress', percent })));
            const confirmed$ = defer(() => contents.confirm(contentId)).pipe(
              map((content): ResourceUploadEvent => ({
                kind: 'done',
                contentId: content.id,
                rowVersion: content.rowVersion,
              })),
            );
            return concat(
              of<ResourceUploadEvent>({ kind: 'created', contentId }),
              bytes$,
              confirmed$,
            );
          });
          return afterCreate$.pipe(
            catchError((error: unknown) =>
              defer(() => contents.deleteContent(contentId, { quiet: true })).pipe(
                catchError(() => of(undefined)),
                switchMap(() => throwError(() => error)),
              ),
            ),
          );
        }),
      );
  });
}
