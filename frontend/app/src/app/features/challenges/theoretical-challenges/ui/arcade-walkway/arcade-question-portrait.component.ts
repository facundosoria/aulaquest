import { ChangeDetectionStrategy, Component } from '@angular/core';

/**
 * The portrait of the character on the question board, framed in the art of the scene. It only
 * styles the image it sits on; the board gives it its source.
 */
@Component({
  selector: 'img[arcadeQuestionPortrait]',
  template: '',
  styleUrl: './arcade-question-portrait.component.css',
  changeDetection: ChangeDetectionStrategy.OnPush,
})
export class ArcadeQuestionPortraitComponent {}
