import { ChangeDetectionStrategy, Component, input } from '@angular/core';
import { ArcadeSize } from '../types';

/** Loading indicator with an accessible label. */
@Component({
  selector: 'generic-spinner',
  changeDetection: ChangeDetectionStrategy.OnPush,
  templateUrl: './spinner.html',
  styleUrl: './spinner.css',
})
export class GenericSpinner {
  /** Spinner size. */
  readonly size = input<ArcadeSize>('md');
  /** Accessible name announced while loading. */
  readonly label = input('Cargando');
}
