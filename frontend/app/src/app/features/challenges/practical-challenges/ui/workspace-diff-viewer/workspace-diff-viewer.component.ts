import {
  ChangeDetectionStrategy,
  Component,
  computed,
  effect,
  inject,
  input,
  signal,
} from '@angular/core';

import { GenericEmptyState, GenericSpinner, GenericTabItem, GenericTabs } from '@2026-p4-fe/ui';

import { I18nPort, TPipe } from '../../../../../core/i18n';
import { WorkspaceFileDto } from '../../data-access/practical-challenges.models';
import { WorkspaceFileDiffKind, diffFiles } from '../../data-access/workspace-draft.store';
import { MonacoDiffEditorComponent } from '../monaco/monaco-diff-editor.component';

/**
 * Resolves the content of a file by path.
 * @param files files to look into
 * @param path path to resolve
 * @returns the content, or an empty string when the file is absent
 */
const contentOf = (files: readonly WorkspaceFileDto[], path: string | undefined): string => {
  if (!path) {
    return '';
  }
  return files.find(file => file.path === path)?.content ?? '';
};

/**
 * Presentational viewer of the differences between the saved version and the
 * local working copy. It lists only the changed files and renders a Monaco
 * diff for the selected one. It never mutates either side.
 */
@Component({
  selector: 'app-workspace-diff-viewer',
  standalone: true,
  imports: [GenericEmptyState, GenericSpinner, GenericTabs, MonacoDiffEditorComponent, TPipe],
  template: `
    @if (changes().length === 0) {
      <generic-empty-state
        [title]="'practicalUi.diff.emptyTitle' | t"
        [description]="'practicalUi.diff.emptyDescription' | t"
      />
    } @else {
      <generic-tabs
        #changeTabsRef
        [tabs]="changeTabs()"
        [activeId]="activePath() ?? ''"
        (tabChange)="select($event.id)"
      />

      <div
        role="tabpanel"
        [id]="changeTabsRef.panelId(activePath() ?? '')"
        [attr.aria-labelledby]="changeTabsRef.tabId(activePath() ?? '')"
      >
        @defer {
          <app-monaco-diff-editor
            class="diff-viewer-editor"
            [original]="activeOriginal()"
            [modified]="activeModified()"
            [language]="language()"
          />
        } @placeholder {
          <div class="diff-viewer-loading">
            <generic-spinner size="sm" [label]="'practicalUi.diff.loading' | t" />
          </div>
        } @loading {
          <div class="diff-viewer-loading">
            <generic-spinner size="sm" [label]="'practicalUi.diff.loading' | t" />
          </div>
        }
      </div>
    }
  `,
  styleUrls: ['./workspace-diff-viewer.component.css'],
  changeDetection: ChangeDetectionStrategy.OnPush,
})
export class WorkspaceDiffViewerComponent {
  protected readonly i18n = inject(I18nPort);

  /**
   * Files of the saved version.
   */
  readonly original = input<readonly WorkspaceFileDto[]>([]);

  /**
   * Files of the local working copy.
   */
  readonly modified = input<readonly WorkspaceFileDto[]>([]);

  /**
   * Monaco language identifier of the compared code.
   */
  readonly language = input('plaintext');

  /**
   * Differences between both sides, ordered by path.
   */
  readonly changes = computed(() => diffFiles(this.original(), this.modified()));

  /**
   * Path of the file whose diff is currently shown.
   */
  readonly activePath = signal<string | undefined>(undefined);

  /** One tab per changed file, with the kind of change in words. */
  readonly changeTabs = computed<GenericTabItem[]>(() =>
    this.changes().map(change => ({
      id: change.path,
      label: `${this.basename(change.path)} · ${this.kindLabel(change.kind)}`,
    })),
  );

  /**
   * Original content of the active file, or an empty string when it is new.
   */
  readonly activeOriginal = computed(() => contentOf(this.original(), this.activePath()));

  /**
   * Modified content of the active file, or an empty string when it was removed.
   */
  readonly activeModified = computed(() => contentOf(this.modified(), this.activePath()));

  constructor() {
    effect(() => {
      const changes = this.changes();
      const active = changes.find(change => change.path === this.activePath()) ?? changes[0];
      this.activePath.set(active?.path);
    });
  }

  /**
   * Selects the file whose diff is shown.
   * @param path path of the file to compare
   */
  select(path: string): void {
    this.activePath.set(path);
  }

  /**
   * Last path segment of a file, used as its tab label.
   * @param path editor relative path of the file
   * @returns the file name
   */
  basename(path: string): string {
    const segments = path.split('/');
    return segments[segments.length - 1] || path;
  }

  /**
   * Human-readable label of a difference kind.
   * @param kind kind of difference
   * @returns the localized label
   */
  kindLabel(kind: WorkspaceFileDiffKind): string {
    this.i18n.lang();
    return this.i18n.t(`practicalUi.diffKind.${kind}`);
  }
}
