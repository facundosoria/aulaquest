import { ChangeDetectionStrategy, Component, input, model, output } from '@angular/core';
import { uniqueId } from '../a11y/ids';
import { ArcadeSize } from '../types';
import { focusLeft } from '../forms/field-state';

/** Search input with leading icon and a clear button. Emits nothing: bind `[(value)]`. */
@Component({
  selector: 'generic-search-field',
  changeDetection: ChangeDetectionStrategy.OnPush,
  templateUrl: './search-field.html',
  styleUrl: './search-field.css',
  host: { '(focusout)': 'onFocusOut($event)' },
})
export class GenericSearchField {
  /** Emits when focus leaves the control. Signal Forms uses it to mark the field as touched. */
  readonly touch = output<void>();

  /** Emits `touch` once focus has left the whole control, not when it moves between its parts. */
  protected onFocusOut(event: FocusEvent): void {
    if (focusLeft(event)) this.touch.emit();
  }

  /** `id` of the input, so the visible label can point at it. */
  protected readonly inputId = `${uniqueId('generic-search-field')}-control`;

  /** Current query (two-way). */
  readonly value = model('');
  /** Placeholder, also used as accessible name when `label` is empty. */
  readonly placeholder = input('Buscar');
  /** Accessible label. */
  readonly label = input('');
  /**
   * Shows `label` as visible text above the field instead of keeping it as an `aria-label` only.
   * Needs a non-empty `label`; use it next to fields that already show a label (e.g. a select).
   */
  readonly showLabel = input(false);
  /** Optional keyboard hint shown at the end of the field while empty, e.g. "⌘K". Visual only. */
  readonly shortcut = input('');
  /** Accessible label for the clear button. */
  readonly clearLabel = input('Limpiar búsqueda');
  readonly size = input<ArcadeSize>('md');
  /** Dims the field and stops typing and clearing. */
  readonly disabled = input(false);

  clear(input: HTMLInputElement): void {
    this.value.set('');
    input.focus();
  }
}
