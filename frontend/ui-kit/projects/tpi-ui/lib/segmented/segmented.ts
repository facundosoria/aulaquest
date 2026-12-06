import {
  booleanAttribute,
  ChangeDetectionStrategy,
  Component,
  input,
  model,
  output,
} from '@angular/core';
import {
  GenericSegmentedOption,
  GenericSegmentedSize,
  GenericSegmentedTone,
} from './segmented.models';
import { focusLeft } from '../forms/field-state';

/** Group of mutually exclusive toggle buttons for filters and small mode switches. */
@Component({
  selector: 'generic-segmented',
  changeDetection: ChangeDetectionStrategy.OnPush,
  templateUrl: './segmented.html',
  styleUrl: './segmented.css',
  host: { '(focusout)': 'onFocusOut($event)' },
})
export class GenericSegmented {
  /** Emits when focus leaves the control. Signal Forms uses it to mark the field as touched. */
  readonly touch = output<void>();

  /** Emits `touch` once focus has left the whole control, not when it moves between its parts. */
  protected onFocusOut(event: FocusEvent): void {
    if (focusLeft(event)) this.touch.emit();
  }

  readonly options = input.required<GenericSegmentedOption[]>();
  /** Selected option value (two-way). */
  readonly value = model('');
  /** Accessible name of the group. */
  readonly label = input.required<string>();
  /** Control size; use `'control'` to match the 38px outer height of form controls on the same row. */
  readonly size = input<GenericSegmentedSize>('md');
  /** Disables every option. */
  readonly disabled = input(false);
  /** Makes every option occupy an equal share of the available width. */
  readonly fullWidth = input(false, { transform: booleanAttribute });
  /** Gives every option the width of the widest one without stretching the control. */
  readonly equalWidth = input(false, { transform: booleanAttribute });
  /** Fill of the selected option: `primary` forces the primary color explicitly. */
  readonly selectedTone = input<GenericSegmentedTone>('default');
}
