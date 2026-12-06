import { ChangeDetectionStrategy, Component, effect, input, model, output } from '@angular/core';
import { GenericIcon } from '../icon/icon';
import { focusLeft } from '../forms/field-state';

/** A selectable filter with an optional result count. */
export interface GenericFilterChipOption {
  /** Stable filter value. */
  value: string;
  /** Visible option name. */
  label: string;
  /** Optional number of matching results. */
  count?: number;
  /** Prevents activation without removing the option. */
  disabled?: boolean;
}

/** Look of the chips: a results filter, or form-field pills. */
export type GenericFilterChipsAppearance = 'filter' | 'pill';

/** Height of the `pill` appearance chips: `sm` 24px, `md` 28px. */
export type GenericFilterChipsSize = 'sm' | 'md';

/**
 * Wrapping single- or multi-selection filters using native toggle buttons. The `pill`
 * appearance restyles them as round form chips (selected ones also show a check icon).
 */
@Component({
  selector: 'generic-filter-chips',
  changeDetection: ChangeDetectionStrategy.OnPush,
  imports: [GenericIcon],
  host: {
    '(focusout)': 'onFocusOut($event)',
    '[class.pill]': "appearance() === 'pill'",
    '[class.pill-sm]': "appearance() === 'pill' && size() === 'sm'",
  },
  template: `<div class="chips" role="group" [attr.aria-label]="label()">
    @for (option of options(); track option.value) {
      <button
        type="button"
        class="tpi-badge"
        [disabled]="disabled() || option.disabled"
        [attr.aria-pressed]="value().includes(option.value)"
        (click)="toggle(option)"
      >
        @if (appearance() === 'pill' && value().includes(option.value)) {
          <generic-icon name="check" [size]="12" />
        }
        {{ option.label }}
        @if (option.count !== undefined) {
          <span class="tpi-num">({{ option.count }})</span>
        }
      </button>
    }
  </div>`,
  styles: `
    :host {
      display: block;
    }
    .chips {
      display: flex;
      flex-wrap: wrap;
      gap: 8px;
    }
    button {
      font: inherit;
      cursor: pointer;
      white-space: normal;
      text-align: start;
      min-height: 32px;
    }
    button[aria-pressed='true'] {
      background: var(--accent-primary-fill);
      color: var(--on-accent-primary);
      border-color: var(--accent-primary-fill);
    }
    /* Form-field pills: round chips that fit inside a 40px control. */
    :host(.pill) {
      display: flex;
      align-items: center;
      min-height: 40px;
    }
    :host(.pill) .chips {
      gap: 6px;
    }
    :host(.pill) button {
      display: inline-flex;
      align-items: center;
      gap: 4px;
      min-height: 28px;
      padding: 0 12px;
      border: 0;
      border-radius: 999px;
      font-size: 13px;
      font-weight: 600;
      line-height: 1;
      background: var(--tpi-surface-3, var(--bg-surface-alt));
      color: var(--text-muted);
    }
    :host(.pill-sm) button {
      min-height: 24px;
      padding: 0 10px;
    }
    :host(.pill) button:hover:not(:disabled):not([aria-pressed='true']) {
      color: var(--text-primary);
    }
    :host(.pill) button[aria-pressed='true'] {
      background: var(--accent-primary-fill);
      color: var(--on-accent-primary);
    }
    button:disabled {
      opacity: 0.45;
      cursor: not-allowed;
    }
    button:focus-visible {
      outline: var(--focus-ring-width) solid var(--focus-ring-color);
      outline-offset: var(--focus-ring-offset);
    }
  `,
})
export class GenericFilterChips {
  /** Emits when focus leaves the control. Signal Forms uses it to mark the field as touched. */
  readonly touch = output<void>();

  /** Emits `touch` once focus has left the whole control, not when it moves between its parts. */
  protected onFocusOut(event: FocusEvent): void {
    if (focusLeft(event)) this.touch.emit();
  }

  /** Accessible name of the filters. */
  readonly label = input.required<string>();
  /** Available options in display order. */
  readonly options = input<GenericFilterChipOption[]>([]);
  /** Selected values; single selection normalizes incoming values to the first entry. */
  readonly value = model<string[]>([]);
  /** Allows several active filters; false replaces the current selection. */
  readonly multiple = input(false);
  /** `filter` (default) is the results-filter look; `pill` is the round form-field look. */
  readonly appearance = input<GenericFilterChipsAppearance>('filter');
  /** Chip height of the `pill` appearance; ignored by `filter`. */
  readonly size = input<GenericFilterChipsSize>('md');
  /** Disables all filter buttons. */
  readonly disabled = input(false);

  constructor() {
    effect(() => {
      const values = this.value();
      if (!this.multiple() && values.length > 1) this.value.set(values.slice(0, 1));
    });
  }

  /** Updates selection for an enabled option. Single selection is retained when clicked again. */
  toggle(option: GenericFilterChipOption): void {
    if (this.disabled() || option.disabled) return;
    this.value.update(values =>
      this.multiple()
        ? values.includes(option.value)
          ? values.filter(value => value !== option.value)
          : [...values, option.value]
        : [option.value],
    );
  }
}
