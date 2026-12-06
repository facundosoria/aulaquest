import { I18nPort, TPipe } from '../../../../core/i18n';
import {
  ChangeDetectionStrategy,
  Component,
  computed,
  effect,
  inject,
  input,
  linkedSignal,
  signal,
} from '@angular/core';
import { RouterLink } from '@angular/router';

import {
  GenericButton,
  GenericButtonStyle,
  GenericEmptyState,
  GenericPagination,
  GenericSegmented,
  GenericSegmentedOption,
  GenericSkeleton,
  GenericViewToggle,
  ViewMode,
} from '@2026-p4-fe/ui';

import { PageComponent } from '../../../../core/layout/page/page.component';
import { valueOr } from '../../../../core/http';
import { PAGE_SIZE_OPTIONS, persistedViewPageSize } from '../../../../core/pagination';
import {
  CohortStatus,
  CourseCohortPageResponse,
} from '../../../courses/data-access/course-cohort.models';
import { CoursesService } from '../../../courses/data-access/courses.service';
import {
  CohortCatalogSummary,
  CohortCatalogSummaryState,
} from '../../data-access/catalog-summary.models';
import { CatalogSummaryService } from '../../data-access/catalog-summary.service';
import { sortCohortsForPicker } from '../../data-access/cohort-picker-order';
import { VitrinaCardComponent } from '../../ui/vitrina-card';
import { ShopCourseItemComponent } from '../shop-course-item/shop-course-item.component';
import {
  persistViewMode,
  readPersistedViewMode,
} from '../../../../core/utils/persisted-view-mode.util';

const VIEW_KEY = 'tpi.view.marketplace';
import { AnnouncePaginationDirective } from '../../../../core/a11y/pagination-announcer.directive';
import { DEFAULT_HEADING, DEFAULT_SUBTITLE } from './catalog-manage-list-headings';

/** How the picker is used: managing a cohort's vitrina, or entering its market. */
export type CohortCardMode = 'manage' | 'enter';

export {
  DEFAULT_HEADING,
  DEFAULT_SUBTITLE,
  STUDENT_HEADING,
  STUDENT_SUBTITLE,
} from './catalog-manage-list-headings';

const SCOPE_VALUES = ['active', 'all'] as const;

/**
 * Course picker of the marketplace, for every role. In `manage` mode (a
 * professor) it lists their cohorts to manage each vitrina: only the ACTIVE
 * ones at `/marketplace`, ALL of them, across every status, at
 * `/marketplace/manage` (where a draft cohort is reachable, regardless of the
 * Courses screen's own filter state); each page links to the other. In
 * `enter` mode (any other role at `/marketplace`) it lists the user's ACTIVE
 * courses, to enter their market. The route data sets the mode, the status
 * and the heading of each entry point.
 */
@Component({
  selector: 'app-catalog-manage-list-page',
  standalone: true,
  imports: [
    AnnouncePaginationDirective,
    GenericButton,
    GenericButtonStyle,
    GenericEmptyState,
    GenericPagination,
    GenericSegmented,
    GenericSkeleton,
    PageComponent,
    RouterLink,
    GenericViewToggle,
    ShopCourseItemComponent,
    TPipe,
    VitrinaCardComponent,
  ],
  template: `
    <app-page [title]="headingText()" [subtitle]="subtitleText()">
      <div actions class="head-tools">
        @if (pickerMode() === 'manage') {
          <generic-segmented
            size="sm"
            [label]="'marketplace.misc.list.scopeLabel' | t"
            [options]="scopeOptions()"
            [(value)]="scope"
          />
        }
        <generic-view-toggle
          [groupLabel]="
            (pickerMode() === 'manage'
              ? 'marketplace.misc.list.viewCohorts'
              : 'marketplace.misc.list.viewCourses'
            ) | t
          "
          [cardsLabel]="'marketplace.catalog.store.viewCards' | t"
          [cardsTitle]="'marketplace.catalog.store.viewCardsTitle' | t"
          [listLabel]="'marketplace.catalog.store.viewList' | t"
          [listTitle]="'marketplace.catalog.store.viewListTitle' | t"
          [(mode)]="view"
        />
      </div>

      <div class="page-body">
        @if (pickerMode() === 'enter') {
          <!--
            The section is not live in this mode: each card fills its reach on its own and
            would be read card by card. This mounted region announces only the list outcome.
          -->
          <p class="visually-hidden" role="status">{{ statusMessage() }}</p>
        }

        <!-- Not a <main>: the app shell already provides the page's main landmark. -->
        <div class="cohorts-section" [attr.aria-live]="pickerMode() === 'manage' ? 'polite' : null">
          @if (firstLoad()) {
            <div
              class="vit-list"
              [attr.data-view]="view()"
              role="status"
              [attr.aria-label]="'marketplace.misc.list.loadingAria' | t: { noun: noun() }"
              aria-busy="true"
            >
              @for (placeholder of skeletons(); track placeholder) {
                <generic-skeleton variant="card" aria-hidden="true" />
              }
            </div>
          } @else if (error()) {
            <generic-empty-state
              role="status"
              [title]="'marketplace.misc.list.loadFailedTitle' | t: { noun: noun() }"
              [description]="'marketplace.misc.list.loadFailedDescription' | t"
            >
              <generic-button action variant="ghost" size="sm" (click)="reload()">
                {{ 'marketplace.misc.list.retry' | t }}
              </generic-button>
            </generic-empty-state>
          } @else if (cohorts().length === 0) {
            @if (pickerMode() === 'enter') {
              <generic-empty-state
                [title]="'marketplace.misc.list.noCoursesTitle' | t"
                [description]="'marketplace.misc.list.noCoursesDescription' | t"
              >
                <a genericButton action variant="primary" size="sm" routerLink="/roadmap/student">
                  {{ 'marketplace.misc.list.toMyClasses' | t }}
                </a>
              </generic-empty-state>
            } @else if (onlyActive()) {
              <generic-empty-state
                icon="chest"
                [title]="'marketplace.misc.list.noActiveTitle' | t"
                [description]="'marketplace.misc.list.noActiveDescription' | t"
              >
                <generic-button action variant="secondary" size="sm" (click)="scope.set('all')">
                  {{ 'marketplace.misc.list.seeAll' | t }}
                </generic-button>
              </generic-empty-state>
            } @else {
              <generic-empty-state
                [title]="'marketplace.misc.list.noCohortsTitle' | t"
                [description]="'marketplace.misc.list.noCohortsDescription' | t"
              >
                <a genericButton action variant="primary" size="sm" routerLink="/courses">
                  {{ 'marketplace.misc.list.toMyCourses' | t }}
                </a>
              </generic-empty-state>
            }
          } @else {
            <div
              class="vit-list"
              [attr.data-view]="view()"
              role="region"
              [attr.aria-busy]="isLoading() || null"
              [attr.aria-label]="
                (pickerMode() === 'enter'
                  ? 'marketplace.misc.list.regionEnter'
                  : 'marketplace.misc.list.regionManage'
                ) | t
              "
            >
              @for (cohort of cohorts(); track cohort.id) {
                @if (pickerMode() === 'manage') {
                  <app-vitrina-card
                    [cohort]="cohort"
                    [view]="view()"
                    [summary]="summaryFor(cohort.id)"
                  />
                } @else {
                  <app-shop-course-item [cohort]="cohort" [view]="view()" />
                }
              }
            </div>

            @if (totalElements() > 0) {
              <generic-pagination
                appAnnouncePagination
                class="pagination"
                [noun]="noun()"
                [total]="totalElements()"
                [pageSize]="pageSize()"
                [pageSizeOptions]="pageSizeOptions()"
                allowCustomPageSize
                [page]="page()"
                (pageChange)="page.set($event)"
                (pageSizeChange)="setPageSize($event)"
                [showingLabel]="'common.pagination.showing' | t"
                [ofLabel]="'common.pagination.of' | t"
                [pageSizeLabel]="'common.pagination.pageSize' | t"
                [navLabel]="'common.pagination.nav' | t"
                [previousLabel]="'common.pagination.previous' | t"
                [nextLabel]="'common.pagination.next' | t"
                [pageLabel]="'common.pagination.page' | t"
              />
            }
          }
        </div>
      </div>
    </app-page>
  `,
  styleUrl: './catalog-manage-list-page.component.css',
  changeDetection: ChangeDetectionStrategy.OnPush,
})
export class CatalogManageListPageComponent {
  private readonly i18n = inject(I18nPort);
  private readonly coursesService = inject(CoursesService);
  private readonly catalogSummaryService = inject(CatalogSummaryService);

  /**
   * Page heading, set per entry point through the route data. The router's
   * input binding runs in `alwaysUndefined` mode and sets `undefined` when a
   * route has no such data key, which would override an `input()` default, so
   * the fallback lives in {@link headingText} instead.
   */
  readonly heading = input<string>();

  /** Line under the heading, set per entry point through the route data. */
  readonly subtitle = input<string>();

  readonly headingText = computed(() => {
    this.i18n.lang();
    return this.i18n.t(this.heading() ?? DEFAULT_HEADING);
  });

  readonly subtitleText = computed(() => {
    this.i18n.lang();
    return this.i18n.t(this.subtitle() ?? DEFAULT_SUBTITLE);
  });

  /**
   * `manage` lists every cohort a professor teaches, to manage its vitrina;
   * `enter` lists the user's active courses, to enter their market. Both read
   * GET /course/course-cohorts/me, which answers every role.
   */
  readonly mode = input<CohortCardMode>();

  /** {@link mode} with its `manage` fallback (see {@link heading} for why). */
  readonly pickerMode = computed<CohortCardMode>(() => this.mode() ?? 'manage');

  /**
   * Status filter bound from route data: a professor's `/marketplace` sets
   * `ACTIVE`. Enter mode always lists `ACTIVE` courses; manage mode follows
   * the {@link scope} switch instead, which starts from this value.
   */
  readonly status = input<CohortStatus | 'ALL'>();

  readonly scopeOptions = computed((): GenericSegmentedOption[] => {
    this.i18n.lang();
    return SCOPE_VALUES.map(value => ({
      value,
      label: this.i18n.t(`marketplace.misc.list.scope${value === 'active' ? 'Active' : 'All'}`),
    }));
  });

  /** Which cohorts a professor sees: the route's status decides where it starts. */
  readonly scope = linkedSignal<string>(() => (this.status() === 'ACTIVE' ? 'active' : 'all'));

  readonly view = signal<ViewMode>(readPersistedViewMode(VIEW_KEY, 'cards'));

  constructor() {
    effect(() => {
      persistViewMode(VIEW_KEY, this.view());
    });
  }

  /** The shared options of the active view; the size goes back to its default when the view changes. */
  readonly pageSizeOptions = computed(() =>
    this.view() === 'list' ? PAGE_SIZE_OPTIONS.list : PAGE_SIZE_OPTIONS.cards,
  );
  readonly pageSize = persistedViewPageSize(() => this.view());

  readonly cohortStatus = computed<CohortStatus | 'ALL'>(() => {
    if (this.pickerMode() === 'enter') {
      return 'ACTIVE';
    }
    return this.scope() === 'active' ? 'ACTIVE' : 'ALL';
  });

  /** Manage mode narrowed to active cohorts: drafts are one switch away. */
  readonly onlyActive = computed(
    () => this.pickerMode() === 'manage' && this.cohortStatus() === 'ACTIVE',
  );

  /** How the listed items are named (students and professors get separate keys; es uses `cursos` for both). */
  readonly noun = computed(() => {
    this.i18n.lang();
    return this.i18n.t(
      this.pickerMode() === 'enter'
        ? 'marketplace.misc.list.nounCourses'
        : 'marketplace.misc.list.nounCohorts',
    );
  });

  /** Current page; the first one again whenever the listed status or the page size changes. */
  readonly page = linkedSignal({
    source: () => `${this.cohortStatus()}|${this.pageSize()}`,
    computation: () => 0,
  });

  /** Placeholder cards shown while the first page loads, one per card of a page. */
  readonly skeletons = computed(() => Array.from({ length: this.pageSize() }, (_, index) => index));

  // Quiet: the page shows its own error state with a retry.
  private readonly cohortsResource = this.coursesService.getMyCohortsResource(
    () => this.cohortStatus(),
    () => this.page(),
    () => this.pageSize(),
    { quiet: true },
  );

  /**
   * The last page that arrived. A new page or scope makes the resource drop its value while it
   * loads, so rendering from it would swap the cards for placeholders on every page change.
   */
  private readonly lastPage = linkedSignal<
    CourseCohortPageResponse | undefined,
    CourseCohortPageResponse | undefined
  >({
    source: () => valueOr(this.cohortsResource, undefined),
    computation: (next, previous) => next ?? previous?.value,
  });

  /**
   * Cohorts of the current page. In enter mode (students), strictly ACTIVE only (drafts and archived are excluded).
   * In manage mode, active first, then drafts, then archived.
   */
  readonly cohorts = computed(() => {
    const raw = this.lastPage()?.content ?? [];
    if (this.pickerMode() === 'enter') {
      return raw.filter(cohort => cohort.status === 'ACTIVE');
    }
    return sortCohortsForPicker(raw);
  });
  readonly totalElements = computed(() => this.lastPage()?.totalElements ?? 0);
  readonly isLoading = computed(() => this.cohortsResource.isLoading());
  /** Only the first load shows placeholders; a new page keeps the previous cards, marked busy. */
  readonly firstLoad = computed(() => this.isLoading() && !this.lastPage());
  readonly error = computed(() => this.cohortsResource.error());

  /** Outcome of the list in enter mode, read by the mounted status region. */
  readonly statusMessage = computed(() => {
    this.i18n.lang();
    if (this.isLoading())
      return this.i18n.t('marketplace.misc.list.loadingAria', { noun: this.noun() });
    if (this.error())
      return this.i18n.t('marketplace.misc.list.loadFailedTitle', { noun: this.noun() });
    if (this.cohorts().length === 0) return this.i18n.t('marketplace.misc.list.noCoursesTitle');
    const total = this.totalElements();
    return this.i18n.t(
      total === 1
        ? 'marketplace.misc.list.statusCourseOne'
        : 'marketplace.misc.list.statusCourseMany',
      {
        total,
      },
    );
  });

  /**
   * Vitrina figures of the cohorts on the current page, in a single request.
   * Only professors manage vitrinas, so enter mode asks for nothing.
   */
  private readonly summaryResource = this.catalogSummaryService.summaryResource(() =>
    this.pickerMode() === 'manage' ? this.cohorts().map(cohort => cohort.id) : [],
  );

  private readonly summariesByCourse = computed(() => {
    const byCourse = new Map<string, CohortCatalogSummary>();
    for (const summary of this.summaryResource.value() ?? []) {
      byCourse.set(summary.courseId, summary);
    }
    return byCourse;
  });

  /**
   * Summary for one card: `undefined` while loading, the figures when they
   * arrived, `null` when the request failed or left the cohort out. A failed
   * summary never blocks the list.
   */
  summaryFor(cohortId: string): CohortCatalogSummaryState {
    if (this.summaryResource.error()) {
      return null;
    }
    if (this.summaryResource.isLoading() || !this.summaryResource.hasValue()) {
      return undefined;
    }
    return this.summariesByCourse().get(cohortId) ?? null;
  }

  setPageSize(size: number): void {
    this.pageSize.set(size);
  }

  reload(): void {
    this.cohortsResource.reload();
  }
}
