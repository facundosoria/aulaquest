import {
  ChangeDetectionStrategy,
  Component,
  computed,
  effect,
  input,
  output,
  signal,
} from '@angular/core';

import { GenericButton } from '@2026-p4-fe/ui';

import { TPipe } from '../../../../../core/i18n';

import { monacoLanguageForPath } from '../../data-access/language-registry';
import { WorkspaceFileDto } from '../../data-access/practical-challenges.models';
import { MonacoEditorComponent } from '../monaco/monaco-editor.component';

/**
 * A folder of the template explorer: a repository directory and the files it
 * holds.
 */
interface TemplateFolder {
  readonly dir: string;
  readonly files: readonly WorkspaceFileDto[];
}

/**
 * Repository directory of a path, i.e. everything before the last separator.
 * @param path repository relative path of the file
 * @returns the containing directory
 */
const dirname = (path: string): string => {
  const separator = path.lastIndexOf('/');
  return separator === -1 ? '' : path.slice(0, separator);
};

/**
 * Last path segment of a file.
 * @param path repository relative path of the file
 * @returns the file name
 */
const basename = (path: string): string => {
  const separator = path.lastIndexOf('/');
  return separator === -1 ? path : path.slice(separator + 1);
};

/**
 * Multi-file editor of the challenge template. It groups the working copy by
 * repository directory (a folder per `template/starter`, `template/tests/public`
 * and `template/tests/private`) and edits the selected file in a single,
 * lazily-loaded Monaco instance, so adding a file only appends it to the tree.
 *
 * Edits are live: every change in the editor is emitted upward so the container
 * can update (and locally persist) the working copy as the professor types. The
 * Guardar cambios button emits the active file again as an explicit save.
 */
@Component({
  selector: 'app-template-file-editor',
  standalone: true,
  imports: [MonacoEditorComponent, GenericButton, TPipe],
  template: `
    <section class="explorer">
      <p class="explorer-active-path">{{ activePath() ?? ('templateEditor.noFile' | t) }}</p>

      <div class="explorer-columns">
        <aside class="explorer-tree" [attr.aria-label]="'templateEditor.filesAria' | t">
          @for (folder of folders(); track folder.dir) {
            <div class="explorer-folder">
              <p class="explorer-folder-name">{{ folder.dir }}/</p>
              <ul class="explorer-files">
                @for (file of folder.files; track file.path) {
                  <li class="explorer-file">
                    <button
                      type="button"
                      class="explorer-file-button"
                      [class.explorer-file-button-active]="file.path === activePath()"
                      [title]="file.path"
                      (click)="selectFile(file.path)"
                    >
                      <span class="explorer-file-name">{{ basename(file.path) }}</span>
                      @if (isModified(file.path)) {
                        <span
                          class="explorer-dot"
                          [title]="'templateEditor.modified' | t"
                          [attr.aria-label]="'templateEditor.modified' | t"
                        ></span>
                      }
                    </button>
                    <generic-button variant="ghost" size="sm" (click)="remove(file.path)">
                      {{ 'templateEditor.remove' | t }}
                    </generic-button>
                  </li>
                }
              </ul>
            </div>
          }
        </aside>

        <div class="explorer-editor-area">
          @if (!activePath()) {
            <p class="explorer-empty">{{ 'templateEditor.empty' | t }}</p>
          }
          <app-monaco-editor
            class="explorer-editor"
            [value]="activeContent()"
            (valueChange)="onEditorChange($event)"
            [language]="activeLanguage()"
            [readOnly]="!activePath()"
          />
        </div>
      </div>
    </section>
  `,
  styleUrls: ['./template-file-editor.component.css'],
  changeDetection: ChangeDetectionStrategy.OnPush,
})
export class TemplateFileEditorComponent {
  /**
   * Working copy the container owns, grouped by directory in the explorer.
   */
  readonly files = input<readonly WorkspaceFileDto[]>([]);

  /**
   * Path the explorer must open. Lets the container reveal a file it just
   * added, so it opens without an extra click.
   */
  readonly selectedPath = input<string | undefined>(undefined);

  /**
   * Paths whose content differs from the saved template, flagged with a dot.
   */
  readonly modifiedPaths = input<readonly string[]>([]);

  /**
   * Emitted with the edited file and its new content, on every live edit and on
   * an explicit Guardar cambios.
   */
  readonly contentChange = output<{ path: string; content: string }>();

  /**
   * Emitted when the professor retires a file from the working copy.
   */
  readonly removeFile = output<string>();

  /**
   * Path of the file currently shown in the editor.
   */
  readonly activePath = signal<string | undefined>(undefined);

  /**
   * Template files grouped by repository directory, each folder and its files
   * ordered by path.
   */
  readonly folders = computed<TemplateFolder[]>(() => {
    const byDir = new Map<string, WorkspaceFileDto[]>();
    for (const file of this.files()) {
      const bucket = byDir.get(dirname(file.path)) ?? [];
      bucket.push(file);
      byDir.set(dirname(file.path), bucket);
    }
    return [...byDir.entries()]
      .sort(([a], [b]) => a.localeCompare(b))
      .map(([dir, files]) => ({
        dir,
        files: [...files].sort((a, b) => a.path.localeCompare(b.path)),
      }));
  });

  /**
   * Whether the editor has no files to display.
   */
  readonly hasNoFiles = computed(() => this.files().length === 0);

  /**
   * Content of the active file, resolved from the working copy.
   */
  readonly activeContent = computed(() => {
    const path = this.activePath();
    return path ? this.contentOf(path) : '';
  });

  /**
   * Monaco language identifier of the active file.
   */
  readonly activeLanguage = computed(() => monacoLanguageForPath(this.activePath() ?? ''));

  constructor() {
    // Keeps a valid selection: it keeps the current file while it exists and
    // falls back to the first one otherwise.
    effect(() => {
      const files = this.files();
      if (!files.some(file => file.path === this.activePath())) {
        this.activePath.set(files[0]?.path);
      }
    });

    // Reveals a file the container asks to open (for example, one just added).
    // It reads only the requested path, never the files, so editing a file does
    // not yank the editor back to the last revealed one.
    effect(() => {
      const selected = this.selectedPath();
      if (selected) {
        this.activePath.set(selected);
      }
    });
  }

  /**
   * Opens a file in the editor.
   * @param path repository relative path of the file
   */
  selectFile(path: string): void {
    this.activePath.set(path);
  }

  /**
   * Emits a live editor edit for the active file.
   * @param content current content of the active file
   */
  onEditorChange(content: string): void {
    const path = this.activePath();
    if (path) {
      this.contentChange.emit({ path, content });
    }
  }

  /**
   * Asks the container to retire a file from the working copy.
   * @param path repository relative path of the file
   */
  remove(path: string): void {
    this.removeFile.emit(path);
  }

  /**
   * Indicates whether a file differs from the saved template.
   * @param path repository relative path of the file
   * @returns whether the file was modified
   */
  isModified(path: string): boolean {
    return this.modifiedPaths().includes(path);
  }

  /**
   * Last path segment of a file, used as its explorer label.
   * @param path repository relative path of the file
   * @returns the file name
   */
  basename(path: string): string {
    return basename(path);
  }

  /**
   * Working-copy content of a file.
   * @param path repository relative path of the file
   * @returns the stored content, or an empty string when the file is gone
   */
  private contentOf(path: string): string {
    return this.files().find(file => file.path === path)?.content ?? '';
  }
}
