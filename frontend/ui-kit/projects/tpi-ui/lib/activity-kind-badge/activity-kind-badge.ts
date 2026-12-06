import { ChangeDetectionStrategy, Component, computed, input } from '@angular/core';
import { GenericBadge } from '../badge/badge';
import { Tone } from '../types';
import { ActivityKind } from '../domain-types';

const TONE_BY_KIND: Record<ActivityKind, Tone> = {
  reading: 'neutral',
  video: 'primary',
  quiz: 'gold',
  assignment: 'secondary',
  discussion: 'success',
};

const LABEL_BY_KIND: Record<ActivityKind, string> = {
  reading: 'Lectura',
  video: 'Video',
  quiz: 'Quiz',
  assignment: 'Tarea',
  discussion: 'Discusión',
};

/** Badge that names the kind of an activity and colours it by that kind. */
@Component({
  selector: 'generic-activity-kind-badge',
  changeDetection: ChangeDetectionStrategy.OnPush,
  templateUrl: './activity-kind-badge.html',
  styleUrl: './activity-kind-badge.css',
  imports: [GenericBadge],
})
export class GenericActivityKindBadge {
  /** Activity kind that drives both the label and the colour. */
  readonly kind = input.required<ActivityKind>();
  /** Badge size. */
  readonly size = input<'sm' | 'md'>('md');

  /** Badge colour mapped from the kind. */
  readonly tone = computed(() => TONE_BY_KIND[this.kind()]);
  /** Human-readable text mapped from the kind. */
  readonly label = computed(() => LABEL_BY_KIND[this.kind()]);
}
