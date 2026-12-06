import { ChangeDetectionStrategy, Component } from '@angular/core';

/**
 * The ribbon over the top of the question board, in the art of the scene. The board sets the
 * scene on its host, and the skins read it from there.
 */
@Component({
  selector: 'h3[arcadeQuestionRibbon]',
  template: '<ng-content />',
  styleUrl: './arcade-question-ribbon.component.css',
  changeDetection: ChangeDetectionStrategy.OnPush,
})
export class ArcadeQuestionRibbonComponent {}
