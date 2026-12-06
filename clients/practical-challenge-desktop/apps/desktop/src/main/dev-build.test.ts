import { afterEach, describe, expect, it, vi } from 'vitest';
import { isDevBuild, resolveEffectivePackaged } from './dev-build';

afterEach(() => {
  vi.unstubAllGlobals();
});

describe('isDevBuild (build-time lock of every development path)', () => {
  it('is false when the build did not define the constant (fail closed)', () => {
    expect(isDevBuild()).toBe(false);
  });

  it('is true only when the build defined it as exactly true', () => {
    vi.stubGlobal('__TPI_DEV_BUILD__', true);
    expect(isDevBuild()).toBe(true);
  });

  it('is false for anything that is not the boolean true', () => {
    vi.stubGlobal('__TPI_DEV_BUILD__', 'true');
    expect(isDevBuild()).toBe(false);
    vi.stubGlobal('__TPI_DEV_BUILD__', false);
    expect(isDevBuild()).toBe(false);
  });
});

describe('resolveEffectivePackaged (the two locks)', () => {
  it('applies the production rules in a packaged app, dev build or not', () => {
    expect(resolveEffectivePackaged(true, true)).toBe(true);
    expect(resolveEffectivePackaged(true, false)).toBe(true);
  });

  it('applies the production rules in an unpackaged app that was not built as a dev build', () => {
    expect(resolveEffectivePackaged(false, false)).toBe(true);
  });

  it('opens the development paths only for an unpackaged dev build', () => {
    expect(resolveEffectivePackaged(false, true)).toBe(false);
  });

  it('reads the build constant when no override is given', () => {
    expect(resolveEffectivePackaged(false)).toBe(true);
    vi.stubGlobal('__TPI_DEV_BUILD__', true);
    expect(resolveEffectivePackaged(false)).toBe(false);
  });
});
