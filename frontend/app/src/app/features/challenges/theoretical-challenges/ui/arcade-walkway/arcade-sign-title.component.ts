import { ChangeDetectionStrategy, Component } from '@angular/core';

/**
 * The title of an arcade sign (the end of the attempt and the delivery): the ribbon of the scene
 * over the top of the board. The sign sets the scene on its host, and the skins read it from there.
 */
@Component({
  selector: 'h3[arcadeSignTitle]',
  template: '<ng-content />',
  styleUrl: './arcade-sign-title.component.css',
  changeDetection: ChangeDetectionStrategy.OnPush,
})
export class ArcadeSignTitleComponent {}
