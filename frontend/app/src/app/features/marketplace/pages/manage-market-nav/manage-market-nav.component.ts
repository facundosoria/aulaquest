import { ChangeDetectionStrategy, Component, inject, input } from '@angular/core';

import { CourseMarketContextService } from '../../data-access/course-market-context.service';
import {
  ManageMarketHeaderComponent,
  ManageMarketSection,
} from '../../ui/manage-market-header/manage-market-header.component';

/**
 * Data boundary of the professor market header: the course name from the cohort context.
 */
@Component({
  selector: 'app-manage-market-nav',
  imports: [ManageMarketHeaderComponent],
  template: `
    <app-manage-market-header
      [courseId]="courseId()"
      [courseName]="courseName()"
      [section]="section()"
    />
  `,
  styles: ':host { display: block; min-width: 0; }',
  changeDetection: ChangeDetectionStrategy.OnPush,
})
export class ManageMarketNavComponent {
  readonly courseId = input.required<string>();
  readonly section = input.required<ManageMarketSection>();

  protected readonly courseName = inject(CourseMarketContextService).courseName(() =>
    this.courseId(),
  );
}
