import {
  ChangeDetectionStrategy,
  Component,
  DestroyRef,
  computed,
  effect,
  inject,
  input,
  signal,
  untracked,
} from '@angular/core';
import { takeUntilDestroyed } from '@angular/core/rxjs-interop';

import { GenericCallout } from '@2026-p4-fe/ui';

import { RegionalFormatService } from '../../../../../../core/format';
import { TPipe } from '../../../../../../core/i18n';
import { GradeReview } from '../../data-access/challenge-retest.models';
import { ChallengeRetestService } from '../../data-access/challenge-retest.service';

/**
 * Tells a student that the grade of an attempt was revised because the professor corrected the tests or the rubric
 * of the challenge, so nobody is left wondering why a grade moved.
 *
 * It says that the revision happened, when, why and how many times; never who made it, the reason the professor
 * wrote or the previous grade, because the backend does not send them. It also says the submission did not change
 * and that the history keeps the previous grade. It shows nothing while it reads, when the grade was never revised
 * and when the read fails, so it never gets in the way of the attempt.
 */
@Component({
  selector: 'tpi-grade-review-notice',
  changeDetection: ChangeDetectionStrategy.OnPush,
  imports: [GenericCallout, TPipe],
  template: `
    @if (review(); as current) {
      <generic-callout tone="info" [title]="'challengeRetest.gradeReview.title' | t">
        <p>{{ reasonKey() | t: { date: date() } }}</p>
        @if (current.reviewCount > 1) {
          <p>{{ 'challengeRetest.gradeReview.times' | t: { count: current.reviewCount } }}</p>
        }
        <p>{{ 'challengeRetest.gradeReview.keepsHistory' | t }}</p>
      </generic-callout>
    }
  `,
})
export class GradeReviewNoticeComponent {
  private readonly service = inject(ChallengeRetestService);
  private readonly regionalFormat = inject(RegionalFormatService);
  private readonly destroyRef = inject(DestroyRef);

  /** The attempt whose grade may have been revised. */
  readonly attemptId = input<string | undefined>();

  /** The revision, only when it happened. */
  protected readonly review = signal<GradeReview | null>(null);

  /** The text that says why the grade was revised. */
  protected readonly reasonKey = computed(() =>
    this.review()?.reasonKind === 'RUBRIC_CHANGED'
      ? 'challengeRetest.gradeReview.rubricChanged'
      : 'challengeRetest.gradeReview.testsChanged',
  );

  /** The day of the latest revision, with the date pattern and zone of the system settings. */
  protected readonly date = computed(() => {
    const at = this.review()?.reviewedAt;
    return at ? this.regionalFormat.date(at) : '';
  });

  constructor() {
    effect(() => {
      const id = this.attemptId();
      untracked(() => this.read(id));
    });
  }

  private read(id: string | undefined): void {
    this.review.set(null);
    if (!id) {
      return;
    }
    this.service
      .gradeReview(id)
      .pipe(takeUntilDestroyed(this.destroyRef))
      .subscribe({
        next: response => this.review.set(response.reviewed ? response : null),
        error: () => this.review.set(null),
      });
  }
}
