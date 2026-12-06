import { ChangeDetectionStrategy, Component, computed, input } from '@angular/core';
import { GenericBadge } from '../badge/badge';
import { Tone } from '../types';

/** Badge that colours a numeric score: pass, near-pass or fail. */
@Component({
  selector: 'generic-grade-badge',
  changeDetection: ChangeDetectionStrategy.OnPush,
  templateUrl: './grade-badge.html',
  styleUrl: './grade-badge.css',
  imports: [GenericBadge],
})
export class GenericGradeBadge {
  /** Score to display. */
  readonly score = input.required<number>();
  /** Lowest passing score. Scores from 70% of it up read as near-pass. */
  readonly passingThreshold = input(60);
  /** Badge size. */
  readonly size = input<'sm' | 'md'>('md');

  /** Badge colour derived from the score and the threshold. */
  readonly tone = computed<Tone>(() => {
    const score = this.score();
    const threshold = this.passingThreshold();
    if (score >= threshold) return 'success';
    if (score >= threshold * 0.7) return 'gold';
    return 'danger';
  });
}
