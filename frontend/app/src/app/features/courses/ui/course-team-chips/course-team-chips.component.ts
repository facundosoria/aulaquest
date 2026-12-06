import { ChangeDetectionStrategy, Component, input } from '@angular/core';

import { GenericTooltip } from '@2026-p4-fe/ui';

import { TPipe } from '../../../../core/i18n';
import { professorInitial, professorLabel } from '../../data-access/student-courses.models';

/** What a chip needs from a teacher, shared by the student and the staff course cards. */
export interface TeamChipMember {
  readonly name: string;
  readonly email?: string;
  readonly role?: string;
  readonly isCurrentUser?: boolean;
}

/** Teaching team of a course as full chips (avatar, name, "you" mark and role). */
@Component({
  selector: 'app-course-team-chips',
  standalone: true,
  imports: [GenericTooltip, TPipe],
  templateUrl: './course-team-chips.component.html',
  styleUrl: './course-team-chips.component.css',
  host: { '[class]': 'size()' },
  changeDetection: ChangeDetectionStrategy.OnPush,
})
export class CourseTeamChipsComponent {
  /** Teachers to show; callers drop the ones without a name or email. */
  readonly members = input.required<readonly TeamChipMember[]>();
  /** Shows the "Teaching team" caption above the chips. */
  readonly showLabel = input(true);
  /** `sm` for course cards, `md` for the course header. */
  readonly size = input<'sm' | 'md'>('sm');

  protected readonly label = professorLabel;
  protected readonly initial = professorInitial;
}
