import { ChangeDetectionStrategy, Component, computed, inject, input } from '@angular/core';

import { GenericBadge } from '@2026-p4-fe/ui';

import { I18nPort } from '../../../../../core/i18n';
import { AttemptStatus } from '../../data-access/practical-challenges.models';

/**
 * Presentational badge that renders the status of a practical attempt.
 */
@Component({
  selector: 'app-attempt-status-badge',
  imports: [GenericBadge],
  template: `
    <generic-badge [tone]="badgeTone()" appearance="outline" size="sm">
      {{ label() }}
    </generic-badge>
  `,
  changeDetection: ChangeDetectionStrategy.OnPush,
})
export class AttemptStatusBadgeComponent {
  private readonly i18n = inject(I18nPort);

  /**
   * Status of the attempt being presented.
   */
  readonly status = input.required<AttemptStatus>();

  /**
   * Human-readable label for the status.
   */
  readonly label = computed(() => {
    this.i18n.lang();
    const key = `practicalUi.attemptStatus.${this.status()}`;
    return this.i18n.has(key) ? this.i18n.t(key) : this.status();
  });

  /**
   * Institutional badge tone for the attempt status.
   */
  readonly badgeTone = computed<'success' | 'neutral'>(() =>
    this.status() === AttemptStatus.Submitted ? 'success' : 'neutral',
  );
}
