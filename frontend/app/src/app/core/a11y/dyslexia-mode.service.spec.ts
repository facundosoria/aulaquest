import { TestBed } from '@angular/core/testing';

import { DyslexiaModeService } from './dyslexia-mode.service';

describe('DyslexiaModeService', () => {
  const root = document.documentElement;

  beforeEach(() => {
    localStorage.clear();
    root.removeAttribute('data-dyslexia');
    TestBed.configureTestingModule({});
  });

  it('starts off when nothing is stored', () => {
    const service = TestBed.inject(DyslexiaModeService);
    expect(service.enabled()).toBe(false);
    expect(root.hasAttribute('data-dyslexia')).toBe(false);
  });

  it('applies and persists the mode, and clears it when turned off', () => {
    const service = TestBed.inject(DyslexiaModeService);

    service.set(true);
    expect(root.getAttribute('data-dyslexia')).toBe('on');
    expect(localStorage.getItem('tpi-dyslexia-mode')).toBe('on');

    service.set(false);
    expect(root.hasAttribute('data-dyslexia')).toBe(false);
    expect(localStorage.getItem('tpi-dyslexia-mode')).toBeNull();
  });

  it('restores the stored mode on startup', () => {
    localStorage.setItem('tpi-dyslexia-mode', 'on');
    const service = TestBed.inject(DyslexiaModeService);
    expect(service.enabled()).toBe(true);
    expect(root.getAttribute('data-dyslexia')).toBe('on');
  });
});
