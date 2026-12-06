import { ChangeDetectionStrategy, Component, input } from '@angular/core';
import { TestBed } from '@angular/core/testing';

import { TeacherPanelPageComponent } from '../teacher-panel-page/teacher-panel-page.component';
import { TeacherPanelCourseInsightsComponent } from './course-insights.component';

/**
 * Stands in for the course insights: it sends no run and only keeps what the page hands it, the
 * course and how many students it lists.
 */
@Component({
  selector: 'app-teacher-panel-course-insights',
  template: '',
  changeDetection: ChangeDetectionStrategy.OnPush,
})
export class CourseInsightsStubComponent {
  readonly courseId = input.required<string>();
  readonly totalStudents = input<number | null>(null);
}

/**
 * Mounts the teacher panel page without the real course insights, for the specs that are about the
 * student table: the insights read the report engine on their own, and a run nobody answers would
 * keep the page from ever being stable. Call it after `configureTestingModule` and before the
 * component is created. `teacher-panel-insights.integration.spec.ts` covers the two together.
 */
export function withoutCourseInsights(): void {
  TestBed.overrideComponent(TeacherPanelPageComponent, {
    remove: { imports: [TeacherPanelCourseInsightsComponent] },
    add: { imports: [CourseInsightsStubComponent] },
  });
}
