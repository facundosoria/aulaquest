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
  output,
  untracked,
  viewChild,
} from '@angular/core';
import {
  GenericButton,
  GenericCallout,
  GenericCheckbox,
  GenericIcon,
  GenericButtonStyle,
  GenericIconButton,
  GenericInput,
  GenericProgress,
  GenericSegmented,
  GenericSelect,
  GenericSelectOption,
} from '@2026-p4-fe/ui';
import { MultipleChoiceScoringMode } from '../../data-access/theory-bank.models';
import { formatWeightShare, roundWeight, weightChoices } from '../../data-access/weight-choices';
import type { McKind } from './theory-item-form.component';

import { I18nPort, TPipe } from '../../../../../core/i18n';
import { HelpHintComponent } from '../../../../../core/ui/help-hint/help-hint.component';
/** What the right options of a weighted question add up to. */
const FULL_WEIGHT = 100;

let nextLegendId = 0;

/** Multiple-choice editor view; scoring state and validation stay in the form. */
@Component({
  selector: 'app-theory-choice-editor',
  imports: [
    GenericButton,
    GenericCallout,
    GenericCheckbox,
    GenericIcon,
    GenericButtonStyle,
    GenericIconButton,
    GenericInput,
    GenericProgress,
    GenericSegmented,
    GenericSelect,
    HelpHintComponent,
    TPipe,
  ],
  templateUrl: './theory-choice-editor.component.html',
  styleUrls: ['./editor-shared.css', './theory-choice-editor.component.css'],
  changeDetection: ChangeDetectionStrategy.OnPush,
})
export class TheoryChoiceEditorComponent {
  /** Names the answers group by its heading. */
  protected readonly legendId = `choice-answers-legend-${nextLegendId++}`;

  readonly options = input.required<readonly string[]>();
  /** Client-only row ids of `options`, same order; they keep each input on its own row. */
  readonly optionIds = input.required<readonly string[]>();
  readonly mode = input.required<MultipleChoiceScoringMode>();
  /** One correct, several correct, or weights: what the select shows. */
  readonly kind = input.required<string>();
  readonly modeOptions = input.required<GenericSelectOption[]>();
  readonly modeHelp = input.required<string>();
  /** With several correct answers, whether each right option earns its share. */
  readonly partial = input.required<boolean>();
  readonly usesWeights = input.required<boolean>();
  readonly multipleAnswers = input.required<boolean>();
  readonly positiveWeightsSum = input.required<number>();
  readonly negativeWeightsSum = input.required<number>();
  readonly invalidWeightRange = input.required<boolean>();
  readonly weightsValid = input.required<boolean>();
  readonly weights = input.required<readonly number[]>();
  readonly correctIndexes = input.required<readonly number[]>();
  readonly correctIndex = input.required<number>();
  readonly errors = input.required<Readonly<Record<string, string>>>();
  readonly kindChanged = output<McKind>();
  readonly partialChanged = output<boolean>();
  readonly splitWeights = output<void>();
  readonly correctToggled = output<number>();
  readonly optionChanged = output<{ index: number; value: string }>();
  readonly weightChanged = output<{ index: number; value: number }>();
  readonly optionRemoved = output<number>();
  readonly optionAdded = output<void>();

  /** A share for the screen, at most two decimals in the active locale (the saved weight keeps five). */
  protected formatShare(value: number): string {
    return formatWeightShare(value, this.i18n.locale());
  }

  /** The values every weight select offers: the fixed Moodle list, the same for each row. */
  private readonly weightValues = computed(() =>
    weightChoices({ allowNegative: true, current: null }),
  );
  private readonly weightBaseOptions = computed(() => {
    this.i18n.lang();
    return this.weightValues().map(value => this.weightSelectOption(value));
  });

  private readonly i18n = inject(I18nPort);
  private readonly injector = inject(Injector);
  private readonly optionsList = viewChild<ElementRef<HTMLElement>>('optionsList');
  private readonly addOption = viewChild<ElementRef<HTMLElement>>('addOption');

  constructor() {
    // HU122: a new option is written right away; the column scrolls to show it and the add row.
    let previous = 0;
    effect(() => {
      const count = this.options().length;
      const grew = previous > 0 && count > previous;
      previous = count;
      if (!grew) return;
      untracked(() =>
        afterNextRender(
          () => {
            const inputs = this.optionsList()?.nativeElement.querySelectorAll<HTMLInputElement>(
              '.option-input-wrapper input',
            );
            const last = inputs?.[inputs.length - 1];
            last?.focus({ preventScroll: true });
            this.addOption()?.nativeElement.scrollIntoView({ block: 'nearest' });
          },
          { injector: this.injector },
        ),
      );
    });
  }

  /** Green once the right options add up to 100 %, red past it or with a wrong weight. */
  weightsTone(): 'success' | 'gold' | 'danger' {
    if (this.weightsValid()) return 'success';
    return this.invalidWeightRange() || this.positiveWeightsSum() > FULL_WEIGHT ? 'danger' : 'gold';
  }

  onKindChange(value: string): void {
    if (value === 'SINGLE' || value === 'MULTIPLE' || value === 'WEIGHTED') {
      this.kindChanged.emit(value);
    }
  }

  error(field: string): string {
    return this.errors()[field] ?? '';
  }

  isCorrect(index: number): boolean {
    switch (this.mode()) {
      case 'SINGLE':
        return this.correctIndex() === index;
      case 'WEIGHTED':
        return (this.weights()[index] ?? 0) > 0;
      default:
        return this.correctIndexes().includes(index);
    }
  }

  weight(index: number): string {
    return (this.weights()[index] ?? 0).toString();
  }

  /**
   * The choices of one row's weight select: the shared list, plus the row's own weight when the
   * list does not have it (a placeholder, or a share from an earlier split).
   * @param index the option, zero-based
   * @returns the options of the select
   */
  weightOptions(index: number): GenericSelectOption[] {
    const current = this.weights()[index] ?? 0;
    if (this.weightValues().includes(roundWeight(current))) return this.weightBaseOptions();
    return weightChoices({
      allowNegative: true,
      current,
    }).map(value => this.weightSelectOption(value));
  }

  /**
   * A weight as a select option: the stored number is the value, the number with its unit the
   * label; zero reads "Ninguno" instead of "0 %".
   * @param value the weight in percent
   * @returns the option
   */
  private weightSelectOption(value: number): GenericSelectOption {
    return {
      value: String(value),
      label: value === 0 ? this.i18n.t('theoryForm.weightNone') : `${this.formatShare(value)} %`,
    };
  }
}
