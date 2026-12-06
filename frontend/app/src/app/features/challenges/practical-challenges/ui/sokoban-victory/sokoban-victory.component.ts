import {
  ChangeDetectionStrategy,
  Component,
  ElementRef,
  afterNextRender,
  inject,
  input,
  output,
} from '@angular/core';

import { GenericButton, GenericIcon } from '@2026-p4-fe/ui';

import { TPipe } from '../../../../../core/i18n';
import { SokobanAttemptState } from '../../data-access/sokoban.models';

/**
 * Victory card shown over the board once the box is on the goal. It sits in
 * the overlay of the board, so it never moves the layout. The attempt is frozen
 * on the server, so the only action is to play again (a reset). Keyboard focus
 * goes to that action as soon as the card appears, because the game is played
 * with the keyboard. The score is informative and not part of the grade.
 */
@Component({
  selector: 'app-sokoban-victory',
  imports: [GenericButton, GenericIcon, TPipe],
  templateUrl: './sokoban-victory.component.html',
  styleUrl: './sokoban-victory.component.css',
  changeDetection: ChangeDetectionStrategy.OnPush,
})
export class SokobanVictoryComponent {
  private readonly host = inject<ElementRef<HTMLElement>>(ElementRef);

  /** The solved state. */
  readonly state = input.required<SokobanAttemptState>();
  /** The student wants to play the level again. */
  readonly playAgain = output<void>();

  constructor() {
    afterNextRender(() => this.host.nativeElement.querySelector('button')?.focus());
  }
}
