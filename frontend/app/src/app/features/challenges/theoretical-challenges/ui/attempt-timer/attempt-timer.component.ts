import { NgTemplateOutlet } from '@angular/common';
import {
  ChangeDetectionStrategy,
  Component,
  computed,
  effect,
  input,
  output,
  signal,
  untracked,
} from '@angular/core';

import { GenericBadge, GenericIcon } from '@2026-p4-fe/ui';

import { TPipe } from '../../../../../core/i18n';

/** From here on (5 minutes) the timer turns amber. */
export const TIMER_WARNING_MS = 5 * 60_000;

/** From here on (1 minute) the timer turns red. */
export const TIMER_DANGER_MS = 60_000;

/** How the timer looks: no limit, plenty of time, little time, very little time. */
export type TimerTone = 'none' | 'calm' | 'warning' | 'danger';

/**
 * Formats what is left as `m:ss`, or `h:mm:ss` from one hour on.
 * @param ms what is left, in milliseconds; below 0 counts as 0
 * @returns the time as the timer shows it
 */
export const formatRemaining = (ms: number): string => {
  const total = Math.max(0, Math.ceil(ms / 1000));
  const hours = Math.floor(total / 3600);
  const minutes = Math.floor((total % 3600) / 60);
  const seconds = String(total % 60).padStart(2, '0');
  return hours > 0
    ? `${hours}:${String(minutes).padStart(2, '0')}:${seconds}`
    : `${minutes}:${seconds}`;
};

/**
 * The countdown of the student's attempt. It counts against the backend's deadline and the
 * backend's clock, not the computer's: the difference between both clocks is taken when the
 * view arrives, so a wrong clock or a reload (F5) does not move the deadline.
 *
 * Without a deadline it says the attempt has no time limit. It turns amber at 5 minutes and
 * red at 1, announces both moments to screen readers, and emits `expired` once at 0.
 * Presentational: the page decides what to do when the time is up.
 */
@Component({
  selector: 'app-attempt-timer',
  imports: [TPipe, GenericBadge, GenericIcon, NgTemplateOutlet],
  host: { '[attr.data-tone]': 'tone()' },
  template: `
    <ng-template #face>
      @if (closesAt()) {
        <span
          class="timer"
          role="timer"
          [attr.aria-label]="'theoretical.attempt.timer.aria' | t: { time: label() }"
        >
          <generic-icon class="icon" name="clock" [size]="18" />
          <span class="caption" aria-hidden="true">
            {{ 'theoretical.attempt.timer.label' | t }}
          </span>
          <span class="time" aria-hidden="true">{{ label() }}</span>
        </span>
      } @else {
        <span class="timer">
          <generic-icon class="icon" name="clock" [size]="18" />
          <span class="caption">{{ 'theoretical.attempt.timer.noLimit' | t }}</span>
        </span>
      }
    </ng-template>
    <!-- The kit's outline badge: a bordered rectangle with no fill, like the other statuses. -->
    @if (themed()) {
      <!-- Over the arcade scene: a plate of the world's colors, not the kit's badge. -->
      <span class="clock">
        <ng-container [ngTemplateOutlet]="face" />
      </span>
    } @else {
      <generic-badge [tone]="badgeTone()" appearance="outline">
        <ng-container [ngTemplateOutlet]="face" />
      </generic-badge>
    }
    @if (pastDeadline()) {
      <p class="past-deadline" role="status">{{ 'theoretical.attempt.timer.pastDeadline' | t }}</p>
    }
    <!-- Only the thresholds are announced: reading every second aloud would drown the quiz. -->
    <span class="visually-hidden" aria-live="polite">
      @switch (announcement()) {
        @case ('five') {
          {{ 'theoretical.attempt.timer.fiveMinutes' | t }}
        }
        @case ('one') {
          {{ 'theoretical.attempt.timer.oneMinute' | t }}
        }
        @case ('expired') {
          {{ 'theoretical.attempt.timer.expired' | t }}
        }
        @case ('pastDeadline') {
          {{ 'theoretical.attempt.timer.pastDeadline' | t }}
        }
      }
    </span>
  `,
  styleUrls: ['./attempt-timer.component.css'],
  changeDetection: ChangeDetectionStrategy.OnPush,
})
export class AttemptTimerComponent {
  /** When the attempt closes, as the backend sends it (ISO-8601 UTC); null when it has no limit. */
  readonly closesAt = input<string | null>(null);

  /** The backend's clock when it sent the view (ISO-8601 UTC); null uses the computer's. */
  readonly serverTime = input<string | null>(null);

  /**
   * The computer's clock (epoch ms) when the view with `serverTime` arrived. The page passes it so a
   * timer created later (when the mode changes) still knows how old `serverTime` is; null takes the
   * moment the timer appears.
   */
  readonly receivedAt = input<number | null>(null);

  /** Draws the clock in the colors of the arcade scene instead of the kit's badge. */
  readonly themed = input(false);

  /** Stops the count, once the attempt was submitted. */
  readonly stopped = input(false);

  /** The time is up. Emitted once per deadline. */
  readonly expired = output<void>();

  /** The computer's clock, ticking every second. */
  private readonly now = signal(Date.now());

  /**
   * How far the backend's clock is from the computer's, taken when the view arrived: the count
   * goes on with the computer's clock plus this difference.
   */
  private readonly offset = computed(() => {
    const server = this.serverTime();
    const parsed = server ? Date.parse(server) : Number.NaN;
    const receivedAt = this.receivedAt();
    return Number.isNaN(parsed) ? 0 : parsed - (receivedAt ?? untracked(() => Date.now()));
  });

  /** What is left, in milliseconds; null without a deadline. */
  readonly remaining = computed(() => {
    const closesAt = this.closesAt();
    const deadline = closesAt ? Date.parse(closesAt) : Number.NaN;
    return Number.isNaN(deadline) ? null : Math.max(0, deadline - (this.now() + this.offset()));
  });

  /** The time as it shows, such as `14:05`. */
  readonly label = computed(() => formatRemaining(this.remaining() ?? 0));

  /** How the timer looks for what is left. */
  readonly tone = computed<TimerTone>(() => {
    const remaining = this.remaining();
    if (remaining === null) return 'none';
    if (remaining <= TIMER_DANGER_MS) return 'danger';
    return remaining <= TIMER_WARNING_MS ? 'warning' : 'calm';
  });

  /** The kit tone of the badge for what is left. */
  readonly badgeTone = computed(() => {
    const tone = this.tone();
    if (tone === 'danger') return 'danger';
    if (tone === 'warning') return 'gold';
    return tone === 'none' ? 'neutral' : 'primary';
  });

  /** What screen readers hear: only once each threshold is crossed. */
  readonly announcement = computed<'five' | 'one' | 'expired' | 'pastDeadline' | null>(() => {
    const remaining = this.remaining();
    if (remaining === null || this.stopped()) return null;
    if (remaining === 0) return this.pastDeadline() ? 'pastDeadline' : 'expired';
    if (remaining <= TIMER_DANGER_MS) return 'one';
    return remaining <= TIMER_WARNING_MS ? 'five' : null;
  });

  /**
   * Whether the attempt was opened already past its deadline: nothing is submitted for the
   * student, so the timer says it is up to them to hand in.
   */
  readonly pastDeadline = computed(
    () => this.remaining() === 0 && !this.stopped() && this.closesAt() !== this.runningFor(),
  );

  /** Whether there is a deadline to count down to. */
  private readonly hasDeadline = computed(() => this.remaining() !== null);

  /** The deadline `expired` was already emitted for, so it is emitted once. */
  private expiredFor: string | null = null;

  /** The deadline that still had time left while this timer was open. */
  private readonly runningFor = signal<string | null>(null);

  constructor() {
    // The clock only ticks while there is a deadline to count down to and the attempt is open.
    effect(onCleanup => {
      if (!this.hasDeadline() || this.stopped()) return;
      untracked(() => this.now.set(Date.now()));
      const interval = setInterval(() => this.now.set(Date.now()), 1000);
      onCleanup(() => clearInterval(interval));
    });

    // Time is up only when it ran out while the page was open: an attempt that is opened already
    // past its deadline is not submitted behind the student's back.
    effect(() => {
      const closesAt = this.closesAt();
      const remaining = this.remaining();
      if (remaining === null || this.stopped()) return;
      if (remaining > 0) {
        untracked(() => this.runningFor.set(closesAt));
        return;
      }
      if (closesAt === untracked(this.runningFor) && closesAt !== this.expiredFor) {
        this.expiredFor = closesAt;
        untracked(() => this.expired.emit());
      }
    });
  }
}
