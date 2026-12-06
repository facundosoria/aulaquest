import { ChangeDetectionStrategy, Component } from '@angular/core';

/** Modular meadow artwork; question, delivery and result panels retain their own content. */
@Component({
  selector: 'app-arcade-meadow-frame',
  templateUrl: './arcade-meadow-frame.component.html',
  styleUrl: './arcade-meadow-frame.component.css',
  changeDetection: ChangeDetectionStrategy.OnPush,
  host: { 'aria-hidden': 'true' },
})
export class ArcadeMeadowFrameComponent {}
