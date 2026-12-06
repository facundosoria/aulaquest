import { effect, signal, type WritableSignal } from '@angular/core';
import { TestBed } from '@angular/core/testing';
import { beforeEach, describe, expect, it, vi } from 'vitest';

import { PermissionsService } from '../../../../core/services/permissions.service';
import {
  RECOVERY_EVENT_SOURCE_FACTORY,
  RecoveryEventsService,
  type RecoveryStreamEvent,
} from './recovery-events.service';

class FakeEventSource {
  static instances: FakeEventSource[] = [];
  readonly listeners = new Map<string, (event: Event) => void>();
  readonly close = vi.fn<() => void>();
  onmessage: ((event: MessageEvent<string>) => void) | null = null;
  onopen: ((event: Event) => void) | null = null;
  onerror: ((event: Event) => void) | null = null;
  readyState = 1;

  constructor(
    readonly url: string,
    readonly options?: EventSourceInit,
  ) {
    FakeEventSource.instances.push(this);
  }

  addEventListener(type: string, listener: EventListenerOrEventListenerObject): void {
    this.listeners.set(type, listener as (event: Event) => void);
  }

  emit(type: string, payload: unknown): void {
    const event = { data: JSON.stringify(payload) } as MessageEvent<string>;
    this.listeners.get(type)?.(event);
  }
}

describe('RecoveryEventsService', () => {
  let service: RecoveryEventsService;
  let canEditRoadmap: WritableSignal<boolean>;

  beforeEach(() => {
    FakeEventSource.instances = [];
    canEditRoadmap = signal(true);
    TestBed.configureTestingModule({
      providers: [
        RecoveryEventsService,
        {
          provide: PermissionsService,
          useValue: {
            can: (capability: string): boolean => capability === 'editRoadmap' && canEditRoadmap(),
          },
        },
        {
          provide: RECOVERY_EVENT_SOURCE_FACTORY,
          useValue: (url: string, withCredentials: boolean): EventSource =>
            new FakeEventSource(url, { withCredentials }) as unknown as EventSource,
        },
      ],
    });
    service = TestBed.inject(RecoveryEventsService);
  });

  it('opens the staff stream with credentials and forwards each event payload', () => {
    const received: { type: RecoveryStreamEvent; payload: unknown }[] = [];
    service.subscribe('course 1', (type, payload) => received.push({ type, payload }));
    const source = FakeEventSource.instances[0];

    expect(source.url).toBe('/api/roadmap/courses/course%201/events');
    expect(source.options?.withCredentials).toBe(true);
    source.emit('recovery_retry_exhausted', { job_id: 'j-1' });

    expect(received).toEqual([{ type: 'recovery_retry_exhausted', payload: { job_id: 'j-1' } }]);
  });

  it('chooses the staff stream by the graph-write capability, including for a GESTOR', () => {
    canEditRoadmap.set(true);
    service.subscribe('c-1', () => undefined);
    expect(FakeEventSource.instances[0].url).toBe('/api/roadmap/courses/c-1/events');
  });

  it('chooses the student stream when the session lacks graph-write capability', () => {
    canEditRoadmap.set(false);
    const received: { type: RecoveryStreamEvent; payload: unknown }[] = [];
    service.subscribe('course 1', (type, payload) => received.push({ type, payload }));
    const source = FakeEventSource.instances[0];

    expect(source.url).toBe('/api/roadmap/courses/course%201/students/me/events');
    expect(source.options?.withCredentials).toBe(true);
    source.emit('ranking_changed', {});
    source.emit('badges_changed', { change: 'awarded' });

    expect(received).toEqual([
      { type: 'ranking_changed', payload: {} },
      { type: 'badges_changed', payload: { change: 'awarded' } },
    ]);
  });

  it('keeps separate connections when the same cohort is observed through different streams', () => {
    canEditRoadmap.set(true);
    const staffUnsubscribe = service.subscribe('c-1', () => undefined);
    const staff = FakeEventSource.instances[0];
    canEditRoadmap.set(false);
    const studentUnsubscribe = service.subscribe('c-1', () => undefined);
    const student = FakeEventSource.instances[1];

    expect(staff.url).toBe('/api/roadmap/courses/c-1/events');
    expect(student.url).toBe('/api/roadmap/courses/c-1/students/me/events');
    staffUnsubscribe();
    expect(staff.close).toHaveBeenCalledOnce();
    expect(student.close).not.toHaveBeenCalled();
    studentUnsubscribe();
  });

  it('shares one course stream until its last consumer unsubscribes', () => {
    const first = vi.fn();
    const second = vi.fn();
    const unsubscribeFirst = service.subscribe('c-1', first);
    const source = FakeEventSource.instances[0];
    const unsubscribeSecond = service.subscribe('c-1', second);

    expect(FakeEventSource.instances).toHaveLength(1);
    source.emit('ranking_changed', {});
    expect(first).toHaveBeenCalledWith('ranking_changed', {});
    expect(second).toHaveBeenCalledWith('ranking_changed', {});

    unsubscribeFirst();
    expect(source.close).not.toHaveBeenCalled();
    unsubscribeSecond();
    expect(source.close).toHaveBeenCalledOnce();
  });

  it('notifies consumers to resync on reconnect and isolates listener failures', () => {
    const first = vi.fn(() => {
      throw new Error('broken consumer');
    });
    const second = vi.fn();
    service.subscribe('c-1', first);
    service.subscribe('c-1', second);
    const source = FakeEventSource.instances[0];
    source.onopen?.(new Event('open'));
    source.onopen?.(new Event('open'));
    source.emit('ranking_changed', {});

    expect(second).toHaveBeenNthCalledWith(1, 'resync', null);
    expect(second).toHaveBeenNthCalledWith(2, 'ranking_changed', {});
  });

  it('reopens a terminally closed source with backoff while consumers remain', () => {
    vi.useFakeTimers();
    try {
      const received: RecoveryStreamEvent[] = [];
      const unsubscribe = service.subscribe('c-1', type => received.push(type));
      const source = FakeEventSource.instances[0];
      source.readyState = 2;
      source.onerror?.(new Event('error'));
      expect(received).not.toContain('resync');

      vi.advanceTimersByTime(1000);

      expect(FakeEventSource.instances).toHaveLength(2);
      FakeEventSource.instances[1].onopen?.(new Event('open'));
      expect(received).toContain('resync');
      unsubscribe();
      vi.advanceTimersByTime(60_000);
      expect(FakeEventSource.instances).toHaveLength(2);
    } finally {
      vi.useRealTimers();
    }
  });

  it('gives up after five failed reconnections in a row, and a new consumer tries again', () => {
    vi.useFakeTimers();
    try {
      const unsubscribe = service.subscribe('c-1', () => undefined);
      for (let attempt = 0; attempt < 6; attempt++) {
        const source = FakeEventSource.instances.at(-1)!;
        source.readyState = 2;
        source.onerror?.(new Event('error'));
        vi.advanceTimersByTime(60_000);
      }

      // The first connection plus five retries; a 403/404 is not retried while the tab stays open.
      expect(FakeEventSource.instances).toHaveLength(6);
      const again = service.subscribe('c-1', () => undefined);
      expect(FakeEventSource.instances).toHaveLength(7);
      unsubscribe();
      again();
    } finally {
      vi.useRealTimers();
    }
  });

  it('ignores the error of a source that is no longer the current one', () => {
    vi.useFakeTimers();
    try {
      const unsubscribe = service.subscribe('c-1', () => undefined);
      const stale = FakeEventSource.instances[0];
      stale.readyState = 2;
      stale.onerror?.(new Event('error'));
      vi.advanceTimersByTime(1000);
      const current = FakeEventSource.instances[1];

      stale.onerror?.(new Event('error'));
      vi.advanceTimersByTime(60_000);

      expect(FakeEventSource.instances).toHaveLength(2);
      expect(current.close).not.toHaveBeenCalled();
      unsubscribe();
    } finally {
      vi.useRealTimers();
    }
  });

  it('moves an effect consumer to the staff stream when the capabilities arrive late', () => {
    canEditRoadmap.set(false);
    TestBed.runInInjectionContext(() =>
      effect(onCleanup => onCleanup(service.subscribe('c-1', () => undefined))),
    );
    TestBed.tick();
    const student = FakeEventSource.instances[0];
    expect(student.url).toBe('/api/roadmap/courses/c-1/students/me/events');

    canEditRoadmap.set(true);
    TestBed.tick();

    expect(student.close).toHaveBeenCalledOnce();
    expect(FakeEventSource.instances.at(-1)!.url).toBe('/api/roadmap/courses/c-1/events');
    expect(FakeEventSource.instances).toHaveLength(2);
  });
});
