import {
  ChangeDetectionStrategy,
  Component,
  DestroyRef,
  computed,
  effect,
  inject,
  input,
  linkedSignal,
  signal,
  untracked,
} from '@angular/core';
import { ActivatedRoute, Router } from '@angular/router';

import { Subscription, concatMap, from, map } from 'rxjs';

import {
  GenericBadge,
  GenericButton,
  GenericCombobox,
  GenericEmptyState,
  GenericFilterChips,
  GenericSkeleton,
  GenericStat,
  GenericTable,
  GenericTableCell,
  GenericTitle,
  type GenericComboboxOption,
  type GenericFilterChipOption,
  type GenericTableAction,
  type GenericTableColumn,
  type GenericTableRow,
} from '@2026-p4-fe/ui';

import { RegionalFormatService } from '../../../../core/format';
import { I18nPort, TPipe } from '../../../../core/i18n';
import { PAGE_SIZE, PAGE_SIZE_OPTIONS, persistedPageSize } from '../../../../core/pagination';
import {
  CourseIntegrityRow,
  similarityPercent,
} from '../../../challenges/practical-challenges/evidence/data-access/evidence-integrity';
import { IntegrityBoardService } from '../../../challenges/practical-challenges/evidence/data-access/integrity-board.service';
import {
  ReviewLevel,
  compareByAttention,
  reviewLevel,
  reviewRank,
  REVIEW_LEVELS,
} from '../../../challenges/practical-challenges/evidence/data-access/review-level';
import { AiDoubt, isUnderReview } from '../../data-access/ai-grade-review.models';
import { AiGradeReviewService } from '../../data-access/ai-grade-review.service';
import { CohortContextFacade } from '../../data-access/cohort-context.facade';
import { CohortGradesService } from '../../data-access/cohort-grades.service';

/** Attempts read per request: the first page paints quickly and the rest fills in behind it. */
const BATCH_SIZE = 25;

/** The value of the challenge picker that reads every practical challenge of the course. */
export const ALL_CHALLENGES = 'all';

/** What the level filter can hold: a level, the two that need a look, or everything. */
export type LevelFilter = ReviewLevel | 'review' | 'doubt' | 'all';

/** Badge tone of a correction state; the ones that failed stand out. */
const CORRECTION_TONES: Readonly<Record<string, 'neutral' | 'gold' | 'danger'>> = {
  ERROR: 'danger',
  NO_COMPILE: 'gold',
};

/** The similarity state of a submission too small to be compared. */
const SIMILARITY_SKIPPED = 'SKIPPED';

/** Badge tone of each level. */
const LEVEL_TONES: Readonly<Record<ReviewLevel, 'neutral' | 'gold' | 'danger'>> = {
  normal: 'neutral',
  grave: 'gold',
  critical: 'danger',
};

/**
 * The submissions of one challenge in a course that deserve a look first. Each attempt has a level (normal,
 * grave or critical) from its signals to review and its highest similarity with another submission of the
 * course, and the list opens on the ones that need attention. The level only orders the review: it is not a
 * verdict, it has no score and it never touches the grade. Opening a row goes to the delivery of that attempt.
 */
@Component({
  selector: 'app-cohort-review-queue-page',
  imports: [
    GenericBadge,
    GenericButton,
    GenericCombobox,
    GenericEmptyState,
    GenericFilterChips,
    GenericSkeleton,
    GenericStat,
    GenericTable,
    GenericTableCell,
    GenericTitle,
    TPipe,
  ],
  changeDetection: ChangeDetectionStrategy.OnPush,
  template: `
    <section aria-labelledby="review-queue-heading">
      <header class="queue__head">
        <generic-title id="review-queue-heading" [level]="1">
          {{ 'courses.reviewQueue.title' | t }}
        </generic-title>
        <p class="queue__description" role="note">{{ 'courses.reviewQueue.description' | t }}</p>
      </header>
      @if (options().length === 0) {
        @if (gradebook.isLoading()) {
          <generic-skeleton variant="text" [lines]="2" />
        } @else {
          <generic-empty-state
            [title]="'courses.reviewQueue.noChallenges.title' | t"
            [description]="'courses.reviewQueue.noChallenges.description' | t"
          />
        }
      } @else {
        <div class="queue__filters">
          <generic-combobox
            [label]="'courses.reviewQueue.challenge' | t"
            [options]="challengeOptions()"
            searchable
            [searchPlaceholder]="'courses.reviewQueue.choose' | t"
            [emptyLabel]="'courses.reviewQueue.challengeEmpty' | t"
            [value]="selected()"
            (valueChange)="choose($event)"
          />
        </div>
        @if (!selected()) {
          <generic-empty-state
            [title]="'courses.reviewQueue.pick.title' | t"
            [description]="'courses.reviewQueue.pick.description' | t"
          />
        } @else if (failed() && rows().length === 0) {
          <generic-empty-state
            [title]="'courses.reviewQueue.error.title' | t"
            [description]="'courses.reviewQueue.error.description' | t"
          >
            <generic-button action variant="secondary" (click)="load()">
              {{ 'common.actions.retry' | t }}
            </generic-button>
          </generic-empty-state>
        } @else if (loading() && rows().length === 0) {
          <generic-skeleton variant="text" [lines]="4" />
        } @else if (rows().length === 0) {
          <generic-empty-state
            [title]="'courses.reviewQueue.empty.title' | t"
            [description]="'courses.reviewQueue.empty.description' | t"
          />
        } @else {
          <p class="queue__status" role="status" aria-live="polite">
            {{
              (loading() ? 'courses.reviewQueue.countLoading' : 'courses.reviewQueue.count')
                | t: { shown: shownRows().length, total: rows().length }
            }}
          </p>
          <div class="queue__stats">
            <generic-stat
              [label]="'courses.reviewQueue.stats.aiDoubt' | t"
              [value]="counts().aiDoubt"
              [hint]="'courses.reviewQueue.stats.aiDoubtHint' | t"
            />
            <generic-stat
              [label]="'courses.reviewQueue.stats.critical' | t"
              [value]="counts().critical"
            />
            <generic-stat
              [label]="'courses.reviewQueue.stats.grave' | t"
              [value]="counts().grave"
            />
            <generic-stat
              [label]="'courses.reviewQueue.stats.normal' | t"
              [value]="counts().normal"
            />
            <generic-stat
              [label]="'courses.reviewQueue.stats.unmatched' | t"
              [value]="counts().unmatched"
              [hint]="'courses.reviewQueue.stats.unmatchedHint' | t"
            />
          </div>
          <generic-filter-chips
            [label]="'courses.reviewQueue.level.label' | t"
            [options]="levelOptions()"
            [value]="[levelFilter()]"
            (valueChange)="setLevelFilter($event[0] ?? 'review')"
          />
          @if (doubtsFailed()) {
            <p class="queue__status" role="alert">{{ 'courses.reviewQueue.aiDoubt.failed' | t }}</p>
          }
          @if (shownRows().length === 0) {
            <generic-empty-state
              [title]="'courses.reviewQueue.nothingToReview.title' | t"
              [description]="'courses.reviewQueue.nothingToReview.description' | t"
            />
          } @else {
            <generic-table
              [caption]="'courses.reviewQueue.caption' | t"
              [columns]="columns()"
              [rows]="tableRows()"
              rowKey="id"
              [(pageSize)]="tablePageSize"
              [pageSizeOptions]="pageSizeOptions"
              allowCustomPageSize
              [searchable]="true"
              [searchPlaceholder]="'courses.reviewQueue.search' | t"
              [emptyMessage]="'courses.reviewQueue.nothingToReview.title' | t"
              [actions]="actions()"
              [actionsHeader]="'courses.reviewQueue.actions' | t"
              actionsMode="buttons"
              (actionClick)="act($event)"
            >
              <ng-template genericTableCell="correction" let-row>
                @if (row['correction']) {
                  <generic-badge [tone]="correctionTone(row['correctionCode'])">
                    {{ row['correction'] }}
                  </generic-badge>
                }
              </ng-template>
              <ng-template genericTableCell="similarity" let-row>
                {{ row['closest'] }}
              </ng-template>
              <ng-template genericTableCell="aiDoubt" let-row>
                @if (row['aiDoubt']) {
                  <generic-badge tone="gold">
                    {{ 'courses.reviewQueue.aiDoubt.badge' | t }}
                  </generic-badge>
                }
                @if (row['uncalibrated']) {
                  <generic-badge tone="neutral">
                    {{ 'courses.reviewQueue.uncalibrated.badge' | t }}
                  </generic-badge>
                }
              </ng-template>
              <ng-template genericTableCell="level" let-row>
                <generic-badge [tone]="tone(row['level'])">
                  {{ 'courses.reviewQueue.levels.' + levelOf(row['level']) | t }}
                </generic-badge>
              </ng-template>
            </generic-table>
          }
          @if (failed()) {
            <p class="queue__status" role="alert">{{ 'courses.reviewQueue.pageFailed' | t }}</p>
          }
          @if (truncated()) {
            <p class="queue__status" role="status">
              {{ 'courses.reviewQueue.truncated' | t: { count: rows().length } }}
            </p>
          }
        }
      }
    </section>
  `,
  styles: `
    :host {
      display: block;
      min-width: 0;
    }
    section {
      display: grid;
      gap: var(--space-3);
    }
    .queue__head {
      display: grid;
      gap: var(--space-1);
    }
    .queue__description,
    .queue__status {
      margin: 0;
      color: var(--tpi-text-secondary);
    }
    .queue__filters {
      display: grid;
      grid-template-columns: repeat(auto-fit, minmax(16rem, 22rem));
      gap: var(--space-3);
    }
    .queue__stats {
      display: grid;
      grid-template-columns: repeat(auto-fit, minmax(10rem, 1fr));
      gap: var(--space-3);
    }
  `,
})
export class CohortReviewQueuePageComponent {
  private readonly facade = inject(CohortContextFacade);
  private readonly board = inject(IntegrityBoardService);
  private readonly review = inject(AiGradeReviewService);
  private readonly i18n = inject(I18nPort);
  private readonly regionalFormat = inject(RegionalFormatService);
  private readonly router = inject(Router);
  private readonly route = inject(ActivatedRoute);
  private readonly destroyRef = inject(DestroyRef);

  /** The challenge from the query string, so a reload or a shared link opens the same list. */
  readonly challengeId = input<string>();

  /** The same, under the name a link from the delivery of an attempt uses; `all` reads the whole course. */
  readonly challenge = input<string>();

  readonly cohortId = computed(() => this.facade.cohort()?.id);
  readonly gradebook = inject(CohortGradesService).gradebook(() => {
    const cohortId = this.cohortId();
    return cohortId ? { cohortId } : undefined;
  });

  readonly selected = linkedSignal(() => this.challengeId() ?? this.challenge() ?? '');

  /** The list holds only the attempts that need a look: the grave and the critical ones. */
  readonly levelFilter = signal<LevelFilter>('review');

  /** The attempts whose AI grade is held under review, by attempt id: read next to the board, for the whole course. */
  readonly aiDoubts = signal<ReadonlyMap<string, AiDoubt>>(new Map());
  /** Attempts whose grade has no course calibration behind it. */
  readonly uncalibrated = signal<ReadonlySet<string>>(new Set());
  /** The held grades could not be read: the list is still shown, without the mark. */
  readonly doubtsFailed = signal(false);
  private doubtReading?: Subscription;

  /** The practical challenges of the course: the only ones that have an attempt to compare. */
  readonly options = computed<GenericComboboxOption[]>(() =>
    (this.gradebook.value()?.columns ?? [])
      .filter(column => column.contentType !== 'THEORETICAL')
      .map(column => ({ value: column.challengeId, label: column.title })),
  );

  /** The challenges to pick from, led by the option that reads the whole course. */
  readonly challengeOptions = computed<GenericComboboxOption[]>(() => {
    this.i18n.lang();
    return [
      { value: ALL_CHALLENGES, label: this.i18n.t('courses.reviewQueue.allChallenges') },
      ...this.options(),
    ];
  });

  /** The filters by level, each with how many attempts it holds. */
  readonly levelOptions = computed<GenericFilterChipOption[]>(() => {
    this.i18n.lang();
    const counts = this.counts();
    const holds: Readonly<Record<LevelFilter, number>> = {
      review: counts.critical + counts.grave,
      doubt: counts.aiDoubt,
      critical: counts.critical,
      grave: counts.grave,
      normal: counts.normal,
      all: counts.critical + counts.grave + counts.normal,
    };
    return (['review', 'doubt', 'critical', 'grave', 'normal', 'all'] as const).map(value => ({
      value,
      label: this.i18n.t(`courses.reviewQueue.level.options.${value}`),
      count: holds[value],
    }));
  });

  /** The name of each student of the course, to show it instead of the id the board carries. */
  private readonly studentNames = computed(
    () =>
      new Map((this.gradebook.value()?.students ?? []).map(s => [s.userId, s.fullName] as const)),
  );

  readonly tablePageSize = persistedPageSize(PAGE_SIZE.dense);
  protected readonly pageSizeOptions = PAGE_SIZE_OPTIONS.dense;
  private readonly attempts = signal<readonly CourseIntegrityRow[]>([]);
  /** The title of the challenge of each attempt read, to name it when the whole course is read. */
  private readonly challengeTitles = signal<ReadonlyMap<string, string>>(new Map());
  readonly loading = signal(false);
  readonly failed = signal(false);
  /** The list was cut before the last attempt: the board still had pages when the reading stopped. */
  readonly truncated = signal(false);
  private reading?: Subscription;

  /** Every attempt read so far, the most urgent first. */
  readonly rows = computed<readonly CourseIntegrityRow[]>(() =>
    [...this.attempts()].sort((left, right) =>
      compareByAttention(
        left,
        right,
        row => this.studentName(row),
        row => this.isDoubtful(row),
      ),
    ),
  );

  /** The attempts the filter lets through. */
  readonly shownRows = computed<readonly CourseIntegrityRow[]>(() => {
    const filter = this.levelFilter();
    return this.rows().filter(row => {
      const level = reviewLevel(row, this.isDoubtful(row));
      if (filter === 'all') return true;
      if (filter === 'doubt') return this.isDoubtful(row);
      return filter === 'review' ? level !== 'normal' : level === filter;
    });
  });

  /** How many attempts each level holds, and how many were too small to be compared. */
  readonly counts = computed(() => {
    const counts = { critical: 0, grave: 0, normal: 0, unmatched: 0, aiDoubt: 0 };
    for (const row of this.rows()) {
      const doubtful = this.isDoubtful(row);
      counts[reviewLevel(row, doubtful)] += 1;
      if (doubtful) counts.aiDoubt += 1;
      if (row.similarityStatus === SIMILARITY_SKIPPED) counts.unmatched += 1;
    }
    return counts;
  });

  readonly columns = computed<GenericTableColumn[]>(() => {
    this.i18n.lang();
    const header = (key: string): string => this.i18n.t(`courses.reviewQueue.columns.${key}`);
    const whole = this.selected() === ALL_CHALLENGES;
    return [
      { key: 'student', header: header('student'), sortable: true },
      ...(whole ? [{ key: 'challenge', header: header('challenge'), sortable: true }] : []),
      { key: 'submittedAt', header: header('submittedAt'), sortable: true },
      { key: 'quality', header: header('quality'), sortable: true, align: 'right' as const },
      { key: 'correction', header: header('correction'), sortable: true },
      { key: 'aiDoubt', header: header('aiDoubt'), sortable: true },
      { key: 'level', header: header('level'), sortable: true },
      { key: 'signals', header: header('signals'), sortable: true, align: 'right' as const },
      {
        key: 'similarity',
        header: header('similarity'),
        sortable: true,
        align: 'right' as const,
      },
      { key: 'status', header: header('status'), sortable: true },
    ];
  });

  readonly actions = computed<GenericTableAction[]>(() => {
    this.i18n.lang();
    return [
      { id: 'open', label: this.i18n.t('courses.reviewQueue.open') },
      { id: 'compare', label: this.i18n.t('courses.reviewQueue.compare') },
    ];
  });

  readonly tableRows = computed<GenericTableRow[]>(() => {
    this.i18n.lang();
    return this.shownRows().map(row => ({
      id: row.attemptId,
      student: this.attemptName(row),
      challenge: this.challengeTitles().get(row.attemptId) ?? '',
      submittedAt: row.submittedAt ? this.regionalFormat.dateTime(new Date(row.submittedAt)) : '',
      quality: row.quality ?? null,
      correction: this.correctionText(row.correctionStatus),
      correctionCode: row.correctionStatus ?? null,
      aiDoubt: this.isDoubtful(row),
      uncalibrated: this.isUncalibrated(row),
      level: reviewRank(reviewLevel(row, this.isDoubtful(row))),
      signals: row.priorityCount,
      similarity: row.maxSimilarity === null ? null : similarityPercent(row.maxSimilarity),
      closest: this.closestText(row),
      status: this.i18n.t(
        row.submitted
          ? 'courses.reviewQueue.status.submitted'
          : 'courses.reviewQueue.status.inProgress',
      ),
    }));
  });

  constructor() {
    effect(() => {
      const cohort = this.cohortId();
      const challenge = this.selected();
      // Reading the whole course waits for the list of its challenges.
      if (challenge === ALL_CHALLENGES) this.options();
      untracked(() => {
        this.reading?.unsubscribe();
        this.attempts.set([]);
        this.failed.set(false);
        this.loading.set(false);
        if (cohort && challenge) {
          this.load();
        }
      });
    });
    this.destroyRef.onDestroy(() => {
      this.reading?.unsubscribe();
      this.doubtReading?.unsubscribe();
    });
  }

  /** Picks a challenge and keeps it in the address, so a reload or a shared link opens the same list. */
  choose(challengeId: string): void {
    this.selected.set(challengeId);
    void this.router.navigate([], {
      relativeTo: this.route,
      queryParams: { challengeId: challengeId || null },
      queryParamsHandling: 'merge',
      replaceUrl: true,
    });
  }

  setLevelFilter(value: string): void {
    this.levelFilter.set(value as LevelFilter);
  }

  /**
   * Reads the board page by page, adding each to the list as it arrives. The whole course reads its practical
   * challenges one after the other.
   */
  load(): void {
    const cohort = this.cohortId();
    const challenge = this.selected();
    if (!cohort || !challenge) return;
    const titles = new Map(this.options().map(option => [option.value, option.label] as const));
    const targets =
      challenge === ALL_CHALLENGES ? this.options().map(option => option.value) : [challenge];
    this.reading?.unsubscribe();
    this.attempts.set([]);
    this.challengeTitles.set(new Map());
    this.loading.set(true);
    this.failed.set(false);
    this.truncated.set(false);
    this.readDoubts(cohort);
    const cursors = new Map<string, string | null>();
    this.reading = from(targets)
      .pipe(
        concatMap(id => this.board.pages(cohort, id, BATCH_SIZE).pipe(map(page => ({ id, page })))),
      )
      .subscribe({
        next: ({ id, page }) => {
          cursors.set(id, page.nextCursor);
          if (this.selected() === challenge) {
            this.attempts.update(rows => [...rows, ...page.attempts]);
            this.challengeTitles.update(known => {
              const next = new Map(known);
              for (const attempt of page.attempts)
                next.set(attempt.attemptId, titles.get(id) ?? '');
              return next;
            });
          }
        },
        error: () => {
          this.failed.set(true);
          this.loading.set(false);
        },
        complete: () => {
          const more = [...cursors.values()].some(cursor => cursor !== null);
          this.truncated.set(more && this.selected() === challenge);
          this.loading.set(false);
        },
      });
  }

  /** Reads the held grades of the course; a failure only drops the mark, never the list. */
  private readDoubts(cohort: string): void {
    this.doubtReading?.unsubscribe();
    this.aiDoubts.set(new Map());
    this.uncalibrated.set(new Set());
    this.doubtsFailed.set(false);
    this.doubtReading = this.review.doubts(cohort).subscribe({
      next: evaluations => {
        const held = new Map<string, AiDoubt>();
        const without = new Set<string>();
        for (const evaluation of evaluations) {
          if (evaluation.ai_doubt && isUnderReview(evaluation.ai_doubt)) {
            held.set(evaluation.attempt_id, evaluation.ai_doubt);
          }
          if (evaluation.uncalibrated === true) without.add(evaluation.attempt_id);
        }
        if (this.cohortId() === cohort) {
          this.aiDoubts.set(held);
          this.uncalibrated.set(without);
        }
      },
      error: () => this.doubtsFailed.set(true),
    });
  }

  /** Whether the AI grade of the attempt of a row was given without a course calibration. */
  isUncalibrated(row: CourseIntegrityRow): boolean {
    return this.uncalibrated().has(row.attemptId);
  }

  /** Whether the AI grade of the attempt of a row is held under review. */
  isDoubtful(row: CourseIntegrityRow): boolean {
    return this.aiDoubts().has(row.attemptId);
  }

  /** The level a table cell stands for. */
  levelOf(rank: unknown): ReviewLevel {
    return REVIEW_LEVELS[Number(rank)] ?? 'normal';
  }

  tone(rank: unknown): 'neutral' | 'gold' | 'danger' {
    return LEVEL_TONES[this.levelOf(rank)];
  }

  /** Opens the delivery of the attempt of a row, keeping the course and the challenge for the way back. */
  open(row: GenericTableRow, tab?: string): void {
    const attemptId = String(row['id']);
    void this.router.navigate(['/challenges/practical/attempts', attemptId, 'review'], {
      queryParams: {
        challengeId: this.challengeOfAttempt(attemptId),
        cohortId: this.cohortId(),
        ...(tab ? { tab } : {}),
      },
    });
  }

  /** Runs the action of a row: its delivery, or the tab of the evidence where its comparison is. */
  act(event: { row: GenericTableRow; action: GenericTableAction }): void {
    this.open(event.row, event.action.id === 'compare' ? 'telemetry' : undefined);
  }

  /** Badge tone of the correction state of a table cell. */
  correctionTone(code: unknown): 'neutral' | 'gold' | 'danger' {
    return CORRECTION_TONES[String(code)] ?? 'neutral';
  }

  /** The challenge an attempt belongs to: the chosen one, or the one it was read from when the course is read. */
  private challengeOfAttempt(attemptId: string): string {
    const selected = this.selected();
    if (selected !== ALL_CHALLENGES) return selected;
    const title = this.challengeTitles().get(attemptId);
    return this.options().find(option => option.label === title)?.value ?? '';
  }

  /** The student of a row with the number of the attempt when the backend says it. */
  private attemptName(row: CourseIntegrityRow): string {
    const name = this.studentName(row);
    return row.attemptOrdinal == null
      ? name
      : this.i18n.t('courses.reviewQueue.attemptOf', { name, number: row.attemptOrdinal });
  }

  /** The state of the last correction in words; a state this screen does not know is shown as it came. */
  private correctionText(status: string | null | undefined): string {
    if (!status) return '';
    const key = `courses.reviewQueue.correction.${status}`;
    return this.i18n.has(key) ? this.i18n.t(key) : status;
  }

  /** The closest submission of a row, with its student and its similarity; or why it was not compared. */
  private closestText(row: CourseIntegrityRow): string {
    if (row.similarityStatus === SIMILARITY_SKIPPED) {
      return this.i18n.t('courses.reviewQueue.notCompared');
    }
    if (row.maxSimilarity === null) return '—';
    const percent = similarityPercent(row.maxSimilarity);
    const closest = row.mostSimilarStudentId
      ? this.studentNames().get(row.mostSimilarStudentId)
      : undefined;
    return closest
      ? this.i18n.t('courses.reviewQueue.closestWith', { name: closest, percent })
      : `${percent} %`;
  }

  private studentName(row: CourseIntegrityRow): string {
    return (
      (row.studentId ? this.studentNames().get(row.studentId) : undefined) ??
      row.studentId ??
      row.attemptId
    );
  }
}
