import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest';
import { AppearanceService, TPI_ARCADE_FONTS_URL, TPI_BASE_FONTS_URL } from './appearance.service';

describe('AppearanceService', () => {
  let service: AppearanceService;

  beforeEach(() => {
    localStorage.clear();
    document.documentElement.removeAttribute('data-appearance');
    document.getElementById('tpi-arcade-fonts')?.remove();
    service = new AppearanceService();
  });

  afterEach(() => {
    vi.unstubAllGlobals();
  });

  it('should initialize with default arcade appearance', () => {
    expect(service.appearance()).toBe('arcade');
  });

  it('should toggle appearance from arcade to sober and vice versa', () => {
    service.toggle();
    expect(service.appearance()).toBe('sober');
    expect(localStorage.getItem('generic-ui-appearance')).toBe('sober');

    service.toggle();
    expect(service.appearance()).toBe('arcade');
    expect(localStorage.getItem('generic-ui-appearance')).toBe('arcade');
  });

  it('should explicitly set appearance', () => {
    service.set('sober');
    expect(service.appearance()).toBe('sober');
    expect(document.documentElement.getAttribute('data-appearance')).toBe('sober');

    service.set('arcade');
    expect(service.appearance()).toBe('arcade');
    expect(document.documentElement.getAttribute('data-appearance')).toBe('arcade');
  });

  it('should not throw when localStorage is unavailable (SSR)', () => {
    vi.stubGlobal('localStorage', undefined);
    expect(() => service.set('sober')).not.toThrow();
    expect(service.appearance()).toBe('sober');
  });

  describe('arcade font stylesheet', () => {
    const links = () => document.head.querySelectorAll('link#tpi-arcade-fonts');

    it('should add exactly one arcade fonts link on init in arcade', () => {
      expect(links().length).toBe(1);
      expect(links()[0].getAttribute('href')).toBe(TPI_ARCADE_FONTS_URL);
      expect(links()[0].getAttribute('rel')).toBe('stylesheet');
    });

    it('should not add the link when sober is stored', () => {
      document.getElementById('tpi-arcade-fonts')?.remove();
      localStorage.setItem('generic-ui-appearance', 'sober');
      new AppearanceService();
      expect(links().length).toBe(0);
    });

    it('should add the link when switching sober to arcade and never duplicate it', () => {
      document.getElementById('tpi-arcade-fonts')?.remove();
      service.set('sober');
      expect(links().length).toBe(0);
      service.set('arcade');
      service.set('sober');
      service.set('arcade');
      expect(links().length).toBe(1);
    });

    it('should reuse a link already present in index.html', () => {
      document.getElementById('tpi-arcade-fonts')?.remove();
      const existing = document.createElement('link');
      existing.id = 'tpi-arcade-fonts';
      existing.rel = 'stylesheet';
      existing.href = TPI_ARCADE_FONTS_URL;
      document.head.appendChild(existing);

      new AppearanceService();

      expect(links().length).toBe(1);
      expect(links()[0]).toBe(existing);
    });
  });

  it('should export the fonts URLs with the expected families', () => {
    expect(TPI_BASE_FONTS_URL).toContain('family=Inter');
    expect(TPI_BASE_FONTS_URL).toContain('family=IBM+Plex+Mono');
    expect(TPI_ARCADE_FONTS_URL).toContain('family=Chakra+Petch');
    expect(TPI_ARCADE_FONTS_URL).toContain('family=Press+Start+2P');
  });
});
