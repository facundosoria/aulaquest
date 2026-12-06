import {
  ChangeDetectionStrategy,
  Component,
  computed,
  effect,
  input,
  output,
  signal,
  untracked,
} from '@angular/core';

import {
  type GenericAchievementBadge,
  GenericButton,
  GenericInsigniaIcon,
  GenericModal,
} from '@2026-p4-fe/ui';

import { OverlayFocusDirective } from '../../../../core/a11y/overlay-focus.directive';
import { TPipe } from '../../../../core/i18n';
import type { Biome } from '../../data-access/roadmap/biomes';
import { BadgeWorldPanelComponent } from './badge-world-panel.component';

/**
 * Accessible badge-award celebration shared by the live event and the badges page fallback.
 * One badge gets the stage; several that piled up unseen are shown one at a time in a carousel.
 * In the 3D roadmap it is a card in the colours of the biome of the badge's unit, as in the
 * world; elsewhere it is the plain kit modal.
 */
@Component({
  selector: 'app-badge-celebration',
  imports: [
    BadgeWorldPanelComponent,
    GenericButton,
    GenericInsigniaIcon,
    GenericModal,
    OverlayFocusDirective,
    TPipe,
  ],
  templateUrl: './badge-celebration.component.html',
  styleUrl: './badge-celebration.component.css',
  changeDetection: ChangeDetectionStrategy.OnPush,
})
export class BadgeCelebrationComponent {
  readonly open = input(false);
  /** `world` is the look of the 3D roadmap; `simple` is the plain modal. */
  readonly variant = input<'world' | 'simple'>('simple');
  readonly badges = input<GenericAchievementBadge[]>([]);
  /** Biome of the unit of each badge's node, by badge id; a badge without one gets the forest. */
  readonly biomes = input<Readonly<Record<string, Biome>>>({});
  readonly openChange = output<boolean>();
  readonly viewBadges = output<void>();

  /** Decorative pieces are hidden from assistive technology and reduced-motion users. */
  protected readonly confetti = Array.from({ length: 18 }, (_, index) => index);

  protected readonly position = signal(0);
  protected readonly hasMany = computed(() => this.badges().length > 1);
  protected readonly current = computed<GenericAchievementBadge | undefined>(() => {
    const list = this.badges();
    return list[Math.min(this.position(), list.length - 1)];
  });

  constructor() {
    // Every time the celebration opens or its badges change, it starts from the first one.
    effect(() => {
      this.open();
      this.badges();
      untracked(() => this.position.set(0));
    });
  }

  protected close(): void {
    this.openChange.emit(false);
  }

  protected go(step: number): void {
    const total = this.badges().length;
    if (total < 2) return;
    this.position.update(value => (value + step + total) % total);
  }
}
