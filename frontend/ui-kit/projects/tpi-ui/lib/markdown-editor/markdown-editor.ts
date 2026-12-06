import { NgTemplateOutlet } from '@angular/common';
import {
  afterNextRender,
  booleanAttribute,
  ChangeDetectionStrategy,
  Component,
  computed,
  contentChild,
  Directive,
  effect,
  ElementRef,
  ErrorHandler,
  inject,
  Injector,
  input,
  model,
  OnDestroy,
  output,
  signal,
  TemplateRef,
  untracked,
  viewChild,
  viewChildren,
  ViewEncapsulation,
} from '@angular/core';
import { counterText } from '../a11y/counter-text';
import { idList, uniqueId } from '../a11y/ids';
import { GenericButtonStyle } from '../button/button-style';
import { GenericIcon } from '../icon/icon';
import { GenericIconButton } from '../icon-button/icon-button';
import { GenericInput } from '../input/input';
import { GenericTabItem } from '../tabs/tabs.models';
import { GenericTabs } from '../tabs/tabs';
import { GenericTooltip } from '../tooltip/tooltip';
import { parseLinkUrl } from './link-url';
import { applyMarkdown } from './markdown-format';
import { WYSIWYG_ENGINE_LOADER } from './wysiwyg-engine-loader';
import type { WysiwygCommand, WysiwygEngine, WysiwygState } from './wysiwyg-engine';
import {
  fieldErrorMessage,
  fieldInvalid,
  focusLeft,
  GenericFieldError,
} from '../forms/field-state';

/** Which panel of the editor is showing. */
export type GenericMarkdownEditorMode = 'write' | 'preview';

/**
 * Editing surface: `tabs` is a Markdown textarea with a write / preview tab pair; `wysiwyg` is one
 * editable area that shows the text already formatted, with a formatting toolbar. The `value` is
 * Markdown in both.
 */
export type GenericMarkdownEditorVariant = 'tabs' | 'wysiwyg';

/** Identifier of a toolbar button of the `wysiwyg` variant. */
type ToolId = WysiwygCommand | 'link';

const NO_FORMAT: WysiwygState = {
  empty: true,
  bold: false,
  italic: false,
  code: false,
  link: false,
  linkHref: '',
};

/**
 * Directive marking a custom control (e.g. a format switcher) projected at the trailing end
 * of the markdown editor toolbar. Visible across both write and preview tabs.
 *
 * ```html
 * <generic-markdown-editor toolbar>
 *   <generic-segmented genericMarkdownEditorBarEnd ... />
 * </generic-markdown-editor>
 * ```
 */
@Directive({ selector: '[genericMarkdownEditorBarEnd]' })
export class GenericMarkdownEditorBarEnd {}

/**
 * Preview renderer of `generic-markdown-editor`. Put it on an `ng-template` inside the editor; the
 * current Markdown text is the implicit context (`let-markdown`). The editor renders nothing on
 * its own: `generic-markup-view` is the kit's safe renderer for it.
 *
 * ```html
 * <ng-template genericMarkdownPreview let-markdown><generic-markup-view [source]="markdown" /></ng-template>
 * ```
 */
@Directive({ selector: 'ng-template[genericMarkdownPreview]' })
export class GenericMarkdownPreview {
  readonly template = inject<TemplateRef<{ $implicit: string }>>(TemplateRef);
}

/**
 * Write / preview editor for Markdown text: a labelled textarea with an optional character limit
 * and counter, and a preview panel the host fills. The draft lives in one textarea that is only
 * hidden, never destroyed, so switching tabs keeps text, selection and scroll. Domain rules
 * (validation, HTTP) stay with the host, which passes `error`.
 *
 * With `variant="wysiwyg"` the tabs give way to one editable area that shows the text formatted
 * (bold, lists, quotes, code) and a toolbar to format it; `value` is still Markdown. The engine
 * (Milkdown) loads on demand, so the default variant never pays for it. A rich-text document
 * cannot stop typing at a limit like a textarea's `maxlength`: `maxLength` and `showCount` keep the
 * counter and its announcements, and the host validates the length and passes `error`. Raw HTML
 * in the text is shown literally, never rendered.
 *
 * @example
 * ```html
 * <generic-markdown-editor label="Question" [maxLength]="30000" showCount [(value)]="body">
 *   <ng-template genericMarkdownPreview let-markdown><app-markdown [source]="markdown" /></ng-template>
 * </generic-markdown-editor>
 * <generic-markdown-editor label="Answer" variant="wysiwyg" [(value)]="answer" />
 * ```
 */
@Component({
  selector: 'generic-markdown-editor',
  changeDetection: ChangeDetectionStrategy.OnPush,
  imports: [
    GenericTabs,
    NgTemplateOutlet,
    GenericIconButton,
    GenericButtonStyle,
    GenericIcon,
    GenericInput,
    GenericTooltip,
  ],
  templateUrl: './markdown-editor.html',
  styleUrl: './markdown-editor.css',
  // The editor's own DOM is built by ProseMirror, which Angular's emulated encapsulation cannot
  // reach, so every rule in the stylesheet is prefixed with the host selector instead.
  encapsulation: ViewEncapsulation.None,
  host: { '(focusout)': 'onFocusOut($event)' },
})
export class GenericMarkdownEditor implements OnDestroy {
  /** Emits when focus leaves the control. Signal Forms uses it to mark the field as touched. */
  readonly touch = output<void>();

  /** Emits `touch` once focus has left the whole control, not when it moves between its parts. */
  protected onFocusOut(event: FocusEvent): void {
    if (focusLeft(event)) this.touch.emit();
  }

  private readonly uid = uniqueId('generic-markdown-editor');

  /** `id` of the native textarea, so the label and the descriptions can point at it. */
  readonly textareaId = `${this.uid}-control`;
  readonly hintId = `${this.uid}-hint`;
  readonly errorId = `${this.uid}-error`;
  readonly countId = `${this.uid}-count`;
  /** `id` of the visible label of the `wysiwyg` variant, referenced by `aria-labelledby`. */
  readonly labelId = `${this.uid}-label`;

  /** Visible label of the textarea. */
  readonly label = input.required<string>();
  /** Helper text under the editor; also describes the textarea. */
  readonly hint = input('');
  /** Error message; also marks the textarea as invalid. */
  readonly error = input('');
  /** Errors of the bound Signal Forms field; the first message shows once the field is touched. */
  readonly errors = input<readonly GenericFieldError[]>([]);
  /** Whether the bound Signal Forms field is invalid; marks this control invalid once touched. */
  readonly invalid = input(false);
  /** Whether the bound Signal Forms field was touched; gates `errors` and `invalid`. */
  readonly touched = input(false);
  /** The message shown: `error`, else the first field error message once touched. */
  protected readonly shownError = computed(() =>
    fieldErrorMessage(this.error(), this.errors(), this.touched()),
  );
  /** Whether the control is invalid: `error` is set, or the touched field is invalid. */
  protected readonly isInvalid = computed(() =>
    fieldInvalid(this.error(), this.errors(), this.invalid(), this.touched()),
  );
  /** Marks the field as required. */
  readonly required = input(false, { transform: booleanAttribute });
  /** Disables writing. The preview stays available. */
  readonly disabled = input(false, { transform: booleanAttribute });
  /**
   * Character limit. The `tabs` textarea enforces it; the `wysiwyg` area cannot stop typing, so
   * there it only drives the counter and the announcements and the host validates. `undefined`:
   * no limit.
   */
  readonly maxLength = input<number | undefined>(undefined);
  /** Shows the `used/limit` counter. Needs `maxLength`. */
  readonly showCount = input(false, { transform: booleanAttribute });
  /** Hint shown while the text is empty. */
  readonly placeholder = input('');
  /** `tabs`: visible rows of the textarea. */
  readonly rows = input(10);
  /** `tabs`: text of the "write" tab. */
  readonly writeLabel = input('Escribir');
  /** `tabs`: text of the "preview" tab. */
  readonly previewLabel = input('Vista previa');
  /** `tabs`: shown in the preview when the text is empty. */
  readonly emptyPreviewLabel = input('No hay nada para previsualizar');
  /** Announced when the limit is reached ("Límite de caracteres alcanzado"). */
  readonly limitLabel = input('Límite de caracteres alcanzado');
  /** Announced when the limit is close. */
  readonly nearLimitLabel = input('Te acercás al límite de caracteres');
  /** Screen-reader counter text; `{used}` and `{max}` are replaced ("{used} de {max} caracteres"). */
  readonly countLabel = input('{used} de {max} caracteres');
  /** `tabs` (write / preview) or `wysiwyg` (one formatted editable area with a toolbar). */
  readonly variant = input<GenericMarkdownEditorVariant>('tabs');
  /**
   * `tabs`: shows the formatting toolbar between the tabs and the textarea. Off by default so
   * existing `tabs` editors do not change.
   */
  readonly toolbar = input(false, { transform: booleanAttribute });
  /**
   * Hides the formatting buttons without hiding the projected `[genericMarkdownEditorBarEnd]`
   * controls, e.g. when typing raw HTML.
   */
  readonly toolbarHidden = input(false, { transform: booleanAttribute });
  /** `wysiwyg`: accessible name of the toolbar. */
  readonly toolbarLabel = input('Formato del texto');
  /** `wysiwyg`: name of the bold button. */
  readonly boldLabel = input('Negrita');
  /** `wysiwyg`: name of the italic button. */
  readonly italicLabel = input('Cursiva');
  /** `wysiwyg`: name of the inline code button. */
  readonly codeLabel = input('Código en línea');
  /** `wysiwyg`: name of the link button. */
  readonly linkLabel = input('Enlace');
  /** `wysiwyg`: name of the bullet list button. */
  readonly bulletListLabel = input('Lista con viñetas');
  /** `wysiwyg`: name of the heading button (level 2). */
  readonly headingLabel = input('Título');
  /** `wysiwyg`: name of the quote button. */
  readonly quoteLabel = input('Cita');
  /** `wysiwyg`: name of the code block button. */
  readonly codeBlockLabel = input('Bloque de código');
  /** `wysiwyg`: label of the link address field. */
  readonly linkUrlLabel = input('Dirección del enlace');
  /** `wysiwyg`: text of the button that applies the link. */
  readonly linkApplyLabel = input('Aplicar');
  /** `wysiwyg`: text of the button that closes the link field without applying. */
  readonly linkCancelLabel = input('Cancelar');
  /** `wysiwyg`: error shown when the address is not an http, https or mailto URL for link creation. */
  readonly linkInvalidLabel = input(
    'Ingresá una dirección válida que empiece con http://, https:// o mailto:',
  );
  /** Markdown text (two-way). */
  readonly value = model('');
  /** `tabs`: showing panel (two-way): `write` or `preview`. */
  readonly mode = model<GenericMarkdownEditorMode>('write');

  /** Preview renderer projected by the host; without one the text is shown as plain text. */
  readonly previewRenderer = contentChild(GenericMarkdownPreview);
  /** Custom controls projected at the trailing end of the toolbar. */
  readonly barEnd = contentChild(GenericMarkdownEditorBarEnd);

  /** Whether the tabs toolbar row (formatting tools or bar-end controls) should be shown. */
  protected readonly showTabsToolbar = computed(() => {
    if (this.mode() === 'preview') return !!this.barEnd();
    return (this.toolbar() && !this.toolbarHidden()) || !!this.barEnd();
  });

  readonly tabs = computed<GenericTabItem[]>(() => [
    { id: 'write', label: this.writeLabel() },
    { id: 'preview', label: this.previewLabel() },
  ]);

  /** The `tabs` textarea. */
  private readonly textarea = viewChild<ElementRef<HTMLTextAreaElement>>('textarea');
  /** Element Milkdown mounts on in the `wysiwyg` variant. */
  private readonly surface = viewChild<ElementRef<HTMLElement>>('surface');
  private readonly toolButtons = viewChildren<ElementRef<HTMLButtonElement>>('toolButton');
  private readonly linkField = viewChild(GenericInput);

  private readonly injector = inject(Injector);
  private readonly loadEngine = inject(WYSIWYG_ENGINE_LOADER);
  private readonly errorHandler = inject(ErrorHandler);
  private engine: WysiwygEngine | null = null;
  /** The component is being destroyed: its `value` output no longer accepts emits. */
  private destroyed = false;
  private readonly engineReady = signal(false);
  /** The engine chunk failed to load: the editor falls back to the `tabs` variant. */
  private readonly engineFailed = signal(false);
  /** `focus()` was called before the engine mounted. */
  private focusWhenReady = false;
  /** Variant actually rendered: `wysiwyg` degrades to `tabs` when its engine cannot load. */
  protected readonly activeVariant = computed(() =>
    this.engineFailed() ? 'tabs' : this.variant(),
  );
  /** Markdown the host holds: the last value the editor emitted or applied from outside. */
  private hostValue = '';
  /** Markdown the editor held when it last told the host, to drop echoes of external loads. */
  private editorMarkdown = '';

  /** The document is empty (drives the placeholder, which must not wait for the debounced emit). */
  protected readonly isEmpty = signal(true);
  protected readonly format = signal<WysiwygState>(NO_FORMAT);
  /** Index of the toolbar button that holds the single tab stop. */
  protected readonly activeTool = signal(0);
  protected readonly linkOpen = signal(false);
  protected readonly linkUrl = signal('');
  protected readonly linkInvalid = signal(false);

  protected readonly tools = computed(() => {
    const format = this.format();
    return [
      { id: 'bold', label: this.boldLabel(), glyph: 'B', pressed: format.bold },
      { id: 'italic', label: this.italicLabel(), glyph: 'I', pressed: format.italic },
      { id: 'code', label: this.codeLabel(), glyph: '<>', pressed: format.code },
      { id: 'link', label: this.linkLabel(), glyph: '', pressed: format.link },
      { id: 'bulletList', label: this.bulletListLabel(), glyph: '•', pressed: null },
      { id: 'heading', label: this.headingLabel(), glyph: 'H2', pressed: null },
      { id: 'quote', label: this.quoteLabel(), glyph: '”', pressed: null },
      { id: 'codeBlock', label: this.codeBlockLabel(), glyph: '{}', pressed: null },
    ] satisfies { id: ToolId; label: string; glyph: string; pressed: boolean | null }[];
  });

  readonly used = computed(() => this.value().length);
  readonly displayCount = computed(() => this.showCount() && this.maxLength() !== undefined);

  /** Counter text for assistive technology, from `countLabel`. */
  readonly countText = computed(() =>
    counterText(this.countLabel(), this.used(), this.maxLength()),
  );
  readonly describedBy = computed(() =>
    idList(
      this.shownError() && this.errorId,
      this.hint() && this.hintId,
      this.displayCount() && this.countId,
    ),
  );

  /** Polite announcement for the counter: only near and at the limit, not on every keystroke. */
  readonly counterStatus = computed(() => {
    const max = this.maxLength();
    if (max === undefined || !this.showCount()) return '';
    const used = this.used();
    if (used >= max) return this.limitLabel();
    return used >= max * 0.9 ? this.nearLimitLabel() : '';
  });

  /** Attributes of the editable element, kept in sync with the inputs. */
  private readonly editorAttributes = computed(() => {
    const attributes: Record<string, string> = {
      role: 'textbox',
      'aria-multiline': 'true',
      'aria-labelledby': this.labelId,
      'aria-required': String(this.required()),
      'aria-disabled': String(this.disabled()),
    };
    const describedBy = this.describedBy();
    if (describedBy) attributes['aria-describedby'] = describedBy;
    if (this.isInvalid()) attributes['aria-invalid'] = 'true';
    if (this.placeholder()) attributes['aria-placeholder'] = this.placeholder();
    if (this.disabled()) attributes['aria-readonly'] = 'true';
    return attributes;
  });

  constructor() {
    // Mounts the engine on the surface and tears it down when the variant changes or the
    // component goes away. The engine module is loaded on first use.
    effect(onCleanup => {
      const surface = this.surface()?.nativeElement;
      if (this.activeVariant() !== 'wysiwyg' || !surface) return;
      let disposed = false;
      let created: WysiwygEngine | null = null;
      const initial = untracked(() => this.value());
      void this.loadEngine()
        .then(async ({ createWysiwygEngine }) => {
          if (disposed) return;
          const engine = await createWysiwygEngine({
            root: surface,
            initial,
            attributes: () => this.editorAttributes(),
            editable: () => !this.disabled(),
            onMarkdown: markdown => this.emitMarkdown(markdown),
            onState: state => {
              this.format.set(state);
              this.isEmpty.set(state.empty);
            },
            onBlur: () => this.flush(),
          });
          if (disposed) return void (await engine.destroy());
          created = engine;
          this.engine = engine;
          this.hostValue = initial;
          this.editorMarkdown = engine.markdown();
          this.engineReady.set(true);
          if (this.focusWhenReady) {
            this.focusWhenReady = false;
            engine.focus();
          }
        })
        .catch((error: unknown) => {
          if (disposed) return;
          // A failed chunk or mount leaves a dead box: show the textarea editor instead, and
          // report why, so a bug that breaks every mount is not a silent switch to a textarea.
          this.errorHandler.handleError(error);
          this.engineFailed.set(true);
          // The focus that `focus()` asked for goes to the textarea that took its place.
          if (this.focusWhenReady) {
            this.focusWhenReady = false;
            afterNextRender(() => this.textarea()?.nativeElement.focus(), {
              injector: this.injector,
            });
          }
        });
      onCleanup(() => {
        disposed = true;
        // A request for focus belongs to this load: it must not take focus from the user later.
        this.focusWhenReady = false;
        // Edits still inside the listener's debounce would be lost with the editor. When the whole
        // component is going away `ngOnDestroy` already delivered them: the output is closed.
        if (!this.destroyed && created && this.engine === created) {
          this.emitMarkdown(created.markdown());
        }
        if (this.engine === created) this.engine = null;
        this.engineReady.set(false);
        this.linkOpen.set(false);
        this.format.set(NO_FORMAT);
        this.isEmpty.set(true);
        void created?.destroy();
      });
    });

    // A new variant is a fresh start: a failed load is tried again, not remembered for good.
    effect(() => {
      this.variant();
      untracked(() => this.engineFailed.set(false));
    });

    // Host-driven value changes: replace the document without echoing them back as an edit.
    effect(() => {
      const value = this.value();
      // Keep engineReady tracked: a value changed during async mount is retried when readiness flips.
      if (!this.engineReady()) return;
      untracked(() => {
        if (!this.engine || value === this.hostValue) return;
        this.hostValue = value;
        this.engine.setMarkdown(value);
        this.editorMarkdown = this.engine.markdown();
      });
    });

    // Inputs that change the editable element's attributes or read-only state.
    effect(() => {
      this.editorAttributes();
      // The address field cannot stay open on a disabled editor: Enter would still edit it.
      if (this.disabled()) untracked(() => this.linkOpen.set(false));
      if (this.engineReady()) untracked(() => this.engine?.refresh());
    });
  }

  /**
   * Delivers the edits that are still inside the listener's debounce. This runs before the `value`
   * output is closed, so a host that removes the editor (a route change, a closed dialog) still
   * receives the last text; an effect cleanup would run too late.
   */
  ngOnDestroy(): void {
    this.flush();
    this.destroyed = true;
  }

  /**
   * Moves focus to the editable area (the textarea, or the formatted area in `wysiwyg`). Called
   * before the `wysiwyg` engine has loaded, it focuses as soon as the engine is ready.
   */
  focus(): void {
    if (this.activeVariant() !== 'wysiwyg') this.textarea()?.nativeElement.focus();
    else if (this.engine) this.engine.focus();
    else this.focusWhenReady = true;
  }

  /** The user changed the document: tell the host once per distinct text. */
  private emitMarkdown(markdown: string): void {
    if (markdown === this.editorMarkdown) return;
    this.editorMarkdown = markdown;
    this.hostValue = markdown;
    this.value.set(markdown);
  }

  /** Emits pending edits now instead of waiting for the listener's debounce. */
  private flush(): void {
    if (this.engine) this.emitMarkdown(this.engine.markdown());
  }

  protected runTool(id: ToolId): void {
    if (this.disabled()) return;
    if (this.activeVariant() === 'wysiwyg') {
      if (!this.engine) return;
      if (id === 'link') return this.openLink();
      this.engine.run(id);
      this.flush();
      return;
    }
    this.runTabsTool(id);
  }

  private runTabsTool(id: ToolId): void {
    const textarea = this.textarea()?.nativeElement;
    if (!textarea || this.disabled()) return;
    const start = textarea.selectionStart ?? 0;
    const end = textarea.selectionEnd ?? 0;
    const edit = applyMarkdown(textarea.value, start, end, id);
    if (typeof textarea.setRangeText === 'function') {
      textarea.setRangeText(edit.value, 0, textarea.value.length, 'preserve');
    } else {
      textarea.value = edit.value;
    }
    this.value.set(edit.value);
    textarea.dispatchEvent(new Event('input', { bubbles: true }));
    textarea.focus();
    textarea.setSelectionRange(edit.selectionStart, edit.selectionEnd);
  }

  protected onTextareaKeydown(event: KeyboardEvent): void {
    if (this.disabled() || !this.toolbar() || this.toolbarHidden()) return;
    if (event.altKey && event.key === 'F10') {
      event.preventDefault();
      this.focusToolbar();
      return;
    }
    if (!(event.ctrlKey || event.metaKey) || event.altKey || event.shiftKey) return;
    const key = event.key.toLowerCase();
    if (key === 'b') {
      event.preventDefault();
      this.runTabsTool('bold');
    } else if (key === 'i') {
      event.preventDefault();
      this.runTabsTool('italic');
    } else if (key === 'k') {
      event.preventDefault();
      this.runTabsTool('link');
    }
  }

  protected openLink(): void {
    if (!this.engine || this.disabled()) return;
    this.linkUrl.set(this.format().linkHref);
    this.linkInvalid.set(false);
    this.linkOpen.set(true);
    afterNextRender(() => this.linkField()?.focus(), { injector: this.injector });
  }

  protected applyLink(): void {
    if (this.disabled()) return this.closeLink();
    // An empty address removes an existing link; with no link there is nothing to do.
    const href = this.linkUrl().trim() ? parseLinkUrl(this.linkUrl()) : '';
    if (href === null) {
      this.linkInvalid.set(true);
      return;
    }
    this.engine?.applyLink(href);
    this.flush();
    this.closeLink();
  }

  /** Closes the address field and returns focus to the editable area. */
  protected closeLink(): void {
    this.linkOpen.set(false);
    this.linkInvalid.set(false);
    this.engine?.focus();
  }

  protected onLinkKeydown(event: KeyboardEvent): void {
    if (event.key === 'Enter') {
      event.preventDefault();
      this.applyLink();
    } else if (event.key === 'Escape') {
      event.preventDefault();
      event.stopPropagation();
      this.closeLink();
    }
  }

  protected onSurfaceKeydown(event: KeyboardEvent): void {
    if ((event.ctrlKey || event.metaKey) && !event.altKey && event.key.toLowerCase() === 'k') {
      event.preventDefault();
      this.openLink();
    } else if (event.altKey && event.key === 'F10') {
      event.preventDefault();
      this.focusToolbar();
    } else if ((event.ctrlKey || event.metaKey) && event.key === 'Enter') {
      // A keyboard submit runs the host's handler right after this one, inside the debounce.
      this.flush();
    }
  }

  /** Alt+F10 target: the button that holds the tab stop, or the first enabled one. */
  private focusToolbar(): void {
    const buttons = this.toolButtons().map(ref => ref.nativeElement);
    (buttons[this.activeTool()] ?? buttons[0])?.focus();
  }

  protected onToolbarKeydown(event: KeyboardEvent): void {
    if (event.key === 'Escape') {
      event.preventDefault();
      if (this.activeVariant() === 'wysiwyg') {
        this.engine?.focus();
      } else {
        this.textarea()?.nativeElement.focus();
      }
      return;
    }
    const buttons = this.toolButtons().map(ref => ref.nativeElement);
    const current = buttons.indexOf(document.activeElement as HTMLButtonElement);
    if (current < 0) return;
    const last = buttons.length - 1;
    const next = {
      ArrowRight: current === last ? 0 : current + 1,
      ArrowLeft: current === 0 ? last : current - 1,
      Home: 0,
      End: last,
    }[event.key];
    if (next === undefined) return;
    event.preventDefault();
    this.activeTool.set(next);
    buttons[next].focus();
  }

  /** Id of the panel controlled by a tab (same scheme as `generic-tabs` given our `uid` prefix). */
  panelId(tab: GenericMarkdownEditorMode): string {
    return `${this.uid}-panel-${tab}`;
  }

  /** Id of a tab, referenced by its panel's `aria-labelledby`. */
  tabId(tab: GenericMarkdownEditorMode): string {
    return `${this.uid}-tab-${tab}`;
  }

  /** The prefix handed to `generic-tabs`, so tab and panel ids line up. */
  protected readonly idPrefix = this.uid;

  setMode(id: string): void {
    if (id === 'write' || id === 'preview') this.mode.set(id);
  }

  onInput(event: Event): void {
    this.value.set((event.target as HTMLTextAreaElement).value);
  }
}
