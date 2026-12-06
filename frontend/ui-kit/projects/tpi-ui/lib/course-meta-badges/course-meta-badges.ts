import { ChangeDetectionStrategy, Component, computed, input } from '@angular/core';
import { GenericBadge } from '../badge/badge';
import { GenericCourseStatusBadge } from '../course-status-badge/course-status-badge';
import { Tone } from '../types';
import { CourseStatus, Difficulty } from '../domain-types';

const TONE_BY_DIFFICULTY: Record<Difficulty, Tone> = {
  beginner: 'success',
  intermediate: 'gold',
  advanced: 'danger',
};

const LABEL_BY_DIFFICULTY: Record<Difficulty, string> = {
  beginner: 'Principiante',
  intermediate: 'Intermedio',
  advanced: 'Avanzado',
};

/** Row of course metadata badges: difficulty, duration and status. Each one is optional. */
@Component({
  selector: 'generic-course-meta-badges',
  changeDetection: ChangeDetectionStrategy.OnPush,
  templateUrl: './course-meta-badges.html',
  styleUrl: './course-meta-badges.css',
  imports: [GenericBadge, GenericCourseStatusBadge],
})
export class GenericCourseMetaBadges {
  /** Course difficulty. `null` hides the badge. */
  readonly difficulty = input<Difficulty | null>(null);
  /** Pre-formatted duration text, e.g. "6 semanas". Empty hides the badge. */
  readonly durationLabel = input('');
  /** Course status. `null` hides the badge. */
  readonly status = input<CourseStatus | null>(null);
  /** Visible text of the status badge, e.g. a translated label. Blank keeps the Spanish default. */
  readonly statusLabel = input('');
  /** Size applied to every badge in the row. */
  readonly size = input<'sm' | 'md'>('md');

  /** Badge colour mapped from the difficulty, or `undefined` when absent. */
  readonly difficultyTone = computed(() => {
    const difficulty = this.difficulty();
    return difficulty ? TONE_BY_DIFFICULTY[difficulty] : undefined;
  });

  /** Human-readable difficulty text, or an empty string when absent. */
  readonly difficultyLabel = computed(() => {
    const difficulty = this.difficulty();
    return difficulty ? LABEL_BY_DIFFICULTY[difficulty] : '';
  });
}
