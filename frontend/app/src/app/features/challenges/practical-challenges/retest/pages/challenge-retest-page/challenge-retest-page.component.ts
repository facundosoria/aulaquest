import { DOCUMENT } from '@angular/common';
import { HttpErrorResponse } from '@angular/common/http';
import {
  ChangeDetectionStrategy,
  Component,
  DestroyRef,
  ElementRef,
  Injector,
  Signal,
  afterNextRender,
  computed,
  effect,
  inject,
  input,
  signal,
  untracked,
  viewChild,
} from '@angular/core';
import { takeUntilDestroyed, toSignal, rxResource } from '@angular/core/rxjs-interop';
import { ActivatedRoute, Router, UrlTree } from '@angular/router';

import {
  EMPTY,
  Observable,
  Subscription,
  catchError,
  expand,
  filter,
  forkJoin,
  fromEvent,
  map,
  of,
  switchMap,
  tap,
  timer,
} from 'rxjs';

import {
  GenericButton,
  GenericCallout,
  GenericConfirmModal,
  GenericSpinner,
  GenericTextarea,
} from '@2026-p4-fe/ui';

import { RegionalFormatService } from '../../../../../../core/format';
import { I18nPort, TPipe } from '../../../../../../core/i18n';
import {
  BreadcrumbService,
  PageCrumb,
} from '../../../../../../core/layout/breadcrumb/breadcrumb.service';
import { PageComponent } from '../../../../../../core/layout/page/page.component';
import { ToastService } from '../../../../../../core/services/toast.service';
import { generateUuidV4 } from '../../../../../../core/utils/secure-random-uuid';
import { CohortRosterService } from '../../../../../courses/data-access/cohort-roster.service';
import { cohortDisplayName } from '../../../../../courses/data-access/cohort-settings.models';
import { CoursesService } from '../../../../../courses/data-access/courses.service';
import {
  authoringReturnQueryParams,
  readChallengeAuthoringContext,
} from '../../../../utils/challenge-authoring-context.util';

import {
  CreateRetestRequest,
  RETRYABLE_SKIP_REASONS,
  RetestBatch,
  RetestCandidate,
  RetestPlan,
  canConfirm,
  isInProgress,
  isOutdated,
  outcomesOf,
  phaseOf,
  progressOf,
} from '../../data-access/challenge-retest.models';
import {
  RetestAttempt,
  RetestStudent,
  attemptDirectory,
  studentDirectory,
} from '../../data-access/challenge-retest.view';
import { ChallengeRetestService } from '../../data-access/challenge-retest.service';
import { RetestBatchComponent } from '../../ui/retest-batch/retest-batch.component';
import { RetestBatchesComponent } from '../../ui/retest-batches/retest-batches.component';
import { RetestCandidatesComponent } from '../../ui/retest-candidates/retest-candidates.component';

/** Time between two reads of a batch that is still running. */
const POLL_INTERVAL_MS = 3000;

/**
 * Time between two reads of a batch that is open but waits for the professor (ready to confirm, or waiting for the
 * AI authorization): another teacher of the cohort may act on it meanwhile.
 */
const IDLE_POLL_INTERVAL_MS = 20000;

/** Longest wait between two reads after failed ones: the screen keeps trying instead of freezing. */
const MAX_RETRY_INTERVAL_MS = 30000;

/** Time between two quiet reads of the attempts while some of them wait for something that will change. */
const CANDIDATES_REFRESH_MS = 15000;

/** Query parameter that keeps the open batch in the URL, so a reload does not lose it. */
const BATCH_QUERY_PARAM = 'batch';

/** Longest reason the backend accepts; it is optional. */
const MAX_REASON_LENGTH = 2000;

/** What the professor sees when a step failed, as the key of its explanation. */
type FailureKey =
  | 'challengeRetest.candidates.loadFailed'
  | 'challengeRetest.request.failed'
  | 'challengeRetest.request.conflict'
  | 'challengeRetest.request.notFound'
  | 'challengeRetest.request.forbidden'
  | 'challengeRetest.batch.loadFailed'
  | 'challengeRetest.batch.retryFailed'
  | 'challengeRetest.confirm.failed';

/**
 * Retest of the submitted attempts of a challenge after its professor changed the tests or the rubric (el equipo del módulo).
 *
 * One page, in the order the professor decides: see what the system will do, see the attempts, choose them (or
 * take every outdated one), optionally say why, ask for the batch (which also authorizes the AI spend the summary
 * shows), watch it run and confirm once. Nothing changes a
 * grade until the confirmation, and the page says so before anything else. It is a page and not a modal because
 * the flow is long and the batch outlives the session: the professor can leave and come back.
 *
 * The open batch is read again by itself: every few seconds while its attempts run, more slowly while it waits for
 * the professor, and right away when the tab comes back to the front. A failed read keeps the last batch on screen,
 * says so, and tries again with a growing wait, so the professor never has to reload. A repeated request with the
 * same intention reuses its idempotency key, so a double click or a retry is the same batch.
 */
@Component({
  selector: 'tpi-challenge-retest-page',
  changeDetection: ChangeDetectionStrategy.OnPush,
  imports: [
    PageComponent,
    GenericButton,
    GenericCallout,
    GenericConfirmModal,
    GenericSpinner,
    GenericTextarea,
    RetestBatchComponent,
    RetestBatchesComponent,
    RetestCandidatesComponent,
    TPipe,
  ],
  template: `
    <app-page
      [title]="'challengeRetest.title' | t"
      [subtitle]="'challengeRetest.subtitle' | t"
      [backLink]="backLink()"
      [backLabel]="'challengeRetest.back' | t"
      [focusTitle]="true"
    >
      @if (!batch()?.confirmedAt) {
        <generic-callout tone="info" [title]="'challengeRetest.intro.title' | t">
          {{ 'challengeRetest.intro.body' | t }}
        </generic-callout>
      }

      <p class="tpi-sr-only" role="status" aria-live="polite">{{ liveStatus() }}</p>

      @if (batch() === null && planText(); as summary) {
        <generic-callout tone="info" [title]="'challengeRetest.plan.title' | t">
          {{ summary }}
        </generic-callout>
      }

      @if (failure(); as key) {
        <generic-callout tone="danger" [live]="true">{{ key | t }}</generic-callout>
      }

      @if (batches().length > 0) {
        <section [attr.aria-label]="'challengeRetest.batches.heading' | t">
          <h2>{{ 'challengeRetest.batches.heading' | t }}</h2>
          <tpi-retest-batches
            [batches]="batches()"
            [currentBatch]="batch()"
            (open)="openFromList($event)"
          />
        </section>
      }

      @if (batch(); as current) {
        <section
          [attr.aria-label]="'challengeRetest.batch.heading' | t"
          [attr.aria-busy]="batchBusy()"
        >
          <h2 #batchHeading id="retest-batch-heading" tabindex="-1">
            {{ 'challengeRetest.batch.heading' | t }}
          </h2>
          @if (current.confirmedAt) {
            <generic-callout [tone]="confirmResultTone()" [title]="confirmedTitle()">
              {{ confirmResult() }}
            </generic-callout>
          }
          <tpi-retest-batch
            [batch]="current"
            [students]="students()"
            [attempts]="attempts()"
            [excludedIds]="excluded()"
            [confirming]="confirming()"
            [retryingId]="retryingId()"
            [lastReadAt]="lastReadAt()"
            [pollFailed]="pollFailed()"
            (excludedChange)="excluded.set($event)"
            (retry)="retryItem($event)"
            (confirm)="confirmOpen.set(true)"
          />
          <div class="retest-page__bar">
            <generic-button variant="secondary" (click)="backToCandidates()">
              {{ 'challengeRetest.batches.back' | t }}
            </generic-button>
          </div>
        </section>
      } @else if (loading()) {
        <generic-spinner size="sm" [label]="'challengeRetest.candidates.loading' | t" />
      } @else if (loadFailed()) {
        <generic-button variant="secondary" (click)="loadCandidates()">
          {{ 'challengeRetest.candidates.retry' | t }}
        </generic-button>
      } @else {
        <section [attr.aria-label]="'challengeRetest.candidates.heading' | t">
          <h2 #candidatesHeading id="retest-candidates-heading" tabindex="-1">
            {{ 'challengeRetest.candidates.heading' | t }}
          </h2>
          <div class="retest-page__bar">
            <generic-button variant="secondary" (click)="selectOutdated()">
              {{ 'challengeRetest.candidates.selectOutdated' | t }}
            </generic-button>
            <generic-button
              variant="quiet"
              [disabled]="selected().size === 0"
              (click)="clearSelection()"
            >
              {{ 'challengeRetest.candidates.clearSelection' | t }}
            </generic-button>
            <span>
              {{
                selected().size > 0
                  ? selectedCount()
                  : ('challengeRetest.candidates.noneSelected' | t)
              }}
            </span>
          </div>
          <tpi-retest-candidates
            [candidates]="candidates()"
            [students]="students()"
            [attempts]="attempts()"
            [selectedIds]="selected()"
            (selectionChange)="selected.set($event)"
          />

          <generic-textarea
            [label]="'challengeRetest.options.reasonLabel' | t"
            [hint]="'challengeRetest.options.reasonHelp' | t"
            [maxLength]="maxReasonLength"
            [showCount]="true"
            [rows]="3"
            [(value)]="reason"
          />
          <generic-button variant="primary" [disabled]="requesting()" (click)="request()">
            {{
              (requesting()
                ? 'challengeRetest.request.submitting'
                : 'challengeRetest.request.submit'
              ) | t
            }}
          </generic-button>
        </section>
      }
    </app-page>

    <generic-confirm-modal
      [(open)]="confirmOpen"
      [title]="'challengeRetest.confirm.title' | t"
      [message]="confirmMessage()"
      [confirmLabel]="'challengeRetest.confirm.submit' | t"
      [cancelLabel]="'challengeRetest.confirm.cancel' | t"
      (confirmed)="confirm()"
    />
  `,
  styles: `
    .retest-page__bar {
      display: flex;
      flex-wrap: wrap;
      align-items: center;
      gap: var(--tpi-space-3, 0.75rem);
      margin-block: var(--tpi-space-3, 0.75rem);
    }
  `,
})
export class ChallengeRetestPageComponent {
  private readonly service = inject(ChallengeRetestService);
  private readonly rosterService = inject(CohortRosterService);
  private readonly i18n = inject(I18nPort);
  private readonly format = inject(RegionalFormatService);
  private readonly toast = inject(ToastService);
  private readonly destroyRef = inject(DestroyRef);
  private readonly route = inject(ActivatedRoute);
  private readonly router = inject(Router);
  private readonly injector = inject(Injector);
  private readonly document = inject(DOCUMENT);
  private readonly courses = inject(CoursesService);

  /** The challenge, from the route. */
  readonly challengeId = input.required<string>();

  private readonly queryParams = toSignal(this.route.queryParamMap, {
    initialValue: this.route.snapshot.queryParamMap,
  });

  private readonly authoringContext = computed(() =>
    readChallengeAuthoringContext(this.queryParams()),
  );

  private readonly courseCohortId = computed(
    () => this.authoringContext().courseCohortId ?? this.cohortIds()[0] ?? undefined,
  );

  private readonly crumbCourse = rxResource({
    params: () => this.courseCohortId(),
    stream: ({ params }) =>
      this.courses.getCohortById(params).pipe(catchError(() => of(undefined))),
  });

  /** The editor of the challenge, with the way back it was opened with so leaving it still reaches the course. */
  protected readonly backLink = computed<UrlTree>(() =>
    this.router.createUrlTree(['/challenges', 'practical', 'edit', this.challengeId()], {
      queryParams: authoringReturnQueryParams(this.queryParams()),
    }),
  );

  /** Batch heading, focused after a batch replaces or follows an action. */
  private readonly batchHeading = viewChild<ElementRef<HTMLElement>>('batchHeading');

  /** Attempts heading, focused after coming back from a batch. */
  private readonly candidatesHeading = viewChild<ElementRef<HTMLElement>>('candidatesHeading');

  protected readonly maxReasonLength = MAX_REASON_LENGTH;

  protected readonly candidates = signal<readonly RetestCandidate[]>([]);
  protected readonly loading = signal(true);
  protected readonly loadFailed = signal(false);
  protected readonly selected = signal<ReadonlySet<string>>(new Set<string>());
  protected readonly excluded = signal<ReadonlySet<string>>(new Set<string>());
  protected readonly reason = signal('');
  /** What the retest would do, decided by the system; null while it is read or when it cannot be read. */
  protected readonly plan = signal<RetestPlan | null>(null);
  protected readonly batch = signal<RetestBatch | null>(null);
  protected readonly batches = signal<readonly RetestBatch[]>([]);
  protected readonly requesting = signal(false);
  protected readonly confirming = signal(false);
  protected readonly retryingId = signal<string | null>(null);
  protected readonly confirmOpen = signal(false);
  protected readonly failure = signal<FailureKey | null>(null);
  /** When the open batch was last read, so the screen can say how fresh it is. */
  protected readonly lastReadAt = signal<Date | null>(null);
  /** Whether the last read of the open batch failed; the screen keeps the last one and tries again. */
  protected readonly pollFailed = signal(false);

  /** Cohorts of the loaded attempts, which own the roster that knows the student names. */
  private readonly cohortIds = computed<readonly string[]>(() => {
    const ids = new Set<string>();
    for (const candidate of this.candidates()) {
      if (candidate.courseCohortId) {
        ids.add(candidate.courseCohortId);
      }
    }
    return [...ids];
  });

  /** Students of those cohorts, read once from the same roster the gradebook uses. */
  private readonly participants = rxResource({
    params: () => this.cohortIds(),
    stream: ({ params }) => {
      if (params.length === 0) {
        return of([]);
      }
      return forkJoin(
        params.map(cohortId =>
          // error-toast-exempt: names are a presentation aid; the attempts still load and are usable.
          this.rosterService.students(cohortId).pipe(catchError(() => of([]))),
        ),
      ).pipe(map(lists => lists.flat()));
    },
  });

  /** Display name and legajo of each attempt, by attempt identifier. */
  protected readonly students = computed<ReadonlyMap<string, RetestStudent>>(() =>
    studentDirectory(this.candidates(), this.participants.value() ?? []),
  );

  /** Which attempt of its student each candidate is, by attempt identifier. */
  protected readonly attempts = computed<ReadonlyMap<string, RetestAttempt>>(() =>
    attemptDirectory(this.candidates()),
  );

  /**
   * What the system decided to do, in words, before the professor asks for it. Asking for the batch authorizes the
   * AI spend up to the ceiling it shows.
   */
  protected readonly planText = computed(() => {
    const plan = this.plan();
    if (plan === null || plan.outdated === 0) {
      return '';
    }
    this.i18n.lang();
    const attempts = (count: number): string =>
      this.i18n.t(`challengeRetest.plan.attempts${count === 1 ? 'One' : ''}`, { count });
    const parts = [
      this.i18n.t('challengeRetest.plan.outdated', {
        revision: plan.publishedRevision ?? 0,
        attempts: attempts(plan.outdated),
      }),
      this.i18n.t('challengeRetest.plan.sandbox', { attempts: attempts(plan.sandboxOnly) }),
    ];
    if (plan.mayNeedAi > 0) {
      parts.push(
        this.i18n.t('challengeRetest.plan.ai', {
          attempts: attempts(plan.mayNeedAi),
          calls: this.i18n.t(`challengeRetest.plan.calls${plan.maxAiCalls === 1 ? 'One' : ''}`, {
            count: plan.maxAiCalls,
          }),
        }),
      );
    }
    return parts.join(' ');
  });

  /** What the confirmation says it is about to do, with the counts the professor just saw. */
  protected readonly confirmMessage = computed(() => {
    const counts = this.batch()?.summary;
    return this.i18n.t('challengeRetest.confirm.message', {
      ready: counts?.ready ?? 0,
      rising: counts?.rising ?? 0,
      falling: counts?.falling ?? 0,
      unchanged: counts?.unchanged ?? 0,
    });
  });

  /** How many attempts the professor chose, in words with the singular when it is one. */
  protected readonly selectedCount = computed(() => {
    const count = this.selected().size;
    this.i18n.lang();
    return count === 1
      ? this.i18n.t('challengeRetest.candidates.selectedCountOne')
      : this.i18n.t('challengeRetest.candidates.selectedCount', { count });
  });

  /**
   * What a confirmed batch actually did, counted from its item outcomes so a batch where nothing changed does not
   * claim that grades were applied. A backend that sends the confirmed counters in the summary is trusted instead.
   */
  protected readonly confirmResult = computed(() => {
    const current = this.batch();
    if (current?.confirmedAt == null) {
      return '';
    }
    const outcomes = outcomesOf(current);
    const parts: string[] = [];
    if (outcomes.applied > 0) {
      parts.push(this.counted('applied', outcomes.applied));
    }
    if (outcomes.unchanged > 0) {
      parts.push(this.counted('unchanged', outcomes.unchanged));
    }
    if (outcomes.excluded > 0) {
      parts.push(this.counted('excluded', outcomes.excluded));
    }
    if (outcomes.superseded > 0) {
      parts.push(this.counted('superseded', outcomes.superseded));
    }
    if (outcomes.conflict > 0) {
      parts.push(this.counted('conflict', outcomes.conflict));
    }
    if (parts.length === 0) {
      return this.i18n.t('challengeRetest.confirm.nothing');
    }
    if (outcomes.applied > 0) {
      parts.push(this.i18n.t('challengeRetest.confirm.result.revised'));
    }
    return parts.join(' ');
  });

  /** When the open batch was confirmed, as the title of what the confirmation did; empty while it is open. */
  protected readonly confirmedTitle = computed(() => {
    this.i18n.lang();
    const confirmedAt = this.batch()?.confirmedAt;
    return confirmedAt == null
      ? ''
      : this.i18n.t('challengeRetest.batch.confirmedTitle', {
          date: this.format.dateTime(confirmedAt),
        });
  });

  /** Tone of the confirmation result: celebrating only when a grade was actually applied. */
  protected readonly confirmResultTone = computed<'success' | 'info'>(() => {
    const current = this.batch();
    return current !== null && outcomesOf(current).applied > 0 ? 'success' : 'info';
  });

  /** Whether the batch section is still changing by itself, which the section tells assistive technology. */
  protected readonly batchBusy = computed(() => {
    const current = this.batch();
    return current !== null && isInProgress(current);
  });

  /**
   * What changed by itself, announced only when the phase changes: a live region tied to the polled counts would
   * speak every three seconds.
   */
  protected readonly liveStatus = computed(() => {
    const current = this.batch();
    if (current === null) {
      return '';
    }
    const phase = phaseOf(current);
    if (phase === 'CONFIRMED') {
      return this.confirmResult();
    }
    const label = this.i18n.t(`challengeRetest.batch.phase.${phase}.label`);
    if (phase === 'RUNNING') {
      // The count of finished attempts changes on every read; it stays out of the live region.
      return label;
    }
    const { done, total } = progressOf(current);
    return (
      label + '. ' + this.i18n.t(`challengeRetest.batch.phase.${phase}.detail`, { done, total })
    );
  });

  private polling: Subscription | undefined;
  private candidatesRefresh: Subscription | undefined;
  /** Consecutive failed reads of the open batch, which make the next try wait longer. */
  private failedReads = 0;
  /** Set when a read answered 404/403, so the watch stops instead of retrying forever. */
  private batchGone = false;
  private pendingKey: { readonly body: string; readonly key: string } | undefined;
  /** Batch whose read is in flight, so two sources of the same id do not open it twice. */
  private openingBatchId: string | null = null;
  /** Whether the challenge input is already available, so the first query emission is not read too early. */
  private ready = false;

  constructor() {
    inject(BreadcrumbService).bindParentCrumb(() => {
      this.i18n.lang();
      const courseId = this.courseCohortId();
      const course = this.crumbCourse.hasValue() ? this.crumbCourse.value() : undefined;
      const crumbs: PageCrumb[] = [];
      if (courseId) {
        crumbs.push({ label: this.i18n.t('navbar.items.courses'), path: '/courses' });
        if (course?.id === courseId) {
          crumbs.push({
            label: cohortDisplayName(course),
            path: `/courses/${encodeURIComponent(courseId)}/general`,
          });
        }
      }
      crumbs.push({
        label: this.i18n.t('challengeForm.practical.editorTitle'),
        path: this.router.serializeUrl(this.backLink()),
      });
      return crumbs;
    });
    effect(() => {
      const id = this.challengeId();
      untracked(() => {
        if (id) {
          this.initialize();
        }
      });
    });
    this.route.queryParamMap.pipe(takeUntilDestroyed(this.destroyRef)).subscribe(params => {
      if (!this.ready) {
        return;
      }
      const id = this.challengeId();
      if (!id) {
        return;
      }
      const batchId = params.get(BATCH_QUERY_PARAM);
      if (batchId === null) {
        if (this.batch() !== null) {
          this.clearBatch();
          this.loadCandidates();
        }
        return;
      }
      if (batchId === this.batch()?.batchId || batchId === this.openingBatchId) {
        return;
      }
      this.openBatch(batchId);
    });
    fromEvent(this.document, 'visibilitychange')
      .pipe(
        filter(() => this.document.visibilityState === 'visible'),
        takeUntilDestroyed(this.destroyRef),
      )
      .subscribe(() => this.refreshNow());
    this.destroyRef.onDestroy(() => {
      this.polling?.unsubscribe();
      this.candidatesRefresh?.unsubscribe();
    });
  }

  /**
   * Starts the screen for a challenge: reads the attempts and resumes the batch named in the URL, or the newest
   * open batch when the URL names none. A reload therefore lands on the batch the professor was working on.
   */
  private initialize(): void {
    this.ready = false;
    this.polling?.unsubscribe();
    this.batch.set(null);
    this.batches.set([]);
    this.excluded.set(new Set());
    this.selected.set(new Set());
    this.pendingKey = undefined;
    this.failure.set(null);
    this.loadCandidates();
    this.loadPlan();
    const batchId = this.route.snapshot.queryParamMap.get(BATCH_QUERY_PARAM);
    if (batchId !== null && batchId !== '') {
      this.loadBatches(false);
      this.openBatch(batchId);
    } else {
      this.loadBatches(true);
    }
    this.ready = true;
  }

  /**
   * Reads the batches of the challenge, the newest first. On start-up it also resumes the newest open one: the
   * list is only a recovery aid, so when it fails the professor still sees the attempts and can ask for a batch.
   * @param recover whether the newest open batch of the answer must be opened
   */
  private loadBatches(recover: boolean): void {
    // error-toast-exempt: the list is a recovery aid; the candidates still load and a new batch can be asked for.
    this.service
      .batches(this.challengeId())
      .pipe(takeUntilDestroyed(this.destroyRef))
      .subscribe({
        next: response => {
          this.batches.set(response.batches);
          if (!recover) {
            return;
          }
          const open = response.batches.find(candidate => candidate.confirmedAt == null);
          if (open !== undefined) {
            this.openBatch(open.batchId);
          }
        },
        error: () => {
          // The attempts stay usable; recovery is best effort.
        },
      });
  }

  /**
   * Opens a batch the professor picked from the list, keeping it in the URL.
   * @param batchId the batch to open
   */
  protected openFromList(batchId: string): void {
    if (batchId !== this.batch()?.batchId) {
      this.openBatch(batchId, true);
    }
  }

  /** Goes back to the attempts without closing the batch, which stays in the list and can be reopened. */
  protected backToCandidates(): void {
    this.clearBatch();
    this.forgetBatch();
    this.loadCandidates(true);
    this.loadPlan();
    this.focusAfterRender(this.candidatesHeading);
  }

  /** Reads what the retest would do now; without it the page simply does not say it. */
  private loadPlan(): void {
    // error-toast-exempt: the summary is an aid; the attempts and the request do not depend on it.
    this.service
      .plan(this.challengeId())
      .pipe(takeUntilDestroyed(this.destroyRef))
      .subscribe({
        next: plan => this.plan.set(plan),
        error: () => this.plan.set(null),
      });
  }

  /**
   * Reads what is on screen again at once, for a tab that comes back to the front: the open batch, or the attempts
   * when no batch is open.
   */
  private refreshNow(): void {
    const current = this.batch();
    if (current !== null) {
      if (current.confirmedAt == null) {
        this.watch(current.batchId);
      }
      return;
    }
    if (!this.loading()) {
      this.loadCandidates(true);
    }
  }

  /**
   * Reads a batch and keeps watching it. A batch the backend no longer answers for is dropped from the URL, so
   * the professor lands on the attempts instead of a dead link.
   * @param batchId the batch to open
   * @param focus whether the batch heading takes the focus once the batch is rendered
   */
  private openBatch(batchId: string, focus = false): void {
    this.openingBatchId = batchId;
    this.excluded.set(new Set());
    this.failure.set(null);
    this.service
      .batch(this.challengeId(), batchId)
      .pipe(takeUntilDestroyed(this.destroyRef))
      .subscribe({
        next: batch => {
          this.openingBatchId = null;
          this.loading.set(false);
          this.candidatesRefresh?.unsubscribe();
          this.batch.set(batch);
          this.lastReadAt.set(new Date());
          this.rememberBatch(batch.batchId);
          this.watch(batch.batchId);
          if (focus) {
            this.focusAfterRender(this.batchHeading);
          }
        },
        error: () => {
          this.openingBatchId = null;
          this.loading.set(false);
          this.clearBatch();
          this.forgetBatch();
          this.failure.set('challengeRetest.batch.loadFailed');
          this.loadCandidates();
        },
      });
  }

  /**
   * Puts the open batch in the URL, so a reload or the back button returns to it.
   * @param batchId the batch to remember
   */
  private rememberBatch(batchId: string): void {
    void this.router
      .navigate([], {
        relativeTo: this.route,
        queryParams: { [BATCH_QUERY_PARAM]: batchId },
        queryParamsHandling: 'merge',
        replaceUrl: true,
      })
      .catch(() => undefined);
  }

  /** Removes the batch from the URL after the backend stopped answering for it. */
  private forgetBatch(): void {
    void this.router
      .navigate([], {
        relativeTo: this.route,
        queryParams: { [BATCH_QUERY_PARAM]: null },
        queryParamsHandling: 'merge',
        replaceUrl: true,
      })
      .catch(() => undefined);
  }

  /** Stops watching the batch and forgets its selection. */
  private clearBatch(): void {
    this.polling?.unsubscribe();
    this.batch.set(null);
    this.lastReadAt.set(null);
    this.pollFailed.set(false);
    this.excluded.set(new Set());
  }

  /**
   * Reads the attempts of the challenge.
   * @param quiet whether the read runs behind the table already shown: no spinner, and a failure keeps what is there
   */
  protected loadCandidates(quiet = false): void {
    this.candidatesRefresh?.unsubscribe();
    const recovering = this.loadFailed();
    if (!quiet) {
      this.loading.set(true);
      this.loadFailed.set(false);
    }
    this.service
      .candidates(this.challengeId())
      .pipe(takeUntilDestroyed(this.destroyRef))
      .subscribe({
        next: response => {
          this.candidates.set(response.candidates);
          this.loading.set(false);
          this.loadFailed.set(false);
          if (this.failure() === 'challengeRetest.candidates.loadFailed') {
            this.failure.set(null);
          }
          if (recovering && !quiet) {
            this.focusAfterRender(this.candidatesHeading);
          }
          this.scheduleCandidatesRefresh();
        },
        error: () => {
          if (quiet) {
            this.scheduleCandidatesRefresh();
            return;
          }
          this.loading.set(false);
          this.loadFailed.set(true);
          this.failure.set('challengeRetest.candidates.loadFailed');
        },
      });
  }

  /**
   * Reads the attempts again in a while when some of them wait for something that changes by itself (a
   * correction still running, a baseline being prepared), so they become eligible on screen without a reload.
   */
  private scheduleCandidatesRefresh(): void {
    this.candidatesRefresh?.unsubscribe();
    const waiting = this.candidates().some(
      candidate =>
        candidate.skipReason !== null && RETRYABLE_SKIP_REASONS.includes(candidate.skipReason),
    );
    if (!waiting || this.batch() !== null) {
      return;
    }
    this.candidatesRefresh = timer(CANDIDATES_REFRESH_MS)
      .pipe(takeUntilDestroyed(this.destroyRef))
      .subscribe(() => {
        if (this.batch() === null) {
          this.loadCandidates(true);
        }
      });
  }

  /** Chooses every eligible attempt that was graded with an older version of the tests or of the rubric. */
  protected selectOutdated(): void {
    this.selected.set(
      new Set(
        this.candidates()
          .filter(candidate => isOutdated(candidate, true))
          .map(candidate => candidate.attemptId),
      ),
    );
  }

  /** Clears the choice, which asks for every outdated attempt. */
  protected clearSelection(): void {
    this.selected.set(new Set<string>());
  }

  /** Asks for the batch, once per intention: the same body reuses the same idempotency key. */
  protected request(): void {
    const reason = this.reason().trim();
    const body: CreateRetestRequest = {
      attemptIds: this.selected().size > 0 ? [...this.selected()] : undefined,
      reason: reason.length > 0 ? reason : undefined,
    };
    const key = this.keyFor(body);
    this.requesting.set(true);
    this.failure.set(null);
    this.service
      .request(this.challengeId(), body, key)
      .pipe(takeUntilDestroyed(this.destroyRef))
      .subscribe({
        next: created => {
          this.requesting.set(false);
          this.pendingKey = undefined;
          this.candidatesRefresh?.unsubscribe();
          this.batch.set(created);
          this.lastReadAt.set(new Date());
          this.rememberBatch(created.batchId);
          this.watch(created.batchId);
          this.loadBatches(false);
          this.focusAfterRender(this.batchHeading);
        },
        error: (error: unknown) => {
          this.requesting.set(false);
          this.failure.set(requestFailure(error));
        },
      });
  }

  /**
   * Sends a failed attempt back to the queue, for a failure a retry can change, and keeps watching the batch.
   * @param attemptId the attempt of the failed item
   */
  protected retryItem(attemptId: string): void {
    const current = this.batch();
    if (current === null || this.retryingId() !== null) {
      return;
    }
    this.retryingId.set(attemptId);
    this.failure.set(null);
    this.service
      .retry(this.challengeId(), current.batchId, attemptId)
      .pipe(takeUntilDestroyed(this.destroyRef))
      .subscribe({
        next: updated => {
          this.retryingId.set(null);
          this.batch.set(updated);
          this.watch(updated.batchId);
          this.focusAfterRender(this.batchHeading);
        },
        error: (error: unknown) => {
          this.retryingId.set(null);
          this.failure.set(writeFailure(error, 'challengeRetest.batch.retryFailed'));
        },
      });
  }

  /** Confirms the batch once, leaving out the attempts the professor excluded. */
  protected confirm(): void {
    const current = this.batch();
    if (current === null || !canConfirm(current)) {
      return;
    }
    this.confirming.set(true);
    this.failure.set(null);
    this.service
      .confirm(this.challengeId(), current.batchId, { excludedAttemptIds: [...this.excluded()] })
      .pipe(takeUntilDestroyed(this.destroyRef))
      .subscribe({
        next: confirmed => {
          this.confirming.set(false);
          this.batch.set(confirmed);
          this.toast.success(this.confirmResult());
          this.loadBatches(false);
          this.loadCandidates(true);
          this.focusAfterRender(this.batchHeading);
        },
        error: (error: unknown) => {
          this.confirming.set(false);
          this.failure.set(writeFailure(error, 'challengeRetest.confirm.failed'));
          this.watch(current.batchId);
        },
      });
  }

  /**
   * Keeps the open batch fresh until it is confirmed: a read every few seconds while attempts run, a slower one
   * while it waits for the professor, and a growing wait after a failed read, never giving up.
   * @param batchId the batch to watch
   */
  private watch(batchId: string): void {
    this.polling?.unsubscribe();
    this.failedReads = 0;
    this.batchGone = false;
    this.polling = this.readBatch(batchId)
      .pipe(
        expand(read => {
          const wait = this.nextReadIn(read);
          return wait === null ? EMPTY : timer(wait).pipe(switchMap(() => this.readBatch(batchId)));
        }),
        takeUntilDestroyed(this.destroyRef),
      )
      .subscribe();
  }

  /**
   * Reads the open batch once. A failure is not an error of the screen: the last batch stays and the next turn
   * tries again.
   * @param batchId the batch to read
   * @returns the batch read, or null when the read failed
   */
  private readBatch(batchId: string): Observable<RetestBatch | null> {
    return this.service.batch(this.challengeId(), batchId).pipe(
      tap(read => {
        const before = this.batch();
        this.batch.set(read);
        this.lastReadAt.set(new Date());
        this.pollFailed.set(false);
        this.failedReads = 0;
        if (before !== null && phaseOf(before) !== phaseOf(read)) {
          this.loadBatches(false);
        }
      }),
      catchError((error: unknown) => {
        if (error instanceof HttpErrorResponse && (error.status === 404 || error.status === 403)) {
          // The batch is gone or no longer ours: retrying cannot help, so stop and drop it from the URL.
          this.batchGone = true;
          this.clearBatch();
          this.forgetBatch();
          this.failure.set('challengeRetest.batch.loadFailed');
          this.loadCandidates();
          return of(null);
        }
        this.failedReads += 1;
        this.pollFailed.set(true);
        return of(null);
      }),
    );
  }

  /**
   * How long to wait before the next read.
   * @param read the last batch read, or null when the read failed
   * @returns the wait in milliseconds, or null when the batch is confirmed and nothing changes anymore
   */
  private nextReadIn(read: RetestBatch | null): number | null {
    if (this.batchGone) {
      return null;
    }
    if (read === null) {
      return Math.min(POLL_INTERVAL_MS * 2 ** this.failedReads, MAX_RETRY_INTERVAL_MS);
    }
    if (read.confirmedAt != null) {
      return null;
    }
    return isInProgress(read) ? POLL_INTERVAL_MS : IDLE_POLL_INTERVAL_MS;
  }

  /**
   * Gives the focus to a heading once the view that holds it is rendered, so an action that removes its own
   * trigger does not drop the keyboard user on the body.
   * @param target signal of the heading to focus
   */
  private focusAfterRender(target: Signal<ElementRef<HTMLElement> | undefined>): void {
    afterNextRender(() => target()?.nativeElement.focus(), { injector: this.injector });
  }

  /**
   * Gives a key to an intention: the same body keeps its key so a retry is the same batch, another body gets a new one.
   * @param body what is being asked for
   * @returns the idempotency key
   */
  private keyFor(body: CreateRetestRequest): string {
    const serialized = JSON.stringify(body);
    if (this.pendingKey?.body !== serialized) {
      this.pendingKey = { body: serialized, key: generateUuidV4() };
    }
    return this.pendingKey.key;
  }

  /**
   * A confirmed outcome in words, with its singular when the count is one ("1 intento", not "1 intentos").
   * @param key the key under `challengeRetest.confirm.result`, which has a `*One` sibling
   * @param count the amount
   * @returns the translated text
   */
  private counted(
    key: 'applied' | 'unchanged' | 'excluded' | 'superseded' | 'conflict',
    count: number,
  ): string {
    this.i18n.lang();
    return this.i18n.t(`challengeRetest.confirm.result.${key}${count === 1 ? 'One' : ''}`, {
      count,
    });
  }
}

/**
 * Explains why asking for a batch failed.
 * @param error what the request threw
 * @returns the key of the explanation
 */
const requestFailure = (error: unknown): FailureKey => {
  if (error instanceof HttpErrorResponse) {
    if (error.status === 404) {
      return 'challengeRetest.request.notFound';
    }
    if (error.status === 403) {
      return 'challengeRetest.request.forbidden';
    }
    if (error.status === 409) {
      return 'challengeRetest.request.conflict';
    }
  }
  return 'challengeRetest.request.failed';
};

/**
 * Explains why an action on an open batch failed: a read-only teacher of the cohort may watch it but not act on it.
 * @param error what the action threw
 * @param fallback the explanation of any other failure
 * @returns the key of the explanation
 */
const writeFailure = (error: unknown, fallback: FailureKey): FailureKey =>
  error instanceof HttpErrorResponse && error.status === 403
    ? 'challengeRetest.request.forbidden'
    : fallback;
