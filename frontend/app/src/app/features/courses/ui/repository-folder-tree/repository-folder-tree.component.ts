import { ChangeDetectionStrategy, Component, computed, inject, input, signal } from '@angular/core';
import { Router, RouterLink } from '@angular/router';

import { GenericButton, GenericButtonStyle, GenericIcon, GenericSkeleton } from '@2026-p4-fe/ui';

import { TPipe } from '../../../../core/i18n';

import { CourseContentService } from '../../data-access/course-content.service';
import { RepositoryEntry } from '../../data-access/repository-browser.models';

/**
 * One folder of a published GitHub repository as a list that opens in place: a folder opens its
 * own level under it, read from the backend only when it is opened, and a file opens in the viewer
 * of the course's materials, with the way back to this page. It reads the tree saved at the pinned
 * commit, never GitHub.
 *
 * TODO(ui-kit#tree): replace with a kit tree view once it exists.
 */
@Component({
  selector: 'app-repository-folder-tree',
  standalone: true,
  imports: [GenericButton, GenericButtonStyle, GenericIcon, GenericSkeleton, RouterLink, TPipe],
  template: `
    @if (folder.error()) {
      <p class="state">
        {{ 'courses.repository.folderErrorTitle' | t }}.
        {{ 'courses.repository.folderErrorBody' | t }}
        <generic-button variant="link" size="sm" (click)="folder.reload()">
          {{ 'courses.repository.retry' | t }}
        </generic-button>
      </p>
    } @else if (folder.isLoading() && entries().length === 0) {
      <div class="state" role="status">
        <span class="visually-hidden">{{ 'courses.repository.loadingFolder' | t }}</span>
        <generic-skeleton variant="text" [lines]="2" />
      </div>
    } @else if (entries().length === 0) {
      <p class="state">{{ 'courses.repository.emptyFolderTitle' | t }}</p>
    } @else {
      <ul class="tree" [attr.aria-label]="label() || null">
        @for (entry of entries(); track entry.path) {
          <li>
            @if (entry.type === 'DIRECTORY') {
              <button
                genericButton
                type="button"
                variant="ghost"
                size="sm"
                class="entry"
                [attr.aria-expanded]="isOpen(entry)"
                (click)="toggle(entry)"
              >
                <generic-icon class="chevron" name="chevron" [size]="16" aria-hidden="true" />
                <generic-icon class="kind" name="folder" [size]="16" aria-hidden="true" />
                <span class="name">{{ entry.name }}</span>
              </button>
              @if (isOpen(entry)) {
                <app-repository-folder-tree
                  [contentId]="contentId()"
                  [cohortId]="cohortId()"
                  [sectionId]="sectionId()"
                  [path]="entry.path"
                />
              }
            } @else {
              <a
                genericButton
                variant="ghost"
                size="sm"
                class="entry"
                [routerLink]="['/courses', cohortId(), 'repositories', contentId(), 'file']"
                [queryParams]="fileQuery(entry)"
                [attr.aria-label]="'courses.resourceList.openFileAria' | t: { title: entry.name }"
              >
                <span class="chevron-space" aria-hidden="true"></span>
                <generic-icon class="kind" name="scroll" [size]="16" aria-hidden="true" />
                <span class="name">{{ entry.name }}</span>
              </a>
            }
          </li>
        }
      </ul>
    }
  `,
  styleUrl: './repository-folder-tree.component.css',
  changeDetection: ChangeDetectionStrategy.OnPush,
})
export class RepositoryFolderTreeComponent {
  /** The GITHUB_REPO content. */
  readonly contentId = input.required<string>();
  readonly cohortId = input.required<string>();
  /** Section of the content: the viewer looks the repository up in its list. */
  readonly sectionId = input<string | null>(null);
  /** The folder listed here, from the root; the empty path is the root. */
  readonly path = input('');
  /** Accessible name of the list; only the root names it. */
  readonly label = input('');

  private readonly router = inject(Router);

  protected readonly folder = inject(CourseContentService).repositoryFolder(
    () => this.contentId(),
    () => this.path(),
  );

  /** The entries of the folder, folders first; none while it fails, so value() is never read then. */
  protected readonly entries = computed<readonly RepositoryEntry[]>(() =>
    this.folder.error() ? [] : (this.folder.value()?.entries ?? []),
  );

  /** Folders open under this level; every folder starts closed. */
  private readonly opened = signal<ReadonlySet<string>>(new Set());

  isOpen(entry: RepositoryEntry): boolean {
    return this.opened().has(entry.path);
  }

  toggle(entry: RepositoryEntry): void {
    const next = new Set(this.opened());
    if (next.has(entry.path)) next.delete(entry.path);
    else next.add(entry.path);
    this.opened.set(next);
  }

  /** The viewer reads the file and comes back to this page. */
  protected fileQuery(entry: RepositoryEntry): Record<string, string | null> {
    return { path: entry.path, sectionId: this.sectionId(), returnUrl: this.router.url };
  }
}
