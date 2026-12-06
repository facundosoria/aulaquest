import { ChangeDetectionStrategy, Component, computed, inject, input } from '@angular/core';

import { GenericPageLoading, GenericSkeleton } from '@2026-p4-fe/ui';

import { I18nPort, TPipe } from '../../../../core/i18n';
import { PageComponent } from '../../../../core/layout/page/page.component';
import { ErrorStateComponent } from '../../../../core/ui/error-state/error-state.component';
import { safeReturnUrl } from '../../../../core/utils/safe-return-url';

import { CohortContextFacade } from '../../data-access/cohort-context.facade';
import { type ContentPreview } from '../../data-access/content-preview';
import { CourseContent } from '../../data-access/course-content.models';
import { CourseContentService } from '../../data-access/course-content.service';
import { courseCodeMessage } from '../../data-access/http-error.utils';
import {
  entryNameOf,
  normalizeRepositoryPath,
  repositoryFilePreview,
} from '../../data-access/repository-browser.models';
import { ContentPreviewComponent } from '../../ui/content-preview/content-preview.component';

/**
 * Viewer page of one file of a published GitHub repository
 * (`/courses/:cohortId/repositories/:contentId/file?path=`). It reads like any material of the
 * course: the viewer of the course's files shows Markdown rendered, a CSV as a table and code as
 * text, read from the tree saved at the pinned commit. The way back is the page the user came from.
 */
@Component({
  selector: 'app-repository-file-page',
  standalone: true,
  imports: [
    ContentPreviewComponent,
    ErrorStateComponent,
    GenericPageLoading,
    GenericSkeleton,
    PageComponent,
    TPipe,
  ],
  template: `
    <app-page [title]="pageTitle()" [subtitle]="details()" [backLink]="backLink()">
      @if (contentsResource.error()) {
        <app-error-state
          [title]="'courses.preview.loadErrorTitle' | t"
          [description]="'courses.preview.loadErrorBody' | t"
          [retryLabel]="'courses.preview.retry' | t"
          (retry)="contentsResource.reload()"
        />
      } @else if (content() && filePath()) {
        @if (fileResource.error()) {
          <app-error-state
            [title]="'courses.repository.fileErrorTitle' | t"
            [description]="fileError()"
            [retryLabel]="'courses.preview.retry' | t"
            (retry)="fileResource.reload()"
          />
        } @else if (file(); as shown) {
          <!-- What it cannot show, binary or too large, it says as it does for any material. -->
          <app-content-preview
            [preview]="preview()"
            [title]="name()"
            [fileName]="name()"
            [showCopy]="true"
            [linkBase]="shown.htmlUrl"
          />
        } @else {
          <div class="preview-loading" role="status" aria-busy="true">
            <span class="visually-hidden">{{ 'courses.repository.loadingFile' | t }}</span>
            <generic-skeleton variant="card" />
          </div>
        }
      } @else if (isLoadingContent()) {
        <generic-page-loading [title]="'courses.repository.loading' | t" />
      } @else {
        <app-error-state
          [title]="'courses.repository.notFoundTitle' | t"
          [description]="'courses.repository.notFoundBody' | t"
        />
      }
    </app-page>
  `,
  styleUrl: './repository-file-page.component.css',
  changeDetection: ChangeDetectionStrategy.OnPush,
})
export class RepositoryFilePageComponent {
  private readonly contentService = inject(CourseContentService);
  private readonly facade = inject(CohortContextFacade);
  private readonly i18n = inject(I18nPort);

  /** Content identifier bound from the route parameter `:contentId`. */
  readonly contentId = input<string>();
  /** The file, from the root of the repository, from the query. */
  readonly path = input<string>();
  /** Section that holds the repository, from the query: it is looked up in that section's list. */
  readonly sectionId = input<string>();
  /** Page the user came from, offered as the way back when it is a local path. */
  readonly returnUrl = input<string>();

  private readonly cohortId = computed(() => this.facade.cohort()?.id);

  readonly contentsResource = this.contentService.listContents(
    () => this.cohortId(),
    () => this.sectionId(),
    () => !this.sectionId(),
    { quiet: true },
  );

  /** The published repository the file belongs to. */
  readonly content = computed<CourseContent | undefined>(() => {
    if (this.contentsResource.error()) return undefined;
    return (this.contentsResource.value() ?? []).find(
      item =>
        item.id === this.contentId() && item.status === 'READY' && item.type === 'GITHUB_REPO',
    );
  });

  readonly isLoadingContent = computed(() => !this.cohortId() || this.contentsResource.isLoading());

  readonly filePath = computed(() => normalizeRepositoryPath(this.path()) || null);
  readonly name = computed(() => entryNameOf(this.filePath() ?? ''));
  /** The `h1`: the name of the file, or the screen's name until the repository is found. */
  readonly pageTitle = computed(() => {
    this.i18n.lang();
    return this.content() && this.name()
      ? this.name()
      : this.i18n.t('courses.repository.routeTitle');
  });

  readonly fileResource = this.contentService.repositoryFile(
    () => this.content()?.id,
    () => this.filePath(),
  );

  /** The file read, once it is the one asked for; never read while the request failed. */
  readonly file = computed(() => {
    if (this.fileResource.error()) return undefined;
    const file = this.fileResource.value();
    return file?.path === this.filePath() ? file : undefined;
  });

  /** The file ready for its viewer, read once per file and not on every render. */
  readonly preview = computed((): ContentPreview => {
    const file = this.file();
    return file ? repositoryFilePreview(file) : { kind: 'none' };
  });

  /** «owner/name · path», like the details of a material; nothing until the repository is found. */
  readonly details = computed(() => {
    const repository = this.content()?.repository;
    return repository ? `${repository.owner}/${repository.name} · ${this.filePath() ?? ''}` : '';
  });

  readonly fileError = computed(() => {
    const error = this.fileResource.error();
    if (!error) return '';
    this.i18n.lang();
    return courseCodeMessage(error, this.i18n) ?? this.i18n.t('courses.repository.fileErrorBody');
  });

  /** Back to where the user came from, without its query, or to the course. */
  readonly backLink = computed(() => {
    const url = safeReturnUrl(this.returnUrl() ?? null)?.split(/[?#]/)[0];
    if (url) return url;
    const cohortId = this.cohortId();
    return cohortId ? `/courses/${cohortId}/general` : '/courses';
  });
}
