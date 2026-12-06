import { ChangeDetectionStrategy, Component, inject, input, signal } from '@angular/core';

import { I18nPort } from '../../../../core/i18n';
import { ApiError, httpStatusOf } from '../../../../core/models/problem-details.model';
import { ToastService } from '../../../../core/services/toast.service';
import { ChatChannelStateService } from '../../data-access/chat-channel-state.service';
import { ChatReportCreatedResponse } from '../../data-access/chat-reports.models';
import { ChatReportsService } from '../../data-access/chat-reports.service';
import {
  ChatMessageReportModalComponent,
  ChatMessageReportSubmitPayload,
} from '../chat-message-report-modal/chat-message-report-modal.component';

/**
 * Dock container that manages the report modal workflow for chat channels (HU 5/3 - T03).
 * Intercepts report events, collects reason/comment, and calls ChatReportsService.
 */
@Component({
  selector: 'app-chat-report-dock',
  standalone: true,
  imports: [ChatMessageReportModalComponent],
  template: `
    @if (targetMessageId(); as messageId) {
      <app-chat-message-report-modal
        [messageId]="messageId"
        [submitting]="submitting()"
        [requestError]="error()"
        (submitted)="submit($event)"
        (cancelled)="close()"
      />
    }
  `,
  changeDetection: ChangeDetectionStrategy.OnPush,
})
export class ChatReportDockComponent {
  private readonly reportsService = inject(ChatReportsService);
  private readonly channelState = inject(ChatChannelStateService);
  private readonly toast = inject(ToastService);
  private readonly i18n = inject(I18nPort);

  /** Current channel id context. */
  readonly channelId = input<string | null>(null);

  /** Active message id being reported, or null when closed. */
  readonly targetMessageId = signal<string | null>(null);

  readonly submitting = signal(false);
  readonly error = signal('');

  /** Set of message IDs that have been reported in the current session. */
  readonly reportedIds = signal<readonly string[]>([]);

  isReported(messageId: string): boolean {
    return this.reportedIds().includes(messageId);
  }

  open(messageId: string): void {
    if (this.submitting() || !messageId || this.isReported(messageId)) {
      return;
    }
    this.targetMessageId.set(messageId);
    this.error.set('');
  }

  close(): void {
    if (this.submitting()) {
      return;
    }
    this.targetMessageId.set(null);
    this.error.set('');
  }

  submit(submitPayload: ChatMessageReportSubmitPayload): void {
    if (this.submitting()) {
      return;
    }
    this.submitting.set(true);
    this.error.set('');

    this.reportsService.createReport(submitPayload.messageId, submitPayload.payload).subscribe({
      next: (response: ChatReportCreatedResponse) => {
        this.reportedIds.update(ids =>
          ids.includes(submitPayload.messageId) ? ids : [...ids, submitPayload.messageId],
        );
        if (response.status === 'REJECTED' || response.status === 'RESUELTO') {
          this.channelState.markReportCleared(submitPayload.messageId);
        } else if (response.status === 'ACCEPTED') {
          this.channelState.markReportDenied(submitPayload.messageId);
        } else {
          this.channelState.markReported(submitPayload.messageId);
        }
        this.toast.success(this.i18n.t('chat.report.successToast'));
        this.targetMessageId.set(null);
        this.submitting.set(false);
      },
      error: (err: unknown) => {
        const isConflict =
          httpStatusOf(err) === 409 ||
          (typeof err === 'object' &&
            err !== null &&
            'status' in err &&
            (err as { status: number }).status === 409) ||
          (err instanceof ApiError && err.problem?.status === 409);
        if (isConflict) {
          this.reportedIds.update(ids =>
            ids.includes(submitPayload.messageId) ? ids : [...ids, submitPayload.messageId],
          );
          this.error.set(this.i18n.t('chat.report.errorConflict'));
        } else {
          this.error.set(this.i18n.t('chat.report.errorGeneric'));
        }
        this.submitting.set(false);
      },
    });
  }
}
