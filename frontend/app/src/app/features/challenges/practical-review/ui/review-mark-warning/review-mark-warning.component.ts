import { ChangeDetectionStrategy, Component, computed, inject, input } from '@angular/core';

import { GenericCallout, GenericDisclosure } from '@2026-p4-fe/ui';

import { I18nPort, TPipe } from '../../../../../core/i18n';
import { MyReviewMark } from '../../../practical-challenges/evidence/data-access/review-marks.models';

/**
 * The warning a student sees when the course marked their attempt.
 *
 * <p>It attributes the decision to the course, never to an automatic detection, and it states
 * that the attempt grade did not change. It shows the professor's written argument, and it
 * never shows which facts the review used: that projection does not leave the server.
 */
@Component({
  selector: 'app-review-mark-warning',
  imports: [GenericCallout, GenericDisclosure, TPipe],
  template: `
    @if (mark(); as current) {
      <generic-callout [tone]="tone()" [title]="'practicalReview.reviewMark.title' | t">
        <p>{{ 'practicalReview.reviewMark.body' | t: { motive: motiveLabel(current.motive) } }}</p>
        <p>{{ 'practicalReview.reviewMark.grade' | t }}</p>
        <generic-disclosure [title]="'practicalReview.reviewMark.rationaleTitle' | t">
          <p class="rationale">{{ current.rationale }}</p>
        </generic-disclosure>
      </generic-callout>
    }
  `,
  styles: `
    :host {
      display: block;
      min-width: 0;
    }
    .rationale {
      margin: 0;
      overflow-wrap: anywhere;
    }
  `,
  changeDetection: ChangeDetectionStrategy.OnPush,
})
export class ReviewMarkWarningComponent {
  private readonly i18n = inject(I18nPort);
  /** Learner-safe projection, loaded by the page for the selected attempt. */
  readonly mark = input<MyReviewMark | null>(null);

  /** A grave mark is a danger callout; a presumption is a warning. */
  readonly tone = computed<'warning' | 'danger'>(() =>
    this.mark()?.severity === 'SERIOUS' ? 'danger' : 'warning',
  );

  /**
   * The localized motive the course recorded.
   * @param motive the motive code
   * @returns the label
   */
  motiveLabel(motive: string): string {
    this.i18n.lang();
    return this.i18n.t(`evidencePanel.review.motive.${motive}`);
  }
}
