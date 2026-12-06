import { ChangeDetectionStrategy, Component, input, output } from '@angular/core';

import {
  GenericButton,
  GenericCallout,
  GenericPageLoading,
  GenericProgress,
  GenericSectionCard,
} from '@2026-p4-fe/ui';

import { TPipe } from '../../../../core/i18n';
import { StreakProgressBlock } from '../../data-access/course-streaks.view';

/** Engine rewards; never substitutes the separate Roadmap streak. */
@Component({
  selector: 'app-course-streak-progress',
  imports: [
    GenericButton,
    GenericCallout,
    GenericPageLoading,
    GenericProgress,
    GenericSectionCard,
    TPipe,
  ],
  templateUrl: './course-streak-progress.component.html',
  styleUrl: './course-streak-progress.component.css',
  changeDetection: ChangeDetectionStrategy.OnPush,
})
export class CourseStreakProgressComponent {
  readonly blocks = input<readonly StreakProgressBlock[]>([]);
  readonly loading = input(false);
  readonly error = input('');
  readonly retryAllowed = input(true);
  readonly retry = output<void>();
}
