import {
  ChangeDetectionStrategy,
  Component,
  computed,
  input,
  linkedSignal,
  model,
  output,
} from '@angular/core';

import { GenericButton, GenericInput, GenericModal, GenericTextarea } from '@2026-p4-fe/ui';

import { OverlayFocusDirective } from '../../../../core/a11y/overlay-focus.directive';
import { TPipe } from '../../../../core/i18n';
import {
  Dimension,
  MAX_REFERENCE_SCORE,
  MIN_REFERENCE_SCORE,
  parseReferenceScore,
  RubricAnchors,
  ScoreCorrection,
  TranscriptMessage,
} from '../../data-access/calibration.models';

/** The result a teacher reviews: one case and dimension of a finished run. */
export interface ScoreReviewTarget {
  case_id: string;
  case_number: number;
  dimension: Dimension;
  dimension_label: string;
  human_score: number;
  model_score: number;
  /** The correction already waiting for this case and dimension, to review it again. */
  pending?: { to: number; reason: string } | null;
}

/** A reason shorter than this does not explain a change to a reference score. */
export const MIN_REASON_LENGTH = 10;

/**
 * Lets the teacher change the human reference score of one case and dimension after a run, with
 * the conversation and the rubric anchors at hand. The change is only collected here: the page
 * publishes every correction together as the next version of the Golden Set. A correction already
 * waiting opens with its score and reason; setting the original score back drops it.
 */
@Component({
  selector: 'app-score-review-modal',
  imports: [
    GenericButton,
    GenericInput,
    GenericModal,
    GenericTextarea,
    OverlayFocusDirective,
    TPipe,
  ],
  templateUrl: './score-review-modal.component.html',
  styleUrl: './score-review-modal.component.css',
  changeDetection: ChangeDetectionStrategy.OnPush,
})
export class ScoreReviewModalComponent {
  readonly open = model(false);
  readonly target = input.required<ScoreReviewTarget>();
  /** The case's conversation; empty while it loads or when it could not be read. */
  readonly transcript = input<readonly TranscriptMessage[]>([]);
  /** The rubric anchors of the dimension, or null when they could not be read. */
  readonly anchors = input<RubricAnchors | null>(null);
  readonly confirmed = output<ScoreCorrection>();

  readonly minReason = MIN_REASON_LENGTH;
  readonly minScore = MIN_REFERENCE_SCORE;
  readonly maxScore = MAX_REFERENCE_SCORE;
  /** Starts at the pending correction's score, or at the current reference score. */
  readonly score = linkedSignal(() =>
    String(this.target().pending?.to ?? this.target().human_score),
  );
  /** Starts at the pending correction's reason, or empty. */
  readonly reason = linkedSignal({
    source: this.target,
    computation: target => target.pending?.reason ?? '',
  });

  /** The new score when it is a whole number within the reference scale, else null. */
  readonly parsedScore = computed(() => parseReferenceScore(this.score()));
  readonly scoreInvalid = computed(() => this.parsedScore() === null);
  readonly unchanged = computed(() => this.parsedScore() === this.target().human_score);
  /** The original score again on a pending correction: confirming drops that correction. */
  readonly dropsPending = computed(() => this.unchanged() && !!this.target().pending);
  readonly reasonShort = computed(() => this.reason().trim().length < MIN_REASON_LENGTH);
  readonly canConfirm = computed(
    () => !this.scoreInvalid() && (this.unchanged() ? this.dropsPending() : !this.reasonShort()),
  );
  /** The anchor levels that have a behavior, from low to high. */
  readonly levels = computed(() => {
    const anchors = this.anchors();
    if (!anchors) {
      return [];
    }
    return (['low', 'medium', 'high'] as const)
      .map(level => ({ level, anchor: anchors[level] }))
      .filter(item => !!item.anchor?.behavior);
  });

  cancel(): void {
    this.open.set(false);
  }

  confirm(): void {
    const to = this.parsedScore();
    if (!this.canConfirm() || to === null) {
      return;
    }
    const target = this.target();
    this.confirmed.emit({
      case_id: target.case_id,
      dimension: target.dimension,
      from: target.human_score,
      to,
      reason: this.reason().trim(),
    });
    this.open.set(false);
  }
}
