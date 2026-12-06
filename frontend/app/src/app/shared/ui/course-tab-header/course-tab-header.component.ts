import { ChangeDetectionStrategy, Component, input } from '@angular/core';

import { GenericBadge, GenericTitle } from '@2026-p4-fe/ui';

/**
 * Header shared by every tab of a course: the same structure on all of them, so the person reads
 * where they are on the left, acts on the right and navigates or filters underneath.
 *
 * - Title (level 2: the course layout owns the h1) with an optional count badge; a help hint or a
 *   status badge goes right after it through the `[titleExtra]` slot.
 * - One line of description.
 * - Actions on the right through `[actions]`: at most one primary button, the rest secondary or
 *   inside a "Más acciones" dropdown.
 * - Sub-navigation, filters or contextual info underneath, in the default slot.
 */
@Component({
  selector: 'app-course-tab-header',
  standalone: true,
  imports: [GenericBadge, GenericTitle],
  templateUrl: './course-tab-header.component.html',
  styleUrl: './course-tab-header.component.css',
  changeDetection: ChangeDetectionStrategy.OnPush,
})
export class CourseTabHeaderComponent {
  /** Name of the tab, as the tab bar calls it. */
  readonly heading = input.required<string>();
  /** The tab bar already names it: the title stays for screen readers only. */
  readonly hideHeading = input(false);
  /** One line saying what the tab is for, or a short summary of its content. */
  readonly description = input('');
  /** Number shown next to the title (e.g. participants); hidden when null. */
  readonly count = input<number | null>(null);
  /** `id` of the title, for regions labelled by it. */
  readonly headingId = input<string | null>(null);
}
