import {
  ChangeDetectionStrategy,
  Component,
  ElementRef,
  Injector,
  afterNextRender,
  computed,
  inject,
  signal,
  viewChild,
} from '@angular/core';

import {
  GenericButton,
  GenericEmptyState,
  GenericCallout,
  GenericInput,
  GenericSectionCard,
  GenericSkeleton,
  GenericStat,
  GenericTable,
} from '@2026-p4-fe/ui';

import { I18nPort } from '../../../../core/i18n';
import { PAGE_SIZE, PAGE_SIZE_OPTIONS, persistedPageSize } from '../../../../core/pagination';
import { errorStatus } from '../../data-access/http-error.utils';
import { ErrorStateComponent } from '../../../../core/ui/error-state/error-state.component';
import { CourseTabHeaderComponent } from '../../../../shared/ui/course-tab-header/course-tab-header.component';
import { domainLabel } from '../../../admin/slices/17-ai-consumption/data-access/ai-domain-labels';
import { formatUsd } from '../../../admin/slices/17-ai-consumption/data-access/decimal-usd';
import { CohortContextFacade } from '../../data-access/cohort-context.facade';
import { getParticipantDisplayName } from '../../data-access/cohort-participant.models';
import { CourseAiConsumptionService } from '../../data-access/course-ai-consumption.service';
import {
  type CourseAiQuery,
  courseAiDefaultRange,
  courseAiRangeError,
} from '../../data-access/course-ai-consumption.models';
import { CourseAiSectionNavComponent } from '../../ui/course-ai-section-nav/course-ai-section-nav.component';
import { CourseAiHeaderComponent } from '../../ui/course-ai-header/course-ai-header.component';
import { CourseAiActivityComponent } from '../course-ai-activity/course-ai-activity.component';

/** Read-only spending and activity for the selected course and period. */
@Component({
  selector: 'app-cohort-ai-consumption-page',
  imports: [
    CourseTabHeaderComponent,
    CourseAiSectionNavComponent,
    CourseAiHeaderComponent,
    CourseAiActivityComponent,
    GenericButton,
    GenericEmptyState,
    GenericCallout,
    GenericSectionCard,
    GenericInput,
    GenericSkeleton,
    GenericStat,
    GenericTable,
    ErrorStateComponent,
  ],
  templateUrl: './cohort-ai-consumption-page.component.html',
  styleUrl: './cohort-ai-consumption-page.component.css',
  changeDetection: ChangeDetectionStrategy.OnPush,
})
export class CohortAiConsumptionPageComponent {
  readonly i18n = inject(I18nPort);
  private readonly service = inject(CourseAiConsumptionService);
  private readonly facade = inject(CohortContextFacade);
  private readonly injector = inject(Injector);
  readonly aiEnabled = computed(() => this.facade.cohort()?.aiEnabled === true);
  readonly navigationCohortId = computed(() => this.facade.cohort()?.id);
  readonly cohortId = computed(() =>
    this.aiEnabled() && !this.facade.isStudent() ? this.facade.cohort()?.id : undefined,
  );
  readonly from = signal(courseAiDefaultRange().from);
  readonly to = signal(courseAiDefaultRange().to);
  readonly range = signal(courseAiDefaultRange());
  readonly rangeError = signal(false);
  readonly invalidRangeField = signal<'from' | 'to' | null>(null);
  private readonly fromControl = viewChild<GenericInput, ElementRef<HTMLElement>>('fromControl', {
    read: ElementRef,
  });
  private readonly toControl = viewChild<GenericInput, ElementRef<HTMLElement>>('toControl', {
    read: ElementRef,
  });
  readonly query = computed<CourseAiQuery | undefined>(() =>
    this.cohortId()
      ? { cohortId: this.cohortId()!, ...this.range(), includeNonAi: false }
      : undefined,
  );
  readonly summary = this.service.summaryResource(this.query);
  readonly domains = this.service.domainsResource(this.query);
  readonly roster = this.service.studentsRosterResource(this.cohortId);
  readonly rosterStudents = computed(() =>
    this.roster.error()
      ? []
      : (this.roster.value()?.students ?? [])
          .map(student => ({ id: student.userId, name: getParticipantDisplayName(student) }))
          .filter(student => student.name !== '—'),
  );
  /**
   * Whether the roster that names the students is missing (it failed) or partial (some pages did).
   * Either way names are absent below, so the page says so instead of listing nameless students.
   * While pages are still arriving the roster is not complete yet, but nothing is missing: it only
   * counts as partial once every page was tried.
   */
  readonly rosterProblem = computed<'failed' | 'incomplete' | null>(() => {
    if (this.roster.error()) return 'failed';
    const roster = this.roster.value();
    return roster?.pendingPages === 0 && !roster.complete ? 'incomplete' : null;
  });
  readonly rosterNames = computed<Record<string, string>>(() =>
    Object.fromEntries(this.rosterStudents().map(student => [student.id, student.name])),
  );
  readonly analyticsError = computed(() => this.summary.error() ?? this.domains.error());
  readonly analyticsLoading = computed(() => this.summary.isLoading() || this.domains.isLoading());
  readonly skeletonRows = [0, 1, 2];
  readonly domainPageSize = persistedPageSize(PAGE_SIZE.dense, 'courses.aiConsumption.domains');
  readonly providerPageSize = persistedPageSize(PAGE_SIZE.dense, 'courses.aiConsumption.providers');
  protected readonly pageSizeOptions = PAGE_SIZE_OPTIONS.dense;
  readonly domainColumns = computed(() =>
    ['domain', 'calls', 'cost'].map(key => ({
      key,
      header: this.t(key),
      align: this.columnAlignment(key),
    })),
  );
  readonly domainRows = computed(() =>
    this.domains.error() || this.domains.isLoading()
      ? []
      : (this.domains.value()?.items ?? []).map(row => ({
          domain: domainLabel(row.domain, this.i18n),
          calls: row.calls,
          cost: this.money(row.costUsd),
        })),
  );
  readonly providerColumns = computed(() =>
    ['provider', 'cost'].map(key => ({
      key,
      header: this.t(key),
      align: this.columnAlignment(key),
    })),
  );
  readonly providerRows = computed(() =>
    this.summary.error() || this.summary.isLoading()
      ? []
      : (this.summary.value()?.providers ?? []).map(row => ({
          provider: row.provider,
          cost: this.money(row.costUsd),
        })),
  );
  private columnAlignment(key: string): 'left' | 'right' {
    return key === 'domain' || key === 'provider' ? 'left' : 'right';
  }
  t(key: string, params?: Record<string, string | number>): string {
    return this.i18n.t(`courses.aiConsumption.${key}`, params);
  }
  day(value: string): string {
    const [year, month, date] = value.split('-');
    return year && month && date ? `${date}/${month}/${year}` : value;
  }
  money(value: string | null | undefined): string {
    return value == null ? this.t('unknown') : formatUsd(value, this.i18n.locale());
  }
  setDate(field: 'from' | 'to', value: string): void {
    this[field].set(value);
    this.rangeError.set(false);
    this.invalidRangeField.set(null);
  }
  applyRange(): void {
    const error = courseAiRangeError(this.from(), this.to());
    this.rangeError.set(error !== null);
    if (error) {
      const field = courseAiRangeError(this.from(), this.from()) === 'invalidDate' ? 'from' : 'to';
      this.invalidRangeField.set(field);
      afterNextRender(
        () =>
          (field === 'from' ? this.fromControl() : this.toControl())?.nativeElement
            .querySelector<HTMLInputElement>('input')
            ?.focus(),
        { injector: this.injector },
      );
      return;
    }
    this.invalidRangeField.set(null);
    this.range.set({ from: this.from(), to: this.to() });
  }
  retryRoster(): void {
    this.roster.reload();
  }
  retryAnalytics(): void {
    this.summary.reload();
    this.domains.reload();
  }
  isDenied(error: unknown): boolean {
    return errorStatus(error) === 403;
  }
  describeError(error: unknown): string {
    return this.t(this.isDenied(error) ? 'denied' : 'unavailable');
  }
}
