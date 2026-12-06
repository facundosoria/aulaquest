import { ChangeDetectionStrategy, Component, computed, inject, input, output } from '@angular/core';
import {
  GenericButton,
  GenericButtonStyle,
  GenericCallout,
  GenericIcon,
  GenericIconButton,
  GenericInput,
  GenericProgress,
  GenericSegmented,
  GenericSelect,
  GenericSelectOption,
  GenericTextarea,
} from '@2026-p4-fe/ui';
import { CLOZE_BLANK, CLOZE_BLANK_TYPES } from '../../data-access/theory-bank.models';
import {
  formatWeightShare,
  isNearTotal,
  roundWeight,
  weightChoices,
} from '../../data-access/weight-choices';
import type { ClozeBlankDraft } from './theory-item-form.component';
import { QuestionTypeIconComponent } from '../question-type-icon/question-type-icon.component';

import { I18nPort, TPipe } from '../../../../../core/i18n';
import { HelpHintComponent } from '../../../../../core/ui/help-hint/help-hint.component';
/** A points value as a select option: the stored number is the value, the number is the label. */
const pointOption = (value: number, locale: string): GenericSelectOption => ({
  value: String(value),
  label: formatWeightShare(value, locale),
});

/** Cloze editor view; draft mutations and request construction remain in the form. */
@Component({
  selector: 'app-theory-cloze-editor',
  imports: [
    GenericButton,
    GenericButtonStyle,
    GenericCallout,
    GenericIcon,
    GenericIconButton,
    GenericInput,
    GenericProgress,
    GenericSegmented,
    GenericSelect,
    GenericTextarea,
    HelpHintComponent,
    QuestionTypeIconComponent,
    TPipe,
  ],
  templateUrl: './theory-cloze-editor.component.html',
  styleUrls: ['./editor-shared.css', './theory-cloze-editor.component.css'],
  changeDetection: ChangeDetectionStrategy.OnPush,
})
export class TheoryClozeEditorComponent {
  readonly text = input.required<string>();
  readonly blanks = input.required<readonly ClozeBlankDraft[]>();
  readonly typeOptions = input.required<GenericSelectOption[]>();
  readonly pointsSum = input.required<number>();
  readonly totalPoints = input.required<number>();
  readonly errors = input.required<Readonly<Record<string, string>>>();
  readonly blankErrors = input.required<readonly string[]>();
  readonly textChanged = output<string>();
  readonly splitPoints = output<void>();
  readonly blankChanged = output<{ index: number; patch: Partial<ClozeBlankDraft> }>();
  readonly correctOptionSet = output<{ blankIndex: number; optionIndex: number }>();
  readonly optionChanged = output<{ blankIndex: number; optionIndex: number; value: string }>();
  readonly optionAdded = output<number>();
  readonly optionRemoved = output<{ blankIndex: number; optionIndex: number }>();
  readonly answerChanged = output<{ blankIndex: number; answerIndex: number; value: string }>();
  readonly answerAdded = output<number>();
  readonly answerRemoved = output<{ blankIndex: number; answerIndex: number }>();
  private readonly i18n = inject(I18nPort);

  /** Adds a gap marker at the end of the text; the form makes one more gap for it. */
  insertMarker(): void {
    const current = this.text();
    const spaced = current === '' || current.endsWith(' ');
    this.textChanged.emit(`${current}${spaced ? '' : ' '}${CLOZE_BLANK} `);
  }

  /** The values a blank's points select offers: even shares of the blanks, above 0, the same for each blank. */
  private readonly pointValues = computed(() =>
    weightChoices({ allowNegative: false, current: null }).filter(value => value > 0),
  );
  private readonly pointBaseOptions = computed(() =>
    this.pointValues().map(value => pointOption(value, this.i18n.locale())),
  );

  /**
   * The choices of one blank's points select: the shared list, plus the blank's own points when
   * the list does not have them (a share from an earlier split, or a typed value).
   * @param blank the blank whose points the select shows
   * @returns the options of the select
   */
  pointsOptions(blank: ClozeBlankDraft): GenericSelectOption[] {
    const current = Number(blank.points);
    if (blank.points.trim() === '' || !Number.isFinite(current) || current <= 0) {
      return this.pointBaseOptions();
    }
    if (this.pointValues().includes(roundWeight(current))) return this.pointBaseOptions();
    return weightChoices({ allowNegative: false, current })
      .filter(value => value > 0)
      .map(value => pointOption(value, this.i18n.locale()));
  }

  /** Green once the gaps add up to the total, red past it, gold while some are missing. */
  pointsTone(): 'success' | 'gold' | 'danger' {
    if (isNearTotal(this.pointsSum(), this.totalPoints())) return 'success';
    return this.pointsSum() > this.totalPoints() ? 'danger' : 'gold';
  }

  error(field: string): string {
    return this.errors()[field] ?? '';
  }

  blankError(index: number): string {
    return this.blankErrors()[index] ?? '';
  }

  typeChanged(index: number, type: string): void {
    const selectedType = CLOZE_BLANK_TYPES.find(candidate => candidate === type);
    if (selectedType) {
      this.blankChanged.emit({ index, patch: { type: selectedType } });
    }
  }
}
