import { ChangeDetectionStrategy, Component, input } from '@angular/core';
import { ArcadeTone, Tone, toTone } from '../types';

/** Secondary heading that sits under a title. The text is projected. */
@Component({
  selector: 'generic-subtitle',
  changeDetection: ChangeDetectionStrategy.OnPush,
  templateUrl: './subtitle.html',
  styleUrl: './subtitle.css',
})
export class GenericSubtitle {
  /** Text colour. Legacy arcade tone names are accepted and mapped. */
  readonly tone = input<Tone, ArcadeTone>('neutral', { transform: toTone });
}
