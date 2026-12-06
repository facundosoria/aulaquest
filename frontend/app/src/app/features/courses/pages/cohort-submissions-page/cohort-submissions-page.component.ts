import { HttpErrorResponse } from '@angular/common/http';
import {
  ChangeDetectionStrategy,
  Component,
  computed,
  inject,
  input,
  linkedSignal,
  signal,
} from '@angular/core';
import { rxResource } from '@angular/core/rxjs-interop';
import { ActivatedRoute, Router, RouterLink } from '@angular/router';

import { catchError, of, throwError } from 'rxjs';

import {
  GenericBadge,
  GenericButton,
  GenericButtonStyle,
  GenericCallout,
  GenericEmptyState,
  GenericSearchField,
  GenericSkeleton,
  GenericTable,
  GenericTableCell,
  type GenericTableAction,
  type GenericTableColumn,
  type GenericTablePaginationLabels,
  type GenericTableRow,
} from '@2026-p4-fe/ui';

import { HttpGenericService, skipErrorToast, valueOr } from '../../../../core/http';
import { PermissionsService } from '../../../../core/services/permissions.service';
import { I18nPort, TPipe } from '../../../../core/i18n';
import { PAGE_SIZE, PAGE_SIZE_OPTIONS, persistedPageSize } from '../../../../core/pagination';
import { foldText } from '../../../../core/utils/fold-text';
import { pollEvery } from '../../../../core/utils/poll-every';
import { PageComponent } from '../../../../core/layout/page/page.component';
import { ErrorStateComponent } from '../../../../core/ui/error-state/error-state.component';
import { CohortRetestEntry } from '../../../challenges/practical-challenges/retest/data-access/challenge-retest.models';
import { ChallengeRetestService } from '../../../challenges/practical-challenges/retest/data-access/challenge-retest.service';
import { CohortContextFacade } from '../../data-access/cohort-context.facade';
import type { ChallengeSubmissions } from '../../data-access/cohort-grades.models';
import { CohortGradesSummaryService } from '../../data-access/cohort-grades-summary.service';
import { challengeSubmissionsOf } from '../../data-access/cohort-grades-summary.view';
import {
  type PracticalIntegritySummary,
  type TheorySubmissionsSummary,
  practicalIntegritySummaryPath,
  theorySubmissionsSummaryPath,
} from '../../data-access/submissions-summary.models';

/**
 * Deliveries arrive while the page stays open: the counts are read again this often. Each read is
 * Motor's summary of the course, a few numbers per challenge, never the grades of every student.
 */
const SUBMISSIONS_REFRESH_MS = 30_000;

/** A retest that runs is read this often, so its progress moves on screen without a reload. */
const RETEST_REFRESH_MS = 5_000;

/** What the retest column says about a challenge, in the order the professor lives it. */
type RetestLabelKind = 'outdated' | 'running' | 'awaitingAi' | 'ready';

/** The list the table shows: the challenges, or the submissions of one kind in place of them. */
type SubmissionsView = 'challenges' | 'appeals' | 'integrity';

/** The views that narrow the challenges to those with something of one kind. */
type NarrowView = 'appeals' | 'integrity';

/** The view a `?show=` of the URL asks for; anything else lists every challenge. */
function viewFromQuery(value: string | undefined): SubmissionsView {
  return value === 'appeals' || value === 'integrity' ? value : 'challenges';
}

/**
 * Most challenges a page of each summary may carry, the backends' maximum.
 * shortcut: one page holds a course (a few dozen challenges); read the next pages if one ever has more.
 */
const SUMMARY_PAGE_SIZE = 100;

/**
 * The challenges of a theoretical summary with something of the view, or null when one of them is
 * a quiz linked to no challenge: the table cannot tell where it goes and lists every challenge.
 */
function theoryIds(
  summary: TheorySubmissionsSummary,
  view: NarrowView,
): ReadonlySet<string> | null {
  const ids = summary.challenges.content
    .filter(row => (view === 'appeals' ? row.openAppeals > 0 : (row.openAlerts ?? 0) > 0))
    .map(row => row.challengeId);
  if (ids.includes(null)) return null;
  return new Set(ids.filter((id): id is string => id !== null));
}

/** The challenges of a practical summary with some attempt under a similarity alert. */
function practicalIds(summary: PracticalIntegritySummary): ReadonlySet<string> {
  return new Set(
    summary.challenges
      .filter(row => row.attemptsWithSimilarityAlert > 0)
      .map(row => row.challengeId),
  );
}

/** Where the texts of each list of submissions live. */
const VIEW_KEYS = {
  appeals: 'courses.submissions.appealed',
  integrity: 'courses.submissions.flagged',
} as const;

/**
 * "Entregas" of a course: one row per challenge with how many students submitted, passed and wait for
 * a correction, the most pending first, and the way into the submission tracking of each one. The
 * counts come from Motor's grades summary, the same aggregate the course dashboard reads, so they
 * always agree with it.
 */
@Component({
  selector: 'app-cohort-submissions-page',
  imports: [
    ErrorStateComponent,
    GenericBadge,
    GenericButton,
    GenericButtonStyle,
    GenericCallout,
    GenericEmptyState,
    GenericSearchField,
    GenericSkeleton,
    GenericTable,
    GenericTableCell,
    PageComponent,
    RouterLink,
    TPipe,
  ],
  changeDetection: ChangeDetectionStrategy.OnPush,
  template: `
    <app-page [title]="heading().title | t" [subtitle]="heading().subtitle | t" backHidden>
      <!-- Wrapped: app-page projects anything matching [actions] into its header, and the table binds [actions]. -->
      <div class="submissions">
        @if (appealsOutside(); as outside) {
          <!-- Appeals of challenges the table does not list: the course queue still has them. -->
          <generic-callout
            tone="info"
            [title]="
              (outside === 1
                ? 'courses.submissions.appealed.outside.titleOne'
                : 'courses.submissions.appealed.outside.titleMany'
              ) | t: { count: outside }
            "
          >
            <p>{{ 'courses.submissions.appealed.outside.body' | t }}</p>
            @if (canResolveAppeals()) {
              <a
                genericButton
                action
                variant="secondary"
                size="sm"
                [routerLink]="['/courses', cohortId(), 'grades', 'appeals']"
              >
                {{ 'courses.submissions.appealed.outside.action' | t }}
              </a>
            }
          </generic-callout>
        }
        @switch (state()) {
          @case ('loading') {
            <generic-skeleton variant="text" [lines]="skeletonLines" />
          }
          @case ('error') {
            <app-error-state
              [title]="'courses.submissions.error.title' | t"
              [description]="'courses.submissions.error.description' | t"
              [retryLabel]="'common.actions.retry' | t"
              (retry)="summary.reload()"
            />
          }
          @case ('empty') {
            <generic-empty-state
              [title]="'courses.submissions.empty.title' | t"
              [description]="'courses.submissions.empty.description' | t"
            />
          }
          @default {
            <!-- The kit search field in the table's own size and place, with the filter buttons beside it. -->
            <div class="table-area">
              <div class="toolbar-row">
                <generic-search-field
                  class="search"
                  size="sm"
                  [(value)]="search"
                  [placeholder]="searchLabel()"
                  [label]="searchLabel()"
                  [clearLabel]="'courses.submissions.clearSearch' | t"
                />
                @for (filter of filters(); track filter.view) {
                  <generic-button
                    variant="secondary"
                    size="sm"
                    [disabled]="view() !== filter.view && filter.count === 0"
                    (click)="toggleView(filter.view)"
                  >
                    {{
                      view() === filter.view
                        ? ('courses.submissions.queue.showAll' | t)
                        : (filter.label | t: { count: filter.count ?? '…' })
                    }}
                  </generic-button>
                }
              </div>
              @if (narrowWait(); as wait) {
                @if (wait.failed) {
                  <!-- ui-review: [title] is an input of app-error-state, not a native title attribute -->
                  <app-error-state
                    [title]="wait.keys + '.error.title' | t"
                    [description]="wait.keys + '.error.description' | t"
                    [retryLabel]="'common.actions.retry' | t"
                    (retry)="wait.retry()"
                  />
                } @else {
                  <generic-skeleton variant="text" [lines]="skeletonLines" />
                }
              } @else {
                <generic-table
                  [caption]="'courses.submissions.caption' | t"
                  [searchable]="false"
                  [columns]="columns()"
                  [rows]="tableRows()"
                  rowKey="id"
                  [(pageSize)]="tablePageSize"
                  [pageSizeOptions]="pageSizeOptions"
                  allowCustomPageSize
                  [paginationLabels]="paginationLabels()"
                  [rangeLabel]="rangeLabel"
                  [emptyMessage]="'courses.submissions.noMatch' | t"
                  [actions]="actions()"
                  [actionsHeader]="'courses.submissions.actions' | t"
                  actionsMode="buttons"
                  [(sortKey)]="sortKey"
                  [(sortDir)]="sortDir"
                  (actionClick)="open($event.row)"
                  (rowClick)="open($event)"
                >
                  <!-- The cell template gets the whole row, not the value of the cell. -->
                  <ng-template genericTableCell="submitted" let-row>
                    <generic-badge tone="primary" size="sm">{{ row['submitted'] }}</generic-badge>
                  </ng-template>
                  <ng-template genericTableCell="passed" let-row>
                    <generic-badge tone="success" size="sm">{{ row['passed'] }}</generic-badge>
                  </ng-template>
                  <ng-template genericTableCell="retest" let-row>
                    @switch (row['retestKind']) {
                      @case ('outdated') {
                        <a
                          genericButton
                          variant="link"
                          size="sm"
                          [routerLink]="['/challenges', 'practical', 'retest', row['id']]"
                          (click)="$event.stopPropagation()"
                        >
                          {{ row['retest'] }}
                        </a>
                      }
                      @case ('running') {
                        <a
                          genericButton
                          variant="link"
                          size="sm"
                          [routerLink]="['/challenges', 'practical', 'retest', row['id']]"
                          [queryParams]="{ batch: row['retestBatch'] }"
                          (click)="$event.stopPropagation()"
                        >
                          {{ row['retest'] }}
                        </a>
                      }
                      @case ('ready') {
                        <a
                          genericButton
                          variant="link"
                          size="sm"
                          [routerLink]="['/challenges', 'practical', 'retest', row['id']]"
                          [queryParams]="{ batch: row['retestBatch'] }"
                          (click)="$event.stopPropagation()"
                        >
                          {{ row['retest'] }}
                        </a>
                      }
                      @case ('awaitingAi') {
                        <generic-badge tone="neutral" appearance="outline" size="sm">
                          {{ row['retest'] }}
                        </generic-badge>
                      }
                    }
                  </ng-template>
                  <ng-template genericTableCell="pending" let-row>
                    <generic-badge
                      size="sm"
                      [tone]="pendingTone(row)"
                      [appearance]="row['pending'] ? 'soft' : 'outline'"
                    >
                      {{ row['pending'] }}
                    </generic-badge>
                  </ng-template>
                </generic-table>
              }
            </div>
          }
        }
      </div>
    </app-page>
  `,
  styles: `
    :host {
      display: block;
      min-width: 0;
    }
    .submissions {
      min-width: 0;
      display: flex;
      flex-direction: column;
      gap: var(--space-3);
    }
    .table-area {
      display: flex;
      flex-direction: column;
      gap: var(--space-3);
    }
    .toolbar-row {
      display: flex;
      flex-wrap: wrap;
      align-items: center;
      gap: var(--space-3);
    }
    /* Same width as the search bar of the kit table: it grows from 240px up to 360px. */
    .search {
      flex: 1 1 15rem;
      max-width: 22.5rem;
    }
  `,
})
export class CohortSubmissionsPageComponent {
  private readonly facade = inject(CohortContextFacade);
  private readonly i18n = inject(I18nPort);
  private readonly router = inject(Router);
  private readonly route = inject(ActivatedRoute);
  private readonly permissions = inject(PermissionsService);
  private readonly http = inject(HttpGenericService);

  readonly cohortId = computed(() => this.facade.cohort()?.id);

  /**
   * `?show=appeals` or `?show=integrity` of the URL: a link (the appeals of the professor home)
   * opens the page already narrowed, and a reload keeps the filter.
   */
  readonly show = input<string | undefined>();

  /** Which list the table shows: the challenges, or the submissions of one kind in place of them. */
  readonly view = linkedSignal<SubmissionsView>(() => viewFromQuery(this.show()));

  /** Title and subtitle of the page: a narrowing view says what it lists and what to do with it. */
  readonly heading = computed(() => {
    const view = this.view();
    return view === 'challenges'
      ? { title: 'courses.submissions.title', subtitle: 'courses.submissions.description' }
      : { title: `${VIEW_KEYS[view]}.title`, subtitle: `${VIEW_KEYS[view]}.description` };
  });

  /** The course, while the account may read the theoretical summary (`correction.read`). */
  private readonly theoryCohort = computed(() =>
    this.permissions.can('readTheoreticalChallenges') ? this.cohortId() : undefined,
  );

  /** The course, while the account may read the practical evidence (`assessment-evidence.read`). */
  private readonly practicalCohort = computed(() =>
    this.permissions.can('viewAttemptEvidence') ? this.cohortId() : undefined,
  );

  /**
   * Appeals and open alerts of every theoretical challenge of the course, in one answer. Its alerts
   * are null without `integrity.read`.
   */
  readonly theorySummary = this.http.resource<TheorySubmissionsSummary>(() => {
    const cohortId = this.theoryCohort();
    return cohortId
      ? {
          url: theorySubmissionsSummaryPath(cohortId),
          params: { page: 0, size: SUMMARY_PAGE_SIZE },
          context: skipErrorToast(),
        }
      : undefined;
  });

  /**
   * Similarity alerts of every practical challenge of the course, in one answer. It follows the rules
   * of the integrity board: the evidence permission and a teacher of the course. Practical challenges
   * have no appeals.
   */
  readonly practicalSummary = this.http.resource<PracticalIntegritySummary>(() => {
    const cohortId = this.practicalCohort();
    return cohortId
      ? {
          url: practicalIntegritySummaryPath(cohortId),
          params: { limit: SUMMARY_PAGE_SIZE },
          context: skipErrorToast(),
        }
      : undefined;
  });

  /**
   * The summaries the open view narrows by, each with the challenges it tells: undefined while it
   * is read or after it failed, null when it cannot tell them.
   */
  private readonly narrowSources = computed(() => {
    const view = this.view();
    return view === 'appeals' || view === 'integrity' ? this.sourcesOf(view) : [];
  });

  /** The summaries that tell which challenges have something of one narrowing view. */
  private sourcesOf(view: NarrowView): {
    ref: { error(): unknown; reload(): boolean };
    ids: ReadonlySet<string> | null | undefined;
  }[] {
    const sources: {
      ref: { error(): unknown; reload(): boolean };
      ids: ReadonlySet<string> | null | undefined;
    }[] = [];
    if (this.theoryCohort()) {
      const theory = valueOr(this.theorySummary, undefined);
      sources.push({ ref: this.theorySummary, ids: theory ? theoryIds(theory, view) : undefined });
    }
    if (view === 'integrity' && this.practicalCohort()) {
      const practical = valueOr(this.practicalSummary, undefined);
      sources.push({
        ref: this.practicalSummary,
        ids: practical ? practicalIds(practical) : undefined,
      });
    }
    return sources;
  }

  /**
   * The challenges the table narrows to while appeals or alerts are shown: those with some appealed
   * submission, or with some submission under open alerts. Undefined while a summary is read and for
   * the views that show every challenge; null when a summary cannot tell the challenges. A summary
   * that failed does not hold the other back.
   */
  readonly narrowIds = computed(() => this.idsOf(this.narrowSources()));

  /** Union of what the loaded sources tell; a source that failed does not hold the others back. */
  private idsOf(
    sources: ReturnType<CohortSubmissionsPageComponent['sourcesOf']>,
  ): ReadonlySet<string> | null | undefined {
    const loaded = sources.filter(source => source.ids !== undefined);
    const reading = sources.some(source => source.ids === undefined && !source.ref.error());
    if (reading || !loaded.length) return undefined;
    if (loaded.some(source => source.ids === null)) return null;
    return new Set(loaded.flatMap(source => [...(source.ids ?? [])]));
  }

  /**
   * How many challenges of the course a narrowing view lists, so the count on its button matches
   * the table it opens. Null while its summaries are read ("…"); every challenge when a summary
   * cannot tell them apart, as the table then shows every one.
   */
  private challengeCount(view: NarrowView): number | null {
    const challenges = this.challenges();
    const ids = this.idsOf(this.sourcesOf(view));
    if (!challenges || ids === undefined) return null;
    return ids === null
      ? challenges.length
      : challenges.filter(challenge => ids.has(challenge.challengeId)).length;
  }

  /**
   * Open appeals of challenges the table does not list: the summary tells them, but the challenge
   * left the roadmap of the course (or has no grades). The appeals queue of the course lists them.
   */
  private readonly outsideAppeals = computed(() => {
    const summary = valueOr(this.theorySummary, undefined);
    const challenges = this.challenges();
    if (!summary || !challenges) return { appeals: 0, challenges: 0 };
    const listed = new Set(challenges.map(challenge => challenge.challengeId));
    const outside = summary.challenges.content.filter(
      row => row.challengeId !== null && row.openAppeals > 0 && !listed.has(row.challengeId),
    );
    return {
      appeals: outside.reduce((sum, row) => sum + row.openAppeals, 0),
      challenges: outside.length,
    };
  });

  /**
   * The appeals button counts every challenge with appeals, the ones outside the table too: it never
   * says (0) while the notice it opens has appeals to show.
   */
  private readonly appealsButtonCount = computed(() => {
    const listed = this.challengeCount('appeals');
    return listed === null ? null : listed + this.outsideAppeals().challenges;
  });

  /** The queue the notice links to asks for `correction.write`; without it the notice only informs. */
  protected canResolveAppeals(): boolean {
    return this.permissions.can('correctTheoreticalAnswers');
  }

  /** The appeals the narrowed table cannot show, said above it; 0 says nothing. */
  readonly appealsOutside = computed(() =>
    this.view() === 'appeals' ? this.outsideAppeals().appeals : 0,
  );

  /** While the summaries that narrow the table are read, or after all failed: what to show instead. */
  readonly narrowWait = computed(() => {
    const view = this.view();
    const sources = this.narrowSources();
    if (
      (view !== 'appeals' && view !== 'integrity') ||
      !sources.length ||
      this.narrowIds() !== undefined
    ) {
      return null;
    }
    return {
      keys: VIEW_KEYS[view],
      failed: sources.every(source => !!source.ref.error()),
      retry: (): void => {
        sources.forEach(source => source.ref.reload());
      },
    };
  });

  /**
   * Submissions with open alerts in both backends: the parts each one could tell. Null while none
   * has a number yet (the button shows "…"); undefined when neither may show alerts to this account.
   */
  readonly alertTotal = computed<number | null | undefined>(() => {
    const parts: (number | null | undefined)[] = [];
    if (this.theoryCohort()) parts.push(valueOr(this.theorySummary, undefined)?.totals.openAlerts);
    if (this.practicalCohort()) {
      parts.push(valueOr(this.practicalSummary, undefined)?.totals.attemptsWithSimilarityAlert);
    }
    const numbers = parts.filter((part): part is number => typeof part === 'number');
    if (numbers.length) return numbers.reduce((sum, part) => sum + part, 0);
    // Every part answered without the permission to show alerts: there is nothing to count.
    return parts.length && parts.every(part => part === null) ? undefined : null;
  });
  /** Motor's grades summary of the course with the challenges of its roadmap. */
  readonly summary = inject(CohortGradesSummaryService).submissionsResource(this.cohortId);

  readonly tablePageSize = persistedPageSize(PAGE_SIZE.dense);
  readonly pageSizeOptions = PAGE_SIZE_OPTIONS.dense;
  protected readonly skeletonLines = PAGE_SIZE.list;

  /** The paginator texts in the current language: the kit defaults are Spanish. */
  readonly paginationLabels = computed<GenericTablePaginationLabels>(() => {
    this.i18n.lang();
    return {
      noun: this.i18n.t('courses.submissions.noun'),
      showingLabel: this.i18n.t('common.pagination.showing'),
      ofLabel: this.i18n.t('common.pagination.of'),
      pageSizeLabel: this.i18n.t('common.pagination.pageSize'),
      navLabel: this.i18n.t('common.pagination.nav'),
      previousLabel: this.i18n.t('common.pagination.previous'),
      nextLabel: this.i18n.t('common.pagination.next'),
      pageLabel: this.i18n.t('common.pagination.page'),
    };
  });

  readonly rangeLabel = (range: { from: number; to: number; total: number }): string =>
    this.i18n.t('courses.submissions.range', range);

  /**
   * A failed load must not throw from `value()`; the error has its own state. A failed background
   * read keeps the counts already on screen instead of replacing them with the error.
   */
  private readonly challenges = linkedSignal<
    ChallengeSubmissions[] | undefined,
    ChallengeSubmissions[] | undefined
  >({
    source: () => {
      const data = this.summary.hasValue() ? this.summary.value() : undefined;
      return data ? challengeSubmissionsOf(data.summary, data.columns) : undefined;
    },
    computation: (next, previous) =>
      next ?? (this.summary.status() === 'error' ? previous?.value : undefined),
  });

  readonly state = computed<'loading' | 'error' | 'empty' | 'ready'>(() => {
    const challenges = this.challenges();
    if (!challenges) {
      return this.summary.status() === 'error' ? 'error' : 'loading';
    }
    return challenges.length ? 'ready' : 'empty';
  });

  readonly columns = computed<GenericTableColumn[]>(() => {
    this.i18n.lang();
    const header = (key: string): string => this.i18n.t(`courses.submissions.columns.${key}`);
    const columns: GenericTableColumn[] = [
      { key: 'challenge', header: header('challenge'), sortable: true },
      { key: 'type', header: header('type'), sortable: true, priority: 'secondary' },
      { key: 'submitted', header: header('submitted'), sortable: true, align: 'right' },
      { key: 'passed', header: header('passed'), sortable: true, align: 'right' },
      { key: 'pending', header: header('pending'), sortable: true, align: 'right' },
    ];
    // The retest column exists only for who may retest, and once the overview was resolved.
    if (this.permissions.can('retestAttempts') && this.retestOverview.hasValue()) {
      columns.push({ key: 'retest', header: header('retest'), priority: 'secondary' });
    }
    return columns;
  });

  readonly actions = computed<GenericTableAction[]>(() => {
    this.i18n.lang();
    return [{ id: 'tracking', label: this.i18n.t('courses.submissions.tracking') }];
  });

  /** The table opens with the most pending corrections first, and its header says so. */
  readonly sortKey = signal('pending');
  readonly sortDir = signal<'asc' | 'desc'>('desc');

  /** Text of the search field: it narrows the challenges by title. */
  readonly search = signal('');

  private readonly searchTerm = computed(() => foldText(this.search()));

  /** Name of the search field, also its placeholder. */
  readonly searchLabel = computed(() => {
    this.i18n.lang();
    return this.i18n.t('courses.submissions.search');
  });

  readonly tableRows = computed<GenericTableRow[]>(() => {
    this.i18n.lang();
    const term = this.searchTerm();
    const narrow = this.narrowIds();
    return (this.challenges() ?? [])
      .filter(challenge => !narrow || narrow.has(challenge.challengeId))
      .filter(challenge => !term || foldText(challenge.title).includes(term))
      .map(challenge => ({
        id: challenge.challengeId,
        challenge: challenge.title,
        type: this.i18n.t(`courses.submissions.types.${challenge.contentType ?? 'unknown'}`),
        // Not a column: where its button leads depends on it (see `open`).
        contentType: challenge.contentType ?? null,
        submitted: challenge.submitted,
        passed: challenge.passed,
        pending: challenge.pendingCorrection,
        ...this.retestCell(challenge.challengeId),
      }));
  });

  // ---- Retest: what each challenge says about the attempts graded with an older revision ----
  private readonly retestService = inject(ChallengeRetestService);

  /**
   * One read of the retest overview of the course, for the professors who may retest. Without the feature or the
   * access the backend answers 404: that is no error to show, the column just stays empty.
   */
  private readonly retestOverview = rxResource({
    params: () => {
      const cohortId = this.cohortId();
      return cohortId && this.permissions.can('retestAttempts') ? cohortId : undefined;
    },
    stream: ({ params }) =>
      // error-toast-exempt: the label is an aid; a failed read leaves the list without it.
      this.retestService.cohortOverview(params).pipe(
        catchError((error: unknown) =>
          // Only a 404 means "no feature or no access"; any other failure is a real error state.
          error instanceof HttpErrorResponse && error.status === 404
            ? of({ challenges: [] })
            : throwError(() => error),
        ),
      ),
  });

  /** The overview by challenge; the last read keeps showing while a background read runs. */
  private readonly retestByChallenge = computed<ReadonlyMap<string, CohortRetestEntry>>(() => {
    const overview = this.retestOverview.hasValue() ? this.retestOverview.value() : undefined;
    return new Map((overview?.challenges ?? []).map(entry => [entry.challengeId, entry]));
  });

  /** Whether some batch still moves by itself, which is what the 5 seconds refresh is for. */
  private readonly retestRunning = computed(() =>
    [...this.retestByChallenge().values()].some(
      entry => entry.openBatchPhase === 'RUNNING' || entry.openBatchPhase === 'AWAITING_AI',
    ),
  );

  /** Reads the overview again while a batch runs; the poll ends with the page. */
  private readonly keepRetestFresh = pollEvery(
    () => {
      if (this.retestRunning() || this.retestOverview.error()) this.retestOverview.reload();
    },
    { intervalMs: RETEST_REFRESH_MS, isBusy: () => this.retestOverview.isLoading() },
  );

  /**
   * The label of the retest column of a challenge. An open batch says where it stands; otherwise the attempts
   * with an older revision say how many they are. Nothing at all when there is nothing to say.
   * @param challengeId the challenge of the row
   * @returns the text, its kind (which decides the link) and the batch to open
   */
  private retestCell(challengeId: string): {
    retest: string;
    retestKind: RetestLabelKind | null;
    retestBatch: string | null;
  } {
    const entry = this.retestByChallenge().get(challengeId);
    const none = { retest: '', retestKind: null, retestBatch: null };
    if (!entry) return none;
    const batch = entry.openBatchId;
    const t = (key: string, params?: Record<string, string | number>): string =>
      this.i18n.t(`courses.submissions.retest.${key}`, params);
    switch (entry.openBatchPhase) {
      case 'RUNNING':
        return {
          retest: t('running', { done: entry.done, total: entry.total }),
          retestKind: 'running',
          retestBatch: batch,
        };
      case 'AWAITING_AI':
        return { retest: t('awaitingAi'), retestKind: 'awaitingAi', retestBatch: batch };
      case 'READY':
        return { retest: t('ready'), retestKind: 'ready', retestBatch: batch };
      default:
        return entry.outdated > 0
          ? {
              retest: t('outdated', { count: entry.outdated }),
              retestKind: 'outdated',
              retestBatch: null,
            }
          : none;
    }
  }

  /** Pending corrections call for attention; none at all stays quiet. */
  pendingTone(row: GenericTableRow): 'gold' | 'neutral' {
    return row['pending'] ? 'gold' : 'neutral';
  }

  /** The buttons that narrow the challenges to those with something of one kind, each with its count. */
  readonly filters = computed(() => {
    const filters: { view: NarrowView; label: string; count: number | null }[] = [];
    // Without the capability there is no course to count in: no request, no button.
    if (this.theoryCohort()) {
      filters.push({
        view: 'appeals',
        label: `${VIEW_KEYS.appeals}.show`,
        count: this.appealsButtonCount(),
      });
    }
    const alerts = this.alertTotal();
    if (alerts !== undefined && (this.theoryCohort() || this.practicalCohort())) {
      filters.push({
        view: 'integrity',
        label: `${VIEW_KEYS.integrity}.show`,
        count: this.challengeCount('integrity'),
      });
    }
    return filters;
  });

  /**
   * Students deliver while a professor keeps this page open: the counts are read again in the
   * background, keeping what is on screen, and at once when the tab is shown again. The summaries of
   * appeals and alerts are not polled: they change seldom and are read when a filter opens.
   */
  private readonly keepFresh = pollEvery(() => this.summary.reload(), {
    intervalMs: SUBMISSIONS_REFRESH_MS,
    isBusy: () => this.summary.isLoading(),
  });

  /** Narrows the challenges to those with something of one kind, or shows them all again. */
  toggleView(view: NarrowView): void {
    this.search.set('');
    const next = this.view() === view ? 'challenges' : view;
    this.view.set(next);
    // The URL carries the filter, so a reload or a shared link opens the same list.
    void this.router.navigate([], {
      relativeTo: this.route,
      queryParams: { show: next === 'challenges' ? null : next },
      queryParamsHandling: 'merge',
      replaceUrl: true,
    });
    // Narrowing reads the summaries again, so a button pressed later still filters by fresh counts.
    if (next === 'appeals' || next === 'integrity') {
      if (this.theoryCohort()) this.theorySummary.reload();
      if (next === 'integrity' && this.practicalCohort()) this.practicalSummary.reload();
    }
  }

  /**
   * Opens what a challenge has to look at: its tracking, except under the alerts of a theoretical
   * one, where it opens its integrity review, as the "Revisión de integridad" button of the
   * tracking does. Practical challenges have no review of their own: their tracking shows the
   * evidence of each attempt.
   */
  open(row: GenericTableRow): void {
    const cohortId = this.cohortId();
    if (!cohortId) return;
    const challengeId = String(row['id']);
    if (this.view() === 'integrity' && row['contentType'] === 'THEORETICAL') {
      void this.router.navigate(['/challenges/theoretical/integrity'], {
        queryParams: { cohortId, challengeId },
      });
      return;
    }
    void this.router.navigate(['/challenges', challengeId, 'tracking'], {
      queryParams: { cohortId },
    });
  }
}
