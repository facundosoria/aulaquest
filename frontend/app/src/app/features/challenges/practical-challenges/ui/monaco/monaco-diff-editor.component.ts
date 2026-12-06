import type { ElementRef } from '@angular/core';
import {
  AfterViewInit,
  ChangeDetectionStrategy,
  Component,
  OnDestroy,
  effect,
  inject,
  input,
  signal,
  viewChild,
} from '@angular/core';

import { TPipe } from '../../../../../core/i18n';
import type * as Monaco from 'monaco-editor/editor/editor.api';
import { MONACO_LOADER } from './monaco-loader';
import type { MonacoCore } from './monaco-setup';

/** Monaco once loaded (#2723): it is only read after the editor's `loadMonaco` resolved. */
let monaco: MonacoCore;

/**
 * Resolves the Monaco theme from the platform's `data-theme` attribute, the
 * same signal the CSS of the rest of the app reacts to. Unknown or absent
 * themes fall back to the light editor theme.
 * @returns the Monaco theme that matches the active app theme
 */
const readDomTheme = (): 'vs' | 'vs-dark' =>
  typeof document !== 'undefined' && document.documentElement.getAttribute('data-theme') === 'dark'
    ? 'vs-dark'
    : 'vs';

/**
 * Thin, Angular-native wrapper around the embedded Monaco diff editor, used to
 * show the differences between the saved version and the local working copy.
 *
 * Both sides are read-only: the comparison never edits the resolution. When
 * Monaco cannot be initialized, a fallback message is shown instead of a
 * surrogate comparison area.
 *
 * The theme follows the app theme directly from `data-theme` (like the CSS of
 * the surrounding UI) and the editor is rebuilt over its models when the theme
 * changes, because `monaco.editor.setTheme` does not always repaint editors
 * that already exist.
 */
@Component({
  selector: 'app-monaco-diff-editor',
  standalone: true,
  imports: [TPipe],
  template: `
    @if (editorUnavailable()) {
      <p class="monaco-diff-fallback">{{ 'monaco.diffUnavailable' | t }}</p>
    } @else {
      <div class="monaco-diff-host" #diffHost></div>
    }
  `,
  styleUrls: ['./monaco-diff-editor.component.css'],
  changeDetection: ChangeDetectionStrategy.OnPush,
})
export class MonacoDiffEditorComponent implements AfterViewInit, OnDestroy {
  private readonly loadMonaco = inject(MONACO_LOADER);

  /**
   * Content of the saved version, shown on the original side.
   */
  readonly original = input('');

  /**
   * Content of the local working copy, shown on the modified side.
   */
  readonly modified = input('');

  /**
   * Monaco language identifier of the compared code.
   */
  readonly language = input('plaintext');

  /**
   * Accepted for compatibility with existing components. The applied theme is
   * resolved from the app `data-theme` attribute, so this is not used to pick
   * the editor theme.
   */
  readonly theme = input('vs');

  /**
   * Whether Monaco failed to initialize, so the comparison cannot be offered.
   */
  readonly editorUnavailable = signal(false);

  /**
   * Re-rendered whenever `data-theme` changes, driving the theme effect.
   */
  private readonly domTheme = signal(readDomTheme());

  private readonly diffHost = viewChild<ElementRef<HTMLDivElement>>('diffHost');
  private editor?: Monaco.editor.IStandaloneDiffEditor;
  private originalModel?: Monaco.editor.ITextModel;
  private modifiedModel?: Monaco.editor.ITextModel;
  private observer: MutationObserver | null = null;
  private lastTheme: string | undefined;
  /** Destroyed before Monaco loaded: the comparison is never created. */
  private destroyed = false;

  private readonly contentSync = effect(() => {
    const original = this.original();
    const modified = this.modified();
    if (this.originalModel && this.originalModel.getValue() !== original) {
      this.originalModel.setValue(original);
    }
    if (this.modifiedModel && this.modifiedModel.getValue() !== modified) {
      this.modifiedModel.setValue(modified);
    }
  });

  private readonly languageSync = effect(() => {
    const language = this.language();
    if (this.originalModel) {
      monaco.editor.setModelLanguage(this.originalModel, language);
    }
    if (this.modifiedModel) {
      monaco.editor.setModelLanguage(this.modifiedModel, language);
    }
  });

  private readonly themeSync = effect(() => {
    const next = this.domTheme();
    if (this.editor && next !== this.lastTheme) {
      this.applyTheme();
    }
  });

  ngAfterViewInit(): void {
    const host = this.diffHost()?.nativeElement;
    if (!host) {
      this.editorUnavailable.set(true);
      return;
    }
    // Monaco is downloaded the first time an editor opens (#2723).
    void this.loadMonaco().then(
      core => {
        if (this.destroyed) return;
        monaco = core;
        this.initDiff(host);
      },
      () => this.editorUnavailable.set(true),
    );
  }

  private initDiff(host: HTMLElement): void {
    try {
      this.originalModel = monaco.editor.createModel(this.original(), this.language());
      this.modifiedModel = monaco.editor.createModel(this.modified(), this.language());
      this.editor = monaco.editor.createDiffEditor(host, {
        readOnly: true,
        originalEditable: false,
        renderSideBySide: true,
        minimap: { enabled: false },
        automaticLayout: true,
        scrollBeyondLastLine: false,
        theme: readDomTheme(),
      });
      this.editor.setModel({ original: this.originalModel, modified: this.modifiedModel });
      this.lastTheme = readDomTheme();
      this.observeTheme();
    } catch {
      this.editorUnavailable.set(true);
    }
  }

  /**
   * Watches the app `data-theme` attribute directly, so the comparison rebuilds
   * exactly when the theme changes, independent of change detection.
   */
  private observeTheme(): void {
    if (typeof MutationObserver === 'undefined' || typeof document === 'undefined') {
      return;
    }
    this.observer = new MutationObserver(() => this.domTheme.set(readDomTheme()));
    this.observer.observe(document.documentElement, {
      attributes: true,
      attributeFilter: ['data-theme'],
    });
  }

  /**
   * Rebuilds the comparison over the same models when the app theme changes.
   * On failure the previous editor is kept so the comparison is never lost.
   */
  private applyTheme(): void {
    const host = this.diffHost()?.nativeElement;
    const originalModel = this.originalModel;
    const modifiedModel = this.modifiedModel;
    if (!host || !originalModel || !modifiedModel) {
      return;
    }
    try {
      this.editor?.dispose();
      this.editor = monaco.editor.createDiffEditor(host, {
        readOnly: true,
        originalEditable: false,
        renderSideBySide: true,
        minimap: { enabled: false },
        automaticLayout: true,
        scrollBeyondLastLine: false,
        theme: readDomTheme(),
      });
      this.editor.setModel({ original: originalModel, modified: modifiedModel });
      this.lastTheme = readDomTheme();
    } catch {
      // Keep the previous editor: a theme rebuild must never hide the comparison.
    }
  }

  ngOnDestroy(): void {
    this.destroyed = true;
    this.observer?.disconnect();
    this.observer = null;
    this.editor?.dispose();
    this.originalModel?.dispose();
    this.modifiedModel?.dispose();
    this.editor = undefined;
    this.originalModel = undefined;
    this.modifiedModel = undefined;
  }
}
