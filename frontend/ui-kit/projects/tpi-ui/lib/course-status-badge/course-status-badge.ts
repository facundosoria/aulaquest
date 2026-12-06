import { ChangeDetectionStrategy, Component, computed, input } from '@angular/core';
import { GenericBadge } from '../badge/badge';
import { Tone } from '../types';
import { CourseStatus } from '../domain-types';

const TONE_BY_STATUS: Record<CourseStatus, Tone> = {
  draft: 'neutral',
  published: 'success',
  archived: 'danger',
};

const LABEL_BY_STATUS: Record<CourseStatus, string> = {
  draft: 'Borrador',
  published: 'Publicado',
  archived: 'Archivado',
};

/** Badge that names the publication status of a course and colours it by that status. */
@Component({
  selector: 'generic-course-status-badge',
  changeDetection: ChangeDetectionStrategy.OnPush,
  templateUrl: './course-status-badge.html',
  styleUrl: './course-status-badge.css',
  imports: [GenericBadge],
})
export class GenericCourseStatusBadge {
  /** Publication status that drives both the label and the colour. */
  readonly status = input.required<CourseStatus>();
  /** Badge size. */
  readonly size = input<'sm' | 'md'>('md');
  /** Visible text that replaces the Spanish default, e.g. a translated label. Blank keeps the default. */
  readonly customLabel = input('');

  /** Badge colour mapped from the status. */
  readonly tone = computed(() => TONE_BY_STATUS[this.status()]);
  /** Human-readable text: `customLabel` when it is not blank, otherwise the default for the status. */
  readonly label = computed(() => this.customLabel().trim() || LABEL_BY_STATUS[this.status()]);
}
