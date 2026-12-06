import { TestBed } from '@angular/core/testing';
import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest';
import { contrastRatio, mix } from './accent-color';
// @ts-expect-error Node types are not part of the spec tsconfig; the specs run in Node.
import { readFileSync } from 'node:fs';
import { AccentService } from './accent.service';
import { AppearanceService } from './appearance.service';
import { ThemeService } from './theme.service';

describe('AccentService', () => {
  const root = document.documentElement;
  const prop = (name: string): string => root.style.getPropertyValue(name);

  beforeEach(() => {
    localStorage.clear();
    root.removeAttribute('style');
    root.removeAttribute('data-theme');
    root.removeAttribute('data-appearance');
    root.removeAttribute('data-vision');
    TestBed.configureTestingModule({});
  });

  afterEach(() => {
    vi.unstubAllGlobals();
    TestBed.resetTestingModule();
    // Spec files share one document: do not leave the sober appearance behind for the next file.
    localStorage.clear();
    root.removeAttribute('data-appearance');
  });

  it('starts without a custom accent and leaves the theme untouched', () => {
    const service = TestBed.inject(AccentService);
    TestBed.tick();
    expect(service.accent()).toBeNull();
    expect(prop('--accent-primary')).toBe('');
  });

  it('applies, persists and resets an accent', () => {
    const service = TestBed.inject(AccentService);
    service.set('#10B981');
    expect(service.accent()).toBe('#10b981');
    expect(prop('--accent-primary-fill')).toBeTruthy();
    expect(localStorage.getItem('generic-ui-accent')).toBe('#10b981');

    service.reset();
    expect(service.accent()).toBeNull();
    expect(prop('--accent-primary-fill')).toBe('');
    expect(prop('--sidebar-bg')).toBe('');
    expect(localStorage.getItem('generic-ui-accent')).toBeNull();
  });

  it('previews without saving and restores the saved colour on discard', () => {
    const service = TestBed.inject(AccentService);
    service.set('#10b981');
    service.preview('#f59e0b');
    expect(prop('--accent-primary-fill')).toBe('#f59e0b');
    expect(service.accent()).toBe('#10b981');
    expect(localStorage.getItem('generic-ui-accent')).toBe('#10b981');

    service.discardPreview();
    expect(prop('--accent-primary-fill')).toBe('#10b981');
    expect(service.active()).toBe('#10b981');
    expect(prop('--accent-primary-fill')).not.toBe('#f59e0b');
  });

  it('discards a preview back to the theme accent when nothing is saved', () => {
    const service = TestBed.inject(AccentService);
    service.preview('#f59e0b');
    service.discardPreview();
    expect(prop('--accent-primary-fill')).toBe('');
  });

  it('ignores invalid colours', () => {
    const service = TestBed.inject(AccentService);
    service.set('nope');
    service.preview('nope');
    expect(service.accent()).toBeNull();
    expect(service.active()).toBeNull();
    expect(prop('--accent-primary-fill')).toBe('');
  });

  it('restores a persisted accent and ignores a corrupt one', () => {
    localStorage.setItem('generic-ui-accent', '#8b5cf6');
    expect(TestBed.inject(AccentService).accent()).toBe('#8b5cf6');

    TestBed.resetTestingModule();
    TestBed.configureTestingModule({});
    localStorage.setItem('generic-ui-accent', 'garbage');
    expect(TestBed.inject(AccentService).accent()).toBeNull();
  });

  it('keeps the chosen colour as the fill and picks a readable text colour on it', () => {
    TestBed.inject(AccentService).set('#f59e0b');
    expect(prop('--accent-primary-fill')).toBe('#f59e0b');
    expect(prop('--on-accent-primary')).toBe('#0f172a');
  });

  it('nudges a mid-tone fill so the text on it reaches AA, without changing the saved colour', () => {
    const service = TestBed.inject(AccentService);
    service.set('#0284c7');
    expect(service.accent()).toBe('#0284c7');
    expect(prop('--accent-primary-fill')).not.toBe('#0284c7');
    expect(
      contrastRatio(prop('--accent-primary-fill'), prop('--on-accent-primary')),
    ).toBeGreaterThanOrEqual(4.5);
  });

  it('darkens the text accent of a light colour on the light theme to reach AA', () => {
    TestBed.inject(ThemeService).set('light');
    TestBed.inject(AccentService).set('#fde047');
    expect(prop('--accent-primary-fill')).toBe('#fde047');
    expect(contrastRatio(prop('--accent-primary'), '#f2f4f7')).toBeGreaterThanOrEqual(3);
    expect(contrastRatio(prop('--badge-text'), '#ffffff')).toBeGreaterThanOrEqual(4.5);
  });

  it('lightens the text accent of a dark colour on the dark theme to reach AA', () => {
    TestBed.inject(ThemeService).set('dark');
    TestBed.inject(AccentService).set('#1e3a8a');
    expect(prop('--accent-primary-fill')).toBe('#1e3a8a');
    expect(contrastRatio(prop('--accent-primary'), '#0f1117')).toBeGreaterThanOrEqual(3);
    expect(contrastRatio(prop('--sidebar-active'), '#12141c')).toBeGreaterThanOrEqual(3);
  });

  it('tints the rail with the accent', () => {
    TestBed.inject(AccentService).set('#10b981');
    expect(prop('--sidebar-bg')).toContain('#10b981');
  });

  it('computes the tokens again when the theme changes', () => {
    const theme = TestBed.inject(ThemeService);
    theme.set('light');
    TestBed.inject(AccentService).set('#fde047');
    TestBed.tick();
    const lightText = prop('--accent-primary');

    theme.set('dark');
    TestBed.tick();
    expect(prop('--accent-primary')).toBe('#fde047');
    expect(prop('--accent-primary')).not.toBe(lightText);
  });

  it('keeps the text accent readable on both the app background and the surface', () => {
    TestBed.inject(ThemeService).set('dark');
    TestBed.inject(AccentService).set('#1e3a8a');
    expect(contrastRatio(prop('--accent-primary'), '#0f1117')).toBeGreaterThanOrEqual(3);
    expect(contrastRatio(prop('--accent-primary'), '#161922')).toBeGreaterThanOrEqual(3);
    expect(contrastRatio(prop('--accent-primary-text'), '#161922')).toBeGreaterThanOrEqual(4.5);
  });

  it('keeps the badge text readable on the tinted badge background in both themes', () => {
    const surfaces = { light: '#ffffff', dark: '#161922' } as const;
    const alphas = { light: 0.12, dark: 0.16 } as const;
    for (const theme of ['light', 'dark'] as const) {
      for (const hex of ['#0284c7', '#ef4444', '#3b82f6', '#8b5cf6']) {
        TestBed.inject(ThemeService).set(theme);
        TestBed.inject(AccentService).set(hex);
        const badgeBg = mix(hex, surfaces[theme], alphas[theme]);
        expect(contrastRatio(prop('--badge-text'), badgeBg)).toBeGreaterThanOrEqual(4.5);
        expect(contrastRatio(prop('--accent-primary-text'), badgeBg)).toBeGreaterThanOrEqual(4.5);
      }
    }
  });

  it('keeps the rail accent readable on the tinted rail', () => {
    TestBed.inject(ThemeService).set('dark');
    TestBed.inject(AccentService).set('#fde047');
    const tinted = mix('#fde047', '#12141c', 0.14);
    expect(contrastRatio(prop('--sidebar-active'), tinted)).toBeGreaterThanOrEqual(3);
  });

  it('keeps the rail accent after a theme change', () => {
    const theme = TestBed.inject(ThemeService);
    TestBed.inject(AccentService).set('#10b981');
    theme.set('light');
    TestBed.tick();
    expect(prop('--sidebar-active')).toBeTruthy();
  });

  it('writes nothing in the sober appearance and applies again when leaving it', () => {
    const appearance = TestBed.inject(AppearanceService);
    const service = TestBed.inject(AccentService);
    service.set('#10b981');
    appearance.set('sober');
    TestBed.tick();
    expect(prop('--accent-primary-fill')).toBe('');
    expect(service.accent()).toBe('#10b981');

    appearance.set('arcade');
    TestBed.tick();
    expect(prop('--accent-primary-fill')).toBe('#10b981');
  });

  describe('organization brand (setBrand)', () => {
    it('is used in arcade while there is no personal accent', () => {
      const service = TestBed.inject(AccentService);
      service.setBrand('#7C3AED');
      expect(service.brand()).toBe('#7c3aed');
      expect(prop('--accent-primary-fill')).toBe('#7c3aed');
      expect(prop('--sidebar-bg')).toBeTruthy();

      service.set('#10b981');
      expect(prop('--accent-primary-fill')).toBe('#10b981');
      service.reset();
      expect(prop('--accent-primary-fill')).toBe('#7c3aed');
      expect(localStorage.getItem('generic-ui-accent')).toBeNull();
    });

    it('survives the sober appearance on a restrained subset, over a personal accent', () => {
      const appearance = TestBed.inject(AppearanceService);
      const service = TestBed.inject(AccentService);
      service.set('#10b981');
      service.setBrand('#7c3aed');
      appearance.set('sober');
      TestBed.tick();
      expect(prop('--accent-primary-fill')).toBe('#7c3aed');
      expect(prop('--accent-primary')).toBeTruthy();
      expect(prop('--accent-primary-text')).toBeTruthy();
      expect(prop('--on-accent-primary')).toBeTruthy();
      expect(prop('--border-highlight')).toBeTruthy();
      expect(prop('--focus-glow')).toBe('rgba(124, 58, 237, 0.35)');
      for (const name of [
        '--badge-bg',
        '--badge-text',
        '--badge-border',
        '--sidebar-active',
        '--sidebar-bg',
      ]) {
        expect(prop(name), name).toBe('');
      }

      service.setBrand(null);
      expect(service.brand()).toBeNull();
      expect(prop('--accent-primary-fill')).toBe('');
    });

    it('is skipped by the color blind palette', async () => {
      const service = TestBed.inject(AccentService);
      service.setBrand('#7c3aed');
      root.setAttribute('data-vision', 'colorblind');
      await Promise.resolve();
      TestBed.tick();
      expect(prop('--accent-primary-fill')).toBe('');
      expect(service.brand()).toBe('#7c3aed');
    });

    it.each(['purple', ''])('clears the brand on an invalid colour (%j)', value => {
      const service = TestBed.inject(AccentService);
      service.setBrand('#7c3aed');
      service.setBrand(value);
      expect(service.brand()).toBeNull();
      expect(prop('--accent-primary-fill')).toBe('');
    });
  });

  describe('color blind mode (data-vision)', () => {
    // MutationObserver callbacks run as microtasks.
    const settle = async (): Promise<void> => {
      await Promise.resolve();
      TestBed.tick();
    };

    it('writes nothing while the color blind palette is on and keeps the colour saved', async () => {
      const service = TestBed.inject(AccentService);
      service.set('#10b981');
      expect(prop('--accent-primary-fill')).toBe('#10b981');

      root.setAttribute('data-vision', 'colorblind');
      await settle();
      expect(prop('--accent-primary-fill')).toBe('');
      expect(prop('--badge-bg')).toBe('');
      expect(service.accent()).toBe('#10b981');

      root.removeAttribute('data-vision');
      await settle();
      expect(prop('--accent-primary-fill')).toBe('#10b981');
    });

    it('starts without the accent when the page already has the color blind palette', () => {
      root.setAttribute('data-vision', 'colorblind');
      localStorage.setItem('generic-ui-accent', '#10b981');
      const service = TestBed.inject(AccentService);
      TestBed.tick();
      expect(service.accent()).toBe('#10b981');
      expect(prop('--accent-primary-fill')).toBe('');
    });

    it('saves a colour picked in color blind mode without showing it', async () => {
      root.setAttribute('data-vision', 'colorblind');
      const service = TestBed.inject(AccentService);
      service.set('#f59e0b');
      service.preview('#10b981');
      await settle();
      expect(prop('--accent-primary-fill')).toBe('');
      expect(service.accent()).toBe('#f59e0b');

      root.removeAttribute('data-vision');
      await settle();
      expect(prop('--accent-primary-fill')).toBe('#10b981');
    });

    it('ignores other values of the attribute', async () => {
      const service = TestBed.inject(AccentService);
      service.set('#10b981');
      root.setAttribute('data-vision', 'default');
      await settle();
      expect(prop('--accent-primary-fill')).toBe('#10b981');
    });
  });

  it('keeps a preview on screen across a theme change', () => {
    const theme = TestBed.inject(ThemeService);
    const service = TestBed.inject(AccentService);
    service.set('#10b981');
    service.preview('#f59e0b');
    theme.set('light');
    TestBed.tick();
    expect(prop('--accent-primary-fill')).toBe('#f59e0b');
    expect(service.accent()).toBe('#10b981');
  });

  it('does not throw and still applies when localStorage is unavailable', () => {
    vi.stubGlobal('localStorage', undefined);
    const service = TestBed.inject(AccentService);
    expect(() => service.set('#10b981')).not.toThrow();
    expect(service.accent()).toBe('#10b981');
    expect(prop('--accent-primary-fill')).toBe('#10b981');
  });

  it('keeps working when storage reads and writes throw', () => {
    const blocked = (): never => {
      throw new DOMException('Storage blocked', 'SecurityError');
    };
    vi.stubGlobal('localStorage', {
      getItem: blocked,
      setItem: blocked,
      removeItem: blocked,
    });
    const service = TestBed.inject(AccentService);
    expect(service.accent()).toBeNull();
    expect(() => service.set('#10b981')).not.toThrow();
    expect(() => service.reset()).not.toThrow();
  });

  it('does not expose its signals for writing', () => {
    const service = TestBed.inject(AccentService);
    expect('set' in service.accent).toBe(false);
    expect('set' in service.active).toBe(false);
  });

  it('does not recompute the tokens when the effect re-runs on an applied state', () => {
    const service = TestBed.inject(AccentService);
    service.set('#10b981');
    const setProperty = vi.spyOn(root.style, 'setProperty');
    TestBed.tick();
    service.set('#10b981');
    expect(setProperty).not.toHaveBeenCalled();
  });

  describe('against the real theme.css surfaces', () => {
    // The service keeps its own copy of the surface colours to compute contrast. Reading them
    // from theme.css here means a changed token fails this test instead of silently breaking WCAG.
    const css = readFileSync('projects/tpi-ui/lib/styles/theme.css', 'utf8') as string;
    const block = (selector: string): string => {
      const start = css.indexOf(`${selector} {`);
      expect(start, `${selector} block in theme.css`).toBeGreaterThanOrEqual(0);
      return css.slice(start, css.indexOf('}', start));
    };
    const token = (body: string, name: string): string => {
      const match = new RegExp(`${name}:([^;]+);`).exec(body);
      expect(match, `${name} in theme.css`).not.toBeNull();
      return match![1].trim();
    };
    const accents = ['#fde047', '#1e3a8a', '#10b981', '#f59e0b', '#0284c7', '#ffffff', '#000000'];

    it.each([
      ['light', ":root[data-theme='light']"],
      ['dark', ":root[data-theme='dark']"],
    ] as const)('keeps every accent readable on the %s theme tokens', (theme, selector) => {
      const body = block(selector);
      const app = token(body, '--bg-app');
      const surface = token(body, '--bg-surface');
      const alt = token(body, '--bg-surface-alt');
      const rail = token(body, '--sidebar-bg');
      const glowAlpha = token(body, '--focus-glow').split(',').pop()!.replace(')', '').trim();
      TestBed.inject(ThemeService).set(theme);
      const service = TestBed.inject(AccentService);

      for (const accent of accents) {
        service.set(accent);
        for (const background of [app, surface, alt]) {
          expect(
            contrastRatio(prop('--accent-primary'), background),
            accent,
          ).toBeGreaterThanOrEqual(3);
          expect(contrastRatio(prop('--badge-text'), background), accent).toBeGreaterThanOrEqual(
            4.5,
          );
        }
        expect(prop('--sidebar-bg'), accent.concat(' rail')).toMatch(`, ${rail})`);
        expect(prop('--focus-glow').endsWith(`, ${glowAlpha})`), accent.concat(' glow')).toBe(true);
      }
    });

    it.each([
      ['light', ":root[data-appearance='sober']"],
      ['dark', ":root[data-appearance='sober'][data-theme='dark']"],
    ] as const)('keeps every brand readable on the sober %s tokens', (theme, selector) => {
      // The sober light selector also opens a block of shared, non-colour tokens; take the one
      // that declares the surfaces.
      const body = css
        .split(`${selector} {`)
        .slice(1)
        .map(rest => rest.slice(0, rest.indexOf('}')))
        .find(candidate => candidate.includes('--bg-app:'));
      expect(body, `${selector} surfaces in theme.css`).toBeDefined();
      const surfaces = ['--bg-app', '--bg-surface', '--bg-surface-alt'].map(name =>
        token(body!, name),
      );
      const glowAlpha = token(body!, '--focus-glow').split(',').pop()!.replace(')', '').trim();
      // Selected rows paint --badge-bg over the surface, composited when it is translucent.
      const badge = token(body!, '--badge-bg');
      const tint = /rgba\((\d+),\s*(\d+),\s*(\d+),\s*([\d.]+)\)/.exec(badge);
      const selectedRow = tint
        ? mix(
            `#${[tint[1], tint[2], tint[3]].map(c => Number(c).toString(16).padStart(2, '0')).join('')}`,
            token(body!, '--bg-surface'),
            Number(tint[4]),
          )
        : badge;
      TestBed.inject(ThemeService).set(theme);
      TestBed.inject(AppearanceService).set('sober');
      const service = TestBed.inject(AccentService);

      for (const accent of [...accents, '#006ccc', '#0284c7']) {
        service.setBrand(accent);
        expect(
          contrastRatio(prop('--accent-primary-text'), selectedRow),
          accent.concat(' selected row'),
        ).toBeGreaterThanOrEqual(4.5);
        // Selected states tint their background with the fill, up to 22% (selected table row).
        const selectedTint = mix(prop('--accent-primary-fill'), token(body!, '--bg-surface'), 0.22);
        expect(
          contrastRatio(prop('--border-highlight'), selectedTint),
          accent.concat(' selected border'),
        ).toBeGreaterThanOrEqual(3);
        for (const background of surfaces) {
          expect(
            contrastRatio(prop('--accent-primary'), background),
            accent,
          ).toBeGreaterThanOrEqual(3);
          expect(
            contrastRatio(prop('--border-highlight'), background),
            accent,
          ).toBeGreaterThanOrEqual(3);
          expect(
            contrastRatio(prop('--focus-ring-color'), background),
            accent,
          ).toBeGreaterThanOrEqual(3);
          expect(
            contrastRatio(prop('--accent-primary-text'), background),
            accent,
          ).toBeGreaterThanOrEqual(4.5);
        }
        expect(prop('--focus-glow').endsWith(`, ${glowAlpha})`), accent.concat(' glow')).toBe(true);
        expect(
          contrastRatio(prop('--on-accent-primary'), prop('--accent-primary-fill')),
          accent,
        ).toBeGreaterThanOrEqual(4.5);
      }
    });
  });
});
