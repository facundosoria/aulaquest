import { ChangeDetectionStrategy, Component } from '@angular/core';

/**
 * The bar of buttons under the question board, laid out in the art of the scene.
 */
@Component({
  selector: 'div[arcadeQuestionActions]',
  template: '<ng-content />',
  styleUrl: './arcade-question-actions.component.css',
  changeDetection: ChangeDetectionStrategy.OnPush,
})
export class ArcadeQuestionActionsComponent {}
