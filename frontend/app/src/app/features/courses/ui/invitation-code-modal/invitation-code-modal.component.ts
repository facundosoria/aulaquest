import {
  ChangeDetectionStrategy,
  Component,
  computed,
  ElementRef,
  inject,
  input,
  linkedSignal,
  output,
  signal,
  viewChild,
} from '@angular/core';

import { GenericButton, GenericCallout, GenericInput, GenericModal } from '@2026-p4-fe/ui';

import { OverlayFocusDirective } from '../../../../core/a11y/overlay-focus.directive';
import { I18nPort, TPipe } from '../../../../core/i18n';

/**
 * Same limit as the backend contract (`SetInvitationCodeRequest`). Checked on the
 * trimmed value: surrounding spaces do not count, so no native `maxlength` is set.
 */
export const INVITATION_CODE_MAX_LENGTH = 20;

/** One character a custom code may contain: ASCII letter, digit, '-' or '_'. */
const ALLOWED_CHAR = /^[A-Za-z0-9_-]$/;

/**
 * Upper-cases only ASCII letters, so the field shows the code as it will be stored.
 * `toUpperCase()` alone would turn characters such as 'ı' into a valid 'I'.
 */
function upperAscii(value: string): string {
  return value.replace(/[a-z]/g, letter => letter.toUpperCase());
}

/**
 * Modal where a professor or manager types a custom invitation code instead of a
 * random one. The format is checked live, while typing, so an invalid code is
 * flagged before it is sent; the backend stays the source of truth.
 */
@Component({
  selector: 'app-invitation-code-modal',
  standalone: true,
  imports: [
    OverlayFocusDirective,
    GenericButton,
    GenericCallout,
    GenericInput,
    GenericModal,
    TPipe,
  ],
  template: `
    <generic-modal
      [closeLabel]="'common.actions.close' | t"
      [open]="true"
      [title]="'courses.header.codeModalTitle' | t"
      [subtitle]="'courses.header.codeModalSubtitle' | t"
      size="sm"
      [dismissable]="!submitting()"
      (closed)="cancelled.emit()"
    >
      <form class="code-form" novalidate (submit)="submit($event)">
        @if (visibleRequestError()) {
          <generic-callout tone="danger" [title]="'courses.header.codeSaveErrorTitle' | t">
            <p>{{ visibleRequestError() }}</p>
          </generic-callout>
        }

        <generic-input
          cdkFocusInitial
          name="invitationCode"
          autocomplete="off"
          [label]="'courses.header.codeLabel' | t"
          [placeholder]="'courses.header.codePlaceholder' | t"
          [hint]="hint()"
          [error]="visibleCodeError()"
          [required]="true"
          [disabled]="submitting()"
          [value]="code()"
          (valueChange)="onCodeChange($event)"
        />

        <div class="modal-actions">
          <generic-button
            type="button"
            variant="ghost"
            [disabled]="submitting()"
            (click)="cancelled.emit()"
          >
            {{ 'courses.common.cancel' | t }}
          </generic-button>
          <generic-button type="submit" variant="primary" [disabled]="!canSave()">
            {{ (submitting() ? 'courses.common.saving' : 'courses.header.save') | t }}
          </generic-button>
        </div>
      </form>
    </generic-modal>
  `,
  styles: `
    .code-form {
      display: grid;
      gap: 1rem;
    }

    .modal-actions {
      display: flex;
      justify-content: flex-end;
      gap: 0.75rem;
    }

    @media (max-width: 32rem) {
      .modal-actions {
        flex-direction: column-reverse;
      }
    }
  `,
  changeDetection: ChangeDetectionStrategy.OnPush,
})
export class InvitationCodeModalComponent {
  private readonly i18n = inject(I18nPort);
  private readonly host = inject<ElementRef<HTMLElement>>(ElementRef);
  private readonly codeInput = viewChild.required(GenericInput);

  /** Code the cohort holds today, used to prefill the field. */
  readonly currentCode = input('');
  /** Whether the save request is in flight. */
  readonly submitting = input(false);
  /** Message returned by the backend for the last attempt (e.g. code already in use). */
  readonly requestError = input('');

  /** Emits the trimmed, upper-cased code once it passes the local checks. */
  readonly submitted = output<string>();
  readonly cancelled = output<void>();

  readonly maxLength = INVITATION_CODE_MAX_LENGTH;

  /** Value shown in the field, kept upper-cased while typing. */
  readonly code = linkedSignal(() => upperAscii(this.currentCode()));

  /** Set on the first edit or submit attempt; errors stay hidden until then. */
  private readonly touched = signal(false);

  /** Backend error, hidden again as soon as the user edits the code. */
  readonly visibleRequestError = linkedSignal(() => this.requestError());

  private readonly normalized = computed(() => this.code().trim());

  /** Format error for the current value, or '' when it is valid. */
  readonly codeError = computed(() => {
    const value = this.normalized();
    if (!value) {
      return this.i18n.t('courses.header.codeRequired');
    }
    if (value.length > this.maxLength) {
      return this.i18n.t('courses.header.codeTooLong', { max: this.maxLength });
    }
    const invalid = [...value].find(char => !ALLOWED_CHAR.test(char));
    if (invalid !== undefined) {
      return /\s/.test(invalid)
        ? this.i18n.t('courses.header.codeNoSpaces')
        : this.i18n.t('courses.header.codeInvalidChars', { char: invalid });
    }
    return '';
  });

  /** The error is shown live, but only after the user starts editing. */
  readonly visibleCodeError = computed(() => (this.touched() ? this.codeError() : ''));

  /** Whether the value is the cohort's current code (nothing to save). */
  readonly isUnchanged = computed(
    () => this.normalized() === upperAscii(this.currentCode()).trim(),
  );

  /** Explains why Save is disabled while the field still holds the current code. */
  readonly hint = computed(() =>
    this.isUnchanged()
      ? this.i18n.t('courses.header.codeUnchanged')
      : this.i18n.t('courses.header.codeHint', { max: this.maxLength }),
  );

  readonly canSave = computed(() => !this.submitting() && !this.codeError() && !this.isUnchanged());

  onCodeChange(value: string): void {
    const upper = upperAscii(value);
    if (upper !== value) {
      this.showInControl(upper);
    }
    this.touched.set(true);
    this.visibleRequestError.set('');
    this.code.set(upper);
  }

  submit(event: Event): void {
    event.preventDefault();
    this.touched.set(true);
    if (!this.canSave()) {
      return;
    }
    this.submitted.emit(this.normalized());
  }

  /**
   * Writes the upper-cased text back into the native control, keeping the caret.
   * The `[value]` binding alone misses it when the upper-cased text equals the
   * previous one (typing 'a' over 'A'), and would move the caret to the end.
   */
  private showInControl(upper: string): void {
    this.codeInput().value.set(upper);
    const control = this.host.nativeElement.querySelector('input');
    if (control) {
      const caret = control.selectionStart;
      control.value = upper;
      control.setSelectionRange(caret, caret);
    }
  }
}
