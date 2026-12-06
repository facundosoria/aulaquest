import {
  ChangeDetectionStrategy,
  Component,
  ElementRef,
  Injector,
  afterNextRender,
  computed,
  inject,
  input,
  model,
  output,
  signal,
} from '@angular/core';

import { GenericButton, GenericCallout, GenericInput, GenericTextarea } from '@2026-p4-fe/ui';

import { I18nPort, TPipe } from '../../../../../core/i18n';

import { CountFieldComponent } from '../count-field/count-field.component';
import { GenerationMaterialPickerComponent } from '../generation-material-picker/generation-material-picker.component';
import { GeneratorSectionComponent } from '../generator-section/generator-section.component';
import { QuestionTypeCountsComponent } from '../question-type-counts/question-type-counts.component';
import {
  TypeCustomization,
  TypeDifficultyCustomComponent,
} from '../type-difficulty-custom/type-difficulty-custom.component';

import { chosenMaterial } from '../../data-access/generation-material.rules';
import {
  DIFFICULTY_PERCENT_FIELD,
  GENERATED_QUESTION_DIFFICULTIES,
  GENERATED_QUESTION_DIFFICULTY_LABELS,
  GeneratedQuestionDifficulty,
  GeneratedQuestionType,
  GenerationMaterialDocument,
  TYPE_PERCENT_FIELD,
} from '../../data-access/question-generator.models';
import {
  FOCUS_TOPIC_MAX_LENGTH,
  GenerationFormErrors,
  GenerationFormField,
  GenerationFormValue,
  INSTRUCTIONS_MAX_LENGTH,
  MAX_DOCUMENTS,
  MAX_QUESTIONS,
  MIN_QUESTIONS,
  difficultyTotalsOf,
  totalQuestionsOf,
} from '../../data-access/question-generator.rules';

/**
 * The groups of the form in screen order, the fields each one shows the errors of, and the
 * controls the focus may land on. The optional group picks its field by the error.
 */
const FIELD_GROUPS: readonly {
  name: 'documents' | 'questions' | 'optional';
  fields: readonly GenerationFormField[];
  controls: string;
}[] = [
  { name: 'documents', fields: ['documents'], controls: 'input[type="checkbox"]' },
  // With no type chosen there is no count field: "Agregar tipo" is the way on.
  { name: 'questions', fields: ['typeCount', 'totalQuestions'], controls: 'input, button' },
  { name: 'optional', fields: ['focusTopic', 'instructions'], controls: 'input, textarea' },
];

/**
 * Form of a generation request (HU85, HU92, HU120), in three open sections: the material, the
 * questions of each type and how each one spreads among the difficulties, and an optional focus topic
 * and instructions.
 * Presentational: it edits the value and emits the submission; the page validates, sends
 * and shows the result.
 */
@Component({
  selector: 'app-generation-request-form',
  imports: [
    CountFieldComponent,
    GenerationMaterialPickerComponent,
    GeneratorSectionComponent,
    QuestionTypeCountsComponent,
    TypeDifficultyCustomComponent,
    GenericButton,
    GenericCallout,
    GenericInput,
    GenericTextarea,
    TPipe,
  ],
  template: `
    @if (customizing(); as type) {
      <app-type-difficulty-custom
        [type]="type"
        [count]="countOf(type)"
        [room]="maxQuestions - (total() - countOf(type))"
        [plan]="value().typePlans[type]"
        (applied)="applyPlan(type, $event)"
        (cancelled)="closeCustom(type)"
      />
    } @else {
      <form class="generation-form" novalidate (submit)="$event.preventDefault(); submitted.emit()">
        <p class="visually-hidden" role="status">{{ errorSummary() }}</p>

        <app-generator-section
          [number]="1"
          [heading]="'theoretical.generator.form.material' | t"
          [badge]="
            (chosenCount() === 1
              ? 'theoretical.generator.form.documentsBadgeOne'
              : 'theoretical.generator.form.documentsBadge'
            ) | t: { count: chosenCount() }
          "
          [tone]="chosenCount() > 0 ? 'success' : 'neutral'"
          [hint]="'theoretical.generator.form.materialHint' | t: { max: maxDocuments }"
          [collapsible]="collapsibleSections()"
          [forceOpen]="!!errors().documents"
        >
          <fieldset
            class="group"
            data-group="documents"
            [attr.aria-describedby]="errors().documents ? 'documents-error' : null"
          >
            <legend class="visually-hidden">{{ 'theoretical.generator.form.material' | t }}</legend>
            <app-generation-material-picker
              [material]="material()"
              [documents]="value().documents"
              [disabled]="disabled()"
              (documentsChange)="patch({ documents: $event })"
            />
            @if (errors().documents) {
              <p id="documents-error" class="field-error">{{ errors().documents }}</p>
            }
          </fieldset>
        </app-generator-section>

        <app-generator-section
          [number]="2"
          [heading]="'theoretical.generator.form.quantityTypeDifficulty' | t"
          [badge]="
            (total() === 1
              ? 'theoretical.generator.form.questionsBadgeOne'
              : 'theoretical.generator.form.questionsBadge'
            ) | t: { count: total() }
          "
          [tone]="total() > 0 ? 'success' : 'neutral'"
          [collapsible]="collapsibleSections()"
          [forceOpen]="!!(errors().typeCount || errors().totalQuestions)"
        >
          <fieldset
            class="group"
            data-group="questions"
            [attr.aria-describedby]="questionsDescribedBy()"
          >
            <legend class="visually-hidden">
              {{ 'theoretical.generator.form.quantityTypeDifficulty' | t }}
            </legend>
            <app-question-type-counts
              [hint]="'theoretical.generator.form.typeSplitHint' | t: { max: maxQuestions }"
              hintId="type-hint"
              [counts]="value().typeCount"
              [disabled]="disabled()"
              [plans]="value().typePlans"
              (countsChange)="patch({ typeCount: $event })"
              (plansChange)="patch({ typePlans: $event })"
              (customized)="openCustom($event)"
            />
            <p id="type-sum" class="visually-hidden" aria-live="polite">
              {{
                (total() === 1
                  ? 'theoretical.generator.form.totalOne'
                  : 'theoretical.generator.form.total'
                ) | t: { count: total() }
              }}
              ·
              {{
                'theoretical.generator.form.quantityHint'
                  | t: { min: minQuestions, max: maxQuestions }
              }}
            </p>
            @if (errors().typeCount || errors().totalQuestions) {
              <p id="type-error" class="field-error">
                {{ errors().typeCount ?? errors().totalQuestions }}
              </p>
            }
          </fieldset>

          <div class="group difficulty" data-group="difficulty">
            <p class="difficulty-title">{{ 'theoretical.generator.form.difficultyTotal' | t }}</p>
            <!--
            Decorative: the counts below say the same.
            TODO(ui-kit#349): GenericProgress takes a single tone, so it cannot stack the levels.
          -->
            <div class="stack" aria-hidden="true">
              @for (difficulty of difficulties; track difficulty) {
                <span
                  class="segment"
                  [attr.data-level]="difficulty"
                  [style.flex-grow]="difficultyCount(difficulty)"
                ></span>
              }
            </div>
            <ul class="levels">
              @for (difficulty of difficulties; track difficulty) {
                <li class="level">
                  <span class="dot" [attr.data-level]="difficulty" aria-hidden="true"></span>
                  {{ difficultyLabels[difficulty] | t }} · {{ difficultyCount(difficulty) }}
                </li>
              }
            </ul>
          </div>
        </app-generator-section>

        <app-generator-section
          [number]="3"
          [heading]="'theoretical.generator.form.topicAndInstructions' | t"
          [badge]="'theoretical.generator.form.optionalBadge' | t"
          [collapsible]="collapsibleSections()"
          [forceOpen]="!!(errors().focusTopic || errors().instructions)"
        >
          <fieldset class="group" data-group="optional">
            <legend class="visually-hidden">
              {{ 'theoretical.generator.form.topicAndInstructions' | t }}
            </legend>
            <generic-input
              [label]="'theoretical.generator.form.focus' | t"
              [hint]="'theoretical.generator.form.focusHint' | t: { max: focusTopicMax }"
              [maxlength]="focusTopicMax"
              [error]="errors().focusTopic ?? ''"
              [disabled]="disabled()"
              [value]="value().focusTopic"
              (valueChange)="patch({ focusTopic: $event })"
            />
            <generic-textarea
              [label]="'theoretical.generator.form.instructions' | t"
              [hint]="'theoretical.generator.form.instructionsHint' | t"
              [maxLength]="instructionsMax"
              [showCount]="true"
              [rows]="3"
              [error]="errors().instructions ?? ''"
              [disabled]="disabled()"
              [value]="value().instructions"
              (valueChange)="patch({ instructions: $event })"
            />
          </fieldset>
        </app-generator-section>

        @if (violations().length > 0) {
          <generic-callout
            tone="danger"
            [title]="'theoretical.generator.form.rejected' | t"
            [live]="true"
          >
            <ul>
              @for (violation of violations(); track violation) {
                <li>{{ violation }}</li>
              }
            </ul>
          </generic-callout>
        }

        <generic-button type="submit" variant="primary" block [disabled]="disabled()">
          {{ submitLabel() }}
        </generic-button>
      </form>
    }
  `,
  styleUrl: './generation-request-form.component.css',
  changeDetection: ChangeDetectionStrategy.OnPush,
})
export class GenerationRequestFormComponent {
  private readonly host = inject<ElementRef<HTMLElement>>(ElementRef);
  private readonly injector = inject(Injector);
  private readonly i18n = inject(I18nPort);

  /** What the professor filled in; the page keeps it between visits to the status. */
  readonly value = model.required<GenerationFormValue>();
  /** Documents the generator can read for the selected cohort. */
  readonly material = input.required<GenerationMaterialDocument[]>();
  /** Each section folds from its header (the narrow panel of «Agregar preguntas»). */
  readonly collapsibleSections = input(false);
  /** Message of each invalid field, from the page's validation. */
  readonly errors = input<GenerationFormErrors>({});
  /** One polite region for the whole form instead of an alert per field. */
  protected readonly errorSummary = computed(() =>
    [this.errors().documents, this.errors().typeCount, this.errors().totalQuestions]
      .filter(message => !!message)
      .join(' '),
  );
  /** Field messages of a `400 validation_error` from llm-service. */
  readonly violations = input<string[]>([]);
  /** Whether the request is being sent. */
  readonly submitting = input(false);
  /** The professor asked to send the request. */
  readonly submitted = output<void>();

  protected readonly difficulties = GENERATED_QUESTION_DIFFICULTIES;
  protected readonly difficultyLabels = GENERATED_QUESTION_DIFFICULTY_LABELS;
  protected readonly maxDocuments = MAX_DOCUMENTS;
  protected readonly minQuestions = MIN_QUESTIONS;
  protected readonly maxQuestions = MAX_QUESTIONS;
  protected readonly focusTopicMax = FOCUS_TOPIC_MAX_LENGTH;
  protected readonly instructionsMax = INSTRUCTIONS_MAX_LENGTH;

  protected readonly disabled = computed(() => this.submitting());

  /** How many documents are chosen, said in the badge of the material. */
  protected readonly chosenCount = computed(
    () => chosenMaterial(this.material(), this.value().documents).length,
  );

  /** The questions asked for: the sum of the questions of each type. */
  protected readonly total = computed(() => totalQuestionsOf(this.value()));

  protected readonly questionsDescribedBy = computed(
    () =>
      'type-hint type-sum' +
      (this.errors().typeCount || this.errors().totalQuestions ? ' type-error' : ''),
  );

  /** The questions of each difficulty, adding up what each type asks for. */
  private readonly difficultyTotals = computed(() => difficultyTotalsOf(this.value()));

  /** The type whose custom split is on screen, in place of the form. */
  protected readonly customizing = signal<GeneratedQuestionType | undefined>(undefined);

  /** The button says how many questions it asks for, once there are any. */
  protected readonly submitLabel = computed(() => {
    this.i18n.lang();
    const count = this.total();
    if (this.submitting()) {
      return this.i18n.t('theoretical.generator.form.sending');
    }
    if (count === 1) {
      return this.i18n.t('theoretical.generator.form.generateCountOne', { count });
    }
    return count > 0
      ? this.i18n.t('theoretical.generator.form.generateCount', { count })
      : this.i18n.t('theoretical.generator.form.generate');
  });

  /**
   * HU120: after a send that did not validate, takes the focus to the first group that failed,
   * in screen order: to its empty field, or else to its first control. The page calls it with the errors it is about to pass in.
   * @param errors the errors of the failed send
   */
  focusFirstError(errors: GenerationFormErrors): void {
    const failed = FIELD_GROUPS.find(group => group.fields.some(field => errors[field]));
    if (!failed) {
      return;
    }
    // After the render that shows the errors, which can change the fields of the group.
    afterNextRender(
      () => {
        const group = this.host.nativeElement.querySelector(`[data-group="${failed.name}"]`);
        const selector =
          failed.name === 'optional' ? (errors.focusTopic ? 'input' : 'textarea') : failed.controls;
        const controls = [
          ...(group?.querySelectorAll<HTMLInputElement | HTMLButtonElement>(selector) ?? []),
        ].filter(control => !control.disabled);
        const empty = controls.find(
          control => control instanceof HTMLInputElement && control.value.trim() === '',
        );
        (empty ?? controls[0])?.focus();
      },
      { injector: this.injector },
    );
  }

  protected difficultyCount(difficulty: GeneratedQuestionDifficulty): number {
    return this.difficultyTotals()[DIFFICULTY_PERCENT_FIELD[difficulty]];
  }

  protected countOf(type: GeneratedQuestionType): number {
    return this.value().typeCount[TYPE_PERCENT_FIELD[type]] || 0;
  }

  protected patch(change: Partial<GenerationFormValue>): void {
    this.value.update(current => ({ ...current, ...change }));
  }

  protected openCustom(type: GeneratedQuestionType): void {
    this.customizing.set(type);
    this.focusAfterRender('app-type-difficulty-custom button');
  }

  /** The split sets the questions of the type too: asking for more or fewer there changes the request. */
  protected applyPlan(type: GeneratedQuestionType, { count, plan }: TypeCustomization): void {
    const current = this.value();
    this.patch({
      typeCount: { ...current.typeCount, [TYPE_PERCENT_FIELD[type]]: count },
      typePlans: { ...current.typePlans, [type]: plan },
    });
    this.closeCustom(type);
  }

  /** Back in the form, the focus returns to the type it left from. */
  protected closeCustom(type: GeneratedQuestionType): void {
    this.customizing.set(undefined);
    this.focusAfterRender(`[data-type="${type}"] input`);
  }

  private focusAfterRender(selector: string): void {
    afterNextRender(() => this.host.nativeElement.querySelector<HTMLElement>(selector)?.focus(), {
      injector: this.injector,
    });
  }
}
