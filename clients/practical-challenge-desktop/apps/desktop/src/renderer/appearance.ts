import { DEFAULT_APPEARANCE, parseAppearance, type Appearance } from '../shared/appearance';
import { contrastRatio } from './contrast';
import { onLocaleChange, t } from './i18n';

/** Keep the supplied colour; choose readable labels and links for either background. */
export function readableColour(colour: string, background: string): string {
  if (contrastRatio(colour, background) >= 4.5) return colour;
  return contrastRatio('#ffffff', background) > contrastRatio('#000000', background)
    ? '#ffffff'
    : '#000000';
}

export function applyAppearance(appearance: Appearance): void {
  const root = document.documentElement;
  root.dataset.theme = appearance.theme;
  root.dataset.appearance = appearance.view;
  root.dataset.palette = appearance.palette;
  for (const name of [
    '--accent-primary',
    '--accent-primary-fill',
    '--on-accent-primary',
    '--accent-ink',
    '--accent-link',
  ]) {
    root.style.removeProperty(name);
  }
  const style = getComputedStyle(root);
  const accent = appearance.accent ?? style.getPropertyValue('--accent-primary').trim();
  if (appearance.accent !== null) {
    root.style.setProperty('--accent-primary', accent);
    root.style.setProperty('--accent-primary-fill', accent);
    root.style.setProperty('--on-accent-primary', readableColour('#ffffff', accent));
  }
  const fill = style.getPropertyValue('--accent-primary-fill').trim();
  root.style.setProperty('--accent-ink', readableColour('#ffffff', fill));
  const surface = style.getPropertyValue('--bg-surface').trim();
  const surfaceAlt = style.getPropertyValue('--bg-surface-alt').trim();
  const linkColor = readableColour(accent, surface);
  root.style.setProperty(
    '--accent-link',
    contrastRatio(linkColor, surfaceAlt) >= 4.5 ? linkColor : readableColour(accent, surfaceAlt),
  );
  root.dispatchEvent(new Event('appearancechange'));
}

/** Match the web topbar's theme button and segmented experience control. */
export function initAppearance(initialSnapshot?: string): (snapshot?: string) => void {
  const initial = parseAppearance(initialSnapshot);
  let current = initial ?? DEFAULT_APPEARANCE;
  let initialized = initial !== undefined;
  let userInteracted = false;
  const theme = document.getElementById('appearance-theme') as HTMLButtonElement;
  const icon = document.getElementById('appearance-theme-icon') as Element;
  const arcade = document.getElementById('appearance-arcade') as HTMLButtonElement;
  const sober = document.getElementById('appearance-sober') as HTMLButtonElement;
  const update = (): void => {
    applyAppearance(current);
    const label = t(current.theme === 'dark' ? 'appearance.toLight' : 'appearance.toDark');
    theme.setAttribute('aria-label', label);
    theme.title = label;
    icon.setAttribute(
      'd',
      current.theme === 'dark'
        ? 'M12 8a4 4 0 1 0 0 8 4 4 0 0 0 0-8 M12 2v2 M12 20v2 M4.93 4.93l1.41 1.41 M17.66 17.66l1.41 1.41 M2 12h2 M20 12h2 M6.34 17.66l-1.41 1.41 M19.07 4.93l-1.41 1.41'
        : 'M12 3a6 6 0 0 0 9 9 9 9 0 1 1-9-9z',
    );
    arcade.setAttribute('aria-pressed', String(current.view === 'arcade'));
    sober.setAttribute('aria-pressed', String(current.view === 'sober'));
  };
  theme.addEventListener('click', () => {
    userInteracted = true;
    current = { ...current, theme: current.theme === 'light' ? 'dark' : 'light' };
    update();
  });
  for (const [button, view] of [
    [arcade, 'arcade'],
    [sober, 'sober'],
  ] as const) {
    button.addEventListener('click', () => {
      userInteracted = true;
      current = { ...current, view };
      update();
    });
  }
  update();
  onLocaleChange(update);
  return (snapshot) => {
    // State refreshes must never undo a selection made in this window.
    if (userInteracted || initialized) return;
    initialized = true;
    current = parseAppearance(snapshot) ?? DEFAULT_APPEARANCE;
    update();
  };
}
