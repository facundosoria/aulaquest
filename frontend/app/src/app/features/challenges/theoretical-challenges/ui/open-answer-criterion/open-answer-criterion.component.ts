import {
  ChangeDetectionStrategy,
  Component,
  DestroyRef,
  computed,
  effect,
  inject,
  input,
  linkedSignal,
  model,
  output,
  signal,
  untracked,
} from '@angular/core';
import { takeUntilDestroyed } from '@angular/core/rxjs-interop';
import { Subscription } from 'rxjs';

import {
  GenericBadge,
  GenericButton,
  GenericCallout,
  GenericConfirmModal,
  GenericSelect,
  GenericSelectOption,
  GenericSpinner,
  GenericTextarea,
} from '@2026-p4-fe/ui';

import { I18nPort, TPipe } from '../../../../../core/i18n';
import { HelpHintComponent } from '../../../../../core/ui/help-hint/help-hint.component';
import { CohortContextFacade } from '../../../../courses/data-access/cohort-context.facade';
import { routeCohortId } from '../../data-access/course-bank';
import {
  MAX_GRADING_INSTRUCTIONS_LENGTH,
  OpenAnswerRubric,
  RubricRef,
  RubricSuggestion,
} from '../../data-access/open-answer-rubric.models';
import { formatWeight, weightsSumHundredths } from '../../data-access/open-answer-criteria.rules';
import { OpenAnswerRubricService } from '../../data-access/open-answer-rubric.service';
import { OpenAnswerGradingCriterion } from '../../data-access/theory-bank.models';
import {
  describeGeneratorError,
  GeneratorErrorView,
} from '../../data-access/question-generator.rules';

/** The i18n branch that words the failures of the rubric assistant. */
const RUBRIC_ERRORS_KEY = 'theoretical.rubric.errors';

/**
 * The grading criterion of an open question (HU13, D19): the text a professor reads when grading
 * and the AI corrector applies. The professor can start from a predefined rubric, write their own
 * (up to 4000 characters) or ask the assistant to improve it ("Improve with AI"). Nothing the
 * assistant proposes is applied until the professor accepts it.
 *
 * It reaches the back on its own (the catalog and the assistant) because the form that hosts it
 * is used from several pages; the form only owns the two values it saves, `text` and `rubricRef`.
 * The criterion is never shown to the student: it is written for the person who grades.
 *
 * The block opens with what the AI looks at (a status line) and the predefined rubric it starts
 * from, then the text and the assistant. The weighted criteria of D24 are projected after them; the
 * assistant and the predefined rubrics keep touching only the text, which then reads as the general
 * instruction.
 */
@Component({
  selector: 'app-open-answer-criterion',
  imports: [
    GenericBadge,
    GenericButton,
    GenericCallout,
    GenericConfirmModal,
    GenericSelect,
    GenericSpinner,
    GenericTextarea,
    HelpHintComponent,
    TPipe,
  ],
  templateUrl: './open-answer-criterion.component.html',
  styleUrl: './open-answer-criterion.component.css',
  changeDetection: ChangeDetectionStrategy.OnPush,
})
export class OpenAnswerCriterionComponent {
  private readonly i18n = inject(I18nPort);
  private readonly rubrics = inject(OpenAnswerRubricService);
  private readonly cohorts = inject(CohortContextFacade);
  private readonly destroyRef = inject(DestroyRef);
  private readonly cohortId = routeCohortId();

  /** The statement of the question, which the assistant needs to improve the criterion. */
  readonly statement = input.required<string>();

  /** A new question starts from the default predefined rubric; an edited one is left as it was. */
  readonly applyDefault = input(false);

  /** A message of the backend about this field, e.g. `criterion` rejected. */
  readonly error = input('');

  /**
   * The rubric has weighted criteria (D24): the text becomes their optional general instruction,
   * and the criteria editor projected below counts the whole text.
   */
  readonly withCriteria = input(false);

  /** The weighted criteria the host holds, only to sum them in the status line. */
  readonly criteria = input<readonly OpenAnswerGradingCriterion[]>([]);

  /** A message of the backend about the predefined rubric reference, shown under the select. */
  readonly presetError = input('');

  /**
   * What the block shows: all of it, only what the AI looks at, or only the projected criteria. A
   * form in steps shows each part on its own step; the hidden part stays rendered.
   */
  readonly view = input<'all' | 'instruction' | 'criteria'>('all');

  /** The criterion text, up to 4000 characters. Two-way with the form. */
  readonly text = model('');

  /** The predefined rubric the text still is; null once the professor changed it. */
  readonly rubricRef = model<RubricRef | null>(null);

  /** The default rubric was filled in by itself on a new question; the professor did not edit. */
  readonly defaultApplied = output<void>();

  protected readonly maxLength = MAX_GRADING_INSTRUCTIONS_LENGTH;

  /** The predefined rubrics; empty while loading or if the catalog could not be read. */
  protected readonly catalog = signal<readonly OpenAnswerRubric[]>([]);

  /** The catalog could not be read: the professor can still write the criterion by hand. */
  protected readonly catalogFailed = signal(false);

  protected readonly options = computed<GenericSelectOption[]>(() => {
    this.i18n.lang();
    return this.catalog().map(rubric => ({
      value: rubric.id,
      label: rubric.default
        ? this.i18n.t('theoretical.rubric.defaultOption', { title: rubric.title })
        : rubric.title,
    }));
  });

  /** What the AI looks at, in words: the badge (if any) and the text beside it. */
  protected readonly status = computed<{ badge: string; text: string }>(() => {
    this.i18n.lang();
    const rows = this.criteria();
    if (rows.length > 0) {
      const sum = formatWeight(weightsSumHundredths(rows) / 100, this.i18n.locale());
      const key = rows.length === 1 ? 'criteriaOne' : 'criteria';
      return {
        badge: '',
        text: this.i18n.t(`theoretical.rubric.status.${key}`, { count: rows.length, sum }),
      };
    }
    const ref = this.rubricRef();
    if (ref) {
      const rubric = this.catalog().find(each => each.id === ref.id);
      return {
        badge: this.i18n.t('theoretical.rubric.status.predefined'),
        text: !rubric
          ? ''
          : rubric.default
            ? this.i18n.t('theoretical.rubric.defaultOption', { title: rubric.title })
            : rubric.title,
      };
    }
    return {
      badge: '',
      text: this.i18n.t(
        this.text().trim() === ''
          ? 'theoretical.rubric.status.none'
          : 'theoretical.rubric.status.own',
      ),
    };
  });

  /**
   * The width of the select, in characters: its longest option or the placeholder, so it takes only
   * the room it needs and does not resize when the professor picks another rubric.
   */
  protected readonly presetChars = computed(() =>
    Math.max(
      this.i18n.t('theoretical.rubric.presetPlaceholder').length,
      ...this.options().map(option => option.label.length),
    ),
  );

  /** The description of the chosen predefined rubric, as a hint. */
  protected readonly chosenDescription = computed(
    () => this.catalog().find(rubric => rubric.id === this.rubricRef()?.id)?.description ?? '',
  );

  /**
   * The option the select shows. It follows the applied rubric, and goes back to it when the
   * professor cancels a replacement, so the select never shows a rubric that was not applied.
   */
  protected readonly selectedPreset = linkedSignal(() => this.rubricRef()?.id ?? '');

  /** The rubric waiting for the professor to confirm replacing what they wrote. */
  protected readonly pendingRubric = signal<OpenAnswerRubric | null>(null);
  protected readonly confirmOpen = signal(false);

  /** The assistant is working. */
  protected readonly suggesting = signal(false);
  protected readonly suggestion = signal<RubricSuggestion | null>(null);

  /** The proposal does not fit in the field, so it cannot be used as it is. */
  protected readonly proposalTooLong = computed(
    () => (this.suggestion()?.gradingInstructions.length ?? 0) > this.maxLength,
  );
  /** What the proposal was asked from: the statement and the criterion the professor had then. */
  private readonly askedFrom = signal<{ statement: string; text: string } | null>(null);

  /** The professor changed the statement or the criterion after asking, so the proposal is old. */
  protected readonly proposalStale = computed(() => {
    const asked = this.askedFrom();
    return (
      asked !== null &&
      (asked.statement !== this.statement().trim() || asked.text !== this.text().trim())
    );
  });
  protected readonly failure = signal<GeneratorErrorView | null>(null);
  private request: Subscription | null = null;

  /** `false` only when the course is known not to use AI: the 409 would say it anyway. */
  protected readonly courseUsesAi = computed(() => this.cohorts.cohort()?.aiEnabled !== false);

  protected readonly canSuggest = computed(
    () =>
      this.courseUsesAi() &&
      this.cohortId() !== undefined &&
      this.statement().trim().length > 0 &&
      !this.suggesting(),
  );

  /** Why the assistant is off, as the i18n key of a hint; null when it is available. */
  protected readonly suggestHint = computed(() => {
    if (!this.courseUsesAi()) {
      return 'theoretical.rubric.hints.courseWithoutAi';
    }
    if (this.cohortId() === undefined) {
      return 'theoretical.rubric.hints.noCourse';
    }
    return this.statement().trim().length === 0 ? 'theoretical.rubric.hints.noStatement' : null;
  });

  private defaultDone = false;

  constructor() {
    this.rubrics
      .list()
      .pipe(takeUntilDestroyed(this.destroyRef))
      .subscribe({
        next: catalog => this.catalog.set(catalog.rubrics ?? []),
        // Without the catalog the professor writes the criterion by hand; nothing else changes.
        error: () => {
          this.catalog.set([]);
          this.catalogFailed.set(true);
        },
      });
    this.destroyRef.onDestroy(() => this.request?.unsubscribe());

    effect(() => {
      const catalog = this.catalog();
      const wantsDefault = this.applyDefault();
      untracked(() => {
        const chosen = catalog.find(rubric => rubric.default);
        if (wantsDefault && chosen && !this.defaultDone && this.text().trim() === '') {
          this.defaultDone = true;
          this.apply(chosen);
          this.defaultApplied.emit();
        }
      });
    });
  }

  /**
   * The professor typed. The reference to a predefined rubric only holds while the text is still
   * that rubric's, so editing it drops the reference.
   * @param value the new text
   */
  protected type(value: string): void {
    this.text.set(value);
    const ref = this.rubricRef();
    const original = this.catalog().find(rubric => rubric.id === ref?.id);
    if (ref && original?.gradingInstructions !== value) {
      this.rubricRef.set(null);
    }
  }

  /**
   * The professor picked a predefined rubric. Replacing text they wrote asks first; an empty field,
   * or a predefined rubric they did not edit (it still has its reference), is replaced at once.
   * @param id the rubric picked; empty when they picked the placeholder
   */
  protected choose(id: string | undefined): void {
    const rubric = this.catalog().find(each => each.id === id);
    if (!rubric || rubric.id === this.rubricRef()?.id) {
      return;
    }
    if (
      this.text().trim() === '' ||
      this.rubricRef() !== null ||
      this.text() === rubric.gradingInstructions
    ) {
      this.apply(rubric);
      return;
    }
    this.pendingRubric.set(rubric);
    this.confirmOpen.set(true);
  }

  protected confirmReplace(): void {
    const rubric = this.pendingRubric();
    if (rubric) {
      this.apply(rubric);
    }
    this.pendingRubric.set(null);
  }

  /** The professor kept what they wrote: the select goes back to the rubric still applied. */
  protected cancelReplace(): void {
    this.pendingRubric.set(null);
    this.selectedPreset.set(this.rubricRef()?.id ?? '');
  }

  /** Asks the assistant. It takes around 15 seconds; "Cancel" gives up the wait. */
  protected suggest(): void {
    const cohortId = this.cohortId();
    if (!this.canSuggest() || cohortId === undefined) {
      return;
    }
    const current = this.text().trim();
    this.askedFrom.set({ statement: this.statement().trim(), text: current });
    this.suggesting.set(true);
    this.suggestion.set(null);
    this.failure.set(null);
    this.request = this.rubrics
      .suggest(cohortId, {
        questionStatement: this.statement().trim(),
        ...(current ? { gradingInstructions: current } : {}),
      })
      .subscribe({
        next: suggestion => {
          this.suggesting.set(false);
          this.suggestion.set(suggestion);
        },
        error: (error: unknown) => {
          this.suggesting.set(false);
          this.failure.set(
            describeGeneratorError(
              error,
              (key, params) => this.i18n.t(key, params),
              RUBRIC_ERRORS_KEY,
            ),
          );
        },
      });
  }

  protected cancelSuggest(): void {
    this.request?.unsubscribe();
    this.suggesting.set(false);
  }

  /** The professor takes the proposal as their criterion. It is no longer a predefined rubric. */
  protected useSuggestion(): void {
    const suggestion = this.suggestion();
    if (suggestion && !this.proposalTooLong() && !this.proposalStale()) {
      this.text.set(suggestion.gradingInstructions);
      this.rubricRef.set(null);
      this.suggestion.set(null);
    }
  }

  protected discardSuggestion(): void {
    this.suggestion.set(null);
  }

  private apply(rubric: OpenAnswerRubric): void {
    this.text.set(rubric.gradingInstructions);
    this.rubricRef.set({ id: rubric.id, version: rubric.version });
  }
}
