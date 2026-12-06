import {
  ChangeDetectionStrategy,
  Component,
  effect,
  inject,
  input,
  model,
  output,
  untracked,
} from '@angular/core';
import { FormBuilder, ReactiveFormsModule, Validators } from '@angular/forms';

import {
  GenericButtonStyle,
  GenericCallout,
  GenericDrawer,
  GenericInput,
  GenericTextarea,
} from '@2026-p4-fe/ui';

import { OverlayFocusDirective } from '../../../../core/a11y/overlay-focus.directive';
import { TPipe } from '../../../../core/i18n';
import type { CreateWhitelistRequest } from '../../../admin/data-access/admin-users.model';

/** Mirrors the backend column (`whitelist_requests.reason` is VARCHAR(500)). */
const REASON_MAX_LENGTH = 500;

/**
 * Form that asks for a teacher's email to be enabled, hosted in a side drawer. It only
 * validates and emits; the host sends the request, shows the failure and closes it.
 */
@Component({
  selector: 'app-whitelist-request-drawer',
  changeDetection: ChangeDetectionStrategy.OnPush,
  imports: [
    ReactiveFormsModule,
    GenericButtonStyle,
    GenericCallout,
    GenericDrawer,
    GenericInput,
    GenericTextarea,
    OverlayFocusDirective,
    TPipe,
  ],
  template: `
    <generic-drawer
      [open]="open()"
      (openChange)="open.set($event)"
      side="right"
      [dismissable]="!saving()"
      [title]="'profile.whitelistRequest.title' | t"
      [subtitle]="'profile.whitelistRequest.lead' | t"
      [closeLabel]="'common.actions.close' | t"
    >
      <form
        id="whitelist-request-form"
        class="request"
        novalidate
        [formGroup]="form"
        (ngSubmit)="submit()"
      >
        @if (errorMessage(); as message) {
          <generic-callout
            tone="danger"
            [live]="true"
            [title]="'profile.whitelistRequest.errorTitle' | t"
          >
            {{ message }}
          </generic-callout>
        }

        <generic-input
          [label]="'profile.whitelistRequest.emailLabel' | t"
          type="email"
          [required]="true"
          [disabled]="saving()"
          [value]="form.controls.email.value"
          (valueChange)="form.controls.email.setValue($event)"
          (focusout)="form.controls.email.markAsTouched()"
          [error]="
            form.controls.email.invalid && form.controls.email.touched
              ? ('profile.whitelistRequest.errors.emailInvalid' | t)
              : ''
          "
        />
        <generic-textarea
          [label]="'profile.whitelistRequest.reasonLabel' | t"
          [rows]="4"
          [required]="true"
          [maxLength]="reasonMaxLength"
          [showCount]="true"
          [countLabel]="'profile.whitelistRequest.reasonCount' | t"
          [placeholder]="'profile.whitelistRequest.reasonPlaceholder' | t"
          [disabled]="saving()"
          [value]="form.controls.reason.value"
          (valueChange)="form.controls.reason.setValue($event)"
          (focusout)="form.controls.reason.markAsTouched()"
          [error]="reasonError() | t"
        />
      </form>

      <div footer class="request-actions">
        <button
          genericButton
          type="button"
          variant="ghost"
          [disabled]="saving()"
          (click)="cancel()"
        >
          {{ 'common.actions.cancel' | t }}
        </button>
        <button
          genericButton
          type="submit"
          form="whitelist-request-form"
          variant="primary"
          [disabled]="saving()"
        >
          {{
            (saving() ? 'profile.whitelistRequest.sending' : 'profile.whitelistRequest.submit') | t
          }}
        </button>
      </div>
    </generic-drawer>
  `,
  styleUrl: './whitelist-request-drawer.component.css',
})
export class WhitelistRequestDrawerComponent {
  private readonly fb = inject(FormBuilder);

  protected readonly reasonMaxLength = REASON_MAX_LENGTH;

  /** Whether the drawer is on screen. */
  readonly open = model(false);

  /** Whether the request is being sent. */
  readonly saving = input(false);

  /** Translated message of a failed send, or `null`. */
  readonly errorMessage = input<string | null>(null);

  /** The valid request the user submitted. */
  readonly submitted = output<CreateWhitelistRequest>();

  protected readonly form = this.fb.nonNullable.group({
    email: ['', [Validators.required, Validators.email]],
    reason: ['', [Validators.required, Validators.maxLength(REASON_MAX_LENGTH)]],
  });

  constructor() {
    // A closed drawer starts the next request from an empty form.
    effect(() => {
      if (!this.open()) untracked(() => this.form.reset());
    });
  }

  /** Translation key of the reason's error once touched, or `''` while it is valid. */
  protected reasonError(): string {
    const control = this.form.controls.reason;
    if (!control.touched) return '';
    if (control.hasError('maxlength')) return 'profile.whitelistRequest.errors.reasonTooLong';
    return control.invalid ? 'profile.whitelistRequest.errors.reasonRequired' : '';
  }

  /** Closes the drawer unless the request is in flight: its answer would land on a closed form. */
  protected cancel(): void {
    if (this.saving()) return;
    this.open.set(false);
  }

  protected submit(): void {
    if (this.form.invalid || this.saving()) {
      this.form.markAllAsTouched();
      return;
    }
    this.submitted.emit(this.form.getRawValue());
  }
}
