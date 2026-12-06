import {
  ChangeDetectionStrategy,
  Component,
  effect,
  inject,
  input,
  untracked,
} from '@angular/core';

import { SurveyCommentsService } from '../../data-access/survey-comments.service';
import { SurveyCommentsComponent } from '../../ui/survey-comments/survey-comments.component';

/**
 * Open comments of the survey of one cohort: reads them from T02 and hands them to the
 * presentational block. It owns its service, so the page that shows it holds no comments and only
 * pays for the reading when the block is shown (a course with its values visible).
 */
@Component({
  selector: 'app-survey-comments-block',
  imports: [SurveyCommentsComponent],
  providers: [SurveyCommentsService],
  templateUrl: './survey-comments-block.component.html',
  changeDetection: ChangeDetectionStrategy.OnPush,
})
export class SurveyCommentsBlockComponent {
  /** Cohort whose comments are shown; a new one starts the reading over. */
  readonly cohortId = input.required<string>();

  protected readonly comments = inject(SurveyCommentsService);

  constructor() {
    effect(() => {
      const cohortId = this.cohortId();
      // Reading is not a dependency of this effect: only the cohort is.
      untracked(() => this.comments.load(cohortId));
    });
  }
}
