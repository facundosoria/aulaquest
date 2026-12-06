import { beforeEach, describe, expect, it } from 'vitest';
import { ThemeService } from './theme.service';

describe('ThemeService', () => {
  let service: ThemeService;

  beforeEach(() => {
    localStorage.clear();
    service = new ThemeService();
  });

  it('should initialize with default dark theme', () => {
    expect(service.theme()).toBe('dark');
  });

  it('should toggle theme from dark to light and vice versa', () => {
    service.toggle();
    expect(service.theme()).toBe('light');
    expect(localStorage.getItem('generic-ui-theme')).toBe('light');

    service.toggle();
    expect(service.theme()).toBe('dark');
    expect(localStorage.getItem('generic-ui-theme')).toBe('dark');
  });

  it('should explicitly set theme', () => {
    service.set('light');
    expect(service.theme()).toBe('light');
    expect(document.documentElement.getAttribute('data-theme')).toBe('light');

    service.set('dark');
    expect(service.theme()).toBe('dark');
    expect(document.documentElement.getAttribute('data-theme')).toBe('dark');
  });
});
