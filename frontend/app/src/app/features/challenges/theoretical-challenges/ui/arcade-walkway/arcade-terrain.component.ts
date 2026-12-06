import { ChangeDetectionStrategy, Component } from '@angular/core';

@Component({
  selector: 'div[arcadeTerrain]',
  template: '<ng-content />',
  styleUrl: './arcade-terrain.component.css',
  changeDetection: ChangeDetectionStrategy.OnPush,
})
export class ArcadeTerrainComponent {}
