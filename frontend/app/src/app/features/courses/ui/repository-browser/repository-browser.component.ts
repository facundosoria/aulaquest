import { ChangeDetectionStrategy, Component, computed, inject, input, output } from '@angular/core';

import {
  GenericBreadcrumb,
  GenericBreadcrumbItem,
  GenericButton,
  GenericCallout,
  GenericEmptyState,
  GenericListItem,
  GenericSkeleton,
} from '@2026-p4-fe/ui';

import { I18nPort, TPipe } from '../../../../core/i18n';

import { type ContentPreview } from '../../data-access/content-preview';
import { formatFileSize } from '../../data-access/course-content.models';
import {
  RepositoryEntry,
  RepositoryFile,
  RepositoryFolder,
  entryNameOf,
  folderTrail,
  repositoryFilePreview,
} from '../../data-access/repository-browser.models';
import { ContentPreviewComponent } from '../content-preview/content-preview.component';

/**
 * Presentational browser of a published GitHub repository: the trail of folders, the open folder
 * and, next to it, the open file or the README of the folder. It only shows what it is given and
 * says what the person wants to open; the page reads the backend and keeps the place in the URL.
 */
@Component({
  selector: 'app-repository-browser',
  standalone: true,
  imports: [
    GenericBreadcrumb,
    GenericButton,
    GenericCallout,
    ContentPreviewComponent,
    GenericEmptyState,
    GenericListItem,
    GenericSkeleton,
    TPipe,
  ],
  template: `
    <generic-breadcrumb
      [items]="trail()"
      [navLabel]="'courses.repository.trailAria' | t"
      (itemClick)="folderRequested.emit($event.id)"
    />

    <div class="browser">
      <section
        class="folder"
        aria-labelledby="repository-folder-title"
        [attr.aria-busy]="folderLoading()"
      >
        <h2 id="repository-folder-title" class="panel-title">
          {{ 'courses.repository.folderTitle' | t }}
        </h2>
        @if (folderError()) {
          <generic-callout tone="danger" [title]="'courses.repository.folderErrorTitle' | t">
            <p>{{ folderError() }}</p>
            <generic-button variant="secondary" size="sm" (click)="folderRetry.emit()">
              {{ 'courses.repository.retry' | t }}
            </generic-button>
          </generic-callout>
        } @else if (folderLoading() && !folder()) {
          <div role="status">
            <span class="visually-hidden">{{ 'courses.repository.loadingFolder' | t }}</span>
            <generic-skeleton variant="text" [lines]="6" />
          </div>
        } @else if (entries().length === 0) {
          <generic-empty-state
            [title]="'courses.repository.emptyFolderTitle' | t"
            [description]="'courses.repository.emptyFolderBody' | t"
          />
        } @else {
          <div role="list" [attr.aria-label]="'courses.repository.entriesAria' | t">
            @for (entry of entries(); track entry.path) {
              <generic-list-item
                [title]="entry.name"
                [icon]="entry.type === 'DIRECTORY' ? 'folder' : 'scroll'"
                clickable
                [active]="isOpen(entry)"
                (itemClick)="open(entry)"
              >
                <!-- The kind and the size at the end of the row, as the design lays it out. -->
                <span trailing class="entry-meta">{{ entryMeta(entry) }}</span>
              </generic-list-item>
            }
          </div>
        }
      </section>

      <section
        class="file"
        aria-labelledby="repository-file-title"
        [attr.aria-busy]="fileLoading()"
      >
        <h2 id="repository-file-title" class="panel-title">
          @if (shownPath(); as path) {
            {{
              (isReadme() ? 'courses.repository.readmeTitle' : 'courses.repository.fileTitle')
                | t: { name: nameOf(path) }
            }}
          } @else {
            {{ 'courses.repository.noFileTitle' | t }}
          }
        </h2>
        @if (!shownPath()) {
          <generic-empty-state
            [title]="'courses.repository.noFileHeading' | t"
            [description]="'courses.repository.noFileBody' | t"
          />
        } @else if (fileError()) {
          <generic-callout tone="danger" [title]="'courses.repository.fileErrorTitle' | t">
            <p>{{ fileError() }}</p>
            <generic-button variant="secondary" size="sm" (click)="fileRetry.emit()">
              {{ 'courses.repository.retry' | t }}
            </generic-button>
          </generic-callout>
        } @else if (fileLoading() || !file()) {
          <div role="status">
            <span class="visually-hidden">{{ 'courses.repository.loadingFile' | t }}</span>
            <generic-skeleton variant="card" />
          </div>
        } @else if (file(); as shown) {
          @if (shown.previewable && shown.content !== null) {
            <!-- The same viewer as the file page: Markdown rendered, a CSV as a table, code as text. -->
            <app-content-preview
              [preview]="filePreview()"
              [title]="nameOf(shown.path)"
              [fileName]="shown.path"
              [showCopy]="true"
              [linkBase]="shown.htmlUrl"
            />
          } @else {
            <generic-empty-state
              [title]="
                (shown.reason === 'TOO_LARGE'
                  ? 'courses.repository.tooLargeTitle'
                  : 'courses.repository.binaryTitle'
                ) | t
              "
              [description]="'courses.repository.onlyOnGithub' | t"
            />
          }
          <a class="github-link" [href]="shown.htmlUrl" target="_blank" rel="noopener noreferrer">
            {{ 'courses.repository.openFileOnGithub' | t }}
            <span class="visually-hidden">{{ 'courses.resourceList.newTab' | t }}</span>
          </a>
        }
      </section>
    </div>
  `,
  styleUrl: './repository-browser.component.css',
  changeDetection: ChangeDetectionStrategy.OnPush,
})
export class RepositoryBrowserComponent {
  /** Name of the root of the trail: the repository. */
  readonly rootLabel = input.required<string>();
  /** Path of the open folder; the empty path is the root. */
  readonly folderPath = input('');
  readonly folder = input<RepositoryFolder | undefined>(undefined);
  readonly folderLoading = input(false);
  /** Message of a failed folder read, already translated; empty when it did not fail. */
  readonly folderError = input('');
  /** Path of the file on the right: the open one, or the README of the folder. */
  readonly shownPath = input<string | null>(null);
  /** True when the file on the right is the README shown by default, not one the person opened. */
  readonly isReadme = input(false);
  readonly file = input<RepositoryFile | undefined>(undefined);
  readonly fileLoading = input(false);
  /** Message of a failed file read, already translated; empty when it did not fail. */
  readonly fileError = input('');

  /** A folder to open, by path; the empty path is the root. */
  readonly folderRequested = output<string>();
  /** A file to open, by path. */
  readonly fileRequested = output<string>();
  readonly folderRetry = output<void>();
  readonly fileRetry = output<void>();

  private readonly i18n = inject(I18nPort);

  readonly trail = computed<GenericBreadcrumbItem[]>(() =>
    folderTrail(this.rootLabel(), this.folderPath()).map(step => ({
      id: step.path,
      label: step.label,
    })),
  );

  readonly entries = computed<readonly RepositoryEntry[]>(() => this.folder()?.entries ?? []);

  protected open(entry: RepositoryEntry): void {
    if (entry.type === 'DIRECTORY') {
      this.folderRequested.emit(entry.path);
    } else {
      this.fileRequested.emit(entry.path);
    }
  }

  protected entryMeta(entry: RepositoryEntry): string {
    this.i18n.lang();
    if (entry.type === 'DIRECTORY') return this.i18n.t('courses.repository.folder');
    const size = entry.size === null ? '' : formatFileSize(entry.size);
    if (this.isOpen(entry)) return this.i18n.t('courses.repository.openFile', { size });
    return size || this.i18n.t('courses.repository.file');
  }

  /** The file the person opened, not the README shown by default. */
  protected isOpen(entry: RepositoryEntry): boolean {
    return entry.type !== 'DIRECTORY' && !this.isReadme() && entry.path === this.shownPath();
  }

  /** The open file ready for its viewer, read once per file and not on every render. */
  protected readonly filePreview = computed((): ContentPreview => {
    const file = this.file();
    return file ? repositoryFilePreview(file) : { kind: 'none' };
  });

  protected nameOf(path: string): string {
    return entryNameOf(path);
  }
}
