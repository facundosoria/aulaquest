import {
  AfterViewInit,
  ChangeDetectionStrategy,
  Component,
  computed,
  ElementRef,
  inject,
  input,
  output,
} from '@angular/core';
import { FormControl, FormGroup, NonNullableFormBuilder, Validators } from '@angular/forms';

import {
  GenericBadge,
  GenericButton,
  GenericCallout,
  GenericModal,
  GenericTextarea,
  Tone,
} from '@2026-p4-fe/ui';

import { OverlayFocusDirective } from '../../../../core/a11y/overlay-focus.directive';
import { I18nPort, TPipe } from '../../../../core/i18n';
import { NotificationTrigger, TriggerStatus } from '../../data-access/notification-trigger.models';

const NON_WHITESPACE_REGEX = /.*\S.*/;

interface StatusForm {
  modificationReason: FormControl<string>;
}

/**
 * Accessible confirmation dialog for activating or deactivating a notification trigger (T18, T19).
 * Built on `GenericModal` (focus in, trap, Esc and focus return come from the kit and
 * `OverlayFocusDirective`); it asks for an audit reason, so it is not a `GenericConfirmModal`.
 * Prevents deactivation of systemRequired triggers.
 */
@Component({
  selector: 'app-trigger-status-dialog',
  standalone: true,
  imports: [
    GenericBadge,
    GenericButton,
    GenericCallout,
    GenericModal,
    GenericTextarea,
    OverlayFocusDirective,
    TPipe,
  ],
  template: `
    <generic-modal
      [open]="true"
      size="sm"
      [title]="
        (isDeactivating()
          ? 'admin.triggers.statusDialog.titleDeactivate'
          : 'admin.triggers.statusDialog.titleActivate'
        ) | t
      "
      [closeLabel]="'admin.triggers.statusDialog.close' | t"
      [dismissable]="!submitting()"
      (closed)="onCancel()"
    >
      <div class="dialog-body">
        <div id="trigger-summary-info" class="trigger-summary">
          <p class="summary-label">{{ 'admin.triggers.statusDialog.triggerLabel' | t }}</p>
          <p class="summary-title">{{ trigger().triggerName }}</p>
        </div>

        <div class="transition-indicator">
          <span class="transition-label">
            {{ 'admin.triggers.statusDialog.transitionLabel' | t }}
          </span>
          <div class="transition-flow">
            <generic-badge [tone]="statusTone(trigger().status)" size="sm">
              {{ statusLabel(trigger().status) }}
            </generic-badge>
            <span class="arrow" aria-hidden="true">&rarr;</span>
            <generic-badge [tone]="statusTone(targetStatus())" size="sm">
              {{ statusLabel(targetStatus()) }}
            </generic-badge>
          </div>
        </div>

        @if (isBlockedBySystem()) {
          <generic-callout
            id="system-blocked-callout"
            class="warning-callout"
            tone="danger"
            [title]="'admin.triggers.statusDialog.blockedTitle' | t"
          >
            {{ 'admin.triggers.statusDialog.blockedBody' | t }}
          </generic-callout>
        }

        <generic-textarea
          class="reason-field"
          [label]="'admin.triggers.statusDialog.reasonLabel' | t"
          [placeholder]="'admin.triggers.statusDialog.reasonPlaceholder' | t"
          [required]="true"
          [rows]="3"
          [value]="form.controls.modificationReason.value"
          [disabled]="isBlockedBySystem() || submitting()"
          [error]="isReasonInvalid() ? ('admin.triggers.statusDialog.reasonRequired' | t) : ''"
          (valueChange)="onReasonChange($event)"
        />

        @if (error(); as message) {
          <generic-callout tone="danger" [title]="'admin.triggers.catalog.operationErrorTitle' | t">
            {{ message }}
          </generic-callout>
        }
      </div>

      <div footer class="modal-footer">
        <generic-button variant="ghost" [disabled]="submitting()" (click)="onCancel()">
          {{ 'admin.triggers.statusDialog.cancel' | t }}
        </generic-button>
        <generic-button
          [variant]="isDeactivating() ? 'danger' : 'primary'"
          [disabled]="isBlockedBySystem() || submitting()"
          [ariaLabel]="
            isBlockedBySystem()
              ? ('admin.triggers.statusDialog.blockedAction' | t)
              : isDeactivating()
                ? ('admin.triggers.statusDialog.confirmDeactivateAria' | t)
                : ('admin.triggers.statusDialog.confirmActivateAria' | t)
          "
          (click)="onConfirm()"
        >
          @if (submitting()) {
            {{ 'admin.triggers.statusDialog.processing' | t }}
          } @else {
            {{
              (isDeactivating()
                ? 'admin.triggers.statusDialog.confirmDeactivate'
                : 'admin.triggers.statusDialog.confirmActivate'
              ) | t
            }}
          }
        </generic-button>
      </div>
    </generic-modal>
  `,
  styles: [
    `
      .dialog-body {
        display: grid;
        gap: var(--space-4);
      }

      .trigger-summary {
        display: grid;
        gap: var(--space-1);
      }

      .summary-label {
        margin: 0;
        font-size: var(--fs-micro);
        font-weight: 600;
        text-transform: uppercase;
        color: var(--tpi-text-secondary);
      }

      .summary-title {
        margin: 0;
        font-weight: 600;
        color: var(--tpi-text);
      }

      .transition-indicator {
        display: flex;
        flex-wrap: wrap;
        align-items: center;
        justify-content: space-between;
        gap: var(--space-2);
      }

      .transition-label {
        font-size: var(--fs-small);
        font-weight: 500;
        color: var(--tpi-text);
      }

      .transition-flow {
        display: flex;
        align-items: center;
        gap: var(--space-2);
      }

      .arrow {
        color: var(--tpi-text-secondary);
        font-weight: 700;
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
export class TriggerStatusDialogComponent implements AfterViewInit {
  private readonly fb = inject(NonNullableFormBuilder);
  private readonly i18n = inject(I18nPort);

  /** Trigger target of the status transition */
  readonly trigger = input.required<NotificationTrigger>();

  /** Emitted when confirmation with valid reason is submitted */
  readonly confirmed = output<string>();

  /** Emitted when the operation is cancelled */
  readonly cancelled = output<void>();

  /** The change is on its way: the buttons stay disabled and the dialog cannot be dismissed. */
  readonly submitting = input(false);

  /** Why the last attempt failed; the dialog stays open with the reason typed so it can retry. */
  readonly error = input<string | null>(null);

  private readonly host = inject<ElementRef<HTMLElement>>(ElementRef);

  /** Target status after transition */
  readonly targetStatus = computed<TriggerStatus>(() => {
    return this.trigger().status === 'ACTIVO' ? 'INACTIVO' : 'ACTIVO';
  });

  /** Whether the operation is a deactivation */
  readonly isDeactivating = computed<boolean>(() => {
    return this.trigger().status === 'ACTIVO';
  });

  /** Whether deactivation is blocked because trigger is mandatory by system */
  readonly isBlockedBySystem = computed<boolean>(() => {
    return this.trigger().systemRequired && this.isDeactivating();
  });

  readonly form: FormGroup<StatusForm> = this.fb.group({
    modificationReason: ['', [Validators.required, Validators.pattern(NON_WHITESPACE_REGEX)]],
  });

  ngAfterViewInit(): void {
    // Focus the reason field, or the close button when the change is blocked (A11Y-13). Runs
    // after the overlay's own initial focus, which would otherwise land on the close button.
    setTimeout(() => {
      const target = this.isBlockedBySystem()
        ? this.host.nativeElement.querySelector<HTMLElement>('generic-modal header button')
        : this.host.nativeElement.querySelector<HTMLElement>('.reason-field textarea');
      target?.focus();
    });
  }

  /** Badge tone of a trigger status, always next to its text. */
  statusTone(status: TriggerStatus): Tone {
    return status === 'ACTIVO' ? 'success' : 'neutral';
  }

  /** Label of a trigger status, same keys as the catalog; an unknown value shows as it came. */
  statusLabel(status: string): string {
    const key = `admin.triggers.catalog.statusValue.${status}`;
    return this.i18n.has(key) ? this.i18n.t(key) : status;
  }

  /** Keeps the audit reason typed in the kit textarea in the form, which owns validation. */
  onReasonChange(value: string): void {
    const control = this.form.controls.modificationReason;
    control.setValue(value);
    control.markAsDirty();
  }

  isReasonInvalid(): boolean {
    const control = this.form.controls.modificationReason;
    return control.invalid && (control.dirty || control.touched);
  }

  onConfirm(): void {
    if (this.isBlockedBySystem()) {
      return;
    }

    if (this.form.invalid) {
      this.form.markAllAsTouched();
      return;
    }

    this.confirmed.emit(this.form.controls.modificationReason.value.trim());
  }

  onCancel(): void {
    if (!this.submitting()) {
      this.cancelled.emit();
    }
  }
}
