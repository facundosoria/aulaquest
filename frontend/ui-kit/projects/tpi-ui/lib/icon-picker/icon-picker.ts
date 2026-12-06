import { NgTemplateOutlet } from '@angular/common';
import {
  booleanAttribute,
  ChangeDetectionStrategy,
  Component,
  computed,
  contentChild,
  Directive,
  ElementRef,
  inject,
  input,
  model,
  output,
  TemplateRef,
  viewChildren,
} from '@angular/core';
import { GenericIcon } from '../icon/icon';
import { focusLeft } from '../forms/field-state';

/** One choice of an icon picker. */
export interface GenericIconPickerOption {
  /** Value written to the picker `value` model when chosen. */
  value: string;
  /** Accessible name and tooltip of the choice (the preview is decorative). */
  label: string;
  /** Keeps the choice visible but not selectable. */
  disabled?: boolean;
}

/** Context of a `genericIconPickerPreview` template. */
export interface GenericIconPickerPreviewContext {
  /** The option being drawn. */
  $implicit: GenericIconPickerOption;
  /** Whether the option is the selected one. */
  selected: boolean;
}

/**
 * Preview drawn for each option of `generic-icon-picker`. Put it on an `ng-template` inside the
 * picker; the option is the implicit context and `selected` tells whether it is chosen.
 *
 * ```html
 * <ng-template genericIconPickerPreview let-option let-selected="selected">
 *   <img [src]="'/art/' + option.value + '.png'" alt="" />
 * </ng-template>
 * ```
 */
@Directive({ selector: 'ng-template[genericIconPickerPreview]' })
export class GenericIconPickerPreview {
  readonly template = inject<TemplateRef<GenericIconPickerPreviewContext>>(TemplateRef);
}

/**
 * Grid for choosing one option out of a closed set, each shown as a large custom preview
 * (a 3D render, an item sprite, an icon). A WAI-ARIA radio group: one tab stop, arrow keys move
 * and select, Home/End jump to the ends. The preview is decorative; each choice is named by its
 * `label`, and the selected choice is marked with a check as well as colour.
 *
 * @example
 * ```html
 * <generic-icon-picker label="Challenge icon" [options]="icons" [(value)]="icon">
 *   <ng-template genericIconPickerPreview let-option>
 *     <generic-item-icon [kind]="option.value" [size]="48" />
 *   </ng-template>
 * </generic-icon-picker>
 * ```
 */
@Component({
  selector: 'generic-icon-picker',
  changeDetection: ChangeDetectionStrategy.OnPush,
  imports: [GenericIcon, NgTemplateOutlet],
  templateUrl: './icon-picker.html',
  styleUrl: './icon-picker.css',
  host: { '(focusout)': 'onFocusOut($event)' },
})
export class GenericIconPicker {
  /** Emits when focus leaves the control. Signal Forms uses it to mark the field as touched. */
  readonly touch = output<void>();

  /** Emits `touch` once focus has left the whole control, not when it moves between its parts. */
  protected onFocusOut(event: FocusEvent): void {
    if (focusLeft(event)) this.touch.emit();
  }

  /** Accessible name of the group. */
  readonly label = input.required<string>();
  /** Choices, in order. */
  readonly options = input<GenericIconPickerOption[]>([]);
  /** Selected option value (two-way). Empty selects nothing. */
  readonly value = model('');
  /** Disables the whole picker. */
  readonly disabled = input(false, { transform: booleanAttribute });

  /** Preview template projected by the consumer; without one the label is drawn as text. */
  readonly preview = contentChild(GenericIconPickerPreview);
  private readonly buttons = viewChildren<ElementRef<HTMLButtonElement>>('choice');

  private readonly enabledIndexes = computed(() =>
    this.options().flatMap((option, index) => (option.disabled ? [] : [index])),
  );

  /** Index of the single tab stop: the selected choice, else the first enabled one. */
  readonly tabStop = computed(() => {
    const selected = this.options().findIndex(option => option.value === this.value());
    const enabled = this.enabledIndexes();
    return selected >= 0 && enabled.includes(selected) ? selected : (enabled[0] ?? -1);
  });

  /** Chooses an option unless it or the picker is disabled. */
  choose(option: GenericIconPickerOption): void {
    if (this.disabled() || option.disabled) return;
    this.value.set(option.value);
  }

  /** Arrow keys move focus and selection; Home/End jump to the first and last enabled choice. */
  onKeydown(event: KeyboardEvent, index: number): void {
    if (this.disabled()) return;
    const enabled = this.enabledIndexes();
    if (!enabled.length) return;
    // `index` may be a disabled choice that a click left the focus on: the neighbours are the
    // nearest enabled ones on each side of it, wrapping around the ends.
    const after = enabled.find(candidate => candidate > index) ?? enabled[0];
    const before = enabled.filter(candidate => candidate < index).at(-1) ?? enabled.at(-1);
    let target: number | undefined;
    switch (event.key) {
      case 'ArrowRight':
      case 'ArrowDown':
        target = after;
        break;
      case 'ArrowLeft':
      case 'ArrowUp':
        target = before;
        break;
      case 'Home':
        target = enabled[0];
        break;
      case 'End':
        target = enabled.at(-1);
        break;
      default:
        return;
    }
    event.preventDefault();
    if (target === undefined) return;
    this.choose(this.options()[target]);
    this.buttons()[target]?.nativeElement.focus();
  }
}
