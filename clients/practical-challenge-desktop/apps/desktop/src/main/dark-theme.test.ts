import { describe, expect, it } from 'vitest';
import { forceDarkTheme } from './dark-theme';

describe('forceDarkTheme', () => {
  it('sets the native theme source to dark whatever it was', () => {
    for (const initial of ['system', 'light', 'dark'] as const) {
      const nativeTheme = { themeSource: initial };
      forceDarkTheme(nativeTheme);
      expect(nativeTheme.themeSource).toBe('dark');
    }
  });
});
