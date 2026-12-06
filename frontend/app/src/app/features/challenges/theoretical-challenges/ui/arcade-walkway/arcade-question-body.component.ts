import { ChangeDetectionStrategy, Component } from '@angular/core';

/**
 * The reading area of the question board: the only part that scrolls, so the buttons under it
 * stay in sight. In the review it draws the options read-only, with the right and wrong ones.
 */
@Component({
  selector: 'div[arcadeQuestionBody]',
  template: '<div class="dialog-scroll"><ng-content /></div>',
  styleUrl: './arcade-question-body.component.css',
  changeDetection: ChangeDetectionStrategy.OnPush,
})
export class ArcadeQuestionBodyComponent {}
