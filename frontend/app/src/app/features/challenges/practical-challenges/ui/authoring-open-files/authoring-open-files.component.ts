import { ChangeDetectionStrategy, Component, input, output } from '@angular/core';

import { GenericButtonStyle } from '@2026-p4-fe/ui';

import { TPipe } from '../../../../../core/i18n';

import { WorkspaceFileDto } from '../../data-access/practical-challenges.models';

/** Compose kit controls until GenericTabs supports a close action for each file. */
@Component({
  selector: 'app-authoring-open-files',
  imports: [GenericButtonStyle, TPipe],
  template: `
    <!-- UI kit extension draft: docs/design/ui-kit-authoring-extensions.md -->
    <nav class="open-files" [attr.aria-label]="'practicalAuthoringV2.openFiles' | t">
      @if (explorerCollapsed()) {
        <button
          genericButton
          variant="ghost"
          class="explorer-toggle"
          size="sm"
          type="button"
          [title]="'practicalAuthoringV2.expandExplorer' | t"
          aria-controls="authoring-explorer"
          aria-expanded="false"
          (click)="explorerToggled.emit()"
        >
          <i class="codicon codicon-layout-sidebar-left" aria-hidden="true"></i>
          {{ 'practicalAuthoringV2.expandExplorerShort' | t }}
        </button>
      }
      @for (file of files(); track file.path) {
        <div class="open-file" [class.open-file-active]="file.path === selectedPath()">
          <button
            genericButton
            variant="quiet"
            size="sm"
            type="button"
            [title]="file.path"
            [attr.aria-pressed]="file.path === selectedPath()"
            (click)="selected.emit(file.path)"
          >
            <i class="codicon codicon-file-code" aria-hidden="true"></i>
            <span>{{ file.path.split('/').pop() }}</span>
            @if (modifiedPaths().includes(file.path)) {
              <span class="modified" [attr.aria-label]="'practicalAuthoringV2.modified' | t">
                •
              </span>
            }
          </button>
          <button
            genericButton
            variant="ghost"
            size="sm"
            iconOnly
            type="button"
            [attr.aria-label]="'practicalAuthoringV2.closeFile' | t: { path: file.path }"
            [title]="'practicalAuthoringV2.closeFile' | t: { path: file.path }"
            (click)="closed.emit(file.path)"
          >
            <i class="codicon codicon-close" aria-hidden="true"></i>
          </button>
        </div>
      }
    </nav>
  `,
  styleUrls: ['./authoring-open-files.component.css'],
  changeDetection: ChangeDetectionStrategy.OnPush,
})
export class AuthoringOpenFilesComponent {
  readonly files = input.required<readonly WorkspaceFileDto[]>();
  readonly selectedPath = input<string | null>(null);
  readonly modifiedPaths = input<readonly string[]>([]);
  readonly explorerCollapsed = input(false);
  readonly selected = output<string>();
  readonly closed = output<string>();
  readonly explorerToggled = output<void>();
}
