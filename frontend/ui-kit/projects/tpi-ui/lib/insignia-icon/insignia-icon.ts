import { ChangeDetectionStrategy, Component, computed, input } from '@angular/core';
import { INSIGNIA_ART, InsigniaKind } from './insignia-art';

type PaletteKey = 'a' | 'b' | 'c' | 'd';

interface Pixel {
  readonly x: number;
  readonly y: number;
  readonly key: PaletteKey;
}

// Parsed once at load time; the template only iterates.
const PIXELS = Object.fromEntries(
  Object.entries(INSIGNIA_ART).map(([kind, rows]) => [
    kind,
    rows.flatMap((row, y) =>
      [...row].flatMap((ch, x) => (ch === '.' ? [] : [{ x, y, key: ch as PaletteKey }])),
    ),
  ]),
) as Record<InsigniaKind, Pixel[]>;

/**
 * Pixel-art achievement badge (insignia), tinted from one base colour.
 * Use it for badges only; market items use `generic-item-icon`.
 *
 * @example
 * ```html
 * <generic-insignia-icon kind="trophy" color="#b87333" label="Hito de XP · Bronce" />
 * ```
 */
@Component({
  selector: 'generic-insignia-icon',
  changeDetection: ChangeDetectionStrategy.OnPush,
  template: `<svg
    class="tpi-pixel"
    viewBox="0 0 8 8"
    [attr.width]="size()"
    [attr.height]="size()"
    [attr.role]="label() ? 'img' : null"
    [attr.aria-label]="label() || null"
    [attr.aria-hidden]="label() ? null : 'true'"
  >
    @for (p of pixels(); track $index) {
      <rect
        [attr.x]="p.x"
        [attr.y]="p.y"
        width="1.02"
        height="1.02"
        [style.fill]="palette()[p.key]"
      />
    }
  </svg>`,
  styles: `
    :host {
      display: inline-flex;
      flex: none;
    }
  `,
})
export class GenericInsigniaIcon {
  /** Which art to draw. */
  readonly kind = input.required<InsigniaKind>();
  /** Base colour (any CSS colour or `var(...)`); outline and highlight derive from it. */
  readonly color = input('var(--accent-primary-fill)');
  /** Width and height in px. */
  readonly size = input(56);
  /** Accessible name; empty means decorative. */
  readonly label = input('');

  readonly pixels = computed(() => PIXELS[this.kind()]);

  readonly palette = computed<Record<PaletteKey, string>>(() => {
    const base = this.color();
    return {
      a: base,
      b: `color-mix(in srgb, ${base} 50%, #000)`,
      c: `color-mix(in srgb, ${base} 55%, #fff)`,
      d: 'var(--accent-gold-semantic-fill)',
    };
  });
}
