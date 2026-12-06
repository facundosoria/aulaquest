import { ChangeDetectionStrategy, Component, computed, input } from '@angular/core';

import { LAVA_CURTAIN_SOURCES } from './lava-curtain';

/** The altar keeps the approved approach point; the curtain lives outside the world layer. */
@Component({
  selector: 'app-arcade-lava-finale',
  templateUrl: './arcade-lava-finale.component.html',
  styleUrl: './arcade-lava-finale.component.css',
  changeDetection: ChangeDetectionStrategy.OnPush,
  host: { 'aria-hidden': 'true' },
})
export class ArcadeLavaFinaleComponent {
  readonly active = input(false);
  readonly preloadSources = LAVA_CURTAIN_SOURCES;
  readonly sceneHeight = input(360);
  readonly petSize = input(80);
  readonly scale = computed(() => Math.min(1.4, this.sceneHeight() / 440));
  readonly altarX = computed(() => this.petSize() / 2 + 148 * this.scale());
  readonly source = computed(
    () =>
      'assets/theoretical-challenges/arcade/lava/titan/v2/altar/' +
      (this.active() ? 'altar_glow.png' : 'altar_idle.png'),
  );
}
