import {
  ChangeDetectionStrategy,
  Component,
  DestroyRef,
  computed,
  effect,
  inject,
  input,
  model,
  output,
  signal,
  untracked,
} from '@angular/core';
import { ArcadeSize } from '../types';

/** Countdown with optional absolute deadline; absolute time cannot be paused. */
@Component({
  selector: 'generic-countdown-timer',
  changeDetection: ChangeDetectionStrategy.OnPush,
  templateUrl: './countdown-timer.html',
  styleUrl: './countdown-timer.css',
})
export class GenericCountdownTimer {
  /** Initial relative duration; read on creation, restart(), or an endsAt change. */
  readonly durationSeconds = input(0);
  /** Absolute deadline; takes precedence over durationSeconds and survives reloads. */
  readonly endsAt = input<Date | string | null>(null);
  /** Whether to start ticking when configured or explicitly restarted. */
  readonly autoStart = input(true);
  /** Hides relative pause controls without changing the external paused model. */
  readonly showPauseControl = input(true);
  /**
   * `clock` MM:SS; `compact` days/hours, hours or rounded-up minutes; `duration` HH:MM:SS with a
   * day prefix when needed («02:14:09», «1 d 03:20:11»).
   */
  readonly format = input<'clock' | 'compact' | 'duration'>('clock');
  /** Chip size: padding, gap, icon and time font grow from sm to lg. */
  readonly size = input<ArcadeSize>('md');
  /** Accessible name of the timer. */
  readonly label = input('Tiempo restante');
  /** Text announced once on expiry. */
  readonly expiredLabel = input('Tiempo agotado');
  /** Pause button label. */
  readonly pauseLabel = input('Pausar');
  /** Resume button label. */
  readonly resumeLabel = input('Seguir');
  /** Compact day suffix. */
  readonly dayUnit = input('d');
  /** Compact hour suffix. */
  readonly hourUnit = input('h');
  /** Compact minute suffix. */
  readonly minuteUnit = input('min');
  /** Emits remaining seconds after each tick. */
  readonly tick = output<number>();
  /** Emits once per configured countdown when zero is reached. */
  readonly expired = output<void>();
  /** Relative timers hold their remaining value while paused. Ignored for deadlines. */
  readonly paused = model(false);
  protected readonly remaining = signal(0);
  protected readonly expiredEmitted = signal(false);
  protected readonly configured = signal(false);
  private readonly initialDuration = signal(0);
  private intervalId: ReturnType<typeof setInterval> | undefined;
  private deadline: number | null = null;

  /** Formatted remaining time. */
  readonly display = computed(() => {
    const total = this.remaining();
    if (this.format() === 'duration') {
      const days = Math.floor(total / 86400);
      const pad = (value: number) => String(value).padStart(2, '0');
      const clock =
        pad(Math.floor((total % 86400) / 3600)) +
        ':' +
        pad(Math.floor((total % 3600) / 60)) +
        ':' +
        pad(total % 60);
      return days ? days + ' ' + this.dayUnit() + ' ' + clock : clock;
    }
    if (this.format() === 'compact') {
      const days = Math.floor(total / 86400);
      const hours = Math.floor((total % 86400) / 3600);
      if (days) return days + ' ' + this.dayUnit() + ' ' + hours + ' ' + this.hourUnit();
      if (hours) return hours + ' ' + this.hourUnit();
      return Math.ceil(total / 60) + ' ' + this.minuteUnit();
    }
    return (
      String(Math.floor(total / 60)).padStart(2, '0') + ':' + String(total % 60).padStart(2, '0')
    );
  });

  /** Deadline urgency starts at one day; relative urgency starts below ten percent. */
  readonly critical = computed(
    () =>
      this.configured() &&
      (this.endsAt() !== null
        ? this.remaining() <= 86400
        : this.initialDuration() > 0 && this.remaining() / this.initialDuration() < 0.1),
  );

  constructor() {
    effect(() => {
      const end = this.endsAt();
      untracked(() => this.initialize(end));
    });
    inject(DestroyRef).onDestroy(() => this.stop());
  }

  /** Starts a fresh countdown using the current duration, deadline and auto-start inputs. */
  restart(): void {
    this.initialize(this.endsAt());
  }

  private initialize(end: Date | string | null): void {
    this.stop();
    const duration = this.durationSeconds();
    this.initialDuration.set(Number.isFinite(duration) ? Math.max(0, Math.ceil(duration)) : 0);
    const timestamp = end instanceof Date ? end.getTime() : end === null ? null : Date.parse(end);
    this.deadline = timestamp === null ? null : Number.isFinite(timestamp) ? timestamp : Date.now();
    this.configured.set(end !== null || this.initialDuration() > 0);
    this.expiredEmitted.set(false);
    this.remaining.set(this.deadline === null ? this.initialDuration() : this.deadlineRemaining());
    if (!this.configured() || !this.autoStart()) return;
    if (this.remaining() <= 0) this.finish();
    else this.intervalId = setInterval(() => this.advance(), 1000);
  }

  /** Toggles pause for relative timers only. */
  togglePause(): void {
    if (this.deadline === null) this.paused.update(value => !value);
  }

  private deadlineRemaining(): number {
    return Math.max(0, Math.ceil(((this.deadline ?? Date.now()) - Date.now()) / 1000));
  }

  private advance(): void {
    if (this.deadline === null && this.paused()) return;
    const next =
      this.deadline === null ? Math.max(0, this.remaining() - 1) : this.deadlineRemaining();
    this.remaining.set(next);
    this.tick.emit(next);
    if (next === 0) this.finish();
  }

  private finish(): void {
    this.stop();
    if (this.expiredEmitted()) return;
    this.expiredEmitted.set(true);
    this.expired.emit();
  }

  private stop(): void {
    if (this.intervalId !== undefined) clearInterval(this.intervalId);
    this.intervalId = undefined;
  }
}
