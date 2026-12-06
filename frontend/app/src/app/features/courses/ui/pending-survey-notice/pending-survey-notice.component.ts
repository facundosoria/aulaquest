import { ChangeDetectionStrategy, Component, computed, inject, input, signal } from '@angular/core';
import { RouterLink } from '@angular/router';

import { GenericButton, GenericButtonStyle, GenericCallout, GenericIcon } from '@2026-p4-fe/ui';

import { I18nPort, TPipe } from '../../../../core/i18n';
import { PendingSurvey } from '../../data-access/survey.models';
import { surveyDaysLeft, surveyReminderKey } from '../../data-access/survey-deadline';

/**
 * Reminder of a pending course survey, for the top of the student home. Within the grace period it
 * says how many days are left and can be hidden until the page is opened again; past it, the
 * survey is mandatory and the notice stays. Presentational: the page hands the pending survey.
 */
@Component({
  selector: 'app-pending-survey-notice',
  standalone: true,
  imports: [GenericButton, GenericButtonStyle, GenericCallout, GenericIcon, RouterLink, TPipe],
  templateUrl: './pending-survey-notice.component.html',
  styleUrl: './pending-survey-notice.component.css',
  changeDetection: ChangeDetectionStrategy.OnPush,
})
export class PendingSurveyNoticeComponent {
  private readonly i18n = inject(I18nPort);

  /** The pending survey to remind about; null shows nothing. */
  readonly survey = input<PendingSurvey | null>(null);

  /** Hidden by the student for this visit; it comes back the next time the home opens. */
  private readonly hidden = signal(false);

  readonly daysLeft = computed(() => surveyDaysLeft(this.survey()?.archivedAt, new Date()));
  /** Mandatory once the grace period is over: it cannot be hidden. */
  readonly overdue = computed(() => this.daysLeft() === 0);
  readonly visible = computed(() => !!this.survey() && (this.overdue() || !this.hidden()));
  readonly link = computed<readonly string[]>(() => [
    '/courses',
    this.survey()?.cohortId ?? '',
    'survey',
  ]);

  readonly text = computed(() => {
    this.i18n.lang();
    const survey = this.survey();
    if (!survey) return '';
    const days = this.daysLeft();
    return this.i18n.t(surveyReminderKey(days), {
      course: survey.subjectName || survey.title,
      days: days ?? 0,
    });
  });

  hide(): void {
    this.hidden.set(true);
  }
}
