import { ChangeDetectionStrategy, Component } from '@angular/core';

/**
 * A button of an arcade sign (the end of the attempt and the delivery) in the skin of the scene. It
 * only styles the native button it sits on: the sign keeps its label, its state and its events.
 */
@Component({
  selector: 'button[arcadeSignButton]',
  template: '<ng-content />',
  styleUrl: './arcade-sign-button.component.css',
  changeDetection: ChangeDetectionStrategy.OnPush,
})
export class ArcadeSignButtonComponent {}
