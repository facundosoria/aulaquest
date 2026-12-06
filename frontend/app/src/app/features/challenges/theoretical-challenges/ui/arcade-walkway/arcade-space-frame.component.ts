import { ChangeDetectionStrategy, Component } from '@angular/core';

/** Orbital terminal artwork only; each existing panel retains its content and interactions. */
@Component({
  selector: 'app-arcade-space-frame',
  templateUrl: './arcade-space-frame.component.html',
  styleUrl: './arcade-space-frame.component.css',
  changeDetection: ChangeDetectionStrategy.OnPush,
  host: { 'aria-hidden': 'true' },
})
export class ArcadeSpaceFrameComponent {}
