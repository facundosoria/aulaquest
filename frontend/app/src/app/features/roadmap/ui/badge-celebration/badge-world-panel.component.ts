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
import { CdkTrapFocus } from '@angular/cdk/a11y';

import {
  type GenericAchievementBadge,
  GenericButtonStyle,
  GenericIcon,
  GenericIconButton,
} from '@2026-p4-fe/ui';

import { TPipe } from '../../../../core/i18n';
import { biomeStyle } from '../../data-access/badges/badge-biome';
import type { Biome } from '../../data-access/roadmap/biomes';
import { BadgeWorldStageComponent } from './badge-world-stage.component';

/**
 * The celebration of the 3D roadmap: a card in the colours of the biome of the badge's unit, with
 * the medal in rays of light. It is its own dialog (the kit's modal cannot take the colours of the
 * biome), so it keeps focus inside and closes with Escape and on the backdrop; its buttons are the
 * kit's, with the tone of the biome.
 *
 * TODO(ui-kit#340): replace with GenericModal once it can take a tone from its caller.
 */
@Component({
  selector: 'app-badge-world-panel',
  imports: [
    BadgeWorldStageComponent,
    CdkTrapFocus,
    GenericButtonStyle,
    GenericIcon,
    GenericIconButton,
    TPipe,
  ],
  templateUrl: './badge-world-panel.component.html',
  styleUrl: './badge-world-panel.component.css',
  changeDetection: ChangeDetectionStrategy.OnPush,
})
export class BadgeWorldPanelComponent {
  readonly open = input(false);
  readonly badges = input<GenericAchievementBadge[]>([]);
  /** Biome of the unit of each badge's node, by badge id; a badge without one gets the forest. */
  readonly biomes = input<Readonly<Record<string, Biome>>>({});
  readonly closed = output<void>();
  readonly viewBadges = output<void>();

  protected readonly position = signal(0);
  protected readonly hasMany = computed(() => this.badges().length > 1);
  protected readonly current = computed<GenericAchievementBadge | undefined>(() => {
    const list = this.badges();
    return list[Math.min(this.position(), list.length - 1)];
  });
  protected readonly biome = computed(() => {
    const badge = this.current();
    return badge ? this.biomes()[badge.id] : undefined;
  });
  /** The colours of the card, taken from the biome of the badge on show. */
  protected readonly look = computed(() => biomeStyle(this.biome()));

  constructor() {
    // Every time the celebration opens or its badges change, it starts from the first one.
    effect(() => {
      this.open();
      this.badges();
      untracked(() => this.position.set(0));
    });
  }

  protected close(): void {
    this.closed.emit();
  }

  /** A click on the dim area closes it; a click inside the card does not. */
  protected onBackdrop(event: MouseEvent): void {
    if (event.target === event.currentTarget) this.close();
  }

  protected go(step: number): void {
    const total = this.badges().length;
    if (total < 2) return;
    this.position.update(value => (value + step + total) % total);
  }
}
