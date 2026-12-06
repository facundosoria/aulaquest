import {
  ChangeDetectionStrategy,
  Component,
  computed,
  inject,
  input,
  model,
  output,
  signal,
} from '@angular/core';

import {
  GenericButton,
  GenericCallout,
  GenericCheckbox,
  GenericConfirmModal,
  GenericIcon,
} from '@2026-p4-fe/ui';

import { RegionalFormatService } from '../../../../core/format';
import { I18nPort, TPipe } from '../../../../core/i18n';
import { HelpHintComponent } from '../../../../core/ui/help-hint/help-hint.component';
import { CohortStatus } from '../../data-access/course-cohort.models';
import { COURSES_HELP_TOPICS } from '../../help-topics';

/**
 * Archive action of a Course Cohort (US-06): lists the requirements and asks for
 * confirmation. While the course has not ended yet, the confirmation also asks
 * the user to acknowledge it (CA5) before the archive can be sent.
 */
@Component({
  selector: 'app-cohort-archive-card',
  standalone: true,
  imports: [
    GenericButton,
    GenericCallout,
    GenericCheckbox,
    GenericConfirmModal,
    GenericIcon,
    HelpHintComponent,
    TPipe,
  ],
  templateUrl: './cohort-archive-card.component.html',
  styleUrl: './cohort-archive-card.component.css',
  changeDetection: ChangeDetectionStrategy.OnPush,
})
export class CohortArchiveCardComponent {
  private readonly i18n = inject(I18nPort);
  private readonly regionalFormat = inject(RegionalFormatService);

  /** Current lifecycle status of the cohort. */
  readonly status = input.required<CohortStatus>();
  /** Name shown in the confirmation; the backend may send it as null. */
  readonly cohortName = input<string | null | undefined>('');
  /** Course end date (`YYYY-MM-DD`). */
  readonly endDate = input('');
  /** Whether the course has not ended yet, which requires an extra acknowledgement. */
  readonly endsInFuture = input(false);
  /** Whether the user can archive (GESTOR or professor with write access). */
  readonly canWrite = input(false);
  /** Reason why the cohort cannot be archived, displayed in a danger callout. */
  readonly archiveError = input('');
  /** Help of the archive, beside the card title. */
  protected readonly help = COURSES_HELP_TOPICS;
  /** Whether the archive request is in flight. */
  readonly archiving = input(false);
  /** Whether the confirmation modal is open. */
  readonly confirmationOpen = model(false);

  /**
   * Whether the archive was refused for students without a final academic status, so the error
   * offers a way to the card where it is set.
   */
  readonly finalStatusMissing = input(false);

  /** Emitted when the user confirms the archive. */
  readonly archive = output<void>();
  /** Emitted when the user wants to set the missing final academic statuses. */
  readonly goToFinalStatus = output<void>();

  readonly earlyArchiveAcknowledged = signal(false);

  readonly archiveDisabled = computed(
    () => this.status() !== 'ACTIVE' || !this.canWrite() || this.archiving(),
  );
  readonly confirmDisabled = computed(
    () => this.archiving() || (this.endsInFuture() && !this.earlyArchiveAcknowledged()),
  );
  readonly trimmedName = computed(() => (this.cohortName() ?? '').trim());
  readonly confirmationQuestion = computed(() => {
    this.i18n.lang();
    const name = this.trimmedName();
    return name
      ? this.i18n.t('courses.archive.questionNamed', { name })
      : this.i18n.t('courses.archive.question');
  });
  readonly earlyArchiveWarning = computed(() => {
    this.i18n.lang();
    return this.i18n.t('courses.archive.earlyWarning', { date: this.endDateLabel() });
  });
  readonly endDateLabel = computed(() => {
    return this.regionalFormat.date(this.endDate(), 'UTC') || this.endDate();
  });

  openConfirmation(): void {
    if (this.archiveDisabled()) return;
    this.earlyArchiveAcknowledged.set(false);
    this.confirmationOpen.set(true);
  }

  closeConfirmation(): void {
    if (!this.archiving()) {
      this.confirmationOpen.set(false);
    }
  }
}
