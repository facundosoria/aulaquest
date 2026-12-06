import {
  ChangeDetectionStrategy,
  Component,
  computed,
  effect,
  inject,
  signal,
  untracked,
} from '@angular/core';
import { takeUntilDestroyed, toSignal } from '@angular/core/rxjs-interop';
import { ActivatedRoute, Router, RouterLink } from '@angular/router';
import { map } from 'rxjs';
import {
  GenericBadge,
  GenericButton,
  GenericButtonStyle,
  GenericCard,
  GenericEmptyState,
  GenericFitPage,
  type GenericPageCapacity,
  GenericPagination,
  GenericSelect,
  type GenericSelectOption,
  GenericSkeleton,
  GenericViewToggle,
  ViewMode,
} from '@2026-p4-fe/ui';
import { RegionalFormatService } from '../../../../../core/format';
import { I18nPort, TPipe } from '../../../../../core/i18n';
import { PermissionsService } from '../../../../../core/services/permissions.service';
import { PAGE_SIZE_OPTIONS } from '../../../../../core/pagination';
import {
  BreadcrumbService,
  PageCrumb,
} from '../../../../../core/layout/breadcrumb/breadcrumb.service';
import { PageComponent } from '../../../../../core/layout/page/page.component';
import { HelpHintComponent } from '../../../../../core/ui/help-hint/help-hint.component';
import { CohortContextFacade } from '../../../../courses/data-access/cohort-context.facade';
import { cohortDisplayName } from '../../../../courses/data-access/cohort-settings.models';
import { IntegrityReviewService } from '../../data-access/integrity-review.service';
import { THEORY_HELP_TOPICS } from '../../help-topics';
import {
  IntegrityReviewRow,
  IntegrityReviewTableComponent,
} from '../../ui/integrity-review-table/integrity-review-table.component';
import { TheoryNavComponent } from '../../ui/theory-nav/theory-nav.component';
import { windowFitHeight } from '../../../../../core/ui/window-fit/window-fit';

/** UI preference: the view of the integrity queue the professor chose last (`list-views` skill). */
export const INTEGRITY_VIEW_KEY = 'tpi.view.challenges.integrityReview';

/** How one attempt card is measured: as many columns as fit, the pager below them. */
export const CARDS_FIT = {
  itemWidth: 352,
  itemHeight: 190,
  gap: 12,
  // The pager below the cards, with its gap and a little slack.
  footerHeight: 76,
  maxColumns: 4,
} as const;

/** How one attempt row is measured: one per line, under the header row of the table. */
export const LIST_FIT = {
  itemWidth: 1,
  // A row measures 59 px with the title and the names on one line.
  itemHeight: 60,
  gap: 0,
  // The header row of the table, and the pager below it.
  footerHeight: 52 + 76,
  maxColumns: 1,
} as const;

/** The view saved last; cards by default, since each attempt reads as a unit to open. */
const savedViewMode = (): ViewMode => {
  try {
    return localStorage.getItem(INTEGRITY_VIEW_KEY) === 'list' ? 'list' : 'cards';
  } catch {
    return 'cards';
  }
};

@Component({
  selector: 'app-integrity-review-page',
  standalone: true,
  imports: [
    HelpHintComponent,
    RouterLink,
    GenericBadge,
    GenericButton,
    GenericButtonStyle,
    GenericCard,
    GenericEmptyState,
    GenericFitPage,
    GenericPagination,
    GenericSelect,
    GenericSkeleton,
    GenericViewToggle,
    IntegrityReviewTableComponent,
    PageComponent,
    TheoryNavComponent,
    TPipe,
  ],
  host: { 'data-fit-viewport': '' },
  changeDetection: ChangeDetectionStrategy.OnPush,
  template: `
    <section class="review-page" [style.height.px]="frameHeight()">
      <!-- Inside a course the review is that course's: the global tabs would leave it. -->
      @if (!cohortId()) {
        <app-theory-nav />
      }
      <!-- The same header as the correction list: the page title, the way back and the view on one line. -->
      <app-page
        focusTitle
        [title]="'integrity.title' | t"
        [backLink]="backLink()"
        [backLabel]="backLabel()"
      >
        <!-- What the queue is, behind the "i" beside the title, as in the correction list. -->
        <app-help-hint titleAside [topic]="helpTopic" />
        <generic-view-toggle
          actions
          size="control"
          [mode]="viewMode()"
          (modeChange)="setViewMode($event)"
          [groupLabel]="'integrity.view.label' | t"
          [cardsLabel]="'integrity.view.cards' | t"
          [cardsTitle]="'integrity.view.cardsTitle' | t"
          [listLabel]="'integrity.view.list' | t"
          [listTitle]="'integrity.view.listTitle' | t"
        />
      </app-page>
      @if (activeCourseId()) {
        <div class="toolbar">
          <!-- Opened from a challenge, the review is that challenge's: its name, not a filter that leaves it. -->
          @if (originChallengeId()) {
            <p class="challenge-context">
              {{ 'integrity.challengeContext' | t: { title: challengeTitle(originChallengeId()) } }}
            </p>
          } @else {
            <generic-select
              class="filter"
              [label]="'integrity.challengeFilter' | t"
              [options]="challengeOptions()"
              [value]="service.challengeId()"
              (valueChange)="setChallenge($event)"
            />
          }
        </div>
      }
      <!-- What is left of the window holds as many attempts as fit: no inner scroll, the rest pages. -->
      <div
        class="results"
        genericFitPage
        [itemWidth]="fit().itemWidth"
        [itemHeight]="fit().itemHeight"
        [gap]="fit().gap"
        [footerHeight]="fit().footerHeight"
        [maxColumns]="fit().maxColumns"
        (capacityChange)="onCapacity($event)"
      >
        <p class="tpi-sr-only" role="status">
          @if (service.list.isLoading()) {
            {{ 'integrity.loading' | t }}
          }
        </p>
        @if (!activeCourseId()) {
          <!-- Alerts are read per course: without one the list would only ever be empty. -->
          <generic-empty-state [title]="'integrity.chooseCourseTitle' | t" />
        } @else if (service.list.isLoading() && !service.list.value()) {
          <div
            class="reviews"
            aria-busy="true"
            [style.grid-template-columns]="'repeat(' + columns() + ', minmax(0, 1fr))'"
          >
            @for (placeholder of [0, 1, 2, 3]; track placeholder) {
              <generic-skeleton variant="card" />
            }
          </div>
        } @else if (service.list.error()) {
          <generic-empty-state
            [title]="'integrity.errorTitle' | t"
            [description]="'integrity.errorDescription' | t"
          >
            <generic-button action variant="ghost" size="sm" (click)="service.list.reload()">
              {{ 'integrity.retry' | t }}
            </generic-button>
          </generic-empty-state>
        } @else if ((service.list.value()?.items?.length ?? 0) === 0) {
          <generic-empty-state [title]="'integrity.emptyTitle' | t" />
        } @else {
          <div class="results-list" [attr.aria-busy]="service.list.isLoading()">
            @if (viewMode() === 'list') {
              <app-integrity-review-table [caption]="'integrity.listLabel' | t" [items]="rows()" />
            } @else {
              <ul
                class="reviews"
                [attr.aria-label]="'integrity.listLabel' | t"
                [style.grid-template-columns]="'repeat(' + columns() + ', minmax(0, 1fr))'"
              >
                @for (item of service.list.value()?.items ?? []; track item.evaluationId) {
                  <li>
                    <generic-card padding="md">
                      <article class="review">
                        <div class="review-head">
                          <h3>{{ challengeTitle(item.challengeId) }}</h3>
                          <generic-badge tone="neutral" appearance="outline" size="sm">
                            {{ item.attemptLabel }}
                          </generic-badge>
                        </div>
                        <p class="student">
                          <span class="student-label">{{ 'integrity.studentNameLabel' | t }}</span>
                          @if (studentName(item.studentName); as name) {
                            <span class="student-name">{{ name }}</span>
                          } @else {
                            <span class="student-missing">
                              {{ 'integrity.studentUnavailable' | t }}
                            </span>
                          }
                        </p>
                        <div class="review-counts">
                          <generic-badge tone="gold" appearance="soft" size="sm">
                            {{ countLabel('integrity.openAlerts', item.openFlags) }}
                          </generic-badge>
                          <span>
                            {{ countLabel('integrity.flaggedQuestions', item.flaggedQuestions) }}
                          </span>
                        </div>
                        <footer class="review-foot">
                          <time [attr.datetime]="item.submittedAt">
                            {{ formatDate(item.submittedAt) }}
                          </time>
                          <a
                            genericButton
                            variant="secondary"
                            size="sm"
                            [routerLink]="[item.evaluationId]"
                            queryParamsHandling="preserve"
                            [attr.aria-label]="
                              'integrityResolution.actionOn'
                                | t
                                  : {
                                      action: ('integrity.viewDetail' | t),
                                      subject:
                                        studentName(item.studentName) ??
                                        formatDate(item.submittedAt),
                                    }
                            "
                          >
                            {{ 'integrity.viewDetail' | t }}
                          </a>
                        </footer>
                      </article>
                    </generic-card>
                  </li>
                }
              </ul>
            }
          </div>
          @if (service.list.value(); as result) {
            <nav class="pagination" [attr.aria-label]="'integrity.pagination' | t">
              <generic-pagination
                [page]="service.page()"
                (pageChange)="service.page.set($event)"
                [pageSize]="service.size()"
                [pageSizeOptions]="pageSizeOptions"
                allowCustomPageSize
                (pageSizeChange)="onPageSizeChange($event)"
                [total]="result.total"
                [noun]="'integrity.attemptsNoun' | t"
                [navLabel]="'integrity.pagination' | t"
                [previousLabel]="'common.pagination.previous' | t"
                [nextLabel]="'common.pagination.next' | t"
                [pageLabel]="'common.pagination.page' | t"
                [showingLabel]="'common.pagination.showing' | t"
                [ofLabel]="'common.pagination.of' | t"
                [pageSizeLabel]="'common.pagination.pageSize' | t"
              />
            </nav>
          }
        }
      </div>
    </section>
  `,
  styles: [
    `
      :host {
        display: block;
        min-width: 0;
      }
      /* Fixed to what the window leaves: tabs, title and filters on top, the results fill the rest. */
      /* A column, not a grid of fixed rows: inside a course there are no tabs, and a missing row left the
         results sized by their own content, so the measure and the page size chased each other forever. */
      .review-page {
        display: flex;
        flex-direction: column;
        gap: var(--space-4);
        min-height: 24rem;
        /* A fallback: on a low window or at 200 % zoom, what does not fit is still reachable. */
        overflow-y: auto;
        /* The kit tabs bleed past the page edges; without this, overflow-y turns on a sideways scroll. */
        overflow-x: hidden;
      }
      .toolbar {
        display: flex;
        flex-wrap: wrap;
        align-items: flex-end;
        gap: var(--space-3) var(--space-4);
      }
      .filter {
        flex: 0 1 32rem;
        min-width: 0;
      }
      .challenge-context {
        margin: 0;
        font-weight: 600;
      }
      /* The attempts that fit on top and the pager pinned to the bottom, whatever the page holds. */
      .review-page > * {
        flex: none;
        min-width: 0;
      }
      .review-page > .results {
        flex: 1 1 0;
      }
      .results {
        display: flex;
        flex-direction: column;
        gap: var(--space-3);
        min-height: 0;
      }
      .results-list {
        flex: none;
      }
      .pagination {
        flex: none;
        margin-top: auto;
        padding-block: var(--space-2);
        border-top: 1px solid var(--tpi-border);
      }
      .pagination > generic-pagination {
        display: block;
        width: 100%;
        min-width: 0;
      }
      .reviews {
        display: grid;
        gap: var(--space-3);
        /* Every card is as tall as the tallest one, whatever it holds. */
        grid-auto-rows: 1fr;
        list-style: none;
        margin: 0;
        padding: 0;
      }
      .reviews li {
        display: grid;
        min-width: 0;
      }
      /* A grid, not a percentage: the card box stretches to the row however tall its siblings are. */
      .reviews generic-card {
        display: grid;
        min-width: 0;
      }
      .review {
        display: flex;
        flex-direction: column;
        gap: var(--space-2);
        height: 100%;
      }
      .review-head,
      .review-counts {
        display: flex;
        align-items: center;
        gap: var(--space-2);
        flex-wrap: wrap;
      }
      h3 {
        margin: 0;
        font-size: var(--fs-body);
      }
      p {
        margin: 0;
      }
      .student-label {
        margin-inline-end: var(--space-1);
        color: var(--tpi-text-secondary);
      }
      .student-name {
        font-weight: 600;
      }
      .student-missing,
      .review-counts span {
        color: var(--tpi-text-secondary);
      }
      .review-foot {
        display: flex;
        align-items: center;
        justify-content: space-between;
        gap: var(--space-2) var(--space-4);
        flex-wrap: wrap;
        margin-top: auto;
        padding-top: var(--space-2);
      }
      .review-foot time {
        color: var(--tpi-text-secondary);
        font-variant-numeric: tabular-nums;
      }
    `,
  ],
})
export class IntegrityReviewPageComponent {
  protected readonly service = inject(IntegrityReviewService);
  private readonly regionalFormat = inject(RegionalFormatService);
  protected readonly helpTopic = THEORY_HELP_TOPICS.integrityQueue;
  private readonly i18n = inject(I18nPort);
  private readonly router = inject(Router);
  private readonly query = inject(ActivatedRoute).queryParamMap;
  private readonly cohortContext = inject(CohortContextFacade);
  /**
   * The course tab to go back to: Entregas asks for `authorChallenges`, which the GESTOR and ADMIN
   * readers of this page lack, so they go back to the gradebook instead of a route that denies them.
   */
  private readonly courseTab = inject(PermissionsService).can('authorChallenges')
    ? { segment: 'submissions', labelKey: 'courses.routes.gradesSubmissions.title' }
    : { segment: 'grades', labelKey: 'courses.routes.grades.title' };
  /** The course the professor came from (`?cohortId=`); empty when the review is opened on its own. */
  protected readonly cohortId = toSignal(
    this.query.pipe(map(params => params.get('cohortId') ?? '')),
    { initialValue: '' },
  );
  /**
   * The course the list is about: the one in the URL, else the active course of the context (the
   * last one the professor opened), else none. Without a course the page asks for one instead.
   */
  protected readonly activeCourseId = computed(() => {
    const fromUrl = this.cohortId();
    return fromUrl !== '' ? fromUrl : (this.cohortContext.cohort()?.id ?? '');
  });
  /**
   * The challenge the review was opened from (`?challengeId=`), not the one the filter shows: the
   * filter only changes what the list holds, so the way back must not follow it.
   */
  protected readonly originChallengeId = toSignal(
    this.query.pipe(map(params => params.get('challengeId') ?? '')),
    { initialValue: '' },
  );
  /**
   * Back to where the professor came from: the tracking of the challenge in that course, or the
   * Entregas tab of the course; opened on its own, the crumb above decides. A tree, not a path: the
   * tracking carries its course in the query.
   */
  protected readonly backLink = computed(() => {
    const cohortId = this.cohortId();
    if (!cohortId) return undefined;
    const challengeId = this.originChallengeId();
    return challengeId
      ? this.router.createUrlTree(['/challenges', challengeId, 'tracking'], {
          queryParams: { cohortId },
        })
      : this.router.createUrlTree(['/courses', cohortId, this.courseTab.segment]);
  });
  protected readonly backLabel = computed(() => {
    if (!this.cohortId()) return undefined;
    return this.i18n.t(
      this.originChallengeId() ? 'submissionTracking.title' : this.courseTab.labelKey,
    );
  });
  /** The queue takes what the window leaves, so the pager stays at the bottom however many attempts. */
  protected readonly frameHeight = windowFitHeight();
  /** Cards or table; the choice is remembered for the next visit. */
  protected readonly viewMode = signal<ViewMode>(savedViewMode());
  /** Size of one attempt in the current view, to measure how many fit. */
  protected readonly fit = computed(() => (this.viewMode() === 'cards' ? CARDS_FIT : LIST_FIT));
  protected readonly pageSizeOptions = PAGE_SIZE_OPTIONS.dense;
  /** Size the professor picked; while set, the window measure no longer resizes the page. */
  private readonly chosenSize = signal<number | null>(null);
  /** Columns of the cards, as many as the measure fits. */
  protected readonly columns = signal(1);

  constructor() {
    // Load the course on cold entry so the breadcrumb carries the real course name.
    effect(() => {
      const cohortId = this.cohortId();
      if (cohortId && this.cohortContext.cohort()?.id !== cohortId) {
        untracked(() => this.cohortContext.loadCohort(cohortId));
      }
    });
    // Opened from a course, the crumbs above the page mirror the full course hierarchy.
    inject(BreadcrumbService).bindParentCrumb(() => {
      const cohortId = this.cohortId();
      if (!cohortId) return null;
      const cohort = this.cohortContext.cohort();
      const crumbs: PageCrumb[] = [
        { label: this.i18n.t('navbar.items.courses'), path: '/courses' },
      ];
      if (cohort?.id === cohortId) {
        crumbs.push({
          label: cohortDisplayName(cohort),
          path: `/courses/${encodeURIComponent(cohortId)}/general`,
        });
      }
      crumbs.push({
        label: this.i18n.t(this.courseTab.labelKey),
        path: `/courses/${encodeURIComponent(cohortId)}/${this.courseTab.segment}`,
      });
      const challengeId = this.originChallengeId();
      if (challengeId) {
        crumbs.push({
          label: this.i18n.t('submissionTracking.title'),
          path: `/challenges/${encodeURIComponent(challengeId)}/tracking?cohortId=${encodeURIComponent(cohortId)}`,
        });
      }
      return crumbs;
    });
    // The service outlives the page: every visit says which course and challenge it is about.
    this.query.pipe(takeUntilDestroyed()).subscribe(params => {
      this.service.challengeId.set(params.get('challengeId') ?? '');
      this.service.page.set(0);
    });
    // The course of the list follows the URL or, when it has none, the active course of the context. A
    // new course restarts the list from its first page, as a new URL does.
    effect(() => {
      const cohortId = this.activeCourseId();
      untracked(() => {
        if (this.service.cohortId() === cohortId) return;
        this.service.cohortId.set(cohortId);
        this.service.page.set(0);
      });
    });
  }

  /**
   * Asks for as many attempts as fit the results area, keeping the first one on screen in view.
   * @param capacity rows and columns that fit, measured by the area
   */
  protected onCapacity(capacity: GenericPageCapacity): void {
    this.columns.set(capacity.columns);
    if (this.chosenSize() !== null) return;
    const size = this.service.size();
    if (capacity.pageSize === size) return;
    const firstShown = this.service.page() * size;
    this.service.size.set(capacity.pageSize);
    this.service.page.set(Math.floor(firstShown / capacity.pageSize));
  }

  /** A picked size overrides the window fit and always restarts from the first page. */
  protected onPageSizeChange(size: number): void {
    this.chosenSize.set(size);
    this.service.size.set(size);
    this.service.page.set(0);
  }

  /** The attempts of the page as table rows, with their texts worked out. */
  protected readonly rows = computed((): readonly IntegrityReviewRow[] => {
    this.i18n.lang();
    return (this.service.list.value()?.items ?? []).map(item => {
      const student = this.studentName(item.studentName);
      const submittedLabel = this.formatDate(item.submittedAt);
      return {
        evaluationId: item.evaluationId,
        challenge: this.challengeTitle(item.challengeId),
        attempt: item.attemptLabel,
        student,
        openAlerts: this.countLabel('integrity.openAlerts', item.openFlags),
        flaggedQuestions: this.countLabel('integrity.flaggedQuestions', item.flaggedQuestions),
        submittedAt: item.submittedAt,
        submittedLabel,
        reviewLabel: this.i18n.t('integrityResolution.actionOn', {
          action: this.i18n.t('integrity.viewDetail'),
          subject: student ?? submittedLabel,
        }),
      };
    });
  });

  /**
   * Shows the cards or the table, and remembers the choice.
   * @param mode the chosen view
   */
  protected setViewMode(mode: ViewMode): void {
    this.viewMode.set(mode);
    try {
      localStorage.setItem(INTEGRITY_VIEW_KEY, mode);
    } catch {
      // The preference is a convenience: without storage the default view is used.
    }
  }
  protected readonly challengeOptions = computed<GenericSelectOption[]>(() => [
    { value: '', label: this.i18n.t('integrity.challengeFilterAll') },
    ...[...this.service.filterTitles()]
      .map(([value, label]) => ({ value, label }))
      .sort((a, b) => a.label.localeCompare(b.label, this.i18n.locale())),
  ]);
  protected setChallenge(value: string): void {
    this.service.challengeId.set(value);
    this.service.page.set(0);
  }
  protected challengeTitle(challengeId: string | null): string {
    return this.service.titleOf(challengeId) ?? this.i18n.t('integrity.untitledChallenge');
  }
  protected countLabel(key: string, count: number): string {
    return this.i18n.t(`${key}.${count === 1 ? 'one' : 'many'}`, { count });
  }
  protected formatDate(value: string): string {
    return this.regionalFormat.dateTime(value);
  }
  /** The student's name, or `null` when the back could not resolve it. */
  protected studentName(value: string | null): string | null {
    const name = value?.trim();
    return name && name.length > 0 ? name : null;
  }
}
