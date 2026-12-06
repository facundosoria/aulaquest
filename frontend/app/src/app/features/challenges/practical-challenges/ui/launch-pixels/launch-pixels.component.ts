import { ChangeDetectionStrategy, Component } from '@angular/core';

/** How many cells the strip has. */
const CELLS = [0, 1, 2, 3, 4, 5, 6, 7];

/**
 * A row of eight pixels that light up one after the other, the retro "waiting" of the launch
 * wizard. It is decoration only: the text beside it says what the student is waiting for.
 */
@Component({
  selector: 'app-launch-pixels',
  template: `
    @for (cell of cells; track cell) {
      <i class="pix-cell"></i>
    }
  `,
  styleUrl: './launch-pixels.component.css',
  host: { 'aria-hidden': 'true' },
  changeDetection: ChangeDetectionStrategy.OnPush,
})
export class LaunchPixelsComponent {
  protected readonly cells = CELLS;
}
