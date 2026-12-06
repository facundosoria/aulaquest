import { Injectable, computed, effect, inject } from '@angular/core';

import { AccentService, AppearanceService, ThemeService } from '@2026-p4-fe/ui';

import { VisionService } from '../a11y/vision.service';
import { contrastOn, moderateAccent } from './accent-color';

/**
 * What the accent tints in the sober appearance: fills, the highlight border and the focus, never
 * the text. The focus ring is listed too because the kit resolves it from the fill on `<html>`.
 */
const PROPERTIES = [
  '--accent-primary-fill',
  '--on-accent-primary',
  '--border-highlight',
  '--focus-ring-color',
  '--focus-glow',
  '--sidebar-active',
] as const;

/** Untinted rail of the arcade appearance, as the kit's theme.css draws it per theme. */
const RAIL = { light: '#1e293b', dark: '#12141c' } as const;

/**
 * The ui-kit applies a custom accent only in the arcade appearance. In the sober one this paints
 * the fills, the highlight border and the focus with it, and leaves texts and links in the theme's
 * own tone, so they always read. It writes on `<body>`, which the kit never touches, so the two
 * never undo each other; color blind mode keeps its safe palette.
 * TODO(ui-kit): drop it once AccentService covers the sober appearance.
 */
@Injectable({ providedIn: 'root' })
export class SoberAccentService {
  constructor() {
    const accent = inject(AccentService);
    const appearance = inject(AppearanceService);
    const vision = inject(VisionService);
    const theme = inject(ThemeService);

    // An accent saved before the moderation existed is moderated once, so it calms down too.
    const saved = accent.accent();
    if (saved && moderateAccent(saved) !== saved) accent.set(moderateAccent(saved));

    /** The accent to paint, or `null` when there is none or color blind mode keeps its palette. */
    const custom = computed(() => (vision.mode() === 'colorblind' ? null : accent.active()));
    effect(() => {
      if (typeof document === 'undefined') return;
      const hex = custom();
      const style = document.body.style;
      if (hex && appearance.appearance() === 'sober') {
        style.setProperty('--accent-primary-fill', hex);
        style.setProperty('--on-accent-primary', contrastOn(hex));
        style.setProperty('--border-highlight', hex);
        style.setProperty('--focus-ring-color', hex);
        style.setProperty('--focus-glow', `color-mix(in srgb, ${hex} 35%, transparent)`);
        style.setProperty('--sidebar-active', hex);
      } else if (hex) {
        // Arcade: the kit tints the whole rail with the accent, which reads heavy; the rail keeps
        // its own dark base and only the active item carries the colour.
        PROPERTIES.forEach(name => style.removeProperty(name));
        style.setProperty('--sidebar-bg', RAIL[theme.theme() === 'light' ? 'light' : 'dark']);
      } else {
        PROPERTIES.forEach(name => style.removeProperty(name));
        style.removeProperty('--sidebar-bg');
      }
    });
  }
}
