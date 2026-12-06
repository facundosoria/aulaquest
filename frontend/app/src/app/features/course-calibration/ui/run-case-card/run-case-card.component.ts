import { ChangeDetectionStrategy, Component, computed, input, output } from '@angular/core';

import { GenericBadge, GenericButton, GenericCard, GenericInput } from '@2026-p4-fe/ui';

import { TPipe } from '../../../../core/i18n';
import {
  DimensionScores,
  parseReferenceScore,
  TranscriptMessage,
} from '../../data-access/calibration.models';
import { ReviewDimension } from '../review-case-card/review-case-card.component';

/** One row of the card: a dimension with the reference score, the model's and the gap. */
interface ScoreRow {
  key: string;
  name: string;
  reference: number | null;
  model: number | null;
  gap: number | null;
}

/**
 * A test case of a finished run: what the teacher scored beside what the model scored, so a wrong
 * reference score can be fixed here. A case the model gave very different scores on is
 * highlighted ("revisalo").
 *
 * The card holds no edits of its own: the page keeps what the teacher typed (`typed`) until the
 * teacher applies them all at once. The card only shows that text, and says what the teacher
 * asked for (open or close the editor, type a score, "Aceptar las del modelo", "Reintentar").
 */
@Component({
  selector: 'app-run-case-card',
  imports: [GenericBadge, GenericButton, GenericCard, GenericInput, TPipe],
  templateUrl: './run-case-card.component.html',
  styleUrl: './run-case-card.component.css',
  changeDetection: ChangeDetectionStrategy.OnPush,
})
export class RunCaseCardComponent {
  /** Position of the case in the Golden Set, from 1. */
  readonly number = input.required<number>();
  readonly dimensions = input.required<readonly ReviewDimension[]>();
  readonly transcript = input<readonly TranscriptMessage[]>([]);
  readonly reference = input.required<DimensionScores>();
  /** What the model scored; empty when the case has no output (it failed). */
  readonly model = input<DimensionScores>({});
  /** The model gave very different scores across its repetitions. */
  readonly unstable = input(false);
  /** The teacher may fix scores (not read-only, active cohort). */
  readonly canWrite = input(false);
  /** An action of the page is running: nothing else is sent meanwhile. */
  readonly busy = input(false);
  /** The editor of this case is open. */
  readonly editing = input(false);
  /** What the teacher typed, per dimension, as the field shows it (the page keeps it). */
  readonly typed = input<Readonly<Record<string, string>>>({});

  readonly startEdit = output<void>();
  readonly cancelEdit = output<void>();
  readonly typeScore = output<{ key: string; value: string }>();
  readonly acceptModel = output<void>();
  readonly retry = output<void>();

  readonly hasModel = computed(() => Object.keys(this.model()).length > 0);
  /** Only a case that failed or came out unstable can be evaluated again (the server says 409). */
  readonly retriable = computed(() => this.unstable() || !this.hasModel());

  readonly rows = computed<ScoreRow[]>(() =>
    this.dimensions().map(dimension => {
      const reference = this.reference()[dimension.key] ?? null;
      const model = this.model()[dimension.key] ?? null;
      return {
        key: dimension.key,
        name: dimension.name,
        reference,
        model,
        gap: reference !== null && model !== null ? Math.abs(reference - model) : null,
      };
    }),
  );

  /** @returns the text in the field of a dimension: what was typed, or the saved score */
  textOf(key: string): string {
    return this.typed()[key] ?? String(this.reference()[key] ?? '');
  }

  /** @returns whether what is typed for the dimension is not a whole score from 0 to 100 */
  invalid(key: string): boolean {
    return parseReferenceScore(this.textOf(key)) === null;
  }
}
