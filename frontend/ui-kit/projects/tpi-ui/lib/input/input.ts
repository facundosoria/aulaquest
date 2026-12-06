import { NgTemplateOutlet } from '@angular/common';
import {
  booleanAttribute,
  ChangeDetectionStrategy,
  Component,
  computed,
  ElementRef,
  input,
  model,
  output,
  signal,
  viewChild,
} from '@angular/core';
import { idList, uniqueId } from '../a11y/ids';
import { charsAttribute } from '../chars';
import { GenericIcon } from '../icon/icon';
import { GenericItemIcon } from '../item-icon/item-icon';
import { DEFAULT_LABEL_INFO_PREFIX, GenericLabelInfo } from '../label-info/label-info';
import { fieldErrorMessage, fieldInvalid, GenericFieldError } from '../forms/field-state';

/** Most decimals kept when rounding a quick amount, enough for any `step` a person would type. */
const MAX_DECIMALS = 10;

/** A bound or value as a finite number; `''`, `undefined` and non-numbers are `null`. */
function toNumber(value: string | number | undefined): number | null {
  if (value === undefined || value === '') return null;
  const number = Number(value);
  return Number.isFinite(number) ? number : null;
}

/** Decimal places written in a number, e.g. 2 for `0.25`. */
function decimalsOf(value: number): number {
  // String() writes very small or large numbers in exponent form, e.g. `1e-7` or `1.5e-8`.
  const [mantissa, exponent = '0'] = String(value).toLowerCase().split('e');
  const [, fraction = ''] = mantissa.split('.');
  return Math.max(0, fraction.length - Number(exponent));
}

/**
 * Whole grid steps from `origin` to `value`, rounded down. The ratio is rounded to
 * `MAX_DECIMALS` first, so `(0.3 - 0) / 0.1` counts as 3 steps and not 2.9999…
 */
function stepsBelow(value: number, origin: number, step: number): number {
  return Math.floor(Number(((value - origin) / step).toFixed(MAX_DECIMALS)));
}

/** `value` rounded to the most decimals written in `operands`, so `0.1 + 0.2` stays `0.3`. */
function roundToOperands(value: number, ...operands: number[]): number {
  const decimals = Math.min(MAX_DECIMALS, Math.max(0, ...operands.map(decimalsOf)));
  return Number(value.toFixed(decimals));
}

/** Narrowest inline field without `chars`, in characters, so an empty blank stays clickable. */
const MIN_INLINE_CHARS = 4;

/** Labelled text field (the mock's `.field` + `.control`) with hint and error. */
@Component({
  selector: 'generic-input',
  changeDetection: ChangeDetectionStrategy.OnPush,
  imports: [GenericIcon, GenericItemIcon, GenericLabelInfo, NgTemplateOutlet],
  templateUrl: './input.html',
  styleUrl: './input.css',
  host: {
    '[class.is-inline]': 'inline()',
    '[class.is-borderless]': "variant() === 'borderless'",
    '[class.is-centered]': "align() === 'center'",
    '[class.is-lg]': "size() === 'lg'",
    '[class.has-chars]': 'resolvedChars() !== null',
    '[style.--tpi-chars]': 'resolvedChars()',
  },
})
export class GenericInput {
  private readonly uid = uniqueId('generic-input');

  /** `id` of the native control, so the label and the description can point at it. */
  readonly inputId = `${this.uid}-control`;
  /** `id` of the hint text, referenced by `aria-describedby`. */
  readonly hintId = `${this.uid}-hint`;
  /** `id` of the error text, referenced by `aria-describedby`. */
  readonly errorId = `${this.uid}-error`;
  /** `id` of the prefix text, referenced by `aria-describedby`. */
  readonly prefixId = `${this.uid}-prefix`;
  /** `id` of the unit text, referenced by `aria-describedby`. */
  readonly unitId = `${this.uid}-unit`;
  /** `id` of the coin's hidden text, referenced by `aria-describedby`. */
  readonly coinId = `${this.uid}-coin`;

  /** Visible label text rendered above (or beside, when `inline`) the input. */
  readonly label = input('');
  /** Accessible name when there is no visible label at all (`label` empty). */
  readonly ariaLabel = input('');
  /** Native `<input>` type, e.g. `'text'`, `'password'`, `'number'`. */
  readonly type = input('text');
  /** Placeholder text shown while the control is empty. */
  readonly placeholder = input('');
  /** Helper text displayed below the control and linked via `aria-describedby`. */
  readonly hint = input('');
  /** Validation error message; marks the control invalid and links via `aria-describedby`. */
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
  /** Marks the control as required (`required` attribute and `*` indicator). */
  readonly required = input(false);
  /** Disables interaction with the control. */
  readonly disabled = input(false);
  /** Shows the value but does not let the user edit it. Signal Forms sets it from `readonly()` rules. */
  readonly readonly = input(false);
  /** Current text value of the control (two-way). */
  readonly value = model('');
  /** Emits when the control loses focus. Signal Forms uses it to mark the field as touched. */
  readonly touch = output<void>();

  /** Visual variant for compact controls that should not draw their own box. */
  readonly variant = input<'default' | 'borderless'>('default');
  /** Horizontal alignment of the value text. */
  readonly align = input<'start' | 'center'>('start');

  /** Short text drawn inside the control before the value, e.g. `±`. */
  readonly prefix = input('');
  /** Short text drawn inside the control after the value, e.g. `XP` or `%`. */
  readonly unit = input('');
  /**
   * Space-separated ids of external elements that also describe the control, e.g. a help line
   * shared by several fields. They follow the field's own error and hint; duplicates are dropped.
   */
  readonly ariaDescribedBy = input('');

  /**
   * Lays the field out on a line of text or code, e.g. a blank in a snippet: the host flows
   * inline, the control takes the surrounding font at a compact height, a visible label sits
   * beside it, and the hint and error are kept for assistive technology only.
   */
  readonly inline = input(false, { transform: booleanAttribute });
  /** Hides the label visually; it still names the control through `<label for>`. */
  readonly labelHidden = input(false, { transform: booleanAttribute });
  /**
   * Width of the control in characters of its font (exact in a monospace font). Without it an
   * inline field fits its value or placeholder, and a block field takes the full width.
   */
  readonly chars = input<number | undefined, unknown>(undefined, { transform: charsAttribute });

  /**
   * Forwarded to the native `autocomplete` attribute, e.g. `username`,
   * `current-password` or `one-time-code`. Required by WCAG 1.3.5 so the browser
   * and assistive technology can identify the field's purpose.
   */
  readonly autocomplete = input('');
  /** Forwarded to the native `name` attribute, for plain form submission. */
  readonly name = input('');
  /** Forwarded to the native `inputmode`, e.g. `numeric` for a verification code. */
  readonly inputmode = input('');
  /** Forwarded to the native `minlength`. Omitted when undefined. */
  readonly minlength = input<number | undefined>(undefined);
  /** Forwarded to the native `maxlength`. Omitted when undefined. */
  readonly maxlength = input<number | undefined>(undefined);
  /** Forwarded to the native `min` (a number, or a `yyyy-mm-dd` / `HH:mm` string for dates and times). */
  readonly min = input<string | number | undefined>(undefined);
  /** Forwarded to the native `max`. */
  readonly max = input<string | number | undefined>(undefined);
  /** Forwarded to the native `step` (`'any'` allows any decimal). */
  readonly step = input<string | number | undefined>(undefined);

  /**
   * Adds a show/hide toggle to a `type="password"` field. Ignored for any other
   * type, since revealing a non-password control is meaningless.
   */
  readonly revealable = input(false);
  /** Accessible name of the toggle while the password is hidden. */
  readonly revealLabel = input('Mostrar contraseña');
  /** Accessible name of the toggle while the password is visible. */
  readonly hideLabel = input('Ocultar contraseña');

  /**
   * Draws − and + buttons around a `type="number"` field in place of the browser's spin arrows.
   * Ignored for other types and inline fields. The arrow keys still step the value.
   */
  readonly stepper = input(true, { transform: booleanAttribute });
  /** Accessible name of the − button. */
  readonly decreaseLabel = input('Disminuir');
  /** Accessible name of the + button. */
  readonly increaseLabel = input('Aumentar');

  /**
   * Amounts drawn as buttons under a `type="number"` field, e.g. `[10, 50, 100]` for a bid. Each
   * adds its amount to the value; a button whose amount would pass `max` is disabled. Ignored for
   * other types and inline fields.
   */
  readonly quickAmounts = input<readonly number[]>([]);
  /** Visible text of a quick amount button; `{amount}` is replaced by the amount. Amounts are added, so only positive ones are drawn. */
  readonly quickAmountLabel = input('+{amount}');
  /** Accessible name of a quick amount button, e.g. `'Sumar {amount} monedas'`. */
  readonly quickAmountAriaLabel = input('Sumar {amount}');
  /** Text of an extra button that sets the value to `max`, e.g. `'Todo'`. Empty hides it. */
  readonly maxAmountLabel = input('');
  /** Accessible name of the max button. Defaults to its visible text. */
  readonly maxAmountAriaLabel = input('');
  /** Announcement after a quick amount changes the value; `{value}` is replaced by the value. */
  readonly quickAmountAnnouncement = input('Valor: {value}');
  /** Draws the pixel coin inside the box, after the value, for amounts in coins. */
  readonly coin = input(false, { transform: booleanAttribute });
  /** Hidden text of the coin, read after the value like `unit` (`160, monedas`). */
  readonly coinLabel = input('monedas');
  /** Control size. `lg` is the large centred amount of a bid or a contribution. */
  readonly size = input<'md' | 'lg'>('md');

  private readonly revealed = signal(false);
  /** Last value set by a quick amount, read by the field's polite live region. */
  protected readonly announcement = signal('');
  /** Alternates a trailing no-break space so the same value is announced again. */
  private announcementTick = false;
  private readonly control = viewChild.required<ElementRef<HTMLInputElement>>('control');

  /** Width in characters handed to the styles as `--tpi-chars`; `null` keeps the default width. */
  readonly resolvedChars = computed(() => {
    const chars = this.chars();
    if (chars !== undefined) return chars;
    if (!this.inline()) return null;
    // One extra character keeps the caret clear of the last one typed. Code points, not UTF-16
    // units, so an emoji counts once.
    const typed = Array.from(this.value()).length;
    const hint = Array.from(this.placeholder()).length;
    return Math.max(MIN_INLINE_CHARS, typed, hint) + 1;
  });

  /** Whether a prefix or unit is drawn inside the control. */
  readonly hasAffix = computed(() => !!this.prefix() || !!this.unit() || this.coin());

  /** Whether the − and + buttons are rendered. */
  readonly showStepper = computed(
    () => this.stepper() && this.type() === 'number' && !this.inline(),
  );

  /** Whether the quick amount row is rendered. */
  readonly showQuickAmounts = computed(
    () =>
      this.type() === 'number' &&
      !this.inline() &&
      (this.quickAmounts().length > 0 || !!this.maxAmountLabel()),
  );

  /**
   * The quick amount buttons with their texts. A button is disabled when the value it would set
   * passes `max`, so a value already above `max` leaves only the max button to bring it back.
   */
  readonly quickButtons = computed(() => {
    const locked = this.disabled() || this.readonly();
    const max = this.maxOnGrid();
    const start = this.quickStart();
    return this.quickAmounts()
      .filter(amount => Number.isFinite(amount) && amount > 0)
      .map(amount => {
        const next = this.amountAfter(amount);
        return {
          amount,
          text: this.quickAmountLabel().replaceAll('{amount}', String(amount)),
          ariaLabel: this.quickAmountAriaLabel().replaceAll('{amount}', String(amount)),
          // Disabled past the top, and when the step grid leaves the value where it was.
          disabled: locked || (max !== null && next > max) || next <= start,
        };
      });
  });

  /**
   * The max button cannot act: it is locked, there is no numeric `max`, or the value is exactly
   * `max`. A value above `max` keeps it enabled, since it lowers the value back to `max`.
   */
  readonly maxAmountDisabled = computed(() => {
    const max = this.maxOnGrid();
    return this.disabled() || this.readonly() || max === null || toNumber(this.value()) === max;
  });

  /**
   * The highest value the quick amounts and the max button may set: `max`, lowered to the last
   * value on the `step` grid counted from `min` (else 0), so the native control never ends in
   * `stepMismatch`. `null` without a numeric `max`.
   */
  readonly maxOnGrid = computed(() => {
    const max = toNumber(this.max());
    if (max === null) return null;
    const step = toNumber(this.step());
    if (step === null || step <= 0) return max;
    const origin = toNumber(this.min()) ?? 0;
    const onGrid = origin + stepsBelow(max, origin, step) * step;
    return roundToOperands(onGrid, origin, step);
  });

  /** Coin size in px, one value for the template so the sizes cannot drift. */
  readonly coinSize = computed(() => (this.size() === 'lg' ? 24 : 18));

  /** The value is at `min`, so − has nothing to lower. */
  readonly atMin = computed(() => this.reaches(this.min(), (v, bound) => v <= bound));
  /** The value is at `max`, so + has nothing to raise. */
  readonly atMax = computed(() => this.reaches(this.max(), (v, bound) => v >= bound));

  /** Whether the show/hide toggle is rendered. */
  readonly showReveal = computed(() => this.revealable() && this.type() === 'password');

  /** Whether the password is currently visible. */
  readonly isRevealed = computed(() => this.showReveal() && this.revealed());

  /** `type` handed to the native control, swapped to `text` while revealed. */
  readonly resolvedType = computed(() => (this.isRevealed() ? 'text' : this.type()));

  /** Accessible name of the toggle for the current state. */
  readonly toggleLabel = computed(() =>
    this.isRevealed() ? this.hideLabel() : this.revealLabel(),
  );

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
  protected readonly showLabelInfo = computed(
    () => !!this.labelInfo() && !!this.label() && !this.labelHidden(),
  );

  /**
   * The descriptions the control points at: the error first, then the prefix and unit (so `250`
   * is read as `250, XP`), the hint, the label info and the external ids. `null` keeps the attribute off the
   * element.
   */
  readonly describedBy = computed(() =>
    idList(
      ...new Set([
        this.shownError() && this.errorId,
        this.prefix() && this.prefixId,
        this.coin() && this.coinLabel() && this.coinId,
        this.unit() && this.unitId,
        this.hint() && this.hintId,
        this.showLabelInfo() && this.labelInfoId,
        ...this.ariaDescribedBy().split(/\s+/),
      ]),
    ),
  );

  /** Moves focus to the native control, e.g. to return it after a confirmation dialog. */
  focus(options?: FocusOptions): void {
    this.control().nativeElement.focus(options);
  }

  /**
   * With a prefix or unit the slot draws the box, so a click on an affix or the padding lands
   * outside the native control. Forward it, leaving clicks on the control and the toggle alone.
   */
  protected onSlotClick(event: MouseEvent): void {
    if (this.hasAffix() && !(event.target as Element).closest('input, button')) {
      this.focus();
    }
  }

  /**
   * Steps the value by one `step` with the native `stepUp`/`stepDown`, which honour `min`, `max`
   * and `step`, and emits it as typing would.
   */
  stepBy(direction: 1 | -1): void {
    const control = this.control().nativeElement;
    if (direction > 0) control.stepUp();
    else control.stepDown();
    this.value.set(control.value);
    this.announcement.set('');
  }

  /** Adds a quick amount to the value, on the `step` grid and within `min`/`max`, and announces it. */
  addAmount(amount: number): void {
    this.setAmount(this.amountAfter(amount));
  }

  /** Sets the value to `max` (on the `step` grid). Does nothing without a numeric `max`. */
  setMaxAmount(): void {
    const max = this.maxOnGrid();
    if (max !== null) this.setAmount(max);
  }

  /** Writes the typed text and drops the last announcement, which no longer matches the value. */
  protected onInput(text: string): void {
    this.value.set(text);
    this.announcement.set('');
  }

  /**
   * The value a quick amount sets before clamping to `max`. It starts from the value, or from
   * `min` (else 0) when the value is empty or below `min`, snaps to the `step` grid counted from
   * `min` (else 0), and rounds to the decimals in play so `0.1 + 0.2` stays `0.3`.
   */
  private amountAfter(amount: number): number {
    const start = this.quickStart();
    const step = toNumber(this.step());
    const origin = toNumber(this.min()) ?? 0;
    let next = start + amount;
    // Down to the grid, so an amount never adds more than it says.
    if (step !== null && step > 0) next = origin + stepsBelow(next, origin, step) * step;
    return roundToOperands(next, start, amount, origin, ...(step === null ? [] : [step]));
  }

  /** Where a quick amount starts: the value, or `min` (else 0) when it is empty or below `min`. */
  private quickStart(): number {
    const min = toNumber(this.min());
    const current = toNumber(this.value());
    if (current === null) return min ?? 0;
    return min !== null ? Math.max(current, min) : current;
  }

  private setAmount(next: number): void {
    const max = this.maxOnGrid();
    const min = toNumber(this.min());
    let value = next;
    // `max` last, so a misconfigured `min` above `max` never leaves the value above `max`.
    if (min !== null) value = Math.max(value, min);
    if (max !== null) value = Math.min(value, max);
    const text = String(value);
    this.value.set(text);
    this.announcementTick = !this.announcementTick;
    const announcement = this.quickAmountAnnouncement().replaceAll('{value}', text);
    this.announcement.set(this.announcementTick ? announcement : `${announcement}\u00a0`);
  }

  private reaches(
    bound: string | number | undefined,
    past: (value: number, bound: number) => boolean,
  ): boolean {
    const value = toNumber(this.value());
    const limit = toNumber(bound);
    return value !== null && limit !== null && past(value, limit);
  }

  /** Toggles the password between hidden and visible. */
  toggleReveal(): void {
    this.revealed.update(revealed => !revealed);
  }
}
