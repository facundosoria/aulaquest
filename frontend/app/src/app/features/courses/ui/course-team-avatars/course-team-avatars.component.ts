import { ChangeDetectionStrategy, Component, computed, input } from '@angular/core';

import { GenericTooltip } from '@2026-p4-fe/ui';

import { TPipe } from '../../../../core/i18n';
import { professorInitial, professorLabel } from '../../data-access/student-courses.models';
import { TeamChipMember } from '../course-team-chips/course-team-chips.component';

/**
 * Compact teaching team of a square course card: up to three stacked initials and
 * "Ana, Beto +1". Screen readers get the full list of names instead of the summary.
 */
@Component({
  selector: 'app-course-team-avatars',
  standalone: true,
  imports: [GenericTooltip, TPipe],
  templateUrl: './course-team-avatars.component.html',
  styleUrl: './course-team-avatars.component.css',
  changeDetection: ChangeDetectionStrategy.OnPush,
})
export class CourseTeamAvatarsComponent {
  /** Teachers to show; callers drop the ones without a name or email. */
  readonly members = input.required<readonly TeamChipMember[]>();

  protected readonly label = professorLabel;
  protected readonly initial = professorInitial;

  private readonly labels = computed(() => this.members().map(member => professorLabel(member)));

  protected readonly names = computed(() => this.labels().join(', '));

  /** "Ana, Beto +1": the first two names and how many more there are. */
  protected readonly summary = computed(() => {
    const names = this.labels();
    const rest = names.length - 2;
    return names.slice(0, 2).join(', ') + (rest > 0 ? ` +${rest}` : '');
  });
}
