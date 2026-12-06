import {
  ChangeDetectionStrategy,
  Component,
  ResourceRef,
  computed,
  effect,
  inject,
  input,
  untracked,
} from '@angular/core';

import { SystemSettingsService } from '../../../../../../core/config/system-settings';
import { RegionalFormatService } from '../../../../../../core/format';
import { I18nPort, TPipe } from '../../../../../../core/i18n';
import { PermissionsService } from '../../../../../../core/services/permissions.service';

import { ChallengeLookupService } from '../../../../data-access/challenge-lookup.service';
import { ReportRunRequest, ReportRunResponse } from '../../../../data-access/reports.models';
import { IsoDateRange } from '../../../../utils/date-range.util';
import { ReportBuilderService } from '../../../15-report-builder/data-access/report-builder.service';
import {
  HARDEST_CHALLENGES_LIMIT,
  InsightStatus,
  challengeIdsOf,
  challengesLackData,
  hardestChallengesRequest,
  insightStatus,
  insightsPeriod,
  toChallengeRows,
  toHardestChallenges,
  toWeekRows,
  toWeeklyParticipation,
  weeklyLacksData,
  weeklyParticipationDays,
  weeklyParticipationRequest,
} from '../../data-access/course-insights';
import { TeacherPanelHardestChallengesComponent } from '../../ui/hardest-challenges/hardest-challenges.component';
import { TeacherPanelWeeklyParticipationComponent } from '../../ui/weekly-participation/weekly-participation.component';

/** What is asked for a course: the period and the two runs. */
interface InsightsPlan {
  courseId: string;
  days: number;
  period: IsoDateRange;
  /** Period of the weekly block: longer than `period`, so the chart shows more weeks. */
  weeklyPeriod: IsoDateRange;
  challenges: ReportRunRequest;
  weekly: ReportRunRequest;
}

/** Two plans ask for the same when the course, the length and the days of the period agree. */
const samePlan = (a: InsightsPlan | undefined, b: InsightsPlan | undefined): boolean => {
  if (a === undefined || b === undefined) {
    return a === b;
  }
  return (
    a.courseId === b.courseId &&
    a.days === b.days &&
    a.period.from === b.period.from &&
    a.period.to === b.period.to &&
    a.weeklyPeriod.from === b.weeklyPeriod.from &&
    a.weeklyPeriod.to === b.weeklyPeriod.to
  );
};

/** The answer of a run once it has one; undefined while it loads or after it failed. */
const answerOf = (
  run: ResourceRef<ReportRunResponse | undefined>,
): ReportRunResponse | undefined => (run.hasValue() ? run.value() : undefined);

/**
 * Course insights of the teacher panel: the blocks the dynamic report engine answers for the
 * course on screen (the hardest challenges, and the weekly participation with the resolution
 * pace). It is apart from the student table on purpose: each block reads its own run and says by
 * itself when it loads, has no data, is denied (403) or failed, so a failure of the engine never
 * reaches the table or the other block. Nothing is polled: a run is only sent again when the
 * course or the length of the period (SYS-05) changes, or the teacher retries it.
 *
 * The titles of the challenges come from `ChallengeLookupService`, listed in the providers of this
 * component so its cache lives as long as the blocks do.
 */
@Component({
  selector: 'app-teacher-panel-course-insights',
  imports: [
    TeacherPanelHardestChallengesComponent,
    TeacherPanelWeeklyParticipationComponent,
    TPipe,
  ],
  providers: [ChallengeLookupService],
  templateUrl: './course-insights.component.html',
  styleUrl: './course-insights.component.css',
  changeDetection: ChangeDetectionStrategy.OnPush,
})
export class TeacherPanelCourseInsightsComponent {
  private readonly reports = inject(ReportBuilderService);
  private readonly challengeLookup = inject(ChallengeLookupService);
  private readonly permissions = inject(PermissionsService);
  private readonly systemSettings = inject(SystemSettingsService);
  private readonly i18n = inject(I18nPort);
  private readonly format = inject(RegionalFormatService);

  /** Course the blocks are about: the one on screen in the teacher panel. */
  readonly courseId = input.required<string>();

  /**
   * Students of that course, as the panel lists them. The engine is not asked for it: the weekly
   * block reads the share of the course that took part in a week against this. Null when unknown.
   */
  readonly totalStudents = input<number | null>(null);

  /**
   * Whether the system settings can be read for the period: they arrived, or their first read is
   * over without them (the defaults then). Only the first read is waited for, so a run is not
   * sent with the factory length and then again with the configured one, nor left failing with a
   * length the engine rejects; a later read again (`isLoading` again, with the settings kept)
   * does not take the plan away, which would send the runs once more for the same period.
   */
  private readonly settingsReady = computed(
    () => this.systemSettings.isLoaded() || !this.systemSettings.isLoading(),
  );

  /**
   * What is asked for the course: the period and the two runs. It reads only what sets them: the
   * course, the length of the period (SYS-05) and today in the platform zone (SYS-02). Once sent,
   * a plan that asks for the same (the settings were read again or another setting changed, the
   * page rendered) keeps its requests, so the runs go out once; a real change of the course, of
   * the length or of the day sends them again for it.
   */
  private readonly plan = computed<InsightsPlan | undefined>(
    () => {
      const courseId = this.courseId().trim();
      if (courseId === '' || !this.settingsReady()) {
        return undefined;
      }
      const { defaultDays: days, maxDays } = this.systemSettings.settings().reportLimits;
      const today = this.format.todayKey();
      const period = insightsPeriod(today, days);
      const weeklyPeriod = insightsPeriod(today, weeklyParticipationDays(today, days, maxDays));
      return {
        courseId,
        days,
        period,
        weeklyPeriod,
        challenges: hardestChallengesRequest(courseId, period),
        weekly: weeklyParticipationRequest(courseId, weeklyPeriod),
      };
    },
    { equal: samePlan },
  );

  /**
   * Run behind "hardest challenges": rates, average time and students by challenge. One page: the
   * Backoffice ranks every challenge of the course and answers only the hardest ones.
   */
  readonly challengesRun = this.reports.runPageResource(() => this.plan()?.challenges);

  /** Run behind "weekly participation": students, attempts and pace by week. */
  readonly weeklyRun = this.reports.runResource(() => this.plan()?.weekly);

  /** The hardest challenges of the course, worst first, or null while there is no answer. */
  private readonly hardest = computed(() => {
    const answer = answerOf(this.challengesRun);
    return answer ? toHardestChallenges(answer).slice(0, HARDEST_CHALLENGES_LIMIT) : null;
  });

  /** The weekly series of the course, or null while there is no answer. */
  private readonly weekly = computed(() => {
    const answer = answerOf(this.weeklyRun);
    const period = this.plan()?.weeklyPeriod;
    return answer && period ? toWeeklyParticipation(answer, period, this.format.todayKey()) : null;
  });

  /**
   * True when the run brought challenges and none of them qualifies as hard, so the empty block
   * does not read as a course without data.
   */
  protected readonly noChallengeQualifies = computed(() => {
    const answer = answerOf(this.challengesRun);
    // The run counts every challenge before the ranking keeps only the hard ones.
    const computedRows = answer?.unfilteredElements ?? answer?.rows.length ?? 0;
    return !!answer && computedRows > 0 && this.hardest()?.length === 0;
  });

  protected readonly challengesStatus = computed<InsightStatus>(() => {
    const answer = answerOf(this.challengesRun);
    return insightStatus({
      isLoading: this.challengesRun.isLoading(),
      error: this.challengesRun.error(),
      rowCount: this.hardest()?.length ?? null,
      missingData: answer ? challengesLackData(answer) : false,
    });
  });

  protected readonly weeklyStatus = computed<InsightStatus>(() => {
    const answer = answerOf(this.weeklyRun);
    return insightStatus({
      isLoading: this.weeklyRun.isLoading(),
      error: this.weeklyRun.error(),
      rowCount: this.weekly()?.length ?? null,
      missingData: answer ? weeklyLacksData(answer) : false,
    });
  });

  protected readonly challengeRows = computed(() => {
    this.i18n.lang();
    return toChallengeRows(this.hardest() ?? [], this.challengeLookup.names(), this.i18n);
  });

  protected readonly weekRows = computed(() => {
    this.i18n.lang();
    return toWeekRows(this.weekly() ?? [], day => this.format.date(day, 'UTC'));
  });

  /**
   * The run only carries the ids of the challenges; their titles are looked up apart, for the
   * challenges listed and nothing else. A title comes from the T03 preview, which asks
   * `engine-challenge.challenge.read`: without it every lookup would answer 403, so the rows keep
   * the "unidentified" placeholder instead. The lookup skips the ids it already asked for.
   */
  private readonly lookUpChallengeTitles = effect(() => {
    const ids = challengeIdsOf(this.hardest() ?? []);
    if (ids.length === 0 || !this.permissions.can('previewChallenges')) {
      return;
    }
    untracked(() => this.challengeLookup.request(ids));
  });

  /** Reads "hardest challenges" again after a failure. */
  protected retryChallenges(): void {
    this.challengesRun.reload();
  }

  /** Reads "weekly participation" again after a failure. */
  protected retryWeekly(): void {
    this.weeklyRun.reload();
  }
}
