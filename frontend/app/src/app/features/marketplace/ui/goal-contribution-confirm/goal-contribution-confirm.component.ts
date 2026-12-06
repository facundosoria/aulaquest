import {
  ChangeDetectionStrategy,
  Component,
  computed,
  inject,
  input,
  model,
  output,
} from '@angular/core';

import { GenericItemIcon, GenericConfirmModal } from '@2026-p4-fe/ui';

import { I18nPort, TPipe } from '../../../../core/i18n';
import { RegionalFormatService } from '../../../../core/format';
import { formatCoinAmount } from '../../data-access/coin-amount.format';
import { GoalStudentView } from '../../data-access/course-goals-student.models';
import { formatGoalDate } from '../../data-access/goal-student-display';

/**
 * Mandatory confirmation before contributing to a collective goal (D7, US-9481, Taiga #9568).
 * It states the amount, that the student may end up paying less, that a forfeit goal loses the
 * coins if it fails before closing, and that contributions cannot be withdrawn. It is an
 * `alertdialog`: focus starts inside, Esc cancels and focus returns to the trigger.
 */
@Component({
  selector: 'app-goal-contribution-confirm',
  imports: [GenericItemIcon, GenericConfirmModal, TPipe],
  template: `
    <generic-confirm-modal
      [(open)]="open"
      [title]="'marketplace.goals.student.contribute.confirm.title' | t"
      [confirmLabel]="
        'marketplace.goals.student.contribute.confirm.accept' | t: { amount: amountText() }
      "
      [cancelLabel]="'marketplace.goals.student.contribute.confirm.cancel' | t"
      [destructive]="isForfeit()"
      [confirmDisabled]="busy()"
      (confirmed)="confirmed.emit(amount())"
      (cancelled)="cancelled.emit()"
    >
      <ul class="terms">
        <li>
          <generic-item-icon kind="coin" [size]="16" aria-hidden="true" />
          {{ 'marketplace.goals.student.contribute.confirm.amount' | t: { amount: amountText() } }}
        </li>
        @if (isForfeit()) {
          <li class="forfeit">
            {{ 'marketplace.goals.student.contribute.confirm.forfeit' | t: { date: closesAt() } }}
          </li>
        }
        <li>
          <generic-item-icon kind="coin" [size]="16" aria-hidden="true" />
          {{ 'marketplace.goals.student.contribute.confirm.noWithdraw' | t }}
        </li>
      </ul>
    </generic-confirm-modal>
  `,
  styleUrl: './goal-contribution-confirm.component.css',
  changeDetection: ChangeDetectionStrategy.OnPush,
})
export class GoalContributionConfirmComponent {
  private readonly i18n = inject(I18nPort);
  private readonly format = inject(RegionalFormatService);

  readonly open = model(false);
  readonly goal = input.required<GoalStudentView>();
  /** Amount the student asked to contribute (the backend may still lower it, D13). */
  readonly amount = input.required<number>();
  /** True while a contribution is already being sent, disabling repeated confirmations. */
  readonly busy = input(false);

  /** The student accepted every term: the page may send the contribution. */
  readonly confirmed = output<number>();
  readonly cancelled = output<void>();

  /** A forfeit goal is the risky case: the safe Cancel button takes the initial focus. */
  readonly isForfeit = computed(() => this.goal().onFailure === 'FORFEIT');

  /** The amount grouped by thousands in the active language ("10.000"). */
  readonly amountText = computed(() => formatCoinAmount(this.i18n, this.amount()));

  readonly closesAt = computed(() => {
    this.i18n.lang();
    return formatGoalDate(this.goal().closesAt, this.format);
  });
}
