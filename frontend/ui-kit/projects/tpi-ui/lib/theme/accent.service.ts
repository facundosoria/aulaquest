import { DestroyRef, Injectable, effect, inject, signal, untracked } from '@angular/core';
import { ThemeName } from '../types';
import { AppearanceService } from './appearance.service';
import { readStored, writeStored } from './storage';
import { ThemeService } from './theme.service';
import { ensureContrast, mix, normalizeHex, readableFill, withAlpha } from './accent-color';

const STORAGE_KEY = 'generic-ui-accent';
/** Attribute the app writes on `<html>` for the color blind palette (see `vision.md`). */
const VISION_ATTRIBUTE = 'data-vision';

/**
 * Surfaces of each theme the accent has to stay readable on, and the focus glow alpha of each
 * appearance. Arcade and sober share the surfaces. Mirror `theme.css`; the spec reads them from
 * there, so a drift fails it.
 */
const SURFACES: Record<
  ThemeName,
  {
    app: string;
    surface: string;
    alt: string;
    rail: string;
    glow: number;
    soberGlow: number;
    /** Sober `--badge-bg` over `--bg-surface`, the background of selected rows. */
    soberBadge: string;
  }
> = {
  light: {
    app: '#dce3ed',
    surface: '#eef2f7',
    alt: '#d3dbe7',
    rail: '#1e293b',
    glow: 0.45,
    soberGlow: 0.35,
    soberBadge: '#eff6ff',
  },
  dark: {
    app: '#0f1117',
    surface: '#161922',
    alt: '#1e222d',
    rail: '#12141c',
    glow: 0.35,
    soberGlow: 0.35,
    soberBadge: '#1c2942',
  },
};

/** Minimum contrast of the brand colour used as text, border or outline (WCAG 1.4.11). */
const MIN_UI_CONTRAST = 3;
/** Minimum contrast of text on a tinted badge or on the accent fill (WCAG 1.4.3). */
const MIN_TEXT_CONTRAST = 4.5;

/** Strongest tint of the fill behind a selected state (`.tpi-row-selected` in `kit.css`). */
const SELECTED_TINT = 0.22;

/**
 * Every property this service may write on `<html>`: all of them for a personal accent or brand in
 * arcade, the first seven for the brand in sober.
 */
const ACCENT_PROPERTIES = [
  '--accent-primary',
  '--accent-primary-text',
  '--accent-primary-fill',
  '--on-accent-primary',
  '--border-highlight',
  '--focus-ring-color',
  '--focus-glow',
  '--badge-bg',
  '--badge-text',
  '--badge-border',
  '--sidebar-active',
  '--sidebar-bg',
] as const;

/**
 * Manages a user-chosen accent colour of the arcade appearance and an organization brand colour,
 * which also applies in sober.
 *
 * The chosen colour is the fill of buttons and badges. The tokens that are read as text, border
 * or outline (`--accent-primary`, `--border-highlight`, `--focus-ring-color`, `--sidebar-active`,
 * badge text) are
 * moved lighter or darker, keeping the hue, until they reach WCAG AA against the surfaces of the
 * active theme, and `--on-accent-primary` is whichever of white or near black reads best on the
 * fill (the fill itself is nudged only when neither reaches 4.5:1). A colour that already passes
 * is used as it is. Text accents are checked against the app background, the surface and the
 * alternate surface, and the rail accent against the tinted rail. The personal accent does
 * nothing in the `sober` appearance, which keeps its own palette.
 *
 * The app can also give an organization colour with `setBrand`. It is branding, not a
 * preference: in arcade it is used while there is no personal accent, and in `sober` it is
 * written on a restrained subset of tokens (primary, its text, fill, text on the fill, highlight
 * border, focus ring and focus glow) with the same contrast rules. Rail and badges keep the sober palette.
 * It is not persisted.
 *
 * Nothing is written while `<html>` has `data-vision="colorblind"`, neither the personal accent
 * nor the brand: any colour could clash with the success and danger of the color blind palette,
 * and that accessibility need wins over branding, so the theme's own primary is used. Both come
 * back when the attribute goes away.
 *
 * Writes inline custom properties on `<html>`, so it takes precedence over `PaletteService`.
 * It is applied again when the theme changes. `null` means the theme's own accent. The saved
 * colour persists in `localStorage`. Safe to use during server-side rendering.
 *
 * @example
 * ```ts
 * private readonly accent = inject(AccentService);
 * this.accent.preview('#10b981'); // live, not saved
 * this.accent.set('#10b981'); // applied and saved
 * this.accent.reset(); // back to the theme's accent
 * this.accent.setBrand('#7c3aed'); // organization colour, also in sober
 * ```
 */
@Injectable({ providedIn: 'root' })
export class AccentService {
  private readonly themeService = inject(ThemeService);
  private readonly appearanceService = inject(AppearanceService);

  private readonly savedAccent = signal<string | null>(this.read());
  private readonly activeAccent = signal<string | null>(this.savedAccent());
  private readonly brandColor = signal<string | null>(null);
  // The app owns the color blind preference and only writes the attribute, so it is observed.
  private readonly colorBlind = signal(this.readColorBlind());
  // What is currently written on `<html>`, so an unchanged state is not computed twice.
  private applied: string | null = null;

  /** Saved accent as `#rrggbb`, or `null` for the theme's own accent. Change it with `set`. */
  readonly accent = this.savedAccent.asReadonly();
  /** Colour on screen: the saved one, or the one being previewed. */
  readonly active = this.activeAccent.asReadonly();
  /** Organization colour as `#rrggbb`, or `null`. Change it with `setBrand`. */
  readonly brand = this.brandColor.asReadonly();

  constructor() {
    // Recomputed when the theme, the appearance or the color blind attribute changes. The public
    // methods apply synchronously themselves, so `apply` runs untracked and the accent and brand
    // signals do not trigger a second pass.
    effect(() => {
      this.themeService.theme();
      this.appearanceService.appearance();
      this.colorBlind();
      untracked(() => this.apply());
    });
    this.observeColorBlind();
  }

  /**
   * Shows `hex` without saving it. Ignored when it is not a hex colour.
   * @param hex Hex colour of three or six digits, `#` optional (not CSS `rgb()`).
   */
  preview(hex: string): void {
    const value = normalizeHex(hex);
    if (!value) return;
    this.activeAccent.set(value);
    this.apply();
  }

  /**
   * Applies `hex` and saves it. Ignored when it is not a hex colour.
   * @param hex Hex colour of three or six digits, `#` optional (not CSS `rgb()`).
   */
  set(hex: string): void {
    const value = normalizeHex(hex);
    if (!value) return;
    this.savedAccent.set(value);
    this.activeAccent.set(value);
    this.apply();
    this.write(value);
  }

  /** Drops the custom accent and goes back to the theme's own. */
  reset(): void {
    this.savedAccent.set(null);
    this.activeAccent.set(null);
    this.apply();
    this.write(null);
  }

  /**
   * Sets the organization colour. Unlike the personal accent it also applies in the `sober`
   * appearance. Not saved. `null`, an empty string or anything that is not a hex colour clears
   * it, so switching to an organization without a valid colour never keeps the previous one.
   * @param hex Hex colour of three or six digits, `#` optional (not CSS `rgb()`), or `null`.
   */
  setBrand(hex: string | null): void {
    this.brandColor.set(normalizeHex(hex));
    this.apply();
  }

  /** Puts back the saved accent, discarding an unsaved preview. */
  discardPreview(): void {
    this.activeAccent.set(this.savedAccent());
    this.apply();
  }

  private apply(): void {
    if (typeof document === 'undefined') return;
    const style = document.documentElement.style;
    const theme = this.themeService.theme();
    const sober = this.appearanceService.appearance() === 'sober';
    // Sober ignores the personal accent; the brand is the fallback in arcade.
    const hex = this.colorBlind()
      ? null
      : sober
        ? this.brandColor()
        : (this.activeAccent() ?? this.brandColor());
    const key = hex ? `${sober ? 'sober' : 'arcade'}|${theme}|${hex}` : null;
    if (key === this.applied) return;
    this.applied = key;
    const tokens = hex ? this.tokens(hex, theme, sober) : {};
    // Only what is not rewritten is removed, so a live colour drag only sets properties.
    ACCENT_PROPERTIES.forEach(name => {
      const value = tokens[name];
      if (value) style.setProperty(name, value);
      else style.removeProperty(name);
    });
  }

  private tokens(
    hex: string,
    theme: ThemeName,
    sober: boolean,
  ): Partial<Record<(typeof ACCENT_PROPERTIES)[number], string>> {
    const { app, surface, alt, rail, glow, soberGlow, soberBadge } = SURFACES[theme];
    const direction = theme === 'light' ? 'darker' : 'lighter';
    const { fill, on } = readableFill(hex);
    // Moving in one direction only, so passing a later surface keeps the earlier ones passing.
    const onSurfaces = (min: number, ...extra: string[]): string =>
      [app, surface, alt, ...extra].reduce(
        (color, bg) => ensureContrast(color, bg, min, direction),
        hex,
      );
    // Selected states tint their background with the fill and mark it with this colour.
    const ui = onSurfaces(MIN_UI_CONTRAST, mix(fill, surface, SELECTED_TINT));
    const base = {
      '--accent-primary': ui,
      '--accent-primary-fill': fill,
      '--on-accent-primary': on,
      '--border-highlight': ui,
      // The ring defaults to the fill, which is not contrast-checked against the surfaces.
      '--focus-ring-color': ui,
      '--focus-glow': withAlpha(hex, sober ? soberGlow : glow),
    };
    // Sober keeps its own badges and rail, so its text has to read on its own badge tint, which
    // selected rows use as background.
    if (sober) {
      return { ...base, '--accent-primary-text': onSurfaces(MIN_TEXT_CONTRAST + 0.3, soberBadge) };
    }
    // Also used as small text (badges, unit ribbon) over a surface tinted with the accent, which is
    // closer to the text than the plain surface. The ribbon tint (8%) is lighter than the badge's,
    // so checking the badge covers both.
    const badgeAlpha = theme === 'light' ? 0.12 : 0.16;
    const text = ensureContrast(
      onSurfaces(MIN_TEXT_CONTRAST + 0.3),
      mix(hex, surface, badgeAlpha),
      MIN_TEXT_CONTRAST + 0.3,
      direction,
    );
    // Very light colours wash the rail out, so they get less of it. The rail is dark in both
    // themes, so its active item only ever needs to get lighter.
    const railTint = on === '#ffffff' ? 22 : 14;
    const tintedRail = mix(hex, rail, railTint / 100);
    return {
      ...base,
      '--accent-primary-text': text,
      '--badge-bg': withAlpha(hex, badgeAlpha),
      '--badge-text': text,
      '--badge-border': withAlpha(hex, 0.35),
      '--sidebar-active': ensureContrast(hex, tintedRail, MIN_UI_CONTRAST, 'lighter'),
      '--sidebar-bg': `color-mix(in srgb, ${hex} ${railTint}%, ${rail})`,
    };
  }

  private readColorBlind(): boolean {
    if (typeof document === 'undefined') return false;
    return document.documentElement.getAttribute(VISION_ATTRIBUTE) === 'colorblind';
  }

  private observeColorBlind(): void {
    if (typeof document === 'undefined' || typeof MutationObserver === 'undefined') return;
    const observer = new MutationObserver(() => this.colorBlind.set(this.readColorBlind()));
    observer.observe(document.documentElement, { attributeFilter: [VISION_ATTRIBUTE] });
    inject(DestroyRef).onDestroy(() => observer.disconnect());
  }

  private read(): string | null {
    return normalizeHex(readStored(STORAGE_KEY));
  }

  private write(hex: string | null): void {
    writeStored(STORAGE_KEY, hex);
  }
}
