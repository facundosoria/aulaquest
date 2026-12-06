import { afterEach, describe, expect, it, vi } from 'vitest';

import { GENERIC_ICONS } from './generic-icons';
import { insignia3dImageOf, insignia3dSvg } from './insignia-3d';

const colors = {
  1: 'var(--test-outline)',
  2: 'var(--test-main)',
  3: 'var(--test-detail)',
};
const theme = {
  gold: 'var(--test-gold)',
  surface: 'var(--test-surface)',
  outline: 'var(--test-outline)',
};

describe('3D badge art', () => {
  it('embosses the original pixel grid on a medallion without changing its identity', () => {
    const icon = GENERIC_ICONS['generic_gem'];
    const svg = insignia3dSvg('generic_gem', icon, colors, theme);

    expect(svg).toContain('id="medal-rim"');
    expect(svg).toContain('id="medal-face"');
    expect(svg).toContain('feDropShadow');
    expect(svg).toContain('id="emblem-face"');
    expect(svg).toContain('id="emblem-side"');
    expect(svg).toContain('m43 31');
    expect(svg).not.toContain('pixel-2');
    expect(svg).toContain('var(--test-main)');
  });

  it('keeps each badge art distinct instead of replacing it with challenge icon art', () => {
    const gem = insignia3dSvg('generic_gem', GENERIC_ICONS['generic_gem'], colors, theme);
    const sword = insignia3dSvg('generic_sword', GENERIC_ICONS['generic_sword'], colors, theme);

    expect(gem).not.toBe(sword);
    expect(gem).toContain('m43 31');
    expect(sword).toContain('m64 22 12 39');
  });

  it('caches computed colors and images until the theme key changes', () => {
    const css = themeVariables();
    let styleReads = 0;
    stubStyleEnvironment(css, () => styleReads++);

    const first = insignia3dImageOf('generic_gem', 'theme-one');
    const readsAfterFirstRender = styleReads;

    expect(first).toBeDefined();
    expect(insignia3dImageOf('generic_gem', 'theme-one')).toBe(first);
    expect(styleReads).toBe(readsAfterFirstRender);

    css.set('--accent-gold', '#f00');
    const changedTheme = insignia3dImageOf('generic_gem', 'theme-two');
    expect(changedTheme).toBeDefined();
    expect(changedTheme).not.toBe(first);
    expect(styleReads).toBeGreaterThan(readsAfterFirstRender);
  });

  it('uses the existing fallback when a required theme token is missing', () => {
    const css = themeVariables();
    css.delete('--bg-surface');
    stubStyleEnvironment(css);

    expect(insignia3dImageOf('generic_gem', 'missing-surface-token')).toBeUndefined();
  });
});

afterEach(() => vi.unstubAllGlobals());

function themeVariables(): Map<string, string> {
  return new Map([
    ['--color-neutral', '#222'],
    ['--color-primary', 'var(--accent-primary)'],
    ['--accent-primary', '#36c'],
    ['--color-base-content', '#eee'],
    ['--accent-gold', '#fc0'],
    ['--bg-surface', '#fff'],
    ['--text-primary', '#111'],
  ]);
}

function stubStyleEnvironment(
  css: Map<string, string>,
  onRead: () => void = () => undefined,
): void {
  const scope = { append: (_element: unknown): void => undefined };
  vi.stubGlobal('document', {
    body: scope,
    querySelector: (_selector: string): null => null,
    createElement: (): { style: Record<string, string>; remove: () => void } => ({
      style: {},
      remove: (): void => undefined,
    }),
  });
  vi.stubGlobal(
    'getComputedStyle',
    (element: {
      style?: Record<string, string>;
    }): { getPropertyValue?: (name: string) => string; color?: string } => {
      if (element === scope) {
        return {
          getPropertyValue: (name: string): string => {
            onRead();
            return css.get(name) ?? '';
          },
        };
      }
      return { color: element.style?.['color'] ?? 'rgb(0, 0, 0)' };
    },
  );
}
