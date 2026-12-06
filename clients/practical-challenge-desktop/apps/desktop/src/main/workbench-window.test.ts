import { describe, expect, it } from 'vitest';
import { getWorkbenchWindowOptions } from './window-hardening';

describe('workbench window configuration', () => {
  it('creates BrowserWindow options with devTools: false in production mode', () => {
    const preloadPath = '/path/to/preload.js';
    const options = getWorkbenchWindowOptions({
      preload: preloadPath,
      initialAppearance: 'dark',
      developmentAffordances: false,
    });

    expect(options.webPreferences?.devTools).toBe(false);
    expect(options.webPreferences?.contextIsolation).toBe(true);
    expect(options.webPreferences?.nodeIntegration).toBe(false);
    expect(options.webPreferences?.sandbox).toBe(true);
    expect(options.webPreferences?.webSecurity).toBe(true);
    expect(options.webPreferences?.allowRunningInsecureContent).toBe(false);
    expect(options.webPreferences?.preload).toBe(preloadPath);
    expect(options.webPreferences?.additionalArguments).toEqual(['--tpi-appearance=dark']);
  });

  it('creates BrowserWindow options with devTools: true when developmentAffordances is active', () => {
    const preloadPath = '/path/to/preload.js';
    const options = getWorkbenchWindowOptions({
      preload: preloadPath,
      developmentAffordances: true,
    });

    expect(options.webPreferences?.devTools).toBe(true);
    expect(options.webPreferences?.additionalArguments).toEqual([]);
  });

  it('handles options without appearance or developmentAffordances (defaults to devTools: false)', () => {
    const preloadPath = '/path/to/preload.js';
    const options = getWorkbenchWindowOptions({
      preload: preloadPath,
    });

    expect(options.webPreferences?.devTools).toBe(false);
    expect(options.webPreferences?.additionalArguments).toEqual([]);
  });
});
