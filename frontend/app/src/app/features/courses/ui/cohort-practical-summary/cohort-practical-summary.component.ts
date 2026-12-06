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
  GenericEmptyState,
  GenericSkeleton,
  GenericStat,
  GenericTable,
  GenericTableColumn,
  GenericTablePaginationLabels,
  GenericTableRow,
  GenericTitle,
} from '@2026-p4-fe/ui';

import { RegionalFormatService } from '../../../../core/format';
import { I18nPort, TPipe } from '../../../../core/i18n';
import { PAGE_SIZE, PAGE_SIZE_OPTIONS } from '../../../../core/pagination/pagination';
import { ErrorStateComponent } from '../../../../core/ui/error-state/error-state.component';
import { BlockState } from '../../../../core/utils/block-state';
import { formatGeneratedAt } from '../../data-access/cohort-dashboard.view';
import {
  CohortPracticalChallenge,
  CohortPracticalSummary,
} from '../../data-access/cohort-practical-summary.models';
import { CohortSummarySectionComponent } from '../cohort-summary-section/cohort-summary-section.component';

/** Prefix of the texts of this block in the dictionaries. */
const KEYS = 'dashboards.course.summary.practical';

/** Minutes as "2 h 22 min", "1 h" or "45 min", rounded to the minute. */
function formatMinutes(minutes: number): string {
  const total = Math.max(0, Math.round(minutes));
  const hours = Math.floor(total / 60);
  const rest = total % 60;
  if (hours === 0) {
    return `${rest} min`;
  }
  return rest === 0 ? `${hours} h` : `${hours} h ${rest} min`;
}

/**
 * The practical challenges section of the cohort summary: deliveries, late ones, attempts to
 * review, time to submit and tutor usage, with the numbers Prácticos calculates, and the deliveries
 * of each challenge. It starts closed, and its summary line carries the submitted and late
 * attempts. The late count is the one of Prácticos and says so, so it is never read as the rule of
 * another service. Presentational: the page decides when to read and in what state the request is.
 * A figure Prácticos did not send is "not available", never 0.
 */
@Component({
  selector: 'app-cohort-practical-summary',
  imports: [
    CohortSummarySectionComponent,
    ErrorStateComponent,
    GenericEmptyState,
    GenericSkeleton,
    GenericStat,
    GenericTable,
    GenericTitle,
    TPipe,
  ],
  templateUrl: './cohort-practical-summary.component.html',
  styleUrl: './cohort-practical-summary.component.css',
  changeDetection: ChangeDetectionStrategy.OnPush,
})
export class CohortPracticalSummaryComponent {
  private readonly i18n = inject(I18nPort);
  private readonly regionalFormat = inject(RegionalFormatService);

  /** How the request of the practicals is doing. */
  readonly state = input.required<BlockState>();
  /** The summary; only read while `state` is `ready`. */
  readonly summary = input<CohortPracticalSummary>();
  /** The request was refused (403): there is nothing to retry. */
  readonly forbidden = input(false);
  /** Titles by challenge id: Prácticos does not store them, so the page gives the known ones. */
  readonly titles = input<Readonly<Record<string, string>>>({});
  readonly retry = output<void>();

  /** Whether the section is open: it starts closed and opens on its own. */
  protected readonly open = signal(false);

  protected readonly hasData = computed<boolean>(() => this.summary()?.status === 'AVAILABLE');

  protected readonly stats = computed(() => {
    const data = this.summary();
    if (!data) {
      return null;
    }
    // Reading the locale makes every text below follow the language.
    const locale = this.i18n.locale();
    const whole = new Intl.NumberFormat(locale);
    const oneDecimal = new Intl.NumberFormat(locale, { maximumFractionDigits: 1 });
    const unavailable = this.i18n.t(`${KEYS}.notAvailable`);
    const withoutSubmissions = this.i18n.t(`${KEYS}.noSubmissions`);
    const count = (value: number | null): string =>
      value === null ? unavailable : whole.format(value);
    const { attempts, timeToSubmitMinutes, tutor } = data;
    return {
      submitted: count(attempts.submitted),
      total: count(attempts.total),
      inProgress: count(attempts.inProgress),
      late: count(attempts.late),
      pendingReview: count(attempts.pendingReview),
      timeAverage:
        timeToSubmitMinutes.average === null
          ? withoutSubmissions
          : formatMinutes(timeToSubmitMinutes.average),
      timeMedian:
        timeToSubmitMinutes.median === null
          ? withoutSubmissions
          : formatMinutes(timeToSubmitMinutes.median),
      tutorStudents: count(tutor.studentsUsing),
      tutorInteractions: count(tutor.interactionsTotal),
      tutorAverage:
        tutor.averagePerAttempt === null ? unavailable : oneDecimal.format(tutor.averagePerAttempt),
    };
  });

  protected readonly challengeColumns = computed<GenericTableColumn[]>(() => {
    this.i18n.lang();
    return [
      { key: 'title', header: this.i18n.t(`${KEYS}.challenges.challenge`) },
      { key: 'submitted', header: this.i18n.t(`${KEYS}.challenges.submitted`), align: 'right' },
      { key: 'late', header: this.i18n.t(`${KEYS}.challenges.late`), align: 'right' },
      { key: 'score', header: this.i18n.t(`${KEYS}.challenges.score`), align: 'right' },
      { key: 'ai', header: this.i18n.t(`${KEYS}.challenges.ai`) },
    ];
  });

  /**
   * Rows per page of the challenges table: the list standard, so a course with many practical
   * challenges keeps the section the same height and the professor pages through the rest.
   */
  protected readonly challengesPageSize = signal<number>(PAGE_SIZE.list);
  protected readonly challengesPageSizeOptions = PAGE_SIZE_OPTIONS.list;

  protected readonly challengesPagination = computed<GenericTablePaginationLabels>(() => {
    this.i18n.lang();
    return {
      noun: this.i18n.t(`${KEYS}.challenges.noun`),
      showingLabel: this.i18n.t('common.pagination.showing'),
      ofLabel: this.i18n.t('common.pagination.of'),
      pageSizeLabel: this.i18n.t('common.pagination.pageSize'),
      navLabel: this.i18n.t('common.pagination.nav'),
      previousLabel: this.i18n.t('common.pagination.previous'),
      nextLabel: this.i18n.t('common.pagination.next'),
      pageLabel: this.i18n.t('common.pagination.page'),
    };
  });

  /** One row per challenge, as Prácticos sent them. */
  protected readonly challengeRows = computed<GenericTableRow[]>(() => {
    this.i18n.lang();
    const locale = this.i18n.locale();
    const whole = new Intl.NumberFormat(locale);
    const oneDecimal = new Intl.NumberFormat(locale, { maximumFractionDigits: 1 });
    const noData = this.i18n.t(`${KEYS}.challenges.noData`);
    const titles = this.titles();
    return (this.summary()?.challenges ?? []).map((challenge, index) => ({
      id: challenge.challengeId,
      title:
        (challenge.title && challenge.title.trim() !== '' ? challenge.title.trim() : null) ??
        titles[challenge.challengeId] ??
        this.i18n.t(`${KEYS}.challenges.untitled`, { number: index + 1 }),
      submitted: challenge.submitted === null ? noData : whole.format(challenge.submitted),
      late: challenge.late === null ? noData : whole.format(challenge.late),
      score: challenge.averageScore === null ? noData : oneDecimal.format(challenge.averageScore),
      ai: this.aiCounters(challenge, whole) ?? noData,
    }));
  });

  /** The AI counters of a challenge worth telling, as one line; null when there is nothing. */
  private aiCounters(challenge: CohortPracticalChallenge, whole: Intl.NumberFormat): string | null {
    const parts: string[] = [];
    const add = (key: string, count: number | null | undefined): void => {
      if (count) parts.push(this.i18n.t(`${KEYS}.ai.${key}`, { count: whole.format(count) }));
    };
    add('pending', challenge.aiPending);
    add('reviewRequired', challenge.aiReviewRequired);
    add('keyFallbacks', challenge.teacherKeyFallbacks);
    return parts.length > 0 ? parts.join(' · ') : null;
  }

  protected readonly generatedAt = computed<string>(() =>
    formatGeneratedAt(this.summary()?.generatedAt ?? undefined, this.regionalFormat),
  );

  /** The line under the title while the section is closed. */
  protected readonly summaryLine = computed<string>(() => {
    this.i18n.lang();
    const numbers = this.stats();
    if (!numbers) {
      return this.i18n.t('dashboards.course.summary.sectionLoading');
    }
    if (!this.hasData()) {
      return this.i18n.t(`${KEYS}.summaryNoData`);
    }
    return this.i18n.t(`${KEYS}.summary`, {
      submitted: numbers.submitted,
      total: numbers.total,
      late: numbers.late,
    });
  });
}
