import { ChangeDetectionStrategy, Component, computed, input } from '@angular/core';

import { GenericBadge, GenericCard, ItemKind, Tone } from '@2026-p4-fe/ui';

import type { ItemIconColor } from '../../data-access/item-icon';
import type { RobotSkinId } from '../../data-access/robot-skin';
import { ItemArtComponent } from '../item-art/item-art.component';
import { ItemIcon3dComponent } from '../item-icon-3d/item-icon-3d.component';
import { RobotSkinIconComponent } from '../robot-skin-icon/robot-skin-icon.component';

/**
 * Visual shell of a marketplace item card: category chip and optional status, a compact icon
 * module tinted with the category colour, name, effect and a transactional footer. It composes
 * the kit card and holds no logic: the professor's catalog, the student's shop and the editor
 * preview feed it their own facts, notes and actions through content projection.
 *
 * Slots: `[badges]` (extra chips such as a deal), `[heading]` (replaces the plain name, e.g.
 * with a pending placeholder), `[overlay]` (a control that stretches over the whole card, placed first so it comes
 * first in keyboard order), `[notes]`, `[facts]` (price and stock) and `[actions]`.
 *
 * TODO(ui-kit#378): replace with the GenericOfferCard art-less variant once it ships.
 */
@Component({
  selector: 'app-market-item-card',
  imports: [
    GenericBadge,
    GenericCard,
    ItemArtComponent,
    ItemIcon3dComponent,
    RobotSkinIconComponent,
  ],
  template: `
    <generic-card padding="none" [fill]="true" [stack]="true">
      <div [class]="itemClass()" [style.--slot]="slotSize()">
        <ng-content select="[overlay]" />
        <div class="item-top">
          <div class="item-icon">
            @if (robotSkin(); as skin) {
              <app-robot-skin-icon [skin]="skin" [size]="iconSize()" />
            } @else if (art3d()) {
              <app-item-icon-3d
                [kind]="kind()"
                [tier]="tier() ?? 1"
                [variant]="variant()"
                [size]="iconSize()"
              />
            } @else {
              <app-item-art
                [kind]="kind()"
                [tier]="tier() ?? 1"
                [color]="variant()"
                [size]="iconSize()"
              />
            }
          </div>
          <div class="item-badges">
            <generic-badge size="sm" appearance="soft" [tone]="tone()">
              {{ typeLabel() }}
            </generic-badge>
            @if (statusLabel(); as status) {
              <generic-badge
                class="item-status"
                size="sm"
                appearance="outline"
                [tone]="statusTone()"
              >
                {{ status }}
              </generic-badge>
            }
            <ng-content select="[badges]" />
          </div>
          <h3 class="item-name" [title]="name()">
            <ng-content select="[heading]">{{ name() }}</ng-content>
          </h3>
        </div>

        @if (effect()) {
          <p class="item-effect" [title]="effect()">{{ effect() }}</p>
        }

        <div class="item-notes"><ng-content select="[notes]" /></div>

        <div class="item-foot">
          <div class="item-facts"><ng-content select="[facts]" /></div>
          <div class="item-actions"><ng-content select="[actions]" /></div>
        </div>
      </div>
    </generic-card>
  `,
  styleUrl: './market-item-card.component.css',
  changeDetection: ChangeDetectionStrategy.OnPush,
  host: { '[class.is-static]': '!interactive()' },
})
export class MarketItemCardComponent {
  /** Whole name of the offer: the heading's text unless `[heading]` replaces it, and its tooltip. */
  readonly name = input.required<string>();
  /** Label of the category chip. */
  readonly typeLabel = input.required<string>();
  /** Category colour of the chip and of the icon module. */
  readonly tone = input<Tone>('primary');
  readonly kind = input.required<ItemKind>();
  readonly tier = input<number | undefined>(undefined);
  readonly variant = input<ItemIconColor>('default');
  /** A robot skin: the icon is the recoloured IDE robot instead of a kit sprite. */
  readonly robotSkin = input<RobotSkinId | null>(null);
  /** Draws the icon as the 3D item on trial (`app-item-icon-3d`) instead of the kit's flat sprite. */
  readonly art3d = input(false);
  readonly effect = input('');
  /** `compact` is the dense tile of the storefront; `full` has room for more text. */
  readonly density = input<'full' | 'compact'>('full');
  /** Not on sale (paused, expired, or not going live): the icon loses its colour. */
  readonly paused = input(false);
  /** Publication status as text; the professor's cards only. */
  readonly statusLabel = input<string | null>(null);
  readonly statusTone = input<Tone>('neutral');
  /** Cuts the name at two lines with an ellipsis (the full name stays in its title). */
  readonly clampName = input(true);
  /** Whether the card answers the pointer with a hover lift; off when nothing on it can be clicked. */
  readonly interactive = input(true);

  /**
   * Size of the item drawing in pixels, for a card shown alone (an editor preview); its frame grows
   * with it. Empty keeps the size of the density.
   */
  readonly artSize = input<number | null>(null);

  protected readonly iconSize = computed(
    () => this.artSize() ?? (this.density() === 'compact' ? 42 : 52),
  );
  /** Frame of the drawing, 1.3 times the drawing as the density frames do; empty keeps the CSS one. */
  protected readonly slotSize = computed(() => {
    const size = this.artSize();
    return size === null ? null : `${Math.round(size * 1.3)}px`;
  });
  protected readonly itemClass = computed(() =>
    [
      'item',
      `density-${this.density()}`,
      `tone-${this.tone()}`,
      this.paused() ? 'is-paused' : '',
      this.clampName() ? 'clamp-name' : '',
    ]
      .filter(Boolean)
      .join(' '),
  );
}
