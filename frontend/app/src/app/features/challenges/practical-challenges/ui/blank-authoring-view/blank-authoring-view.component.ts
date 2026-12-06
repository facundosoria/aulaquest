import {
  ChangeDetectionStrategy,
  Component,
  ElementRef,
  computed,
  inject,
  input,
  output,
  signal,
} from '@angular/core';

import { GenericButton, GenericButtonStyle } from '@2026-p4-fe/ui';

import { TPipe } from '../../../../../core/i18n';

import { CodeToken, highlightLine } from '../../data-access/code-highlight';
import { BlankDraft, CodeSpan, isMarkableSpan } from '../../data-access/inline-answer-key';
import { authoringRows, blankNumbers } from '../../data-access/inline-workbench';

/** A piece of a row: colored code, or a blank with its number and correct answer. */
type ViewPiece =
  | { readonly kind: 'code'; readonly start: number; readonly tokens: readonly CodeToken[] }
  | {
      readonly kind: 'blank';
      readonly start: number;
      readonly blankId: string;
      readonly number: number;
      /** The correct answer, or an ellipsis while it is empty. */
      readonly answer: string;
    };

interface ViewRow {
  readonly number: number;
  readonly pieces: readonly ViewPiece[];
}

/**
 * Read-only code of a code completion as the professor configures it: each blank shows its correct
 * answer and its number, and is a button that opens its configuration. Selecting a fragment of one
 * line shows «Marcar fragmento» at the top right of the code, out of the way of what is read (also
 * Alt+M), which asks the page to turn it into a blank. The offsets it reports are those of the
 * authoring source, markers included.
 */
@Component({
  selector: 'app-blank-authoring-view',
  imports: [GenericButton, GenericButtonStyle, TPipe],
  changeDetection: ChangeDetectionStrategy.OnPush,
  host: {
    '(document:selectionchange)': 'readSelection()',
    '(keydown)': 'onKeydown($event)',
  },
  template: `
    <ol class="code" [attr.aria-label]="label()">
      @for (row of rows(); track row.number) {
        <li class="row">
          <span class="gutter" aria-hidden="true">{{ row.number }}</span>
          <code class="text">
            @for (piece of row.pieces; track piece.start) {
              @if (piece.kind === 'blank') {
                <button
                  genericButton
                  variant="secondary"
                  size="sm"
                  type="button"
                  class="blank"
                  [disabled]="readonly()"
                  [attr.aria-label]="
                    'inlineWorkbench.authoring.blankToken'
                      | t: { n: piece.number, answer: piece.answer }
                  "
                  (click)="configure.emit(piece.blankId)"
                >
                  <span class="blank-answer">{{ piece.answer }}</span>
                  <span class="blank-number" aria-hidden="true">{{ piece.number }}</span>
                </button>
              } @else {
                <span class="piece" [attr.data-start]="piece.start">
                  @for (token of piece.tokens; track $index) {
                    <span [class]="'tok-' + token.kind">{{ token.text }}</span>
                  }
                </span>
              }
            }
          </code>
        </li>
      }
    </ol>
    @if (pending()) {
      <generic-button
        class="mark"
        variant="primary"
        size="sm"
        (mousedown)="$event.preventDefault()"
        (click)="markPending()"
      >
        {{ 'inlineWorkbench.authoring.markFragment' | t }}
      </generic-button>
    }
  `,
  styleUrls: ['../code-surface/code-surface.css', './blank-authoring-view.component.css'],
})
export class BlankAuthoringViewComponent {
  /** The authoring source, with the markers of its blanks. */
  readonly source = input.required<string>();
  /** Language of the code, to color its keywords. */
  readonly language = input('plaintext');
  /** Blanks of the answer key, for the answer each one shows. */
  readonly blanks = input<readonly BlankDraft[]>([]);
  /** Shows the code without configuring or marking anything. */
  readonly readonly = input(false);
  /** Accessible name of the code. */
  readonly label = input.required<string>();
  /** Emits the id of the blank whose configuration is asked for. */
  readonly configure = output<string>();
  /** Emits a fragment of one line to turn into a blank. */
  readonly markFragment = output<CodeSpan>();

  /** Fragment selected right now that can become a blank. */
  readonly pending = signal<CodeSpan | null>(null);

  private readonly host = inject<ElementRef<HTMLElement>>(ElementRef);

  readonly rows = computed<ViewRow[]>(() => {
    const numbers = blankNumbers(this.source());
    const answers = new Map(this.blanks().map(blank => [blank.id, blank.correct.trim()]));
    const state = { inBlockComment: false };
    return authoringRows(this.source()).map(row => ({
      number: row.number,
      pieces: row.pieces.map((piece): ViewPiece => {
        if (!piece.blankId) {
          return {
            kind: 'code',
            start: piece.start,
            tokens: highlightLine(piece.text, this.language(), state),
          };
        }
        const answer = answers.get(piece.blankId) ?? '';
        return {
          kind: 'blank',
          start: piece.start,
          blankId: piece.blankId,
          number: numbers.get(piece.blankId) ?? 0,
          answer: answer === '' ? '…' : answer,
        };
      }),
    }));
  });

  /** Reads the selection of the page and keeps it when it is a fragment that can be marked. */
  readSelection(): void {
    if (this.readonly()) {
      this.pending.set(null);
      return;
    }
    const span = this.spanOf(document.getSelection());
    this.pending.set(span && isMarkableSpan(this.source(), span) ? span : null);
  }

  /** Alt+M turns the selected fragment into a blank. */
  onKeydown(event: KeyboardEvent): void {
    if (event.altKey && event.key.toLowerCase() === 'm' && this.pending()) {
      event.preventDefault();
      this.markPending();
    }
  }

  /** Asks to turn the selected fragment into a blank and clears the selection. */
  markPending(): void {
    const span = this.pending();
    if (!span) return;
    this.pending.set(null);
    document.getSelection()?.removeAllRanges();
    this.markFragment.emit(span);
  }

  /**
   * Maps a selection of the code to offsets of the source: each piece of code carries the offset
   * where it starts, and the text before the selection inside it gives the rest.
   * @param selection the selection of the page
   * @returns the fragment, or null when the selection is empty or outside the code
   */
  private spanOf(selection: Selection | null): CodeSpan | null {
    if (!selection || selection.isCollapsed || selection.rangeCount === 0) {
      return null;
    }
    const range = selection.getRangeAt(0);
    const startPiece = this.pieceOf(range.startContainer);
    const endPiece = this.pieceOf(range.endContainer);
    if (!startPiece || !endPiece) {
      return null;
    }
    const start =
      Number(startPiece.dataset['start']) +
      this.offsetIn(startPiece, range.startContainer, range.startOffset);
    const end =
      Number(endPiece.dataset['start']) +
      this.offsetIn(endPiece, range.endContainer, range.endOffset);
    return end > start ? { start, end } : null;
  }

  private pieceOf(node: Node): HTMLElement | null {
    const element = node instanceof Element ? node : node.parentElement;
    const piece = element?.closest<HTMLElement>('.piece') ?? null;
    return piece && this.host.nativeElement.contains(piece) ? piece : null;
  }

  private offsetIn(piece: HTMLElement, container: Node, offset: number): number {
    const before = document.createRange();
    before.selectNodeContents(piece);
    before.setEnd(container, offset);
    return before.toString().length;
  }
}
