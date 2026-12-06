import { NgTemplateOutlet } from '@angular/common';
import {
  ChangeDetectionStrategy,
  Component,
  computed,
  ElementRef,
  input,
  model,
  output,
  viewChildren,
} from '@angular/core';
import { idList, uniqueId } from '../a11y/ids';
import { GenericBadge } from '../badge/badge';
import { GenericIcon } from '../icon/icon';
import { GenericItemIcon } from '../item-icon/item-icon';
import { GenericPopover } from '../popover/popover';
import { GenericOptionCard } from './option-cards.models';
import { focusLeft } from '../forms/field-state';

const ARROW_STEPS: Record<string, number> = {
  ArrowDown: 1,
  ArrowRight: 1,
  ArrowUp: -1,
  ArrowLeft: -1,
};

/**
 * Radio group rendered as large cards. Use it when each option needs a sentence to explain
 * what it does (e.g. choosing the type of challenge or offer before filling a form).
 *
 * A disabled option stays in the group with `aria-disabled="true"` (the native `disabled`
 * attribute is not used), is skipped by arrow-key navigation and cannot be selected. Its optional
 * `disabledReason` is shown under the description and linked with `aria-describedby`.
 */
@Component({
  selector: 'generic-option-cards',
  changeDetection: ChangeDetectionStrategy.OnPush,
  imports: [GenericBadge, GenericIcon, GenericItemIcon, GenericPopover, NgTemplateOutlet],
  templateUrl: './option-cards.html',
  styleUrl: './option-cards.css',
  host: { '(focusout)': 'onFocusOut($event)' },
})
export class GenericOptionCards {
  /** Emits when focus leaves the control. Signal Forms uses it to mark the field as touched. */
  readonly touch = output<void>();

  /** Emits `touch` once focus has left the whole control, not when it moves between its parts. */
  protected onFocusOut(event: FocusEvent): void {
    if (focusLeft(event)) this.touch.emit();
  }

  readonly name = input.required<string>();
  readonly label = input.required<string>();
  readonly options = input.required<GenericOptionCard[]>();
  /** Selected value (two-way). */
  readonly value = model<string | undefined>(undefined);
  /**
   * `compact` lays the options out as a single column of horizontal rows (smaller art, tighter
   * padding) so several fit in a narrow container such as a drawer. Behaviour and semantics are
   * identical to `comfortable`.
   */
  readonly density = input<'comfortable' | 'compact'>('comfortable');
  /**
   * Number of columns (a whole number >= 1) laid out in a row. The grid collapses to fewer columns
   * when the container is too narrow, down to one, in either density. Unset keeps the default
   * layout (auto-fill, one column in `compact`).
   */
  readonly columns = input<number | undefined>(undefined);
  /** Columns applied to the grid, or `null` when unset or invalid. */
  protected readonly gridColumns = computed(() => {
    const n = Math.floor(this.columns() ?? 0);
    return n >= 1 ? n : null;
  });

  /**
   * Translated accessible name for the per-option info button. When set, each option with a
   * `description` moves it behind an info button that opens a popover; the button is named
   * `"<infoLabel>: <option title>"`. Leave empty (default) to show descriptions inline.
   */
  readonly infoLabel = input('');
  /**
   * `always` (default) tints every card icon. `selected` keeps unchecked cards neutral and tints the
   * icon of the checked one with the option colour.
   */
  readonly tone = input<'always' | 'selected'>('always');
  /** Disables every option. */
  readonly disabled = input(false);

  /** The options, all disabled while the whole group is. */
  protected readonly items = computed(() =>
    this.disabled()
      ? this.options().map(option => ({ ...option, disabled: true }))
      : this.options(),
  );

  protected readonly artSize = computed(() => (this.density() === 'compact' ? 32 : 44));
  protected readonly iconSize = computed(() => (this.density() === 'compact' ? 20 : 24));

  protected readonly idBase = uniqueId('generic-option-cards');
  private readonly radios = viewChildren<ElementRef<HTMLInputElement>>('radio');

  /** Value that owns the tab stop: the checked enabled option, else the first enabled one. */
  protected readonly tabStop = computed(() => {
    const enabled = this.items().filter(option => !option.disabled);
    return (enabled.find(option => option.value === this.value()) ?? enabled[0])?.value;
  });

  protected hasInfo(option: GenericOptionCard): boolean {
    return !!this.infoLabel() && !!option.description;
  }

  protected descriptionId(index: number): string {
    return `${this.idBase}-${index}-description`;
  }

  protected reasonId(index: number): string {
    return `${this.idBase}-${index}-reason`;
  }

  protected describedBy(option: GenericOptionCard, index: number): string | null {
    return idList(
      !!option.description && this.descriptionId(index),
      !!option.disabled && !!option.disabledReason && this.reasonId(index),
    );
  }

  protected select(option: GenericOptionCard): void {
    if (!option.disabled) this.value.set(option.value);
  }

  /** Keeps a disabled option from being checked by a click on the card or the radio. */
  protected guardClick(event: Event, option: GenericOptionCard): void {
    if (option.disabled) event.preventDefault();
  }

  /** Arrow keys move to the next enabled option (wrapping) and select it, skipping disabled ones. */
  protected onKeydown(event: KeyboardEvent, option: GenericOptionCard): void {
    const step = ARROW_STEPS[event.key];
    if (!step || event.altKey || event.ctrlKey || event.metaKey || event.shiftKey) return;
    event.preventDefault();
    const options = this.items();
    const total = options.length;
    let index = options.indexOf(option);
    for (let i = 0; i < total; i++) {
      index = (index + step + total) % total;
      const candidate = options[index];
      if (candidate.disabled) continue;
      this.value.set(candidate.value);
      this.radios()[index]?.nativeElement.focus();
      return;
    }
  }
}
