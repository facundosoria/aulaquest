import { TestBed } from '@angular/core/testing';
import { afterEach, beforeEach, describe, expect, it } from 'vitest';
import { WidgetAccentService } from './widget-accent.service';

describe('WidgetAccentService', () => {
  beforeEach(() => {
    localStorage.clear();
    document.documentElement.removeAttribute('data-accent');
    TestBed.configureTestingModule({});
  });

  afterEach(() => {
    localStorage.clear();
    document.documentElement.removeAttribute('data-accent');
  });

  it('defaults to blue and applies data-accent on <html>', () => {
    const service = TestBed.inject(WidgetAccentService);
    expect(service.accent()).toBe('blue');
    expect(document.documentElement.getAttribute('data-accent')).toBe('blue');
  });

  it('updates data-accent and persists the selection in localStorage', () => {
    const service = TestBed.inject(WidgetAccentService);
    service.set('violet');
    expect(service.accent()).toBe('violet');
    expect(document.documentElement.getAttribute('data-accent')).toBe('violet');
    expect(localStorage.getItem('generic-ui-widget-accent')).toBe('violet');
  });

  it('restores a valid stored accent on startup', () => {
    localStorage.setItem('generic-ui-widget-accent', 'teal');
    const service = TestBed.inject(WidgetAccentService);
    expect(service.accent()).toBe('teal');
    expect(document.documentElement.getAttribute('data-accent')).toBe('teal');
  });

  it('falls back to blue when storage holds an unknown value', () => {
    localStorage.setItem('generic-ui-widget-accent', 'red');
    const service = TestBed.inject(WidgetAccentService);
    expect(service.accent()).toBe('blue');
    expect(document.documentElement.getAttribute('data-accent')).toBe('blue');
  });

  it('resets back to blue', () => {
    const service = TestBed.inject(WidgetAccentService);
    service.set('sky');
    service.reset();
    expect(service.accent()).toBe('blue');
    expect(document.documentElement.getAttribute('data-accent')).toBe('blue');
  });
});
