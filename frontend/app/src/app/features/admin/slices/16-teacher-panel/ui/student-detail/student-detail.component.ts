import {
  ChangeDetectionStrategy,
  Component,
  computed,
  effect,
  input,
  output,
  signal,
} from '@angular/core';

import {
  GenericAvatar,
  GenericBadge,
  GenericButton,
  GenericCoinCounter,
  GenericDrawer,
  GenericIcon,
  GenericLevelBadge,
  GenericProgress,
  GenericTextarea,
  GenericXpBar,
} from '@2026-p4-fe/ui';

import { StudentRowView, livesSourceNoteKey } from '../../data-access/teacher-panel.view';
import { OverlayFocusDirective } from '../../../../../../core/a11y/overlay-focus.directive';
import { TPipe } from '../../../../../../core/i18n';
import { PhotoLoadState } from '../../../../../../core/utils/photo-load-state';
import { TeacherPanelLivesHeartsComponent } from '../lives-hearts/lives-hearts.component';
import { NOTICE_REASON_MAX_LENGTH } from '../manual-notice-drawer/manual-notice-drawer.component';

/**
 * Everything the panel knows about one student (HU12), in a dialog: who they are, their challenges
 * passed and failed and how often their lives ran out, how their risk evolved and why they are in
 * their status. The table keeps only what is needed to scan the course, so it does not grow a
 * horizontal scroll.
 */
@Component({
  selector: 'app-teacher-panel-student-detail',
  imports: [
    OverlayFocusDirective,
    GenericAvatar,
    GenericBadge,
    GenericButton,
    GenericCoinCounter,
    GenericDrawer,
    GenericIcon,
    GenericLevelBadge,
    GenericProgress,
    GenericTextarea,
    GenericXpBar,
    TeacherPanelLivesHeartsComponent,
    TPipe,
  ],
  templateUrl: './student-detail.component.html',
  styleUrl: './student-detail.component.css',
  changeDetection: ChangeDetectionStrategy.OnPush,
})
export class TeacherPanelStudentDetailComponent {
  /** Student to show; the dialog is open while there is one. */
  readonly row = input<StudentRowView | null>(null);

  /** Whether the full progress of the student can be opened (it needs the course to be known). */
  readonly canOpenProgress = input<boolean>(false);

  /** Emitted when the teacher asks to open the full progress of the student. */
  readonly openProgress = output<void>();

  /** Emits when the user closes the dialog. */
  readonly closed = output<void>();

  /**
   * Whether the account may send notices; without it the section is not offered. It stays closed
   * by default, so a caller that forgets to pass it never offers an action the backend would deny.
   */
  readonly canNotify = input<boolean>(false);

  /** Longest notice the backend accepts, shown as the limit of the field. */
  readonly noticeMaxLength = NOTICE_REASON_MAX_LENGTH;

  /** Whether a notice is currently being dispatched through the backend outbox. */
  readonly sendingNotice = input<boolean>(false);

  /** Emitted with the payload to send an inline notice without opening a modal. */
  readonly sendNotice = output<{ student: StudentRowView; reason: string }>();

  /** Whether the inline notice form is open. */
  /** Notified when an inline notice is successfully confirmed, resetting the form. */
  readonly noticeSent = input<number>(0);

  /** Whether the inline notice form is open. */
  readonly showNoticeForm = signal<boolean>(false);

  /** Reason text typed by the teacher. */
  readonly noticeReason = signal<string>('');

  /** Trimmed reason string. */
  readonly noticeReasonTrimmed = computed(() => this.noticeReason().trim());

  /** Whether the notice can be submitted. */
  readonly canSendNotice = computed(
    () =>
      this.noticeReasonTrimmed().length > 0 &&
      this.noticeReasonTrimmed().length <= NOTICE_REASON_MAX_LENGTH &&
      !this.sendingNotice(),
  );

  /** Remaining characters for the reason input. */
  readonly remainingChars = computed(() => NOTICE_REASON_MAX_LENGTH - this.noticeReason().length);

  /** i18n key of the note that says the hearts follow a maximum that is not the course's own. */
  readonly livesSourceNote = computed(() => livesSourceNoteKey(this.row()?.livesSource));

  /** Probes the photo of the student on screen: the avatar draws it once it is known to load. */
  private readonly photos = new PhotoLoadState();

  /** The photo of the student once it loads, or nothing (the initials) while it loads or if it fails. */
  readonly avatarSrc = computed(() => this.photos.srcFor(this.row()?.avatarUrl));

  constructor() {
    effect(() => {
      this.photos.preload(this.row()?.avatarUrl);
    });

    effect(() => {
      if (this.noticeSent() > 0) {
        this.noticeReason.set('');
        this.showNoticeForm.set(false);
      }
    });

    effect(() => {
      this.row();
      this.noticeReason.set('');
      this.showNoticeForm.set(false);
    });
  }

  /** Opens or closes the inline notice form. */
  toggleNoticeForm(): void {
    this.showNoticeForm.update(open => !open);
    if (!this.showNoticeForm()) {
      this.noticeReason.set('');
    }
  }

  /** Updates the notice reason while typing. */
  onReasonInput(value: string): void {
    this.noticeReason.set(value);
  }

  /** Cancels the inline notice compose state. */
  cancelNotice(): void {
    this.showNoticeForm.set(false);
    this.noticeReason.set('');
  }

  /** Submits the inline notice. */
  submitNotice(): void {
    const student = this.row();
    const reason = this.noticeReasonTrimmed();
    if (!student || !this.canSendNotice()) {
      return;
    }
    this.sendNotice.emit({ student, reason });
  }
}
