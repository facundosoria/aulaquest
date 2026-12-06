import { ChangeDetectionStrategy, Component, computed, inject, input } from '@angular/core';

import { I18nPort, TPipe } from '../../../../../core/i18n';

import { AiEvaluation, AiEvaluationDimension } from '../../data-access/ai-evaluation.models';
import { BreakdownRow, ResultBreakdown } from '../../data-access/attempt-feedback.rules';
import { humanizeCriterionId } from '../../data-access/breakdown-row-name';
import { ResultBreakdownComponent } from '../result-breakdown/result-breakdown.component';

/** Criteria of the AI-use rubric that the dictionary names; any other is said in words. */
const KNOWN_DIMENSIONS: ReadonlySet<string> = new Set([
  'clarity',
  'autonomy',
  'compliance',
  'efficiency',
  'progression',
]);

/** Reasons the dictionary names; any other is said without one. */
const NOT_EVALUATED_REASONS: ReadonlySet<string> = new Set([
  'NO_CHAT',
  'NO_USABLE_TUTOR_RESPONSE',
  'AI_NOT_ALLOWED',
  'EVALUATION_FAILED',
  'EVALUATION_TIMED_OUT',
]);

/** Displays published criterion explanations without reconstructing the evaluator's reasoning. */
@Component({
  selector: 'app-ai-evaluation',
  imports: [ResultBreakdownComponent, TPipe],
  templateUrl: './ai-evaluation.component.html',
  styleUrl: './ai-evaluation.component.css',
  changeDetection: ChangeDetectionStrategy.OnPush,
})
export class AiEvaluationComponent {
  private readonly i18n = inject(I18nPort);
  readonly evaluation = input.required<AiEvaluation>();
  /** The teacher reads it: a held grade is said to be waiting for them, not for "your teacher". */
  readonly staffView = input(false);

  /**
   * What the evaluation holds: `done` when it has a score, `notEvaluated` when the attempt was left out
   * (with the reason it gives), `pending` while it is still being evaluated and `underReview` while the
   * grade is held for the teacher, with no number. A backend that does not send
   * the status has only evaluations that exist.
   */
  readonly state = computed<'done' | 'notEvaluated' | 'pending' | 'underReview'>(() => {
    const { status, reviewState } = this.evaluation();
    if (reviewState === 'UNDER_REVIEW' || status === 'UNDER_REVIEW') return 'underReview';
    if (status === undefined || status === null || status === 'DONE') return 'done';
    return status === 'NOT_EVALUATED' ? 'notEvaluated' : 'pending';
  });

  /** The sentence that says why there is no evaluation, in the language of the screen. */
  readonly notEvaluatedText = computed(() => {
    this.i18n.lang();
    const reason = this.evaluation().notEvaluatedReason;
    return reason && NOT_EVALUATED_REASONS.has(reason)
      ? this.i18n.t('practicalReview.aiEvaluation.notEvaluated.withReason', {
          reason: this.i18n.t(`practicalReview.aiEvaluation.notEvaluated.reasons.${reason}`),
        })
      : this.i18n.t('practicalReview.aiEvaluation.notEvaluated.generic');
  });

  /**
   * The criteria as the table of the result shows them, so the student reads the evaluation of the
   * AI use the same way as the correction of the code. A criterion is named in the language of the
   * screen: a name the evaluator wrote is kept, and a bare key (`clarity`, which is what it sends
   * when it has no name) goes through the dictionary or is said in words.
   */
  readonly breakdown = computed<ResultBreakdown>(() => {
    this.i18n.lang();
    const evaluation = this.evaluation();
    return {
      kind: 'criteria',
      rows: evaluation.dimensions.map(dimension => this.rowOf(dimension)),
      total: evaluation.score ?? 0,
      passingThreshold: null,
      thresholdInclusive: false,
      minimumsMet: null,
    };
  });

  private rowOf(dimension: AiEvaluationDimension): BreakdownRow {
    return {
      id: dimension.key,
      dimension: null,
      label: this.nameOf(dimension),
      description: null,
      grader: null,
      measuredBy: null,
      state: 'graded',
      weight: typeof dimension.weight === 'number' ? dimension.weight : null,
      configuredWeight: null,
      score: dimension.score,
      contribution:
        typeof dimension.weight === 'number' ? (dimension.score * dimension.weight) / 100 : null,
      minimum: null,
      belowMinimum: false,
      cappedByCorrectness: false,
      testsPassed: null,
      testsTotal: null,
      failedCases: [],
      suites: [],
      components: [],
      avgExecutionTimeMs: null,
      avgRamKb: null,
      timedOutCount: null,
      summaries: [],
      feedback: dimension.justification?.trim() ? dimension.justification : null,
      scoringGuidance: null,
      feedbackLanguage: null,
      findings: [],
      styleChecks: null,
    };
  }

  private nameOf(dimension: AiEvaluationDimension): string {
    if (dimension.label.trim() !== '' && dimension.label !== dimension.key) return dimension.label;
    // Institutional labels are an opt-in: only an absent kind (old backends do not send the field)
    // or exactly DEFAULT_INSTITUTIONAL may use them. Any other value (MODULAR_CUSTOM, a future
    // kind, other casing, empty) has free keys, and one colliding with an institutional name
    // must not borrow the institutional translation.
    const kind = this.evaluation().rubricKind;
    const institutional = kind == null || kind === 'DEFAULT_INSTITUTIONAL';
    return institutional && KNOWN_DIMENSIONS.has(dimension.key)
      ? this.i18n.t(`practicalReview.aiEvaluation.dimensions.${dimension.key}`)
      : humanizeCriterionId(dimension.key);
  }
}
