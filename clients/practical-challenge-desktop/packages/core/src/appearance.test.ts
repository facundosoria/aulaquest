import { describe, expect, it } from 'vitest';
import { DEFAULT_APPEARANCE, isValidAppearance, parseAppearance } from './appearance';

describe('appearance contract', () => {
  it('exposes the sober dark electric default', () => {
    expect(DEFAULT_APPEARANCE).toEqual({
      theme: 'dark',
      view: 'sober',
      palette: 'electric',
      accent: null,
    });
  });

  it('parses a closed snapshot and normalises the custom accent', () => {
    expect(parseAppearance('light:arcade:neon:10B981')).toEqual({
      theme: 'light',
      view: 'arcade',
      palette: 'neon',
      accent: '#10b981',
    });
    expect(parseAppearance('dark:sober:electric:default')?.accent).toBeNull();
    expect(parseAppearance('dark:sober:electric:000000')?.accent).toBe('#000000');
  });

  it.each([
    'dark:sober:electric:default',
    'light:arcade:neon:10b981',
    'dark:sober:electric:000000',
    'light:arcade:electric:ABCDEF',
  ])('accepts %s', (value) => {
    expect(isValidAppearance(value)).toBe(true);
    expect(parseAppearance(value)).toBeDefined();
  });

  it.each([
    undefined,
    null,
    '',
    ' dark:sober:electric:default',
    'dark:sober:electric:default ',
    'dark:sober:electric:default\n',
    'Dark:sober:electric:default',
    'dark:fancy:electric:default',
    'dark:sober:pastel:default',
    'dark:sober:electric:red',
    'dark:sober:electric:12345',
    'dark:sober:electric:1234567',
    'dark:sober:electric:ffffff;calc',
    'a'.repeat(41),
    123,
    {},
    [],
  ])('refuses malformed or injected value %s', (value) => {
    expect(isValidAppearance(value)).toBe(false);
    expect(parseAppearance(value)).toBeUndefined();
  });
});
