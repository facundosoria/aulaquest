import {
  ChangeDetectionStrategy,
  Component,
  computed,
  effect,
  input,
  model,
  output,
  signal,
} from '@angular/core';
import { form, FormField, maxLength } from '@angular/forms/signals';

import { GenericButton, GenericCallout, GenericDrawer, GenericTextarea } from '@2026-p4-fe/ui';

import { OverlayFocusDirective } from '../../../../core/a11y/overlay-focus.directive';
import { TPipe } from '../../../../core/i18n';
import { requiredText } from '../../../../core/forms';
import { REASON_MAX_LENGTH } from '../../data-access/calibration-verification.models';

/**
 * A side panel that asks for the reason of a calibration action (verify now, reactivate) before
 * confirming it. llm-service requires the reason and keeps it in the audit trail, up to 500
 * characters. The parent runs the action and passes `busy` and the `error` to show.
 */
@Component({
  selector: 'app-reason-drawer',
  imports: [
    FormField,
    GenericButton,
    GenericCallout,
    GenericDrawer,
    GenericTextarea,
    OverlayFocusDirective,
    TPipe,
  ],
  templateUrl: './reason-drawer.component.html',
  styleUrl: './reason-drawer.component.css',
  changeDetection: ChangeDetectionStrategy.OnPush,
})
export class ReasonDrawerComponent {
  /** Whether the panel is open (two-way). */
  readonly open = model(false);
  /** Panel title: the action, e.g. "Verificar la calibración". */
  readonly heading = input.required<string>();
  /** What happens when it is confirmed. */
  readonly description = input('');
  /** Verb of the confirm button. */
  readonly confirmLabel = input.required<string>();
  /** The action is running: the panel cannot be confirmed again nor closed. */
  readonly busy = input(false);
  /** Why the last try failed, shown in the panel; empty when it did not. */
  readonly error = input('');

  /** Emits the trimmed reason when the person confirms. */
  readonly confirmed = output<string>();

  readonly maxLength = REASON_MAX_LENGTH;
  private readonly model = signal({ reason: '' });
  readonly reasonForm = form(this.model, path => {
    requiredText(path.reason);
    maxLength(path.reason, REASON_MAX_LENGTH);
  });
  /** Errors only show after the first try, not while the person starts typing. */
  readonly tried = signal(false);
  readonly reasonError = computed(() => {
    if (!this.tried()) {
      return '';
    }
    const kinds = this.reasonForm
      .reason()
      .errors()
      .map(error => error.kind);
    if (kinds.includes('maxLength')) {
      return 'courses.calibration.reason.tooLong';
    }
    return kinds.length > 0 ? 'courses.calibration.reason.required' : '';
  });

  constructor() {
    // Every opening starts with an empty reason: a reason belongs to one action.
    effect(() => {
      if (this.open()) {
        this.model.set({ reason: '' });
        this.tried.set(false);
      }
    });
  }

  submit(event: Event): void {
    event.preventDefault();
    if (this.busy()) {
      return;
    }
    this.tried.set(true);
    if (this.reasonForm().invalid()) {
      return;
    }
    this.confirmed.emit(this.model().reason.trim());
  }
}
