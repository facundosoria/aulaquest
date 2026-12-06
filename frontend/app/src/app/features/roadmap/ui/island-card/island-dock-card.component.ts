import { ChangeDetectionStrategy, Component, computed, input, output } from '@angular/core';

import { GenericButtonStyle } from '@2026-p4-fe/ui';

import { TPipe } from '../../../../core/i18n';
import type { Section } from '../../domain/world-gen/world-types';
import { islandImage, islandLook, islandMotion } from './island-look';
import { IslandDockInfoComponent } from './island-dock-info.component';
import { IslandDockStageComponent } from './island-dock-stage.component';

/**
 * The card of an island of the archipelago: a slab of the stone of its biome with its ornament
 * growing over the corners, the emblem of the island glowing on the left, how much of it the
 * student has done, and a big button to go in.
 */
@Component({
  selector: 'app-island-dock-card',
  imports: [GenericButtonStyle, IslandDockInfoComponent, IslandDockStageComponent, TPipe],
  changeDetection: ChangeDetectionStrategy.OnPush,
  template: `
    <aside
      class="island-card"
      [class.locked]="!!lockedMessage()"
      [class.complete]="complete()"
      aria-live="polite"
      [style]="look()"
      [attr.data-biome]="section().biome ?? 'meadow'"
    >
      <!-- The slab of stone: a layer of its own, so its shadow is not painted again with every move
           of the things that animate over it. -->
      <span class="island-slab" aria-hidden="true"></span>
      <!-- What the biome makes of the slab: an effect that moves over it, and a fringe on its edge. -->
      <span class="island-fx" aria-hidden="true"></span>
      <span class="island-fringe" aria-hidden="true"></span>
      <!-- Drawings of the biome over the face: cobwebs and bats in the cemetery. -->
      <span class="island-trim" aria-hidden="true"></span>
      @if (complete()) {
        <!-- A finished island: a shine runs over its gold rim from time to time. -->
        <span class="island-gold" aria-hidden="true"></span>
      }
      <!-- The weather of the biome: snow, embers, petals, stars... drifting over the stone. -->
      <span class="island-motes" aria-hidden="true" [class.falling]="falling()">
        @for (mote of motes; track mote) {
          <i [style.--i]="mote"></i>
        }
      </span>
      @if (lockedMessage()) {
        <!-- Fog veil of a unit the student cannot enter yet: a token-built layer, never plain
             opacity, so it disappears the moment the unit unlocks. -->
        <span class="island-fog" aria-hidden="true"></span>
      }
      <span class="island-flora" aria-hidden="true"></span>
      @if (orderLabel(); as label) {
        <!-- The place on the route, on a ribbon over the top edge: "Unit 3 of 5" -->
        <span class="island-ribbon">{{ label }}</span>
      }
      <div class="island-row">
        <app-island-dock-stage
          [image]="image()"
          [complete]="complete()"
          [locked]="!!lockedMessage()"
        />

        <app-island-dock-info
          class="island-info"
          [class.complete]="complete()"
          [section]="section()"
          [complete]="complete()"
          [visited]="visited()"
          [total]="total()"
          [passed]="passed()"
          [showStars]="showStars()"
          [lockedMessage]="lockedMessage()"
        />

        <button
          genericButton
          variant="primary"
          class="island-enter"
          type="button"
          [disabled]="!!lockedMessage()"
          (click)="enter.emit()"
        >
          @if (lockedMessage()) {
            <span>{{ 'islandCard.locked' | t }}</span>
          } @else {
            <span>{{ complete() ? ('islandCard.review' | t) : label() }}</span>
          }
        </button>
      </div>
    </aside>
  `,
  styleUrl: './island-dock-card.component.css',
})
export class IslandDockCardComponent {
  readonly section = input.required<Section>();

  readonly complete = input(false);
  readonly visited = input(0);
  readonly total = input(0);
  readonly passed = input(0);
  readonly showStars = input(true);
  /** The colours of the biome of the unit. */
  protected readonly look = computed(() => islandLook(this.section().biome, this.complete()));
  /** Whether the specks of the weather fall (snow, petals) or rise (embers, sparks). */
  protected readonly falling = computed(() => islandMotion(this.section().biome) === 'fall');
  /** The specks of the weather. */
  protected readonly motes = Array.from({ length: 14 }, (_, index) => index);
  /** The image of the biome, in the emblem. */
  protected readonly image = computed(() => islandImage(this.section().biome));
  readonly label = input('');
  /** Place on the route, e.g. "Unit 3 of 5": the number the path shows over the island. */
  readonly orderLabel = input<string | null>(null);
  /** Set when the unit cannot be entered yet: says which units to complete and blocks entering. */
  readonly lockedMessage = input<string | null>(null);
  readonly enter = output<void>();
}
