import { ChangeDetectionStrategy, Component, computed, inject, input } from '@angular/core';

import { GenericIcon } from '@2026-p4-fe/ui';

import { I18nPort } from '../../../../core/i18n';
import { parseMarketDateTime } from '../../data-access/offer-publication';

const SECOND = 1_000;
const MINUTE = 60 * SECOND;
const HOUR = 60 * MINUTE;
const DAY = 24 * HOUR;

/** Under this much time left the countdown turns critical. */
export const COUNTDOWN_CRITICAL_BELOW_MS = HOUR;

export interface CountdownParts {
  readonly days: number;
  readonly hours: number;
  readonly minutes: number;
  readonly seconds: number;
}

/** Splits the time left (never negative) into days, hours, minutes and seconds. */
export function countdownParts(remainingMs: number): CountdownParts {
  const left = Math.max(0, remainingMs);
  return {
    days: Math.floor(left / DAY),
    hours: Math.floor((left % DAY) / HOUR),
    minutes: Math.floor((left % HOUR) / MINUTE),
    seconds: Math.floor((left % MINUTE) / SECOND),
  };
}

const two = (value: number): string => String(value).padStart(2, '0');

/** `2 d 03 h 15 min` from a day on, `05:42:09` below it. */
export function countdownText(
  parts: CountdownParts,
  units: { day: string; hour: string; minute: string },
): string {
  return parts.days > 0
    ? `${parts.days} ${units.day} ${two(parts.hours)} ${units.hour} ${two(parts.minutes)} ${units.minute}`
    : `${two(parts.hours)}:${two(parts.minutes)}:${two(parts.seconds)}`;
}

/**
 * Time left until `end`, in a bordered box. The parent supplies `now`, so a screen with many
 * countdowns keeps a single clock; the box turns critical in the last hour. A screen reader hears
 * the whole sentence once from the timer, never the ticks (`aria-live="off"`).
 */
@Component({
  selector: 'app-countdown',
  imports: [GenericIcon],
  host: { '[attr.data-critical]': "critical() ? '' : null", '[attr.data-size]': 'size()' },
  template: `
    <span class="box">
      <generic-icon name="clock" [size]="size() === 'lg' ? 22 : 18" aria-hidden="true" />
      <span class="time tpi-num" role="timer" aria-live="off" [attr.aria-label]="spoken()">
        {{ text() }}
      </span>
    </span>
  `,
  styleUrl: './countdown.component.css',
  changeDetection: ChangeDetectionStrategy.OnPush,
})
export class CountdownComponent {
  private readonly i18n = inject(I18nPort);

  /** ISO instant the countdown ends at. */
  readonly end = input.required<string>();
  /** Current instant in epoch milliseconds. */
  readonly now = input.required<number>();
  readonly size = input<'md' | 'lg'>('md');

  private readonly remaining = computed(
    // tpi-market sends zoneless UTC: `Date.parse` would read it in the browser's zone.
    () => (parseMarketDateTime(this.end())?.getTime() ?? Number.NaN) - this.now(),
  );
  private readonly parts = computed(() => countdownParts(this.remaining()));

  protected readonly critical = computed(() => this.remaining() < COUNTDOWN_CRITICAL_BELOW_MS);

  protected readonly text = computed(() => {
    this.i18n.lang();
    return countdownText(this.parts(), {
      day: this.i18n.t('marketplace.professor.time.dayUnit'),
      hour: this.i18n.t('marketplace.professor.time.hourUnit'),
      minute: this.i18n.t('marketplace.professor.time.minuteUnit'),
    });
  });

  protected readonly spoken = computed(() => {
    this.i18n.lang();
    const { days, hours, minutes, seconds } = this.parts();
    return days > 0
      ? this.i18n.t('marketplace.studentAuctions.countdownSpokenDays', {
          days,
          hours,
          minutes,
        })
      : this.i18n.t('marketplace.studentAuctions.countdownSpokenClock', {
          hours,
          minutes,
          seconds,
        });
  });
}
