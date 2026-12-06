import { ChangeDetectionStrategy, Component, computed, inject, input } from '@angular/core';
import { DomSanitizer, SafeHtml } from '@angular/platform-browser';
import { resolveItemSprite, resolveItemSpriteName } from './item-sprite-resolver';
import {
  isItemIconTint,
  isItemIconVariant,
  itemIconVariantsFor,
  ItemIconVariant,
} from './item-variants';
import type { ItemKind } from './item-icon.models';

export { ITEM_ICON_CHEST_KINDS } from './item-icon.models';
export type { ItemKind } from './item-icon.models';

const seamFillCache = new Map<string, string>();
const SPRITE_PATHS = /^(?:\s*<path d="[^"]+" fill="#[0-9a-f]{6}" \/>)+\s*$/i;

/** Covers fractional-pixel gaps for the library's filled-path sprites. */
function withSeamFill(markup: string): string {
  if (!SPRITE_PATHS.test(markup)) return markup;
  const silhouette = [...markup.matchAll(/\bd="([^"]+)"/g)].map(match => match[1]).join('');
  const underlay = markup.replace(
    /fill="(#[0-9a-f]{6})"/gi,
    'fill="$1" stroke="$1" stroke-width="0.5"',
  );
  return `<g clip-path="path('${silhouette}') view-box">${underlay}</g>` + markup;
}

/** Pixel-art game item. Tiered kinds select a sprite based on the item's strength. */
@Component({
  selector: 'generic-item-icon',
  changeDetection: ChangeDetectionStrategy.OnPush,
  template: `<svg
    viewBox="0 0 20 20"
    shape-rendering="crispEdges"
    [attr.width]="size()"
    [attr.height]="size()"
    [attr.role]="label() ? 'img' : null"
    [attr.aria-label]="label() || null"
    [attr.aria-hidden]="label() ? null : 'true'"
    [innerHTML]="markup()"
  ></svg>`,
  styles: `
    :host {
      display: inline-flex;
    }
  `,
})
export class GenericItemIcon {
  private readonly sanitizer = inject(DomSanitizer);

  /** Kind of game item to draw; chest kinds and `ai-token` ignore `tier`. */
  readonly kind = input.required<ItemKind>();
  /** Strength tier, clamped to the kind's supported range; ignored by untiered kinds. */
  readonly tier = input<number | undefined>(1);
  /**
   * Colour design for chest kinds, `heart`, `shield`, `xp-boost`, `coins-boost` and `ai-token`. `default`
   * keeps the original artwork; other kinds and unknown values are ignored. See `ITEM_ICON_VARIANTS`.
   */
  readonly variant = input<ItemIconVariant>('default');
  /** Optional six-digit hex tint; valid values override `variant`, invalid values fall back to it. */
  readonly tint = input<string | undefined>(undefined);
  /** Rendered SVG width and height in pixels. */
  readonly size = input(32);
  /** Accessible name; empty means decorative. */
  readonly label = input('');

  readonly spriteName = computed(() => resolveItemSpriteName(this.kind(), this.tier()));

  // Sprites are constant library strings, never user input, so trusting them is safe.
  readonly markup = computed<SafeHtml>(() => {
    const kind = this.kind();
    const spriteName = this.spriteName();
    const variant = this.variant();
    const supportedVariant = isItemIconVariant(variant) ? variant : 'default';
    const tint = this.tint();
    const supportsTint = itemIconVariantsFor(kind).length > 1;
    const supportedTint = supportsTint && isItemIconTint(tint) ? tint.toLowerCase() : undefined;
    const resolveMarkup = () =>
      withSeamFill(
        resolveItemSprite(kind, {
          tier: this.tier(),
          variant: supportedVariant,
          tint: supportedTint,
        }),
      );
    if (supportedTint) {
      return this.sanitizer.bypassSecurityTrustHtml(resolveMarkup());
    }
    const cacheKey = `${kind}:${spriteName}:${supportedVariant}`;
    let filled = seamFillCache.get(cacheKey);
    if (filled === undefined) {
      filled = resolveMarkup();
      seamFillCache.set(cacheKey, filled);
    }
    return this.sanitizer.bypassSecurityTrustHtml(filled);
  });
}
