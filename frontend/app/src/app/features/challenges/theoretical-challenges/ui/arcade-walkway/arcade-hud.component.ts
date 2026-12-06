import {
  ChangeDetectionStrategy,
  Component,
  computed,
  input,
  linkedSignal,
  output,
} from '@angular/core';

import { GenericButtonStyle } from '@2026-p4-fe/ui';

import { TPipe } from '../../../../../core/i18n';
import { QuestionOutcome } from './question-outcome';

@Component({
  selector: 'app-arcade-hud',
  imports: [GenericButtonStyle, TPipe],
  templateUrl: './arcade-hud.component.html',
  styleUrl: './arcade-hud.component.css',
  changeDetection: ChangeDetectionStrategy.OnPush,
})
export class ArcadeHudComponent {
  readonly disabled = input(false);
  readonly busy = input(false);
  readonly submitted = input(false);
  readonly hasTerrain = input(false);
  readonly touchControls = input(false);
  readonly speedLabel = input.required<string>();
  readonly speedAriaLabel = input.required<string>();
  readonly answeredCount = input.required<number>();
  readonly questionCount = input.required<number>();
  readonly tourStatus = input('');
  /** The player walks by itself: the jump button has nothing left to do. */
  readonly autopilot = input(false);
  /** One chip per question, to go back to any of them when the walkway is free. */
  readonly chips = input<
    readonly {
      number: number;
      answered: boolean;
      current: boolean;
      /** How the question went, once the tour back reached its character; null before. */
      outcome: QuestionOutcome | null;
    }[]
  >([]);
  private readonly currentChipPage = computed(() =>
    Math.floor(
      Math.max(
        0,
        this.chips().findIndex(chip => chip.current),
      ) / 10,
    ),
  );
  readonly chipPage = linkedSignal({
    source: this.currentChipPage,
    computation: (page: number): number => page,
  });
  readonly lastChipPage = computed(() => Math.max(0, Math.ceil(this.chips().length / 10) - 1));
  readonly visibleChips = computed(() => {
    const start = Math.min(this.chipPage(), this.lastChipPage()) * 10;
    return this.chips().slice(start, start + 10);
  });

  pageChips(direction: number): void {
    this.chipPage.set(Math.max(0, Math.min(this.chipPage() + direction, this.lastChipPage())));
  }

  readonly canJump = input(false);
  readonly nextLabel = input.required<string>();

  readonly cycleSpeed = output<void>();
  readonly move = output<number>();
  readonly climb = output<-1 | 0 | 1>();
  readonly releaseMove = output<void>();
  readonly releaseClimb = output<void>();
  readonly interact = output<void>();
  readonly goToNext = output<void>();
  readonly jump = output<number>();
}
