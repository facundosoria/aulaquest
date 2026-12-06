import { signal } from '@angular/core';
import { TestBed } from '@angular/core/testing';

import { vi } from 'vitest';

import { AutoDismiss } from './auto-dismiss';

describe('AutoDismiss', () => {
  const notice = signal<string | undefined>(undefined);
  let autoDismiss: AutoDismiss;

  beforeEach(() => {
    vi.useFakeTimers();
    notice.set(undefined);
    autoDismiss = TestBed.runInInjectionContext(() => new AutoDismiss(notice, 1000));
  });

  afterEach(() => vi.useRealTimers());

  function show(message: string | undefined): void {
    notice.set(message);
    TestBed.tick();
  }

  function focusEvent(relatedTarget: EventTarget | null, currentTarget?: EventTarget): FocusEvent {
    const event = new FocusEvent('focusout', { relatedTarget });
    if (currentTarget) Object.defineProperty(event, 'currentTarget', { value: currentTarget });
    return event;
  }

  it('clears the notice once the delay passes', () => {
    show('failed');
    vi.advanceTimersByTime(999);
    expect(notice()).toBe('failed');

    vi.advanceTimersByTime(1);
    expect(notice()).toBeUndefined();
  });

  it('restarts the wait with a new notice', () => {
    show('failed');
    vi.advanceTimersByTime(900);
    show(undefined);
    show('failed again');
    vi.advanceTimersByTime(900);

    expect(notice()).toBe('failed again');
  });

  it('waits while the pointer is on the notice and starts over when it leaves', () => {
    show('failed');
    autoDismiss.pointerEnter();
    TestBed.tick();
    vi.advanceTimersByTime(5000);
    expect(notice()).toBe('failed');

    autoDismiss.pointerLeave();
    TestBed.tick();
    vi.advanceTimersByTime(1000);
    expect(notice()).toBeUndefined();
  });

  it('keeps waiting when the pointer leaves but the focus stays on the notice', () => {
    show('failed');
    autoDismiss.focusIn();
    autoDismiss.pointerEnter();
    autoDismiss.pointerLeave();
    TestBed.tick();
    vi.advanceTimersByTime(5000);
    expect(notice()).toBe('failed');

    autoDismiss.focusOut(focusEvent(null));
    TestBed.tick();
    vi.advanceTimersByTime(1000);
    expect(notice()).toBeUndefined();
  });

  it('keeps waiting when the focus leaves but the pointer stays on the notice', () => {
    show('failed');
    autoDismiss.pointerEnter();
    autoDismiss.focusIn();
    autoDismiss.focusOut(focusEvent(null));
    TestBed.tick();
    vi.advanceTimersByTime(5000);
    expect(notice()).toBe('failed');
  });

  it('ignores a focus move between controls inside the notice', () => {
    const host = document.createElement('div');
    const inner = document.createElement('button');
    host.append(inner);
    show('failed');
    autoDismiss.focusIn();
    autoDismiss.focusOut(focusEvent(inner, host));
    TestBed.tick();
    vi.advanceTimersByTime(5000);
    expect(notice()).toBe('failed');
  });

  it('starts the next notice unpaused after one that left while hovered and focused', () => {
    show('failed');
    autoDismiss.pointerEnter();
    autoDismiss.focusIn();
    show(undefined);
    show('failed again');
    vi.advanceTimersByTime(1000);
    expect(notice()).toBeUndefined();
  });

  it('closes on demand and leaves no timer behind when the page is destroyed', () => {
    show('failed');
    autoDismiss.dismiss();
    expect(notice()).toBeUndefined();

    show('failed');
    TestBed.resetTestingModule();
    expect(vi.getTimerCount()).toBe(0);
  });
});
