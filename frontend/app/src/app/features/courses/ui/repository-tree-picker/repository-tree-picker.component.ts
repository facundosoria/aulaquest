import { NgTemplateOutlet } from '@angular/common';
import { ChangeDetectionStrategy, Component, inject, input, output, signal } from '@angular/core';

import { GenericCheckbox, GenericIcon, GenericIconButton } from '@2026-p4-fe/ui';

import { I18nPort, TPipe } from '../../../../core/i18n';

import { formatFileSize } from '../../data-access/course-content.models';
import {
  RepositoryTreeNode,
  selectedCount,
  toggled,
} from '../../data-access/repository-selection.models';

/**
 * Tree of a repository with a check per file and per folder, to choose what students see. A folder
 * checks or clears everything inside; one chosen in part says how many of its files are in, in
 * text, since the kit check has no mixed state. Read-only, it lists the tree as students will see
 * it. Folders open and close with their own button, so every row is reachable with Tab.
 *
 * TODO(ui-kit#tree): replace with a kit tree with checks (GenericTreeView) once it exists.
 */
@Component({
  selector: 'app-repository-tree-picker',
  standalone: true,
  imports: [GenericCheckbox, GenericIcon, GenericIconButton, NgTemplateOutlet, TPipe],
  template: `
    <ng-template #level let-nodes>
      <ul class="tree">
        @for (node of nodes; track node.entry.path) {
          <li>
            <div class="row">
              @if (node.entry.type === 'DIRECTORY') {
                <button
                  genericIconButton
                  size="sm"
                  type="button"
                  class="toggle"
                  [attr.aria-expanded]="isOpen(node)"
                  [attr.aria-label]="
                    (isOpen(node)
                      ? 'courses.repositorySelection.collapseFolder'
                      : 'courses.repositorySelection.expandFolder'
                    ) | t: { name: node.entry.name }
                  "
                  (click)="toggleOpen(node)"
                >
                  <generic-icon name="chevron" [size]="16" />
                </button>
              } @else {
                <span class="toggle-space" aria-hidden="true"></span>
              }
              @if (readonly()) {
                <generic-icon
                  class="kind"
                  [name]="node.entry.type === 'DIRECTORY' ? 'folder' : 'scroll'"
                  [size]="16"
                  aria-hidden="true"
                />
                <span class="name">{{ node.entry.name }}</span>
                <span class="meta">{{ meta(node) }}</span>
              } @else {
                <generic-checkbox
                  class="check"
                  [label]="node.entry.name"
                  [description]="meta(node)"
                  [disabled]="disabled()"
                  [checked]="isChecked(node)"
                  (checkedChange)="check(node, $event)"
                />
              }
            </div>
            @if (node.entry.type === 'DIRECTORY' && isOpen(node)) {
              <ng-container
                *ngTemplateOutlet="level; context: { $implicit: node.children }"
              ></ng-container>
            }
          </li>
        }
      </ul>
    </ng-template>

    <div class="picker" role="group" [attr.aria-label]="label()">
      <ng-container *ngTemplateOutlet="level; context: { $implicit: nodes() }"></ng-container>
    </div>
  `,
  styleUrl: './repository-tree-picker.component.css',
  changeDetection: ChangeDetectionStrategy.OnPush,
})
export class RepositoryTreePickerComponent {
  /** The tree to show, folders first. */
  readonly nodes = input.required<readonly RepositoryTreeNode[]>();
  /** Files that are chosen. */
  readonly selected = input<ReadonlySet<string>>(new Set());
  /** Accessible name of the whole tree. */
  readonly label = input.required<string>();
  /** Lists the tree without checks, as students will see it. */
  readonly readonly = input(false);
  readonly disabled = input(false);
  /** The files chosen after a check changed. */
  readonly selectedChange = output<Set<string>>();

  private readonly i18n = inject(I18nPort);

  /** Folders the person opened; the tree starts closed, so a large repository stays short. */
  private readonly opened = signal<ReadonlySet<string>>(new Set());

  isOpen(node: RepositoryTreeNode): boolean {
    return this.opened().has(node.entry.path);
  }

  toggleOpen(node: RepositoryTreeNode): void {
    const next = new Set(this.opened());
    if (next.has(node.entry.path)) next.delete(node.entry.path);
    else next.add(node.entry.path);
    this.opened.set(next);
  }

  /** A folder is checked when every file inside is chosen; an empty folder never is. */
  isChecked(node: RepositoryTreeNode): boolean {
    return node.files.length > 0 && selectedCount(node, this.selected()) === node.files.length;
  }

  check(node: RepositoryTreeNode, checked: boolean): void {
    this.selectedChange.emit(toggled(this.selected(), node, checked));
  }

  /** A file says its size; a folder how many of its files are chosen, or how many it holds. */
  meta(node: RepositoryTreeNode): string {
    this.i18n.lang();
    if (node.entry.type === 'FILE') {
      return node.entry.size === null ? '' : formatFileSize(node.entry.size);
    }
    const total = node.files.length;
    if (this.readonly()) return this.i18n.t('courses.repositorySelection.folderFiles', { total });
    return this.i18n.t('courses.repositorySelection.folderChosen', {
      chosen: selectedCount(node, this.selected()),
      total,
    });
  }
}
