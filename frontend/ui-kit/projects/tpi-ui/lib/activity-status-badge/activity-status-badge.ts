import { ChangeDetectionStrategy, Component, computed, input } from '@angular/core';
import { GenericBadge } from '../badge/badge';
import { Tone } from '../types';
import { ActivityStatus } from '../domain-types';

const TONE_BY_STATUS: Record<ActivityStatus, Tone> = {
  'not-started': 'neutral',
  'in-progress': 'primary',
  completed: 'success',
  overdue: 'danger',
};

const LABEL_BY_STATUS: Record<ActivityStatus, string> = {
  'not-started': 'No iniciado',
  'in-progress': 'En progreso',
  completed: 'Completado',
  overdue: 'Atrasado',
};

/** Badge that names the progress status of an activity and colours it by that status. */
@Component({
  selector: 'generic-activity-status-badge',
  changeDetection: ChangeDetectionStrategy.OnPush,
  templateUrl: './activity-status-badge.html',
  styleUrl: './activity-status-badge.css',
  imports: [GenericBadge],
})
export class GenericActivityStatusBadge {
  /** Progress status that drives both the label and the colour. */
  readonly status = input.required<ActivityStatus>();
  /** Badge size. */
  readonly size = input<'sm' | 'md'>('md');

  /** Badge colour mapped from the status. */
  readonly tone = computed(() => TONE_BY_STATUS[this.status()]);
  /** Human-readable text mapped from the status. */
  readonly label = computed(() => LABEL_BY_STATUS[this.status()]);
}
