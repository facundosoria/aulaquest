import {
  booleanAttribute,
  ChangeDetectionStrategy,
  Component,
  computed,
  input,
  output,
} from '@angular/core';

import {
  GenericButton,
  GenericButtonStyle,
  GenericIcon,
  GenericInput,
  GenericSlider,
  GenericTextarea,
} from '@2026-p4-fe/ui';

import { TPipe } from '../../../../core/i18n';
import { HelpHintComponent } from '../../../../core/ui/help-hint/help-hint.component';
import { PlanTotalComponent } from '../../../challenges/practical-challenges/ui/plan-total/plan-total.component';
import { Criterion, WEIGHT_TOTAL } from '../../data-access/authoring-criteria';
import { AUTHORING_LIMITS } from '../../data-access/rubric-authoring.models';
import { CALIBRATION_HELP } from '../../help-topics';

/** One change the teacher makes to a criterion. */
export interface CriterionEdit {
  index: number;
  field: keyof Criterion;
  value: string | number;
}

/**
 * The criteria of the rubric, master and detail: the list with the total of the weights on the
 * left, the chosen criterion on the right. Undo goes back to the last change, never past the
 * starting point (blank or the template). With `fixed` (the admin's institutional template) the
 * criteria cannot be added, removed nor renamed: only their description and weight change.
 */
@Component({
  selector: 'app-criteria-editor',
  imports: [
    GenericButton,
    GenericButtonStyle,
    GenericIcon,
    GenericInput,
    GenericSlider,
    GenericTextarea,
    HelpHintComponent,
    PlanTotalComponent,
    TPipe,
  ],
  templateUrl: './criteria-editor.component.html',
  styleUrl: './criteria-editor.component.css',
  changeDetection: ChangeDetectionStrategy.OnPush,
  host: { '(keydown)': 'onKeydown($event)' },
})
export class CriteriaEditorComponent {
  readonly criteria = input.required<readonly Criterion[]>();
  readonly selected = input(0);
  readonly total = input.required<number>();
  readonly canUndo = input(false);
  /** Name of the undo button, already translated ("Deshacer: quitar «Claridad»"). */
  readonly undoTitle = input('');
  readonly disabled = input(false);
  /** A fixed set of criteria: no add, remove, rename nor undo. */
  readonly fixed = input(false, { transform: booleanAttribute });
  /** The description is shown but not edited: only the weights change (adjusting scores). */
  readonly lockDescription = input(false, { transform: booleanAttribute });
  /** Step of the exact weight field: 0.01 for the teacher, 1 for whole weights. */
  readonly weightStep = input(0.01);
  /** Shortest description accepted; 0 when the description is optional. */
  readonly descriptionMin = input<number>(AUTHORING_LIMITS.descriptionMin);
  /** Which criteria need a fix, when the host knows better than name and description. */
  readonly flagged = input<readonly boolean[] | null>(null);
  /** Error of the weight of the criterion on display, already translated. */
  readonly weightError = input('');

  readonly selectCriterion = output<number>();
  readonly edit = output<CriterionEdit>();
  readonly add = output<void>();
  readonly remove = output<number>();
  readonly adjust = output<void>();
  readonly undo = output<void>();

  protected readonly help = CALIBRATION_HELP;
  protected readonly limits = AUTHORING_LIMITS;
  protected readonly current = computed(
    () => this.criteria()[Math.min(this.selected(), this.criteria().length - 1)],
  );
  protected readonly index = computed(() => Math.min(this.selected(), this.criteria().length - 1));
  protected readonly full = computed(() => this.criteria().length >= AUTHORING_LIMITS.maxCriteria);
  protected readonly single = computed(
    () => this.criteria().length <= AUTHORING_LIMITS.minCriteria,
  );
  protected readonly short = computed(() => this.isShort(this.current()));
  protected readonly maxWeight = WEIGHT_TOTAL;

  /** @returns whether the criterion at `index` has something to fix */
  protected hasIssues(item: Criterion, index: number): boolean {
    const flagged = this.flagged();
    return flagged ? !!flagged[index] : !item.name.trim() || this.isShort(item);
  }

  private isShort(item: Criterion): boolean {
    return item.description.trim().length < this.descriptionMin();
  }

  protected change(field: keyof Criterion, value: string | number): void {
    this.edit.emit({ index: this.index(), field, value });
  }

  protected typedWeight(text: string): void {
    const value = Number(text);
    if (text.trim() !== '' && Number.isFinite(value)) this.change('weight', value);
  }

  /** Ctrl+Z / Cmd+Z undoes the last change outside text fields (they keep their own undo). */
  protected onKeydown(event: KeyboardEvent): void {
    const target = event.target as HTMLElement | null;
    const typing = !!target && /^(INPUT|TEXTAREA|SELECT)$/.test(target.tagName);
    if ((event.ctrlKey || event.metaKey) && event.key.toLowerCase() === 'z' && !typing) {
      if (!this.canUndo()) return;
      event.preventDefault();
      this.undo.emit();
    }
  }
}
