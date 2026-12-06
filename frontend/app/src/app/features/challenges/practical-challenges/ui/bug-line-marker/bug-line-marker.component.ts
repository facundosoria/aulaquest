import {
  ChangeDetectionStrategy,
  Component,
  ElementRef,
  computed,
  inject,
  input,
  linkedSignal,
  output,
  signal,
} from '@angular/core';

import { GenericButton, GenericButtonStyle } from '@2026-p4-fe/ui';

import { I18nParams, I18nPort, TPipe } from '../../../../../core/i18n';

import { CodeToken, highlightLine } from '../../data-access/code-highlight';
import { LineRange } from '../../data-access/inline-attempt.models';
import {
  isLineMarked,
  isSpanMarked,
  toggleLine,
  toggleLineSpan,
} from '../../data-access/inline-workbench';

let nextMarkerId = 0;

/** Lines a Page Up or Page Down jumps. */
const PAGE_LINES = 10;

/** A line of the code with how it is marked. */
interface MarkerRow {
  readonly number: number;
  readonly tokens: readonly CodeToken[];
  readonly marked: boolean;
  /** Whether the line opens a block of marked lines, where its tag is shown. */
  readonly opensBlock: boolean;
  /** Whether the line is the first one of the block being picked. */
  readonly start: boolean;
  /** Whether the line falls inside the block being picked. */
  readonly preview: boolean;
}

/** The marks before a single click, to undo it when that click opens a double click. */
interface ClickSnapshot {
  readonly line: number;
  readonly ranges: readonly LineRange[];
}

/**
 * Read-only code whose lines are marked as bugs, in blocks. A click on a line opens a block and a
 * click on another line marks every line between both; a double click marks only its line, and so
 * do two clicks on the same line. A block whose lines were all marked is unmarked the same way, and
 * a double click on a marked line unmarks it. While a block is open, the lines up to the one under
 * the pointer show it, and Escape or «Cancelar» drops it.
 *
 * The whole line takes the click, but its number is the only control: with the keyboard the
 * numbers are one stop, the arrows move between them and Space or Enter clicks the focused one. A
 * marked line also carries a text tag, so the mark is never told by color alone. It only emits the
 * new marks.
 */
@Component({
  selector: 'app-bug-line-marker',
  imports: [GenericButton, GenericButtonStyle, TPipe],
  changeDetection: ChangeDetectionStrategy.OnPush,
  host: {
    '[class.interactive]': '!readonly()',
    '(pointerleave)': 'clearPreview()',
  },
  template: `
    <p class="tpi-sr-only" [id]="hintId">{{ 'inlineWorkbench.marker.keyboardHint' | t }}</p>
    @if (!readonly()) {
      <p class="mouse-hint">{{ 'inlineWorkbench.marker.mouseHint' | t }}</p>
    }
    <ol
      class="code"
      [class.code-pending]="pendingStart() !== null"
      [attr.aria-label]="label()"
      [attr.aria-describedby]="readonly() ? null : hintId"
    >
      @for (row of rows(); track row.number) {
        <li
          class="row"
          [attr.data-line]="row.number"
          [class.row-marked]="row.marked"
          [class.row-preview]="row.preview"
          [class.row-start]="row.start"
        >
          <button
            genericButton
            variant="quiet"
            size="sm"
            type="button"
            class="number"
            [attr.data-line]="row.number"
            [attr.tabindex]="row.number === activeLine() ? 0 : -1"
            [attr.aria-pressed]="row.marked"
            [attr.aria-label]="'codeLines.line' | t: { line: row.number }"
            [disabled]="readonly()"
            (click)="onLineClick($event, row.number)"
            (keydown)="onKeydown($event, row.number)"
            (focus)="onLineFocus(row.number)"
            (pointerenter)="onLineHover(row.number)"
          >
            {{ row.number }}
          </button>
          <code class="text">
            @for (token of row.tokens; track $index) {
              <span [class]="'tok-' + token.kind">{{ token.text }}</span>
            }
          </code>
          @if (row.start) {
            <span class="tag tag-start">{{ 'inlineWorkbench.marker.startTag' | t }}</span>
          }
          @if (row.opensBlock) {
            <span class="tag">{{ tag() }}</span>
          }
        </li>
      }
    </ol>
    @if (pendingStart(); as start) {
      <div class="pending">
        <span>{{ 'inlineWorkbench.marker.pending' | t: { line: start } }}</span>
        <generic-button variant="ghost" size="sm" (click)="cancelBlock()">
          {{ 'common.actions.cancel' | t }}
        </generic-button>
      </div>
    }
    <p class="tpi-sr-only" aria-live="polite">{{ announcement() }}</p>
  `,
  styleUrls: ['../code-surface/code-surface.css', './bug-line-marker.component.css'],
})
export class BugLineMarkerComponent {
  /** Lines of the code. */
  readonly lines = input.required<readonly string[]>();
  /** Language of the code, to color its keywords. */
  readonly language = input('plaintext');
  /** Marked lines, as blocks. */
  readonly ranges = input<readonly LineRange[]>([]);
  /** Shows the marks without letting them change. */
  readonly readonly = input(false);
  /** Accessible name of the code. */
  readonly label = input.required<string>();
  /** Tag of a marked block: whose mark it is. */
  readonly tag = input.required<string>();
  /** Emits the marks after each change, as blocks of consecutive lines. */
  readonly rangesChange = output<LineRange[]>();

  /** Line whose number takes the keyboard focus. */
  readonly activeLine = signal(1);
  /** Line under the pointer or the focus, where the open block would end. */
  readonly previewEnd = signal<number | null>(null);
  /** Last change, announced to screen readers. */
  readonly announcement = signal('');
  readonly hintId = `bug-line-marker-hint-${nextMarkerId++}`;

  private readonly i18n = inject(I18nPort);
  private readonly host = inject<ElementRef<HTMLElement>>(ElementRef);
  /** First line of the open block, picked by the last click; locking the marks drops it. */
  private readonly start = linkedSignal<boolean, number | null>({
    source: this.readonly,
    computation: () => null,
  });
  /** Marks before the last single click, in case it is the first one of a double click. */
  private beforeClick: ClickSnapshot | null = null;

  /** First line of the open block, if one is open. */
  readonly pendingStart = this.start.asReadonly();

  private readonly highlighted = computed(() => {
    const state = { inBlockComment: false };
    return this.lines().map(line => highlightLine(line, this.language(), state));
  });

  readonly rows = computed<MarkerRow[]>(() => {
    const ranges = this.ranges();
    const start = this.pendingStart();
    const end = this.previewEnd() ?? start;
    const low = start === null || end === null ? 0 : Math.min(start, end);
    const high = start === null || end === null ? -1 : Math.max(start, end);
    return this.highlighted().map((tokens, index) => {
      const number = index + 1;
      const marked = isLineMarked(ranges, number);
      return {
        number,
        tokens,
        marked,
        opensBlock: marked && !isLineMarked(ranges, number - 1),
        start: number === start,
        preview: number >= low && number <= high,
      };
    });
  });

  /**
   * Moves the keyboard focus to a line and shows it, as the lists of marks do to jump to a block.
   * @param line the line
   */
  focusLine(line: number): void {
    const target = Math.min(Math.max(1, line), Math.max(1, this.lines().length));
    this.activeLine.set(target);
    const button = this.host.nativeElement.querySelector<HTMLButtonElement>(
      `button[data-line="${target}"]`,
    );
    button?.focus();
    button?.scrollIntoView?.({ block: 'nearest' });
  }

  /**
   * A click on a line. The second click of a double click undoes the first one and marks only the
   * line; Space and Enter on a number reach here as single clicks.
   * @param event the click
   * @param line the line
   */
  onLineClick(event: MouseEvent, line: number): void {
    if (this.readonly()) return;
    if (event.detail === 2) {
      this.markOnly(line);
      return;
    }
    // A third click of the same burst changes nothing more.
    if (event.detail > 2) return;
    this.beforeClick = { line, ranges: this.ranges() };
    this.pick(line);
  }

  /**
   * Keys of a line number: arrows, Home, End and the page keys move, Escape drops the open block.
   * @param event the key
   * @param line the line whose number has the focus
   */
  onKeydown(event: KeyboardEvent, line: number): void {
    const count = this.lines().length;
    let next: number;
    switch (event.key) {
      case 'ArrowDown':
        next = line + 1;
        break;
      case 'ArrowUp':
        next = line - 1;
        break;
      case 'Home':
        next = 1;
        break;
      case 'End':
        next = count;
        break;
      case 'PageDown':
        next = line + PAGE_LINES;
        break;
      case 'PageUp':
        next = line - PAGE_LINES;
        break;
      case 'Escape':
        if (this.pendingStart() === null) return;
        event.preventDefault();
        this.cancelBlock();
        return;
      default:
        return;
    }
    event.preventDefault();
    this.focusLine(next);
  }

  /**
   * Follows the focus: the focused number keeps the keyboard stop and ends the open block.
   * @param line the focused line
   */
  onLineFocus(line: number): void {
    this.activeLine.set(line);
    this.previewEnd.set(line);
  }

  /**
   * Follows the pointer over the lines: while a block is open, the line under it ends the preview.
   * @param line the line under the pointer
   */
  onLineHover(line: number): void {
    if (this.start() !== null) this.previewEnd.set(line);
  }

  /** Stops previewing the open block once the pointer leaves the code. */
  clearPreview(): void {
    this.previewEnd.set(null);
  }

  /** Drops the open block; when its «Cancelar» had the focus, the focus goes back to the code. */
  cancelBlock(): void {
    if (this.start() === null) return;
    const pending = this.host.nativeElement.querySelector('.pending');
    const focusInPending = pending?.contains(document.activeElement) ?? false;
    this.start.set(null);
    this.beforeClick = null;
    this.announce('inlineWorkbench.marker.blockCancelled');
    if (focusInPending) this.focusLine(this.activeLine());
  }

  /**
   * A single click: opens a block on its line, or closes the open one there. Closing it on the
   * line that opened it marks only that line.
   * @param line the line
   */
  private pick(line: number): void {
    this.activeLine.set(line);
    const start = this.start();
    if (start === null) {
      this.start.set(line);
      this.previewEnd.set(line);
      this.announce('inlineWorkbench.marker.blockStarted', { line });
      return;
    }
    this.start.set(null);
    if (start === line) {
      this.toggleOne(this.ranges(), line);
    } else {
      this.toggleSpan(start, line);
    }
  }

  /**
   * A double click: undoes what its first click did and marks or unmarks only its line.
   * @param line the line
   */
  private markOnly(line: number): void {
    const snapshot = this.beforeClick;
    const before = snapshot?.line === line ? snapshot.ranges : this.ranges();
    this.beforeClick = null;
    this.start.set(null);
    this.activeLine.set(line);
    this.toggleOne(before, line);
  }

  private toggleOne(ranges: readonly LineRange[], line: number): void {
    const wasMarked = isLineMarked(ranges, line);
    this.rangesChange.emit(toggleLine(ranges, line));
    this.announce(wasMarked ? 'inlineWorkbench.marker.unmarked' : 'inlineWorkbench.marker.marked', {
      line,
    });
  }

  private toggleSpan(first: number, last: number): void {
    const ranges = this.ranges();
    const from = Math.min(first, last);
    const to = Math.max(first, last);
    const wasMarked = isSpanMarked(ranges, from, to);
    this.rangesChange.emit(toggleLineSpan(ranges, from, to));
    this.announce(
      wasMarked ? 'inlineWorkbench.marker.unmarkedSpan' : 'inlineWorkbench.marker.markedSpan',
      { from, to },
    );
  }

  private announce(key: string, params?: I18nParams): void {
    this.announcement.set(this.i18n.t(key, params));
  }
}
