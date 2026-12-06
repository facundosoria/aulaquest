import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest';
import { PaletteService } from './palette.service';

describe('PaletteService', () => {
  let service: PaletteService;

  beforeEach(() => {
    localStorage.clear();
    document.documentElement.removeAttribute('data-palette');
    service = new PaletteService();
  });

  afterEach(() => {
    vi.unstubAllGlobals();
  });

  it('should initialize with the default electric palette', () => {
    expect(service.palette()).toBe('electric');
  });

  it('should reflect the default palette on the document on construction', () => {
    expect(document.documentElement.getAttribute('data-palette')).toBe('electric');
  });

  it('should set the palette, reflect it on the document and persist it', () => {
    service.set('neon');
    expect(service.palette()).toBe('neon');
    expect(document.documentElement.getAttribute('data-palette')).toBe('neon');
    expect(localStorage.getItem('generic-ui-palette')).toBe('neon');

    service.set('electric');
    expect(service.palette()).toBe('electric');
    expect(document.documentElement.getAttribute('data-palette')).toBe('electric');
    expect(localStorage.getItem('generic-ui-palette')).toBe('electric');
  });

  it('should restore a persisted palette', () => {
    localStorage.setItem('generic-ui-palette', 'neon');
    expect(new PaletteService().palette()).toBe('neon');
  });

  it('should fall back to electric when the stored value is not a known palette', () => {
    localStorage.setItem('generic-ui-palette', 'cyber-clan');
    expect(new PaletteService().palette()).toBe('electric');
  });

  it('should not throw when localStorage is unavailable (SSR)', () => {
    vi.stubGlobal('localStorage', undefined);
    expect(() => service.set('neon')).not.toThrow();
    expect(service.palette()).toBe('neon');
  });

  it('keeps the default palette when storage reads throw', () => {
    vi.stubGlobal('localStorage', {
      getItem: () => {
        throw new DOMException('Storage blocked', 'SecurityError');
      },
    });
    expect(() => new PaletteService()).not.toThrow();
    expect(new PaletteService().palette()).toBe('electric');
  });

  it('still applies palette changes when storage writes throw', () => {
    vi.stubGlobal('localStorage', {
      setItem: () => {
        throw new DOMException('Storage blocked', 'SecurityError');
      },
    });
    expect(() => service.set('neon')).not.toThrow();
    expect(service.palette()).toBe('neon');
    expect(document.documentElement.getAttribute('data-palette')).toBe('neon');
  });
});
