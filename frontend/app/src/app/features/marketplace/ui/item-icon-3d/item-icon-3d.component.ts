import { ChangeDetectionStrategy, Component, computed, input } from '@angular/core';

import type { ItemKind } from '@2026-p4-fe/ui';

import { Icon3dComponent } from '../../../roadmap/ui/icon-3d/icon-3d.component';
import type { ItemIconColor } from '../../data-access/item-icon';
import { ItemArtComponent } from '../item-art/item-art.component';
import { itemSpriteModel } from './item-sprite-voxels';

/**
 * Whether the market turns its items on the arcade stage (the kit's sprite given volume, on
 * trial) or draws the flat sprite. Flip to `false` to bring the flat sprites back everywhere the
 * 3D item is wired (the offer cards).
 */
export const MARKET_ART_3D = true;

/**
 * A market item as the kit's pixel-art sprite with volume, turning on the arcade stage of the
 * roadmap icons. Same contract as `GenericItemIcon` (kind, tier, variant and size), so the offer
 * views need no other data; a kind the kit has no sprite for falls back to the flat icon.
 * Decorative: the view beside it names the item.
 */
@Component({
  selector: 'app-item-icon-3d',
  imports: [ItemArtComponent, Icon3dComponent],
  template: `
    @if (model(); as model) {
      <app-icon-3d
        [model]="model"
        [size]="size()"
        [animated]="animated()"
        [upright]="true"
        [loop]="true"
        sparks="cube"
      />
    } @else {
      <app-item-art [kind]="kind()" [tier]="tier()" [color]="variant()" [size]="size()" />
    }
  `,
  styleUrl: './item-icon-3d.component.css',
  host: { 'aria-hidden': 'true' },
  changeDetection: ChangeDetectionStrategy.OnPush,
})
export class ItemIcon3dComponent {
  /** Kind of game item, as the kit names them. */
  readonly kind = input.required<ItemKind>();
  /** Strength tier, clamped to the kind's range. */
  readonly tier = input(1);
  /** Colour the professor chose: a kit palette or a free tint; `default` keeps the kit's own. */
  readonly variant = input<ItemIconColor>('default');
  /** Rendered width and height in pixels. */
  readonly size = input(44);
  /** Turns on the arcade stage; still (face on) when off or under reduced motion. */
  readonly animated = input(true);

  protected readonly model = computed(() =>
    itemSpriteModel(this.kind(), this.tier(), this.variant()),
  );
}
