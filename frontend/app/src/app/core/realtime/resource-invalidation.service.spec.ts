import { Injector } from '@angular/core';
import { TestBed } from '@angular/core/testing';

import { afterEach, beforeEach, describe, expect, it, vi, type Mock } from 'vitest';

import {
  NOTIFICATION_EVENT_SOURCE_FACTORY,
  NotificationStreamService,
  type NotificationEventSourceFactory,
} from './notification-stream.service';
import {
  INVALIDATION_DEBOUNCE_MS,
  ResourceInvalidationService,
  type InvalidationScope,
} from './resource-invalidation.service';

class FakeEventSource {
  closed = false;
  onmessage: ((event: MessageEvent<string>) => void) | null = null;
  onopen: (() => void) | null = null;
  private readonly listeners = new Map<string, EventListener[]>();

  addEventListener(type: string, listener: EventListener): void {
    const current = this.listeners.get(type) ?? [];
    current.push(listener);
    this.listeners.set(type, current);
  }

  close(): void {
    this.closed = true;
  }

  emit(type: string, data: string): void {
    const event = new MessageEvent(type, { data });
    for (const listener of this.listeners.get(type) ?? []) {
      listener(event);
    }
  }
}

const COURSE = 'course-1';
const CHALLENGE = 'challenge-1';

function changed(resource = 'course-attempts', courseId = COURSE, challengeId = CHALLENGE): string {
  return JSON.stringify({
    resource,
    scope: { course_id: courseId, challenge_id: challengeId },
  });
}

describe('ResourceInvalidationService', () => {
  let service: ResourceInvalidationService;
  let sources: FakeEventSource[];
  let onChange: Mock<() => void>;

  const source = (): FakeEventSource => sources[sources.length - 1];

  function watch(
    scope: InvalidationScope | (() => InvalidationScope | null) = { courseId: COURSE },
  ): () => void {
    return TestBed.runInInjectionContext(() => service.watch('course-attempts', scope, onChange));
  }

  beforeEach(() => {
    sources = [];
    onChange = vi.fn<() => void>();
    vi.useFakeTimers({ toFake: ['setTimeout', 'clearTimeout'] });
    const factory: NotificationEventSourceFactory = () => {
      const created = new FakeEventSource();
      sources.push(created);
      return created as unknown as EventSource;
    };
    TestBed.configureTestingModule({
      providers: [{ provide: NOTIFICATION_EVENT_SOURCE_FACTORY, useValue: factory }],
    });
    service = TestBed.inject(ResourceInvalidationService);
  });

  afterEach(() => {
    vi.useRealTimers();
    TestBed.resetTestingModule();
  });

  it('reloadsAfterDebounceOnMatchingEvent', () => {
    watch({ courseId: COURSE, challengeId: CHALLENGE });

    source().emit('RESOURCE_CHANGED', changed());
    vi.advanceTimersByTime(INVALIDATION_DEBOUNCE_MS - 1);
    expect(onChange).not.toHaveBeenCalled();

    vi.advanceTimersByTime(1);
    expect(onChange).toHaveBeenCalledTimes(1);
  });

  it('matchesACourseWatcherForAnyChallenge', () => {
    watch({ courseId: COURSE });

    source().emit('RESOURCE_CHANGED', changed('course-attempts', COURSE, 'other-challenge'));
    vi.advanceTimersByTime(INVALIDATION_DEBOUNCE_MS);

    expect(onChange).toHaveBeenCalledTimes(1);
  });

  it('ignoresOtherResourcesAndScopes', () => {
    watch({ courseId: COURSE, challengeId: CHALLENGE });

    source().emit('RESOURCE_CHANGED', changed('something-else'));
    source().emit('RESOURCE_CHANGED', changed('course-attempts', 'other-course'));
    source().emit('RESOURCE_CHANGED', changed('course-attempts', COURSE, 'other-challenge'));
    vi.advanceTimersByTime(INVALIDATION_DEBOUNCE_MS * 2);

    expect(onChange).not.toHaveBeenCalled();
  });

  it('waitsWhileScopeIsNotReady', () => {
    let ready: InvalidationScope | null = null;
    watch(() => ready);

    source().emit('RESOURCE_CHANGED', changed());
    vi.advanceTimersByTime(INVALIDATION_DEBOUNCE_MS);
    expect(onChange).not.toHaveBeenCalled();

    ready = { courseId: COURSE };
    source().emit('RESOURCE_CHANGED', changed());
    vi.advanceTimersByTime(INVALIDATION_DEBOUNCE_MS);
    expect(onChange).toHaveBeenCalledTimes(1);
  });

  it('coalescesABurstIntoOneReload', () => {
    watch();

    for (let i = 0; i < 20; i++) {
      source().emit('RESOURCE_CHANGED', changed());
      vi.advanceTimersByTime(100);
    }
    vi.advanceTimersByTime(INVALIDATION_DEBOUNCE_MS);

    expect(onChange).toHaveBeenCalledTimes(1);
  });

  it('replaysEveryWatcherOnceOnReconnect', () => {
    const other = vi.fn<() => void>();
    watch();
    TestBed.runInInjectionContext(() =>
      service.watch('course-attempts', { courseId: 'unrelated' }, other),
    );

    source().onopen?.();
    source().onopen?.();
    vi.advanceTimersByTime(INVALIDATION_DEBOUNCE_MS);

    expect(onChange).toHaveBeenCalledTimes(1);
    expect(other).toHaveBeenCalledTimes(1);
  });

  it('doesNotReplayOnFirstOpen', () => {
    watch();

    source().onopen?.();
    vi.advanceTimersByTime(INVALIDATION_DEBOUNCE_MS);

    expect(onChange).not.toHaveBeenCalled();
  });

  it('doesNotReplayOnTheFirstOpenOfANewConnectionAfterRewatching', () => {
    const stop = watch();
    source().onopen?.();
    source().onopen?.();
    vi.advanceTimersByTime(INVALIDATION_DEBOUNCE_MS);
    stop();
    onChange.mockClear();

    watch();
    expect(sources).toHaveLength(2);
    source().onopen?.();
    vi.advanceTimersByTime(INVALIDATION_DEBOUNCE_MS);

    expect(onChange).not.toHaveBeenCalled();
  });

  it('matchesNumericIdsAsStrings', () => {
    watch({ courseId: '42' });

    source().emit(
      'RESOURCE_CHANGED',
      JSON.stringify({ resource: 'course-attempts', scope: { course_id: 42 } }),
    );
    vi.advanceTimersByTime(INVALIDATION_DEBOUNCE_MS);

    expect(onChange).toHaveBeenCalledTimes(1);
  });

  it('sharesTheConnectionWithOtherConsumersAndKeepsItOpenForThem', () => {
    const stream = TestBed.inject(NotificationStreamService);
    const bell = vi.fn<(data: string) => void>();
    stream.on('NOTIFICATION_RECEIVED', bell);
    stream.connect();

    const stop = watch();
    expect(sources).toHaveLength(1);

    stop();
    expect(source().closed).toBe(false);
    source().emit('NOTIFICATION_RECEIVED', '{}');
    expect(bell).toHaveBeenCalledTimes(1);
  });

  it('ignoresMalformedPayloads', () => {
    watch();

    expect(() => {
      source().emit('RESOURCE_CHANGED', '');
      source().emit('RESOURCE_CHANGED', 'not json');
      source().emit('RESOURCE_CHANGED', 'null');
      source().emit('RESOURCE_CHANGED', '{"scope":{"course_id":"course-1"}}');
    }).not.toThrow();
    vi.advanceTimersByTime(INVALIDATION_DEBOUNCE_MS);

    expect(onChange).not.toHaveBeenCalled();
  });

  it('destroyCancelsPendingReloadAndReleasesStream', () => {
    watch();
    const opened = source();

    opened.emit('RESOURCE_CHANGED', changed());
    TestBed.resetTestingModule();
    vi.advanceTimersByTime(INVALIDATION_DEBOUNCE_MS);

    expect(onChange).not.toHaveBeenCalled();
    expect(opened.closed).toBe(true);
  });

  it('stopFunctionUnwatches', () => {
    const stop = watch();
    const opened = source();

    opened.emit('RESOURCE_CHANGED', changed());
    stop();
    vi.advanceTimersByTime(INVALIDATION_DEBOUNCE_MS);

    expect(onChange).not.toHaveBeenCalled();
    expect(opened.closed).toBe(true);
  });

  it('throwsOutsideInjectionContextWithoutInjector', () => {
    expect(() => service.watch('course-attempts', { courseId: COURSE }, onChange)).toThrow();
  });

  it('acceptsAnExplicitInjector', () => {
    const injector = TestBed.inject(Injector);

    const stop = service.watch('course-attempts', { courseId: COURSE }, onChange, { injector });
    source().emit('RESOURCE_CHANGED', changed());
    vi.advanceTimersByTime(INVALIDATION_DEBOUNCE_MS);

    expect(onChange).toHaveBeenCalledTimes(1);
    stop();
  });
});
