import {
  afterNextRender,
  ChangeDetectionStrategy,
  Component,
  ElementRef,
  booleanAttribute,
  computed,
  effect,
  inject,
  Injector,
  input,
  signal,
  viewChild,
} from '@angular/core';
import { GenericCopyButton } from '../copy-button/copy-button';
import { AnsiSegment, parseAnsi, stripAnsi } from './ansi';

/** Distance in px from the bottom still counted as "at the end". */
const END_TOLERANCE = 4;

/**
 * Read-only terminal output: ANSI colours and line handling, a copy button and scroll-to-end.
 * It only displays text; it never runs or talks to a process. Rendered as a `role="log"`
 * region, so appended output is announced politely.
 *
 * @example
 * ```html
 * <generic-terminal-view [text]="output" label="Test output" />
 * ```
 */
@Component({
  selector: 'generic-terminal-view',
  imports: [GenericCopyButton],
  changeDetection: ChangeDetectionStrategy.OnPush,
  templateUrl: './terminal-view.html',
  styleUrl: './terminal-view.css',
})
export class GenericTerminalView {
  /** Terminal text, ANSI escape sequences included. Rendered as text, never as HTML. */
  readonly text = input.required<string>();
  /** Accessible name of the log region. */
  readonly label = input('Salida de la terminal');
  /** Renders the copy button (copies the text without escape sequences). */
  readonly showCopyButton = input(true, { transform: booleanAttribute });
  /** Keeps the view at the end when the text grows, unless the reader scrolled up. */
  readonly followOutput = input(true, { transform: booleanAttribute });
  /** Maximum height of the scrollable area (any CSS length). */
  readonly maxHeight = input('20rem');
  /** Label of the copy button. */
  readonly copyLabel = input('Copiar salida');
  /** Label of the scroll-to-end button. */
  readonly scrollToEndLabel = input('Ir al final');

  private readonly injector = inject(Injector);
  private readonly viewport = viewChild.required<ElementRef<HTMLElement>>('viewport');
  /** Whether the viewport is scrolled to the end. */
  protected readonly atEnd = signal(true);

  /** Parsed lines of styled segments. */
  protected readonly lines = computed<AnsiSegment[][]>(() => parseAnsi(this.text()));
  /** Plain text for the clipboard. */
  protected readonly plainText = computed(() => stripAnsi(this.text()));

  constructor() {
    effect(() => {
      this.text();
      if (!this.followOutput() || !this.atEnd()) return;
      // Wait for Angular to render the new lines before measuring.
      afterNextRender(() => this.scrollToEnd(), { injector: this.injector });
    });
  }

  /** Scrolls the output to its last line. */
  scrollToEnd(): void {
    const el = this.viewport().nativeElement;
    el.scrollTop = el.scrollHeight;
    this.atEnd.set(true);
  }

  protected onScroll(): void {
    const el = this.viewport().nativeElement;
    this.atEnd.set(el.scrollHeight - el.scrollTop - el.clientHeight <= END_TOLERANCE);
  }

  protected classes(segment: AnsiSegment): string[] {
    const list: string[] = [];
    if (segment.fg !== null) list.push(`tpi-ansi-fg-${segment.fg}${segment.fgBright ? 'b' : ''}`);
    if (segment.bg !== null) list.push(`tpi-ansi-bg-${segment.bg}${segment.bgBright ? 'b' : ''}`);
    if (segment.bold) list.push('tpi-ansi-bold');
    if (segment.italic) list.push('tpi-ansi-italic');
    if (segment.underline) list.push('tpi-ansi-underline');
    return list;
  }
}
