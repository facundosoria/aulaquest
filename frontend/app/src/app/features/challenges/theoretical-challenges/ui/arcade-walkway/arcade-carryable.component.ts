import { ChangeDetectionStrategy, Component, computed, input } from '@angular/core';

import { gapColor } from './gap-colors';

export type ArcadeCarryableKind = 'plank' | 'scroll' | 'crate' | 'altar' | 'pedestal';

@Component({
  selector: 'div[arcadeCarryable]',
  templateUrl: './arcade-carryable.component.html',
  styleUrl: './arcade-carryable.component.css',
  changeDetection: ChangeDetectionStrategy.OnPush,
})
export class ArcadeCarryableComponent {
  readonly kind = input.required<ArcadeCarryableKind>();
  readonly label = input<string | null>(null);
  readonly letter = input<string | null>(null);
  /** The number of the hole a plank belongs to, so its word is told from the other gaps'. */
  readonly gap = input<number | null>(null);
  readonly gapTint = computed(() => {
    const gap = this.gap();
    return gap === null ? null : gapColor(gap);
  });
  readonly occupant = input<string | null>(null);
  readonly skinned = input(false);
  readonly image = input<string | null>(null);
}
