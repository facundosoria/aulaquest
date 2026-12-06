import {
  ChangeDetectionStrategy,
  Component,
  effect,
  inject,
  input,
  output,
  signal,
  untracked,
} from '@angular/core';

import { GenericButton, GenericDrawer, GenericTextarea } from '@2026-p4-fe/ui';

import { OverlayFocusDirective } from '../../../../../../core/a11y/overlay-focus.directive';
import { I18nPort, TPipe } from '../../../../../../core/i18n';
import { MANUAL_ALERT_MESSAGE_MAX_LENGTH } from '../../../14-alerts/data-access/alerts.models';

/** Maximum length of the notice reason: the message of a manual alert in the backend contract. */
export const NOTICE_REASON_MAX_LENGTH = MANUAL_ALERT_MESSAGE_MAX_LENGTH;

/**
 * Accessible drawer to send a manual pedagogical notice. A short form stays out of a modal, as
 * `docs/skills/overlays-and-disclosure` asks: the drawer keeps the panel and the list in sight.
 * It owns the reason and the sending state; the page owns the call, so this component only emits
 * the confirmed payload.
 */
@Component({
  selector: 'app-manual-notice-drawer',
  imports: [GenericDrawer, GenericTextarea, GenericButton, OverlayFocusDirective, TPipe],
  templateUrl: './manual-notice-drawer.component.html',
  styleUrl: './manual-notice-drawer.component.css',
  changeDetection: ChangeDetectionStrategy.OnPush,
})
export class ManualNoticeDrawerComponent {
  private readonly i18n = inject(I18nPort);

  /** Whether the drawer is on screen. */
  readonly open = input(false);

  /** Who gets the notice: the student's name, or how many students (never the id). */
  readonly studentName = input('');

  /** Text the field starts with each time the drawer opens; the teacher edits it before sending. */
  readonly suggestedReason = input('');

  /** Whether a submission is in flight. */
  readonly sending = input(false);

  /** Emitted with the trimmed reason when the teacher confirms. */
  readonly confirmed = output<string>();

  /** Emitted when the teacher closes the drawer. */
  readonly closed = output<void>();

  /** Reason typed by the teacher. */
  readonly reason = signal('');

  /** Whether the teacher already tried to send, to show the error at the right time. */
  readonly attempted = signal(false);

  /** Maximum length, exposed for the template. */
  readonly maxLength = NOTICE_REASON_MAX_LENGTH;

  /** Error of the reason field, empty when the value is valid. */
  readonly reasonError = signal('');

  constructor() {
    // Clear the field every time the drawer opens, so a leftover reason is never resent.
    effect(() => {
      if (this.open()) {
        this.reason.set(untracked(() => this.suggestedReason()));
        this.attempted.set(false);
        this.reasonError.set('');
      }
    });
  }

  /** Validates and emits the reason when the teacher confirms. */
  submit(): void {
    this.attempted.set(true);
    const trimmed = this.reason().trim();
    if (trimmed === '') {
      this.reasonError.set(this.i18n.t('admin.teacherPanel.notice.reasonRequired'));
      return;
    }
    if (trimmed.length > NOTICE_REASON_MAX_LENGTH) {
      this.reasonError.set(
        this.i18n.t('admin.teacherPanel.notice.reasonTooLong', { max: NOTICE_REASON_MAX_LENGTH }),
      );
      return;
    }
    this.reasonError.set('');
    this.confirmed.emit(trimmed);
  }

  /** Clears the field error as the teacher types. */
  onReasonChange(value: string): void {
    this.reason.set(value);
    if (this.attempted() && value.trim() !== '') {
      this.reasonError.set('');
    }
  }

  /** Closes the drawer. */
  onCancel(): void {
    this.closed.emit();
  }
}
