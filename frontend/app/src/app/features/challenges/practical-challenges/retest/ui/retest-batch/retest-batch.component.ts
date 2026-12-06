import { ChangeDetectionStrategy, Component, computed, inject, input, output } from '@angular/core';

import {
  GenericBadge,
  GenericButton,
  GenericCallout,
  GenericCheckbox,
  GenericProgress,
  GenericStat,
  GenericStatusLabel,
  GenericStepper,
  GenericTable,
  GenericTableCell,
  type GenericStep,
  type GenericTableColumn,
  type GenericTableRow,
} from '@2026-p4-fe/ui';

import { RegionalFormatService } from '../../../../../../core/format';
import { I18nPort, TPipe } from '../../../../../../core/i18n';
import { PAGE_SIZE, PAGE_SIZE_OPTIONS, persistedPageSize } from '../../../../../../core/pagination';
import {
  RetestBatch,
  RetestBatchPhase,
  RetestChange,
  RetestItem,
  RetestItemStage,
  canConfirm,
  canRetry,
  phaseOf,
  progressOf,
  stageOf,
} from '../../data-access/challenge-retest.models';
import { RetestAttempt, RetestStudent, attemptOf } from '../../data-access/challenge-retest.view';

/** Badge tone of each way a grade can move. */
const CHANGE_TONES: Readonly<Record<RetestChange, 'success' | 'danger' | 'neutral' | 'primary'>> = {
  UP: 'success',
  DOWN: 'danger',
  SAME: 'neutral',
  NEW: 'primary',
  UNKNOWN: 'neutral',
};

/** Tone of the status of an attempt, by where it stands. */
type StatusTone = 'neutral' | 'info' | 'success' | 'warning' | 'danger';

/** Tone of each stage of an attempt that the confirmation has not decided yet. */
const STAGE_TONES: Readonly<Record<RetestItemStage, StatusTone>> = {
  WAITING: 'neutral',
  RUNNING: 'info',
  AWAITING_AI: 'warning',
  READY: 'success',
  FIRST_GRADED: 'success',
  FAILED: 'danger',
  SKIPPED: 'neutral',
  SETTLED: 'neutral',
};

/** Tone of an attempt the confirmation already decided, by its final status. */
const SETTLED_TONES: Readonly<Partial<Record<string, StatusTone>>> = {
  APPLIED: 'success',
  UNCHANGED: 'neutral',
  EXCLUDED: 'neutral',
  SUPERSEDED: 'warning',
  CONFLICT: 'danger',
  GRADED: 'success',
};

/** Tone of the status line of the whole batch, by its phase. */
const PHASE_TONES: Readonly<Record<RetestBatchPhase, 'info' | 'success' | 'warning'>> = {
  RUNNING: 'info',
  AI_RUNNING: 'info',
  AWAITING_AI: 'warning',
  READY: 'success',
  CONFIRMED: 'success',
};

/**
 * What a retest batch decided so far: the summary the professor decides on, the attempts with their previous and
 * proposed grade, and the confirmation. The AI scores by itself where it is needed: nothing waits for an authorization.
 *
 * Presentational: it shows the batch and reports what the professor does. Nothing is applied from here; the page
 * owns the calls and the confirmation modal.
 */
@Component({
  selector: 'tpi-retest-batch',
  changeDetection: ChangeDetectionStrategy.OnPush,
  imports: [
    GenericBadge,
    GenericButton,
    GenericCallout,
    GenericCheckbox,
    GenericProgress,
    GenericStat,
    GenericStatusLabel,
    GenericStepper,
    GenericTable,
    GenericTableCell,
    TPipe,
  ],
  template: `
    <!-- A confirmed batch has nothing left to follow: the page says once what the confirmation did. -->
    @if (phase() !== 'CONFIRMED') {
      <div class="retest-batch__status">
        <generic-stepper [steps]="steps()" [currentIndex]="stepIndex()" [readonly]="true" />
        <generic-status-label
          [label]="phaseLabel()"
          [tone]="phaseTone()"
          [detail]="phaseDetail()"
        />
        @if (showProgress()) {
          <generic-progress
            [value]="progress().done"
            [max]="progress().total"
            [label]="'challengeRetest.batch.progress.label' | t"
            [valueText]="progressText()"
            [showValue]="true"
          />
        }
        @if (pollFailed()) {
          <generic-callout tone="warning">
            {{ 'challengeRetest.batch.updateFailed' | t }}
          </generic-callout>
        } @else if (updatedText()) {
          <p class="retest-batch__updated">{{ updatedText() }}</p>
        }
      </div>
    }

    @if (summary(); as counts) {
      <div
        class="retest-batch__stats"
        role="group"
        [attr.aria-label]="'challengeRetest.batch.heading' | t"
      >
        <generic-stat [label]="'challengeRetest.batch.summary.total' | t" [value]="counts.total" />
        <generic-stat
          [label]="'challengeRetest.batch.summary.rising' | t"
          [value]="counts.rising"
          tone="success"
        />
        <generic-stat
          [label]="'challengeRetest.batch.summary.falling' | t"
          [value]="counts.falling"
          tone="danger"
        />
        <generic-stat
          [label]="'challengeRetest.batch.summary.unchanged' | t"
          [value]="counts.unchanged"
        />
        @if (counts.noLongerCompiling > 0) {
          <generic-stat
            [label]="'challengeRetest.batch.summary.noLongerCompiling' | t"
            [value]="counts.noLongerCompiling"
            tone="danger"
          />
        }
        @if (counts.firstGraded > 0) {
          <generic-stat
            [label]="'challengeRetest.batch.summary.firstGraded' | t"
            [value]="counts.firstGraded"
            tone="primary"
          />
        }
        <generic-stat
          [label]="'challengeRetest.batch.summary.failed' | t"
          [value]="counts.failed"
        />
        <generic-stat
          [label]="'challengeRetest.batch.summary.skipped' | t"
          [value]="counts.skipped"
        />
      </div>
    }

    <generic-table
      [columns]="columns()"
      [rows]="rows()"
      rowKey="id"
      [(pageSize)]="pageSize"
      [pageSizeOptions]="pageSizeOptions"
      allowCustomPageSize
      [caption]="'challengeRetest.batch.heading' | t"
      [emptyMessage]="'challengeRetest.candidates.empty' | t"
    >
      <ng-template genericTableCell="student" let-row>
        <span>{{ row['student'] }}</span>
        @if (row['studentNumber']) {
          <span class="retest-batch__detail">
            {{ 'challengeRetest.candidates.studentNumber' | t: { number: row['studentNumber'] } }}
          </span>
        }
      </ng-template>
      <ng-template genericTableCell="attempt" let-row>
        @if (row['attempt']) {
          <span>{{ row['attempt'] }}</span>
        }
        @if (row['submitted']) {
          <span class="retest-batch__detail">{{ row['submitted'] }}</span>
        }
        @if (row['countsForGrade']) {
          <generic-badge tone="primary">
            {{ 'challengeRetest.attempt.countsForGrade' | t }}
          </generic-badge>
        }
      </ng-template>
      <ng-template genericTableCell="change" let-row>
        <generic-badge [tone]="tone(row['change'] + '')">
          {{ 'challengeRetest.batch.change.' + row['change'] | t }}
        </generic-badge>
      </ng-template>
      <ng-template genericTableCell="status" let-row>
        <generic-status-label
          [label]="row['stageLabel'] + ''"
          [tone]="row['stageTone']"
          [detail]="row['stageDetail'] + ''"
        />
        @if (row['detail']) {
          <span class="retest-batch__detail">{{ row['detail'] }}</span>
        }
        @if (row['retryable']) {
          <generic-button
            variant="ghost"
            size="sm"
            [disabled]="retryingId() === row['id']"
            [ariaLabel]="row['retryLabel'] + ''"
            (click)="retry.emit(row['id'] + '')"
          >
            {{ 'challengeRetest.batch.retry' | t }}
          </generic-button>
        }
      </ng-template>
      <ng-template genericTableCell="exclude" let-row>
        @if (row['excludable']) {
          <generic-checkbox
            [label]="'challengeRetest.batch.column.exclude' | t"
            [description]="row['excludeContext'] + ''"
            [checked]="excludedIds().has(row['id'] + '')"
            (checkedChange)="toggleExclusion(row['id'] + '', $event)"
          />
        }
      </ng-template>
    </generic-table>

    @if (confirmable()) {
      <generic-button variant="primary" [disabled]="confirming()" (click)="confirm.emit()">
        {{ 'challengeRetest.confirm.button' | t }}
      </generic-button>
    }
  `,
  styles: `
    .retest-batch__stats {
      display: grid;
      grid-template-columns: repeat(auto-fit, minmax(10rem, 1fr));
      gap: var(--tpi-space-3, 0.75rem);
      margin-block: var(--tpi-space-4, 1rem);
    }

    .retest-batch__status {
      display: grid;
      gap: var(--tpi-space-3, 0.75rem);
      margin-block: var(--tpi-space-4, 1rem);
    }

    .retest-batch__updated {
      margin: 0;
      color: var(--text-muted);
      font-size: var(--fs-small);
    }

    .retest-batch__detail {
      display: block;
      margin-block-start: var(--tpi-space-1, 0.25rem);
      color: var(--text-muted);
      font-size: var(--fs-small);
    }
  `,
})
export class RetestBatchComponent {
  protected readonly pageSize = persistedPageSize(PAGE_SIZE.dense);
  protected readonly pageSizeOptions = PAGE_SIZE_OPTIONS.dense;

  private readonly i18n = inject(I18nPort);
  private readonly format = inject(RegionalFormatService);

  /** The batch with its summary and attempts. */
  readonly batch = input.required<RetestBatch>();

  /** Name and legajo of each attempt, by attempt identifier. */
  readonly students = input<ReadonlyMap<string, RetestStudent>>(new Map());

  /** Which attempt of its student each row is, by attempt identifier. */
  readonly attempts = input<ReadonlyMap<string, RetestAttempt>>(new Map());

  /** The attempts the professor leaves out of the confirmation. */
  readonly excludedIds = input<ReadonlySet<string>>(new Set<string>());

  /** Whether the batch is being confirmed. */
  readonly confirming = input(false);

  /** The attempt whose retry is in flight, if any. */
  readonly retryingId = input<string | null>(null);

  /** When the page last read the batch, to say how fresh what the professor sees is. */
  readonly lastReadAt = input<Date | null>(null);

  /** Whether the last read failed; the page keeps trying and the batch shown is the last one read. */
  readonly pollFailed = input(false);

  /** The professor sends a failed attempt back to the queue. */
  readonly retry = output<string>();

  /** The professor asks to confirm the batch. */
  readonly confirm = output<void>();

  /** The professor changes the attempts left out. */
  readonly excludedChange = output<ReadonlySet<string>>();

  protected readonly summary = computed(() => this.batch().summary);
  protected readonly phase = computed(() => phaseOf(this.batch()));
  protected readonly progress = computed(() => progressOf(this.batch()));
  protected readonly confirmable = computed(() => canConfirm(this.batch()));

  /**
   * Whether the AI evaluator takes part in this batch, which adds its own step: only when some attempt needs it
   * (the system decides that, there is no switch).
   */
  private readonly withAi = computed(
    () =>
      (this.summary()?.awaitingAi ?? 0) > 0 ||
      (this.summary()?.aiCalls ?? 0) > 0 ||
      (this.batch().items ?? []).some(item => item.aiState != null),
  );

  /** The steps of a batch, in the order the professor lives them. */
  protected readonly steps = computed<GenericStep[]>(() => {
    this.i18n.lang();
    const steps: GenericStep[] = [
      { id: 'requested', label: this.i18n.t('challengeRetest.batch.steps.requested') },
      { id: 'running', label: this.i18n.t('challengeRetest.batch.steps.running') },
    ];
    if (this.withAi()) {
      steps.push({ id: 'ai', label: this.i18n.t('challengeRetest.batch.steps.ai') });
    }
    steps.push(
      { id: 'review', label: this.i18n.t('challengeRetest.batch.steps.review') },
      { id: 'applied', label: this.i18n.t('challengeRetest.batch.steps.applied') },
    );
    return steps;
  });

  /** The active step, from the phase of the batch. */
  protected readonly stepIndex = computed(() => {
    const ids = this.steps().map(step => step.id);
    switch (this.phase()) {
      case 'RUNNING':
        return ids.indexOf('running');
      case 'AWAITING_AI':
      case 'AI_RUNNING':
        return Math.max(ids.indexOf('ai'), ids.indexOf('running'));
      case 'READY':
        return ids.indexOf('review');
      case 'CONFIRMED':
        return ids.indexOf('applied');
    }
  });

  protected readonly phaseTone = computed(() => PHASE_TONES[this.phase()]);

  /** Where the batch stands, in a few words. */
  protected readonly phaseLabel = computed(() => {
    this.i18n.lang();
    return this.i18n.t(`challengeRetest.batch.phase.${this.phase()}.label`);
  });

  /** What it means for the professor and what comes next. */
  protected readonly phaseDetail = computed(() => {
    this.i18n.lang();
    const phase = this.phase();
    const { done, total } = this.progress();
    if (phase === 'READY' && (this.summary()?.ready ?? 0) === 0) {
      return this.i18n.t('challengeRetest.batch.phase.READY.nothing');
    }
    if (phase === 'CONFIRMED') {
      const confirmedAt = this.batch().confirmedAt;
      return confirmedAt == null
        ? ''
        : this.i18n.t('challengeRetest.batch.confirmedBy', {
            date: this.format.dateTime(confirmedAt),
          });
    }
    return this.i18n.t(`challengeRetest.batch.phase.${phase}.detail`, { done, total });
  });

  /** The bar is shown while the attempts run, once the backend counted them. */
  protected readonly showProgress = computed(
    () => this.phase() === 'RUNNING' && this.progress().total > 0,
  );

  protected readonly progressText = computed(() => {
    this.i18n.lang();
    const { done, total } = this.progress();
    return this.i18n.t('challengeRetest.batch.progress.value', { done, total });
  });

  /** How fresh the batch on screen is, and whether it keeps refreshing by itself. */
  protected readonly updatedText = computed(() => {
    this.i18n.lang();
    const readAt = this.lastReadAt();
    if (readAt === null) {
      return '';
    }
    const time = this.format.timeWithSeconds(readAt);
    return this.phase() === 'CONFIRMED'
      ? this.i18n.t('challengeRetest.batch.updatedAt', { time })
      : this.i18n.t('challengeRetest.batch.updatedLive', { time });
  });

  protected readonly columns = computed<GenericTableColumn[]>(() => {
    const columns: GenericTableColumn[] = [
      {
        key: 'student',
        header: this.i18n.t('challengeRetest.batch.column.student'),
        sortable: true,
      },
      { key: 'attempt', header: this.i18n.t('challengeRetest.batch.column.attempt') },
      {
        key: 'previous',
        header: this.i18n.t('challengeRetest.batch.column.previous'),
        align: 'right',
      },
      {
        key: 'proposed',
        header: this.i18n.t('challengeRetest.batch.column.proposed'),
        align: 'right',
      },
      { key: 'change', header: this.i18n.t('challengeRetest.batch.column.change') },
      { key: 'status', header: this.i18n.t('challengeRetest.batch.column.status') },
    ];
    if (this.batch().confirmedAt == null) {
      columns.push({ key: 'exclude', header: this.i18n.t('challengeRetest.batch.column.exclude') });
    }
    return columns;
  });

  protected readonly rows = computed<GenericTableRow[]>(() => {
    const directory = this.attempts();
    return (this.batch().items ?? []).map(item => {
      const student = this.students().get(item.attemptId);
      const attempt = attemptOf(directory, item);
      const studentName = student?.name ?? this.i18n.t('challengeRetest.candidates.unknownStudent');
      const attemptLabel = this.attemptText(attempt);
      const excludeContext = attemptLabel ? `${studentName} · ${attemptLabel}` : studentName;
      return {
        id: item.attemptId,
        student: studentName,
        studentNumber: student?.studentNumber ?? null,
        attempt: attemptLabel,
        submitted: attempt.submittedAt
          ? this.i18n.t('challengeRetest.attempt.submitted', {
              date: this.format.date(attempt.submittedAt),
            })
          : null,
        countsForGrade: attempt.countsForGrade === true,
        excludeContext,
        retryLabel: attemptLabel
          ? this.i18n.t('challengeRetest.batch.retryOneAttempt', {
              student: studentName,
              attempt: attemptLabel,
            })
          : this.i18n.t('challengeRetest.batch.retryOne', { student: studentName }),
        previous: item.previousQuality == null ? '—' : item.previousQuality.toFixed(2),
        proposed:
          item.proposedQuality == null
            ? this.pendingGradeText(item)
            : item.proposedQuality.toFixed(2),
        change: item.change,
        stageLabel: this.stageLabel(item),
        stageTone: this.stageTone(item),
        stageDetail: item.reasonCode
          ? this.i18n.t('challengeRetest.skipReason.' + item.reasonCode)
          : '',
        detail: item.failureDetail,
        retryable: this.batch().confirmedAt == null && canRetry(item),
        excludable: this.batch().confirmedAt == null && item.proposedQuality != null,
      };
    });
  });

  /**
   * Where an attempt stands, in words: the stage while the batch decides it, the final status once confirmed.
   * @param item the attempt of the batch
   * @returns the translated label
   */
  private stageLabel(item: RetestItem): string {
    const stage = stageOf(item);
    if (stage === 'SETTLED' || item.status === 'GRADED') {
      return this.i18n.t('challengeRetest.batch.status.' + item.status);
    }
    if (stage === 'RUNNING') {
      if (item.aiState === 'RUNNING') {
        return this.i18n.t('challengeRetest.batch.stage.AI_RUNNING');
      }
      if (item.gradingKind === 'FIRST') {
        return this.i18n.t('challengeRetest.batch.stage.FIRST_RUNNING');
      }
    }
    return this.i18n.t('challengeRetest.batch.stage.' + stage);
  }

  /**
   * Tone of where an attempt stands.
   * @param item the attempt of the batch
   * @returns the tone, which never relies on color alone because the label says the word
   */
  private stageTone(item: RetestItem): StatusTone {
    const stage = stageOf(item);
    if (stage === 'SETTLED' || item.status === 'GRADED') {
      return SETTLED_TONES[item.status] ?? 'neutral';
    }
    return STAGE_TONES[stage];
  }

  /**
   * What the new-grade column says while an attempt has none: that it is coming, that it waits for the AI, or
   * that there is none.
   * @param item the attempt of the batch
   * @returns the translated text
   */
  private pendingGradeText(item: RetestItem): string {
    const stage = stageOf(item);
    if (stage === 'WAITING' || stage === 'RUNNING') {
      return this.i18n.t('challengeRetest.batch.pendingGrade');
    }
    if (stage === 'AWAITING_AI') {
      return this.i18n.t('challengeRetest.batch.awaitingAiGrade');
    }
    return this.i18n.t('challengeRetest.batch.noNewGrade');
  }

  /**
   * Badge tone of the way a grade moves.
   * @param change how the grade would move
   * @returns the tone, which never relies on color alone because the badge also says the word
   */
  protected tone(change: string): 'success' | 'danger' | 'neutral' | 'primary' {
    return CHANGE_TONES[change as RetestChange] ?? 'neutral';
  }

  /**
   * Names the attempt inside its student's submissions, or nothing when the backend did not send its ordinal.
   * @param attempt the attempt label
   * @returns "Intento 2 de 2", "Intento 2" or an empty text
   */
  private attemptText(attempt: RetestAttempt): string {
    if (attempt.ordinal === null) {
      return '';
    }
    return attempt.total === null
      ? this.i18n.t('challengeRetest.attempt.ordinal', { ordinal: attempt.ordinal })
      : this.i18n.t('challengeRetest.attempt.ordinalOf', {
          ordinal: attempt.ordinal,
          total: attempt.total,
        });
  }

  /**
   * Adds or removes an attempt from the ones left out.
   * @param attemptId the attempt
   * @param excluded whether it is left out now
   */
  protected toggleExclusion(attemptId: string, excluded: boolean): void {
    const next = new Set(this.excludedIds());
    if (excluded) {
      next.add(attemptId);
    } else {
      next.delete(attemptId);
    }
    this.excludedChange.emit(next);
  }
}
