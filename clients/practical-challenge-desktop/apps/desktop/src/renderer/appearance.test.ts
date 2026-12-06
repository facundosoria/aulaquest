import { afterEach, describe, expect, it, vi } from 'vitest';
import { initAppearance, readableColour } from './appearance';
import { contrastRatio } from './contrast';

describe('appearance contrast', () => {
  it.each(['#ffffff', '#000000', '#10b981', '#f59e0b', '#8f1f7c'])(
    'keeps labels readable on custom colour %s',
    (accent) => {
      expect(contrastRatio(readableColour('#ffffff', accent), accent)).toBeGreaterThanOrEqual(4.5);
    },
  );
  it('keeps an already readable web accent unchanged', () => {
    expect(readableColour('#1d4ed8', '#ffffff')).toBe('#1d4ed8');
  });
});

describe('appearance controls', () => {
  afterEach(() => vi.unstubAllGlobals());

  it('inherits the web preferences and retains its colour across local changes and refreshes', () => {
    const properties = new Map<string, string>();
    const root = Object.assign(new EventTarget(), {
      dataset: {},
      style: {
        removeProperty: (key: string) => properties.delete(key),
        setProperty: (key: string, value: string) => properties.set(key, value),
      },
    });
    const button = () => {
      const attributes = new Map<string, string>();
      return Object.assign(new EventTarget(), {
        title: '',
        attributes,
        setAttribute: (name: string, value: string) => attributes.set(name, value),
      });
    };
    const theme = button();
    const arcade = button();
    const sober = button();
    const icon = button();
    const controls: Record<string, ReturnType<typeof button>> = {
      'appearance-theme': theme,
      'appearance-arcade': arcade,
      'appearance-sober': sober,
      'appearance-theme-icon': icon,
    };
    vi.stubGlobal('document', {
      documentElement: root,
      getElementById: (id: string) => controls[id],
    });
    vi.stubGlobal('getComputedStyle', () => ({
      getPropertyValue: (key: string) => (key === '--bg-surface' ? '#ffffff' : '#1d4ed8'),
    }));
    const receive = initAppearance();
    receive('light:arcade:neon:10b981');
    expect(root.dataset).toEqual({ theme: 'light', appearance: 'arcade', palette: 'neon' });
    expect(arcade.attributes.get('aria-pressed')).toBe('true');
    expect(theme.attributes.get('aria-label')).toBe('Cambiar a tema oscuro');
    theme.dispatchEvent(new Event('click'));
    sober.dispatchEvent(new Event('click'));
    receive('light:arcade:electric:ffffff');
    expect(root.dataset).toEqual({ theme: 'dark', appearance: 'sober', palette: 'neon' });
    expect(properties.get('--accent-primary')).toBe('#10b981');
    expect(sober.attributes.get('aria-pressed')).toBe('true');
    expect(arcade.attributes.get('aria-pressed')).toBe('false');
    expect(theme.attributes.get('aria-label')).toBe('Cambiar a tema claro');
  });

  it('applies an initial snapshot immediately without waiting for an async refresh', () => {
    const properties = new Map<string, string>();
    const root = Object.assign(new EventTarget(), {
      dataset: {},
      style: {
        removeProperty: (key: string) => properties.delete(key),
        setProperty: (key: string, value: string) => properties.set(key, value),
      },
    });
    const button = () => {
      const attributes = new Map<string, string>();
      return Object.assign(new EventTarget(), {
        title: '',
        attributes,
        setAttribute: (name: string, value: string) => attributes.set(name, value),
      });
    };
    const controls = {
      'appearance-theme': button(),
      'appearance-arcade': button(),
      'appearance-sober': button(),
      'appearance-theme-icon': button(),
    };
    vi.stubGlobal('document', {
      documentElement: root,
      getElementById: (id: string) => controls[id as keyof typeof controls],
    });
    vi.stubGlobal('getComputedStyle', () => ({
      getPropertyValue: () => '#ffffff',
    }));
    initAppearance('light:arcade:neon:10b981');
    expect(root.dataset).toEqual({ theme: 'light', appearance: 'arcade', palette: 'neon' });
    expect(controls['appearance-arcade'].attributes.get('aria-pressed')).toBe('true');
  });
});
