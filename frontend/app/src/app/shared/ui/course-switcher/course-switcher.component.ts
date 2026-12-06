import { ChangeDetectionStrategy, Component, computed, input, output } from '@angular/core';

import { GenericDropdown, GenericIcon } from '@2026-p4-fe/ui';
import type { GenericMenuItem } from '@2026-p4-fe/ui';

import { TPipe } from '../../../core/i18n';

/** A course the student can switch to: its id (the cohort id) and its display name. */
export interface SwitchableCourse {
  readonly id: string;
  readonly name: string;
}

/**
 * Course picker of the economy and market screens: a dropdown whose trigger names the current
 * course and whose menu lists the other ones. With no other course to pick (a single course, or
 * a list that could not be read) it shows the name as text instead of a menu with no entry.
 * Callers render it once the list is loaded, so it never jumps from text to a dropdown.
 *
 * The kit sizes the menu to the trigger (`matchTriggerWidth`), cuts a long name with an ellipsis
 * (`truncate`, the full name stays the accessible name) and names the menu apart from the
 * trigger (`menuLabel`), since the menu lists the other courses, not the current one.
 */
@Component({
  selector: 'app-course-switcher',
  imports: [GenericDropdown, GenericIcon, TPipe],
  templateUrl: './course-switcher.component.html',
  styleUrl: './course-switcher.component.css',
  changeDetection: ChangeDetectionStrategy.OnPush,
})
export class CourseSwitcherComponent {
  /** Every course of the student, the current one included. */
  readonly courses = input.required<readonly SwitchableCourse[]>();

  /** Id of the current course. */
  readonly courseId = input.required<string>();

  /** Name shown on the trigger; it may differ from the listed one (e.g. while it loads). */
  readonly currentName = input.required<string>();

  /** Id of the course the student picked; never the current one. */
  readonly courseChange = output<string>();

  /** The other courses, as menu entries. */
  protected readonly others = computed((): GenericMenuItem[] =>
    this.courses()
      .filter(course => course.id !== this.courseId())
      .map(course => ({ id: course.id, label: course.name })),
  );

  /** A menu only when there is another course to pick. */
  protected readonly showMenu = computed(() => this.others().length > 0);
}
