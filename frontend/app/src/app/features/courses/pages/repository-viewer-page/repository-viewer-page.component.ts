import { ChangeDetectionStrategy, Component, computed, inject, input, signal } from '@angular/core';
import { ActivatedRoute, Router, RouterLink } from '@angular/router';

import { finalize } from 'rxjs';

import {
  GenericButton,
  GenericButtonStyle,
  GenericCallout,
  GenericCard,
  GenericInput,
  GenericPageLoading,
} from '@2026-p4-fe/ui';

import { I18nPort, TPipe } from '../../../../core/i18n';
import { PageComponent } from '../../../../core/layout/page/page.component';
import { ToastService } from '../../../../core/services/toast.service';
import { ErrorStateComponent } from '../../../../core/ui/error-state/error-state.component';
import { safeReturnUrl } from '../../../../core/utils/safe-return-url';

import { CohortContextFacade } from '../../data-access/cohort-context.facade';
import {
  CourseContent,
  isPrivateRepository,
  validateGithubToken,
} from '../../data-access/course-content.models';
import { CourseContentService } from '../../data-access/course-content.service';
import { courseCodeMessage, isConnectionFailure } from '../../data-access/http-error.utils';
import {
  normalizeRepositoryPath,
  parentFolderOf,
  shortCommit,
} from '../../data-access/repository-browser.models';
import { RepositoryBrowserComponent } from '../../ui/repository-browser/repository-browser.component';

/**
 * Viewer page of a published GitHub repository (`/courses/:cohortId/repositories/:contentId`).
 * Students browse the tree saved at the pinned commit and read its files as text; the open folder
 * and file live in the query (`path`, `file`), so the browser's back button and a shared link
 * land on the same place. Whoever edits the course can move it to the latest commit.
 */
@Component({
  selector: 'app-repository-viewer-page',
  standalone: true,
  imports: [
    ErrorStateComponent,
    GenericButton,
    GenericButtonStyle,
    GenericCallout,
    GenericCard,
    GenericInput,
    GenericPageLoading,
    PageComponent,
    RepositoryBrowserComponent,
    RouterLink,
    TPipe,
  ],
  template: `
    <app-page [title]="pageTitle()" [subtitle]="details()" [backLink]="backLink()">
      @if (content(); as repository) {
        <div actions class="page-actions">
          @if (canWrite() && repository.courseSectionId; as sectionId) {
            <a
              genericButton
              variant="secondary"
              size="sm"
              [routerLink]="[
                '/courses',
                repository.courseCohortId,
                'general',
                'sections',
                sectionId,
                'repository',
              ]"
              [queryParams]="{ contentId: repository.id, returnUrl: currentUrl() }"
            >
              {{ 'courses.repository.editSelection' | t }}
            </a>
          }
          @if (canWrite()) {
            <generic-button
              variant="secondary"
              size="sm"
              [disabled]="refreshing()"
              (click)="requestRefresh(repository)"
            >
              {{
                (refreshing() ? 'courses.repository.refreshing' : 'courses.repository.refresh') | t
              }}
            </generic-button>
          }
          @if (repository.externalUrl; as url) {
            <a
              genericButton
              variant="primary"
              size="sm"
              [href]="url"
              target="_blank"
              rel="noopener noreferrer"
            >
              {{ 'courses.repository.openOnGithub' | t }}
              <span class="visually-hidden">{{ 'courses.resourceList.newTab' | t }}</span>
            </a>
          }
        </div>
      }

      @if (contentsResource.error()) {
        <app-error-state
          [title]="'courses.preview.loadErrorTitle' | t"
          [description]="'courses.preview.loadErrorBody' | t"
          [retryLabel]="'courses.preview.retry' | t"
          (retry)="contentsResource.reload()"
        />
      } @else if (content(); as repository) {
        @if (isPrivate()) {
          <p class="page-details">{{ 'courses.repository.privateNote' | t }}</p>
        }

        @if (tokenPanelOpen()) {
          <!-- Inline, not a modal: the token is a short form and the repository stays in sight. -->
          <generic-card padding="md">
            <section class="token-panel" aria-labelledby="repository-token-title">
              <h2 class="token-title" id="repository-token-title">
                {{ 'courses.repository.tokenTitle' | t }}
              </h2>
              <p class="page-details">{{ 'courses.repository.tokenSubtitle' | t }}</p>
              <generic-input
                type="password"
                autocomplete="off"
                [label]="'courses.repository.tokenLabel' | t"
                [error]="tokenError()"
                [value]="refreshToken()"
                (valueChange)="refreshToken.set($event)"
              />
              <div class="token-actions">
                <generic-button variant="ghost" (click)="closeTokenPanel()">
                  {{ 'courses.common.cancel' | t }}
                </generic-button>
                <generic-button
                  variant="primary"
                  [disabled]="!refreshToken().trim()"
                  (click)="confirmRefresh(repository)"
                >
                  {{ 'courses.repository.tokenConfirm' | t }}
                </generic-button>
              </div>
            </section>
          </generic-card>
        }
        @if (repository.repository?.treeTruncated) {
          <generic-callout tone="warning" [title]="'courses.repository.truncatedTitle' | t">
            <p>{{ 'courses.repository.truncatedBody' | t }}</p>
          </generic-callout>
        }

        <app-repository-browser
          [rootLabel]="rootLabel()"
          [folderPath]="folderPath()"
          [folder]="folderResource.value()"
          [folderLoading]="folderResource.isLoading()"
          [folderError]="folderError()"
          [shownPath]="shownPath()"
          [isReadme]="!openFile() && shownPath() !== null"
          [file]="fileResource.value()"
          [fileLoading]="fileResource.isLoading()"
          [fileError]="fileError()"
          (folderRequested)="openFolder($event)"
          (fileRequested)="openFileAt($event)"
          (folderRetry)="folderResource.reload()"
          (fileRetry)="fileResource.reload()"
        />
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
  styleUrl: './repository-viewer-page.component.css',
  changeDetection: ChangeDetectionStrategy.OnPush,
})
export class RepositoryViewerPageComponent {
  private readonly contentService = inject(CourseContentService);
  private readonly facade = inject(CohortContextFacade);
  private readonly i18n = inject(I18nPort);
  private readonly toast = inject(ToastService);
  private readonly router = inject(Router);
  private readonly route = inject(ActivatedRoute);

  /** Content identifier bound from the route parameter `:contentId`. */
  readonly contentId = input<string>();
  /** Section that holds the repository, from the query: it is looked up in that section's list. */
  readonly sectionId = input<string>();
  /** Page the user came from, offered as the way back when it is a local path. */
  readonly returnUrl = input<string>();
  /** Open folder, from the query; the root when missing. */
  readonly path = input<string>();
  /** Open file, from the query; the README of the folder is shown when missing. */
  readonly file = input<string>();

  private readonly cohortId = computed(() => this.facade.cohort()?.id);
  readonly canWrite = this.facade.canWriteContentRepository;

  readonly contentsResource = this.contentService.listContents(
    () => this.cohortId(),
    () => this.sectionId(),
    () => !this.sectionId(),
    { quiet: true },
  );

  /** The published repository; any other kind of content has another viewer. */
  readonly content = computed<CourseContent | undefined>(() => {
    if (this.contentsResource.error()) return undefined;
    return (this.contentsResource.value() ?? []).find(
      item =>
        item.id === this.contentId() && item.status === 'READY' && item.type === 'GITHUB_REPO',
    );
  });

  readonly isLoadingContent = computed(() => !this.cohortId() || this.contentsResource.isLoading());

  readonly folderPath = computed(() => normalizeRepositoryPath(this.path()));
  readonly openFile = computed(() => normalizeRepositoryPath(this.file()) || null);

  readonly folderResource = this.contentService.repositoryFolder(
    () => this.content()?.id,
    () => this.folderPath(),
  );

  /** The open file or, while none is, the README of the folder on screen. */
  readonly shownPath = computed<string | null>(() => {
    const open = this.openFile();
    if (open) return open;
    const folder = this.folderResource.value();
    return folder?.path === this.folderPath() ? (folder?.readmePath ?? null) : null;
  });

  readonly fileResource = this.contentService.repositoryFile(
    () => this.content()?.id,
    () => this.shownPath(),
  );

  readonly folderError = computed(() =>
    this.messageOf(this.folderResource.error(), 'courses.repository.folderErrorBody'),
  );
  readonly fileError = computed(() =>
    this.messageOf(this.fileResource.error(), 'courses.repository.fileErrorBody'),
  );

  /** The `h1`: the repository's title, or the screen's name until it is found. */
  readonly pageTitle = computed(() => {
    this.i18n.lang();
    return this.content()?.title ?? this.i18n.t('courses.repository.routeTitle');
  });

  /** `owner/name`, the root of the trail. */
  readonly rootLabel = computed(() => {
    const repository = this.content()?.repository;
    return repository ? `${repository.owner}/${repository.name}` : '';
  });

  readonly details = computed(() => {
    this.i18n.lang();
    const repository = this.content()?.repository;
    if (!repository) return '';
    return this.i18n.t('courses.repository.details', {
      name: `${repository.owner}/${repository.name}`,
      ref: repository.ref,
      commit: shortCommit(repository.commitSha),
    });
  });

  /** Back to where the user came from, without its query, or to the course. */
  readonly backLink = computed(() => {
    const url = safeReturnUrl(this.returnUrl() ?? null)?.split(/[?#]/)[0];
    if (url) return url;
    const cohortId = this.cohortId();
    return cohortId ? `/courses/${cohortId}/general` : '/courses';
  });

  readonly refreshing = signal(false);

  /** A private repository was published with a token that was not kept: refreshing asks again. */
  readonly isPrivate = computed(() => {
    const content = this.content();
    return content ? isPrivateRepository(content) : false;
  });
  readonly tokenPanelOpen = signal(false);
  /** This page, to come back to it from the repository board. */
  readonly currentUrl = (): string => this.router.url;
  /** Token pasted to refresh a private repository; cleared as soon as it is sent. */
  readonly refreshToken = signal('');
  readonly tokenError = signal('');

  /** Opens a folder; the README of that folder takes the place of any open file. */
  openFolder(path: string): void {
    this.navigate(path, null);
  }

  /** Opens a file, and the folder that holds it, so the list shows where it is. */
  openFileAt(path: string): void {
    this.navigate(parentFolderOf(path), path);
  }

  /** A public repository refreshes at once; a private one first asks for a token. */
  requestRefresh(content: CourseContent): void {
    if (!this.canWrite() || this.refreshing()) return;
    if (isPrivateRepository(content)) {
      this.tokenError.set('');
      this.tokenPanelOpen.set(true);
      return;
    }
    this.refresh(content);
  }

  confirmRefresh(content: CourseContent): void {
    const token = this.refreshToken().trim();
    const error = validateGithubToken(token);
    if (!token || error) {
      this.tokenError.set(error ? this.i18n.t(error) : '');
      return;
    }
    this.closeTokenPanel();
    this.refresh(content, token);
  }

  closeTokenPanel(): void {
    this.tokenPanelOpen.set(false);
    this.refreshToken.set('');
    this.tokenError.set('');
  }

  /**
   * Moves the repository to the latest commit of its branch. When the commit changed, the tree on
   * screen may not exist any more, so the browser goes back to the root. A one-off action: the
   * outcome is one toast, also for a failure (the request skips the global toast).
   */
  refresh(content: CourseContent, repositoryToken?: string): void {
    if (!this.canWrite() || this.refreshing()) return;
    const previous = content.repository?.commitSha;
    const previousIndexing = content.indexingStatus ?? null;
    this.refreshing.set(true);
    this.contentService
      .refreshRepository(content.id, repositoryToken)
      .pipe(finalize(() => this.refreshing.set(false)))
      .subscribe({
        next: updated => {
          const commit = updated.repository?.commitSha;
          const sameCommit = !commit || commit === previous;
          if (sameCommit) {
            // Courses retries a failed indexing on the same commit, and the list on screen may be
            // older than its answer: when the indexing state moved, the list is stale and this is
            // not "up to date".
            const indexingMoved = (updated.indexingStatus ?? null) !== previousIndexing;
            if (indexingMoved) this.contentsResource.reload();
            this.toast.info(
              this.i18n.t(
                indexingMoved && updated.indexingStatus === 'PENDING'
                  ? 'courses.repository.reindexing'
                  : 'courses.repository.upToDate',
              ),
            );
            return;
          }
          this.toast.success(
            this.i18n.t('courses.repository.refreshed', { commit: shortCommit(commit) }),
          );
          this.contentsResource.reload();
          this.navigate('', null);
          this.folderResource.reload();
        },
        error: (error: unknown) =>
          this.toast.error(
            isConnectionFailure(error)
              ? this.i18n.t('errors.connection')
              : this.messageOf(error, 'courses.repository.refreshErrorBody'),
          ),
      });
  }

  private navigate(path: string, file: string | null): void {
    void this.router.navigate([], {
      relativeTo: this.route,
      queryParams: { path: path || null, file },
      queryParamsHandling: 'merge',
    });
  }

  /** The text of the backend code, or this screen's own text: never the backend detail. */
  private messageOf(error: unknown, fallbackKey: string): string {
    if (!error) return '';
    this.i18n.lang();
    return courseCodeMessage(error, this.i18n) ?? this.i18n.t(fallbackKey);
  }
}
