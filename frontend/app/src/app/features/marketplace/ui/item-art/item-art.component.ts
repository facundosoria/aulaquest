import { ChangeDetectionStrategy, Component, computed, input } from '@angular/core';

import { GenericItemIcon, type ItemKind } from '@2026-p4-fe/ui';

import { isItemTint, type ItemIconColor } from '../../data-access/item-icon';
import {
  SPRITE_GRID,
  isTintableKind,
  itemSpriteMarkup,
  parsePixelRuns,
} from '../item-icon-3d/item-sprite';

// TODO(ui-kit#408): replace free-tint rendering with the kit tint input when available.
/**
 * A market item drawn flat, in the colour the professor chose. A kit palette is the kit's own
 * `GenericItemIcon`; a free tint redraws the kit's sprite with its ramp swapped, pixel for pixel,
 * so it is still the same artwork the rest of the platform shows.
 */
@Component({
  selector: 'app-item-art',
  imports: [GenericItemIcon],
  template: `
    @if (tintedRuns(); as runs) {
      <svg
        [attr.viewBox]="viewBox"
        [attr.width]="size()"
        [attr.height]="size()"
        shape-rendering="crispEdges"
        [attr.role]="label() ? 'img' : null"
        [attr.aria-label]="label() || null"
        [attr.aria-hidden]="label() ? null : 'true'"
      >
        @for (run of runs; track $index) {
          <rect
            [attr.x]="run.x"
            [attr.y]="run.y"
            [attr.width]="run.width"
            [attr.height]="run.height"
            [attr.fill]="run.color"
          />
        }
      </svg>
    } @else {
      <generic-item-icon
        [kind]="kind()"
        [tier]="tier()"
        [variant]="paletteVariant()"
        [size]="size()"
        [label]="label()"
      />
    }
  `,
  styles: `
    :host {
      display: inline-block;
      line-height: 0;
    }

    svg {
      display: block;
      image-rendering: pixelated;
    }
  `,
  changeDetection: ChangeDetectionStrategy.OnPush,
})
export class ItemArtComponent {
  /** Kind of game item, as the kit names them. */
  readonly kind = input.required<ItemKind>();
  /** Strength tier (the picked shape), clamped to the kind's range. */
  readonly tier = input(1);
  /** A kit palette or a free tint (`#rrggbb`); `default` keeps the kit's own colours. */
  readonly color = input<ItemIconColor>('default');
  /** Rendered width and height in pixels. */
  readonly size = input(32);
  /** Accessible name; empty means decorative. */
  readonly label = input('');

  protected readonly viewBox = `0 0 ${SPRITE_GRID} ${SPRITE_GRID}`;

  /** The kit's palette to hand over when the colour is not a free tint. */
  protected readonly paletteVariant = computed(() => {
    const color = this.color();
    return isItemTint(color) ? 'default' : color;
  });

  /** Pixel runs of the tinted sprite; nothing when the kit draws the item itself. */
  protected readonly tintedRuns = computed(() => {
    const color = this.color();
    if (!isItemTint(color) || !isTintableKind(this.kind())) return null;
    const markup = itemSpriteMarkup(this.kind(), this.tier(), color);
    return markup ? parsePixelRuns(markup) : null;
  });
}
