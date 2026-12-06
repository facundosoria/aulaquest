import { ChangeDetectionStrategy, Component, computed, inject, input } from '@angular/core';
import { AppearanceService } from '../theme/appearance.service';
import { LINE_ICONS, PIXEL_ICONS } from './icon-data';
import { DECORATIVE_ICON_NAMES, GenericIconName } from './icon-names';

/** Line icons drawn filled so they stay distinguishable from their outlined counterpart. */
const LINE_FILLED = new Set<GenericIconName>(['heart']);

/**
 * Pixel-art icons are drawn on a 24-unit grid. Strokes stay even only when one grid unit maps to
 * a whole number of device pixels, so the arcade glyph is drawn at a multiple of 12px. 24 and 48
 * are always clean; 12 and 36 are clean for art drawn in 2-unit steps (a few icons, such as
 * `key`, use 1-unit steps).
 */
export const GENERIC_ICON_CLEAN_SIZES: readonly number[] = [12, 24, 36, 48];

/** Snaps a requested size to the nearest multiple of 12px (minimum 12), as drawn in arcade. */
export function snapPixelIconSize(size: number): number {
  if (!Number.isFinite(size) || size <= 12) return 12;
  return Math.round(size / 12) * 12;
}

/** Every available icon name, e.g. to list them in a picker or a gallery. */
export const GENERIC_ICON_NAMES = Object.keys(PIXEL_ICONS) as GenericIconName[];

/**
 * Renders a UI icon: 24-grid pixel art in the arcade appearance, or stroke/filled line icons in
 * the sober appearance (decorative arcade-only icons hide automatically unless opted in).
 */
@Component({
  selector: 'generic-icon',
  changeDetection: ChangeDetectionStrategy.OnPush,
  templateUrl: './icon.html',
  styleUrl: './icon.css',
  host: {
    '[style.display]': 'visible() || label() ? null : "none"',
  },
})
export class GenericIcon {
  private readonly appearance = inject(AppearanceService);

  /** Icon identifier from `GENERIC_ICON_NAMES`. */
  readonly name = input.required<GenericIconName>();
  /**
   * Size of the icon box in px; defaults to a clean size. In arcade the pixel glyph is drawn at the
   * nearest clean size (see `GENERIC_ICON_CLEAN_SIZES`) centred in this box, so layouts keep it.
   */
  readonly size = input(24);
  /** Accessible name (`role="img"` + `aria-label`); empty keeps the icon `aria-hidden="true"`. */
  readonly label = input('');
  /** Forces the monochrome outline in both appearances, including for decorative icons. */
  readonly rendering = input<'adaptive' | 'line'>('adaptive');

  readonly isSober = computed(() => this.appearance.appearance() === 'sober');
  readonly isDecorative = computed(() => DECORATIVE_ICON_NAMES.has(this.name()));
  readonly visible = computed(
    () => !this.isSober() || !this.isDecorative() || this.rendering() === 'line',
  );
  readonly useLine = computed(
    () => this.rendering() === 'line' || (this.isSober() && !this.isDecorative()),
  );
  /** Size the arcade pixel glyph is drawn at. */
  readonly pixelSize = computed(() => snapPixelIconSize(this.size()));
  readonly pixelPath = computed(() => PIXEL_ICONS[this.name()] ?? '');
  readonly lineNodes = computed(() => LINE_ICONS[this.name()] ?? []);
  readonly lineFilled = computed(() => LINE_FILLED.has(this.name()));
}
