import { TestBed } from '@angular/core/testing';

import { beforeEach, describe, expect, it, vi } from 'vitest';

import {
  NOTIFICATION_EVENT_SOURCE_FACTORY,
  NotificationStreamService,
  type NotificationEventSourceFactory,
} from './notification-stream.service';

class FakeEventSource {
  closed = false;
  onmessage: ((event: MessageEvent<string>) => void) | null = null;
  onopen: (() => void) | null = null;
  private readonly listeners = new Map<string, EventListener[]>();

  constructor(
    readonly url: string,
    readonly withCredentials: boolean,
  ) {}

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
    if (type === 'message') {
      this.onmessage?.(event);
      return;
    }
    for (const listener of this.listeners.get(type) ?? []) {
      listener(event);
    }
  }
}

describe('NotificationStreamService', () => {
  let service: NotificationStreamService;
  let sources: FakeEventSource[];
  let factory: ReturnType<typeof vi.fn<NotificationEventSourceFactory>>;

  beforeEach(() => {
    sources = [];
    factory = vi.fn<NotificationEventSourceFactory>((url, withCredentials) => {
      const source = new FakeEventSource(url, withCredentials);
      sources.push(source);
      return source as unknown as EventSource;
    });
    TestBed.configureTestingModule({
      providers: [{ provide: NOTIFICATION_EVENT_SOURCE_FACTORY, useValue: factory }],
    });
    service = TestBed.inject(NotificationStreamService);
  });

  it('opensOneCredentialedStreamForManyConsumers', () => {
    service.connect();
    service.connect();

    expect(factory).toHaveBeenCalledTimes(1);
    expect(factory).toHaveBeenCalledWith('/api/notifications/stream', true);
  });

  it('closesOnlyOnLastDisconnect', () => {
    service.connect();
    service.connect();

    service.disconnect();
    expect(sources[0].closed).toBe(false);

    service.disconnect();
    expect(sources[0].closed).toBe(true);
  });

  it('deliversNamedEventsToListeners', () => {
    const received: string[] = [];
    service.connect();
    service.on('RESOURCE_CHANGED', data => received.push(data));

    sources[0].emit('RESOURCE_CHANGED', 'a');

    expect(received).toEqual(['a']);
  });

  it('deliversToListenersRegisteredBeforeConnect', () => {
    const received: string[] = [];
    service.on('RESOURCE_CHANGED', data => received.push(data));
    service.connect();

    sources[0].emit('RESOURCE_CHANGED', 'a');

    expect(received).toEqual(['a']);
  });

  it('deliversUnnamedMessagesToMessageListeners', () => {
    const received: string[] = [];
    service.on('message', data => received.push(data));
    service.connect();

    sources[0].emit('message', 'plain');

    expect(received).toEqual(['plain']);
  });

  it('stopsDeliveringAfterUnsubscribe', () => {
    const received: string[] = [];
    service.connect();
    const stop = service.on('RESOURCE_CHANGED', data => received.push(data));

    sources[0].emit('RESOURCE_CHANGED', 'a');
    stop();
    sources[0].emit('RESOURCE_CHANGED', 'b');

    expect(received).toEqual(['a']);
  });

  it('countsOpensAndNotifiesOpenListeners', () => {
    const counts: number[] = [];
    service.onOpen(count => counts.push(count));
    service.connect();

    sources[0].onopen?.();
    sources[0].onopen?.();

    expect(service.opens()).toBe(2);
    expect(counts).toEqual([1, 2]);
  });

  it('flagsOnlyReopensOfTheSameSourceAsReconnections', () => {
    const flags: boolean[] = [];
    service.onOpen((_count, reconnect) => flags.push(reconnect));
    service.connect();
    sources[0].onopen?.();
    sources[0].onopen?.();
    service.disconnect();

    service.connect();
    sources[1].onopen?.();

    expect(flags).toEqual([false, true, false]);
    expect(service.opens()).toBe(3);
  });

  it('attachesALateListenerOnceToTheOpenSource', () => {
    const received: string[] = [];
    service.connect();
    service.on('RESOURCE_CHANGED', data => received.push(data));
    service.on('RESOURCE_CHANGED', data => received.push(`second:${data}`));

    sources[0].emit('RESOURCE_CHANGED', 'a');

    expect(received).toEqual(['a', 'second:a']);
  });

  it('keepsListenersAcrossFullDisconnectAndReconnect', () => {
    const received: string[] = [];
    service.connect();
    service.on('RESOURCE_CHANGED', data => received.push(data));
    service.disconnect();

    service.connect();
    expect(sources).toHaveLength(2);
    sources[1].emit('RESOURCE_CHANGED', 'again');

    expect(received).toEqual(['again']);
  });
});
