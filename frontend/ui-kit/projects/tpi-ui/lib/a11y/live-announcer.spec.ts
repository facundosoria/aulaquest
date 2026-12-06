import { TestBed } from '@angular/core/testing';
import { afterEach, describe, expect, it, vi } from 'vitest';
import { GenericLiveAnnouncer } from './live-announcer';

describe('GenericLiveAnnouncer', () => {
  afterEach(() => {
    vi.useRealTimers();
    document
      .querySelectorAll('[data-generic-announcer],[data-generic-announcer-assertive]')
      .forEach(region => region.remove());
  });

  const polite = () => document.querySelector('[data-generic-announcer]');
  const assertive = () => document.querySelector('[data-generic-announcer-assertive]');

  it('announces politely by default through the shared status region', () => {
    vi.useFakeTimers();
    TestBed.inject(GenericLiveAnnouncer).announce('3 results');
    vi.runAllTimers();
    expect(polite()?.getAttribute('role')).toBe('status');
    expect(polite()?.getAttribute('aria-live')).toBe('polite');
    expect(polite()?.textContent).toBe('3 results');
  });

  it('announces assertively through an alert region', () => {
    vi.useFakeTimers();
    TestBed.inject(GenericLiveAnnouncer).announce('Connection lost', 'assertive');
    vi.runAllTimers();
    expect(assertive()?.getAttribute('role')).toBe('alert');
    expect(assertive()?.getAttribute('aria-live')).toBe('assertive');
    expect(assertive()?.textContent).toBe('Connection lost');
    expect(polite()).toBeNull();
  });

  it('reuses one region per politeness and replaces its text', () => {
    vi.useFakeTimers();
    const announcer = TestBed.inject(GenericLiveAnnouncer);
    announcer.announce('one', 'assertive');
    announcer.announce('two', 'assertive');
    announcer.announce('a');
    announcer.announce('b');
    vi.runAllTimers();
    expect(document.querySelectorAll('[data-generic-announcer-assertive]')).toHaveLength(1);
    expect(document.querySelectorAll('[data-generic-announcer]')).toHaveLength(1);
    expect(assertive()?.textContent).toBe('two');
    expect(polite()?.textContent).toBe('b');
  });

  it('ignores empty messages', () => {
    const announcer = TestBed.inject(GenericLiveAnnouncer);
    announcer.announce('');
    announcer.announce('', 'assertive');
    expect(polite()).toBeNull();
    expect(assertive()).toBeNull();
  });

  it('re-announces a repeated assertive message after clearing', () => {
    vi.useFakeTimers();
    const announcer = TestBed.inject(GenericLiveAnnouncer);
    announcer.announce('x', 'assertive');
    vi.runAllTimers();
    announcer.announce('x', 'assertive');
    expect(assertive()?.textContent).toBe('');
    vi.runAllTimers();
    expect(assertive()?.textContent).toBe('x');
  });

  it('clear empties both regions and cancels queued messages', () => {
    vi.useFakeTimers();
    const announcer = TestBed.inject(GenericLiveAnnouncer);
    announcer.announce('a');
    announcer.announce('b', 'assertive');
    announcer.clear();
    vi.runAllTimers();
    expect(polite()?.textContent).toBe('');
    expect(assertive()?.textContent).toBe('');
  });
});
