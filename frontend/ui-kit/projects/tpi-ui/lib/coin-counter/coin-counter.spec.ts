import { ComponentFixture, TestBed } from '@angular/core/testing';
import { beforeEach, describe, expect, it, vi } from 'vitest';
import { AppearanceService } from '../theme/appearance.service';
import { GenericCoinCounter } from './coin-counter';

describe('GenericCoinCounter', () => {
  let fixture: ComponentFixture<GenericCoinCounter>;
  let appearance: AppearanceService;

  beforeEach(async () => {
    localStorage.clear();
    document.documentElement.removeAttribute('data-appearance');
    document.documentElement.removeAttribute('data-a11y-motion');

    await TestBed.configureTestingModule({
      imports: [GenericCoinCounter],
    }).compileComponents();

    appearance = TestBed.inject(AppearanceService);
    fixture = TestBed.createComponent(GenericCoinCounter);
    fixture.componentRef.setInput('count', 12);
    fixture.detectChanges();
  });

  it('should show the pixel coin and the amount in arcade mode', () => {
    expect(fixture.nativeElement.querySelector('generic-item-icon')).toBeTruthy();
    expect(fixture.nativeElement.textContent).toContain('12');
    expect(fixture.nativeElement.textContent).not.toContain('monedas');
  });

  it('should keep the coin and spell out the unit in sober mode', () => {
    appearance.set('sober');
    fixture.detectChanges();
    expect(fixture.nativeElement.querySelector('generic-item-icon')).toBeTruthy();
    expect(fixture.nativeElement.textContent).toContain('monedas');
    expect(fixture.nativeElement.textContent).toContain('12');
  });

  it('should build the accessible name from the overridable term', () => {
    expect(fixture.nativeElement.getAttribute('aria-label')).toBe('Monedas: 12');
    fixture.componentRef.setInput('coinsLabel', 'Coins:');
    fixture.detectChanges();
    expect(fixture.nativeElement.getAttribute('aria-label')).toBe('Coins: 12');
  });

  it('should expose an overridable visible unit', () => {
    appearance.set('sober');
    fixture.componentRef.setInput('unitLabel', 'coins');
    fixture.detectChanges();
    expect(fixture.nativeElement.textContent).toContain('coins');
    expect(fixture.nativeElement.textContent).not.toContain('monedas');
  });

  it('should group the digits with the given locale', () => {
    fixture.componentRef.setInput('count', 12345);
    fixture.componentRef.setInput('locale', 'en-US');
    fixture.detectChanges();
    expect(fixture.nativeElement.textContent).toContain('12,345');
  });

  it('does not animate by default and displays the new value immediately', () => {
    fixture.componentRef.setInput('count', 99);
    fixture.detectChanges();
    expect(fixture.nativeElement.textContent).toContain('99');
    expect(fixture.componentInstance.displayedCount()).toBe(99);
  });

  it('renders the count synchronously on the first detectChanges with default inputs', () => {
    const freshFixture = TestBed.createComponent(GenericCoinCounter);
    freshFixture.componentRef.setInput('count', 42);
    freshFixture.detectChanges();
    expect(freshFixture.nativeElement.querySelector('.tpi-num')?.textContent?.trim()).toBe('42');
    expect(freshFixture.componentInstance.shownCount()).toBe(42);
  });

  it('updates the count immediately when count changes with animation off', () => {
    fixture.componentRef.setInput('count', 500);
    fixture.detectChanges();
    expect(fixture.nativeElement.querySelector('.tpi-num')?.textContent?.trim()).toBe('500');
    expect(fixture.componentInstance.shownCount()).toBe(500);
  });

  it('animates count-up to the final value using requestAnimationFrame when animated is true', () => {
    vi.useFakeTimers();
    try {
      fixture.componentRef.setInput('animated', true);
      fixture.componentRef.setInput('animationDurationMs', 600);
      fixture.detectChanges();

      fixture.componentRef.setInput('count', 100);
      fixture.detectChanges();

      vi.advanceTimersByTime(300);
      fixture.detectChanges();
      const midValue = fixture.componentInstance.displayedCount();
      expect(midValue).toBeGreaterThan(12);
      expect(midValue).toBeLessThan(100);

      vi.advanceTimersByTime(300);
      fixture.detectChanges();
      expect(fixture.componentInstance.displayedCount()).toBe(100);
      expect(fixture.nativeElement.textContent).toContain('100');
    } finally {
      vi.useRealTimers();
    }
  });

  it('retargets mid-animation smoothly when target count changes', () => {
    vi.useFakeTimers();
    try {
      fixture.componentRef.setInput('animated', true);
      fixture.componentRef.setInput('animationDurationMs', 600);
      fixture.detectChanges();

      fixture.componentRef.setInput('count', 100);
      fixture.detectChanges();
      vi.advanceTimersByTime(300);
      fixture.detectChanges();

      // Mid-animation decrease
      fixture.componentRef.setInput('count', 20);
      fixture.detectChanges();
      vi.advanceTimersByTime(600);
      fixture.detectChanges();
      expect(fixture.componentInstance.displayedCount()).toBe(20);
      expect(fixture.nativeElement.textContent).toContain('20');
    } finally {
      vi.useRealTimers();
    }
  });

  it('bypasses animation when prefers-reduced-motion is active', () => {
    // Check via data-a11y-motion attribute
    document.documentElement.setAttribute('data-a11y-motion', 'reduce');
    try {
      fixture.componentRef.setInput('animated', true);
      fixture.componentRef.setInput('count', 80);
      fixture.detectChanges();
      expect(fixture.componentInstance.displayedCount()).toBe(80);
    } finally {
      document.documentElement.removeAttribute('data-a11y-motion');
    }

    // Check via window.matchMedia
    vi.stubGlobal('matchMedia', (query: string) => ({
      matches: query === '(prefers-reduced-motion: reduce)',
    }));
    try {
      fixture.componentRef.setInput('count', 150);
      fixture.detectChanges();
      expect(fixture.componentInstance.displayedCount()).toBe(150);
    } finally {
      vi.unstubAllGlobals();
    }
  });

  it('cancels pending animation frames when destroyed', () => {
    vi.useFakeTimers();
    const cancelSpy = vi.spyOn(window, 'cancelAnimationFrame');
    try {
      fixture.componentRef.setInput('animated', true);
      fixture.detectChanges();
      fixture.componentRef.setInput('count', 200);
      fixture.detectChanges();
      fixture.destroy();
      expect(cancelSpy).toHaveBeenCalled();
    } finally {
      cancelSpy.mockRestore();
      vi.useRealTimers();
    }
  });

  it('keeps the accessible name pointing at the final value at all times', () => {
    vi.useFakeTimers();
    try {
      fixture.componentRef.setInput('animated', true);
      fixture.detectChanges();
      fixture.componentRef.setInput('count', 250);
      fixture.detectChanges();
      expect(fixture.nativeElement.getAttribute('aria-label')).toBe('Monedas: 250');
      expect(fixture.nativeElement.querySelector('.tpi-num')?.getAttribute('aria-hidden')).toBe(
        'true',
      );
      vi.advanceTimersByTime(300);
      fixture.detectChanges();
      expect(fixture.nativeElement.getAttribute('aria-label')).toBe('Monedas: 250');
    } finally {
      vi.useRealTimers();
    }
  });
});
