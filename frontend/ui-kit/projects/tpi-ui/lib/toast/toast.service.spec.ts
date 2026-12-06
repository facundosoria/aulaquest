import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest';
import { ToastService } from './toast.service';

describe('ToastService', () => {
  let service: ToastService;

  beforeEach(() => {
    vi.useFakeTimers();
    service = new ToastService();
  });

  afterEach(() => {
    vi.useRealTimers();
  });

  it('should add a toast and dismiss it after the default duration', () => {
    service.show('Listo');
    expect(service.toasts()).toHaveLength(1);
    expect(service.toasts()[0].message).toBe('Listo');

    vi.advanceTimersByTime(4000);
    expect(service.toasts()).toHaveLength(0);
  });

  it('should keep a sticky toast when duration is 0', () => {
    const id = service.show('Fijo', { duration: 0, tone: 'danger' });
    vi.advanceTimersByTime(10_000);
    expect(service.toasts()).toHaveLength(1);

    service.dismiss(id);
    expect(service.toasts()).toHaveLength(0);
  });

  it('should cancel the auto-dismiss timer when dismissed manually', () => {
    const id = service.show('Manual');
    service.dismiss(id);
    expect(vi.getTimerCount()).toBe(0);
  });

  it('should cancel every pending timer on clear', () => {
    service.show('A');
    service.show('B');
    service.clear();
    expect(service.toasts()).toHaveLength(0);
    expect(vi.getTimerCount()).toBe(0);
  });

  it('should hold the countdown while paused and resume it with the time left', () => {
    service.show('Pausado');
    vi.advanceTimersByTime(3000);
    service.pause();
    vi.advanceTimersByTime(10_000);
    expect(service.toasts()).toHaveLength(1);

    service.resume();
    vi.advanceTimersByTime(999);
    expect(service.toasts()).toHaveLength(1);
    vi.advanceTimersByTime(1);
    expect(service.toasts()).toHaveLength(0);
  });

  it('should not start the countdown of a toast shown while paused', () => {
    service.pause();
    service.show('En espera');
    vi.advanceTimersByTime(10_000);
    expect(service.toasts()).toHaveLength(1);

    service.resume();
    vi.advanceTimersByTime(4000);
    expect(service.toasts()).toHaveLength(0);
  });

  it('should keep a toast with an action until dismissed unless a duration is given', () => {
    service.show('Undo me', { action: { label: 'Undo', handler: vi.fn() } });
    service.show('Timed', { duration: 1000, action: { label: 'Undo', handler: vi.fn() } });
    vi.advanceTimersByTime(10_000);
    expect(service.toasts().map(t => t.message)).toEqual(['Undo me']);
  });

  it('should store title and action without changing the default shape', () => {
    const handler = vi.fn();
    service.show('Plain');
    service.show('Rich', { title: 'Heads up', action: { label: 'Undo', handler } });
    const [plain, rich] = service.toasts();
    expect('title' in plain).toBe(false);
    expect('dedupeKey' in plain).toBe(false);
    expect(rich.title).toBe('Heads up');
    expect(rich.action?.label).toBe('Undo');
  });

  it('should replace a toast with the same dedupeKey instead of stacking', () => {
    const first = service.show('One', { dedupeKey: 'k', tone: 'info' });
    const second = service.show('Two', { dedupeKey: 'k', tone: 'danger' });
    expect(second).toBe(first);
    expect(service.toasts()).toHaveLength(1);
    expect(service.toasts()[0]).toMatchObject({ message: 'Two', tone: 'danger' });
  });

  it('should restart the countdown when a duplicate refreshes a toast', () => {
    service.show('One', { dedupeKey: 'k', duration: 1000 });
    vi.advanceTimersByTime(800);
    service.show('Two', { dedupeKey: 'k', duration: 1000 });
    vi.advanceTimersByTime(800);
    expect(service.toasts()).toHaveLength(1);
    vi.advanceTimersByTime(200);
    expect(service.toasts()).toHaveLength(0);
  });

  it('should stack toasts with different or missing keys', () => {
    service.show('A', { dedupeKey: 'a' });
    service.show('B', { dedupeKey: 'b' });
    service.show('C');
    service.show('D');
    expect(service.toasts()).toHaveLength(4);
  });

  it('should show a new toast again once the keyed one was dismissed', () => {
    const first = service.show('One', { dedupeKey: 'k' });
    service.dismiss(first);
    const second = service.show('Two', { dedupeKey: 'k' });
    expect(second).not.toBe(first);
    expect(service.toasts()).toHaveLength(1);
  });
});
