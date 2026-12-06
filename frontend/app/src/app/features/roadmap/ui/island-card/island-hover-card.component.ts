import { ChangeDetectionStrategy, Component, computed, input } from '@angular/core';

import { TPipe } from '../../../../core/i18n';
import type { Section } from '../../domain/world-gen/world-types';
import { islandLook } from './island-look';

/**
 * The label of an island under the cursor: a pill with its name, in the material of its biome.
 * Everything else (stars, counts, the way in) is on the card of the bottom.
 */
@Component({
  selector: 'app-island-hover-card',
  imports: [TPipe],
  changeDetection: ChangeDetectionStrategy.OnPush,
  template: `
    <div
      class="hover-card"
      [class.above]="above()"
      [class.below]="!above()"
      [class.locked]="locked()"
      [style]="look()"
      [attr.data-biome]="section().biome ?? 'meadow'"
      [style.left.px]="x()"
      [style.top.px]="y()"
    >
      @if (orderLabel(); as label) {
        <!-- Place on the route, as the tab of the card of the bottom. -->
        <span class="hover-order">{{ label }}</span>
      }
      @if (locked()) {
        <svg
          class="hover-state hover-lock"
          viewBox="0 0 24 24"
          role="img"
          [attr.aria-label]="'islandCard.locked' | t"
        >
          <path
            d="M7 10V7a5 5 0 0 1 10 0v3"
            fill="none"
            stroke="currentColor"
            stroke-width="2.6"
            stroke-linecap="round"
          />
          <rect x="4.5" y="10" width="15" height="11" rx="2.5" fill="currentColor" />
          <circle cx="12" cy="15" r="1.7" fill="var(--face)" />
        </svg>
      }
      <h3 class="hover-title" [attr.title]="section().title">{{ section().title }}</h3>
      @if (complete()) {
        <svg
          class="hover-state hover-done"
          viewBox="0 0 24 24"
          role="img"
          [attr.aria-label]="'islandCard.completeShort' | t"
        >
          <circle cx="12" cy="12" r="11" fill="#f2b01e" stroke="#a97800" stroke-width="1.5" />
          <path
            d="M6.5 12.5l3.8 3.8 7.2-8"
            fill="none"
            stroke="#4a2e00"
            stroke-width="3"
            stroke-linecap="round"
            stroke-linejoin="round"
          />
        </svg>
      }
      <!-- The tip that points at the island. -->
      <span class="hover-tip" aria-hidden="true"></span>
    </div>
  `,
  styleUrl: './island-hover-card.component.css',
})
export class IslandHoverCardComponent {
  readonly section = input.required<Section>();
  /** The colours of the biome of the unit. */
  protected readonly look = computed(() => islandLook(this.section().biome));
  readonly x = input(0);
  readonly y = input(0);
  readonly above = input(true);
  /** The unit cannot be entered yet: a lock in front of its name. */
  readonly locked = input(false);
  /** Every star of the unit is earned: a tick after its name. */
  readonly complete = input(false);
  /** Place on the route, e.g. "Unit 3 of 5": the number the path shows over the island. */
  readonly orderLabel = input<string | null>(null);
}
