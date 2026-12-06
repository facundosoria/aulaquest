import {
  ChangeDetectionStrategy,
  Component,
  ElementRef,
  Injector,
  afterNextRender,
  computed,
  effect,
  input,
  inject,
  output,
  signal,
  untracked,
  viewChild,
} from '@angular/core';
import { GenericButton, GenericCallout, GenericTextarea } from '@2026-p4-fe/ui';

import { AppDateTimePipe } from '../../../../../core/format';
import { TPipe } from '../../../../../core/i18n';
import {
  INTEGRITY_CONTACT_MAX_LENGTH,
  IntegrityContactFlag,
  IntegrityContactHistoryItem,
  IntegrityContactHistoryState,
  IntegrityContactResponse,
} from '../../data-access/integrity-contact.models';

/**
 * HU117: the professor writes to the student behind an integrity alert and sees whether the notification
 * left. Shown inside the alert detail of HU115, next to the actions of HU116.
 *
 * Presentational: it does not call the back. It emits the message with `contactRequested`, and the page
 * sends it and feeds back `sending`, `errorKey` and `lastResult`.
 *
 * It starts closed, as a button: an alert detail can list several alerts per question, and an open
 * form under each one buried the evidence. The professor opens the one they want to write about.
 *
 * A `notified: false` answer is not a failure: the contact was recorded and the notification did not go out
 * (notices switched off on the server, or the student id is not valid). The form says so in words, not color.
 */
@Component({
  selector: 'app-integrity-contact-form',
  imports: [AppDateTimePipe, GenericButton, GenericCallout, GenericTextarea, TPipe],
  templateUrl: './integrity-contact-form.component.html',
  styleUrl: './integrity-contact-form.component.css',
  changeDetection: ChangeDetectionStrategy.OnPush,
})
export class IntegrityContactFormComponent {
  private readonly injector = inject(Injector);
  private readonly opener = viewChild<unknown, ElementRef<HTMLElement>>('contactOpener', {
    read: ElementRef,
  });
  private readonly historyHeading = viewChild<ElementRef<HTMLElement>>('historyHeading');
  /** The alert the professor is contacting about. Closed when the back already resolved it. */
  readonly flag = input.required<IntegrityContactFlag>();
  /** A request is in flight: the form is locked until it answers. */
  readonly sending = input(false);
  /** Whether the person may write to the student; read-only roles still see the history. */
  readonly canContact = input(true);
  /** i18n key of the failure to show next to the message, or null when the last attempt did not fail. */
  readonly errorKey = input<string | null>(null);
  /** The last acknowledgement from the back, to say whether the notification left. */
  readonly lastResult = input<IntegrityContactResponse | null>(null);
  /** The contacts already recorded for this alert, oldest first, as the back reads them (HU117 CA5). */
  readonly history = input<readonly IntegrityContactHistoryItem[]>([]);
  readonly historyStatus = input<IntegrityContactHistoryState['status']>('idle');
  readonly historyHasSnapshot = input(false);
  readonly historyRefreshRequested = output<void>();
  /** Emitted with the trimmed message when the professor asks to contact the student. */
  readonly contactRequested = output<string>();

  /** The longest text the back accepts. */
  readonly maxLength = INTEGRITY_CONTACT_MAX_LENGTH;

  /** The text the professor is writing. */
  readonly message = signal('');

  /** Whether the form is open; it closes again when the message is delivered or cancelled. */
  readonly expanded = signal(false);

  /** Heading ids per alert: the detail renders one form per alert. */
  readonly titleId = computed(() => `integrity-contact-title-${this.flag().flagId}`);
  readonly historyTitleId = computed(() => `integrity-contact-history-${this.flag().flagId}`);

  /** A dismissed or confirmed alert takes no more contacts. */
  readonly resolved = computed(
    () =>
      this.flag().status === 'DISMISSED' ||
      this.flag().status === 'CONFIRMED' ||
      this.errorKey() === 'integrityContactUi.resolved',
  );

  /** The button only works with a message of 1 to 500 characters and while nothing is in flight. */
  readonly canSend = computed(() => {
    const length = this.message().trim().length;
    return !this.resolved() && !this.sending() && length > 0 && length <= this.maxLength;
  });

  constructor() {
    let currentFlag: string | null = null;
    effect(() => {
      const flagId = this.flag().flagId;
      if (currentFlag !== flagId) {
        currentFlag = flagId;
        untracked(() => {
          this.message.set('');
          this.expanded.set(false);
        });
      }
    });
    // An acknowledgement confirms the contact record, not notification delivery.
    effect(() => {
      if (this.lastResult()) {
        untracked(() => {
          const wasExpanded = this.expanded();
          this.message.set('');
          this.expanded.set(false);
          if (wasExpanded) this.focusAfterClose();
        });
      }
    });
  }

  /** Closes the form and drops the draft. */
  cancel(): void {
    this.message.set('');
    this.expanded.set(false);
    this.focusAfterClose();
  }

  private focusAfterClose(): void {
    afterNextRender(
      () => {
        const button = this.opener()?.nativeElement.querySelector<HTMLButtonElement>('button');
        if (button) button.focus();
        else this.historyHeading()?.nativeElement.focus();
      },
      { injector: this.injector },
    );
  }

  /** Emits the trimmed message for the page to send. */
  send(): void {
    const text = this.message().trim();
    if (!this.canSend() || !text) {
      return;
    }
    this.contactRequested.emit(text);
  }
}
