import { NgTemplateOutlet } from '@angular/common';
import { ChangeDetectionStrategy, Component, computed, input, model, output } from '@angular/core';
import { counterText } from '../a11y/counter-text';
import { idList, uniqueId } from '../a11y/ids';
import { DEFAULT_LABEL_INFO_PREFIX, GenericLabelInfo } from '../label-info/label-info';
import { fieldErrorMessage, fieldInvalid, GenericFieldError } from '../forms/field-state';

/** Directions in which the user can resize a `GenericTextarea`. */
export type GenericTextareaResize = 'none' | 'vertical' | 'both';

/** Multi-line field (the mock's `textarea.control`) with optional character counter. */
@Component({
  selector: 'generic-textarea',
  changeDetection: ChangeDetectionStrategy.OnPush,
  imports: [GenericLabelInfo, NgTemplateOutlet],
  templateUrl: './textarea.html',
  styleUrl: './textarea.css',
})
export class GenericTextarea {
  private readonly uid = uniqueId('generic-textarea');

  /** `id` of the native control, so the label and the description can point at it. */
  readonly textareaId = `${this.uid}-control`;
  /** `id` of the hint text, referenced by `aria-describedby`. */
  readonly hintId = `${this.uid}-hint`;
  /** `id` of the error text, referenced by `aria-describedby`. */
  readonly errorId = `${this.uid}-error`;
  /** `id` of the character counter, referenced by `aria-describedby`. */
  readonly countId = `${this.uid}-count`;

  readonly label = input('');
  readonly hint = input('');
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
  readonly required = input(false);
  readonly showCount = input(false);
  readonly maxLength = input<number | undefined>(undefined);
  readonly placeholder = input('');
  readonly disabled = input(false);
  /** Shows the value but does not let the user edit it. Signal Forms sets it from `readonly()` rules. */
  readonly readonly = input(false);
  readonly rows = input(4);
  /**
   * Which directions the user can drag the corner handle in. `'none'` keeps a fixed height, for a
   * field inside a drawer or a panel with actions at the foot. Defaults to `'vertical'`, which comes from the stylesheet (not an inline style), so a
   * consumer rule that sets `resize` keeps working until it moves to this input.
   */
  readonly resize = input<GenericTextareaResize>('vertical');
  readonly value = model('');
  /** Emits when the control loses focus. Signal Forms uses it to mark the field as touched. */
  readonly touch = output<void>();
  /**
   * Text the screen reader gets for the counter. `{used}` is replaced by the used characters and
   * `{max}` by `maxLength`. Defaults to Spanish; pass your own text to translate it.
   */
  readonly countLabel = input('{used} de {max} caracteres');

  readonly used = computed(() => this.value().length);
  /** `countLabel` with its placeholders filled in. */
  readonly countText = computed(() =>
    counterText(this.countLabel(), this.used(), this.maxLength()),
  );
  readonly displayCount = computed(() => this.showCount() && this.maxLength() !== undefined);

  /**
   * Short explanation shown in a tooltip from an info icon right after the label. The text is
   * also linked to the control with `aria-describedby`. Use `hint` for the text under the field.
   */
  readonly labelInfo = input('');
  /** Start of the accessible name of the info button; the label follows it. */
  readonly labelInfoLabel = input(DEFAULT_LABEL_INFO_PREFIX);
  /** `id` of the hidden copy of `labelInfo`, referenced by `aria-describedby`. */
  readonly labelInfoId = `${this.uid}-label-info`;
  /** Whether the info icon is drawn: it needs a text and a visible label to sit beside. */
  protected readonly showLabelInfo = computed(() => !!this.labelInfo() && !!this.label());

  /**
   * The descriptions the control points at: the error first, then the hint and the counter.
   * `null` keeps the attribute off the element.
   */
  readonly describedBy = computed(() =>
    idList(
      this.shownError() && this.errorId,
      this.hint() && this.hintId,
      this.showLabelInfo() && this.labelInfoId,
      this.displayCount() && this.countId,
    ),
  );
}
