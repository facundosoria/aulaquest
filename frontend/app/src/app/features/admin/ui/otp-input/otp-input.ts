import {
  ChangeDetectionStrategy,
  Component,
  ElementRef,
  effect,
  model,
  signal,
  viewChildren,
} from '@angular/core';

import { TPipe } from '../../../../core/i18n';

const LENGTH = 6;

/**
 * Six-box entry for the one-time verification code sent by email.
 *
 * Each box's displayed character comes from an internal `digits` array, kept
 * separate from the emitted `value`: joining an array with gaps (e.g. after
 * clearing a middle box) naturally yields a shorter string, so `value().length`
 * correctly reports "incomplete" without the boxes visually shifting.
 */
@Component({
  selector: 'app-otp-input',
  standalone: true,
  imports: [TPipe],
  changeDetection: ChangeDetectionStrategy.OnPush,
  templateUrl: './otp-input.html',
  styleUrl: './otp-input.css',
})
export class OtpInput {
  readonly value = model('');
  protected readonly boxes = Array.from({ length: LENGTH });
  private readonly digits = signal(this.toDigits(this.value()));
  private readonly inputs = viewChildren<ElementRef<HTMLInputElement>>('digitBox');

  constructor() {
    // Keep in sync with external writes to `value` (e.g. the parent resetting it).
    effect(() => {
      const external = this.value();
      if (external !== this.digits().join('')) {
        this.digits.set(this.toDigits(external));
      }
    });
  }

  protected digitAt(index: number): string {
    return this.digits()[index] ?? '';
  }

  protected onInput(index: number, event: Event): void {
    const raw = (event.target as HTMLInputElement).value;
    const digit = raw.replace(/\D/g, '').slice(-1);
    const next = [...this.digits()];
    next[index] = digit;
    this.commit(next);

    if (digit && index < LENGTH - 1) {
      this.inputs()[index + 1]?.nativeElement.focus();
    }
  }

  protected onKeydown(index: number, event: KeyboardEvent): void {
    if (event.key === 'Backspace' && !this.digitAt(index) && index > 0) {
      this.inputs()[index - 1]?.nativeElement.focus();
    }
  }

  protected onPaste(event: ClipboardEvent): void {
    const pasted = event.clipboardData?.getData('text').replace(/\D/g, '').slice(0, LENGTH);
    if (!pasted) return;
    event.preventDefault();
    this.commit(this.toDigits(pasted));
    this.inputs()[Math.min(pasted.length, LENGTH - 1)]?.nativeElement.focus();
  }

  private commit(next: string[]): void {
    this.digits.set(next);
    this.value.set(next.join(''));
  }

  private toDigits(value: string): string[] {
    return Array.from({ length: LENGTH }, (_, i) => value[i] ?? '');
  }
}
