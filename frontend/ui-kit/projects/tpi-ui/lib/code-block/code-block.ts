import {
  ChangeDetectionStrategy,
  Component,
  DOCUMENT,
  DestroyRef,
  ElementRef,
  computed,
  inject,
  input,
  output,
  signal,
  viewChild,
} from '@angular/core';

/** How long the "Copiado" confirmation stays, in milliseconds. */
const COPIED_MS = 1500;
/** How long the copy failure notice stays, in milliseconds. */
const COPY_FAILED_MS = 6000;

/**
 * Read-only code snippet with an optional filename header and a copy-to-clipboard button.
 *
 * @example
 * ```html
 * <generic-code-block [code]="snippet" language="ts" filename="main.ts" appearance="terminal" />
 * ```
 */
@Component({
  selector: 'generic-code-block',
  changeDetection: ChangeDetectionStrategy.OnPush,
  templateUrl: './code-block.html',
  styleUrl: './code-block.css',
})
export class GenericCodeBlock {
  private readonly document = inject(DOCUMENT);

  /** Source text to display. Rendered verbatim, never evaluated. */
  readonly code = input.required<string>();
  /** Visual appearance of the snippet. Defaults to `default`. */
  readonly appearance = input<'default' | 'terminal'>('default');
  /** Language tag shown in the header, e.g. `ts`. Empty hides it. */
  readonly language = input('');
  /** Filename shown in the header. Empty hides it. */
  readonly filename = input('');
  /** Whether the copy button is rendered. */
  readonly showCopyButton = input(true);
  /**
   * Notice shown when the snippet cannot reach the clipboard (permission denied, a page served
   * over HTTP or a browser without the Clipboard API).
   */
  readonly copyFailedLabel = input(
    'No se pudo copiar el código al portapapeles. Revisá los permisos de tu navegador o copialo manualmente.',
  );
  /** Emits after the snippet reaches the clipboard. */
  readonly copied = output<void>();
  /** Emits when the snippet could not reach the clipboard; the snippet is left selected. */
  readonly copyFailed = output<void>();

  protected readonly justCopied = signal(false);
  /** True while the copy failure notice is shown. */
  protected readonly copyError = signal(false);
  /** Accessible name of the scrollable snippet region, from the filename or else the language. */
  protected readonly regionLabel = computed(() => {
    const name = this.filename() || this.language();
    return name ? `Código ${name}` : 'Código';
  });

  private readonly codeElement = viewChild.required<ElementRef<HTMLElement>>('codeElement');
  private timer: ReturnType<typeof setTimeout> | undefined;

  constructor() {
    inject(DestroyRef).onDestroy(() => clearTimeout(this.timer));
  }

  /**
   * Copies the snippet and flashes the confirmation for 1.5s. When the clipboard refuses it, a
   * notice says so for 6s and the snippet is selected, so it can be copied by hand.
   */
  async copy(): Promise<void> {
    clearTimeout(this.timer);
    this.copyError.set(false);
    try {
      const clipboard = this.document.defaultView?.navigator.clipboard;
      if (!clipboard) throw new Error('Clipboard API unavailable');
      await clipboard.writeText(this.code());
    } catch {
      // Permission denied, a page served over HTTP or no Clipboard API at all.
      this.justCopied.set(false);
      this.copyError.set(true);
      this.selectCode();
      this.copyFailed.emit();
      this.timer = setTimeout(() => this.copyError.set(false), COPY_FAILED_MS);
      return;
    }
    this.justCopied.set(true);
    this.copied.emit();
    this.timer = setTimeout(() => this.justCopied.set(false), COPIED_MS);
  }

  /** Selects the whole snippet, so the keyboard shortcut or the context menu can copy it. */
  private selectCode(): void {
    const selection = this.document.getSelection();
    if (!selection) return;
    const range = this.document.createRange();
    range.selectNodeContents(this.codeElement().nativeElement);
    selection.removeAllRanges();
    selection.addRange(range);
  }
}
