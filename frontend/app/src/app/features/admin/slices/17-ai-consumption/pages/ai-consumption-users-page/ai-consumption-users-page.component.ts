import {
  ChangeDetectionStrategy,
  Component,
  ElementRef,
  computed,
  effect,
  inject,
  linkedSignal,
  signal,
  untracked,
  viewChild,
} from '@angular/core';

import { GenericPagination, GenericTabs, GenericTabItem, GenericTitle } from '@2026-p4-fe/ui';

import { PAGE_SIZE, PAGE_SIZE_OPTIONS, persistedPageSize } from '../../../../../../core/pagination';
import { I18nPort, TPipe } from '../../../../../../core/i18n';
import { HelpHintComponent } from '../../../../../../core/ui/help-hint/help-hint.component';

import { CourseLookupService } from '../../../../data-access/course-lookup.service';
import { UserLookupService } from '../../../../data-access/user-lookup.service';
import { CoursePickerComponent } from '../../../../ui/course-picker/course-picker.component';
import { ConsumptionRole, UserConsumption } from '../../data-access/ai-consumption.models';
import {
  AiConsumptionService,
  ConsumptionReportQuery,
} from '../../data-access/ai-consumption.service';
import { CourseConsumption } from '../../data-access/courses-consumption';
import { UsersSort } from '../../data-access/users-sort';
import { userNamesOf } from '../../data-access/ai-consumption-users-format';
import { ConsumptionProblem, toConsumptionProblem } from '../../data-access/consumption-error';
import { ProfessorDetail, professorDetailOf } from '../../data-access/professor-detail';
import { ConsumptionPageHeadComponent } from '../../ui/consumption-page-head/consumption-page-head.component';
import { ConsumptionStateComponent } from '../../ui/consumption-state/consumption-state.component';
import { AI_CONSUMPTION_HELP_TOPICS } from '../../help-topics';
import { CoursesTableComponent } from '../../ui/courses-table/courses-table.component';
import { ProfessorDetailDrawerComponent } from '../../ui/professor-detail-drawer/professor-detail-drawer.component';
import { ProfessorsTableComponent } from '../../ui/professors-table/professors-table.component';
import { AnnouncePaginationDirective } from '../../../../../../core/a11y/pagination-announcer.directive';

/** Prefix of the ids that link the role tabs to their panels. */
const ROLE_TABS_PREFIX = 'ai-consumption-users-tabs';

/**
 * Consumo IA for courses and professors. LLM applies the cohort filter and sort before paging.
 * The course tab receives each cohort's totals without exposing individual students.
 */
@Component({
  selector: 'app-ai-consumption-users-page',
  standalone: true,
  imports: [
    AnnouncePaginationDirective,
    CoursePickerComponent,
    ConsumptionStateComponent,
    CoursesTableComponent,
    GenericPagination,
    GenericTabs,
    GenericTitle,
    HelpHintComponent,
    ConsumptionPageHeadComponent,
    ProfessorDetailDrawerComponent,
    ProfessorsTableComponent,
    TPipe,
  ],
  template: `
    <!-- What the screen shows and that its amounts are estimated live in the help beside the
         title, not in text under it. -->
    <app-consumption-page-head>
      <generic-title [level]="1">{{ 'admin.aiConsumption.users.title' | t }}</generic-title>
      <app-help-hint [topic]="help.courseUsage" />
      <div filters class="course-filter">
        <app-course-picker
          [label]="'admin.aiConsumption.users.courseFilter.label' | t"
          [labelHidden]="true"
          [allowAll]="true"
          [allLabel]="'admin.courseCatalog.allCourses' | t"
          [value]="courseCohortId() ?? ''"
          (valueChange)="onCourseChange($event)"
        />
      </div>
    </app-consumption-page-head>

    <div class="role-tabs">
      <generic-tabs
        [idPrefix]="roleTabsPrefix"
        [tabs]="roleTabs()"
        [activeId]="role()"
        (tabChange)="selectRole($event.id)"
      />
      <!-- What the open tab counts, and what only the other one does. -->
      <app-help-hint [title]="tabHelpTitle()" [steps]="tabHelpSteps()" />
    </div>

    <app-consumption-state
      [loading]="loading() && !result()"
      [problem]="viewDisabled() ? null : problem()"
      [empty]="viewDisabled() || isEmpty()"
      [emptyTitleKey]="
        viewDisabled()
          ? 'admin.aiConsumption.users.disabledTitle'
          : 'admin.aiConsumption.users.emptyTitle'
      "
      [emptyDescriptionKey]="
        viewDisabled()
          ? 'admin.aiConsumption.users.disabledDescription'
          : 'admin.aiConsumption.users.emptyDescription'
      "
      (retry)="reload()"
    >
      @if (result()) {
        <div
          #listTop
          class="list"
          role="tabpanel"
          tabindex="-1"
          [id]="roleTabsPrefix + '-panel-' + role()"
          [attr.aria-labelledby]="roleTabsPrefix + '-tab-' + role()"
          [attr.aria-busy]="loading()"
        >
          @if (role() === 'PROFESSOR') {
            <app-professors-table
              [professors]="pageItems()"
              [pageSize]="pageSize()"
              [sort]="sort()"
              [courseNames]="courses.names()"
              [userNames]="userNames()"
              (detailRequested)="openDetail($event)"
              (sortChange)="setSort($event)"
            />
          } @else {
            <app-courses-table
              [courses]="coursePageItems()"
              [pageSize]="pageSize()"
              [sort]="sort()"
              [courseNames]="courses.names()"
              (sortChange)="setSort($event)"
            />
          }
        </div>

        @if (pageTotal() > pageSize() || pageSize() !== pageSizeOptions[0]) {
          <div class="pager-row">
            <generic-pagination
              appAnnouncePagination
              [noun]="pagerNounKey() | t"
              [page]="page()"
              [pageSize]="pageSize()"
              [pageSizeOptions]="pageSizeOptions"
              allowCustomPageSize
              [total]="pageTotal()"
              [pageSizeLabel]="'common.pagination.pageSize' | t"
              [navLabel]="'admin.aiConsumption.users.pager.nav' | t"
              [previousLabel]="'admin.aiConsumption.users.pager.previous' | t"
              [nextLabel]="'admin.aiConsumption.users.pager.next' | t"
              [pageLabel]="'admin.aiConsumption.users.pager.pageButton' | t"
              [showingLabel]="'admin.aiConsumption.users.pager.showing' | t"
              [ofLabel]="'admin.aiConsumption.users.pager.of' | t"
              (pageChange)="setPage($event)"
              (pageSizeChange)="setPageSize($event)"
            />
          </div>
        }
      }
    </app-consumption-state>

    <app-professor-detail-drawer
      [open]="detailUserId() !== null"
      [professorName]="detailName()"
      [detail]="detail()"
      [loading]="detailLoading()"
      [problem]="detailProblem()"
      [courseNames]="courses.names()"
      (closed)="closeDetail()"
      (retry)="reloadDetail()"
    />
  `,
  styleUrl: './ai-consumption-users-page.component.css',
  changeDetection: ChangeDetectionStrategy.OnPush,
  providers: [CourseLookupService, UserLookupService],
})
export class AiConsumptionUsersPageComponent {
  private readonly service = inject(AiConsumptionService);
  private readonly i18n = inject(I18nPort);
  protected readonly courses = inject(CourseLookupService);
  private readonly userLookup = inject(UserLookupService);

  protected readonly help = AI_CONSUMPTION_HELP_TOPICS;

  /** Names of the professors of the page that users-service (T01) resolved, keyed by their id. */
  readonly userNames = computed(() => userNamesOf(this.userLookup.users()));

  /** Role of the tab on display: `STUDENT` is the courses tab. The query always sends it. */
  readonly role = signal<ConsumptionRole>('STUDENT');

  /** Help of the open tab: what its rows add up, and what only the other tab counts. */
  readonly tabHelpTitle = computed(() => {
    this.i18n.lang();
    return this.i18n.t(
      this.role() === 'PROFESSOR'
        ? 'admin.aiConsumption.users.professorsTab'
        : 'admin.aiConsumption.users.coursesTab',
    );
  });

  readonly tabHelpSteps = computed(() => {
    this.i18n.lang();
    const tab = this.role() === 'PROFESSOR' ? 'professors' : 'students';
    return [1, 2].map(step => this.i18n.t(`admin.aiConsumption.users.tabHelp.${tab}.step${step}`));
  });

  /** Id of the course the admin picked; null for every course. */
  readonly courseCohortId = signal<string | null>(null);

  /** Zero-based page of the current tab. */
  readonly page = signal(0);

  /** Column and direction the admin picked on a header; null keeps the service order. */
  readonly sort = signal<UsersSort | null>(null);

  /** The selected page, with the order and filters applied across the entire report. */
  readonly query = computed<ConsumptionReportQuery>(() => ({
    role: this.role(),
    courseCohortId: this.courseCohortId() ?? undefined,
    includeNonAi: false,
    page: this.page(),
    size: this.pageSize(),
    sort: this.sort() ?? undefined,
  }));

  private readonly usersResource = this.service.reportResource(() => this.query());

  private readonly currentResult = computed(() => {
    const value = this.usersResource.hasValue() ? this.usersResource.value() : undefined;
    return value && (value.role === 'PROFESSOR') === (this.role() === 'PROFESSOR')
      ? value
      : undefined;
  });

  readonly result = linkedSignal({
    source: () => ({
      role: this.role(),
      course: this.courseCohortId(),
      result: this.currentResult(),
    }),
    computation: ({ role, course, result }, previous): ReturnType<typeof this.currentResult> => {
      if (previous?.source.role === role && previous.source.course === course) {
        return result ?? previous.value;
      }
      return result === previous?.source.result ? undefined : result;
    },
  });

  readonly pageItems = computed<UserConsumption[]>(() => {
    const result = this.result();
    return result?.role === 'PROFESSOR' ? result.items : [];
  });

  readonly coursePageItems = computed<CourseConsumption[]>(() => {
    const result = this.result();
    return result && result.role === undefined ? result.items : [];
  });

  readonly pageTotal = computed(() => this.result()?.page.totalItems ?? 0);

  /** Pages of the current tab; the pager shows only past one. */
  readonly totalPages = computed(() => Math.max(1, Math.ceil(this.pageTotal() / this.pageSize())));

  /** Whether the rows are still loading. */
  readonly loading = computed(() => this.usersResource.isLoading());

  constructor() {
    effect(() => {
      const data = this.result();
      const ids = new Set<string>();
      const listed = data?.items ?? [];
      const breakdown = this.detail()?.courses ?? [];
      for (const item of [...listed, ...breakdown]) {
        if (item.courseCohortId) {
          ids.add(item.courseCohortId);
        }
      }
      if (ids.size > 0) {
        untracked(() => this.courses.request(ids));
      }
      const userIds = this.pageItems()
        .map(item => item.userId)
        .filter(Boolean);
      if (userIds.length > 0) {
        untracked(() => this.userLookup.request(userIds));
      }
    });
    effect(() => {
      const result = this.currentResult();
      if (result?.page.number === this.page()) {
        const last = Math.max(0, result.page.totalPages - 1);
        if (this.page() > last) {
          this.page.set(last);
        }
      }
    });
  }

  /** The failure of the last request, read for the shared state component. */
  readonly problem = computed<ConsumptionProblem | null>(() => {
    const error = this.usersResource.error();
    return error ? toConsumptionProblem(error) : null;
  });

  /**
   * The service answers 404 while `LLM_CONSUMPTION_USER_VIEW_ENABLED` is off, pending the privacy
   * decision: that is a closed view, not a failure to retry.
   */
  readonly viewDisabled = computed(() => this.problem()?.status === 404);

  /** Whether the answer has no rows at all: the shared component shows its empty state. */
  readonly isEmpty = computed(() => {
    if (this.usersResource.error()) {
      return false;
    }
    const value = this.result();
    return value === undefined || value.items.length === 0;
  });

  protected readonly roleTabs = computed<GenericTabItem[]>(() => {
    this.i18n.lang();
    return [
      { id: 'STUDENT', label: this.i18n.t('admin.aiConsumption.users.coursesTab') },
      { id: 'PROFESSOR', label: this.i18n.t('admin.aiConsumption.users.professorsTab') },
    ];
  });

  /** Rows per page; the same on both tabs. */
  readonly pageSize = persistedPageSize(PAGE_SIZE.dense);
  protected readonly pageSizeOptions = PAGE_SIZE_OPTIONS.dense;

  /** Translation key of the noun the pager counts on the tab on display. */
  protected readonly pagerNounKey = computed(() =>
    this.role() === 'PROFESSOR'
      ? 'admin.aiConsumption.users.pager.professorsNoun'
      : 'admin.aiConsumption.users.pager.coursesNoun',
  );

  /** Start of the list, focused after a page change so keyboard users land on the new rows. */
  private readonly listTop = viewChild<ElementRef<HTMLElement>>('listTop');

  /** Professor whose detail drawer is open; null while it is closed. */
  readonly detailUserId = signal<string | null>(null);

  private readonly detailResource = this.service.allUsersResource(() => {
    const userId = this.detailUserId();
    if (userId === null) {
      return undefined;
    }
    return {
      role: 'PROFESSOR',
      userId,
      courseCohortId: this.courseCohortId() ?? undefined,
      includeNonAi: false,
    };
  });

  readonly detail = computed<ProfessorDetail | null>(() =>
    professorDetailOf(
      this.detailResource.hasValue() ? this.detailResource.value()?.items : undefined,
      this.detailUserId(),
    ),
  );

  readonly detailLoading = computed(() => this.detailResource.isLoading());
  readonly detailProblem = computed<ConsumptionProblem | null>(() => {
    const error = this.detailResource.error();
    return error ? toConsumptionProblem(error) : null;
  });

  /** Name of the professor on display, with the same fallback the table uses. */
  readonly detailName = computed(() => {
    this.i18n.lang();
    const id = this.detailUserId();
    if (id === null) {
      return '';
    }
    return this.userNames().get(id) ?? this.i18n.t('admin.aiConsumption.users.professors.unnamed');
  });
  protected readonly roleTabsPrefix = ROLE_TABS_PREFIX;

  selectRole(role: string): void {
    const next: ConsumptionRole = role === 'PROFESSOR' ? 'PROFESSOR' : 'STUDENT';
    this.role.set(next);
    this.page.set(0);
    // The other tab draws its own table, with no arrow picked: the service order again.
    this.sort.set(null);
    this.detailUserId.set(null);
  }

  /**
   * Sorts every row of the tab by the column the admin picked on its header, and goes back to the
   * first page, where the smallest or largest now are.
   *
   * @param sort column and direction the table reported.
   */
  setSort(sort: UsersSort): void {
    this.sort.set(sort);
    this.page.set(0);
  }

  /**
   * Opens the detail of a professor of the table.
   *
   * @param userId professor whose row the admin picked.
   */
  openDetail(userId: string): void {
    this.detailUserId.set(userId);
  }

  /** Closes the detail; the drawer gives the focus back to the button that opened it. */
  closeDetail(): void {
    this.detailUserId.set(null);
  }

  /**
   * Filters the rows by the course the admin picked, and goes back to the first page.
   *
   * @param value id of the course picked; empty for every course.
   */
  onCourseChange(value: string): void {
    this.courseCohortId.set(value === '' ? null : value);
    this.page.set(0);
  }

  /**
   * Shows another page and moves the focus to the start of the list, so a keyboard or screen
   * reader user does not stay on a pager that now sits under different rows.
   *
   * @param page zero-based page to show.
   */
  setPageSize(size: number): void {
    this.pageSize.set(size);
    this.page.set(0);
  }

  setPage(page: number): void {
    this.page.set(page);
    this.listTop()?.nativeElement.focus();
  }

  /** Reads the rows again; the shared state component offers this after a failure. It
   * also asks again for the user names whose lookup failed (a 404 is final and is not repeated). */
  reload(): void {
    this.usersResource.reload();
    this.userLookup.retryFailed();
  }

  reloadDetail(): void {
    this.detailResource.reload();
    this.userLookup.retryFailed();
  }
}
