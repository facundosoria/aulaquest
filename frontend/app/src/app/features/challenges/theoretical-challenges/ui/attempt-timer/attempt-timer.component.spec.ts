import { ComponentFixture, TestBed } from '@angular/core/testing';
import { expect, vi } from 'vitest';

import { provideSpanishI18n } from '../../../../../core/i18n/i18n-testing';
import { AttemptTimerComponent, formatRemaining } from './attempt-timer.component';

describe('AttemptTimerComponent', () => {
  const now = new Date('2026-10-15T12:00:00Z');
  let fixture: ComponentFixture<AttemptTimerComponent>;
  let timer: AttemptTimerComponent;
  let element: HTMLElement;

  const minutesFromNow = (minutes: number): string =>
    new Date(now.getTime() + minutes * 60_000).toISOString();

  beforeEach(() => {
    vi.useFakeTimers();
    vi.setSystemTime(now);
    TestBed.configureTestingModule({
      imports: [AttemptTimerComponent],
      providers: [provideSpanishI18n()],
    });
    fixture = TestBed.createComponent(AttemptTimerComponent);
    timer = fixture.componentInstance;
    element = fixture.nativeElement as HTMLElement;
  });

  afterEach(() => {
    fixture.destroy();
    vi.useRealTimers();
  });

  const tick = (ms: number): void => {
    vi.advanceTimersByTime(ms);
    fixture.detectChanges();
  };

  it('formats what is left as minutes and seconds, with hours from one hour on', () => {
    expect(formatRemaining(14 * 60_000 + 5_000)).toBe('14:05');
    expect(formatRemaining(61 * 60_000)).toBe('1:01:00');
    expect(formatRemaining(-3_000)).toBe('0:00');
  });

  it('says the attempt has no time limit when there is no deadline', () => {
    fixture.detectChanges();

    expect(element.textContent).toContain('Sin límite de tiempo');
    expect(element.querySelector('[role="timer"]')).toBeNull();
    expect(timer.tone()).toBe('none');
  });

  it('counts down against the deadline and names the time for screen readers', () => {
    fixture.componentRef.setInput('closesAt', minutesFromNow(15));
    fixture.detectChanges();

    expect(element.textContent).toContain('15:00');
    expect(element.querySelector('[role="timer"]')?.getAttribute('aria-label')).toBe(
      'Tiempo restante: 15:00',
    );

    tick(65_000);
    expect(element.textContent).toContain('13:55');
    expect(timer.tone()).toBe('calm');
  });

  it('counts with the backend clock, not the computer one', () => {
    // The computer is two minutes behind the backend.
    fixture.componentRef.setInput('serverTime', minutesFromNow(2));
    fixture.componentRef.setInput('closesAt', minutesFromNow(10));
    fixture.detectChanges();

    expect(element.textContent).toContain('8:00');
  });

  it('a timer created later with the arrival time of the view does not start over (HU102)', () => {
    // The view arrived now, with 10 minutes left; the timer appears 3 minutes later (mode change).
    const receivedAt = now.getTime();
    vi.setSystemTime(now.getTime() + 3 * 60_000);
    fixture.componentRef.setInput('serverTime', now.toISOString());
    fixture.componentRef.setInput('receivedAt', receivedAt);
    fixture.componentRef.setInput('closesAt', minutesFromNow(10));
    fixture.detectChanges();

    expect(element.textContent).toContain('7:00');
  });

  it('turns amber at 5 minutes and red at 1, announcing each moment', () => {
    fixture.componentRef.setInput('closesAt', minutesFromNow(6));
    fixture.detectChanges();
    expect(timer.announcement()).toBeNull();

    tick(60_000);
    expect(timer.tone()).toBe('warning');
    expect(element.querySelector('[aria-live]')?.textContent).toContain('Quedan 5 minutos');

    tick(4 * 60_000);
    expect(timer.tone()).toBe('danger');
    expect(element.querySelector('[aria-live]')?.textContent).toContain('Queda 1 minuto');
  });

  it('says the time is up once, at 0', () => {
    const expired = vi.fn();
    timer.expired.subscribe(expired);
    fixture.componentRef.setInput('closesAt', minutesFromNow(0.05));
    fixture.detectChanges();
    expect(expired).not.toHaveBeenCalled();

    tick(3_000);
    tick(3_000);

    expect(element.textContent).toContain('0:00');
    expect(expired).toHaveBeenCalledTimes(1);
  });

  it('does not say the time is up once the attempt was submitted', () => {
    const expired = vi.fn();
    timer.expired.subscribe(expired);
    fixture.componentRef.setInput('closesAt', minutesFromNow(0.05));
    fixture.componentRef.setInput('stopped', true);
    fixture.detectChanges();

    tick(5_000);

    expect(expired).not.toHaveBeenCalled();
  });

  it('does not say the time is up for an attempt that is opened already past its deadline', () => {
    const expired = vi.fn();
    timer.expired.subscribe(expired);
    fixture.componentRef.setInput('closesAt', minutesFromNow(-5));
    fixture.detectChanges();

    tick(5_000);

    expect(element.textContent).toContain('0:00');
    expect(expired).not.toHaveBeenCalled();
  });

  it('tells the student to hand in by hand, not that answers are sent, when opened past the deadline', () => {
    fixture.componentRef.setInput('closesAt', minutesFromNow(-5));
    fixture.detectChanges();

    expect(timer.pastDeadline()).toBe(true);
    expect(timer.announcement()).toBe('pastDeadline');
    expect(element.querySelector('.past-deadline')?.textContent).toContain(
      'entregá cuando quieras',
    );
    expect(element.querySelector('[aria-live]')?.textContent).not.toContain('se entregan solas');
  });

  it('announces the automatic submit, and no notice, when the time runs out while open', () => {
    fixture.componentRef.setInput('closesAt', minutesFromNow(0.05));
    fixture.detectChanges();
    tick(3_000);
    tick(3_000);

    expect(timer.pastDeadline()).toBe(false);
    expect(timer.announcement()).toBe('expired');
    expect(element.querySelector('.past-deadline')).toBeNull();
    expect(element.querySelector('[aria-live]')?.textContent).toContain('se entregan solas');
  });

  it('only ticks while there is a deadline to count down to', () => {
    fixture.detectChanges();
    expect(vi.getTimerCount()).toBe(0);

    fixture.componentRef.setInput('closesAt', minutesFromNow(10));
    fixture.detectChanges();
    expect(vi.getTimerCount()).toBe(1);

    fixture.componentRef.setInput('stopped', true);
    fixture.detectChanges();
    expect(vi.getTimerCount()).toBe(0);
  });
});
