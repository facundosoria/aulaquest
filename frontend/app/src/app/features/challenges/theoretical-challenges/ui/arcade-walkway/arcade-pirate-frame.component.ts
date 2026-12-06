import { ChangeDetectionStrategy, Component } from '@angular/core';

/** Decorative pirate artwork only; the existing panels own content and interactions. */
@Component({
  selector: 'app-arcade-pirate-frame',
  templateUrl: './arcade-pirate-frame.component.html',
  styleUrl: './arcade-pirate-frame.component.css',
  changeDetection: ChangeDetectionStrategy.OnPush,
  host: { 'aria-hidden': 'true' },
})
export class ArcadePirateFrameComponent {}
