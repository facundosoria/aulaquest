import { Injectable, inject, signal } from '@angular/core';

import { HttpGenericService, skipErrorToast } from '../../../../core/http';

import { CONTENTS_PATH } from './content-catalog.service';
import { TeacherContent } from './content-catalog.models';

/**
 * Builds the endpoint of the professor's own preview of a content, without
 * revealing anyone else's (HU60 CA5).
 * @param contentId the content to preview
 * @returns the `teacher-view` endpoint
 */
export const teacherViewEndpoint = (contentId: string): string =>
  `${CONTENTS_PATH}/${contentId}/teacher-view`;

/**
 * Access to a single content as its owning professor sees it: every question,
 * with its correction key (HU15). No component of this feature reads that
 * key; it only reaches the wire to keep the DTO faithful to the contract.
 */
@Injectable({ providedIn: 'root' })
export class TeacherContentViewService {
  private readonly httpService = inject(HttpGenericService);
  private readonly contentId = signal<string | undefined>(undefined);

  /** The previewed content, or undefined until {@link view} is called. */
  readonly content = this.httpService.resource<TeacherContent>(() => {
    const id = this.contentId();
    return id ? { url: teacherViewEndpoint(id), context: skipErrorToast() } : undefined;
  });

  /**
   * Selects which content to preview.
   * @param contentId the content to load
   */
  view(contentId: string): void {
    this.contentId.set(contentId);
  }
}
