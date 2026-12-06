import {
  ChangeDetectionStrategy,
  Component,
  ElementRef,
  computed,
  inject,
  input,
  output,
} from '@angular/core';

import { GenericIcon, GenericInput, GenericSelect, GenericSelectOption } from '@2026-p4-fe/ui';

import { TPipe } from '../../../../../core/i18n';

import { CodeToken, highlightLine } from '../../data-access/code-highlight';
import { InlineBlank, MAX_WRITTEN_ANSWER } from '../../data-access/inline-attempt.models';
import { answerRows } from '../../data-access/inline-workbench';

/** Narrowest and widest blank, in characters. */
const MIN_BLANK_WIDTH = 10;
const MAX_BLANK_WIDTH = 40;

/** Characters an options blank keeps around its longest option, for the arrow of the select. */
const SELECT_ARROW_WIDTH = 5;

/** How a blank was graded, once the attempt has its grade. */
export type BlankVerdict = 'right' | 'wrong';

/** A blank answered: which one and what the student picked or wrote. */
export interface BlankAnswerChange {
  readonly blankId: string;
  readonly value: string;
}

interface ViewPiece {
  readonly tokens: readonly CodeToken[];
  readonly blank?: InlineBlank;
}

interface ViewRow {
  readonly number: number;
  readonly pieces: readonly ViewPiece[];
}

/**
 * The code of a code completion as the student answers it: each blank is answered in its place,
 * with a select of its options or a field to write it, so Tab goes from one blank to the next. A
 * graded blank says whether it was right with an icon and a word. It only emits each answer.
 */
@Component({
  selector: 'app-blank-answer-view',
  imports: [GenericIcon, GenericInput, GenericSelect, TPipe],
  changeDetection: ChangeDetectionStrategy.OnPush,
  template: `
    <ol class="code" [attr.aria-label]="label()">
      @for (row of rows(); track row.number) {
        <li class="row">
          <span class="gutter" aria-hidden="true">{{ row.number }}</span>
          <code class="text">
            @for (piece of row.pieces; track $index) {
              @if (piece.blank; as blank) {
                <span class="slot" [attr.data-blank]="blank.blankId">
                  @if (blank.kind === 'FREE_TEXT') {
                    <generic-input
                      class="field"
                      inline
                      labelHidden
                      autocomplete="off"
                      [label]="'inlineAttempt.blanks.label' | t: { n: blank.number }"
                      [placeholder]="'inlineAttempt.blanks.label' | t: { n: blank.number }"
                      [chars]="writtenWidth(blank.blankId)"
                      [maxlength]="maxWrittenAnswer"
                      [value]="answers()[blank.blankId] ?? ''"
                      [disabled]="readonly()"
                      (valueChange)="answerChange.emit({ blankId: blank.blankId, value: $event })"
                    />
                  } @else {
                    <generic-select
                      class="field"
                      inline
                      labelHidden
                      [label]="'inlineAttempt.blanks.label' | t: { n: blank.number }"
                      [placeholder]="'inlineWorkbench.attempt.choose' | t: { n: blank.number }"
                      [options]="optionsOf(blank)"
                      [chars]="selectWidth(blank)"
                      [value]="answers()[blank.blankId] ?? ''"
                      [disabled]="readonly()"
                      (valueChange)="answerChange.emit({ blankId: blank.blankId, value: $event })"
                    />
                  }
                  @if (verdicts()[blank.blankId]; as verdict) {
                    <span class="verdict" [class.verdict-right]="verdict === 'right'">
                      <generic-icon [name]="verdict === 'right' ? 'check' : 'close'" [size]="14" />
                      {{
                        (verdict === 'right'
                          ? 'inlineWorkbench.attempt.blankRight'
                          : 'inlineWorkbench.attempt.blankWrong'
                        ) | t
                      }}
                    </span>
                  }
                </span>
              } @else {
                @for (token of piece.tokens; track $index) {
                  <span [class]="'tok-' + token.kind">{{ token.text }}</span>
                }
              }
            }
          </code>
        </li>
      }
    </ol>
  `,
  styleUrls: ['../code-surface/code-surface.css', './blank-answer-view.component.css'],
})
export class BlankAnswerViewComponent {
  /** Code the student reads, with a `[[n]]` placeholder for each blank. */
  readonly source = input.required<string>();
  /** Language of the code, to color its keywords. */
  readonly language = input('plaintext');
  /** Blanks of the attempt. */
  readonly blanks = input<readonly InlineBlank[]>([]);
  /** Answer of each blank, by blank id. */
  readonly answers = input<Readonly<Record<string, string>>>({});
  /** Verdict of each graded blank, by blank id. */
  readonly verdicts = input<Readonly<Record<string, BlankVerdict>>>({});
  /** Shows the answers without letting them change. */
  readonly readonly = input(false);
  /** Accessible name of the code. */
  readonly label = input.required<string>();
  /** Emits each answer as the student picks or writes it. */
  readonly answerChange = output<BlankAnswerChange>();

  readonly maxWrittenAnswer = MAX_WRITTEN_ANSWER;

  private readonly host = inject<ElementRef<HTMLElement>>(ElementRef);

  readonly rows = computed<ViewRow[]>(() => {
    const byNumber = new Map(this.blanks().map(blank => [blank.number, blank]));
    const state = { inBlockComment: false };
    return answerRows(this.source()).map(row => ({
      number: row.number,
      pieces: row.pieces.map(piece => {
        const blank = piece.blankNumber === undefined ? undefined : byNumber.get(piece.blankNumber);
        return blank
          ? { tokens: [], blank }
          : { tokens: highlightLine(piece.text, this.language(), state) };
      }),
    }));
  });

  /**
   * Moves the focus to the control of a blank, as the progress list does.
   * @param blankId the blank
   */
  focusBlank(blankId: string): void {
    const slot = this.host.nativeElement.querySelector<HTMLElement>(
      `[data-blank="${CSS.escape(blankId)}"]`,
    );
    slot?.querySelector<HTMLElement>('input, select, button')?.focus();
    slot?.scrollIntoView?.({ block: 'nearest' });
  }

  /**
   * Options of a blank for its select.
   * @param blank the blank
   * @returns its options
   */
  optionsOf(blank: InlineBlank): GenericSelectOption[] {
    return blank.options.map(option => ({ value: option, label: option }));
  }

  /**
   * Width of a written blank: it grows with what the student types, so it never hints at the
   * length of the answer.
   * @param blankId the blank
   * @returns the width in characters
   */
  writtenWidth(blankId: string): number {
    const typed = this.answers()[blankId]?.length ?? 0;
    return Math.min(MAX_BLANK_WIDTH, Math.max(MIN_BLANK_WIDTH, typed + 2));
  }

  /**
   * Width of an options blank: room for its longest option, so every option reads whole.
   * @param blank the blank
   * @returns the width in characters
   */
  selectWidth(blank: InlineBlank): number {
    const longest = Math.max(0, ...blank.options.map(option => option.length));
    return Math.min(MAX_BLANK_WIDTH, Math.max(MIN_BLANK_WIDTH, longest + SELECT_ARROW_WIDTH));
  }
}
