import { TestBed } from '@angular/core/testing';
import { afterEach, describe, expect, it, vi } from 'vitest';
import { GenericCountdownTimer } from './countdown-timer';

describe('GenericCountdownTimer', () => {
  afterEach(() => {
    TestBed.resetTestingModule();
    vi.restoreAllMocks();
    vi.useRealTimers();
  });

  function setup(inputs: Record<string, unknown>) {
    vi.useFakeTimers();
    vi.setSystemTime(new Date('2026-10-17T12:00:00Z'));
    const fixture = TestBed.createComponent(GenericCountdownTimer);
    for (const [key, value] of Object.entries(inputs)) fixture.componentRef.setInput(key, value);
    const expired = vi.fn();
    fixture.componentInstance.expired.subscribe(expired);
    fixture.detectChanges();
    return { fixture, expired };
  }

  it('keeps relative pause/resume behavior and expires once', () => {
    const { fixture, expired } = setup({ durationSeconds: 2 });
    expect(fixture.componentInstance.display()).toBe('00:02');
    fixture.componentInstance.togglePause();
    vi.advanceTimersByTime(3000);
    expect(fixture.componentInstance.display()).toBe('00:02');
    fixture.componentInstance.togglePause();
    vi.advanceTimersByTime(5000);
    fixture.detectChanges();
    expect(expired).toHaveBeenCalledTimes(1);
    expect(fixture.nativeElement.querySelector('[role="status"]').textContent).toContain(
      'Tiempo agotado',
    );
  });

  it.each([{ showPauseControl: false }])('removes hidden controls from the DOM: %j', inputs => {
    const { fixture } = setup({ durationSeconds: 10, ...inputs });
    expect(fixture.nativeElement.querySelector('button')).toBeNull();
    expect(fixture.nativeElement.querySelector('[role="timer"]').getAttribute('aria-live')).toBe(
      'off',
    );
  });

  it.each([
    ['md', null],
    ['sm', 'sm'],
    ['lg', 'lg'],
  ])('exposes the %s size on the chip', (size, attribute) => {
    const { fixture } = setup({ durationSeconds: 10, size });
    expect(fixture.nativeElement.querySelector('.tpi-countdown').getAttribute('data-size')).toBe(
      attribute,
    );
  });

  it('recomputes deadlines from wall time and cannot pause them', () => {
    const { fixture, expired } = setup({
      endsAt: '2026-10-19T16:00:00Z',
      format: 'compact',
      paused: true,
    });
    expect(fixture.componentInstance.display()).toBe('2 d 4 h');
    expect(fixture.nativeElement.querySelector('button')).toBeNull();
    vi.setSystemTime(new Date('2026-10-19T15:30:00Z'));
    vi.advanceTimersByTime(1000);
    expect(fixture.componentInstance.display()).toBe('30 min');
    vi.setSystemTime(new Date('2026-10-20T12:00:00Z'));
    vi.advanceTimersByTime(1000);
    expect(expired).toHaveBeenCalledTimes(1);
  });

  it('shows the duration format as HH:MM:SS with a day prefix', () => {
    const { fixture } = setup({ durationSeconds: 2 * 3600 + 14 * 60 + 9, format: 'duration' });
    expect(fixture.componentInstance.display()).toBe('02:14:09');
    const days = setup({
      durationSeconds: 86400 + 3 * 3600 + 20 * 60 + 11,
      format: 'duration',
    }).fixture;
    expect(days.componentInstance.display()).toBe('1 d 03:20:11');
  });

  it.each(['invalid', '2026-10-16T12:00:00Z'])('expires safely for deadline %s', endsAt => {
    const { fixture, expired } = setup({ endsAt });
    expect(fixture.componentInstance.display()).toBe('00:00');
    expect(expired).toHaveBeenCalledTimes(1);
  });

  it('preserves the initial duration and urgency when a parent recalculates its remaining time', () => {
    const { fixture, expired } = setup({ durationSeconds: 100 });
    vi.advanceTimersByTime(92000);
    fixture.componentRef.setInput('durationSeconds', 8);
    fixture.detectChanges();
    expect(fixture.componentInstance.display()).toBe('00:08');
    expect(fixture.componentInstance.critical()).toBe(true);
    fixture.componentRef.setInput('autoStart', false);
    fixture.detectChanges();
    vi.advanceTimersByTime(8000);
    expect(expired).toHaveBeenCalledTimes(1);
    fixture.componentRef.setInput('durationSeconds', 60);
    fixture.detectChanges();
    expect(fixture.componentInstance.display()).toBe('00:00');
    expect(expired).toHaveBeenCalledTimes(1);
  });

  it.each([undefined, 0, -1, Number.NaN, Number.POSITIVE_INFINITY])(
    'does not expire an unconfigured relative timer: %s',
    durationSeconds => {
      const { fixture, expired } = setup(durationSeconds === undefined ? {} : { durationSeconds });
      vi.advanceTimersByTime(10000);
      expect(expired).not.toHaveBeenCalled();
      expect(fixture.componentInstance.critical()).toBe(false);
      expect(fixture.nativeElement.querySelector('button')).toBeNull();
      expect(vi.getTimerCount()).toBe(0);
    },
  );

  it('allows explicit relative restart and clears its interval on destroy', () => {
    const { fixture } = setup({ durationSeconds: 10 });
    fixture.componentRef.setInput('durationSeconds', 60);
    fixture.detectChanges();
    expect(fixture.componentInstance.display()).toBe('00:10');
    const interval = vi.spyOn(globalThis, 'setInterval');
    const clear = vi.spyOn(globalThis, 'clearInterval');
    fixture.componentInstance.restart();
    expect(fixture.componentInstance.display()).toBe('01:00');
    const restartedInterval = interval.mock.results[0].value;
    fixture.destroy();
    expect(clear).toHaveBeenCalledWith(restartedInterval);
    interval.mockRestore();
    clear.mockRestore();
  });

  it('reconfigures only when the absolute deadline changes', () => {
    const { fixture, expired } = setup({ endsAt: '2026-10-17T12:00:01Z' });
    vi.advanceTimersByTime(1000);
    expect(expired).toHaveBeenCalledTimes(1);
    fixture.componentRef.setInput('endsAt', '2026-10-17T12:00:03Z');
    fixture.detectChanges();
    expect(fixture.componentInstance.display()).toBe('00:02');
    vi.advanceTimersByTime(2000);
    expect(expired).toHaveBeenCalledTimes(2);
  });

  it('keeps external relative pause control independent of button visibility', () => {
    const { fixture } = setup({ durationSeconds: 10, showPauseControl: false, paused: true });
    vi.advanceTimersByTime(1000);
    expect(fixture.componentInstance.display()).toBe('00:10');
    fixture.componentRef.setInput('paused', false);
    vi.advanceTimersByTime(1000);
    expect(fixture.componentInstance.display()).toBe('00:09');
  });
});
