import { RouterLink } from '@angular/router';
import {
  ChangeDetectionStrategy,
  Component,
  ElementRef,
  Injector,
  afterNextRender,
  computed,
  effect,
  inject,
  signal,
  untracked,
  viewChild,
} from '@angular/core';

import {
  GenericButton,
  GenericButtonStyle,
  GenericIcon,
  GenericCallout,
  GenericSectionCard,
  GenericEmptyState,
  GenericInput,
  GenericPagination,
  GenericSkeleton,
  GenericStat,
} from '@2026-p4-fe/ui';

import { AnnouncePaginationDirective } from '../../../../core/a11y/pagination-announcer.directive';
import { userErrorMessage } from '../../../../core/http/user-error-message';
import { AppDatePipe, AppDateTimePipe } from '../../../../core/format';
import { I18nPort, TPipe } from '../../../../core/i18n';
import { PAGE_SIZE, PAGE_SIZE_OPTIONS, persistedPageSize } from '../../../../core/pagination';
import type {
  CourseCreditStudentQuery,
  ProfessorCreditStudent,
} from '../../data-access/course-ai-credit.models';
import { ErrorStateComponent } from '../../../../core/ui/error-state/error-state.component';
import { formatCreditDecimal } from '../../../../shared/ai-credits/data-access/ai-credit-format';
import { CreditMovementListComponent } from '../../../../shared/ai-credits/ui/credit-movement-list/credit-movement-list.component';
import { CourseTabHeaderComponent } from '../../../../shared/ui/course-tab-header/course-tab-header.component';
import {
  canRetryCourseCredits,
  createCourseCreditContext,
  sameCreditQuery,
  COURSE_CREDITS_POLL_MS,
} from '../../data-access/course-ai-credit-context';
import { pollEvery } from '../../../../core/utils/poll-every';
import { CourseAiCreditsService } from '../../data-access/course-ai-credits.service';
import { CourseAiConsumptionService } from '../../data-access/course-ai-consumption.service';
import { getParticipantDisplayName } from '../../data-access/cohort-participant.models';

/**
 * Curso › IA › Créditos › one student, for the teaching team (Servicio de LLM / Inteligencia Artificial LF4): what the student received,
 * used and has, and their movements, simple, named by source or AI feature. No reservations,
 * debt, quality nor technical states. The AI usage itself (features, tokens, cost) is on the
 * Consumption tab of the course.
 *
 * The movement history reads one cursor page at a time, with no exact total.
 */
@Component({
  selector: 'app-course-student-ai-credits-page',
  imports: [
    AppDatePipe,
    AppDateTimePipe,
    RouterLink,
    TPipe,
    AnnouncePaginationDirective,
    GenericButton,
    GenericButtonStyle,
    GenericIcon,
    GenericCallout,
    GenericSectionCard,
    GenericEmptyState,
    GenericInput,
    GenericPagination,
    GenericSkeleton,
    GenericStat,
    ErrorStateComponent,
    CourseTabHeaderComponent,
    CreditMovementListComponent,
  ],
  templateUrl: './course-student-ai-credits-page.component.html',
  styleUrl: './course-student-ai-credits-page.component.css',
  changeDetection: ChangeDetectionStrategy.OnPush,
})
export class CourseStudentAiCreditsPageComponent {
  readonly i18n = inject(I18nPort);
  readonly context = createCourseCreditContext();
  private readonly service = inject(CourseAiCreditsService);
  private readonly host = inject<ElementRef<HTMLElement>>(ElementRef);
  private readonly injector = inject(Injector);

  readonly roster = inject(CourseAiConsumptionService).studentsRosterResource(
    () => this.context.query()?.cohortId,
  );
  readonly names = computed<Record<string, string>>(() => {
    if (this.roster.error()) return {};
    return Object.fromEntries(
      (this.roster.value()?.students ?? [])
        .map((student): [string, string] => [student.userId, getParticipantDisplayName(student)])
        .filter(([, name]) => name !== '—'),
    );
  });
  readonly errorMessage = (error: unknown): string => userErrorMessage(error, this.i18n);
  readonly canRetry = canRetryCourseCredits;
  private readonly fromControl = viewChild<GenericInput, ElementRef<HTMLElement>>('fromControl', {
    read: ElementRef,
  });
  private readonly toControl = viewChild<GenericInput, ElementRef<HTMLElement>>('toControl', {
    read: ElementRef,
  });
  applyRange(): void {
    if (!this.context.applyRange())
      (this.context.from() ? this.toControl() : this.fromControl())?.nativeElement
        .querySelector('input')
        ?.focus();
  }
  readonly studentQuery = computed<CourseCreditStudentQuery | undefined>(() => {
    const q = this.context.query();
    const studentId = this.context.studentId();
    return q && studentId ? { ...q, studentId } : undefined;
  });
  readonly detail = this.service.studentResource(this.studentQuery);
  readonly name = computed(
    () =>
      this.names()[this.context.studentId() ?? ''] ??
      this.i18n.t('courseAiCredits.students.unknownName'),
  );
  private readonly retained = signal<
    { query: CourseCreditStudentQuery; data: ProfessorCreditStudent } | undefined
  >(undefined);
  readonly displayed = computed(() => {
    const query = this.studentQuery();
    if (!query || !canRetryCourseCredits(this.detail.error())) return undefined;
    const retained = this.retained();
    return retained && sameCreditQuery(retained.query, query) ? retained.data : undefined;
  });
  /** Recibidos · Usados · Disponibles, each as the service sent it. */
  readonly figures = computed(() => {
    this.i18n.lang();
    const balance = this.displayed()?.balance;
    if (!balance) return [];
    const locale = this.i18n.locale();
    return (['allocated', 'consumed', 'available'] as const).map(key => ({
      key,
      label: this.i18n.t('courseAiCredits.students.' + key),
      value: formatCreditDecimal(balance[key].credits, locale),
    }));
  });

  // Movements --------------------------------------------------------------------------------

  readonly pageSize = persistedPageSize(PAGE_SIZE.list);
  protected readonly pageSizeOptions = PAGE_SIZE_OPTIONS.list;
  protected readonly skeletonRows = Array.from({ length: PAGE_SIZE.list }, (_, i) => i);
  readonly history = this.service.studentMovementsResource(this.studentQuery, this.pageSize);
  readonly historyWindow = this.history.window;
  readonly movements = computed(() => this.historyWindow()?.items ?? []);
  readonly page = this.history.page;

  constructor() {
    effect(() => {
      const query = this.studentQuery();
      if (!query) {
        this.retained.set(undefined);
        return;
      }
      if (this.detail.status() === 'resolved' && this.detail.hasValue()) {
        const data = this.detail.value();
        if (data?.courseCohortId === query.cohortId && data.studentId === query.studentId) {
          const previous = untracked(this.retained);
          this.retained.set({ query, data });
          // A balance that moved since the last read has movements the history does not show yet
          // (a top-up, a use of the Tutor): only then is the newest page read again.
          if (
            previous &&
            sameCreditQuery(previous.query, query) &&
            JSON.stringify(previous.data.balance) !== JSON.stringify(data.balance)
          )
            untracked(() => this.history.refreshLatest());
        }
      }
    });
    // Read again silently while the page is on screen, and at once when its tab comes back.
    pollEvery(() => this.refreshDetail(), {
      intervalMs: COURSE_CREDITS_POLL_MS,
      isBusy: () => this.detail.isLoading(),
    });
    // Angular 22 idles an undefined request without aborting its previous load.
    effect(() => {
      if (!this.studentQuery()) this.detail.set(undefined);
      if (!this.context.query()) this.roster.set(undefined);
    });
  }
  /** Automatic refresh is one detail request; the history follows only when the account moved. */
  refreshDetail(): void {
    if (
      this.studentQuery() &&
      !this.detail.isLoading() &&
      canRetryCourseCredits(this.detail.error())
    )
      this.detail.reload();
  }
  /** Another page: the focus goes to the top of the list and the range is announced. */
  goToPage(page: number): void {
    if (!this.history.goToPage(page)) return;
    afterNextRender(
      () => this.host.nativeElement.querySelector<HTMLElement>('#student-credit-history')?.focus(),
      { injector: this.injector },
    );
  }
  /** A new page size starts again at the first page. */
  setPageSize(size: number): void {
    this.pageSize.set(size);
  }
}
