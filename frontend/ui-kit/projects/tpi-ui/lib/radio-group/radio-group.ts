import { ChangeDetectionStrategy, Component, computed, input, model, output } from '@angular/core';
import { GenericIcon } from '../icon/icon';
import { uniqueId } from '../a11y/ids';
import { GenericRadioOption } from './radio-group.models';
import {
  fieldErrorMessage,
  fieldInvalid,
  focusLeft,
  GenericFieldError,
} from '../forms/field-state';

/** Group of native radios with description per option (the mock's `.radio-group`). */
@Component({
  selector: 'generic-radio-group',
  changeDetection: ChangeDetectionStrategy.OnPush,
  templateUrl: './radio-group.html',
  styleUrl: './radio-group.css',
  imports: [GenericIcon],
  host: { '(focusout)': 'onFocusOut($event)' },
})
export class GenericRadioGroup {
  /** Emits when focus leaves the control. Signal Forms uses it to mark the field as touched. */
  readonly touch = output<void>();

  /** Emits `touch` once focus has left the whole control, not when it moves between its parts. */
  protected onFocusOut(event: FocusEvent): void {
    if (focusLeft(event)) this.touch.emit();
  }

  readonly name = input.required<string>();
  readonly options = input.required<GenericRadioOption[]>();
  readonly label = input('');
  /** Disables every option. */
  readonly disabled = input(false);
  /** The options, all disabled while the whole group is. */
  protected readonly items = computed(() =>
    this.disabled()
      ? this.options().map(option => ({ ...option, disabled: true }))
      : this.options(),
  );
  readonly error = input('');
  /** Errors of the bound Signal Forms field; the first message shows once the field is touched. */
  readonly errors = input<readonly GenericFieldError[]>([]);
  /** Whether the bound Signal Forms field is invalid; marks this control invalid once touched. */
  readonly invalid = input(false);
  /** Whether the bound Signal Forms field was touched; gates `errors` and `invalid`. */
  readonly touched = input(false);
  /** The message shown: `error`, else the first field error message once touched. */
  protected readonly shownError = computed(() =>
    fieldErrorMessage(this.error(), this.errors(), this.touched()),
  );
  /** Whether the control is invalid: `error` is set, or the touched field is invalid. */
  protected readonly isInvalid = computed(() =>
    fieldInvalid(this.error(), this.errors(), this.invalid(), this.touched()),
  );
  /** Marks the group as required (native `required` on its radios). */
  readonly required = input(false);
  /**
   * `vertical` stacks the options; `horizontal` lays them out in a row that wraps onto the next
   * line when they do not fit, so it reflows at narrow widths.
   */
  readonly orientation = input<'vertical' | 'horizontal'>('vertical');
  /** Controls horizontal option distribution without changing the default start-packed layout. */
  readonly distribute = input<'start' | 'equal'>('start');

  /** `id` of the error text, referenced by every radio's `aria-describedby`. */
  readonly errorId = `${uniqueId('generic-radio-group')}-error`;
  readonly value = model<string | undefined>();

  /** @deprecated Internal id helper, kept so existing calls compile. */
  optionId(option: GenericRadioOption): string {
    return `${this.name()}-${option.value}`;
  }

  reasonId(option: GenericRadioOption): string {
    return `${this.optionId(option)}-disabled-reason`;
  }

  isIconName(icon: NonNullable<GenericRadioOption['icon']>): boolean {
    return typeof icon === 'string';
  }

  imageIcon(icon: NonNullable<GenericRadioOption['icon']>): { kind: 'image'; src: string } | null {
    return typeof icon === 'object' && icon.kind === 'image' ? icon : null;
  }

  describedBy(option: GenericRadioOption): string | null {
    const ids = [
      this.shownError() ? this.errorId : '',
      option.disabled && option.disabledReason ? this.reasonId(option) : '',
    ].filter(id => id.length);
    return ids.length ? ids.join(' ') : null;
  }

  /** Selects an option unless it is disabled. */
  select(option: GenericRadioOption): void {
    if (option.disabled) return;
    this.value.set(option.value);
  }
}
