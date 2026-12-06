import { ChangeDetectionStrategy, Component, computed, input } from '@angular/core';
import { ArcadeSize, ArcadeTone, Tone, toTone } from '../types';

/** Badge showing a player level. */
@Component({
  selector: 'generic-level-badge',
  changeDetection: ChangeDetectionStrategy.OnPush,
  templateUrl: './level-badge.html',
  styleUrl: './level-badge.css',
  host: {
    '[attr.aria-label]': 'ariaLabel()',
    '[class]': 'hostClass()',
  },
})
export class GenericLevelBadge {
  /** Level number to display. */
  readonly level = input.required<number>();
  readonly size = input<ArcadeSize>('md');
  readonly tone = input<Tone, ArcadeTone>('gold', { transform: toTone });

  /** Accessible term that introduces the level, also shown as the visible prefix. */
  readonly levelLabel = input('Nivel');

  /** Accessible name of the badge. */
  readonly ariaLabel = computed(() => `${this.levelLabel()} ${this.level()}`);
  /** Host classes derived from the tone and the size. */
  readonly hostClass = computed(() => `tone-${this.tone()} size-${this.size()}`);
}
