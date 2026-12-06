import { describe, expect, it } from 'vitest';
import { parseAppearance } from './appearance';

describe('web launch appearance', () => {
  it('preserves the web theme, view, palette and custom colour', () => {
    expect(parseAppearance('light:arcade:neon:10B981')).toEqual({
      theme: 'light',
      view: 'arcade',
      palette: 'neon',
      accent: '#10b981',
    });
    expect(parseAppearance('dark:sober:electric:default')?.accent).toBeNull();
  });
  it.each([
    undefined,
    '',
    'light:arcade:neon:red',
    'dark:sober:electric:ffffff;calc',
    'dark:sober:electric:ffffff\n',
    'system:sober:electric:default',
    'dark:other:electric:default',
    'a'.repeat(100),
  ])('refuses malformed or injected values: %s', (value) => {
    expect(parseAppearance(value)).toBeUndefined();
  });
});
