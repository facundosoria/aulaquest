import { ChangeDetectionStrategy, Component } from '@angular/core';

/** Palette of the pieces, taken from the platform tokens. */
const COLORS: readonly string[] = [
  'var(--tpi-primary)',
  'var(--tpi-warning)',
  'var(--tpi-success)',
  'var(--tpi-secondary)',
  'var(--tpi-danger)',
];

/** One falling piece; delay and duration are spread so it does not fall as a block. */
interface ConfettiPiece {
  readonly left: number;
  readonly delay: number;
  readonly duration: number;
  readonly color: string;
}

/** Number of pieces of a burst. */
const PIECES = 60;

/**
 * Burst of confetti for the victory. It is decorative (`aria-hidden`), never
 * takes pointer events and is hidden when the user asks for less motion.
 */
@Component({
  selector: 'app-confetti',
  templateUrl: './confetti.component.html',
  styleUrl: './confetti.component.css',
  changeDetection: ChangeDetectionStrategy.OnPush,
})
export class ConfettiComponent {
  readonly pieces: readonly ConfettiPiece[] = Array.from({ length: PIECES }, (_, index) => ({
    left: Math.random() * 100,
    delay: Math.random() * 0.4,
    duration: 1 + Math.random() * 0.6,
    color: COLORS[index % COLORS.length],
  }));
}
