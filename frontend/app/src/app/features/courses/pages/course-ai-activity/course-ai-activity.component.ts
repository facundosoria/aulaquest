import {
  ChangeDetectionStrategy,
  Component,
  computed,
  effect,
  inject,
  input,
  signal,
} from '@angular/core';
import { RouterLink } from '@angular/router';

import {
  GenericButton,
  GenericCallout,
  GenericInput,
  GenericPagination,
  GenericSelect,
  GenericSkeleton,
  GenericTable,
  GenericTableCell,
  type GenericTableColumn,
  type GenericTableRow,
} from '@2026-p4-fe/ui';

import { userErrorMessage } from '../../../../core/http/user-error-message';
import { I18nPort, TPipe } from '../../../../core/i18n';
import { PAGE_SIZE_OPTIONS } from '../../../../core/pagination';
import { TokenStoreService } from '../../../../core/services/token-store.service';
import { ErrorStateComponent } from '../../../../core/ui/error-state/error-state.component';
import { CohortContextFacade } from '../../data-access/cohort-context.facade';
import {
  canRetryCourseCredits,
  courseCreditCost,
  courseCreditDomain,
  courseCreditDomainsByCost,
} from '../../data-access/course-ai-credit-context';
import { createCourseCreditRoster } from '../../data-access/course-credit-roster';
import type {
  CourseCreditQuery,
  CreditGranularity,
} from '../../data-access/course-ai-credit.models';
import { CourseAiCreditsService } from '../../data-access/course-ai-credits.service';
import { CourseCreditPhysicalComponent } from '../../ui/course-credit-physical/course-credit-physical.component';

/** Features named in a student row before folding the rest into "+N". */
const ROW_DOMAINS = 2;

interface SpendStudent {
  id: string;
  name: string;
  cost: string;
  domains: string;
}
type SpendRow = SpendStudent & GenericTableRow;

/**
 * Period activity of the AI Consumption section: cost over time and cost per student, for the same
 * applied date range as the rest of the section. Costs are USD from the backend, never credits.
 * The server searches and orders the roster before returning the selected page.
 */
@Component({
  selector: 'app-course-ai-activity',
  imports: [
    RouterLink,
    TPipe,
    GenericButton,
    GenericCallout,
    GenericInput,
    GenericPagination,
    GenericSelect,
    GenericSkeleton,
    GenericTable,
    GenericTableCell,
    ErrorStateComponent,
    CourseCreditPhysicalComponent,
  ],
  templateUrl: './course-ai-activity.component.html',
  styleUrl: './course-ai-activity.component.css',
  changeDetection: ChangeDetectionStrategy.OnPush,
})
export class CourseAiActivityComponent {
  readonly i18n = inject(I18nPort);
  private readonly session = inject(TokenStoreService);
  private readonly facade = inject(CohortContextFacade);
  private readonly service = inject(CourseAiCreditsService);

  /** Applied date range of the section (inclusive UTC days). */
  readonly range = input.required<{ from: string; to: string }>();
  /** Display names of the course roster, by user id. */
  readonly names = input<Record<string, string>>({});
  protected readonly pageSizeOptions = PAGE_SIZE_OPTIONS.dense;
  readonly granularity = signal<CreditGranularity>('day');
  readonly granularityOptions = computed(() =>
    (['day', 'week', 'month'] as const).map(value => ({
      value,
      label: this.i18n.t('courseAiCredits.period.' + value),
    })),
  );
  readonly errorMessage = (error: unknown): string => userErrorMessage(error, this.i18n);
  readonly canRetry = canRetryCourseCredits;

  readonly query = computed<CourseCreditQuery | undefined>(() => {
    const subjectId = this.session.userId();
    const cohort = this.facade.cohort();
    return subjectId && cohort?.aiEnabled === true && !this.facade.isStudent()
      ? { subjectId, cohortId: cohort.id, ...this.range(), granularity: this.granularity() }
      : undefined;
  });
  readonly summary = this.service.summaryResource(this.query);
  /** The evolution keeps its last report while a new granularity or range loads. */
  readonly evolution = computed(() =>
    this.summary.hasValue() ? this.summary.value()?.physical : undefined,
  );

  /** The per-student list does not depend on the chart granularity: changing it keeps the rows. */
  private readonly studentsQuery = computed<CourseCreditQuery | undefined>(() => {
    const query = this.query();
    return query ? { ...query, granularity: 'day' } : undefined;
  });
  readonly rosterTable = createCourseCreditRoster(this.studentsQuery, {
    key: 'cost',
    direction: 'desc',
  });
  readonly students = this.rosterTable.students;
  readonly pageSize = this.rosterTable.pageSize;
  readonly page = this.rosterTable.page;
  readonly search = this.rosterTable.search;
  readonly sort = this.rosterTable.sort;

  readonly rows = computed<SpendRow[]>(() =>
    (this.rosterTable.result()?.items ?? []).map(row => {
      const name =
        this.names()[row.studentId] ?? this.i18n.t('courseAiCredits.students.unknownName');
      const physical = row.record?.physical;
      if (!physical) {
        return {
          id: row.studentId,
          name,
          cost: this.i18n.t('courseAiCredits.students.noUsage'),
          domains: '',
        };
      }
      const domains = courseCreditDomainsByCost(physical.domains);
      const named = domains
        .slice(0, ROW_DOMAINS)
        .map(domain => courseCreditDomain(domain.key, this.i18n))
        .join(' · ');
      const rest = domains.length - ROW_DOMAINS;
      return {
        id: row.studentId,
        name,
        cost: courseCreditCost(physical.totals.costs, this.i18n),
        domains:
          rest > 0
            ? `${named} ${this.i18n.t('courseAiCredits.students.moreDomains', { count: rest })}`
            : named,
      };
    }),
  );

  readonly columns = computed<GenericTableColumn[]>(() => [
    { key: 'name', header: this.i18n.t('courseAiCredits.students.name'), sortable: true },
    {
      key: 'cost',
      header: this.i18n.t('courseAiCredits.students.cost'),
      align: 'right',
      sortable: true,
    },
    { key: 'domains', header: this.i18n.t('courseAiCredits.students.domains') },
  ]);

  constructor() {
    // Angular 22 idles an undefined request without aborting its previous load.
    effect(() => {
      if (!this.query()) this.summary.set(undefined);
    });
  }

  setGranularity(value: string): void {
    if (value === 'day' || value === 'week' || value === 'month') this.granularity.set(value);
  }

  /** Each column starts from the most relevant order: highest spend first, names A to Z. */
  onSort(event: { key: string; direction: 'asc' | 'desc' }): void {
    if (event.key !== 'name' && event.key !== 'cost') return;
    const current = this.sort();
    const first = event.key === 'name' ? 'asc' : 'desc';
    const direction =
      current.key === event.key ? (current.direction === 'asc' ? 'desc' : 'asc') : first;
    this.sort.set({ key: event.key, direction });
  }

  /** A student's detail lives in the Credits section. */
  studentLink(studentId: string): string[] {
    return [
      '/courses',
      this.query()?.cohortId ?? '',
      'ai-consumption',
      'credits',
      'students',
      studentId,
    ];
  }
}
