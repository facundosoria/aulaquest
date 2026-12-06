import { ChangeDetectionStrategy, Component, input } from '@angular/core';

@Component({
  selector: 'div[arcadeChoiceDoor]',
  templateUrl: './arcade-choice-door.component.html',
  styleUrl: './arcade-choice-door.component.css',
  changeDetection: ChangeDetectionStrategy.OnPush,
})
export class ArcadeChoiceDoorComponent {
  /** Letter of the chest; null when nobody picks it by hand (the autopilot answers), so no sign is drawn. */
  readonly letter = input<string | null>(null);
  readonly gapLabel = input<string | null>(null);
  /** Whether the chest spills its gold now: the coins fly out once, when it opens the first time. */
  readonly gold = input(false);
  readonly meadow = input(false);
  readonly desert = input(false);
  readonly cemetery = input(false);
  readonly zombie = input(false);
  readonly space = input(false);
  readonly pirate = input(false);
  /**
   * The coins of the burst: each one flies to its own side (`dx`), up to its own height
   * (`rise`) and leaves a little after the previous one (`delay`), so it reads as a spray.
   */
  protected readonly coins = [
    { dx: -9, rise: 17, delay: 0 },
    { dx: 7, rise: 21, delay: 0.03 },
    { dx: -4, rise: 24, delay: 0.06 },
    { dx: 11, rise: 16, delay: 0.09 },
    { dx: -12, rise: 14, delay: 0.12 },
    { dx: 3, rise: 27, delay: 0.15 },
    { dx: -7, rise: 20, delay: 0.2 },
    { dx: 9, rise: 25, delay: 0.24 },
    { dx: -2, rise: 18, delay: 0.28 },
    { dx: 13, rise: 19, delay: 0.32 },
    { dx: -10, rise: 23, delay: 0.36 },
    { dx: 5, rise: 15, delay: 0.4 },
  ];
}
