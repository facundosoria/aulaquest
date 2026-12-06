import { ChangeDetectionStrategy, Component, computed, input } from '@angular/core';

import { TPipe } from '../../../../core/i18n';
import { isContentStretch } from '../../domain/world-gen/from-nodes';
import type { Section } from '../../domain/world-gen/world-types';

/** The title, description and progress details shown in the island dock card. */
@Component({
  selector: 'app-island-dock-info',
  imports: [TPipe],
  changeDetection: ChangeDetectionStrategy.OnPush,
  template: `
    @if (section().description; as description) {
      <span class="island-tip" id="island-tip" role="tooltip">
        <strong class="island-tip-title">{{ section().title }}</strong>
        <span class="island-tip-text">{{ description }}</span>
      </span>
    }
    <div
      class="island-head"
      [attr.tabindex]="section().description ? 0 : null"
      [attr.aria-describedby]="section().description ? 'island-tip' : null"
    >
      <h2 class="island-title">{{ section().title }}</h2>
    </div>
    @if (showStars()) {
      <div
        class="island-progress"
        role="progressbar"
        aria-valuemin="0"
        [attr.aria-valuemax]="starsTotal()"
        [attr.aria-valuenow]="starsDone()"
        [attr.aria-label]="'islandCard.stars' | t: { visited: starsDone(), total: starsTotal() }"
      >
        <span class="island-track" [style.--p]="percent()">
          <span class="island-bar" aria-hidden="true" [style.--n]="segments()">
            <span class="island-bar-fill" [style.width.%]="percent()"></span>
          </span>
          <span class="island-star-badge" aria-hidden="true">
            <img class="island-star-icon" src="assets/roadmap/ui/star.svg" alt="" />
          </span>
        </span>
        <span class="island-stars">
          {{ 'islandCard.stars' | t: { visited: starsDone(), total: starsTotal() } }}
        </span>
      </div>
    }
    @if (!lockedMessage()) {
      <div class="island-stats">
        @if (towerCount() > 0 || total() === 0) {
          @let towersText =
            'islandCard.towers'
              | t
                : {
                    n: towerCount(),
                    word: (towerCount() === 1 ? 'islandCard.towerOne' : 'islandCard.towerMany') | t,
                  };
          <span class="island-stat">
            <img class="island-icon" src="assets/roadmap/ui/tower.png" alt="" />
            {{ towersText }}
          </span>
        }
        @if (total() > 0) {
          @let contentsText =
            'islandCard.contents'
              | t
                : {
                    n: total(),
                    word: (total() === 1 ? 'islandCard.contentOne' : 'islandCard.contentMany') | t,
                  };
          <span class="island-stat">
            <img class="island-icon" src="assets/roadmap/ui/book.png" alt="" />
            {{ contentsText }}
          </span>
        }
        @if (section().parentTitle; as unit) {
          @let zone = 'islandCard.zoneOf' | t: { name: unit };
          <span class="island-stat">
            <img class="island-icon" src="assets/roadmap/ui/zone.png" alt="" />
            <span class="island-zone" [attr.title]="zone">{{ zone }}</span>
          </span>
        } @else if (section().zoneCount; as zones) {
          @let zonesText =
            (zones === 1 ? 'islandCard.zoneOne' : 'islandCard.zoneMany') | t: { n: zones };
          <span class="island-stat">
            <img class="island-icon" src="assets/roadmap/ui/zone.png" alt="" />
            {{ zonesText }}
          </span>
        }
      </div>
    }
    @if (lockedMessage(); as message) {
      <div class="island-lock" role="status">
        <p class="island-lock-reason" [attr.title]="message">{{ message }}</p>
      </div>
    }
  `,
  styleUrl: './island-dock-info.component.css',
})
export class IslandDockInfoComponent {
  readonly section = input.required<Section>();
  readonly complete = input(false);
  readonly visited = input(0);
  readonly total = input(0);
  readonly passed = input(0);
  readonly showStars = input(true);
  readonly lockedMessage = input<string | null>(null);

  protected readonly towerCount = computed(
    () => this.section().modules.filter(module => !isContentStretch(module.id)).length,
  );
  protected readonly starsDone = computed(() => this.visited() + this.passed());
  protected readonly starsTotal = computed(() => this.total() + this.towerCount());
  protected readonly segments = computed(() => (this.starsTotal() <= 24 ? this.starsTotal() : 0));
  protected readonly percent = computed(() =>
    this.starsTotal() > 0 ? Math.round((this.starsDone() / this.starsTotal()) * 100) : 0,
  );
}
