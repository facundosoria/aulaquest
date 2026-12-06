import { Injectable, computed, signal } from '@angular/core';

/** One entry of the home course filter: a course, or «Todos los cursos» with {@link ALL_COURSES}. */
export interface HomeFilterCourse {
  readonly id: string;
  readonly name: string;
}

/** Id of the «Todos los cursos» entry. */
export const ALL_COURSES = '__all__';

/**
 * Course filter of the professor home, shown in the topbar next to messages and notifications (the
 * place of the student's course pill). The home publishes its courses while it is on screen and
 * reads the chosen one back; the topbar draws the switcher only while there is a list.
 */
@Injectable({ providedIn: 'root' })
export class HomeCourseFilterService {
  /** Entries of the switcher, «Todos los cursos» first; `null` hides it. */
  readonly courses = signal<readonly HomeFilterCourse[] | null>(null);
  /** Chosen course, or `null` for every course. */
  readonly selected = signal<string | null>(null);

  /** Name on the trigger: the chosen course, or «Todos los cursos». */
  readonly currentName = computed(() => {
    const id = this.selected() ?? ALL_COURSES;
    return this.courses()?.find(course => course.id === id)?.name ?? '';
  });

  pick(id: string): void {
    this.selected.set(id === ALL_COURSES ? null : id);
  }
}
