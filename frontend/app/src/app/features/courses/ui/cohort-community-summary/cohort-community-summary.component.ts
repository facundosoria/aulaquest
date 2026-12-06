import {
  ChangeDetectionStrategy,
  Component,
  computed,
  inject,
  input,
  output,
  signal,
} from '@angular/core';
import { RouterLink } from '@angular/router';

import { GenericButtonStyle, GenericCallout, GenericSkeleton, GenericStat } from '@2026-p4-fe/ui';

import { RegionalFormatService } from '../../../../core/format';
import { I18nPort, TPipe } from '../../../../core/i18n';
import { injectCurrentUrl } from '../../../../core/layout/navigation/navigation';
import {
  organizationPathPrefix,
  scopeOrganizationPath,
} from '../../../../core/organization/organization-route.util';
import { ErrorStateComponent } from '../../../../core/ui/error-state/error-state.component';
import { BlockState } from '../../../../core/utils/block-state';
import { humanDuration } from '../../../../core/utils/human-duration';
import { CohortCommunityStats } from '../../data-access/cohort-community-stats.models';
import { DashboardDataStatus } from '../../data-access/cohort-dashboard.models';
import { formatGeneratedAt, formatPercent } from '../../data-access/cohort-dashboard.view';
import { CohortSummarySectionComponent } from '../cohort-summary-section/cohort-summary-section.component';

/** Prefix of the texts of this block in the dictionaries. */
const KEYS = 'dashboards.course.summary.community';

/**
 * Why the median is missing. Under `OK` Community leaves it `null` only while no question has an
 * answer yet; under `INSUFFICIENT_SAMPLE` it hides it because there are few answered questions.
 *
 * @param status status of the answer of Community
 * @returns the key of the reason shown under the median
 */
function medianReason(status: DashboardDataStatus): 'insufficientSample' | 'noAnswers' {
  return status === 'INSUFFICIENT_SAMPLE' ? 'insufficientSample' : 'noAnswers';
}

/** A number of the card: its label, the value as text and the line that explains it. */
interface CommunityStatText {
  key: string;
  label: string;
  value: string;
  hint: string;
}

/**
 * The community section of the cohort summary: posts, unanswered questions, the share of resolved
 * questions, answers validated by teachers, open reports, active participants and the median time
 * to a first answer, as Community counts them. None of them follows the period of the tab, and
 * the section says so. It starts closed, and its summary line carries the posts and the unanswered
 * questions. Presentational: the page decides when to read and in what state the request is. A
 * failed read replaces the section with an error; a community that is not provisioned yet is a
 * neutral notice, not an error. A number Community does not send is explained, never drawn as 0.
 */
@Component({
  selector: 'app-cohort-community-summary',
  imports: [
    CohortSummarySectionComponent,
    ErrorStateComponent,
    GenericButtonStyle,
    GenericCallout,
    GenericSkeleton,
    GenericStat,
    RouterLink,
    TPipe,
  ],
  templateUrl: './cohort-community-summary.component.html',
  styleUrl: './cohort-community-summary.component.css',
  changeDetection: ChangeDetectionStrategy.OnPush,
})
export class CohortCommunitySummaryComponent {
  private readonly i18n = inject(I18nPort);
  private readonly regionalFormat = inject(RegionalFormatService);
  private readonly currentUrl = injectCurrentUrl();

  /** How the request of the community numbers is doing. */
  readonly state = input.required<BlockState>();
  /** The numbers; only read while `state` is `ready`. */
  readonly stats = input<CohortCommunityStats>();
  /** The request was refused (403): there is nothing to retry. */
  readonly forbidden = input(false);
  /** Community answered 404: the community of the cohort is not provisioned yet. */
  readonly notProvisioned = input(false);
  /** Cohort whose community the link opens. */
  readonly cohortId = input<string>();
  readonly retry = output<void>();

  /** Whether the section is open: it starts closed and opens on its own. */
  protected readonly open = signal(false);

  /**
   * Route commands of the community of the cohort, kept inside the `/o/:slug` namespace of the
   * screen (the same `scopePath` rule as the layout), or `null` without a cohort.
   */
  protected readonly communityLink = computed<readonly string[] | null>(() => {
    const id = this.cohortId();
    if (!id) {
      return null;
    }
    const prefix = organizationPathPrefix(this.currentUrl());
    return [scopeOrganizationPath(prefix, '/courses'), id, 'community'];
  });

  /** Nothing was published yet: one sentence instead of a grid of missing numbers. */
  protected readonly noData = computed(() => this.stats()?.status === 'NO_DATA');

  protected readonly numbers = computed<CommunityStatText[]>(() => {
    const data = this.stats();
    if (!data || data.status === 'NO_DATA') {
      return [];
    }

    const missing = (
      reason: 'insufficientSample' | 'noAnswers' | 'noQuestions' | 'unavailable',
    ): Omit<CommunityStatText, 'key' | 'label'> => ({
      value: this.i18n.t(`${KEYS}.notAvailable`),
      hint: this.i18n.t(`${KEYS}.reason.${reason}`),
    });
    const count = (key: string, value: number | null): CommunityStatText => ({
      key,
      label: this.i18n.t(`${KEYS}.${key}`),
      ...(value === null
        ? missing('unavailable')
        : { value: this.regionalFormat.number(value), hint: '' }),
    });
    const duration = humanDuration(data.medianFirstResponseSeconds);
    const median: CommunityStatText = {
      key: 'medianFirstResponse',
      label: this.i18n.t(`${KEYS}.medianFirstResponse`),
      ...(duration
        ? {
            value: this.i18n.t(`${KEYS}.duration.${duration.unit}`, {
              count: this.regionalFormat.number(duration.count),
            }),
            hint: '',
          }
        : missing(medianReason(data.status))),
    };
    const rate = data.questionsResolvedPct;
    // `null` is Community's answer for a cohort without questions; absent, it did not report it.
    const resolved: CommunityStatText = {
      key: 'questionsResolved',
      label: this.i18n.t(`${KEYS}.questionsResolved`),
      ...(typeof rate === 'number'
        ? {
            value: formatPercent(rate, this.i18n.locale()),
            hint: this.i18n.t(`${KEYS}.questionsResolvedHint`),
          }
        : missing(rate === null ? 'noQuestions' : 'unavailable')),
    };
    return [
      count('posts', data.posts),
      count('questionsUnanswered', data.questionsUnanswered),
      resolved,
      count('answersValidated', data.answersValidatedByTeacher),
      count('openReports', data.openReports),
      count('activeParticipants', data.activeParticipants7d),
      median,
    ];
  });

  protected readonly generatedAt = computed<string>(() =>
    formatGeneratedAt(this.stats()?.generatedAt, this.regionalFormat),
  );

  /** The line under the title while the section is closed. */
  protected readonly summary = computed<string>(() => {
    this.i18n.lang();
    if (this.notProvisioned()) {
      return this.i18n.t(`${KEYS}.summaryNotProvisioned`);
    }
    if (this.noData()) {
      return this.i18n.t(`${KEYS}.summaryNoData`);
    }
    const valueOf = (key: string): string | undefined =>
      this.numbers().find(stat => stat.key === key)?.value;
    const posts = valueOf('posts');
    const unanswered = valueOf('questionsUnanswered');
    if (posts === undefined || unanswered === undefined) {
      return this.i18n.t('dashboards.course.summary.sectionLoading');
    }
    return this.i18n.t(`${KEYS}.summary`, { posts, unanswered });
  });
}
