import { ChangeDetectionStrategy, Component, computed, input, output } from '@angular/core';

import { GenericEmptyState, GenericTitle } from '@2026-p4-fe/ui';

import { TPipe } from '../../../../core/i18n';
import {
  CourseCardComponent,
  CourseCardData,
} from '../../../../core/ui/course-card/course-card.component';
import { RecentCourseCard } from '../../data-access/dashboard-home.models';

/** Course preview grid for the student home. */
@Component({
  selector: 'app-recent-courses',
  standalone: true,
  imports: [GenericEmptyState, GenericTitle, CourseCardComponent, TPipe],
  template: `
    <section class="recent" aria-labelledby="recent-courses-heading">
      <div class="recent-head">
        <generic-title [level]="3" id="recent-courses-heading">
          {{ 'dashboard.recentCourses.title' | t }}
        </generic-title>
      </div>

      @if (courses().length === 0) {
        <generic-empty-state
          [title]="'dashboard.recentCourses.emptyTitle' | t"
          [description]="'dashboard.recentCourses.emptyDescription' | t"
        />
      } @else {
        <div class="recent-grid">
          @for (course of cards(); track course.id) {
            <app-course-card
              class="recent-card"
              [course]="course"
              [enterLabel]="'dashboard.recentCourses.continue' | t"
              (opened)="opened.emit($event)"
              (openRoadmap)="openRoadmap.emit($event)"
            />
          }
        </div>
      }
    </section>
  `,
  styles: `
    :host {
      display: block;
    }

    .recent-head {
      display: flex;
      align-items: center;
      justify-content: space-between;
      gap: 1rem;
      margin-bottom: 0.75rem;
    }

    .recent-grid {
      display: grid;
      grid-template-columns: repeat(4, minmax(0, 1fr));
      grid-auto-rows: 1fr;
      gap: var(--space-3);
      align-items: stretch;
    }

    .recent-grid > * {
      min-width: 0;
      height: 100%;
    }

    .recent-card {
      display: block;
      height: 100%;
    }

    @media (width <= 1200px) {
      .recent-grid {
        grid-template-columns: repeat(3, minmax(0, 1fr));
      }
    }

    @media (width <= 900px) {
      .recent-grid {
        grid-template-columns: repeat(2, minmax(0, 1fr));
      }
    }

    @media (width <= 560px) {
      .recent-grid {
        grid-template-columns: 1fr;
      }
    }
  `,
  changeDetection: ChangeDetectionStrategy.OnPush,
})
export class RecentCoursesComponent {
  readonly courses = input.required<readonly RecentCourseCard[]>();
  readonly opened = output<string>();
  /** The student opens a course in Adventure Mode (the 3D roadmap). */
  readonly openRoadmap = output<string>();

  protected readonly cards = computed<CourseCardData[]>(() =>
    this.courses().map(course => ({ ...course, id: course.cohortId })),
  );
}
