import {
  ChangeDetectionStrategy,
  Component,
  computed,
  inject,
  input,
  output,
  signal,
} from '@angular/core';

import {
  GenericButton,
  GenericInput,
  GenericRadioGroup,
  GenericRadioOption,
  GenericSelect,
  GenericSelectOption,
  GenericTextarea,
} from '@2026-p4-fe/ui';

import { I18nPort, TPipe } from '../../../../../core/i18n';

import {
  DraftBlankForm,
  DraftGapForm,
  DraftQuestionForm,
  GAP_MAX_OPTIONS,
  GAP_MIN_OPTIONS,
  MATCHING_MAX_PAIRS,
  MATCHING_MIN_PAIRS,
  MULTIPLE_CHOICE_OPTIONS,
  ORDERING_MAX_ITEMS,
  ORDERING_MIN_ITEMS,
  changeBlankType,
  formPointsTotal,
  resizeBlanks,
  resizeGaps,
} from '../../data-access/draft-review.rules';
import {
  DRAFT_QUESTION_BLANK_TYPES,
  GENERATED_QUESTION_TYPE_LABELS,
  GeneratedQuestionType,
} from '../../data-access/question-generator.models';

/** Moves an entry of a list one place; the list is copied. */
const moved = <T>(list: readonly T[], from: number, to: number): T[] => {
  const copy = [...list];
  [copy[from], copy[to]] = [copy[to], copy[from]];
  return copy;
};

/** Replaces an entry of a list; the list is copied. */
const replaced = <T>(list: readonly T[], index: number, value: T): T[] =>
  list.map((current, position) => (position === index ? value : current));

/**
 * The answer fields of a generated question of the types that use the course material, while
 * the professor edits it (E5): pairs, items to order, gaps, a value with its margin, or the blanks
 * of a cloze question with their type and points. Presentational: it emits every change and the
 * card keeps the edition, validates it and sends it.
 */
@Component({
  selector: 'app-draft-answer-editor',
  imports: [TPipe, GenericButton, GenericInput, GenericRadioGroup, GenericSelect, GenericTextarea],
  template: `
    @let f = form();
    <p class="tpi-sr-only" role="status">{{ announcement() }}</p>
    @switch (type()) {
      @case ('MATCHING') {
        @for (pair of f.pairs ?? []; track $index; let index = $index) {
          <fieldset class="group">
            <legend>{{ 'theoretical.draftQuestion.pairTitle' | t: { number: index + 1 } }}</legend>
            <div class="row">
              <generic-input
                [label]="'theoretical.draftQuestion.pairLeft' | t: { number: index + 1 }"
                [value]="pair.left"
                (valueChange)="setPair(index, { left: $event, right: pair.right })"
              />
              <generic-input
                [label]="'theoretical.draftQuestion.pairRight' | t: { number: index + 1 }"
                [value]="pair.right"
                (valueChange)="setPair(index, { left: pair.left, right: $event })"
              />
            </div>
            <div class="actions">
              <generic-button
                variant="ghost"
                size="sm"
                destructive
                [ariaLabel]="'theoretical.draftQuestion.removePairLabel' | t: { number: index + 1 }"
                [disabled]="(f.pairs ?? []).length <= minPairs"
                (click)="removePair(index)"
              >
                {{ 'theoretical.draftQuestion.removePair' | t }}
              </generic-button>
            </div>
          </fieldset>
        }
        <div class="actions">
          <generic-button
            variant="secondary"
            size="sm"
            [disabled]="(f.pairs ?? []).length >= maxPairs"
            (click)="addPair()"
          >
            {{ 'theoretical.draftQuestion.addPair' | t }}
          </generic-button>
        </div>
      }
      @case ('ORDERING') {
        <ol class="items">
          @for (item of f.orderedItems ?? []; track $index; let index = $index, last = $last) {
            <li class="item">
              <generic-input
                [label]="'theoretical.draftQuestion.position' | t: { number: index + 1 }"
                [value]="item"
                (valueChange)="setItem(index, $event)"
              />
              <div class="actions">
                <generic-button
                  variant="ghost"
                  size="sm"
                  [ariaLabel]="'theoretical.draftQuestion.moveUpLabel' | t: { number: index + 1 }"
                  [disabled]="index === 0"
                  (click)="moveItem(index, index - 1)"
                >
                  {{ 'theoretical.draftQuestion.moveUp' | t }}
                </generic-button>
                <generic-button
                  variant="ghost"
                  size="sm"
                  [ariaLabel]="'theoretical.draftQuestion.moveDownLabel' | t: { number: index + 1 }"
                  [disabled]="last"
                  (click)="moveItem(index, index + 1)"
                >
                  {{ 'theoretical.draftQuestion.moveDown' | t }}
                </generic-button>
                <generic-button
                  variant="ghost"
                  size="sm"
                  destructive
                  [ariaLabel]="
                    'theoretical.draftQuestion.removeItemLabel' | t: { number: index + 1 }
                  "
                  [disabled]="(f.orderedItems ?? []).length <= minItems"
                  (click)="removeItem(index)"
                >
                  {{ 'theoretical.draftQuestion.removeItem' | t }}
                </generic-button>
              </div>
            </li>
          }
        </ol>
        <div class="actions">
          <generic-button
            variant="secondary"
            size="sm"
            [disabled]="(f.orderedItems ?? []).length >= maxItems"
            (click)="addItem()"
          >
            {{ 'theoretical.draftQuestion.addItem' | t }}
          </generic-button>
        </div>
      }
      @case ('MISSING_WORD') {
        <generic-textarea
          [label]="'theoretical.draftQuestion.text' | t"
          [hint]="'theoretical.draftQuestion.textHint' | t"
          [rows]="3"
          [value]="f.text ?? ''"
          (valueChange)="setGapText($event)"
        />
        @for (gap of f.gaps ?? []; track $index; let number = $index) {
          <fieldset class="group">
            <legend>{{ 'theoretical.draftQuestion.gap' | t: { number: number + 1 } }}</legend>
            @for (option of gap.options; track $index; let optionIndex = $index) {
              <generic-input
                [label]="
                  'theoretical.draftQuestion.gapOption'
                    | t: { option: optionIndex + 1, number: number + 1 }
                "
                [value]="option"
                (valueChange)="setGapOption(number, optionIndex, $event)"
              />
            }
            <generic-radio-group
              orientation="horizontal"
              [label]="'theoretical.draftQuestion.gapCorrect' | t: { number: number + 1 }"
              [name]="questionId() + '-gap-' + number"
              [options]="choicesOf(gap.options)"
              [value]="gap.correctIndex?.toString()"
              (valueChange)="
                setGap(number, { options: gap.options, correctIndex: toIndex($event) })
              "
            />
            <div class="actions">
              <generic-button
                variant="ghost"
                size="sm"
                destructive
                [ariaLabel]="
                  'theoretical.draftQuestion.removeOptionLabel' | t: { number: number + 1 }
                "
                [disabled]="gap.options.length <= minOptions"
                (click)="removeGapOption(number)"
              >
                {{ 'theoretical.draftQuestion.removeOption' | t }}
              </generic-button>
              <generic-button
                variant="secondary"
                size="sm"
                [disabled]="gap.options.length >= maxOptions"
                (click)="addGapOption(number)"
              >
                {{ 'theoretical.draftQuestion.addOption' | t }}
              </generic-button>
            </div>
          </fieldset>
        }
      }
      @case ('NUMERIC') {
        <div class="row">
          <generic-input
            [label]="'theoretical.draftQuestion.expectedValue' | t"
            inputmode="decimal"
            [value]="f.expectedValue ?? ''"
            (valueChange)="formChange.emit({ expectedValue: $event })"
          />
          <generic-input
            [label]="'theoretical.draftQuestion.tolerance' | t"
            inputmode="decimal"
            [value]="f.tolerance ?? ''"
            (valueChange)="formChange.emit({ tolerance: $event })"
          />
        </div>
      }
      @case ('CLOZE') {
        <generic-textarea
          [label]="'theoretical.draftQuestion.text' | t"
          [hint]="'theoretical.draftQuestion.textHint' | t"
          [rows]="3"
          [value]="f.text ?? ''"
          (valueChange)="setBlankText($event)"
        />
        @for (blank of f.blanks ?? []; track $index; let number = $index) {
          <fieldset class="group">
            <legend>{{ 'theoretical.draftQuestion.gap' | t: { number: number + 1 } }}</legend>
            <div class="row">
              <generic-select
                [label]="'theoretical.draftQuestion.blankType' | t: { number: number + 1 }"
                [options]="blankTypeOptions()"
                [value]="blank.type"
                (valueChange)="setBlankType(number, $event)"
              />
              <generic-input
                [label]="'theoretical.draftQuestion.points' | t: { number: number + 1 }"
                inputmode="decimal"
                [value]="blank.points"
                (valueChange)="setBlank(number, { points: $event })"
              />
            </div>
            @switch (blank.type) {
              @case ('MULTIPLE_CHOICE') {
                @for (index of optionIndexes; track index) {
                  <generic-input
                    [label]="
                      'theoretical.draftQuestion.blankOption'
                        | t: { option: index + 1, number: number + 1 }
                    "
                    [value]="blank.options?.[index] ?? ''"
                    (valueChange)="setBlankOption(number, index, $event)"
                  />
                }
                <generic-radio-group
                  orientation="horizontal"
                  [label]="'theoretical.draftQuestion.blankCorrect' | t: { number: number + 1 }"
                  [name]="questionId() + '-blank-' + number"
                  [options]="choicesOf(blank.options ?? [], optionIndexes.length)"
                  [value]="blank.correctOptionIndex?.toString()"
                  (valueChange)="setBlank(number, { correctOptionIndex: toIndex($event) })"
                />
              }
              @case ('SHORT_ANSWER') {
                <generic-input
                  [label]="'theoretical.draftQuestion.blankWord' | t: { number: number + 1 }"
                  [value]="blank.expectedAnswer ?? ''"
                  (valueChange)="setBlank(number, { expectedAnswer: $event })"
                />
              }
              @case ('NUMERIC') {
                <div class="row">
                  <generic-input
                    [label]="'theoretical.draftQuestion.blankValue' | t: { number: number + 1 }"
                    inputmode="decimal"
                    [value]="blank.expectedValue ?? ''"
                    (valueChange)="setBlank(number, { expectedValue: $event })"
                  />
                  <generic-input
                    [label]="'theoretical.draftQuestion.blankTolerance' | t: { number: number + 1 }"
                    inputmode="decimal"
                    [value]="blank.tolerance ?? ''"
                    (valueChange)="setBlank(number, { tolerance: $event })"
                  />
                </div>
              }
            }
          </fieldset>
        }
        <p class="total" aria-live="polite">
          {{ 'theoretical.draftQuestion.total' | t: { total: pointsTotal() } }}
        </p>
      }
    }
  `,
  styleUrls: ['./draft-answer-editor.component.css'],
  changeDetection: ChangeDetectionStrategy.OnPush,
})
export class DraftAnswerEditorComponent {
  private readonly i18n = inject(I18nPort);

  /** The type of the question, which the edition cannot change. */
  readonly type = input.required<GeneratedQuestionType>();
  /** The edition in progress, which the card keeps. */
  readonly form = input.required<DraftQuestionForm>();
  /** Id of the question, so the radio groups of two cards never share a name. */
  readonly questionId = input.required<string>();
  /** The professor changed a field: the card merges it into the edition. */
  readonly formChange = output<Partial<DraftQuestionForm>>();

  protected readonly minPairs = MATCHING_MIN_PAIRS;
  protected readonly maxPairs = MATCHING_MAX_PAIRS;
  protected readonly minItems = ORDERING_MIN_ITEMS;
  protected readonly maxItems = ORDERING_MAX_ITEMS;
  protected readonly minOptions = GAP_MIN_OPTIONS;
  protected readonly maxOptions = GAP_MAX_OPTIONS;
  protected readonly optionIndexes = Array.from({ length: MULTIPLE_CHOICE_OPTIONS }, (_, i) => i);

  /** What the status region reads after an item is moved. */
  protected readonly announcement = signal('');

  protected readonly blankTypeOptions = computed<GenericSelectOption[]>(() => {
    this.i18n.lang();
    return DRAFT_QUESTION_BLANK_TYPES.map(type => ({
      value: type,
      label: this.i18n.t(GENERATED_QUESTION_TYPE_LABELS[type]),
    }));
  });

  protected readonly pointsTotal = computed(() => formPointsTotal(this.form().blanks ?? []));

  /**
   * The options of a gap or blank as radio choices, by their text, or by their number while
   * they are empty.
   */
  protected choicesOf(options: readonly string[], count = options.length): GenericRadioOption[] {
    return Array.from({ length: count }, (_, index) => {
      const text = options[index]?.trim() ?? '';
      return {
        value: String(index),
        label:
          text === ''
            ? this.i18n.t('theoretical.draftQuestion.optionFallback', { number: index + 1 })
            : text,
      };
    });
  }

  protected toIndex(value: string | undefined): number | undefined {
    return value === undefined ? undefined : Number(value);
  }

  protected setPair(index: number, pair: { left: string; right: string }): void {
    this.formChange.emit({ pairs: replaced(this.form().pairs ?? [], index, pair) });
  }

  protected addPair(): void {
    this.formChange.emit({ pairs: [...(this.form().pairs ?? []), { left: '', right: '' }] });
  }

  protected removePair(index: number): void {
    this.formChange.emit({
      pairs: (this.form().pairs ?? []).filter((_, position) => position !== index),
    });
  }

  protected setItem(index: number, text: string): void {
    this.formChange.emit({ orderedItems: replaced(this.form().orderedItems ?? [], index, text) });
  }

  protected moveItem(from: number, to: number): void {
    this.formChange.emit({ orderedItems: moved(this.form().orderedItems ?? [], from, to) });
    this.announcement.set(this.i18n.t('theoretical.draftQuestion.moved', { number: to + 1 }));
  }

  protected addItem(): void {
    this.formChange.emit({ orderedItems: [...(this.form().orderedItems ?? []), ''] });
  }

  protected removeItem(index: number): void {
    this.formChange.emit({
      orderedItems: (this.form().orderedItems ?? []).filter((_, position) => position !== index),
    });
  }

  protected setGapText(text: string): void {
    this.formChange.emit({ text, gaps: resizeGaps(this.form().gaps ?? [], text) });
  }

  protected setGap(index: number, gap: DraftGapForm): void {
    this.formChange.emit({ gaps: replaced(this.form().gaps ?? [], index, gap) });
  }

  protected setGapOption(gapIndex: number, optionIndex: number, text: string): void {
    const gap = (this.form().gaps ?? [])[gapIndex];
    this.setGap(gapIndex, { ...gap, options: replaced(gap.options, optionIndex, text) });
  }

  protected addGapOption(gapIndex: number): void {
    const gap = (this.form().gaps ?? [])[gapIndex];
    this.setGap(gapIndex, { ...gap, options: [...gap.options, ''] });
  }

  /** Removes the last option; a correct option that pointed to it is no longer chosen. */
  protected removeGapOption(gapIndex: number): void {
    const gap = (this.form().gaps ?? [])[gapIndex];
    const options = gap.options.slice(0, -1);
    const correctIndex =
      gap.correctIndex !== undefined && gap.correctIndex < options.length
        ? gap.correctIndex
        : undefined;
    this.setGap(gapIndex, { options, correctIndex });
  }

  protected setBlankText(text: string): void {
    this.formChange.emit({ text, blanks: resizeBlanks(this.form().blanks ?? [], text) });
  }

  protected setBlank(index: number, change: Partial<DraftBlankForm>): void {
    const blanks = this.form().blanks ?? [];
    this.formChange.emit({ blanks: replaced(blanks, index, { ...blanks[index], ...change }) });
  }

  protected setBlankType(index: number, type: string): void {
    const blankType = DRAFT_QUESTION_BLANK_TYPES.find(candidate => candidate === type);
    if (!blankType) {
      return;
    }
    const blanks = this.form().blanks ?? [];
    this.formChange.emit({
      blanks: replaced(blanks, index, changeBlankType(blanks[index], blankType)),
    });
  }

  protected setBlankOption(blankIndex: number, optionIndex: number, text: string): void {
    const options = [...((this.form().blanks ?? [])[blankIndex].options ?? [])];
    while (options.length < MULTIPLE_CHOICE_OPTIONS) {
      options.push('');
    }
    options[optionIndex] = text;
    this.setBlank(blankIndex, { options });
  }
}
