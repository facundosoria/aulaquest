import {
  AfterViewInit,
  ChangeDetectionStrategy,
  Component,
  computed,
  effect,
  ElementRef,
  inject,
  input,
  output,
  signal,
} from '@angular/core';
import { FormControl, FormGroup, NonNullableFormBuilder, Validators } from '@angular/forms';

import {
  GenericButton,
  GenericButtonStyle,
  GenericCallout,
  GenericInput,
  GenericModal,
  GenericSelect,
  GenericSelectOption,
  GenericTextarea,
} from '@2026-p4-fe/ui';

import { OverlayFocusDirective } from '../../../../core/a11y/overlay-focus.directive';
import {
  CreateNotificationTriggerRequest,
  NotificationChannel,
  NotificationTrigger,
  TriggerStatus,
  UpdateNotificationTriggerRequest,
} from '../../data-access/notification-trigger.models';
import { NotificationTriggerService } from '../../data-access/notification-trigger.service';
import { errorCode, userErrorMessage } from '../../../../core/http/user-error-message';
import { I18nPort, TPipe } from '../../../../core/i18n';

/** Pattern for uppercase snake_case trigger identifiers */
const UPPER_SNAKE_CASE_REGEX = /^[A-Z][A-Z0-9_]*$/;
/** Non-whitespace character pattern */
const NON_WHITESPACE_REGEX = /.*\S.*/;

interface TriggerForm {
  triggerId: FormControl<string>;
  triggerName: FormControl<string>;
  templateId: FormControl<string>;
  status: FormControl<TriggerStatus>;
  channel: FormControl<NotificationChannel>;
  modificationReason: FormControl<string>;
}

/**
 * Reusable modal form component supporting CREATE and EDIT modes for notification triggers.
 * Enforces client-side validation, immutable trigger identifiers during edit,
 * mandatory audit modification reasons and resilient backend error handling (T17, T18, T19).
 * Built on `GenericModal` and the kit fields: focus in, trap, Esc and focus return come from the
 * kit and `OverlayFocusDirective`; the reactive form keeps owning the values and validation.
 */
@Component({
  selector: 'app-trigger-form-modal',
  standalone: true,
  imports: [
    GenericButton,
    GenericButtonStyle,
    GenericCallout,
    GenericInput,
    GenericModal,
    GenericSelect,
    GenericTextarea,
    OverlayFocusDirective,
    TPipe,
  ],
  template: `
    <generic-modal
      [open]="true"
      size="md"
      [title]="
        (mode() === 'create' ? 'admin.triggers.form.titleCreate' : 'admin.triggers.form.titleEdit')
          | t
      "
      [closeLabel]="'admin.triggers.form.close' | t"
      [dismissable]="!isSubmitting()"
      (closed)="onCancel()"
    >
      <form
        id="trigger-form"
        class="trigger-form"
        novalidate
        (submit)="$event.preventDefault(); onSubmit()"
      >
        @if (errorMessage()) {
          <generic-callout
            id="form-server-error"
            class="error-banner"
            tone="danger"
            [title]="'admin.triggers.catalog.operationErrorTitle' | t"
          >
            {{ errorMessage() }}
          </generic-callout>
        }

        <generic-input
          class="field-trigger-id"
          [label]="'admin.triggers.form.idLabel' | t"
          [placeholder]="'admin.triggers.form.idPlaceholder' | t"
          [required]="true"
          [value]="form.controls.triggerId.value"
          [disabled]="form.controls.triggerId.disabled"
          [hint]="mode() === 'edit' ? ('admin.triggers.form.idHint' | t) : ''"
          [error]="triggerIdError()"
          (valueChange)="onFieldChange('triggerId', $event)"
        />

        <generic-input
          class="field-trigger-name"
          [label]="'admin.triggers.form.nameLabel' | t"
          [placeholder]="'admin.triggers.form.namePlaceholder' | t"
          [required]="true"
          [value]="form.controls.triggerName.value"
          [disabled]="form.controls.triggerName.disabled"
          [hint]="mode() === 'edit' ? ('admin.triggers.form.nameHint' | t) : ''"
          [error]="isFieldInvalid('triggerName') ? ('admin.triggers.form.nameRequired' | t) : ''"
          (valueChange)="onFieldChange('triggerName', $event)"
        />

        <div class="template-field">
          @if (mode() === 'edit' && trigger()?.templateId) {
            <p class="current-template-box">
              <span class="current-template-label">
                {{ 'admin.triggers.form.currentTemplate' | t }}
              </span>
              <span class="current-template-value">
                {{ 'admin.triggers.catalog.assigned' | t }}
              </span>
            </p>
          }
          <generic-input
            class="field-template-id"
            [label]="
              (mode() === 'edit'
                ? 'admin.triggers.form.templateLabelEdit'
                : 'admin.triggers.form.templateLabelCreate'
              ) | t
            "
            [placeholder]="'admin.triggers.form.templatePlaceholder' | t"
            [required]="true"
            [value]="form.controls.templateId.value"
            [error]="
              isFieldInvalid('templateId') ? ('admin.triggers.form.templateRequired' | t) : ''
            "
            (valueChange)="onFieldChange('templateId', $event)"
          />
        </div>

        <!-- Notifications creates every trigger ACTIVO on IN_APP and never changes the channel:
             status is only editable after creation, and the channel is shown, not sent. -->
        @if (mode() === 'edit') {
          <div class="form-row">
            <generic-select
              class="field-status"
              [label]="'admin.triggers.form.statusLabel' | t"
              [required]="true"
              [options]="statusOptions()"
              [value]="form.controls.status.value"
              [hint]="trigger()?.systemRequired ? ('admin.triggers.form.statusHintLocked' | t) : ''"
              (valueChange)="onFieldChange('status', $event)"
            />

            <generic-select
              class="field-channel"
              [label]="'admin.triggers.form.channelLabel' | t"
              [options]="channelOptions()"
              [value]="form.controls.channel.value"
              [disabled]="true"
            />
          </div>
        } @else {
          <p class="create-defaults-hint">{{ 'admin.triggers.form.createDefaultsHint' | t }}</p>
        }

        <generic-textarea
          class="field-reason"
          [label]="'admin.triggers.form.reasonLabel' | t"
          [placeholder]="'admin.triggers.form.reasonPlaceholder' | t"
          [required]="true"
          [rows]="3"
          [value]="form.controls.modificationReason.value"
          [error]="
            isFieldInvalid('modificationReason') ? ('admin.triggers.form.reasonRequired' | t) : ''
          "
          (valueChange)="onFieldChange('modificationReason', $event)"
        />
      </form>

      <div footer class="modal-footer">
        <generic-button variant="ghost" [disabled]="isSubmitting()" (click)="onCancel()">
          {{ 'common.actions.cancel' | t }}
        </generic-button>
        <!-- The footer slot sits outside the <form>: a native submit button tied to it with
             form="trigger-form" keeps Enter in any field submitting the form. -->
        <button
          genericButton
          type="submit"
          form="trigger-form"
          variant="primary"
          [disabled]="isSubmitting()"
          [attr.aria-label]="
            (mode() === 'create'
              ? 'admin.triggers.form.createAria'
              : 'admin.triggers.form.saveAria'
            ) | t
          "
        >
          @if (isSubmitting()) {
            {{ 'admin.triggers.form.saving' | t }}
          } @else {
            {{
              (mode() === 'create' ? 'admin.triggers.form.create' : 'admin.triggers.form.save') | t
            }}
          }
        </button>
      </div>
    </generic-modal>
  `,
  styles: [
    `
      .trigger-form {
        display: grid;
        gap: var(--space-4);
      }

      .template-field {
        display: grid;
        gap: var(--space-2);
      }

      .form-row {
        display: grid;
        grid-template-columns: repeat(auto-fit, minmax(min(12rem, 100%), 1fr));
        gap: var(--space-4);
      }

      .current-template-box {
        display: flex;
        flex-wrap: wrap;
        align-items: center;
        gap: var(--space-2);
        margin: 0;
        font-size: var(--fs-small);
      }

      .create-defaults-hint {
        margin: 0;
        font-size: var(--fs-small);
        color: var(--tpi-text-secondary);
      }

      .current-template-label {
        color: var(--tpi-text-secondary);
      }

      .current-template-value {
        color: var(--tpi-text);
      }

      .modal-footer {
        display: flex;
        flex-wrap: wrap;
        justify-content: flex-end;
        gap: var(--space-3);
      }
    `,
  ],
  changeDetection: ChangeDetectionStrategy.OnPush,
})
export class TriggerFormModalComponent implements AfterViewInit {
  private readonly fb = inject(NonNullableFormBuilder);
  private readonly triggerService = inject(NotificationTriggerService);
  private readonly i18n = inject(I18nPort);

  /** Mode of operation: create new trigger or edit existing */
  readonly mode = input.required<'create' | 'edit'>();

  /** Current trigger data when in 'edit' mode */
  readonly trigger = input<NotificationTrigger | null>(null);

  /** Emitted when creation or edition completes successfully */
  readonly saved = output<void>();

  /** Emitted when the user cancels or closes the dialog */
  readonly cancelled = output<void>();

  /** Submission in progress indicator */
  readonly isSubmitting = signal(false);

  /** Server error message banner */
  /** Builds the banner text; read inside `errorMessage` so it follows the language. */
  readonly errorSource = signal<(() => string) | null>(null);
  readonly errorMessage = computed(() => this.errorSource()?.() ?? null);

  private readonly host = inject<ElementRef<HTMLElement>>(ElementRef);

  /** Options of the channel select. */
  readonly channelOptions = computed<GenericSelectOption[]>(() => {
    this.i18n.lang();
    return [{ value: 'IN_APP', label: this.i18n.t('admin.triggers.catalog.channelInApp') }];
  });

  /** Options of the status select: a mandatory trigger cannot be paused. */
  readonly statusOptions = computed<GenericSelectOption[]>(() => {
    this.i18n.lang();
    const locked = this.trigger()?.systemRequired ?? false;
    return [
      { value: 'ACTIVO', label: this.i18n.t('admin.triggers.catalog.statusValue.ACTIVO') },
      {
        value: 'INACTIVO',
        label: this.i18n.t(
          locked
            ? 'admin.triggers.form.statusInactiveLocked'
            : 'admin.triggers.catalog.statusValue.INACTIVO',
        ),
        disabled: locked,
      },
    ];
  });

  /** Reactive form definition */
  readonly form: FormGroup<TriggerForm> = this.fb.group({
    triggerId: ['', [Validators.required, Validators.pattern(UPPER_SNAKE_CASE_REGEX)]],
    triggerName: ['', [Validators.required, Validators.pattern(NON_WHITESPACE_REGEX)]],
    templateId: ['', [Validators.required, Validators.pattern(NON_WHITESPACE_REGEX)]],
    status: ['ACTIVO' as TriggerStatus, [Validators.required]],
    channel: ['IN_APP' as NotificationChannel, [Validators.required]],
    modificationReason: ['', [Validators.required, Validators.pattern(NON_WHITESPACE_REGEX)]],
  });

  constructor() {
    // Populate or adapt the form based on mode and trigger inputs
    effect(() => {
      const currentMode = this.mode();
      const currentTrigger = this.trigger();

      if (currentMode === 'edit' && currentTrigger) {
        this.form.controls.triggerId.setValue(currentTrigger.triggerId);
        this.form.controls.triggerId.disable();
        this.form.controls.triggerName.setValue(currentTrigger.triggerName);
        this.form.controls.triggerName.disable();
        this.form.controls.templateId.setValue(currentTrigger.templateId);
        this.form.controls.status.setValue(currentTrigger.status);
        this.form.controls.channel.setValue(currentTrigger.channel);
        this.form.controls.modificationReason.setValue('');
      } else {
        this.form.controls.triggerId.enable();
        this.form.controls.triggerName.enable();
      }
    });
  }

  ngAfterViewInit(): void {
    // Move focus to the first editable field (A11Y-13). Runs after the overlay's own initial
    // focus, which would otherwise land on the close button.
    setTimeout(() => {
      const field = this.mode() === 'create' ? '.field-trigger-id' : '.field-trigger-name';
      this.host.nativeElement.querySelector<HTMLElement>(`${field} input`)?.focus();
    });
  }

  /** Writes a value typed in a kit field into the form, which owns validation. */
  onFieldChange(field: keyof TriggerForm, value: string): void {
    const control = this.form.get(field);
    control?.setValue(value);
    control?.markAsDirty();
  }

  /** Error text of the trigger id field, empty while it is valid or untouched. */
  triggerIdError(): string {
    if (!this.isFieldInvalid('triggerId')) {
      return '';
    }
    return this.i18n.t(
      this.form.controls.triggerId.errors?.['required']
        ? 'admin.triggers.form.idRequired'
        : 'admin.triggers.form.idFormat',
    );
  }

  /**
   * Helper to determine whether a form field should visually display validation errors.
   */
  isFieldInvalid(fieldName: keyof TriggerForm): boolean {
    const control = this.form.get(fieldName);
    return !!control && control.invalid && (control.dirty || control.touched);
  }

  /**
   * Handles user submission of the form.
   */
  onSubmit(): void {
    this.errorSource.set(null);

    if (this.form.invalid) {
      this.form.markAllAsTouched();
      return;
    }

    this.isSubmitting.set(true);

    if (this.mode() === 'create') {
      const payload: CreateNotificationTriggerRequest = {
        triggerId: this.form.controls.triggerId.value.trim(),
        triggerName: this.form.controls.triggerName.value.trim(),
        templateId: this.form.controls.templateId.value.trim(),
        reason: this.form.controls.modificationReason.value.trim(),
      };

      this.triggerService.createTrigger(payload).subscribe({
        next: () => {
          this.isSubmitting.set(false);
          this.saved.emit();
        },
        error: (err: unknown) => {
          this.isSubmitting.set(false);
          this.errorSource.set(() =>
            userErrorMessage(err, this.i18n, this.i18n.t('admin.triggers.form.createFailed')),
          );
        },
      });
    } else {
      const current = this.trigger();
      if (current?.systemRequired && this.form.controls.status.value === 'INACTIVO') {
        this.isSubmitting.set(false);
        // Same text as NOTIFICATIONS_SYSTEM_TRIGGER_CANNOT_BE_DISABLED, so both paths read alike.
        this.errorSource.set(() => this.i18n.t('admin.triggers.form.systemRequiredError'));
        return;
      }

      const targetId = current?.triggerId ?? this.form.controls.triggerId.value;
      const payload: UpdateNotificationTriggerRequest = {
        templateId: this.form.controls.templateId.value.trim(),
        status: this.form.controls.status.value,
        reason: this.form.controls.modificationReason.value.trim(),
      };

      this.triggerService.updateTrigger(targetId, payload).subscribe({
        next: () => {
          this.isSubmitting.set(false);
          this.saved.emit();
        },
        error: (err: unknown) => {
          this.isSubmitting.set(false);
          if (
            errorCode(err) === 'NOTIFICATIONS_SYSTEM_TRIGGER_CANNOT_BE_DISABLED' ||
            current?.systemRequired
          ) {
            this.form.controls.status.setValue('ACTIVO');
          }
          this.errorSource.set(() =>
            userErrorMessage(err, this.i18n, this.i18n.t('admin.triggers.form.saveFailed')),
          );
        },
      });
    }
  }

  /**
   * Handles user cancellation.
   */
  onCancel(): void {
    if (!this.isSubmitting()) {
      this.cancelled.emit();
    }
  }
}
