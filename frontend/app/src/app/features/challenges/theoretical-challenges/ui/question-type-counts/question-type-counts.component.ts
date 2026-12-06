import {
  ChangeDetectionStrategy,
  Component,
  ElementRef,
  Injector,
  afterNextRender,
  computed,
  inject,
  input,
  linkedSignal,
  model,
  output,
} from '@angular/core';

import {
  GenericButton,
  GenericDropdown,
  GenericMenuItem,
  GenericSegmented,
  GenericSegmentedOption,
} from '@2026-p4-fe/ui';

import { I18nPort, TPipe } from '../../../../../core/i18n';

import { CountFieldComponent } from '../count-field/count-field.component';

import {
  DIFFICULTY_PERCENT_FIELD,
  GENERATED_QUESTION_DIFFICULTIES,
  GENERATED_QUESTION_DIFFICULTY_LABELS,
  GENERATED_QUESTION_TYPES,
  GENERATED_QUESTION_TYPE_LABELS,
  GeneratedQuestionType,
  TYPE_PERCENT_FIELD,
} from '../../data-access/question-generator.models';
import {
  EMPTY_TYPE_PERCENT,
  MAX_QUESTIONS,
  TypeCount,
  TypeDifficultyMode,
  TypePlans,
  difficultyOfPlan,
  drawnPlan,
  drawRandomSeed,
  spreadEvenly,
  toTypePercent,
  totalQuestionsOf,
} from '../../data-access/question-generator.rules';

/** A short line under each type, so the professor knows what each one asks. */
const TYPE_HINTS: Record<GeneratedQuestionType, string> = {
  MULTIPLE_CHOICE: 'theoretical.generator.typeHints.MULTIPLE_CHOICE',
  TRUE_FALSE: 'theoretical.generator.typeHints.TRUE_FALSE',
  SHORT_ANSWER: 'theoretical.generator.typeHints.SHORT_ANSWER',
  OPEN_ANSWER: 'theoretical.generator.typeHints.OPEN_ANSWER',
  MATCHING: 'theoretical.generator.typeHints.MATCHING',
  ORDERING: 'theoretical.generator.typeHints.ORDERING',
  MISSING_WORD: 'theoretical.generator.typeHints.MISSING_WORD',
  NUMERIC: 'theoretical.generator.typeHints.NUMERIC',
  CLOZE: 'theoretical.generator.typeHints.CLOZE',
};

/**
 * How many questions of each type a request asks for (HU120): only the types in use are
 * listed, each with its count, its share of the request and ✕; the rest wait in "Agregar
 * tipo". No count goes past the limit of the request, and a meter shows the total against
 * it. Presentational: it edits the counts.
 */
@Component({
  selector: 'app-question-type-counts',
  imports: [CountFieldComponent, GenericButton, GenericDropdown, GenericSegmented, TPipe],
  template: `
    <div class="head">
      @if (hint()) {
        <p [id]="hintId()" class="hint">{{ hint() }}</p>
      }
      <div class="actions">
        @if (addable().length > 0) {
          <generic-dropdown
            [label]="'theoretical.generator.form.addType' | t"
            [items]="addable()"
            (itemSelect)="add($event)"
          />
        }
        <generic-button
          variant="secondary"
          size="sm"
          [disabled]="disabled() || shown().length < 2 || total() === 0"
          (click)="spreadEvenly()"
        >
          {{ 'theoretical.generator.form.spreadEvenly' | t }}
        </generic-button>
      </div>
    </div>

    @if (shown().length === 0) {
      <p class="hint">{{ 'theoretical.generator.form.typesEmpty' | t }}</p>
    } @else {
      <ul class="types">
        @for (type of shown(); track type) {
          <li class="type" [attr.data-type]="type">
            <app-count-field
              [label]="typeLabels[type] | t"
              [hint]="typeHints[type] | t"
              [note]="percent()[field(type)] + ' %'"
              [value]="counts()[field(type)]"
              [max]="roomFor(type)"
              [removeLabel]="
                'theoretical.generator.form.removeType' | t: { type: typeLabels[type] | t }
              "
              [disabled]="disabled()"
              (valueChange)="write(type, $event)"
              (removed)="remove(type)"
            >
              <div countDetail class="detail">
                <span class="breakdown">{{ breakdown(type) }}</span>
                @if (modeOf(type) === 'CUSTOM') {
                  <generic-button
                    variant="ghost"
                    size="sm"
                    [disabled]="disabled()"
                    (click)="customized.emit(type)"
                  >
                    {{ 'theoretical.generator.mode.edit' | t }}
                  </generic-button>
                }
              </div>
              <generic-segmented
                countControl
                size="sm"
                [label]="'theoretical.generator.mode.label' | t: { type: typeLabels[type] | t }"
                [options]="modes()"
                [value]="modeOf(type)"
                (valueChange)="setMode(type, $event)"
              />
            </app-count-field>
          </li>
        }
      </ul>
    }
  `,
  styleUrl: './question-type-counts.component.css',
  changeDetection: ChangeDetectionStrategy.OnPush,
})
export class QuestionTypeCountsComponent {
  /** A line that sits at the left of the actions, in the same row (e.g. the limit of a request). */
  readonly hint = input('');
  /** Id of that line, for the group it describes. */
  readonly hintId = input<string | null>(null);
  private readonly i18n = inject(I18nPort);
  private readonly host = inject<ElementRef<HTMLElement>>(ElementRef);
  private readonly injector = inject(Injector);

  /** How many questions of each type the request asks for. */
  readonly counts = model.required<TypeCount>();
  /** How each type spreads among the difficulties. */
  readonly plans = model<TypePlans>({});
  /** The professor wants to set the custom split of a type. */
  readonly customized = output<GeneratedQuestionType>();
  /** Turns every control off, while the request is being sent. */
  readonly disabled = input(false);

  protected readonly max = MAX_QUESTIONS;
  protected readonly typeLabels = GENERATED_QUESTION_TYPE_LABELS;
  protected readonly typeHints = TYPE_HINTS;

  /**
   * The types on screen: every type with questions, and those the professor added or left at
   * 0 until removing them. A value loaded from outside ("Ajustar el pedido") adds its types.
   */
  protected readonly shown = linkedSignal<TypeCount, GeneratedQuestionType[]>({
    source: this.counts,
    computation: (counts, previous) => {
      const kept = new Set(previous?.value ?? []);
      return GENERATED_QUESTION_TYPES.filter(
        type => kept.has(type) || (counts[TYPE_PERCENT_FIELD[type]] || 0) > 0,
      );
    },
  });

  /** The types left to add; off while the request is being sent, like the rest of the form. */
  protected readonly addable = computed<GenericMenuItem[]>(() => {
    this.i18n.lang();
    return GENERATED_QUESTION_TYPES.filter(type => !this.shown().includes(type)).map(type => ({
      id: type,
      label: this.i18n.t(this.typeLabels[type]),
      disabled: this.disabled(),
    }));
  });

  protected readonly total = computed(() => totalQuestionsOf({ typeCount: this.counts() }));

  /** The share of each type in percent: the same whole numbers E1 carries. */
  protected readonly percent = computed(() => toTypePercent(this.counts()));

  /** The ways a type can spread. */
  protected readonly modes = computed<GenericSegmentedOption[]>(() => {
    this.i18n.lang();
    return (['RANDOM', 'EASY', 'MEDIUM', 'HARD', 'CUSTOM'] as const).map(value => ({
      value,
      label: this.i18n.t(`theoretical.generator.mode.${value}`),
      disabled: this.disabled(),
    }));
  });

  protected modeOf(type: GeneratedQuestionType): TypeDifficultyMode {
    return this.plans()[type]?.mode ?? 'RANDOM';
  }

  /**
   * The custom split waits for the professor to finish it; the rest apply right away. Going back
   * to "Aleatorio" draws again.
   */
  protected setMode(type: GeneratedQuestionType, value: string): void {
    const mode = value as TypeDifficultyMode;
    if (mode === 'CUSTOM') {
      this.customized.emit(type);
      return;
    }
    const count = this.counts()[this.field(type)];
    this.plans.update(plans => ({
      ...plans,
      [type]: {
        custom: { easy: 0, medium: 0, hard: 0 },
        choices: [],
        ...plans[type],
        mode,
        ...(mode === 'RANDOM'
          ? { seed: drawRandomSeed(plans[type], Number.isNaN(count) ? 0 : count) }
          : {}),
      },
    }));
  }

  /** What a type asks for, as "Fácil 2 · Media 2", without the levels it does not use. */
  protected breakdown(type: GeneratedQuestionType): string {
    const count = this.counts()[this.field(type)];
    const split = difficultyOfPlan(this.plans()[type], Number.isNaN(count) ? 0 : count);
    return GENERATED_QUESTION_DIFFICULTIES.filter(
      difficulty => split[DIFFICULTY_PERCENT_FIELD[difficulty]] > 0,
    )
      .map(
        difficulty =>
          `${this.i18n.t(GENERATED_QUESTION_DIFFICULTY_LABELS[difficulty])} ${split[DIFFICULTY_PERCENT_FIELD[difficulty]]}`,
      )
      .join(' · ');
  }

  protected field(type: GeneratedQuestionType): keyof TypeCount {
    return TYPE_PERCENT_FIELD[type];
  }

  /** Splits the same total in equal parts among the types on screen. */
  protected spreadEvenly(): void {
    this.counts.set({
      ...EMPTY_TYPE_PERCENT,
      ...spreadEvenly(
        this.shown().map(type => this.field(type)),
        this.total(),
      ),
    });
  }

  /** The most a type can ask for: what it has plus what the request still has room for. */
  protected roomFor(type: GeneratedQuestionType): number {
    const own = this.counts()[this.field(type)];
    return (Number.isNaN(own) ? 0 : own) + this.max - this.total();
  }

  /** A new type starts with one question and its own draw, and its field takes the focus. */
  protected add(item: GenericMenuItem): void {
    if (this.disabled()) {
      return;
    }
    const type = item.id as GeneratedQuestionType;
    this.shown.update(types =>
      GENERATED_QUESTION_TYPES.filter(t => t === type || types.includes(t)),
    );
    this.write(type, this.total() < this.max ? 1 : 0);
    this.plans.update(plans => (plans[type] ? plans : { ...plans, [type]: drawnPlan() }));
    this.focusLater(type);
  }

  /** A removed type asks for none; the focus moves to the next type, or to "Agregar tipo". */
  protected remove(type: GeneratedQuestionType): void {
    const types = this.shown();
    const next = types[types.indexOf(type) + 1] ?? types[types.indexOf(type) - 1];
    this.shown.set(types.filter(t => t !== type));
    this.write(type, 0);
    this.focusLater(next);
  }

  protected write(type: GeneratedQuestionType, value: number): void {
    this.counts.update(current => ({ ...current, [TYPE_PERCENT_FIELD[type]]: value }));
  }

  private focusLater(type: GeneratedQuestionType | undefined): void {
    afterNextRender(
      () => {
        const host = this.host.nativeElement;
        const target = type
          ? host.querySelector<HTMLElement>(`[data-type="${type}"] input`)
          : host.querySelector<HTMLElement>('.actions button');
        target?.focus();
      },
      { injector: this.injector },
    );
  }
}
