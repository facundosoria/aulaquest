import { ChangeDetectionStrategy, Component, computed, inject, input, output } from '@angular/core';
import { RouterLink } from '@angular/router';

import { GenericBadge, GenericButtonStyle, GenericCard, GenericIcon } from '@2026-p4-fe/ui';

import { RegionalFormatService } from '../../../../core/format';
import { I18nPort, TPipe } from '../../../../core/i18n';
import { ChallengeAttemptRow, challengeAttemptRows } from '../../data-access/cohort-attempts.view';
import { CourseGradeChallenge } from '../../data-access/cohort-grades.models';

/**
 * Card view of the student's attempts: one card per challenge with its state, the score Motor
 * counts and the newest attempt. "Historial de intentos" asks the page for the drawer, so no card
 * grows taller than its neighbours and the grid keeps its multi-column geometry.
 */
@Component({
  selector: 'app-cohort-attempts-cards',
  standalone: true,
  imports: [GenericBadge, GenericButtonStyle, GenericCard, GenericIcon, RouterLink, TPipe],
  templateUrl: './cohort-attempts-cards.component.html',
  styleUrl: './cohort-attempts-cards.component.css',
  changeDetection: ChangeDetectionStrategy.OnPush,
})
export class CohortAttemptsCardsComponent {
  private readonly i18n = inject(I18nPort);
  private readonly regionalFormat = inject(RegionalFormatService);

  /** Challenges of the current page, with their attempt history. */
  readonly challenges = input.required<CourseGradeChallenge[]>();
  readonly cohortId = input<string>();
  /** Course threshold, used when the challenge does not state its own. */
  readonly approvalThreshold = input<number>(60);

  /** The challenge whose history the page must open in the drawer. */
  readonly viewAttempts = output<string>();

  protected readonly cards = computed<ChallengeAttemptRow[]>(() => {
    this.i18n.lang();
    return challengeAttemptRows(
      this.challenges(),
      {
        t: (key, params) => this.i18n.t(key, params),
        locale: this.i18n.locale(),
        dateTime: value => this.regionalFormat.dateTime(value),
      },
      this.approvalThreshold(),
    );
  });

  /** Course the attempt belongs to travels with the link, as the review screens expect it. */
  protected actionQueryParams(card: ChallengeAttemptRow): Record<string, string> {
    const cohortId = this.cohortId();
    return {
      ...(card.action?.queryParams ?? {}),
      ...(cohortId ? { courseId: cohortId } : {}),
    };
  }
}
