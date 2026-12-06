import { ChangeDetectionStrategy, Component, input } from '@angular/core';

/** Mathematical expression rendered inline or as its own block. */
@Component({
  selector: 'generic-math-block',
  changeDetection: ChangeDetectionStrategy.OnPush,
  templateUrl: './math-block.html',
  styleUrl: './math-block.css',
})
export class GenericMathBlock {
  /** Expression source to render. */
  readonly expression = input.required<string>();
  /** Whether the expression flows with the text or stands on its own line. */
  readonly display = input<'inline' | 'block'>('block');
}
