import {
  booleanAttribute,
  ChangeDetectionStrategy,
  Component,
  computed,
  inject,
  input,
  linkedSignal,
} from '@angular/core';

import { GenericCountdownTimer, GenericIcon, GenericProgress } from '@2026-p4-fe/ui';

import { I18nPort, TPipe } from '../../../../core/i18n';

/** Auction time, with an elapsed-time bar and a written urgency cue as well as its tone. */
@Component({
  selector: 'app-auction-countdown',
  imports: [GenericCountdownTimer, GenericIcon, GenericProgress, TPipe],
  template: `
    <div class="countdown" [attr.data-tone]="tone()" [attr.data-compact]="compact() ? '' : null">
      <div class="clock-row">
        <span class="label">{{ 'marketplace.professor.auctions.countdown' | t }}</span>
        <span class="time-value" aria-hidden="true">
          <generic-icon name="clock" [size]="compact() ? 16 : 24" />
          {{ displayTime() }}
        </span>
        <generic-countdown-timer
          class="tpi-sr-only"
          size="lg"
          [format]="remaining() >= 86400 ? 'compact' : 'clock'"
          [endsAt]="endsAt()"
          [label]="'marketplace.professor.auctions.countdown' | t"
          [expiredLabel]="'marketplace.professor.auctions.countdownEnded' | t"
          [pauseLabel]="'kit.countdown.pause' | t"
          [resumeLabel]="'kit.countdown.resume' | t"
          [dayUnit]="'marketplace.professor.time.dayUnit' | t"
          [hourUnit]="'marketplace.professor.time.hourUnit' | t"
          [minuteUnit]="'marketplace.professor.time.minuteUnit' | t"
          (tick)="remaining.set($event)"
        />
      </div>
      <generic-progress
        size="sm"
        [value]="elapsed()"
        [tone]="tone()"
        [ariaLabel]="'marketplace.professor.auctions.elapsed' | t"
      />
      <!-- Only the detail announces the phase: a grid of cards would talk over itself. -->
      <span
        class="phase"
        [attr.role]="compact() ? null : 'status'"
        [attr.aria-live]="compact() || phase() === 'ended' ? 'off' : 'polite'"
      >
        {{ 'marketplace.professor.auctions.urgency.' + phase() | t }}
      </span>
    </div>
  `,
  styleUrl: './auction-countdown.component.css',
  changeDetection: ChangeDetectionStrategy.OnPush,
})
export class AuctionCountdownComponent {
  private readonly i18n = inject(I18nPort);
  readonly endsAt = input.required<string>();
  readonly durationMinutes = input<number | null>(null);
  /**
   * One slim strip for the auction cards: time and phase on one line, the bar under them. The
   * full box (with its "Termina en" caption) stays for the auction detail.
   */
  readonly compact = input(false, { transform: booleanAttribute });
  readonly remaining = linkedSignal(() =>
    Math.max(0, Math.ceil((Date.parse(this.endsAt()) - Date.now()) / 1000)),
  );
  readonly displayTime = computed(() => {
    const seconds = this.remaining();
    const days = Math.floor(seconds / 86400);
    const hours = Math.floor(seconds / 3600) % 24;
    const minutes = Math.floor(seconds / 60) % 60;
    const pad = (value: number): string => String(value).padStart(2, '0');
    return days > 0
      ? `${days} ${this.i18n.t('marketplace.professor.time.dayUnit')} ${pad(hours)} ${this.i18n.t('marketplace.professor.time.hourUnit')} ${pad(minutes)} ${this.i18n.t('marketplace.professor.time.minuteUnit')}`
      : `${pad(hours)}:${pad(minutes)}:${pad(seconds % 60)}`;
  });
  readonly elapsed = computed(() => {
    const total = (this.durationMinutes() ?? 0) * 60;
    return total > 0 ? Math.max(0, Math.min(100, 100 * (1 - this.remaining() / total))) : 0;
  });
  readonly phase = computed(() =>
    this.remaining() === 0
      ? 'ended'
      : this.remaining() <= 3600 || this.elapsed() >= 90
        ? 'urgent'
        : this.remaining() <= 86400 || this.elapsed() >= 50
          ? 'warning'
          : 'calm',
  );
  readonly tone = computed(() =>
    this.phase() === 'urgent' || this.phase() === 'ended'
      ? 'danger'
      : this.phase() === 'warning'
        ? 'gold'
        : 'success',
  );
}
