import {
  ChangeDetectionStrategy,
  Component,
  computed,
  inject,
  input,
  output,
  signal,
} from '@angular/core';
import { rxResource } from '@angular/core/rxjs-interop';

import {
  GenericBadge,
  GenericButton,
  GenericCallout,
  GenericCheckbox,
  GenericInput,
  GenericTextarea,
} from '@2026-p4-fe/ui';

import { RegionalFormatService } from '../../../../../core/format';
import { httpStatusOf } from '../../../../../core/models/problem-details.model';
import { I18nPort, TPipe, translateOr } from '../../../../../core/i18n';
import { failureAnswer } from '../../../../course-calibration/data-access/calibration.models';
import { IdempotencyKeys } from '../../../../course-calibration/data-access/course-calibration-api';
import {
  AiCorrectionOutcome,
  AiCorrectionRequest,
  isUnderReview,
} from '../../../../courses/data-access/ai-grade-review.models';
import { AiGradeReviewService } from '../../../../courses/data-access/ai-grade-review.service';
import { TeacherRuleProposalComponent } from '../../../../course-calibration/ui/teacher-rule-proposal/teacher-rule-proposal.component';
import {
  CorrectionRow,
  canSendCorrection,
  correctedTotal,
  correctionRows,
  reasonProblem,
} from '../../data-access/ai-grade-review.rules';

/** What the teacher did with the held grade; `released` is a grade nobody held any more when the answer came. */
export type AiGradeReviewResult = AiCorrectionOutcome | 'released';

/** Why an answer failed, each with its own sentence. */
export type AiGradeReviewFailure =
  'validation' | 'forbidden' | 'notFound' | 'released' | 'underReview' | 'unavailable';

/** One dimension of one repetition of the evaluator, in words the teacher reads. */
interface RepetitionLine {
  readonly label: string;
  readonly score: number;
}

/** One run of the evaluator over the attempt, as the card shows it. */
interface RepetitionView {
  readonly number: number;
  readonly score: number | null;
  readonly lines: readonly RepetitionLine[];
}

/** What a member of the team said about a dimension. */
interface MemberView {
  readonly level: string | null;
  readonly score: number | null;
  readonly quote: string | null;
}

/** What the evaluator team said about one dimension, and how the arbiter settled it. */
interface TeamView {
  readonly key: string;
  readonly label: string;
  readonly disagreeing: boolean;
  readonly a: MemberView | null;
  readonly b: MemberView | null;
  readonly arbiter: {
    readonly decision: string | null;
    readonly rule: string | null;
    readonly reason: string | null;
  } | null;
}

/**
 * The teacher's answer to a grade the AI doubted: why it doubted (the grade of each repetition, the
 * dimensions in disagreement and, when a team evaluated, what each member and the arbiter said),
 * and two ways to answer: confirm the AI's grade, or correct it dimension by dimension. A correction
 * shows its difference against the AI's grade as it is typed, asks for a reason, and asks to confirm a
 * change of more than 20 points next to the field that changed. There is no "accept all": each
 * answer is one attempt. Nothing shows unless the grade is held under review.
 */
@Component({
  selector: 'app-ai-grade-review-action',
  imports: [
    GenericBadge,
    GenericButton,
    GenericCallout,
    GenericCheckbox,
    GenericInput,
    GenericTextarea,
    TeacherRuleProposalComponent,
    TPipe,
  ],
  templateUrl: './ai-grade-review-action.component.html',
  styleUrl: './ai-grade-review-action.component.css',
  changeDetection: ChangeDetectionStrategy.OnPush,
})
export class AiGradeReviewActionComponent {
  private readonly service = inject(AiGradeReviewService);
  private readonly i18n = inject(I18nPort);
  private readonly regional = inject(RegionalFormatService);
  private readonly keys = new IdempotencyKeys();

  readonly courseId = input.required<string>();
  readonly attemptId = input.required<string>();
  /** Emits what the teacher did, so the page reads the evaluation of the attempt again. */
  readonly resolved = output<AiGradeReviewResult>();

  private readonly read = rxResource({
    params: () => ({ courseId: this.courseId(), attemptId: this.attemptId() }),
    stream: ({ params }) => this.service.evaluation(params.courseId, params.attemptId),
  });

  /** The evaluation of the attempt; null while it is not read, failed, or belongs to another attempt. */
  readonly evaluation = computed(() => {
    const value = this.read.hasValue() ? this.read.value() : undefined;
    return value?.attempt_id === this.attemptId() ? value : null;
  });
  readonly doubt = computed(() => this.evaluation()?.ai_doubt ?? null);
  readonly uncalibrated = computed(() => this.evaluation()?.uncalibrated === true);
  readonly held = computed(() => isUnderReview(this.doubt()));

  /** The answer this component gave, which stays on screen after the evaluation says it is no longer held. */
  readonly result = signal<AiGradeReviewResult | null>(null);
  /** The read of the evaluation failed and nothing else is shown: the teacher must not lose a held grade in silence. */
  readonly readFailed = computed(() => {
    const error = this.read.error();
    // A 404 is an attempt the AI did not grade (a course without AI, or not graded yet): nothing to show.
    return (
      error !== undefined && httpStatusOf(error) !== 404 && !this.held() && this.result() === null
    );
  });
  readonly visible = computed(() => this.held() || this.result() !== null || this.readFailed());

  /** Reads the evaluation again after a failure. */
  retryRead(): void {
    this.read.reload();
  }

  readonly correcting = signal(false);
  readonly sending = signal(false);
  readonly failure = signal<AiGradeReviewFailure | null>(null);
  private readonly typed = signal<Readonly<Record<string, string>>>({});
  private readonly confirmedKeys = signal<ReadonlySet<string>>(new Set());
  readonly reason = signal('');

  private readonly labels = computed(
    () => new Map((this.evaluation()?.dimensions ?? []).map(d => [d.key, d.label] as const)),
  );

  readonly dueText = computed(() => {
    this.i18n.lang();
    const due = this.doubt()?.review_due_at;
    const date = due ? new Date(due) : null;
    return date && !Number.isNaN(date.getTime())
      ? this.i18n.t('practicalReview.aiGradeReview.dueAt', { date: this.regional.dateTime(date) })
      : null;
  });

  readonly aiScore = computed(() => this.evaluation()?.score ?? null);

  readonly disagreeing = computed(() =>
    (this.doubt()?.disagreeing_dimensions ?? []).map(key => this.labelOf(key)),
  );

  readonly repetitions = computed<RepetitionView[]>(() =>
    (this.doubt()?.repetitions ?? []).map((repetition, index) => ({
      number: index + 1,
      score: repetition.score ?? null,
      lines: Object.entries(repetition.dimensions ?? {}).map(([key, score]) => ({
        label: this.labelOf(key),
        score,
      })),
    })),
  );

  /** What the team said, for the dimensions it spoke about; the ones in disagreement first. */
  readonly team = computed<TeamView[]>(() => {
    const team = this.doubt()?.team;
    if (!team) return [];
    const disagreeing = new Set(this.doubt()?.disagreeing_dimensions ?? []);
    return Object.entries(team)
      .map(([key, verdict]) => ({
        key,
        label: this.labelOf(key),
        disagreeing: disagreeing.has(key),
        a: verdict.a ?? null,
        b: verdict.b ?? null,
        arbiter: verdict.arbiter ?? null,
      }))
      .sort((left, right) => Number(right.disagreeing) - Number(left.disagreeing));
  });

  readonly rows = computed<CorrectionRow[]>(() =>
    correctionRows(this.evaluation()?.dimensions ?? [], this.typed()),
  );
  readonly total = computed(() => correctedTotal(this.rows()));
  readonly totalDelta = computed(() => {
    const total = this.total();
    const ai = this.aiScore();
    return total === null || ai === null ? null : total - ai;
  });
  /** The difference of the corrected total against the AI's, signed; null when there is none. */
  readonly totalDeltaText = computed(() => {
    const delta = this.totalDelta();
    return delta === null || delta === 0 ? null : this.signed(delta);
  });
  readonly reasonError = computed(() => {
    const problem = this.reason() === '' ? null : reasonProblem(this.reason());
    return problem === null
      ? ''
      : this.i18n.t(`practicalReview.aiGradeReview.errors.reason.${problem}`);
  });
  readonly canSend = computed(
    () => !this.sending() && canSendCorrection(this.rows(), this.confirmedKeys(), this.reason()),
  );

  /** @param delta points over the AI's score @returns it with its sign, as the teacher reads a difference */
  signed(delta: number): string {
    return delta > 0 ? `+${delta}` : String(delta);
  }

  /** Whether the big change of a dimension was confirmed. */
  isConfirmed(key: string): boolean {
    return this.confirmedKeys().has(key);
  }

  /** The sentence that says what is wrong with the score typed in a dimension. */
  scoreError(row: CorrectionRow): string {
    return row.problem === null
      ? ''
      : this.i18n.t(`practicalReview.aiGradeReview.errors.score.${row.problem}`);
  }

  /** The words of a decision of the arbiter; one this screen does not know reads as unspecified. */
  decisionText(decision: string | null): string {
    if (!decision) return '';
    return translateOr(
      this.i18n,
      `practicalReview.aiGradeReview.team.decisions.${decision}`,
      'common.unknownValue',
    );
  }

  /** The words of the level a member chose (`low`, `medium`, `high`); another reads as unspecified. */
  levelText(level: string | null): string {
    if (!level) return '';
    return translateOr(
      this.i18n,
      `practicalReview.aiGradeReview.team.levels.${level.toLowerCase()}`,
      'common.unknownValue',
    );
  }

  setScore(key: string, text: string): void {
    this.typed.update(typed => ({ ...typed, [key]: text }));
    // A change that was confirmed and then edited asks again.
    this.confirmedKeys.update(keys => {
      const next = new Set(keys);
      next.delete(key);
      return next;
    });
  }

  confirmChange(key: string, checked: boolean): void {
    this.confirmedKeys.update(keys => {
      const next = new Set(keys);
      if (checked) next.add(key);
      else next.delete(key);
      return next;
    });
  }

  startCorrecting(): void {
    if (this.sending()) return;
    this.failure.set(null);
    this.correcting.set(true);
  }

  /** Back to the card; what was typed is kept. */
  cancelCorrecting(): void {
    if (!this.sending()) this.correcting.set(false);
  }

  /** Confirms the AI's grade as it is. */
  confirm(): void {
    this.send('UPHELD', {
      origin: 'LOW_CONFIDENCE',
      outcome: 'UPHELD',
      reason: this.i18n.t('practicalReview.aiGradeReview.confirmReason'),
    });
  }

  /** Sends the grade the teacher corrected, with a reason. */
  sendCorrection(): void {
    const total = this.total();
    if (!this.canSend() || total === null) return;
    const dimensions = Object.fromEntries(this.rows().map(row => [row.key, row.value ?? 0]));
    this.send('CORRECTED', {
      origin: 'LOW_CONFIDENCE',
      outcome: 'CORRECTED',
      score: total,
      dimensions,
      reason: this.reason().trim(),
    });
  }

  private send(outcome: AiCorrectionOutcome, request: AiCorrectionRequest): void {
    if (this.sending()) return;
    this.sending.set(true);
    this.failure.set(null);
    const course = this.courseId();
    const attempt = this.attemptId();
    // The same answer retried after a lost reply carries the same key.
    const intent = `${course}|${attempt}|${JSON.stringify(request)}`;
    this.keys
      .send(intent, key => this.service.correct(course, attempt, request, key))
      .subscribe({
        next: () => {
          this.sending.set(false);
          this.correcting.set(false);
          this.finish(outcome);
        },
        error: (failure: unknown) => {
          this.sending.set(false);
          const kind = failureKind(failure);
          this.failure.set(kind);
          if (kind === 'released') this.finish('released');
        },
      });
  }

  private finish(result: AiGradeReviewResult): void {
    this.result.set(result);
    this.read.reload();
    this.resolved.emit(result);
  }

  private labelOf(key: string): string {
    return this.labels().get(key) ?? key;
  }
}

/**
 * @param failure what a failed answer raised
 * @returns the kind of failure it has a sentence for
 */
function failureKind(failure: unknown): AiGradeReviewFailure {
  const answer = failureAnswer(failure);
  switch (answer?.status) {
    case 400:
    case 422:
      return 'validation';
    case 401:
    case 403:
      return 'forbidden';
    case 404:
      return 'notFound';
    case 409:
      if (answer.body?.['code'] === 'LLM_DOUBT_ALREADY_RELEASED') return 'released';
      return answer.body?.['code'] === 'LLM_GRADE_UNDER_REVIEW' ? 'underReview' : 'unavailable';
    default:
      return 'unavailable';
  }
}
