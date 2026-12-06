import type { ElementRef } from '@angular/core';
import {
  AfterViewInit,
  ChangeDetectionStrategy,
  Component,
  OnDestroy,
  effect,
  inject,
  input,
  model,
  output,
  signal,
  viewChild,
} from '@angular/core';

import { GenericButton, GenericEmptyState } from '@2026-p4-fe/ui';

import { TPipe } from '../../../../../core/i18n';
import type * as Monaco from 'monaco-editor/editor/editor.api';
import { MONACO_LOADER } from './monaco-loader';
import type { MonacoCore } from './monaco-setup';

/** Monaco once loaded (#2723): it is only read after the editor's `loadMonaco` resolved. */
let monaco: MonacoCore;

/** A text selection of the editor, as offsets of the whole text. */
export interface EditorSelection {
  readonly text: string;
  readonly start: number;
  readonly end: number;
}

/** Tone of a marked range; the tag always names what the tone means. */
export type LineMarkTone = 'warning' | 'success' | 'danger';

/** A range of whole lines marked in the editor, with the tag shown on it. */
export interface LineMark {
  readonly from: number;
  readonly to: number;
  readonly label: string;
  /** Color of the range and its tag; `warning` when absent. */
  readonly tone?: LineMarkTone;
  /** Longer explanation, shown on hover over the marked lines and the tag; keeps the tag short. */
  readonly detail?: string;
}

/** A range of whole lines, from 1. */
export interface LineSpan {
  readonly from: number;
  readonly to: number;
}

/** Where an error marker goes: a character offset, or a line and column from 1. */
export interface EditorErrorMarker {
  readonly offset?: number;
  readonly line?: number;
  readonly column?: number;
  readonly message: string;
}

/** Whether the edits of the text can be undone and redone, for undo and redo buttons. */
export interface EditorHistory {
  readonly canUndo: boolean;
  readonly canRedo: boolean;
}

/** Owner of the error markers the parent asks for. */
/** Pixels the editor adds under its last line when it grows with its text. */
const TEXT_PADDING = 12;

const ERROR_MARKER_OWNER = 'app.error-marker';

/** Prefix of the overlay widgets that tag the marked lines. */
const LINE_MARK_TAG_ID = 'app.line-mark-tag.';

/** Id of Monaco's content hover controller (`ContentHoverController.ID`). */
const CONTENT_HOVER_ID = 'editor.contrib.contentHover';
/** `HoverStartMode.Immediate`: no delay. */
const HOVER_IMMEDIATE = 1;
/** `HoverStartSource.Keyboard`: the hover stays while the pointer is off the code, on the tag. */
const HOVER_FROM_KEYBOARD = 2;

/** The part of Monaco's content hover controller the line-mark tags use. */
interface ContentHover extends Monaco.editor.IEditorContribution {
  showContentHover(range: Monaco.Range, mode: number, source: number, focus: boolean): void;
  hideContentHover?(): void;
}

/** Pixels between a tag and the right edge of the code area. */
const TAG_GAP = 8;

/** Id of the content widget and of the editor action of the selection. */
const SELECTION_ACTION_ID = 'app.selection-action';

/** Class of the fragments that match the highlight pattern. */
const HIGHLIGHT_CLASS = 'monaco-highlight';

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
 * Thin, Angular-native wrapper around the embedded Monaco editor.
 *
 * Declarative inputs drive the created editor instance; edits flow back
 * through the `value` model input. The resolution space exists only through
 * this embedded IDE: when Monaco cannot be initialized, an error state is
 * shown instead of a surrogate writing area.
 *
 * The theme follows the app theme directly from `data-theme`, watched with a
 * `MutationObserver` like the surrounding CSS, so it updates instantly when the
 * theme changes without depending on Angular change detection. The editor is
 * recreated over a persistent model (keeping the content) whenever the theme
 * actually changes, because `monaco.editor.setTheme` does not always repaint
 * already-created editors.
 *
 * With `selectionActionLabel`, a selection the parent accepts shows one kit
 * button anchored above it (a Monaco content widget, so it follows scrolling);
 * the same action runs on Alt+M (Ctrl/Cmd+Shift+M belongs to the browser).
 */
@Component({
  selector: 'app-monaco-editor',
  standalone: true,
  host: { '[class.pick-lines]': 'pickLineNumbers()' },
  imports: [GenericButton, GenericEmptyState, TPipe],
  template: `
    @if (editorUnavailable()) {
      <generic-empty-state
        [title]="'monaco.unavailableTitle' | t"
        [description]="'monaco.unavailableBody' | t"
      />
    } @else {
      <div class="monaco-host" #editorHost [style.height.px]="hostHeight()"></div>
      <p class="tab-focus-announcement" aria-live="polite" aria-atomic="true">
        @if (tabFocusMode()) {
          <span class="tab-focus-status">{{ tabFocusHint() }}</span>
        }
      </p>
      <div class="selection-menu" #selectionMenu [hidden]="!actionSelection()">
        <generic-button variant="primary" size="sm" (click)="runSelectionAction()">
          {{ selectionActionLabel() }}
        </generic-button>
      </div>
    }
  `,
  styleUrls: ['./monaco-editor.component.css'],
  changeDetection: ChangeDetectionStrategy.OnPush,
})
export class MonacoEditorComponent implements AfterViewInit, OnDestroy {
  private readonly loadMonaco = inject(MONACO_LOADER);

  /**
   * Code content, two-way bound with the parent.
   */
  readonly value = model('');

  /**
   * Monaco language identifier of the code being edited.
   */
  readonly language = input('plaintext');

  /**
   * Accepted for compatibility with existing components. The applied theme is
   * resolved from the app `data-theme` attribute, so this is not used to pick
   * the editor theme.
   */
  readonly theme = input('vs');

  /**
   * Whether the editor must be read-only.
   */
  readonly readOnly = input(false);

  /** Whether long source lines wrap inside the editor instead of requiring horizontal scrolling. */
  readonly wordWrap = input(false);

  /**
   * Label of the action offered on a selection; null turns the action off.
   */
  readonly selectionActionLabel = input<string | null>(null);

  /**
   * Tells which selections the action applies to; any by default.
   */
  readonly canActOnSelection = input<(selection: EditorSelection) => boolean>(() => true);

  /**
   * Fragments to highlight, such as markers; null highlights nothing.
   */
  readonly highlightPattern = input<RegExp | null>(null);

  /**
   * Whether a selection shows the floating menu; the action stays in the
   * context menu and on the shortcut either way.
   */
  readonly showSelectionMenu = input(true);

  /**
   * Whole-line ranges to mark, each with its tag. They follow the edits.
   */
  readonly lineMarks = input<readonly LineMark[]>([]);

  /**
   * Line picked as the start of a range not closed yet, or null.
   */
  readonly pendingLine = input<number | null>(null);

  /**
   * Whether clicking a line number emits it, to pick lines.
   */
  readonly pickLineNumbers = input(false);

  /**
   * Lets the editor grow with its text between `min` and `max` pixels; past `max` it scrolls
   * inside. Null keeps the height of the container.
   */
  readonly autoHeight = input<{ readonly min: number; readonly max: number } | null>(null);

  /** Height the editor takes while it grows with its text; null follows the container. */
  protected readonly hostHeight = signal<number | null>(null);

  /**
   * Accessible name of the editor, read by screen readers; empty keeps the one of Monaco.
   */
  readonly ariaLabel = input('');

  /**
   * Position of an error to mark in the text (squiggle and gutter mark); null shows none.
   */
  readonly errorMarker = input<EditorErrorMarker | null>(null);

  /**
   * Whether Esc leaves the editor: it emits `escapePressed` instead of keeping
   * the focus, so the keyboard is never trapped (Monaco takes Tab for itself).
   * Esc still closes an open suggestion, find or hint widget first.
   */
  readonly escapeLeaves = input(false);

  /**
   * Text shown, and announced, while Ctrl+M has Tab moving the focus instead of indenting; empty
   * shows nothing.
   */
  readonly tabFocusHint = input('');

  /** Whether Tab moves the focus instead of indenting; Ctrl+M switches it. */
  readonly tabFocusMode = signal(false);

  /**
   * Whether Ctrl/Cmd+Enter emits `runShortcut`, replacing Monaco's "insert line below".
   */
  readonly runOnCtrlEnter = input(false);

  /**
   * Emits when Esc is pressed in the editor and `escapeLeaves` is on.
   */
  readonly escapePressed = output<void>();

  /**
   * Emits when Ctrl/Cmd+Enter is pressed in the editor and `runOnCtrlEnter` is on.
   */
  readonly runShortcut = output<void>();

  /**
   * Emits the selection the action was run on.
   */
  readonly selectionAction = output<EditorSelection>();

  /**
   * Emits the line number clicked, when picking line numbers.
   */
  readonly lineNumberClick = output<number>();

  /**
   * Emits the marked ranges after an edit moved them, in their order.
   */
  readonly lineMarksChange = output<LineSpan[]>();

  /**
   * Emits whether the edits can be undone and redone after every change of the text, so undo and
   * redo buttons outside the editor know when to turn on.
   */
  readonly historyChange = output<EditorHistory>();

  /**
   * Selection the action can run on now, or null when the menu is hidden.
   */
  readonly actionSelection = signal<EditorSelection | null>(null);

  /**
   * Whether Monaco failed to initialize, so the embedded IDE cannot be
   * offered. In that case an error state replaces the editor area.
   */
  readonly editorUnavailable = signal(false);

  /**
   * Re-rendered whenever `data-theme` changes, driving the theme effect.
   */
  private readonly domTheme = signal(readDomTheme());

  private readonly editorHost = viewChild<ElementRef<HTMLDivElement>>('editorHost');
  private readonly selectionMenu = viewChild<ElementRef<HTMLDivElement>>('selectionMenu');
  private editor?: Monaco.editor.IStandaloneCodeEditor;
  private model?: Monaco.editor.ITextModel;
  private observer: MutationObserver | null = null;
  private lastTheme: string | undefined;
  /** Destroyed before Monaco loaded: the editor is never created. */
  private destroyed = false;
  private readonly disposables: Monaco.IDisposable[] = [];
  /** Listeners of the current editor, disposed when it is recreated. */
  private editorDisposables: Monaco.IDisposable[] = [];
  private highlights?: Monaco.editor.IEditorDecorationsCollection;
  /** One tracked decoration per line mark, so an edit moves it. */
  private markRanges?: Monaco.editor.IEditorDecorationsCollection;
  /** The pending line. */
  private markTags?: Monaco.editor.IEditorDecorationsCollection;
  /** The line whose number the pointer is over, when picking line numbers. */
  private hoveredLine?: Monaco.editor.IEditorDecorationsCollection;
  /** One tag per line mark, at the right edge of its first line. */
  private tagWidgets: Monaco.editor.IOverlayWidget[] = [];
  private menuWidget?: Monaco.editor.IContentWidget;
  private menuPosition: Monaco.IPosition | null = null;
  private resizeAutoHeight?: () => void;

  private readonly highlightSync = effect(() => {
    this.highlightPattern();
    this.refreshHighlights();
  });

  private readonly lineMarkSync = effect(() => {
    this.lineMarks();
    this.pendingLine();
    this.refreshLineMarks();
  });

  private readonly markerSync = effect(() => {
    this.errorMarker();
    this.refreshErrorMarker();
  });

  private readonly valueSync = effect(() => {
    const next = this.value();
    if (this.model && next !== this.model.getValue()) {
      this.model.setValue(next);
    }
  });

  private readonly languageSync = effect(() => {
    const language = this.language();
    if (this.model) {
      monaco.editor.setModelLanguage(this.model, language);
    }
  });

  private readonly themeSync = effect(() => {
    const next = this.domTheme();
    if (this.editor && next !== this.lastTheme) {
      this.applyTheme();
    }
  });

  private readonly readOnlySync = effect(() => {
    const readOnly = this.readOnly();
    this.editor?.updateOptions({ readOnly });
  });

  private readonly wordWrapSync = effect(() => {
    const wordWrap = this.wordWrap();
    this.editor?.updateOptions({ wordWrap: wordWrap ? 'on' : 'off' });
  });

  private readonly autoHeightSync = effect(() => {
    const limits = this.autoHeight();
    if (!this.editor) return;
    if (!limits) {
      this.hostHeight.set(null);
      this.editor.layout();
      return;
    }
    this.resizeAutoHeight?.();
  });

  ngAfterViewInit(): void {
    const host = this.editorHost()?.nativeElement;
    if (!host) {
      this.editorUnavailable.set(true);
      return;
    }
    // Monaco is downloaded the first time an editor opens; a failed download is the same error
    // state as a failed initialization.
    void this.loadMonaco().then(
      core => {
        if (this.destroyed) return;
        monaco = core;
        this.initEditor(host);
      },
      () => this.editorUnavailable.set(true),
    );
  }

  private initEditor(host: HTMLElement): void {
    try {
      this.ensureModel();
      this.refreshErrorMarker();
      this.createEditor(host);
      this.lastTheme = this.domTheme();
      this.observeTheme();
    } catch {
      this.editorUnavailable.set(true);
    }
  }

  /**
   * Watches the app `data-theme` attribute directly, so the editor rebuilds
   * exactly when the theme changes, independent of Angular change detection.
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
   * Creates the editor model once. It survives editor recreation so content,
   * language and edits are never lost when the theme changes.
   */
  private ensureModel(): void {
    if (this.model) {
      return;
    }
    this.model = monaco.editor.createModel(this.value(), this.language());
    this.disposables.push(
      this.model.onDidChangeContent(change => {
        // An edit moves the marked lines; a whole new text (a flush) does not.
        if (!change.isFlush) {
          this.emitMovedLineMarks();
          this.layoutTags();
        }
        const next = this.model?.getValue() ?? '';
        if (next !== this.value()) {
          this.value.set(next);
        }
        this.refreshHighlights();
        if (change.isFlush) {
          this.refreshLineMarks();
        }
        this.emitHistory();
      }),
    );
  }

  /** Undoes the last edit, as Ctrl+Z does, and leaves the focus in the text. */
  undo(): void {
    if (this.readOnly() || !this.model?.canUndo()) return;
    void this.model.undo();
    this.editor?.focus();
    this.emitHistory();
  }

  /** Redoes the last undone edit, as Ctrl+Shift+Z does, and leaves the focus in the text. */
  redo(): void {
    if (this.readOnly() || !this.model?.canRedo()) return;
    void this.model.redo();
    this.editor?.focus();
    this.emitHistory();
  }

  private emitHistory(): void {
    if (!this.model) return;
    this.historyChange.emit({ canUndo: this.model.canUndo(), canRedo: this.model.canRedo() });
  }

  /**
   * (Re)creates the editor over the persistent model, applying the current
   * theme, read-only flag and host layout. Disposing the previous editor first
   * guarantees the new theme repaints even when Monaco does not re-color an
   * existing instance.
   * @param host the DOM node that hosts the editor
   */
  private createEditor(host: HTMLElement): void {
    const model = this.model;
    if (!model) {
      return;
    }
    this.editorDisposables.forEach(disposable => disposable.dispose());
    this.editorDisposables = [];
    this.highlights = undefined;
    this.markRanges = undefined;
    this.markTags = undefined;
    this.hoveredLine = undefined;
    this.tagWidgets = [];
    this.menuWidget = undefined;
    this.editor?.dispose();
    this.editor = monaco.editor.create(host, {
      model,
      theme: readDomTheme(),
      readOnly: this.readOnly(),
      wordWrap: this.wordWrap() ? 'on' : 'off',
      ...(this.ariaLabel() ? { ariaLabel: this.ariaLabel() } : {}),
      minimap: { enabled: false },
      // A growing editor is as tall as its lines: no empty page under the last one.
      ...(this.autoHeight() ? { scrollBeyondLastLine: false } : {}),
      automaticLayout: true,
      mouseWheelZoom: true,
      // The editor sits inside clipped, resizable panes: overflow widgets
      // (autocompletion, hover) render fixed to the viewport instead of being
      // cut by the pane bounds.
      fixedOverflowWidgets: true,
    });
    // Capture before Monaco consumes the shortcut: the minimal bundle omits its Tab-focus action.
    // Only Ctrl+M switches it, as in VS Code: Esc closes the suggestions and must keep Tab indenting.
    if (this.tabFocusMode()) this.editor.updateOptions({ tabFocusMode: true });
    const keyboardListener = (event: KeyboardEvent): void => {
      const toggle =
        event.ctrlKey && !event.altKey && !event.metaKey && event.key.toLowerCase() === 'm';
      if (!toggle) return;
      this.tabFocusMode.update(on => !on);
      this.editor?.updateOptions({ tabFocusMode: this.tabFocusMode() });
      event.preventDefault();
      event.stopPropagation();
    };
    host.addEventListener('keydown', keyboardListener, { capture: true });
    this.editorDisposables.push({
      dispose: () => host.removeEventListener('keydown', keyboardListener, { capture: true }),
    });
    this.refreshHighlights();
    this.refreshLineMarks();
    this.wireSelectionAction(this.editor);
    this.wireLineNumberPicking(this.editor);
    this.wireTagLayout(this.editor);
    this.wireKeyboardExits(this.editor);
    this.wireAutoHeight(this.editor);
  }

  /** Height of the text itself: its lines, with no empty space under the last one. */
  private textHeight(editor: Monaco.editor.IStandaloneCodeEditor): number {
    const lineHeight = editor.getOption(monaco.editor.EditorOption.lineHeight);
    return (this.model?.getLineCount() ?? 1) * lineHeight + TEXT_PADDING;
  }

  /**
   * Makes the editor as tall as its text, within the limits the parent set.
   * @param editor the editor just created
   */
  private wireAutoHeight(editor: Monaco.editor.IStandaloneCodeEditor): void {
    const fit = (): void => {
      const limits = this.autoHeight();
      if (!limits) {
        this.hostHeight.set(null);
        editor.layout();
        return;
      }
      this.hostHeight.set(Math.min(Math.max(this.textHeight(editor), limits.min), limits.max));
      editor.layout();
    };
    this.resizeAutoHeight = fit;
    this.editorDisposables.push(editor.onDidContentSizeChange(fit));
    fit();
  }

  /**
   * Marks the error the parent points at, over the word it falls on (or one
   * character), and clears the mark when there is none.
   */
  private refreshErrorMarker(): void {
    const model = this.model;
    if (!model) {
      return;
    }
    const marker = this.errorMarker();
    if (!marker) {
      monaco.editor.setModelMarkers(model, ERROR_MARKER_OWNER, []);
      return;
    }
    const at =
      marker.offset !== undefined
        ? model.getPositionAt(marker.offset)
        : model.validatePosition({ lineNumber: marker.line ?? 1, column: marker.column ?? 1 });
    const word = model.getWordAtPosition(at);
    const end = word && word.startColumn <= at.column ? word.endColumn : at.column + 1;
    monaco.editor.setModelMarkers(model, ERROR_MARKER_OWNER, [
      {
        severity: monaco.MarkerSeverity.Error,
        message: marker.message,
        startLineNumber: at.lineNumber,
        startColumn: at.column,
        endLineNumber: at.lineNumber,
        endColumn: end,
      },
    ]);
  }

  /**
   * Offers the keyboard commands the parent asked for: Esc to leave the editor
   * and Ctrl/Cmd+Enter to run. The Esc command only applies when no widget of
   * the editor (suggestions, find, hints, rename) is open, so those still close first.
   * @param editor the editor just created
   */
  private wireKeyboardExits(editor: Monaco.editor.IStandaloneCodeEditor): void {
    if (this.escapeLeaves()) {
      editor.addCommand(
        monaco.KeyCode.Escape,
        () => this.escapePressed.emit(),
        'editorTextFocus && !suggestWidgetVisible && !findWidgetVisible && !parameterHintsVisible && !renameInputVisible && !inSnippetMode',
      );
    }
    if (this.runOnCtrlEnter()) {
      editor.addCommand(monaco.KeyMod.CtrlCmd | monaco.KeyCode.Enter, () =>
        this.runShortcut.emit(),
      );
    }
  }

  /**
   * Emits the line number clicked in the gutter, when picking line numbers, and highlights the
   * line whose number the pointer is over, so it reads as something that can be picked.
   * @param editor the editor just created
   */
  private wireLineNumberPicking(editor: Monaco.editor.IStandaloneCodeEditor): void {
    if (!this.pickLineNumbers()) {
      return;
    }
    this.hoveredLine = editor.createDecorationsCollection();
    const hovered = this.hoveredLine;
    this.editorDisposables.push(
      editor.onMouseDown(event => {
        const line = event.target.position?.lineNumber;
        if (event.target.type === monaco.editor.MouseTargetType.GUTTER_LINE_NUMBERS && line) {
          this.lineNumberClick.emit(line);
        }
      }),
      editor.onMouseMove(event => {
        const line = event.target.position?.lineNumber;
        hovered.set(
          event.target.type === monaco.editor.MouseTargetType.GUTTER_LINE_NUMBERS && line
            ? [
                {
                  range: new monaco.Range(line, 1, line, 1),
                  options: {
                    isWholeLine: true,
                    className: 'monaco-line-hover',
                    linesDecorationsClassName: 'monaco-line-hover-gutter',
                  },
                },
              ]
            : [],
        );
      }),
      editor.onMouseLeave(() => hovered.clear()),
    );
  }

  /**
   * Draws the marked lines with their tags and the pending line.
   */
  private refreshLineMarks(): void {
    const editor = this.editor;
    const model = this.model;
    const marks = this.lineMarks();
    const pending = this.pendingLine();
    if (!editor || !model || (marks.length === 0 && pending === null && !this.markRanges)) {
      return;
    }
    const last = model.getLineCount();
    const line = (number: number): number => Math.min(Math.max(number, 1), last);
    const endOf = (number: number): number => model.getLineMaxColumn(line(number));
    this.markRanges ??= editor.createDecorationsCollection();
    this.markRanges.set(
      marks.map(mark => ({
        range: new monaco.Range(line(mark.from), 1, line(mark.to), endOf(mark.to)),
        options: {
          isWholeLine: true,
          className: `monaco-line-mark tone-${mark.tone ?? 'warning'}`,
          linesDecorationsClassName: `monaco-line-mark-gutter tone-${mark.tone ?? 'warning'}`,
          hoverMessage: mark.detail ? { value: mark.detail, isTrusted: false } : undefined,
          stickiness: monaco.editor.TrackedRangeStickiness.AlwaysGrowsWhenTypingAtEdges,
        },
      })),
    );
    this.markTags ??= editor.createDecorationsCollection();
    this.markTags.set(
      pending === null
        ? []
        : [
            {
              range: new monaco.Range(line(pending), 1, line(pending), 1),
              options: { isWholeLine: true, className: 'monaco-line-pending' },
            },
          ],
    );
    this.drawTags(editor, marks);
  }

  /**
   * Tags each marked range on its first line, anchored to the right edge of
   * the editor. The tags are overlay widgets (this Monaco build does not draw
   * injected text) placed by {@link layoutTags}.
   * @param editor the editor
   * @param marks the marked ranges
   */
  private drawTags(editor: Monaco.editor.IStandaloneCodeEditor, marks: readonly LineMark[]): void {
    this.tagWidgets.forEach(widget => editor.removeOverlayWidget(widget));
    this.tagWidgets = marks.map((mark, index) => {
      const tag = document.createElement('span');
      tag.className = `monaco-line-mark-label tone-${mark.tone ?? 'warning'}`;
      tag.textContent = mark.label;
      if (mark.detail) {
        // The tag explains itself on hover too, with the same hover as its lines.
        tag.classList.add('has-detail');
        this.wireTagHover(editor, tag, mark);
      }
      const widget: Monaco.editor.IOverlayWidget = {
        getId: () => LINE_MARK_TAG_ID + index,
        getDomNode: () => tag,
        getPosition: () => ({
          preference: {
            top: Number.parseFloat(tag.style.top) || 0,
            left: Number.parseFloat(tag.style.left) || 0,
          },
        }),
      };
      editor.addOverlayWidget(widget);
      return widget;
    });
    this.layoutTags();
  }

  /**
   * Opens the editor's own hover of the mark's first line while the pointer is on its tag, so the
   * tag and the code explain the same thing the same way. The hover controller is not public API:
   * without it the tag falls back to a plain tooltip with the same text.
   * @param editor the editor
   * @param tag the tag of the mark
   * @param mark the marked range, with its `detail`
   */
  private wireTagHover(
    editor: Monaco.editor.IStandaloneCodeEditor,
    tag: HTMLElement,
    mark: LineMark,
  ): void {
    const hover = editor.getContribution<ContentHover>(CONTENT_HOVER_ID);
    if (typeof hover?.showContentHover !== 'function') {
      tag.title = mark.detail ?? '';
      return;
    }
    tag.addEventListener('mouseenter', () =>
      hover.showContentHover(
        new monaco.Range(mark.from, 1, mark.from, 1),
        HOVER_IMMEDIATE,
        HOVER_FROM_KEYBOARD,
        false,
      ),
    );
    tag.addEventListener('mouseleave', () => hover.hideContentHover?.());
  }

  /**
   * Keeps the tags in place when the editor scrolls, resizes or zooms. Always wired: the marks
   * can arrive after the editor is created (another file opened), and without tags the layout is
   * a no-op.
   * @param editor the editor just created
   */
  private wireTagLayout(editor: Monaco.editor.IStandaloneCodeEditor): void {
    this.editorDisposables.push(
      editor.onDidScrollChange(() => this.layoutTags()),
      editor.onDidLayoutChange(() => this.layoutTags()),
      editor.onDidChangeConfiguration(() => this.layoutTags()),
    );
  }

  /**
   * Places each tag on the first line of its tracked range, at the right
   * edge of the editor and with the editor font, so it follows the edits,
   * the scroll and the zoom of the code.
   */
  private layoutTags(): void {
    const editor = this.editor;
    const model = this.model;
    if (!editor || !model || this.tagWidgets.length === 0) {
      return;
    }
    const font = editor.getOption(monaco.editor.EditorOption.fontInfo) as Monaco.editor.FontInfo;
    const layout = editor.getLayoutInfo();
    const ranges = this.markRanges?.getRanges() ?? [];
    const marks = this.lineMarks();
    this.tagWidgets.forEach((widget, index) => {
      const tag = widget.getDomNode();
      const line = Math.min(
        ranges[index]?.startLineNumber ?? marks[index]?.from ?? 1,
        model.getLineCount(),
      );
      const top = editor.getTopForLineNumber(line) - editor.getScrollTop();
      // Hidden only once its line is fully out of view: the editor clips a partly visible one.
      if (top <= -font.lineHeight || top >= layout.height) {
        tag.style.display = 'none';
        return;
      }
      tag.style.display = '';
      tag.style.position = 'absolute';
      tag.style.fontFamily = font.fontFamily;
      tag.style.fontSize = `${font.fontSize}px`;
      tag.style.lineHeight = `${font.lineHeight}px`;
      tag.style.top = `${top}px`;
      // Measured once shown: a hidden tag is 0 wide and would be placed past the right edge.
      tag.style.left = `${layout.width - layout.verticalScrollbarWidth - tag.offsetWidth - TAG_GAP}px`;
      editor.layoutOverlayWidget(widget);
    });
  }

  /**
   * Tells the parent where an edit moved the marked lines.
   */
  private emitMovedLineMarks(): void {
    const marks = this.lineMarks();
    const ranges = this.markRanges?.getRanges() ?? [];
    if (marks.length === 0 || ranges.length !== marks.length) {
      return;
    }
    const moved = ranges.map(range => ({ from: range.startLineNumber, to: range.endLineNumber }));
    if (
      moved.some((span, index) => span.from !== marks[index].from || span.to !== marks[index].to)
    ) {
      this.lineMarksChange.emit(moved);
    }
  }

  /**
   * Replaces a fragment of the text through the editor, so the change can be
   * undone with Ctrl+Z like any other edit.
   * @param start offset where the fragment starts
   * @param end offset where the fragment ends
   * @param text the replacement
   */
  replaceRange(start: number, end: number, text: string): void {
    const model = this.model;
    if (!model) {
      return;
    }
    const range = monaco.Range.fromPositions(model.getPositionAt(start), model.getPositionAt(end));
    if (this.editor) {
      this.editor.pushUndoStop();
      this.editor.executeEdits(SELECTION_ACTION_ID, [{ range, text, forceMoveMarkers: true }]);
      this.editor.pushUndoStop();
      this.editor.focus();
    } else {
      model.applyEdits([{ range, text }]);
    }
  }

  /**
   * Runs the selection action on the selection the menu is showing.
   */
  runSelectionAction(): void {
    const selection = this.actionSelection();
    if (!selection) {
      return;
    }
    this.hideSelectionMenu();
    this.selectionAction.emit(selection);
  }

  /**
   * Offers the selection action on the editor: the menu anchored to the
   * selection, the context menu entry and the keyboard shortcut.
   * @param editor the editor just created
   */
  private wireSelectionAction(editor: Monaco.editor.IStandaloneCodeEditor): void {
    const label = this.selectionActionLabel();
    const menu = this.selectionMenu()?.nativeElement;
    if (!label || !menu) {
      return;
    }
    const widget: Monaco.editor.IContentWidget = {
      getId: () => SELECTION_ACTION_ID,
      getDomNode: () => menu,
      getPosition: () =>
        this.menuPosition
          ? {
              position: this.menuPosition,
              preference: [
                monaco.editor.ContentWidgetPositionPreference.ABOVE,
                monaco.editor.ContentWidgetPositionPreference.BELOW,
              ],
            }
          : null,
    };
    this.menuWidget = widget;
    editor.addContentWidget(widget);
    this.editorDisposables.push(
      { dispose: () => editor.removeContentWidget(widget) },
      editor.onDidChangeCursorSelection(() => this.updateSelectionMenu()),
      editor.addAction({
        id: SELECTION_ACTION_ID,
        label,
        // Ctrl/Cmd+Shift+M is a browser shortcut (profiles), so the page never gets it.
        keybindings: [monaco.KeyMod.Alt | monaco.KeyCode.KeyM],
        contextMenuGroupId: 'navigation',
        run: () => {
          this.updateSelectionMenu();
          this.runSelectionAction();
        },
      }),
    );
  }

  /**
   * Shows the menu above the current selection when the action applies to
   * it, and hides it otherwise.
   */
  private updateSelectionMenu(): void {
    const editor = this.editor;
    const model = this.model;
    const range = editor?.getSelection();
    if (!editor || !model || !range || range.isEmpty()) {
      this.hideSelectionMenu();
      return;
    }
    const selection: EditorSelection = {
      text: model.getValueInRange(range),
      start: model.getOffsetAt(range.getStartPosition()),
      end: model.getOffsetAt(range.getEndPosition()),
    };
    if (!this.canActOnSelection()(selection)) {
      this.hideSelectionMenu();
      return;
    }
    this.actionSelection.set(selection);
    // Without the floating menu the action still runs from the context menu
    // and the shortcut on this selection.
    this.menuPosition = this.showSelectionMenu() ? range.getStartPosition() : null;
    if (this.menuWidget) {
      editor.layoutContentWidget(this.menuWidget);
    }
  }

  private hideSelectionMenu(): void {
    this.actionSelection.set(null);
    this.menuPosition = null;
    if (this.editor && this.menuWidget) {
      this.editor.layoutContentWidget(this.menuWidget);
    }
  }

  /**
   * Highlights every fragment that matches the highlight pattern.
   */
  private refreshHighlights(): void {
    const pattern = this.highlightPattern();
    const editor = this.editor;
    const model = this.model;
    if (!editor || !model || (!pattern && !this.highlights)) {
      return;
    }
    const matches = pattern ? [...model.getValue().matchAll(new RegExp(pattern.source, 'g'))] : [];
    this.highlights ??= editor.createDecorationsCollection();
    this.highlights.set(
      matches.map(match => ({
        range: monaco.Range.fromPositions(
          model.getPositionAt(match.index),
          model.getPositionAt(match.index + match[0].length),
        ),
        options: { inlineClassName: HIGHLIGHT_CLASS },
      })),
    );
  }

  /**
   * Rebuilds the editor when the app theme changed. On failure the previous
   * editor is kept so the writing area is never lost.
   */
  private applyTheme(): void {
    const host = this.editorHost()?.nativeElement;
    if (!host) {
      return;
    }
    try {
      this.createEditor(host);
      this.lastTheme = readDomTheme();
    } catch {
      // Keep the previous editor: a theme rebuild must never hide the workspace.
    }
  }

  ngOnDestroy(): void {
    this.destroyed = true;
    this.observer?.disconnect();
    this.observer = null;
    this.editorDisposables.forEach(disposable => disposable.dispose());
    this.editorDisposables = [];
    this.editor?.dispose();
    this.model?.dispose();
    this.disposables.forEach(disposable => disposable.dispose());
    this.editor = undefined;
    this.model = undefined;
  }
}
