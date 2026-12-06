import { ChangeDetectionStrategy, Component, computed, input, output } from '@angular/core';

import { GenericButton, GenericIcon } from '@2026-p4-fe/ui';

import { TPipe } from '../../../../../core/i18n';
import { AttemptReviewSessionStatus } from '../../../practical-challenges/data-access/attempt-review-package.models';

/**
 * Remaining life of the desktop review token, kept inside the delivery package disclosure above
 * the code. The extension button appears only when the last-minutes window is open; before that
 * the bar only counts down.
 */
@Component({
  selector: 'app-review-session-bar',
  imports: [GenericButton, GenericIcon, TPipe],
  templateUrl: './review-session-bar.component.html',
  styleUrl: './review-session-bar.component.css',
  changeDetection: ChangeDetectionStrategy.OnPush,
})
export class ReviewSessionBarComponent {
  /** Live desktop review status, or null while the web has none. */
  readonly status = input<AttemptReviewSessionStatus | null>(null);
  /** Current instant, refreshed by the page every second. */
  readonly now = input(Date.now());
  /** An extension is in flight: the button stays disabled. */
  readonly extending = input(false);

  /** The teacher asked for one more hour. */
  readonly extend = output<void>();

  protected readonly active = computed(() => {
    const status = this.status();
    return status !== null && status.active && status.expiresAt !== null && this.remainingMs() > 0;
  });

  protected readonly expiresAtMs = computed(() => {
    const expiresAt = this.status()?.expiresAt;
    return expiresAt === null || expiresAt === undefined ? Number.NaN : Date.parse(expiresAt);
  });

  protected readonly remainingMs = computed(() => {
    const expires = this.expiresAtMs();
    return Number.isNaN(expires) ? 0 : Math.max(0, expires - this.now());
  });

  /** Last minutes: the extension window is open. */
  protected readonly warning = computed(() => {
    const extendableAt = this.status()?.extendableAt;
    if (extendableAt === null || extendableAt === undefined) return false;
    const opensAt = Date.parse(extendableAt);
    return !Number.isNaN(opensAt) && this.now() >= opensAt;
  });

  protected readonly remainingLabel = computed(() => {
    const totalSeconds = Math.max(0, Math.ceil(this.remainingMs() / 1_000));
    const hours = Math.floor(totalSeconds / 3_600);
    const minutes = Math.floor((totalSeconds % 3_600) / 60);
    const seconds = totalSeconds % 60;
    if (hours > 0) return `${String(hours)} h ${String(minutes)} min`;
    if (minutes > 0) return `${String(minutes)} min ${String(seconds)} s`;
    return `${String(seconds)} s`;
  });

  protected readonly maxReached = computed(() => {
    const status = this.status();
    return (
      this.warning() &&
      status !== null &&
      !status.canExtend &&
      status.maxExpiresAt !== null &&
      this.remainingMs() > 0
    );
  });
}
