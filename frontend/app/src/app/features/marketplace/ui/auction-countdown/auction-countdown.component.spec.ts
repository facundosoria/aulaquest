import { TestBed } from '@angular/core/testing';
import { afterEach, expect, it, vi } from 'vitest';

import { provideSpanishI18n } from '../../../../core/i18n/i18n-testing';
import { AuctionCountdownComponent } from './auction-countdown.component';

afterEach(() => vi.useRealTimers());

it('formats hours and changes both written urgency and progress with time remaining', () => {
  vi.useFakeTimers({ toFake: ['Date'] });
  vi.setSystemTime(new Date('2026-11-05T12:00:00Z'));
  TestBed.configureTestingModule({
    imports: [AuctionCountdownComponent],
    providers: [provideSpanishI18n()],
  });
  const fixture = TestBed.createComponent(AuctionCountdownComponent);
  fixture.componentRef.setInput('endsAt', '2026-11-07T12:00:00Z');
  fixture.componentRef.setInput('durationMinutes', 2880);
  fixture.detectChanges();
  const component = fixture.componentInstance;
  expect(component.tone()).toBe('success');
  component.remaining.set(12 * 3600);
  expect(component.tone()).toBe('gold');
  expect(component.displayTime()).toBe('12:00:00');
  component.remaining.set(39 * 60 + 51);
  fixture.detectChanges();
  expect(component.displayTime()).toBe('00:39:51');
  expect(component.tone()).toBe('danger');
  expect(component.elapsed()).toBeGreaterThan(98);
  expect((fixture.nativeElement as HTMLElement).textContent).toContain('\u00daltimo tramo');
  expect(
    (fixture.nativeElement as HTMLElement)
      .querySelector('.phase[role="status"]')
      ?.getAttribute('aria-live'),
  ).toBe('polite');
  component.remaining.set(0);
  fixture.detectChanges();
  expect(
    (fixture.nativeElement as HTMLElement)
      .querySelector('.phase[role="status"]')
      ?.getAttribute('aria-live'),
  ).toBe('off');
  expect(component.phase()).toBe('ended');
  expect(component.elapsed()).toBe(100);
});
