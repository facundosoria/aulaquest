import { ChangeDetectionStrategy, Component, computed, inject, input, output } from '@angular/core';

import { GenericItemIcon, GenericButton, GenericCallout } from '@2026-p4-fe/ui';

import { I18nPort, TPipe } from '../../../../core/i18n';
import { formatCoinAmount } from '../../data-access/coin-amount.format';
import { ContributionState } from '../../data-access/goal-contribution-submission.service';

const STATUS = 'marketplace.goals.student.contribute.status';

type CalloutTone = 'info' | 'success' | 'warning' | 'danger';

const TONES: Record<ContributionState['phase'], CalloutTone> = {
  sending: 'info',
  tracking: 'info',
  slow: 'warning',
  confirmed: 'success',
  rejected: 'danger',
  released: 'warning',
  failed: 'danger',
};

/**
 * Status of the student's last contribution (US-9481, Taiga #9569): in progress with the real
 * amount, confirmed, rejected by Accounting, slow, or failed with the reason. It lives in a
 * polite live region, so each change is announced.
 */
@Component({
  selector: 'app-goal-contribution-status',
  imports: [GenericItemIcon, GenericButton, GenericCallout, TPipe],
  // Focusable from code: the page moves the focus here when the status replaces the form.
  host: { tabindex: '-1' },
  template: `
    @let s = state();
    <generic-callout [tone]="tone()" [title]="titleKey() | t" [live]="true">
      @if (s.phase === 'failed') {
        <p>{{ s.message }}</p>
      } @else {
        <p>
          <generic-item-icon kind="coin" [size]="16" aria-hidden="true" />
          {{ bodyKey() | t: { amount: amountText(), requested: requestedText() } }}
        </p>
        @if (adjusted()) {
          <p>
            {{
              'marketplace.goals.student.contribute.status.adjusted'
                | t: { amount: amountText(), requested: requestedText() }
            }}
          </p>
        }
      }
      @if (s.phase !== 'sending' && s.phase !== 'tracking') {
        <div class="actions">
          <generic-button variant="ghost" size="sm" (click)="dismiss.emit()">
            {{ 'marketplace.goals.student.contribute.status.dismiss' | t }}
          </generic-button>
          @if (s.phase === 'failed' && s.retryable) {
            <generic-button variant="secondary" size="sm" (click)="retry.emit()">
              {{ 'marketplace.goals.student.contribute.status.retry' | t }}
            </generic-button>
          }
          @if (s.phase === 'slow') {
            <generic-button variant="secondary" size="sm" (click)="refresh.emit()">
              {{ 'marketplace.goals.student.contribute.status.refresh' | t }}
            </generic-button>
          }
        </div>
      }
    </generic-callout>
  `,
  styleUrl: './goal-contribution-status.component.css',
  changeDetection: ChangeDetectionStrategy.OnPush,
})
export class GoalContributionStatusComponent {
  private readonly i18n = inject(I18nPort);

  readonly state = input.required<ContributionState>();

  /** Sends the failed attempt again with the same idempotency key. */
  readonly retry = output<void>();
  /** Reloads the goal while the contribution is slow to confirm. */
  readonly refresh = output<void>();
  readonly dismiss = output<void>();

  readonly tone = computed(() => TONES[this.state().phase]);
  readonly titleKey = computed(() => `${STATUS}.${this.state().phase}Title`);
  readonly bodyKey = computed(() => `${STATUS}.${this.state().phase}`);
  /** Amount the student really contributes: the backend may lower the requested one (D13). */
  readonly amount = computed(() => this.state().effectiveAmount ?? this.state().requestedAmount);
  /** Both amounts grouped by thousands in the active language ("10.000"). */
  readonly amountText = computed(() => formatCoinAmount(this.i18n, this.amount()));
  readonly requestedText = computed(() =>
    formatCoinAmount(this.i18n, this.state().requestedAmount),
  );
  readonly adjusted = computed(() => {
    const s = this.state();
    return (
      s.effectiveAmount !== undefined &&
      s.effectiveAmount < s.requestedAmount &&
      (s.phase === 'tracking' || s.phase === 'slow' || s.phase === 'confirmed')
    );
  });
}
