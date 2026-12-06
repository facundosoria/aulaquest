import {
  ChangeDetectionStrategy,
  Component,
  computed,
  inject,
  input,
  output,
  signal,
} from '@angular/core';

import {
  GenericButton,
  GenericCallout,
  GenericModal,
  GenericSelect,
  GenericSelectOption,
  GenericTextarea,
} from '@2026-p4-fe/ui';

import { OverlayFocusDirective } from '../../../../core/a11y/overlay-focus.directive';
import { I18nPort, TPipe } from '../../../../core/i18n';
import {
  CreateChatReportPayload,
  ReportReasonCategory,
} from '../../data-access/chat-reports.models';

const MAX_COMMENT_LENGTH = 500;

/** Payload emitted when a student submits a chat message report. */
export interface ChatMessageReportSubmitPayload {
  readonly messageId: string;
  readonly payload: CreateChatReportPayload;
}

/**
 * Presentational modal component for reporting a chat message (HU 5/3 - T03).
 * Uses GenericModal, GenericSelect, and GenericTextarea with strict keyboard access.
 */
@Component({
  selector: 'app-chat-message-report-modal',
  standalone: true,
  imports: [
    OverlayFocusDirective,
    TPipe,
    GenericButton,
    GenericCallout,
    GenericModal,
    GenericSelect,
    GenericTextarea,
  ],
  template: `
    <generic-modal
      [closeLabel]="'common.actions.close' | t"
      [open]="true"
      [title]="'chat.report.title' | t"
      [subtitle]="'chat.report.subtitle' | t"
      tone="primary"
      size="md"
      [dismissable]="!submitting()"
      (closed)="cancelled.emit()"
    >
      <form class="report-form" (submit)="submit($event)" novalidate>
        <generic-callout tone="warning" [title]="'chat.report.notice' | t" />

        @if (requestError()) {
          <generic-callout tone="danger" [title]="'chat.report.errorTitle' | t">
            <p>{{ requestError() }}</p>
          </generic-callout>
        }

        <generic-select
          [label]="'chat.report.reasonLabel' | t"
          [placeholder]="'chat.report.reasonPlaceholder' | t"
          [options]="reasonOptions()"
          [required]="true"
          [disabled]="submitting()"
          [error]="reasonError()"
          [(value)]="selectedReason"
        />

        <generic-textarea
          [label]="'chat.report.commentLabel' | t"
          [placeholder]="'chat.report.commentPlaceholder' | t"
          [rows]="4"
          [showCount]="true"
          [maxLength]="maxLength"
          [error]="commentError()"
          [disabled]="submitting()"
          [(value)]="comment"
          (keydown.control.enter)="submitFromShortcut($event)"
        />

        <p class="report-form-help" aria-live="polite">
          {{ 'chat.report.help' | t }}
        </p>

        <div class="report-form-actions" footer>
          <generic-button
            type="button"
            variant="ghost"
            [disabled]="submitting()"
            (click)="cancelled.emit()"
          >
            {{ 'chat.report.cancel' | t }}
          </generic-button>
          <generic-button
            type="submit"
            variant="primary"
            [disabled]="!canSubmit()"
            (click)="submitReport()"
          >
            {{ (submitting() ? 'chat.report.submitting' : 'chat.report.submit') | t }}
          </generic-button>
        </div>
      </form>
    </generic-modal>
  `,
  styles: `
    .report-form {
      display: grid;
      gap: 1rem;
    }

    .report-form p {
      margin: 0;
    }

    .report-form-help {
      color: var(--tpi-text-secondary);
      font-size: var(--fs-small);
      line-height: 1.35;
    }

    .report-form-actions {
      display: flex;
      justify-content: flex-end;
      gap: 0.75rem;
      padding-top: 0.25rem;
    }

    @media (width <= 32rem) {
      .report-form-actions {
        flex-direction: column-reverse;
      }
    }
  `,
  changeDetection: ChangeDetectionStrategy.OnPush,
})
export class ChatMessageReportModalComponent {
  private readonly i18n = inject(I18nPort);

  readonly messageId = input<string>('');
  readonly submitting = input(false);
  readonly requestError = input('');

  readonly submitted = output<ChatMessageReportSubmitPayload>();
  readonly cancelled = output<void>();

  readonly selectedReason = signal('');
  readonly comment = signal('');
  readonly hasSubmitted = signal(false);

  protected readonly maxLength = MAX_COMMENT_LENGTH;

  readonly reasonOptions = computed<GenericSelectOption[]>(() => [
    { value: 'HARASSMENT', label: this.i18n.t('chat.report.reasons.harassment') },
    {
      value: 'INAPPROPRIATE_CONTENT',
      label: this.i18n.t('chat.report.reasons.inappropriateContent'),
    },
    { value: 'HATE_SPEECH', label: this.i18n.t('chat.report.reasons.hateSpeech') },
    { value: 'SPAM', label: this.i18n.t('chat.report.reasons.spam') },
    { value: 'VIOLENCE', label: this.i18n.t('chat.report.reasons.violence') },
    { value: 'OTHER', label: this.i18n.t('chat.report.reasons.other') },
  ]);

  readonly trimmedComment = computed(() => this.comment().trim());

  readonly reasonError = computed(() => {
    if (!this.hasSubmitted()) return '';
    if (!this.selectedReason()) {
      return this.i18n.t('chat.report.reasonPlaceholder');
    }
    return '';
  });

  readonly commentError = computed(() => {
    if (this.comment().length > MAX_COMMENT_LENGTH) {
      return this.i18n.t('chat.report.errorCommentTooLong');
    }
    return '';
  });

  readonly canSubmit = computed(
    () =>
      !this.submitting() &&
      Boolean(this.selectedReason()) &&
      this.comment().length <= MAX_COMMENT_LENGTH,
  );

  submit(event: SubmitEvent): void {
    event.preventDefault();
    this.submitReport();
  }

  submitFromShortcut(event: Event): void {
    event.preventDefault();
    this.submitReport();
  }

  protected submitReport(): void {
    this.hasSubmitted.set(true);
    if (!this.canSubmit()) return;

    this.submitted.emit({
      messageId: this.messageId(),
      payload: {
        reason: this.selectedReason() as ReportReasonCategory,
        ...(this.trimmedComment() ? { comment: this.trimmedComment() } : {}),
      },
    });
  }
}
