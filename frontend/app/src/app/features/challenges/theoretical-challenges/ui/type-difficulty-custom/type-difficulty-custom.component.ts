import {
  ChangeDetectionStrategy,
  Component,
  computed,
  input,
  linkedSignal,
  output,
  signal,
} from '@angular/core';

import { GenericButton, GenericIcon } from '@2026-p4-fe/ui';

import { TPipe } from '../../../../../core/i18n';

import { CountFieldComponent } from '../count-field/count-field.component';
import { GeneratorSectionComponent } from '../generator-section/generator-section.component';

import {
  ChoiceConfig,
  DIFFICULTY_PERCENT_FIELD,
  GENERATED_QUESTION_DIFFICULTIES,
  GENERATED_QUESTION_DIFFICULTY_LABELS,
  GENERATED_QUESTION_TYPE_LABELS,
  GeneratedQuestionDifficulty,
  GeneratedQuestionType,
} from '../../data-access/question-generator.models';
import {
  DifficultyCount,
  MAX_CHOICE_OPTIONS,
  MAX_QUESTIONS,
  MIN_CHOICE_OPTIONS,
  TypeDifficultyPlan,
  assignedDifficultyOf,
  choicesOfType,
  difficultyOfPlan,
} from '../../data-access/question-generator.rules';

/** Whether the generator can write a question of this shape. */
const isValidChoice = ({ options, correct }: ChoiceConfig): boolean =>
  options >= MIN_CHOICE_OPTIONS &&
  options <= MAX_CHOICE_OPTIONS &&
  correct >= 1 &&
  correct < options;

/** What the professor set for one type: how many questions it asks for, and how they spread. */
export interface TypeCustomization {
  count: number;
  plan: TypeDifficultyPlan;
}

/**
 * The custom split of one type: how many questions of each difficulty and, for a multiple choice,
 * the options and right answers of each question. The sum of the difficulties is the questions of
 * the type, so asking for more or fewer here changes the request, and the multiple choice gets one
 * row per question. It works on a copy: "Listo" hands it over and "Volver al pedido" drops it.
 * Presentational.
 */
@Component({
  selector: 'app-type-difficulty-custom',
  imports: [CountFieldComponent, GeneratorSectionComponent, GenericButton, GenericIcon, TPipe],
  template: `
    <div class="custom">
      <generic-button class="back" variant="ghost" size="sm" (click)="cancelled.emit()">
        <generic-icon name="arrow-left" [size]="16" />
        {{ 'theoretical.generator.custom.back' | t }}
      </generic-button>

      <header>
        <h3 class="title">
          {{ 'theoretical.generator.custom.title' | t: { type: typeLabels[type()] | t } }}
        </h3>
        <p class="hint">
          {{
            (isChoice()
              ? 'theoretical.generator.custom.hintChoice'
              : 'theoretical.generator.custom.hint'
            ) | t
          }}
        </p>
      </header>

      <app-generator-section
        [number]="1"
        [heading]="'theoretical.generator.custom.byDifficulty' | t"
        [badge]="
          (assigned() === 1
            ? 'theoretical.generator.custom.assignedOne'
            : 'theoretical.generator.custom.assigned'
          ) | t: { count: assigned() }
        "
        [tone]="assigned() > 0 ? 'success' : 'neutral'"
      >
        <div class="levels">
          @for (difficulty of difficulties; track difficulty) {
            <app-count-field
              compact
              [label]="difficultyLabels[difficulty] | t"
              [value]="levelCount(difficulty)"
              [max]="levelMax(difficulty)"
              (valueChange)="setLevel(difficulty, $event)"
            />
          }
        </div>
        @if (empty()) {
          <p class="hint error">
            {{ 'theoretical.generator.custom.emptyError' | t: { type: typeLabels[type()] | t } }}
          </p>
        }
      </app-generator-section>

      @if (isChoice()) {
        <app-generator-section
          [number]="2"
          [heading]="'theoretical.generator.custom.eachQuestion' | t"
          [badge]="'theoretical.generator.custom.questions' | t: { count: assigned() }"
          [hint]="'theoretical.generator.custom.eachQuestionHint' | t"
        >
          <div class="columns" aria-hidden="true">
            <span>{{ 'theoretical.generator.custom.questionColumn' | t }}</span>
            <span>{{ 'theoretical.generator.custom.difficultyColumn' | t }}</span>
            <span>{{ 'theoretical.generator.custom.options' | t }}</span>
            <span>{{ 'theoretical.generator.custom.correct' | t }}</span>
          </div>
          <ol class="questions">
            @for (row of rows(); track row.index) {
              <li class="question">
                <span class="position">{{ row.index + 1 }}</span>
                <span class="level">{{ difficultyLabels[row.difficulty] | t }}</span>
                <app-count-field
                  labelHidden
                  [label]="'theoretical.generator.custom.options' | t"
                  [value]="row.choice.options"
                  [min]="minOptions"
                  [max]="maxOptions"
                  (valueChange)="setOptions(row.index, $event)"
                />
                <app-count-field
                  labelHidden
                  [label]="'theoretical.generator.custom.correct' | t"
                  [value]="row.choice.correct"
                  [min]="1"
                  [max]="maxCorrect(row.choice)"
                  (valueChange)="setCorrect(row.index, $event)"
                />
              </li>
            }
          </ol>
          @if (tried() && !choicesValid()) {
            <p class="hint error">
              {{
                'theoretical.generator.custom.choicesError'
                  | t: { min: minOptions, max: maxOptions }
              }}
            </p>
          }
        </app-generator-section>
      }

      <generic-button variant="primary" block (click)="apply()">
        {{ 'theoretical.generator.custom.done' | t }}
      </generic-button>
    </div>
  `,
  styleUrl: './type-difficulty-custom.component.css',
  changeDetection: ChangeDetectionStrategy.OnPush,
})
export class TypeDifficultyCustomComponent {
  /** The type being customized. */
  readonly type = input.required<GeneratedQuestionType>();
  /** The questions the request asks for of this type, where the split starts from. */
  readonly count = input.required<number>();
  /** The most questions the type may ask for: what the request has left besides the other types. */
  readonly room = input(MAX_QUESTIONS);
  /** What the type has now; a new custom split starts from what it asks for. */
  readonly plan = input<TypeDifficultyPlan | undefined>(undefined);
  /** The professor finished: the questions of the type and its new plan. */
  readonly applied = output<TypeCustomization>();
  /** The professor went back without keeping the changes. */
  readonly cancelled = output<void>();

  protected readonly difficulties = GENERATED_QUESTION_DIFFICULTIES;
  protected readonly difficultyLabels = GENERATED_QUESTION_DIFFICULTY_LABELS;
  protected readonly typeLabels = GENERATED_QUESTION_TYPE_LABELS;
  protected readonly minOptions = MIN_CHOICE_OPTIONS;
  protected readonly maxOptions = MAX_CHOICE_OPTIONS;

  protected readonly tried = signal(false);
  protected readonly isChoice = computed(() => this.type() === 'MULTIPLE_CHOICE');

  private readonly split = linkedSignal<DifficultyCount>(() =>
    difficultyOfPlan(this.plan(), this.count()),
  );
  /**
   * The shape of every question set so far. It may hold more than the questions asked for: a
   * question taken away and given back keeps its shape until "Listo".
   */
  private readonly choices = linkedSignal<ChoiceConfig[]>(() =>
    choicesOfType(this.plan()?.choices ?? [], this.count()),
  );

  /** The questions of the type: the sum of its difficulties. */
  protected readonly assigned = computed(() => assignedDifficultyOf(this.split()));
  /** The shape of each question asked for, one per question. */
  private readonly askedChoices = computed(() => choicesOfType(this.choices(), this.assigned()));
  protected readonly choicesValid = computed(() => this.askedChoices().every(isValidChoice));
  /** "Listo" without a question would take the type out of the request. */
  protected readonly empty = computed(() => this.tried() && this.assigned() === 0);

  /** Each question in order of difficulty, the order the request sends the shapes in. */
  protected readonly rows = computed(() => {
    const levels = this.difficulties.flatMap(difficulty =>
      Array.from({ length: this.levelCount(difficulty) || 0 }, () => difficulty),
    );
    return this.askedChoices().map((choice, index) => ({
      index,
      choice,
      difficulty: levels[index] ?? 'MEDIUM',
    }));
  });

  protected levelCount(difficulty: GeneratedQuestionDifficulty): number {
    return this.split()[DIFFICULTY_PERCENT_FIELD[difficulty]];
  }

  /** A level goes up only while the type still has room in the request. */
  protected levelMax(difficulty: GeneratedQuestionDifficulty): number {
    return Math.max(this.room() - (this.assigned() - this.levelCount(difficulty)), 0);
  }

  protected setLevel(difficulty: GeneratedQuestionDifficulty, count: number): void {
    this.split.update(split => ({ ...split, [DIFFICULTY_PERCENT_FIELD[difficulty]]: count }));
  }

  /** At least one option has to stay wrong. */
  protected maxCorrect({ options }: ChoiceConfig): number {
    return Math.max((options || MIN_CHOICE_OPTIONS) - 1, 1);
  }

  /** Fewer options take the right answers down with them, so the shape stays possible. */
  protected setOptions(index: number, options: number): void {
    this.setChoice(index, choice => ({
      options,
      correct:
        options >= MIN_CHOICE_OPTIONS ? Math.min(choice.correct, options - 1) : choice.correct,
    }));
  }

  protected setCorrect(index: number, correct: number): void {
    this.setChoice(index, choice => ({ ...choice, correct }));
  }

  protected apply(): void {
    this.tried.set(true);
    if (this.assigned() === 0 || (this.isChoice() && !this.choicesValid())) {
      return;
    }
    this.applied.emit({
      count: this.assigned(),
      plan: {
        mode: 'CUSTOM',
        custom: this.split(),
        choices: this.isChoice() ? this.askedChoices() : [],
      },
    });
  }

  private setChoice(index: number, change: (choice: ChoiceConfig) => ChoiceConfig): void {
    this.choices.update(choices =>
      choicesOfType(choices, Math.max(choices.length, this.assigned())).map((choice, other) =>
        other === index ? change(choice) : choice,
      ),
    );
  }
}
