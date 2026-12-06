import { Signal, WritableSignal, computed, linkedSignal } from '@angular/core';
import { GenericInput } from '@2026-p4-fe/ui';

import { I18nPort } from '../../../../core/i18n';

export type StrictIntRejectionCause = 'priceSpecialCharacters' | 'priceOverLimit' | null;

export interface StrictIntFieldOptions {
  readonly value: WritableSignal<string>;
  readonly inputRef: Signal<GenericInput | undefined>;
  readonly maxDigits: number | (() => number);
  readonly fieldName: string;
  readonly rawError: () => string;
  readonly touch: (field: string) => void;
  readonly visibleError: (field: string, raw: string) => string;
  readonly i18n: I18nPort;
  readonly isAllowedSpecial?: (value: string) => boolean;
  readonly extraGuidance?: (rejection: string) => string;
  /** Message for a refused over-the-limit keystroke; defaults to the coin price ceiling. */
  readonly overLimitMessage?: () => string;
}

/**
 * Controller for numeric text fields that strictly reject non-digit input,
 * emit accessible live region announcements, and preserve clean model values.
 */
export class StrictIntField {
  readonly rejectionCause: WritableSignal<StrictIntRejectionCause>;
  readonly rejection: Signal<string>;
  readonly error: Signal<string>;

  constructor(private readonly options: StrictIntFieldOptions) {
    this.rejectionCause = linkedSignal({
      source: options.value,
      computation: (): StrictIntRejectionCause => null,
    });

    this.rejection = computed(() => {
      options.i18n.lang();
      const cause = this.rejectionCause();
      if (cause === 'priceOverLimit' && options.overLimitMessage) return options.overLimitMessage();
      return cause ? options.i18n.t(`marketplace.offerForm.error.${cause}`) : '';
    });

    this.error = computed(() => {
      options.i18n.lang();
      const raw = options.rawError();
      const fieldError =
        options.visibleError(options.fieldName, raw) || (options.value() ? raw : '');
      const rejection = this.rejection();
      const guidance =
        fieldError || (options.extraGuidance ? options.extraGuidance(rejection) : '');
      return [guidance, rejection].filter(Boolean).join(' ');
    });
  }

  canInsert(value: string): boolean {
    const max =
      typeof this.options.maxDigits === 'function'
        ? this.options.maxDigits()
        : this.options.maxDigits;
    return (
      new RegExp(`^[0-9]{0,${max}}$`).test(value) ||
      (this.options.isAllowedSpecial?.(value) ?? false)
    );
  }

  onKeydown(event: KeyboardEvent): void {
    if (event.key.length !== 1 || event.ctrlKey || event.metaKey || event.altKey) return;
    this.rejectInsertion(event, event.key);
  }

  onPaste(event: ClipboardEvent): void {
    this.rejectInsertion(event, event.clipboardData?.getData('text') ?? '');
  }

  onBeforeInput(event: Event): void {
    if (
      !(event instanceof InputEvent) ||
      !event.inputType.startsWith('insert') ||
      event.data === null
    ) {
      return;
    }
    this.rejectInsertion(event, event.data);
  }

  onInput(event: Event): void {
    if (!(event.target instanceof HTMLInputElement)) return;
    const value = event.target.value;
    const deleting = event instanceof InputEvent && event.inputType.startsWith('delete');
    this.options.touch(this.options.fieldName);
    if (
      this.canInsert(value) ||
      (deleting && /^[0-9]*$/.test(value) && value.length < this.options.value().length)
    ) {
      this.options.value.set(value);
      this.rejectionCause.set(null);
    } else {
      this.setRejection(value);
    }
    this.options.inputRef()?.value.set(this.options.value());
    event.target.value = this.options.value();
  }

  private setRejection(value: string): void {
    this.rejectionCause.set(/[^0-9]/.test(value) ? 'priceSpecialCharacters' : 'priceOverLimit');
  }

  private rejectInsertion(event: Event, inserted: string): void {
    const target = event.target;
    const value = target instanceof HTMLInputElement ? target.value : this.options.value();
    const start =
      target instanceof HTMLInputElement ? (target.selectionStart ?? value.length) : value.length;
    const end = target instanceof HTMLInputElement ? (target.selectionEnd ?? start) : start;
    const next = value.slice(0, start) + inserted + value.slice(end);
    if (!this.canInsert(next)) {
      event.preventDefault();
      this.setRejection(next);
    }
  }
}
