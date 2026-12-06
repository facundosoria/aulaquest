import { ChangeDetectionStrategy, Component, input } from '@angular/core';
import { ArcadeSize } from '../types';

/** Body text with the kit typography. The content is projected. */
@Component({
  selector: 'generic-text',
  changeDetection: ChangeDetectionStrategy.OnPush,
  templateUrl: './text.html',
  styleUrl: './text.css',
})
export class GenericText {
  /** Dims the text to the secondary colour. */
  readonly muted = input(false);
  /** Text size. */
  readonly size = input<ArcadeSize>('md');
}
