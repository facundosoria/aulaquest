import { ChangeDetectionStrategy, Component, input, model } from '@angular/core';

import { GenericInput } from '@2026-p4-fe/ui';

import { TPipe } from '../../../../core/i18n';

@Component({
  selector: 'app-number-stepper',
  standalone: true,
  imports: [GenericInput, TPipe],
  templateUrl: './number-stepper.component.html',
  changeDetection: ChangeDetectionStrategy.OnPush,
})
export class NumberStepperComponent {
  readonly kind = input<'attempts' | 'time' | 'number' | undefined>();
  readonly label = input('');
  readonly min = input(0);
  readonly max = input(Number.MAX_SAFE_INTEGER);
  readonly step = input(1);
  readonly placeholder = input('');
  readonly emptyAllowed = input(false);
  readonly value = model<number | null>(null);
  readonly disabled = input(false);
  readonly suffix = input('');
  readonly id = input('challenge-number-stepper');

  protected get currentKind(): 'attempts' | 'time' | 'number' {
    if (this.kind()) return this.kind()!;
    if (this.emptyAllowed() || this.max() === 10080) return 'time';
    if (this.min() === 1 && this.max() === 99) return 'attempts';
    return 'number';
  }
  protected get labelKey(): string {
    return this.currentKind === 'attempts'
      ? 'challengeCreate.ui.numberStepper.attempts'
      : this.currentKind === 'time'
        ? 'challengeCreate.ui.numberStepper.time'
        : 'challengeCreate.ui.numberStepper.number';
  }
  protected get minimum(): number {
    return this.currentKind === 'time' ? 1 : this.min();
  }
  protected get maximum(): number {
    return this.currentKind === 'attempts' ? 99 : this.currentKind === 'time' ? 10080 : this.max();
  }
  protected get name(): string {
    return this.currentKind === 'time' ? 'timeLimit' : '';
  }
  protected get displayValue(): number | null {
    return this.value() ?? (this.currentKind === 'attempts' ? 3 : null);
  }
  protected readonly placeholderKey = 'challengeCreate.ui.numberStepper.noLimit';
  protected get isSuffix(): boolean {
    return this.currentKind === 'number';
  }

  protected setValue(raw: string): void {
    if (raw === '' || (this.currentKind === 'time' && Number(raw) < 1)) {
      this.value.set(this.currentKind === 'time' ? null : this.minimum);
      return;
    }
    const numeric = Number(raw);
    if (Number.isFinite(numeric)) this.value.set(this.clamp(numeric));
  }

  protected adjust(delta: -1 | 1): void {
    if (this.disabled()) return;
    const current = this.displayValue;
    if (this.currentKind === 'time' && (current === null || current + delta < 1)) {
      this.value.set(null);
      return;
    }
    this.value.set(this.clamp((current ?? (delta > 0 ? 0 : this.minimum)) + delta));
  }

  protected keydown(event: KeyboardEvent): void {
    if (event.key !== 'ArrowUp' && event.key !== 'ArrowDown') return;
    event.preventDefault();
    const amount = this.currentKind === 'time' && event.shiftKey ? 15 : 1;
    const next = (this.value() ?? 0) + (event.key === 'ArrowUp' ? amount : -amount);
    if (this.currentKind === 'time' && next < 1) this.value.set(null);
    else this.value.set(this.clamp(next));
  }

  protected clamp(value: number): number {
    return Math.min(this.maximum, Math.max(this.minimum, Math.round(value) || this.minimum));
  }

  protected get attemptsHint(): string {
    const count = this.displayValue ?? 0;
    return count === 0
      ? 'challengeCreate.ui.numberStepper.zeroAttempts'
      : count === 1
        ? 'challengeCreate.ui.numberStepper.singleAttempt'
        : 'challengeCreate.ui.numberStepper.manyAttempts';
  }
  protected get attemptsHintParams(): Record<string, number> {
    return { count: this.displayValue ?? 0 };
  }
  protected get timeHintKey(): string {
    const minutes = this.value();
    if (minutes === null) return 'challengeCreate.ui.numberStepper.noTimeLimit';
    if (minutes % 60 === 0) return 'challengeCreate.ui.numberStepper.hoursHint';
    if (minutes > 60) return 'challengeCreate.ui.numberStepper.hoursMinutesHint';
    return 'challengeCreate.ui.numberStepper.minutesHint';
  }
  protected get timeHintParams(): Record<string, number> {
    const minutes = this.value() ?? 0;
    return { hours: Math.floor(minutes / 60), minutes: minutes % 60 };
  }
}
