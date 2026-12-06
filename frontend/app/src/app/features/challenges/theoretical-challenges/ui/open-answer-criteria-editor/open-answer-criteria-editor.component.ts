import {
  afterNextRender,
  ChangeDetectionStrategy,
  Component,
  computed,
  effect,
  ElementRef,
  inject,
  Injector,
  input,
  model,
  output,
} from '@angular/core';

import {
  GenericButtonStyle,
  GenericIcon,
  GenericIconButton,
  GenericInput,
  GenericSelect,
  GenericSelectOption,
  GenericStatusLabel,
  GenericTextarea,
  GenericTooltip,
} from '@2026-p4-fe/ui';

import { I18nPort, TPipe } from '../../../../../core/i18n';
import { HelpHintComponent } from '../../../../../core/ui/help-hint/help-hint.component';
import {
  criteriaTextLength,
  CriterionField,
  criterionKey,
  criterionProblem,
  formatWeight,
  addsUpToFull,
  FULL_WEIGHT_HUNDREDTHS,
  RowKind,
  WeightedRow,
  weightsSumHundredths,
} from '../../data-access/open-answer-criteria.rules';
import {
  criterionWeightChoices,
  evenCriterionWeight,
  roundCriterionWeight,
  splitCriterionWeights,
} from '../../data-access/criterion-weights';
import { formatWeight as formatChoiceWeight } from '../../data-access/weight-choices';
import {
  MAX_CRITERIA,
  MAX_GRADING_INSTRUCTIONS_LENGTH,
  MAX_PENALTIES,
  RubricRef,
} from '../../data-access/open-answer-rubric.models';
import { FieldErrors } from '../../data-access/theory-bank.models';

/**
 * A row of the editor: a weighted criterion (with `savedCriterionRef`) or a penalty (with
 * `savedPenaltyRef`), depending on the editor's `kind`.
 */
export type EditorRow = WeightedRow & {
  savedCriterionRef?: RubricRef;
  savedPenaltyRef?: RubricRef;
};

/** The weight a new penalty starts with, when that much is still left under 100. */
const NEW_PENALTY_WEIGHT = 10;

/** The i18n branch of the codes the back sends for the criteria. */
const ERRORS_KEY = 'theoryBank.errors.item.criterion.open_answer';

/** A share as a select option: the stored number is the value, the number with its unit the label. */
const weightOption = (value: number): GenericSelectOption => ({
  value: String(value),
  label: `${formatChoiceWeight(value)} %`,
});

let nextEditorId = 0;

/**
 * The weighted criteria of the rubric of an open question (D24). Optional: "Add criteria" starts
 * with one row; each row has a name, a description and a weight, and the weights add up to 100.
 *
 * With `kind="penalties"` it edits the penalties of the question instead: the same rows, but the
 * weights add up to at most 100 (each is how much of the question it can take off), there is no
 * even split, and the texts and the back's codes are those of the penalties.
 *
 * The professor never types the key: a row made here takes it from its name and follows it while
 * the question is not saved, so it never repeats; a row that came saved keeps its key on rename,
 * because the score per criterion (T-R3) is read by it. Lengths count code points, as the back.
 * The warnings only tell before sending: the 400 of the back is the source of truth, and its
 * problems of each row show on that row.
 *
 * The criteria are the professor's: nothing here reaches the student.
 */
@Component({
  selector: 'app-open-answer-criteria-editor',
  imports: [
    GenericButtonStyle,
    GenericIcon,
    GenericIconButton,
    GenericInput,
    GenericSelect,
    GenericStatusLabel,
    GenericTextarea,
    GenericTooltip,
    HelpHintComponent,
    TPipe,
  ],
  templateUrl: './open-answer-criteria-editor.component.html',
  styleUrl: './open-answer-criteria-editor.component.css',
  changeDetection: ChangeDetectionStrategy.OnPush,
})
export class OpenAnswerCriteriaEditorComponent {
  private readonly i18n = inject(I18nPort);
  private readonly host = inject<ElementRef<HTMLElement>>(ElementRef);
  private readonly injector = inject(Injector);

  /** The criteria of the rubric; empty when the question has none. Two-way with the form. */
  readonly criteria = model<EditorRow[]>([]);

  /** Whether the rows are the weighted criteria or the penalties of the question. */
  readonly kind = input<RowKind>('criteria');

  /** The field problems of the back; this editor reads `criterion.<kind>[i].<field>`. */
  readonly errors = input<FieldErrors>({});

  /** The general instruction, which counts towards the 4000 code points of the whole text. */
  readonly generalInstructions = input('');

  /**
   * The rows of the other list (the penalties for the criteria, and the other way round): their
   * texts count towards the same 4000 code points, and a new key never repeats one of theirs.
   */
  readonly otherRows = input<readonly WeightedRow[]>([]);

  /** Whether each row offers saving it in the course library (T-R4). */
  readonly library = input(false);

  /** The row being saved in the library, if any: the save buttons wait for it. */
  readonly savingRow = input<number | null>(null);

  /** The professor asked to save one row in the course library (T-R4). */
  readonly saveRow = output<number>();

  protected readonly maxText = MAX_GRADING_INSTRUCTIONS_LENGTH;
  protected readonly sumId = `criteria-sum-${nextEditorId++}`;
  protected readonly titleId = `${this.sumId}-title`;

  protected readonly isPenalties = computed(() => this.kind() === 'penalties');
  protected readonly maxCriteria = computed(() =>
    this.isPenalties() ? MAX_PENALTIES : MAX_CRITERIA,
  );
  /** The i18n branch of the texts of this list. */
  protected readonly labels = computed(() => `theoretical.rubric.${this.kind()}`);
  /** The i18n branch of the library texts of this list. */
  protected readonly libraryLabels = computed(() =>
    this.isPenalties() ? 'theoretical.rubric.penaltyLibrary' : 'theoretical.rubric.library',
  );
  /** The i18n key of the back's code about the sum of the weights. */
  protected readonly sumErrorKey = computed(() => `${ERRORS_KEY}.${this.kind()}_weights_sum`);
  /** The i18n key of the back's code about the whole text. */
  protected readonly textErrorKey = computed(() => `${ERRORS_KEY}.${this.kind()}_text_too_long`);

  protected readonly full = computed(() => this.criteria().length >= this.maxCriteria());

  private readonly sumHundredths = computed(() => weightsSumHundredths(this.criteria()));

  /** The shares every weight select offers: one per row, above 0, the same for each row. */
  private readonly weightValues = computed(() =>
    criterionWeightChoices({ rows: this.criteria().length, current: null }),
  );
  private readonly weightBaseOptions = computed(() => this.weightValues().map(weightOption));

  /**
   * Whether the weights add up as they should, compared in hundredths: exactly 100 for the
   * criteria, at most 100 for the penalties.
   */
  protected readonly sumIsValid = computed(() =>
    this.isPenalties()
      ? this.sumHundredths() <= FULL_WEIGHT_HUNDREDTHS
      : addsUpToFull(this.sumHundredths()),
  );

  /**
   * The colour of the sum: green while the criteria add up to 100, red otherwise. The penalties'
   * sum is always red: it is what they take off the question.
   */
  protected readonly sumTone = computed(() =>
    this.isPenalties() || !this.sumIsValid() ? 'danger' : 'success',
  );

  /** The weights go past 100, so the sum says how much is over instead of how much is missing. */
  protected readonly sumIsOver = computed(
    () => this.sumHundredths() > FULL_WEIGHT_HUNDREDTHS && !addsUpToFull(this.sumHundredths()),
  );

  /**
   * The sum on screen, with the separators of the active language. Criteria within the 0,05 the
   * back accepts read as 100: three rows of 33,33 show "100 / 100", not "99,99 / 100". The back
   * adds the rest to the heaviest criterion before grading, so 100 is what the AI receives.
   */
  protected readonly sumText = computed(() =>
    this.format(
      !this.isPenalties() && this.sumIsValid() ? FULL_WEIGHT_HUNDREDTHS : this.sumHundredths(),
    ),
  );

  /** How far the sum is from 100, in the same format. */
  protected readonly gapText = computed(() =>
    this.format(Math.abs(this.sumHundredths() - FULL_WEIGHT_HUNDREDTHS)),
  );

  protected readonly textLength = computed(() =>
    criteriaTextLength(this.criteria(), this.generalInstructions(), this.otherRows()),
  );

  /** The text total only matters near the limit: from 80% of it, and over it. */
  protected readonly showTotal = computed(() => this.textLength() >= this.maxText * 0.8);

  /**
   * Keys this editor made for rows the back has not saved yet: only those follow their name.
   * A value set from outside (a question loaded or saved) clears them, so its keys stay fixed.
   */
  private readonly draftKeys = new Set<string>();
  private lastWritten: EditorRow[] | null = null;

  constructor() {
    effect(() => {
      if (this.criteria() !== this.lastWritten) {
        this.draftKeys.clear();
      }
    });
  }

  /**
   * The message of one field of one row: the back's first, then the front's warning.
   * @param index the row, from 0 as the back counts
   * @param field the field of the row
   * @returns the message to show, or an empty string
   */
  protected rowError(index: number, field: CriterionField): string {
    const row = `criterion.${this.kind()}[${index}]`;
    const savedRef = this.isPenalties() ? 'saved_penalty_ref' : 'saved_criterion_ref';
    // The key and the library reference have no box of their own: they show under the name.
    const fromBack =
      this.errors()[`${row}.${field}`] ||
      (field === 'name' ? this.errors()[`${row}.key`] || this.errors()[`${row}.${savedRef}`] : '');
    if (fromBack) {
      return fromBack;
    }
    const criterion = this.criteria()[index];
    // A row with neither name nor rule is dropped on save, so its empty weight is not a mistake yet.
    const blank = criterion?.name.trim() === '' && criterion.description.trim() === '';
    const problem =
      criterion && !(field === 'weight' && blank)
        ? criterionProblem(criterion, field, this.kind())
        : null;
    return problem ? this.i18n.t(`${ERRORS_KEY}.${problem}`) : '';
  }

  /**
   * The library entry a row was copied from: a saved criterion or a saved penalty.
   * @param row the row
   * @returns its reference, or undefined when it was written here
   */
  protected rowRef(row: EditorRow): RubricRef | undefined {
    return this.isPenalties() ? row.savedPenaltyRef : row.savedCriterionRef;
  }

  private format(hundredths: number): string {
    return formatWeight(hundredths / 100, this.i18n.locale());
  }

  /** The weight as the select shows it: empty when it is not a number. */
  protected weightText(weight: number): string {
    return Number.isFinite(weight) ? String(weight) : '';
  }

  /**
   * The choices of one row's weight select: the even shares of the rows and the row's own weight
   * when the list does not have it (a share from an earlier split, or a value from the library).
   * @param weight the weight the row holds
   * @returns the options of the select, without 0 (a criterion weighs more than 0)
   */
  weightOptions(weight: number): GenericSelectOption[] {
    if (!Number.isFinite(weight) || this.weightValues().includes(roundCriterionWeight(weight))) {
      return this.weightBaseOptions();
    }
    return criterionWeightChoices({ rows: this.criteria().length, current: weight }).map(
      weightOption,
    );
  }

  /**
   * Adds a row (the first one when the list had none). A criterion starts with the weight still
   * missing to 100, or with the even share when that also adds up within the tolerance: after two
   * rows of 33,33 the third gets 33,33 too, not 33,34. A penalty starts with 10 %, or what is left
   * under 100 when that is less.
   */
  add(): void {
    const rows = this.criteria();
    if (rows.length >= this.maxCriteria()) {
      return;
    }
    const sum = weightsSumHundredths(rows);
    const remaining = Math.max(0, FULL_WEIGHT_HUNDREDTHS - sum) / 100;
    const weight = this.isPenalties()
      ? Math.min(NEW_PENALTY_WEIGHT, remaining)
      : this.newCriterionWeight(sum, rows.length + 1, remaining);
    this.write([...rows, { key: '', name: '', description: '', weight }]);
    this.focusAfterRender('.criterion-row:last-child input');
  }

  /**
   * The weight a new criterion starts with: the even share of the rows it completes when the
   * weights then add up within the tolerance, and what is missing to 100 otherwise.
   * @param sum what the current rows add up to, in hundredths
   * @param rows how many rows there will be with the new one
   * @param remaining what is missing to 100, in percent
   * @returns the weight of the new criterion
   */
  private newCriterionWeight(sum: number, rows: number, remaining: number): number {
    const even = evenCriterionWeight(rows);
    return remaining > 0 && addsUpToFull(sum + Math.round(even * 100)) ? even : remaining;
  }

  /** Gives every row an even share of 100 in hundredths; the last rows take the leftover hundredths. */
  splitEvenly(): void {
    const rows = this.criteria();
    if (rows.length === 0) {
      return;
    }
    const shares = splitCriterionWeights(rows.length);
    this.write(rows.map((row, i) => ({ ...row, weight: shares[i] })));
  }

  /**
   * Adds a criterion that comes from elsewhere, such as the course library (T-R4). Its key is kept
   * (the caller already made it unique) and the focus goes to its name.
   * @param criterion the new row
   * @returns false when the rubric already has the most criteria
   */
  append(criterion: EditorRow): boolean {
    const rows = this.criteria();
    if (rows.length >= this.maxCriteria()) {
      return false;
    }
    this.write([...rows, { ...criterion }]);
    this.focusAfterRender('.criterion-row:last-child input');
    return true;
  }

  /**
   * Removes one row; the focus goes to the add button so it is not lost.
   * @param index the row to remove
   */
  remove(index: number): void {
    const removed = this.criteria()[index];
    if (removed) {
      this.draftKeys.delete(removed.key);
    }
    this.write(this.criteria().filter((_, i) => i !== index));
    this.focusAfterRender('.add-criterion');
  }

  /**
   * The professor typed a name. A row made here takes its key from it; a saved row keeps its key.
   * @param index the row
   * @param name the new name
   */
  rename(index: number, name: string): void {
    const rows = this.criteria();
    const row = rows[index];
    if (!row) {
      return;
    }
    let key = row.key;
    if (key === '' || this.draftKeys.has(key)) {
      this.draftKeys.delete(key);
      const others = [
        ...rows.filter((_, i) => i !== index).map(each => each.key),
        ...this.otherRows().map(each => each.key),
      ];
      key = name.trim() === '' ? '' : criterionKey(name, others);
      if (key !== '') {
        this.draftKeys.add(key);
      }
    }
    this.patch(index, { name, key });
  }

  describe(index: number, description: string): void {
    this.patch(index, { description });
  }

  /**
   * The professor typed a weight. It is kept as typed, decimals included; an empty or unreadable
   * box is not a number, which the warning and the back both reject.
   * @param index the row
   * @param text what the box holds
   */
  weigh(index: number, text: string): void {
    const value = text.trim() === '' ? Number.NaN : Number(text.replace(',', '.'));
    this.patch(index, { weight: value });
  }

  private patch(index: number, change: Partial<EditorRow>): void {
    this.write(this.criteria().map((row, i) => (i === index ? { ...row, ...change } : row)));
  }

  private write(rows: EditorRow[]): void {
    this.lastWritten = rows;
    this.criteria.set(rows);
  }

  private focusAfterRender(selector: string): void {
    afterNextRender(() => this.host.nativeElement.querySelector<HTMLElement>(selector)?.focus(), {
      injector: this.injector,
    });
  }
}
