import {
  ChangeDetectionStrategy,
  Component,
  computed,
  inject,
  input,
  model,
  signal,
} from '@angular/core';

import { I18nPort, TPipe } from '../../../../../core/i18n';
import { IntegrityCaptureDirective } from '../integrity-capture.directive';
import {
  GenericBadge,
  GenericButton,
  GenericCallout,
  GenericCard,
  GenericCheckbox,
  GenericChoiceOption,
  GenericInput,
  GenericMultipleChoice,
  GenericPopover,
  GenericRadioGroup,
  GenericSelect,
  GenericSelectOption,
  GenericTextarea,
} from '@2026-p4-fe/ui';

import {
  StatementTextPipe,
  StatementViewComponent,
} from '../statement-view/statement-view.component';

import { optionLetter } from '../theory-question-view/option-letter';
import { DEFAULT_GRADE_SCALE, GradeScale, formatInScale } from '../../data-access/grade-scale';
import { ClozeBlankPayload, theoryItemTypeLabel } from '../../data-access/theory-bank.models';
import {
  CalculatedStudentPayload,
  formatCalculatedOption,
  formatCalculatedValue,
  MatchingPayload,
  MissingWordPayload,
  MissingWordSegment,
  ClozePayloadView,
  ClozeSegment,
  MultipleChoicePayload,
  OpenAnswerPayload,
  OrderingPayload,
  splitClozeSegments,
  splitMissingWordText,
} from '../theory-question-view/theory-question-view.models';
import {
  clozeBlankResponse,
  currentOrder,
  isAnswerable,
  matchedRight,
  move,
  responseField,
  selectedIndexes,
  withClozeBlank,
  withGap,
  withPair,
} from './theory-question-answer.models';

/** Width in px of the popover that lists the long options of a cloze gap: wide enough for a code line. */
const CLOZE_OPTIONS_POPOVER_WIDTH = 640;

/**
 * One theory question the student answers (HU61, HU70 #3473). The answer is a two-way
 * `response` model already in the shape the backend corrector reads, so the
 * page only stores and sends it. Like the preview, it never receives the key.
 */
@Component({
  selector: 'app-theory-question-answer',
  imports: [
    GenericBadge,
    GenericButton,
    GenericCallout,
    GenericCard,
    GenericCheckbox,
    GenericInput,
    GenericMultipleChoice,
    GenericPopover,
    GenericRadioGroup,
    GenericSelect,
    GenericTextarea,
    StatementTextPipe,
    StatementViewComponent,
    TPipe,
    IntegrityCaptureDirective,
  ],
  template: `
    <generic-card
      padding="md"
      [fill]="fillHeight()"
      appIntegrityCapture
      [integrityItemVersionId]="itemVersionId()"
      [integritySnapshot]="response()"
      [integrityEnabled]="!disabled()"
    >
      <header class="question-header">
        <app-statement-view
          class="question-statement"
          data-integrity-statement
          [prefix]="index() + '. '"
          [statement]="statement()"
        />
        <div class="question-meta">
          <generic-badge tone="primary" appearance="outline" size="sm">
            {{ typeLabel() }}
          </generic-badge>
          <generic-badge tone="gold" appearance="outline" size="sm">
            {{ 'theoryQuestion.points' | t: { points: pointsLabel() } }}
          </generic-badge>
        </div>
      </header>

      @if (!answerable()) {
        <generic-callout tone="warning" [title]="'theoryQuestion.unsupportedTitle' | t">
          <p>{{ 'theoryQuestion.unsupportedBody' | t }}</p>
        </generic-callout>
      } @else {
        @if (isCalculated() && calculatedValues().length > 0) {
          <div class="calculated-values">
            @for (value of calculatedValues(); track value.name) {
              <generic-badge tone="primary" appearance="outline" size="sm">
                {{ value.name }} = {{ value.text }}
              </generic-badge>
            }
          </div>
        }
        @switch (type()) {
          @case ('MULTIPLE_CHOICE') {
            <!-- El enunciado ya esta en el encabezado de la tarjeta. -->
            @if (isMultipleAnswers()) {
              <div class="multiple-choice-checkboxes">
                @for (opt of choiceOptions(); track opt.id) {
                  <div class="checkbox-option-row">
                    <generic-checkbox
                      [label]="markedLabel(+opt.id, opt.label)"
                      [disabled]="disabled()"
                      [checked]="isOptionChecked(+opt.id)"
                      (checkedChange)="toggleOption(+opt.id, $event)"
                    />
                  </div>
                }
              </div>
            } @else {
              <!-- The statement names the radio group; the card header already shows it. -->
              <generic-multiple-choice
                [correctLabel]="'kit.choice.correct' | t"
                [incorrectLabel]="'kit.choice.incorrect' | t"
                class="named-choice"
                [question]="statement() | statementText"
                [options]="choiceOptions()"
                [disabled]="disabled()"
                [value]="selectedChoice()"
                [showResult]="correctChoice() !== null"
                [correctOptionId]="correctChoice()"
                (valueChange)="chooseOption($event)"
              />
              @if (canClearChoice() && !toggleSelected()) {
                <generic-button
                  class="clear-answer"
                  variant="ghost"
                  size="sm"
                  (click)="clearChoice()"
                >
                  {{ 'theoryQuestion.clearAnswer' | t }}
                </generic-button>
              }
            }
          }
          @case ('TRUE_FALSE') {
            @if (correctChoice() !== null) {
              <!-- With the key revealed, the kit's choice marks the right one and the picked one. -->
              <generic-multiple-choice
                [correctLabel]="'kit.choice.correct' | t"
                [incorrectLabel]="'kit.choice.incorrect' | t"
                class="named-choice"
                [question]="statement() | statementText"
                [options]="trueFalseChoices()"
                [disabled]="true"
                [value]="trueFalseValue() ?? null"
                [showResult]="true"
                [correctOptionId]="correctChoice()"
              />
            } @else {
              <!-- One answer of two: generic-multiple-choice draws them as radio circles, not checkboxes. -->
              <generic-multiple-choice
                [correctLabel]="'kit.choice.correct' | t"
                [incorrectLabel]="'kit.choice.incorrect' | t"
                class="named-choice"
                [question]="statement() | statementText"
                [options]="trueFalseChoices()"
                [disabled]="disabled()"
                [value]="trueFalseValue() ?? null"
                (valueChange)="chooseTrueFalse($event ?? undefined)"
              />
              @if (canClearChoice() && !toggleSelected()) {
                <generic-button
                  class="clear-answer"
                  variant="ghost"
                  size="sm"
                  (click)="clearChoice()"
                >
                  {{ 'theoryQuestion.clearAnswer' | t }}
                </generic-button>
              }
            }
          }
          @case ('SHORT_ANSWER') {
            <generic-input
              [ariaLabel]="'theoryQuestion.answerShort' | t"
              [placeholder]="'theoryQuestion.answerShort' | t"
              [disabled]="disabled()"
              [value]="textValue('answer')"
              (valueChange)="setShortAnswer($event)"
            />
          }
          @case ('OPEN_ANSWER') {
            @if (openInstructions()) {
              <p class="open-answer-instructions">{{ openInstructions() }}</p>
            }
            <generic-textarea
              [label]="'theoryQuestion.answerShort' | t"
              [placeholder]="'theoryQuestion.answerOpen' | t"
              [rows]="6"
              [disabled]="disabled()"
              [value]="textValue('answer')"
              (valueChange)="setOpenAnswer($event)"
            />
          }
          @case ('NUMERIC') {
            <generic-input
              [ariaLabel]="'theoryQuestion.answerNumeric' | t"
              type="text"
              inputmode="decimal"
              [placeholder]="'theoryQuestion.answerNumeric' | t"
              [disabled]="disabled()"
              [value]="textValue('value')"
              [error]="numberError()"
              (valueChange)="setNumber($event)"
            />
          }
          @case ('CALCULATED') {
            <generic-input
              [ariaLabel]="'theoryQuestion.answerNumeric' | t"
              type="text"
              inputmode="decimal"
              [placeholder]="'theoryQuestion.answerNumeric' | t"
              [disabled]="disabled()"
              [value]="textValue('value')"
              [error]="numberError()"
              (valueChange)="setNumber($event)"
            />
          }
          @case ('CALCULATED_SIMPLE') {
            <generic-input
              [ariaLabel]="'theoryQuestion.answerNumeric' | t"
              type="text"
              inputmode="decimal"
              [placeholder]="'theoryQuestion.answerNumeric' | t"
              [disabled]="disabled()"
              [value]="textValue('value')"
              [error]="numberError()"
              (valueChange)="setNumber($event)"
            />
          }
          @case ('CALCULATED_MULTIPLE_CHOICE') {
            <!-- Las opciones llegan ya sorteadas, como numeros: se muestran con dos decimales. -->
            <generic-multiple-choice
              [correctLabel]="'kit.choice.correct' | t"
              [incorrectLabel]="'kit.choice.incorrect' | t"
              class="named-choice"
              [question]="statement() | statementText"
              [options]="calculatedChoices()"
              [disabled]="disabled()"
              [value]="selectedChoice()"
              [showResult]="correctChoice() !== null"
              [correctOptionId]="correctChoice()"
              (valueChange)="chooseOption($event)"
            />
          }
          @case ('ORDERING') {
            <ol class="ordering-list">
              @for (item of order(); track item; let position = $index) {
                <li class="ordering-row">
                  <span>{{ orderingCode(item) }} · {{ item }}</span>
                  @if (!disabled()) {
                    <span class="ordering-actions">
                      <generic-button
                        variant="ghost"
                        size="sm"
                        [disabled]="position === 0"
                        (click)="reorder(position, position - 1)"
                      >
                        {{ 'theoryQuestion.moveUp' | t }}
                      </generic-button>
                      <generic-button
                        variant="ghost"
                        size="sm"
                        [disabled]="position === order().length - 1"
                        (click)="reorder(position, position + 1)"
                      >
                        {{ 'theoryQuestion.moveDown' | t }}
                      </generic-button>
                    </span>
                  }
                </li>
              }
            </ol>
            @if (!disabled() && response() === undefined) {
              <p class="ordering-pending">
                {{ 'theoryQuestion.orderPending' | t }}
                <generic-button variant="secondary" size="sm" (click)="confirmOrder()">
                  {{ 'theoryQuestion.confirmOrder' | t }}
                </generic-button>
              </p>
            }
          }
          @case ('MISSING_WORD') {
            <p class="missing-word-text">
              @for (segment of missingWordSegments(); track $index; let gapIndex = $index) {
                {{ segment.textBefore }}
                @if (segment.gap; as gap) {
                  <generic-select
                    [placeholder]="'theoryQuestion.choose' | t"
                    [ariaLabel]="'theoryQuestion.gap' | t: { n: gapIndex + 1 }"
                    [variant]="optionVariant(indexedOptions(gap.options))"
                    [options]="indexedOptions(gap.options)"
                    [disabled]="disabled()"
                    [value]="gapValue(gapIndex)"
                    (valueChange)="chooseGap(gapIndex, $event)"
                  />
                }
              }
            </p>
          }
          @case ('CLOZE') {
            <p class="cloze-text">
              @for (segment of clozeSegments(); track $index) {
                <span>{{ segment.textBefore }}</span>
                @if (segment.blankIndex !== undefined) {
                  @switch (segment.blank?.type) {
                    @case ('MULTIPLE_CHOICE') {
                      @if (
                        optionVariant(indexedOptions(blankOptions(segment.blank))) === 'listbox'
                      ) {
                        <generic-popover
                          #picker
                          class="cloze-blank cloze-choice"
                          [triggerLabel]="
                            ('theoryQuestion.gap' | t: { n: segment.blankIndex + 1 }) +
                            ': ' +
                            clozeChoiceText(segment.blankIndex, segment.blank)
                          "
                          [width]="clozeOptionsPopoverWidth"
                        >
                          <span
                            popoverTrigger
                            [title]="clozeChoiceText(segment.blankIndex, segment.blank)"
                          >
                            {{ clozeChoiceLabel(segment.blankIndex) }}
                          </span>
                          <div class="cloze-options">
                            <generic-radio-group
                              [name]="'cloze-' + itemVersionId() + '-' + segment.blankIndex"
                              [label]="'theoryQuestion.gap' | t: { n: segment.blankIndex + 1 }"
                              [options]="indexedOptions(blankOptions(segment.blank))"
                              [disabled]="disabled()"
                              [value]="clozeField(segment.blankIndex, 'selectedIndex')"
                              (valueChange)="
                                chooseClozeOption(segment.blankIndex, $event ?? ''); picker.close()
                              "
                            />
                          </div>
                        </generic-popover>
                      } @else {
                        <generic-select
                          class="cloze-blank"
                          [inline]="true"
                          [chars]="14"
                          [placeholder]="'theoryQuestion.choose' | t"
                          [ariaLabel]="'theoryQuestion.gap' | t: { n: segment.blankIndex + 1 }"
                          [options]="indexedOptions(blankOptions(segment.blank))"
                          [disabled]="disabled()"
                          [value]="clozeField(segment.blankIndex, 'selectedIndex')"
                          (valueChange)="chooseClozeOption(segment.blankIndex, $event)"
                        />
                      }
                    }
                    @case ('TRUE_FALSE') {
                      <generic-select
                        class="cloze-blank"
                        [placeholder]="'theoryQuestion.choose' | t"
                        [ariaLabel]="'theoryQuestion.gap' | t: { n: segment.blankIndex + 1 }"
                        [options]="clozeTrueFalseOptions()"
                        [disabled]="disabled()"
                        [value]="clozeField(segment.blankIndex, 'value')"
                        (valueChange)="chooseClozeBoolean(segment.blankIndex, $event)"
                      />
                    }
                    @case ('SHORT_ANSWER') {
                      <generic-input
                        class="cloze-blank"
                        [placeholder]="'theoryQuestion.answerShort' | t"
                        [ariaLabel]="'theoryQuestion.gap' | t: { n: segment.blankIndex + 1 }"
                        [disabled]="disabled()"
                        [value]="clozeField(segment.blankIndex, 'answer')"
                        (valueChange)="setClozeText(segment.blankIndex, $event)"
                      />
                    }
                    @case ('NUMERIC') {
                      <generic-input
                        class="cloze-blank cloze-number"
                        type="text"
                        inputmode="decimal"
                        [placeholder]="'theoryQuestion.number' | t"
                        [ariaLabel]="'theoryQuestion.gap' | t: { n: segment.blankIndex + 1 }"
                        [disabled]="disabled()"
                        [value]="clozeField(segment.blankIndex, 'value')"
                        (valueChange)="setClozeNumber(segment.blankIndex, $event)"
                      />
                    }
                    @default {
                      <span class="cloze-unavailable">
                        {{ 'theoryQuestion.gapUnavailable' | t }}
                      </span>
                    }
                  }
                }
              }
            </p>
          }
          @default {
            <!-- MATCHING y RANDOM_MATCHING: un desplegable de la derecha por cada elemento de la izquierda. -->
            <div class="matching-rows">
              @for (left of matchingLeft(); track left) {
                <div class="matching-row">
                  <span>{{ optionLetter(matchingLeft().indexOf(left)) }} · {{ left }}</span>
                  <generic-select
                    [placeholder]="'theoryQuestion.choosePair' | t"
                    [ariaLabel]="'theoryQuestion.pairFor' | t: { item: left }"
                    [variant]="optionVariant(rightOptions())"
                    [options]="rightOptions()"
                    [disabled]="disabled()"
                    [value]="rightFor(left)"
                    (valueChange)="pair(left, $event)"
                  />
                </div>
              }
            </div>
          }
        }
      }
    </generic-card>
  `,
  host: {
    '(pointerdown)': 'rememberPressed($event)',
    '(click)': 'clearRepeated($event)',
    '(keydown)': 'clearSelectedWithKeyboard($event)',
    '[class.fill-height]': 'fillHeight()',
  },
  styleUrls: ['./theory-question-answer.component.css'],
  changeDetection: ChangeDetectionStrategy.OnPush,
})
export class TheoryQuestionAnswerComponent {
  readonly itemVersionId = input(0);
  private readonly i18n = inject(I18nPort);

  /** Position of the question in the attempt, from 1. */
  readonly index = input.required<number>();

  /** The question statement. */
  readonly statement = input.required<string>();

  /** The question type, as the backend sends it. */
  readonly type = input.required<string>();

  /** The question data, without correction key. */
  readonly payload = input.required<unknown>();

  /** How much the question is worth, on 100. */
  readonly points = input.required<number>();

  /** The scale of the content, to show the points in it (HU71). */
  readonly gradeScale = input<GradeScale>(DEFAULT_GRADE_SCALE);

  /** True once the attempt was submitted: the answer can no longer change. */
  readonly disabled = input(false);

  /** Stretches the card to the height of its container (the classic stepper). Off: it hugs its content. */
  readonly fillHeight = input(false);

  /** Let the selected radio be cleared in place, without a separate clear action. */
  readonly toggleSelected = input(false);

  /** The answer, in the shape the backend corrector reads; undefined until answered. */
  readonly response = model<unknown>();

  /**
   * The key of the question (its criterion) once the attempt is graded, to mark the right
   * options; undefined while there is none and for the types that have no option to mark.
   */
  readonly reveal = input<unknown>(undefined);

  protected readonly clozeOptionsPopoverWidth = CLOZE_OPTIONS_POPOVER_WIDTH;

  /** The right option id of a single choice, a true/false or a calculated choice; null without a key. */
  protected readonly correctChoice = computed<string | null>(() => {
    const key = this.reveal();
    if (key === undefined || key === null) {
      return null;
    }
    switch (this.type()) {
      case 'MULTIPLE_CHOICE': {
        const index = responseField(key, 'correctIndex');
        return !this.isMultipleAnswers() && typeof index === 'number' ? String(index) : null;
      }
      case 'TRUE_FALSE': {
        const value = responseField(key, 'correctValue');
        return typeof value === 'boolean' ? String(value) : null;
      }
      case 'CALCULATED_MULTIPLE_CHOICE': {
        const expected = responseField(key, 'expectedValue');
        const options = (responseField(key, 'options') ?? []) as unknown[];
        const index = options.findIndex(
          option => typeof expected === 'number' && Math.abs(Number(option) - expected) < 0.005,
        );
        return index === -1 ? null : String(index);
      }
      default:
        return null;
    }
  });

  /** The right indexes of a multiple-answers question; empty without a key. */
  private readonly correctIndexes = computed<number[]>(() => {
    const many = responseField(this.reveal(), 'correctIndexes');
    return Array.isArray(many)
      ? many.filter((index): index is number => typeof index === 'number')
      : [];
  });

  /**
   * The label of a checkbox with its mark once the key is known: a tick on a right option, a
   * cross on a wrong one the student picked.
   * @param index the option index
   * @param label the option text
   */
  protected markedLabel(index: number, label: string): string {
    if (this.correctIndexes().length === 0) {
      return label;
    }
    if (this.correctIndexes().includes(index)) {
      return `✓ ${label}`;
    }
    return this.isOptionChecked(index) ? `✗ ${label}` : label;
  }

  /** The true/false options as the kit's choice reads them. */
  protected readonly trueFalseChoices = computed<GenericChoiceOption[]>(() =>
    this.booleanChoices().map(option => ({ id: String(option.value), label: option.label })),
  );

  /** Whether this front has an input for {@link type}. */
  protected readonly answerable = computed(() => isAnswerable(this.type()));

  /** User-facing label of {@link type}. */
  protected readonly typeLabel = computed(() => {
    this.i18n.lang();
    return this.i18n.has(`theoryBank.type.${this.type()}`)
      ? theoryItemTypeLabel(this.i18n, this.type())
      : this.i18n.t('theoryQuestion.unsupportedType');
  });

  /** The points in the scale of the content, e.g. "2,50" for 25 on a scale of 10. */
  protected readonly pointsLabel = computed(() =>
    formatInScale(this.points(), this.gradeScale(), this.i18n.locale()),
  );

  /** `MULTIPLE_CHOICE` options, identified by their index. */
  protected readonly choiceOptions = computed<GenericChoiceOption[]>(() =>
    ((this.payload() as MultipleChoicePayload).options ?? []).map((label, index) => ({
      id: String(index),
      label,
    })),
  );

  /** Whether the question is one of the calculated types (HU38). */
  protected readonly isCalculated = computed(() => this.type().startsWith('CALCULATED'));

  /** The values drawn for this attempt, shown above the question as `name = value`. */
  protected readonly calculatedValues = computed(() =>
    Object.entries((this.payload() as CalculatedStudentPayload | null)?.values ?? {}).map(
      ([name, value]) => ({ name, text: formatCalculatedValue(value) }),
    ),
  );

  /** Options of a `CALCULATED_MULTIPLE_CHOICE` question, identified by their position. */
  protected readonly calculatedChoices = computed<GenericChoiceOption[]>(() =>
    ((this.payload() as CalculatedStudentPayload | null)?.options ?? []).map((value, index) => ({
      id: String(index),
      label: formatCalculatedOption(value),
    })),
  );

  /** Whether the multiple choice question accepts multiple answers (HU70 #3473). */
  protected readonly isMultipleAnswers = computed(() => {
    const payload = this.payload() as MultipleChoicePayload;
    return Boolean(payload?.multipleAnswers);
  });

  /** The chosen `MULTIPLE_CHOICE` option id, or null. */
  protected readonly selectedChoice = computed<string | null>(() => {
    const selected = responseField(this.response(), 'selectedIndex');
    if (typeof selected === 'number') {
      return String(selected);
    }
    const indexes = responseField(this.response(), 'selectedIndexes');
    if (Array.isArray(indexes) && indexes.length > 0 && typeof indexes[0] === 'number') {
      return String(indexes[0]);
    }
    return null;
  });

  /**
   * Tells whether an option index is currently checked in multiple-answers mode.
   * @param index the option index
   */
  protected isOptionChecked(index: number): boolean {
    return selectedIndexes(this.response()).includes(index);
  }

  protected toggleOption(index: number, checked: unknown): void {
    if (this.disabled()) {
      return;
    }
    const isChecked =
      typeof checked === 'boolean'
        ? checked
        : checked instanceof CustomEvent
          ? Boolean(checked.detail)
          : Boolean(checked);
    const current = selectedIndexes(this.response());
    const next = isChecked
      ? [...current.filter(i => i !== index), index].sort((a, b) => a - b)
      : current.filter(i => i !== index);
    this.setResponse(next.length === 0 ? undefined : { selectedIndexes: next });
  }

  /** The chosen `TRUE_FALSE` value as the choice needs it. */
  protected readonly trueFalseValue = computed<string | undefined>(() => {
    const value = responseField(this.response(), 'value');
    return typeof value === 'boolean' ? String(value) : undefined;
  });

  /** The current `ORDERING` order. */
  protected readonly order = computed<string[]>(() =>
    currentOrder(this.response(), (this.payload() as OrderingPayload).items ?? []),
  );

  /** Left column of a matching question. */
  protected readonly matchingLeft = computed<string[]>(
    () => (this.payload() as MatchingPayload).left ?? [],
  );

  /** Right column of a matching question, as select options. */
  protected readonly rightOptions = computed<GenericSelectOption[]>(() =>
    ((this.payload() as MatchingPayload).right ?? []).map((right, index) => ({
      value: right,
      label: `${optionLetter(index)} · ${right}`,
    })),
  );

  /** The `MISSING_WORD` text, split around its gaps. */
  protected readonly missingWordSegments = computed<MissingWordSegment[]>(() => {
    const payload = this.payload() as MissingWordPayload;
    return splitMissingWordText(payload.text ?? '', payload.gaps ?? []);
  });

  /**
   * A text field of the response, as an input needs it.
   * @param key the field
   * @returns its value as text, or ''
   */
  protected textValue(key: string): string {
    const value = responseField(this.response(), key);
    return typeof value === 'string' || typeof value === 'number' ? String(value) : '';
  }

  /** The `CLOZE` text split around its blanks, each chunk with the blank after it (HU40). */
  protected readonly clozeSegments = computed<ClozeSegment[]>(() => {
    const payload = this.payload() as ClozePayloadView | null;
    return splitClozeSegments(payload?.text ?? '', payload?.blanks ?? []);
  });

  /** The options of a `TRUE_FALSE` blank of a `CLOZE` question. */
  protected readonly clozeTrueFalseOptions = computed((): GenericSelectOption[] =>
    this.booleanChoices(),
  );

  /** True and false, worded in the active language. */
  private readonly booleanChoices = computed(() => {
    this.i18n.lang();
    return [
      { value: 'true', label: this.i18n.t('theoryQuestion.true') },
      { value: 'false', label: this.i18n.t('theoryQuestion.false') },
    ];
  });

  /** The instructions of an `OPEN_ANSWER` question (HU13); its rubric never gets here. */
  protected readonly openInstructions = computed(
    () => (this.payload() as Partial<OpenAnswerPayload> | null)?.instructions ?? '',
  );

  /**
   * A field of one blank's answer, as the input of its subtype needs it.
   * @param index the blank, from 0
   * @param key   the field of the subtype's response
   * @returns its value as text, or '' when not answered
   */
  protected clozeField(index: number, key: string): string {
    const value = responseField(clozeBlankResponse(this.response(), index), key);
    return typeof value === 'string' || typeof value === 'number' || typeof value === 'boolean'
      ? String(value)
      : '';
  }

  /**
   * Stores the answer of one blank of a `CLOZE` question, keeping the others.
   * @param index         the blank, from 0
   * @param blankResponse its response, or undefined to clear it
   */
  protected setClozeBlank(index: number, blankResponse: unknown): void {
    if (!this.disabled()) {
      this.setResponse(withClozeBlank(this.response(), index, blankResponse));
    }
  }

  /**
   * Chooses the option of a `MULTIPLE_CHOICE` blank, answered as {selectedIndex}.
   * @param index the blank, from 0
   * @param value the option index as text, or '' to clear it
   */
  protected chooseClozeOption(index: number, value: string): void {
    this.setClozeBlank(index, value === '' ? undefined : { selectedIndex: Number(value) });
  }

  /**
   * Chooses true or false for a `TRUE_FALSE` blank, answered as {value}.
   * @param index the blank, from 0
   * @param value 'true', 'false', or '' to clear it
   */
  protected chooseClozeBoolean(index: number, value: string): void {
    this.setClozeBlank(index, value === '' ? undefined : { value: value === 'true' });
  }

  /**
   * Sets the text of a `SHORT_ANSWER` blank, answered as {answer}; a blank text is not answered.
   * @param index the blank, from 0
   * @param text  what the student typed
   */
  protected setClozeText(index: number, text: string): void {
    this.setClozeBlank(index, text.trim() === '' ? undefined : { answer: text });
  }

  /**
   * Sets the number of a `NUMERIC` blank, answered as {value}; an empty or invalid field clears it.
   * @param index the blank, from 0
   * @param raw   the typed text
   */
  protected setClozeNumber(index: number, raw: string): void {
    const parsed = Number(raw.replace(',', '.'));
    this.setClozeBlank(
      index,
      raw.trim() === '' || !Number.isFinite(parsed) ? undefined : { value: parsed },
    );
  }

  /**
   * Sets a `SHORT_ANSWER` text.
   * @param text what the student typed
   */
  protected setShortAnswer(text: string): void {
    this.setResponse({ answer: text });
  }

  /**
   * Sets an `OPEN_ANSWER` text. Only blanks count as not answered: the text is
   * kept as typed, because a professor reads it.
   * @param text what the student typed
   */
  protected setOpenAnswer(text: string): void {
    this.setResponse(text.trim() === '' ? undefined : { answer: text });
  }

  /**
   * Stores the answer the student gave. A disabled question takes none, whatever the event (the
   * keyboard, the pointer or a value set from outside), so the review never changes what was answered.
   * @param value the answer in the shape the backend corrector reads, or undefined to clear it
   */
  private setResponse(value: unknown): void {
    if (!this.disabled()) {
      this.response.set(value);
    }
  }

  /** The radio that was already picked when the student pressed on it, to tell a repeat press. */
  private pressedPicked: HTMLInputElement | null = null;

  /**
   * Remembers whether the press landed on the option already picked: by the time the click
   * arrives the radio is checked either way.
   * @param event the press
   */
  protected rememberPressed(event: Event): void {
    const radio = this.radioOf(event);
    this.pressedPicked = radio?.checked ? radio : null;
  }

  /**
   * Pressing the picked option of a single choice or a true/false again clears the answer, so
   * the student is not stuck with the first click when they prefer not to answer.
   * @param event the click
   */
  protected clearRepeated(event: Event): void {
    const radio = this.radioOf(event);
    if (!radio || radio !== this.pressedPicked || this.disabled()) {
      return;
    }
    this.pressedPicked = null;
    // Stops the label from clicking the radio again, which would pick it back.
    event.preventDefault();
    this.setResponse(undefined);
  }

  /** Clears the selected radio with Space, without affecting arrow-key navigation. */
  protected clearSelectedWithKeyboard(event: KeyboardEvent): void {
    if (!this.toggleSelected() || event.key !== ' ' || event.repeat) return;
    const radio = this.radioOf(event);
    if (!radio?.checked) return;
    event.preventDefault();
    this.setResponse(undefined);
  }

  /** Whether a single choice or a true/false has an answer the student can still take back. */
  protected readonly canClearChoice = computed(
    () =>
      !this.disabled() &&
      (this.type() === 'TRUE_FALSE' ||
        (this.type() === 'MULTIPLE_CHOICE' && !this.isMultipleAnswers())) &&
      (this.selectedChoice() !== null || this.trueFalseValue() !== undefined),
  );

  /** Takes the answer back with the keyboard too: the repeated click only exists for the pointer. */
  protected clearChoice(): void {
    this.setResponse(undefined);
  }

  private radioOf(event: Event): HTMLInputElement | null {
    if (this.disabled() || !(event.target instanceof Element)) {
      return null;
    }
    const single = this.type() === 'TRUE_FALSE' || !this.isMultipleAnswers();
    if (!single || (this.type() !== 'TRUE_FALSE' && this.type() !== 'MULTIPLE_CHOICE')) {
      return null;
    }
    const holder = event.target.closest('label');
    const radio =
      event.target instanceof HTMLInputElement ? event.target : holder?.querySelector('input');
    return radio instanceof HTMLInputElement && radio.type === 'radio' ? radio : null;
  }

  /**
   * Chooses a `MULTIPLE_CHOICE` option.
   * @param id the option id, its index as text
   */
  protected chooseOption(id: string | null): void {
    this.setResponse(id === null ? undefined : { selectedIndex: Number(id) });
  }

  /**
   * Chooses true or false.
   * @param value 'true' or 'false'
   */
  protected chooseTrueFalse(value: string | undefined): void {
    if (!this.disabled() && value !== undefined) {
      this.setResponse({ value: value === 'true' });
    }
  }

  /**
   * Sets a `NUMERIC` answer; an empty or invalid field clears it.
   * @param raw the typed text
   */
  protected setNumber(raw: string): void {
    if (this.disabled()) {
      return;
    }
    const parsed = Number(raw.replace(',', '.'));
    const invalid = raw.trim() !== '' && !Number.isFinite(parsed);
    this.numberInvalid.set(invalid);
    this.setResponse(raw.trim() === '' || invalid ? undefined : { value: parsed });
  }

  /** True while the numeric field holds text that is not a number, so the answer stays empty. */
  protected readonly numberInvalid = signal(false);

  /** The message under the numeric field when its text is not a number; '' when there is none. */
  protected readonly numberError = computed(() =>
    this.numberInvalid() ? this.i18n.t('theoryQuestion.numberInvalid') : '',
  );

  /** Confirms the order shown as the answer, for a student who leaves it as it is. */
  protected confirmOrder(): void {
    this.setResponse({ order: this.order() });
  }

  /**
   * Moves one `ORDERING` element.
   * @param fromIndex its position
   * @param toIndex   where it goes
   */
  protected reorder(fromIndex: number, toIndex: number): void {
    this.setResponse({ order: move(this.order(), fromIndex, toIndex) });
  }

  /**
   * The right element chosen for a left one.
   * @param left the left element
   * @returns the chosen right element, or ''
   */
  protected rightFor(left: string): string {
    return matchedRight(this.response(), left);
  }

  /**
   * Pairs a left element with a right one.
   * @param left  the left element
   * @param right the chosen right element
   */
  protected pair(left: string, right: string): void {
    this.setResponse(withPair(this.response(), left, right));
  }

  /**
   * The options of a `MULTIPLE_CHOICE` blank of a `CLOZE` question. The backend may send a
   * blank without payload, so it is read defensively.
   * @param blank the blank of the segment, if it has one
   * @returns its options, or none
   */
  protected blankOptions(blank: ClozeSegment['blank']): readonly string[] {
    const payload: ClozeBlankPayload | undefined = blank?.payload;
    return payload?.options ?? [];
  }

  /**
   * Options of a `MISSING_WORD` gap, identified by their index.
   * @param options the gap options
   * @returns select options
   */
  protected readonly optionLetter = optionLetter;

  protected orderingCode(item: string): string {
    return optionLetter(((this.payload() as OrderingPayload).items ?? []).indexOf(item));
  }

  protected clozeChoiceLabel(index: number): string {
    const value = this.clozeField(index, 'selectedIndex');
    return value === '' ? this.i18n.t('theoryQuestion.choose') : optionLetter(Number(value));
  }

  /**
   * Full text of the chosen option of a `MULTIPLE_CHOICE` blank (letter and label), so a read-only
   * review keeps the chosen text accessible on hover, for screen readers and inside the panel.
   * @param index the blank, from 0
   * @param blank the blank definition
   * @returns the chosen option text, or the prompt when not answered
   */
  protected clozeChoiceText(index: number, blank: ClozeSegment['blank']): string {
    const value = this.clozeField(index, 'selectedIndex');
    if (value === '') {
      return this.i18n.t('theoryQuestion.choose');
    }
    const chosen = Number(value);
    const option = this.blankOptions(blank)[chosen];
    return option === undefined ? optionLetter(chosen) : `${optionLetter(chosen)} · ${option}`;
  }

  protected optionVariant(options: readonly GenericSelectOption[]): 'native' | 'listbox' {
    return options.some(option => option.label.length > 80 || option.label.includes('\n'))
      ? 'listbox'
      : 'native';
  }

  protected indexedOptions(options: readonly string[]): GenericSelectOption[] {
    return options.map((label, index) => ({
      value: String(index),
      label: `${optionLetter(index)} · ${label}`,
    }));
  }

  /**
   * The chosen option of a gap, as the select needs it.
   * @param gapIndex the gap
   * @returns the option index as text, or ''
   */
  protected gapValue(gapIndex: number): string {
    const saved = responseField(this.response(), 'selectedIndexes');
    const chosen: unknown = Array.isArray(saved) ? (saved as unknown[])[gapIndex] : undefined;
    return typeof chosen === 'number' && chosen >= 0 ? String(chosen) : '';
  }

  /**
   * Chooses the option of a gap.
   * @param gapIndex the gap
   * @param value    the option index as text
   */
  protected chooseGap(gapIndex: number, value: string): void {
    const gapCount = (this.payload() as MissingWordPayload).gaps?.length ?? 0;
    this.setResponse(
      withGap(this.response(), gapCount, gapIndex, value === '' ? -1 : Number(value)),
    );
  }
}
