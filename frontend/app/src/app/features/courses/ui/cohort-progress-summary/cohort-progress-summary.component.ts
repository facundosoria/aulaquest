import {
  ChangeDetectionStrategy,
  Component,
  computed,
  inject,
  input,
  output,
  signal,
} from '@angular/core';

import { GenericSkeleton, GenericStat } from '@2026-p4-fe/ui';

import { RegionalFormatService } from '../../../../core/format';
import { I18nPort, TPipe } from '../../../../core/i18n';
import { ErrorStateComponent } from '../../../../core/ui/error-state/error-state.component';
import { BlockState } from '../../../../core/utils/block-state';
import {
  formatGeneratedAt,
  formatPercent,
  formatPeriodDays,
} from '../../data-access/cohort-dashboard.view';
import { RoadmapCohortProgress } from '../../data-access/cohort-progress.models';
import { ProgressMetric, toProgressView } from '../../data-access/cohort-progress.view';
import { CohortSummarySectionComponent } from '../cohort-summary-section/cohort-summary-section.component';

/** Prefix of the texts of this block in the dictionaries. */
const KEYS = 'dashboards.course.summary.progress';

/** A number of the card as text, with the line that explains it under it. */
interface StatText {
  value: string;
  hint: string;
}

/**
 * The progress section of the cohort summary: average progress, average XP and the students active
 * in the last seven days, with the numbers Roadmap calculates. It starts closed, and its summary
 * line carries the two numbers that matter most. Presentational: the page decides when to read and
 * in what state the request is. A failed read replaces the section with an error, so it is on
 * screen and not behind a closed section. A number Roadmap hides is explained in words and never
 * drawn as 0. Only the average XP follows the period of the tab, and the section says so.
 */
@Component({
  selector: 'app-cohort-progress-summary',
  imports: [
    CohortSummarySectionComponent,
    ErrorStateComponent,
    GenericSkeleton,
    GenericStat,
    TPipe,
  ],
  templateUrl: './cohort-progress-summary.component.html',
  styleUrl: './cohort-progress-summary.component.css',
  changeDetection: ChangeDetectionStrategy.OnPush,
})
export class CohortProgressSummaryComponent {
  private readonly i18n = inject(I18nPort);
  private readonly regionalFormat = inject(RegionalFormatService);

  /** How the request of the progress is doing. */
  readonly state = input.required<BlockState>();
  /** The progress; only read while `state` is `ready`. */
  readonly progress = input<RoadmapCohortProgress>();
  /** The request was refused (403): there is nothing to retry. */
  readonly forbidden = input(false);
  readonly retry = output<void>();

  protected readonly stats = computed<{
    progress: StatText;
    xp: StatText;
    active: StatText;
    note: string;
    scope: string;
  } | null>(() => {
    const data = this.progress();
    if (!data) {
      return null;
    }
    const view = toProgressView(data);
    const text = (
      metric: ProgressMetric,
      format: (value: number) => string,
      hintOfValue = '',
    ): StatText => {
      if (metric.kind === 'value') {
        return { value: format(metric.value), hint: hintOfValue };
      }
      // When Roadmap hides the whole block, one note below says why instead of one hint per number.
      return {
        value: this.i18n.t(`${KEYS}.notAvailable`),
        hint: view.blockReason ? '' : this.i18n.t(`${KEYS}.reason.${metric.kind}`),
      };
    };
    const period = data.period;
    return {
      progress: text(view.averageProgressPercent, value =>
        formatPercent(value, this.regionalFormat.numberLocale()),
      ),
      // With a period the XP is the net one of those days, so a negative value has its reason.
      xp: text(
        view.averageXp,
        value => this.regionalFormat.number(value, '1.0-1'),
        period ? this.i18n.t(`${KEYS}.xpPeriodHint`) : '',
      ),
      active: text(
        view.activeLast7Days,
        value => this.regionalFormat.number(value),
        this.i18n.t(`${KEYS}.activeHint`, {
          total: this.regionalFormat.number(view.totalEnrolled),
        }),
      ),
      note: view.blockReason ? this.i18n.t(`${KEYS}.reason.${view.blockReason}`) : '',
      // What Roadmap said it applied, not what was asked: only the XP follows the period.
      scope: period
        ? this.i18n.t(`${KEYS}.periodNote`, formatPeriodDays(period, this.regionalFormat))
        : this.i18n.t(`${KEYS}.cumulativeNote`),
    };
  });

  protected readonly generatedAt = computed<string>(() =>
    formatGeneratedAt(this.progress()?.generatedAt, this.regionalFormat),
  );

  /** Whether the section is open: it starts closed and opens on its own. */
  protected readonly open = signal(false);

  /** The line under the title while the section is closed. */
  protected readonly summary = computed<string>(() => {
    this.i18n.lang();
    const numbers = this.stats();
    if (!numbers) {
      return this.i18n.t('dashboards.course.summary.sectionLoading');
    }
    return this.i18n.t(`${KEYS}.summary`, {
      progress: numbers.progress.value,
      active: numbers.active.value,
    });
  });
}
