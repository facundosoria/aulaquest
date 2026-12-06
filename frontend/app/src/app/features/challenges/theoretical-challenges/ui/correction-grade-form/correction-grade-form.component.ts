import { ChangeDetectionStrategy, Component, input, output } from '@angular/core';
import { GenericButton, GenericIcon, GenericInput, GenericTextarea } from '@2026-p4-fe/ui';

import { TPipe } from '../../../../../core/i18n';

let nextFormId = 0;

/**
 * The form that settles the grade of one open answer (HU36, HU34, HU121): the reason when it changes a
 * settled grade, the feedback for the student, the grade with its maximum, and the button. Enter in the grade field settles too.
 *
 * Presentational (AGENTS.md §2): it keeps no state. The page owns what is typed and the errors, and
 * receives every change and the decision to settle through the outputs.
 */
@Component({
  selector: 'app-correction-grade-form',
  imports: [GenericButton, GenericIcon, GenericInput, GenericTextarea, TPipe],
  templateUrl: './correction-grade-form.component.html',
  styleUrl: './correction-grade-form.component.css',
  changeDetection: ChangeDetectionStrategy.OnPush,
})
export class CorrectionGradeFormComponent {
  /** Id of the hidden hint that says Enter settles, unique per form. */
  protected readonly hintId = `correction-grade-hint-${nextFormId++}`;

  /** The answer's maximum, in the content's scale ("40,00"). */
  readonly max = input.required<string>();
  /** The answer already has a grade: changing it needs a reason (HU34). */
  readonly settled = input(false);
  readonly grade = input('');
  readonly gradeError = input('');
  readonly feedback = input('');
  readonly maxFeedbackLength = input.required<number>();
  readonly reason = input('');
  readonly reasonError = input('');
  /** This answer's grade is on its way. */
  readonly saving = input(false);
  /** Some grade is on its way: nothing else can be settled meanwhile. */
  readonly busy = input(false);
  /** Whether the person may settle (`correctTheoreticalAnswers` and a writer of the course); read-only roles do not see the button. */
  readonly canSettle = input(true);
  /** Whether the audited history of the answer can be opened (HU34). */
  readonly historyAvailable = input(false);
  /** Translation key naming the commitment and whether another answer follows it. */
  readonly submitLabel = input('manualCorrection.settle');

  readonly gradeChange = output<string>();
  readonly feedbackChange = output<string>();
  readonly reasonChange = output<string>();
  readonly settle = output<void>();
  readonly historyRequested = output<void>();

  /** Enter in the grade field submits its form: it settles, like the button, unless a grade is on its way. */
  protected settleFromKeyboard(event: Event): void {
    event.preventDefault();
    if (!this.busy()) {
      this.settle.emit();
    }
  }
}
