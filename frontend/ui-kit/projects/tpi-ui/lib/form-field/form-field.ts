import {
  afterEveryRender,
  ChangeDetectionStrategy,
  Component,
  ElementRef,
  inject,
  input,
  signal,
} from '@angular/core';
import { idList, uniqueId } from '../a11y/ids';

/** Native and ARIA controls the field wires; the first match inside the field wins. */
const CONTROL_SELECTOR = [
  'input:not([type="hidden"])',
  'select',
  'textarea',
  '[role="combobox"]',
  '[role="textbox"]',
  '[role="spinbutton"]',
  '[role="slider"]',
  '[role="switch"]',
].join(',');

/**
 * Label, hint, error and required marking around a projected form control.
 *
 * Project one control (a native `input`, `select` or `textarea`, or any element with a matching
 * ARIA role). The field gives it an `id` when it has none, points the label at it, merges the
 * hint and error ids into its `aria-describedby`, and sets `aria-invalid` while `error` is set.
 * The message area is a polite live region, so a new error is announced without moving focus.
 *
 * @example
 * ```html
 * <generic-form-field label="Email" hint="We never share it" [error]="emailError()" [required]="true">
 *   <input class="tpi-control" type="email" />
 * </generic-form-field>
 * ```
 */
@Component({
  selector: 'generic-form-field',
  changeDetection: ChangeDetectionStrategy.OnPush,
  template: `
    <div class="tpi-field">
      @if (label()) {
        <label [attr.for]="controlId()" [class.tpi-req]="required()">{{ label() }}</label>
      }
      <ng-content />
      <div class="tpi-messages" aria-live="polite">
        @if (error()) {
          <span class="tpi-err" [id]="errorId">{{ error() }}</span>
        }
        @if (hint()) {
          <span class="tpi-hint" [id]="hintId">{{ hint() }}</span>
        }
      </div>
    </div>
  `,
  host: { '[style.display]': '"block"' },
})
export class GenericFormField {
  private readonly host = inject<ElementRef<HTMLElement>>(ElementRef);
  private readonly uid = uniqueId('generic-form-field');

  /** `id` given to the projected control when it has none. */
  readonly fallbackControlId = `${this.uid}-control`;
  /** `id` of the hint text, referenced by the control's `aria-describedby`. */
  readonly hintId = `${this.uid}-hint`;
  /** `id` of the error text, referenced by the control's `aria-describedby`. */
  readonly errorId = `${this.uid}-error`;

  /** Visible label text. Without it the control needs its own accessible name. */
  readonly label = input('');
  /** Helper text shown below the control and linked via `aria-describedby`. */
  readonly hint = input('');
  /** Validation error; marks the control invalid and is announced politely. */
  readonly error = input('');
  /** Adds the required marker to the label and `aria-required` to the control. */
  readonly required = input(false);

  private readonly wiredId = signal<string | null>(null);
  /** `id` of the projected control the label points at, or `null` before one is found. */
  readonly controlId = this.wiredId.asReadonly();

  private wired: HTMLElement | null = null;
  private ownsInvalid = false;
  private ownsRequired = false;

  constructor() {
    afterEveryRender(() => this.wire());
  }

  private foreignIds(control: HTMLElement): string[] {
    const own = new Set([this.errorId, this.hintId]);
    return (control.getAttribute('aria-describedby') ?? '')
      .split(/\s+/)
      .filter(token => token && !own.has(token));
  }

  private wire(): void {
    const control = this.host.nativeElement.querySelector<HTMLElement>(CONTROL_SELECTOR);
    if (this.wired && this.wired !== control) this.release(this.wired);
    this.wired = control;
    if (!control) {
      this.wiredId.set(null);
      return;
    }
    if (!control.id) control.id = this.fallbackControlId;
    this.wiredId.set(control.id);

    this.setAttribute(
      control,
      'aria-describedby',
      idList(...this.foreignIds(control), this.error() && this.errorId, this.hint() && this.hintId),
    );

    if (this.error()) {
      if (!control.hasAttribute('aria-invalid')) this.ownsInvalid = true;
      if (this.ownsInvalid) control.setAttribute('aria-invalid', 'true');
    } else if (this.ownsInvalid) {
      control.removeAttribute('aria-invalid');
      this.ownsInvalid = false;
    }

    if (this.required() && !control.hasAttribute('required')) {
      if (!control.hasAttribute('aria-required')) this.ownsRequired = true;
      if (this.ownsRequired) control.setAttribute('aria-required', 'true');
    } else if (this.ownsRequired) {
      control.removeAttribute('aria-required');
      this.ownsRequired = false;
    }
  }

  private release(control: HTMLElement): void {
    this.setAttribute(control, 'aria-describedby', idList(...this.foreignIds(control)));
    if (this.ownsInvalid) control.removeAttribute('aria-invalid');
    if (this.ownsRequired) control.removeAttribute('aria-required');
    if (control.id === this.fallbackControlId) control.removeAttribute('id');
    this.ownsInvalid = false;
    this.ownsRequired = false;
  }

  private setAttribute(control: HTMLElement, name: string, value: string | null): void {
    if (value === null) control.removeAttribute(name);
    else control.setAttribute(name, value);
  }
}
