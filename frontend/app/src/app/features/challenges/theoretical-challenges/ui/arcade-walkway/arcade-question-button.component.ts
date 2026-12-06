import { ChangeDetectionStrategy, Component } from '@angular/core';

/**
 * A button of the question board in the skin of the scene. It only styles the native button it
 * sits on: the board keeps its label, its state and its events.
 */
@Component({
  selector: 'button[arcadeQuestionButton]',
  template: '<ng-content />',
  styleUrl: './arcade-question-button.component.css',
  changeDetection: ChangeDetectionStrategy.OnPush,
})
export class ArcadeQuestionButtonComponent {}
