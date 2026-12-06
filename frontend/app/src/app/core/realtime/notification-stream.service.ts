import { Injectable, InjectionToken, inject, signal, type Signal } from '@angular/core';

/** Opens the notification SSE connection. Tests replace it. */
export type NotificationEventSourceFactory = (url: string, withCredentials: boolean) => EventSource;

export const NOTIFICATION_EVENT_SOURCE_FACTORY = new InjectionToken<NotificationEventSourceFactory>(
  'NOTIFICATION_EVENT_SOURCE_FACTORY',
  {
    providedIn: 'root',
    factory: (): NotificationEventSourceFactory => {
      return (url: string, withCredentials: boolean): EventSource =>
        new EventSource(url, { withCredentials });
    },
  },
);

export const NOTIFICATION_STREAM_URL = '/api/notifications/stream';

/** Pseudo event type of the unnamed SSE messages. */
const MESSAGE_TYPE = 'message';

type StreamListener = (data: string) => void;

/** Receives the total open count and whether this open is a reconnection of the same source. */
export type StreamOpenListener = (openCount: number, reconnect: boolean) => void;

/**
 * Owns the single per-tab SSE connection to the notification stream.
 * Consumers share it through {@link connect} / {@link disconnect} (ref-counted) and subscribe to
 * events with {@link on}; listeners survive the source being closed and opened again.
 */
@Injectable({ providedIn: 'root' })
export class NotificationStreamService {
  private readonly createEventSource = inject(NOTIFICATION_EVENT_SOURCE_FACTORY);
  private readonly opensState = signal(0);
  private readonly listeners = new Map<string, Set<StreamListener>>();
  private readonly openListeners = new Set<StreamOpenListener>();
  private readonly attachedTypes = new Set<string>();
  private source: EventSource | null = null;
  private sourceOpens = 0;
  private subscribers = 0;

  /** Counts the times the stream connected, the first one and every reconnection. */
  readonly opens: Signal<number> = this.opensState.asReadonly();

  /** Takes one reference to the stream; the source is created for the first consumer. */
  connect(): EventSource {
    this.subscribers += 1;
    if (this.subscribers === 1 || !this.source) {
      this.open();
    }
    const active = this.source;
    if (!active) {
      throw new Error('Notification stream failed to open');
    }
    return active;
  }

  /** Releases one reference; the source closes with the last one. */
  disconnect(): void {
    this.subscribers = Math.max(0, this.subscribers - 1);
    if (this.subscribers === 0) {
      this.source?.close();
      this.source = null;
      this.attachedTypes.clear();
    }
  }

  /** Listens to a named SSE event, or to unnamed messages with `'message'`. Returns the unsubscribe. */
  on(type: string, listener: StreamListener): () => void {
    let set = this.listeners.get(type);
    if (!set) {
      set = new Set();
      this.listeners.set(type, set);
    }
    set.add(listener);
    if (this.source) {
      this.attach(this.source, type);
    }
    return () => {
      this.listeners.get(type)?.delete(listener);
    };
  }

  /**
   * Calls the listener on every (re)connection with the new total open count and whether
   * it is a reconnection of the same source (true from its second open on). The first open
   * of a freshly created source is never a reconnection, even after an earlier one closed.
   */
  onOpen(listener: StreamOpenListener): () => void {
    this.openListeners.add(listener);
    return () => {
      this.openListeners.delete(listener);
    };
  }

  private open(): void {
    const source = this.createEventSource(NOTIFICATION_STREAM_URL, true);
    this.source = source;
    this.sourceOpens = 0;
    this.attachedTypes.clear();
    source.onopen = (): void => {
      this.opensState.update(count => count + 1);
      this.sourceOpens += 1;
      const count = this.opensState();
      const reconnect = this.sourceOpens > 1;
      for (const listener of [...this.openListeners]) {
        listener(count, reconnect);
      }
    };
    for (const type of this.listeners.keys()) {
      this.attach(source, type);
    }
    // Unnamed messages always flow, even when nobody listens yet.
    this.attach(source, MESSAGE_TYPE);
  }

  private attach(source: EventSource, type: string): void {
    if (this.attachedTypes.has(type)) {
      return;
    }
    this.attachedTypes.add(type);
    if (type === MESSAGE_TYPE) {
      source.onmessage = (event: MessageEvent<string>): void => {
        this.dispatch(type, String(event.data));
      };
      return;
    }
    source.addEventListener(type, (event: Event) => {
      this.dispatch(type, readEventData(event));
    });
  }

  private dispatch(type: string, data: string): void {
    for (const listener of [...(this.listeners.get(type) ?? [])]) {
      listener(data);
    }
  }
}

function readEventData(event: Event): string {
  if (!('data' in event)) {
    return '';
  }
  return String((event as MessageEvent<string>).data);
}
