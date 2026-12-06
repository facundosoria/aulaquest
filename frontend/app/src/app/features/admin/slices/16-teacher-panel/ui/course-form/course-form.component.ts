import { ChangeDetectionStrategy, Component, input, output } from '@angular/core';

import { TPipe } from '../../../../../../core/i18n';
import { CoursePickerComponent } from '../../../../ui/course-picker/course-picker.component';

/**
 * Course picker of the teacher panel (HU12). The course is chosen by its name from the list of
 * courses the user can look at (every course for an ADMIN, their own for anyone else), in the same
 * searchable list as the Backoffice overview: it opens on click and narrows as the user types.
 *
 * There is no button to confirm. Picking a course in the list is a deliberate act (unlike the arrow
 * keys of a native select, which change the value at every step), so the panel opens at once. The
 * hint under the field says so (WCAG 3.2.2).
 */
@Component({
  selector: 'app-teacher-panel-course-form',
  imports: [CoursePickerComponent, TPipe],
  template: `
    <app-course-picker
      [label]="'admin.teacherPanel.courseForm.course' | t"
      [allowEmptyOptions]="true"
      [allowAll]="allowPlatform()"
      [extraIds]="extraCourseIds()"
      [value]="courseId() ?? ''"
      (valueChange)="pick($event)"
    />
  `,
  styleUrl: './course-form.component.css',
  changeDetection: ChangeDetectionStrategy.OnPush,
})
export class TeacherPanelCourseFormComponent {
  /** Course on screen; the field shows it and follows it when the route changes. */
  readonly courseId = input<string | undefined>(undefined);

  /** Courses the Backoffice overview already knows by id, used while the T02 catalog is unavailable. */
  readonly extraCourseIds = input<readonly string[]>([]);

  /** Emits the id of the course the user asked for. */
  readonly courseSelected = output<string>();

  /** Offers the whole platform first; it is picked with an empty value. */
  readonly allowPlatform = input(false);

  /**
   * Opens the panel of the course picked, or of the whole platform (an empty value, only when it is
   * offered). The choice already on screen is not asked for again.
   *
   * @param course id of the course the user picked, or empty for the whole platform.
   */
  pick(course: string): void {
    if (course === (this.courseId() ?? '') || (course === '' && !this.allowPlatform())) {
      return;
    }
    this.courseSelected.emit(course);
  }
}
