import { TestBed } from '@angular/core/testing';
import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest';
import {
  A11Y_PREFERENCES_STORAGE,
  A11Y_PREFERENCES_STORAGE_KEY,
  A11yPreferencesService,
  A11yPreferencesStorage,
  DEFAULT_A11Y_PREFERENCES,
} from './a11y-preferences.service';

function memoryStorage(initial: Record<string, string> = {}): A11yPreferencesStorage & {
  data: Record<string, string>;
} {
  const data = { ...initial };
  return {
    data,
    getItem: key => data[key] ?? null,
    setItem: (key, value) => void (data[key] = value),
    removeItem: key => void delete data[key],
  };
}

describe('A11yPreferencesService', () => {
  const root = document.documentElement;

  function create(storage: A11yPreferencesStorage | null = memoryStorage()) {
    TestBed.configureTestingModule({
      providers: [{ provide: A11Y_PREFERENCES_STORAGE, useValue: storage }],
    });
    return TestBed.inject(A11yPreferencesService);
  }

  beforeEach(() => {
    for (const name of [
      'data-a11y-dyslexia',
      'data-a11y-motion',
      'data-a11y-density',
      'data-vision',
    ]) {
      root.removeAttribute(name);
    }
    root.style.removeProperty('--tpi-font-scale');
  });
  afterEach(() => vi.unstubAllGlobals());

  it('starts at the defaults and leaves the document untouched', () => {
    const service = create();
    expect(service.preferences()).toEqual(DEFAULT_A11Y_PREFERENCES);
    expect(root.hasAttribute('data-a11y-dyslexia')).toBe(false);
    expect(root.hasAttribute('data-a11y-motion')).toBe(false);
    expect(root.hasAttribute('data-a11y-density')).toBe(false);
    expect(root.hasAttribute('data-vision')).toBe(false);
    expect(root.style.getPropertyValue('--tpi-font-scale')).toBe('');
  });

  it('applies each preference to <html>', () => {
    const service = create();
    service.update({
      dyslexia: true,
      vision: 'colorblind',
      motion: 'reduce',
      fontScale: 1.25,
      density: 'compact',
    });
    expect(root.getAttribute('data-a11y-dyslexia')).toBe('true');
    expect(root.getAttribute('data-vision')).toBe('colorblind');
    expect(root.getAttribute('data-a11y-motion')).toBe('reduce');
    expect(root.getAttribute('data-a11y-density')).toBe('compact');
    expect(root.style.getPropertyValue('--tpi-font-scale')).toBe('1.25');
  });

  it('removes the attributes again when a value returns to its default', () => {
    const service = create();
    service.update({ dyslexia: true, fontScale: 1.5 });
    service.update({ dyslexia: false, fontScale: 1 });
    expect(root.hasAttribute('data-a11y-dyslexia')).toBe(false);
    expect(root.style.getPropertyValue('--tpi-font-scale')).toBe('');
  });

  it('merges partial updates', () => {
    const service = create();
    service.update({ dyslexia: true });
    service.update({ density: 'comfortable' });
    expect(service.preferences()).toMatchObject({ dyslexia: true, density: 'comfortable' });
  });

  it('clamps the text scale and ignores invalid values', () => {
    const service = create();
    service.update({ fontScale: 9 });
    expect(service.preferences().fontScale).toBe(2);
    service.update({ fontScale: 0.1 });
    expect(service.preferences().fontScale).toBe(0.85);
    service.update({ fontScale: Number.NaN, density: 'huge' as never });
    expect(service.preferences().density).toBe('default');
    expect(service.preferences().fontScale).toBe(1);
  });

  it('persists the preferences and restores them in a new instance', () => {
    const storage = memoryStorage();
    create(storage).update({ dyslexia: true, fontScale: 1.5 });
    expect(JSON.parse(storage.data[A11Y_PREFERENCES_STORAGE_KEY])).toMatchObject({
      dyslexia: true,
      fontScale: 1.5,
    });
    TestBed.resetTestingModule();
    expect(create(storage).preferences()).toMatchObject({ dyslexia: true, fontScale: 1.5 });
    expect(root.getAttribute('data-a11y-dyslexia')).toBe('true');
  });

  it('falls back to the defaults for corrupt stored data', () => {
    const storage = memoryStorage({ [A11Y_PREFERENCES_STORAGE_KEY]: '{nope' });
    expect(create(storage).preferences()).toEqual(DEFAULT_A11Y_PREFERENCES);
  });

  it('sanitises stored values', () => {
    const storage = memoryStorage({
      [A11Y_PREFERENCES_STORAGE_KEY]: JSON.stringify({ fontScale: 50, motion: 'x', dyslexia: 1 }),
    });
    expect(create(storage).preferences()).toEqual({ ...DEFAULT_A11Y_PREFERENCES, fontScale: 2 });
  });

  it('reset restores the defaults and clears the storage', () => {
    const storage = memoryStorage();
    const service = create(storage);
    service.update({ dyslexia: true });
    service.reset();
    expect(service.preferences()).toEqual(DEFAULT_A11Y_PREFERENCES);
    expect(storage.data[A11Y_PREFERENCES_STORAGE_KEY]).toBeUndefined();
    expect(root.hasAttribute('data-a11y-dyslexia')).toBe(false);
  });

  it('still applies preferences when the storage throws', () => {
    const blocked = () => {
      throw new DOMException('blocked', 'SecurityError');
    };
    const service = create({ getItem: blocked, setItem: blocked, removeItem: blocked });
    expect(() => service.update({ dyslexia: true })).not.toThrow();
    expect(() => service.reset()).not.toThrow();
    service.update({ motion: 'reduce' });
    expect(root.getAttribute('data-a11y-motion')).toBe('reduce');
  });

  it('works without any storage', () => {
    const service = create(null);
    service.update({ dyslexia: true });
    expect(service.preferences().dyslexia).toBe(true);
  });

  it('reports reduced motion from the user setting or the system', () => {
    const service = create();
    expect(service.reducedMotion()).toBe(false);
    service.update({ motion: 'reduce' });
    expect(service.reducedMotion()).toBe(true);
  });

  it('follows the system prefers-reduced-motion setting', () => {
    let listener: ((event: { matches: boolean }) => void) | undefined;
    vi.stubGlobal(
      'matchMedia',
      () =>
        ({
          matches: true,
          addEventListener: (_: string, fn: typeof listener) => (listener = fn),
          removeEventListener: () => undefined,
        }) as unknown as MediaQueryList,
    );
    const service = create();
    expect(service.reducedMotion()).toBe(true);
    listener?.({ matches: false });
    expect(service.reducedMotion()).toBe(false);
  });
});
