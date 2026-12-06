import { ComponentFixture, TestBed } from '@angular/core/testing';
import { beforeEach, describe, expect, it } from 'vitest';

import { provideFakeI18n } from '../../../../core/i18n/i18n-testing';
import {
  COUNTDOWN_CRITICAL_BELOW_MS,
  CountdownComponent,
  countdownParts,
  countdownText,
} from './countdown.component';

const SECOND = 1_000;
const MINUTE = 60 * SECOND;
const HOUR = 60 * MINUTE;
const DAY = 24 * HOUR;
const UNITS = { day: 'd', hour: 'h', minute: 'min' };

describe('countdownText', () => {
  it('counts days, hours and minutes from a day on', () => {
    const left = 2 * DAY + 3 * HOUR + 15 * MINUTE + 9 * SECOND;
    expect(countdownText(countdownParts(left), UNITS)).toBe('2 d 03 h 15 min');
  });

  it('counts hours, minutes and seconds under a day', () => {
    const left = 5 * HOUR + 42 * MINUTE + 9 * SECOND;
    expect(countdownText(countdownParts(left), UNITS)).toBe('05:42:09');
  });

  it('never goes below zero', () => {
    expect(countdownText(countdownParts(-5), UNITS)).toBe('00:00:00');
  });
});

describe('CountdownComponent', () => {
  let fixture: ComponentFixture<CountdownComponent>;
  const NOW = Date.parse('2026-11-05T12:00:00Z');

  const show = (leftMs: number): HTMLElement => {
    fixture.componentRef.setInput('end', new Date(NOW + leftMs).toISOString());
    fixture.componentRef.setInput('now', NOW);
    fixture.detectChanges();
    return fixture.nativeElement as HTMLElement;
  };

  beforeEach(() => {
    TestBed.configureTestingModule({
      imports: [CountdownComponent],
      providers: [provideFakeI18n()],
    });
    fixture = TestBed.createComponent(CountdownComponent);
  });

  it('shows the time left in a timer that a screen reader reads as a sentence', () => {
    const timer = show(5 * HOUR + 42 * MINUTE + 9 * SECOND).querySelector('[role="timer"]');
    expect(timer?.textContent?.trim()).toBe('05:42:09');
    expect(timer?.getAttribute('aria-live')).toBe('off');
    expect(timer?.getAttribute('aria-label')).toBe(
      'marketplace.studentAuctions.countdownSpokenClock',
    );
  });

  it('turns critical only in the last hour', () => {
    expect(show(COUNTDOWN_CRITICAL_BELOW_MS + MINUTE).hasAttribute('data-critical')).toBe(false);
    expect(show(COUNTDOWN_CRITICAL_BELOW_MS - MINUTE).hasAttribute('data-critical')).toBe(true);
  });

  it('shows zero once the end has passed', () => {
    const host = show(-MINUTE);
    expect(host.querySelector('[role="timer"]')?.textContent?.trim()).toBe('00:00:00');
    expect(host.hasAttribute('data-critical')).toBe(true);
  });

  it('reads an end without an offset as UTC', () => {
    // 22:27Z is 19:27 in Argentina; the end is 02:42:26Z, so 4 h 15 min 26 s are left.
    fixture.componentRef.setInput('end', '2026-11-07T02:42:26.764754');
    fixture.componentRef.setInput('now', Date.parse('2026-11-06T22:27:00Z'));
    fixture.detectChanges();
    const timer = (fixture.nativeElement as HTMLElement).querySelector('[role="timer"]');
    expect(timer?.textContent?.trim()).toBe('04:15:26');
  });
});
