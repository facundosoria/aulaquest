import { ChangeDetectionStrategy, Component, computed, inject, input, output } from '@angular/core';

import {
  GenericBadge,
  GenericButton,
  GenericCallout,
  GenericDisclosure,
  GenericEmptyState,
  GenericSkeleton,
  GenericTitle,
} from '@2026-p4-fe/ui';

import { RegionalFormatService } from '../../../../core/format';
import { I18nPort, TPipe } from '../../../../core/i18n';
import { ErrorStateComponent } from '../../../../core/ui/error-state/error-state.component';

import { EvidenceEntryLinkComponent } from '../../../challenges/practical-challenges/evidence/ui/evidence-entry-link/evidence-entry-link.component';
import { GradeVerdict } from '../../data-access/cohort-grades.models';
import {
  PracticalChallengeAttempts,
  ProgressBlockState,
} from '../../data-access/student-progress.view';

/** Tone of a badge. The words are always written out, so the tone is never the only cue. */
type BadgeTone = 'success' | 'danger' | 'gold' | 'neutral';

/**
 * The practical challenges a student has attempts at, attempt by attempt, for the professor who
 * reads their progress. Each attempt can open the review of its delivery, which is where the
 * evidence lives; only a caller with that capability gets the button, and the others are told why
 * there is none. The page owns the data; this component only draws it and asks for a retry.
 */
@Component({
  selector: 'app-student-staff-practical',
  imports: [
    ErrorStateComponent,
    EvidenceEntryLinkComponent,
    GenericBadge,
    GenericButton,
    GenericCallout,
    GenericDisclosure,
    GenericEmptyState,
    GenericSkeleton,
    GenericTitle,
    TPipe,
  ],
  templateUrl: './student-staff-practical.component.html',
  styleUrl: './student-staff-practical.component.css',
  changeDetection: ChangeDetectionStrategy.OnPush,
})
export class StudentStaffPracticalComponent {
  private readonly i18n = inject(I18nPort);
  private readonly regionalFormat = inject(RegionalFormatService);

  /** Practical challenges with the attempts of the student; `null` while there is no breakdown. */
  readonly challenges = input.required<readonly PracticalChallengeAttempts[] | null>();

  /** State of the grade breakdown the attempts come from. */
  readonly state = input.required<ProgressBlockState>();

  /** Cohort of the course, so the review can go back to it. */
  readonly cohortId = input.required<string>();

  /** Name of the student, to name each button for a screen reader. */
  readonly studentName = input<string>('');

  /** Whether the caller may open the delivery and the evidence of an attempt. */
  readonly canReviewEvidence = input<boolean>(false);

  /** Asks the page to reload the grade breakdown. */
  readonly retry = output<void>();

  /** One line under the title while the section is closed: practical challenges and attempts. */
  protected readonly summary = computed<string>(() => {
    this.i18n.lang();
    const challenges = this.challenges();
    if (this.state() !== 'ready' || !challenges || challenges.length === 0) {
      return '';
    }
    return this.i18n.t('dashboard.studentProgress.staff.practical.summary', {
      challenges: challenges.length,
      attempts: challenges.reduce((total, challenge) => total + challenge.attempts.length, 0),
    });
  });

  /** Tone of the badge of a verdict. */
  protected verdictTone(verdict: GradeVerdict | null): BadgeTone {
    switch (verdict) {
      case 'PASSED':
        return 'success';
      case 'FAILED':
        return 'danger';
      case 'PENDING':
        return 'gold';
      case null:
        return 'neutral';
    }
  }

  /** i18n key of the words of a verdict. */
  protected verdictKey(verdict: GradeVerdict | null): string {
    switch (verdict) {
      case 'PASSED':
        return 'dashboard.studentProgress.grade.verdictPassed';
      case 'FAILED':
        return 'dashboard.studentProgress.grade.verdictFailed';
      case 'PENDING':
        return 'dashboard.studentProgress.grade.verdictPending';
      case null:
        return 'dashboard.studentProgress.grade.verdictNone';
    }
  }

  /** The instant of a delivery, short date and time in the active language. */
  protected formatDate(iso: string): string {
    return Number.isNaN(Date.parse(iso)) ? '' : this.regionalFormat.dateTime(iso);
  }
}
