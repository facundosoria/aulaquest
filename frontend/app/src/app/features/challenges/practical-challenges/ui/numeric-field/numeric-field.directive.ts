import { Directive, ElementRef, inject, input, output } from '@angular/core';

import { I18nPort } from '../../../../../core/i18n';

import {
  NumericFieldRule,
  decimalSeparator,
  acceptsNumericKey,
  acceptsNumericText,
  numericText,
  parseNumericText,
} from '../../data-access/numeric-field';

/**
 * Number rules for a `<generic-input>` of the grading plan, which the kit input does not have:
 * only digits (and one `.` or `,` where decimals are allowed) can be typed or pasted, and leaving
 * the field (or Enter) reads the number, clamps it to the range, rounds it and writes it back
 * without leading zeros. The kit input keeps its look; the key, paste and focus events bubble out
 * of it, so nothing of the kit is touched.
 */
@Directive({
  selector: 'generic-input[appNumericField]',
  host: {
    '(keydown)': 'onKeydown($event)',
    '(paste)': 'onPaste($event)',
    '(drop)': 'onDrop($event)',
    '(focusout)': 'commit()',
  },
})
export class NumericFieldDirective {
  /** What the field accepts. */
  readonly rule = input.required<NumericFieldRule>({ alias: 'appNumericField' });
  /** What an empty or unreadable field goes back to; null leaves it empty. */
  readonly appNumericFieldFallback = input<number | null>(null);
  /** The number read when the field is left, or the fallback. */
  readonly numericCommit = output<number | null>();

  private readonly host = inject<ElementRef<HTMLElement>>(ElementRef);
  private readonly i18n = inject(I18nPort);

  private field(): HTMLInputElement | null {
    return this.host.nativeElement.querySelector('input');
  }

  /** The text of the field without its selection, which a key or a paste replaces. */
  private rest(field: HTMLInputElement): { before: string; after: string } {
    const start = field.selectionStart ?? field.value.length;
    const end = field.selectionEnd ?? start;
    return { before: field.value.slice(0, start), after: field.value.slice(end) };
  }

  onKeydown(event: KeyboardEvent): void {
    // Shortcuts pass (copy, select all...); AltGr (Ctrl+Alt) writes characters, so it is filtered.
    if ((event.ctrlKey || event.metaKey) && !event.altKey) return;
    const field = this.field();
    if (!field) return;
    if (event.key === 'Enter') {
      this.commit();
      return;
    }
    const { before, after } = this.rest(field);
    if (!acceptsNumericKey(event.key, before + after, this.rule())) event.preventDefault();
  }

  onPaste(event: ClipboardEvent): void {
    const field = this.field();
    if (!field) return;
    const pasted = (event.clipboardData?.getData('text') ?? '').trim();
    const { before, after } = this.rest(field);
    if (!acceptsNumericText(before + pasted + after, this.rule())) event.preventDefault();
  }

  /** Text dragged into the box follows the same rule as a paste. */
  onDrop(event: DragEvent): void {
    const field = this.field();
    if (!field) return;
    const dropped = (event.dataTransfer?.getData('text') ?? '').trim();
    if (!acceptsNumericText(field.value + dropped, this.rule())) event.preventDefault();
  }

  /** Reads the number, writes it back normalized and reports it. */
  commit(): void {
    const field = this.field();
    if (!field || field.disabled) return;
    const value = parseNumericText(field.value, this.rule()) ?? this.appNumericFieldFallback();
    const text = numericText(value, decimalSeparator(this.i18n.locale()));
    if (field.value !== text) field.value = text;
    this.numericCommit.emit(value);
  }
}
