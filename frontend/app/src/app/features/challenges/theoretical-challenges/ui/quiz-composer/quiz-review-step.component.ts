import { ChangeDetectionStrategy, Component, input, output } from '@angular/core';

import { GenericButton, GenericCallout, GenericSpinner } from '@2026-p4-fe/ui';

import { TPipe } from '../../../../../core/i18n';
import { GradeScale } from '../../data-access/grade-scale';
import { TheoryQuestionViewComponent } from '../theory-question-view/theory-question-view.component';
import { QuizQuestionRow, ReviewDetail } from './quiz-composer.models';

/**
 * Step 3 of the composer: everything the student gets at a glance, each question's detail on
 * demand, and the only save. Presentational: the page owns the quiz, the details and the save.
 */
@Component({
  selector: 'app-quiz-review-step',
  imports: [GenericButton, GenericCallout, GenericSpinner, TheoryQuestionViewComponent, TPipe],
  templateUrl: './quiz-review-step.component.html',
  styleUrl: './quiz-review-step.component.css',
  changeDetection: ChangeDetectionStrategy.OnPush,
})
export class QuizReviewStepComponent {
  readonly rows = input.required<readonly QuizQuestionRow[]>();
  /** How the student moves through the quiz, already translated. */
  readonly navigationLabel = input.required<string>();
  /** The question order the student gets (HU100). */
  readonly randomOrderLabel = input.required<string>();
  /** The sum of the points over the full score, such as `100,00 / 100,00`. */
  readonly scoreLabel = input.required<string>();
  /** The detail of each open question, by its key. */
  readonly details = input.required<ReadonlyMap<string, ReviewDetail>>();
  /** The questions whose detail is open, by key. */
  readonly openDetails = input.required<ReadonlySet<string>>();
  readonly gradeScale = input.required<GradeScale>();
  readonly canSave = input(false);
  readonly submitting = input(false);
  readonly submitError = input<string | null>(null);

  readonly toggleDetail = output<string>();
  /** Tries again to load the detail of a question that failed. */
  readonly retryDetail = output<string>();
  /** "Volver a las preguntas". */
  readonly back = output<void>();
  readonly save = output<void>();
}
