import { DestroyRef, Injectable, inject, signal } from '@angular/core';
import { Observable, Subject, filter, map } from 'rxjs';

import { camelToSnake, snakeToCamel, transformKeys } from '../../../core/utils/case-converter.util';
import { StompCommand, StompConnectionStatus, StompFrame, StompHeaders } from './chat.models';

/** Character delimiter separating headers and body from frame termination in STOMP 1.2. */
const NULL_BYTE = '\x00';
/** Line break standard in STOMP frames. */
const LINE_FEED = '\n';
/** Default STOMP WebSocket endpoint path relative to the current host. */
const DEFAULT_WS_PATH = '/api/notifications/chat/ws';
/** Base reconnection delay in milliseconds; the wait grows with each attempt up to the cap. */
const RECONNECT_INTERVAL_MS = 3000;
/** Upper bound of the reconnection backoff: a long outage retries at most this often. */
const MAX_RECONNECT_DELAY_MS = 30000;
/** Attempts before the status is surfaced as ERROR. Reconnection never stops: a dropped
 * socket keeps retrying with capped backoff so the chat recovers on its own when the
 * server comes back (e.g. after a gateway redeploy), instead of staying stuck forever. */
const ATTEMPTS_BEFORE_ERROR = 5;

/** Internal registry entry for an active STOMP subscription. */
interface ActiveSubscription {
  readonly id: string;
  readonly destination: string;
  readonly stream: Subject<StompFrame>;
}

/**
 * Enterprise STOMP 1.2 protocol client built on native browser WebSocket.
 *
 * Implements wire-level framing, bidirectional streaming, automatic subscription
 * re-registration on reconnect, and strict lifecycle disposal without external
 * npm dependencies (preserving repository CI package boundaries).
 */
@Injectable({ providedIn: 'root' })
export class ChatStompService {
  private readonly destroyRef = inject(DestroyRef);

  /** Active connection status exposed as a readonly Angular Signal. */
  readonly status = signal<StompConnectionStatus>('DISCONNECTED');

  /** Underlying native WebSocket reference. */
  private socket: WebSocket | null = null;
  /** Counter used for generating monotonic subscription identifiers (`sub-0`, `sub-1`, ...). */
  private subscriptionCounter = 0;
  /** Registry of registered subscriptions keyed by internal subscription ID. */
  private readonly subscriptions = new Map<string, ActiveSubscription>();
  /** Outgoing message queue buffered while connection handshake is in flight. */
  private readonly pendingSendQueue: {
    destination: string;
    body: string;
    headers?: StompHeaders;
  }[] = [];
  /** Reconnection attempt counter. */
  private reconnectAttempts = 0;
  /** Timer handle for scheduled reconnection. */
  private reconnectTimer: ReturnType<typeof setTimeout> | null = null;
  /** Flag preventing reconnect loops when disconnect() is explicitly invoked. */
  private intentionallyDisconnected = false;
  /** Path of the last connect() call, reused by every reconnection. */
  private wsPath = DEFAULT_WS_PATH;

  /** Bound handler for tab-foreground / network-back, so it can be removed on destroy. */
  private readonly wake = (): void => this.reconnectNow();

  constructor() {
    // A reconnect that backed off stays idle until something wakes it: coming back to the tab
    // or regaining network are the moments the user expects the chat to catch up at once.
    document.addEventListener('visibilitychange', this.wake);
    window.addEventListener('online', this.wake);
    this.destroyRef.onDestroy(() => {
      document.removeEventListener('visibilitychange', this.wake);
      window.removeEventListener('online', this.wake);
      this.disconnect();
    });
  }

  /**
   * Reconnects straight away when a retry is waiting out its backoff, skipping the wait. Does
   * nothing otherwise: a chat that was never started, a live socket or a handshake in flight
   * keep their state. Used when the tab regains focus or the network returns, so a message
   * queued while offline is flushed as soon as possible.
   */
  reconnectNow(): void {
    if (
      this.reconnectTimer === null ||
      this.intentionallyDisconnected ||
      document.visibilityState === 'hidden'
    ) {
      return;
    }
    this.clearReconnectTimer();
    this.reconnectAttempts = 0;
    this.connect(this.wsPath);
  }

  /**
   * Establishes a STOMP session over WebSocket to `/api/notifications/chat/ws`.
   * If already connected or connecting, this call is idempotent.
   *
   * @param customPath Optional relative or absolute WebSocket URL. Defaults to `/api/notifications/chat/ws`.
   */
  connect(customPath: string = DEFAULT_WS_PATH): void {
    if (
      this.socket &&
      (this.socket.readyState === WebSocket.OPEN || this.socket.readyState === WebSocket.CONNECTING)
    ) {
      return;
    }

    this.intentionallyDisconnected = false;
    this.wsPath = customPath;
    this.status.set(this.reconnectAttempts > 0 ? this.retryStatus() : 'CONNECTING');

    const targetUrl = this.resolveWebSocketUrl(customPath);

    try {
      this.socket = new WebSocket(targetUrl);
      this.socket.binaryType = 'blob';

      this.socket.onopen = (): void => {
        this.sendConnectFrame();
      };

      this.socket.onmessage = (event: MessageEvent<string>): void => {
        this.handleIncomingRawData(event.data);
      };

      this.socket.onerror = (): void => {
        if (!this.intentionallyDisconnected) {
          this.status.set('ERROR');
        }
      };

      this.socket.onclose = (): void => {
        this.handleSocketClose();
      };
    } catch {
      this.status.set('ERROR');
      this.scheduleReconnect(customPath);
    }
  }

  /**
   * Subscribes to a given STOMP destination (e.g. `/user/queue/chat-feedback` or `/topic/channel.${channelId}`).
   * Returns a cold Observable emitting parsed JSON payloads of type `T`.
   * Automatically handles STOMP `SUBSCRIBE` frames and unsubscription on disposal.
   *
   * @param destination STOMP destination address.
   * @returns Observable streaming incoming typed payloads.
   */
  subscribe<T>(destination: string): Observable<T> {
    const subId = `sub-${this.subscriptionCounter++}`;
    const stream = new Subject<StompFrame>();

    const activeSub: ActiveSubscription = {
      id: subId,
      destination,
      stream,
    };

    this.subscriptions.set(subId, activeSub);

    // If already connected, immediately transmit the STOMP SUBSCRIBE frame
    if (this.status() === 'CONNECTED') {
      this.sendSubscribeFrame(activeSub);
    }

    return new Observable<T>(subscriber => {
      const subscription = stream
        .pipe(
          filter(frame => frame.command === 'MESSAGE'),
          map(frame => this.readPayload<T>(frame.body)),
        )
        .subscribe({
          next: (val: T): void => subscriber.next(val),
          error: (err: unknown): void => subscriber.error(err),
          complete: (): void => subscriber.complete(),
        });

      return (): void => {
        subscription.unsubscribe();
        this.unsubscribeInternal(subId);
      };
    });
  }

  /**
   * Sends a STOMP message with a JSON payload to a target destination.
   * If the client is still connecting, frames are queued and flushed upon handshake completion.
   *
   * @param destination Target STOMP destination (e.g. `/app/channels/{channelId}/send`).
   * @param payload CamelCase object. Object keys are written as snake_case, the same
   * transform the HTTP interceptor applies. Strings are sent unchanged.
   * @param headers Optional custom STOMP headers.
   */
  send(destination: string, payload: unknown, headers?: StompHeaders): void {
    const rawBody =
      typeof payload === 'string' ? payload : JSON.stringify(transformKeys(payload, camelToSnake));

    if (this.status() !== 'CONNECTED') {
      this.pendingSendQueue.push({ destination, body: rawBody, headers });
      // If not yet connected, trigger connection
      if (this.status() === 'DISCONNECTED') {
        this.connect();
      }
      return;
    }

    this.transmitSendFrame(destination, rawBody, headers);
  }

  /**
   * Gracefully terminates the STOMP session, sending a DISCONNECT frame
   * and releasing the underlying WebSocket connection.
   */
  disconnect(): void {
    this.intentionallyDisconnected = true;
    this.clearReconnectTimer();

    if (this.socket?.readyState === WebSocket.OPEN) {
      try {
        const disconnectFrame = this.formatFrame('DISCONNECT', {
          receipt: `disconnect-${Date.now()}`,
        });
        this.socket.send(disconnectFrame);
      } catch {
        // Suppress socket write errors during shutdown
      }
    }

    if (this.socket) {
      this.socket.close();
      this.socket = null;
    }

    this.status.set('DISCONNECTED');
    this.reconnectAttempts = 0;
  }

  /**
   * Internal unsubscription logic transmitting an `UNSUBSCRIBE` frame if connected.
   */
  private unsubscribeInternal(subscriptionId: string): void {
    const activeSub = this.subscriptions.get(subscriptionId);
    if (!activeSub) {
      return;
    }

    if (this.status() === 'CONNECTED' && this.socket?.readyState === WebSocket.OPEN) {
      const frameText = this.formatFrame('UNSUBSCRIBE', { id: subscriptionId });
      this.socket.send(frameText);
    }

    activeSub.stream.complete();
    this.subscriptions.delete(subscriptionId);
  }

  /**
   * Sends the initial STOMP `CONNECT` frame upon WebSocket open event.
   */
  private sendConnectFrame(): void {
    if (this.socket?.readyState !== WebSocket.OPEN) {
      return;
    }

    const connectFrame = this.formatFrame('CONNECT', {
      'accept-version': '1.2,1.1,1.0',
      'heart-beat': '10000,10000',
    });

    this.socket.send(connectFrame);
  }

  /**
   * Sends a STOMP `SUBSCRIBE` frame for an active subscription entry.
   */
  private sendSubscribeFrame(sub: ActiveSubscription): void {
    if (this.socket?.readyState !== WebSocket.OPEN) {
      return;
    }

    const frameText = this.formatFrame('SUBSCRIBE', {
      id: sub.id,
      destination: sub.destination,
      ack: 'auto',
    });

    this.socket.send(frameText);
  }

  /**
   * Serializes and writes a STOMP `SEND` frame directly to the open WebSocket.
   */
  private transmitSendFrame(destination: string, body: string, customHeaders?: StompHeaders): void {
    if (this.socket?.readyState !== WebSocket.OPEN) {
      return;
    }

    const headers: StompHeaders = {
      destination,
      'content-type': 'application/json',
      'content-length': String(new TextEncoder().encode(body).length),
      ...(customHeaders ?? {}),
    };

    const frameText = this.formatFrame('SEND', headers, body);
    this.socket.send(frameText);
  }

  /**
   * Flushes all queued outbound messages after receiving `CONNECTED` confirmation.
   */
  private flushPendingQueue(): void {
    while (this.pendingSendQueue.length > 0) {
      const item = this.pendingSendQueue.shift();
      if (item) {
        this.transmitSendFrame(item.destination, item.body, item.headers);
      }
    }
  }

  /**
   * Re-transmits `SUBSCRIBE` frames for all active subscriptions upon reconnection.
   */
  private rehydrateSubscriptions(): void {
    for (const sub of this.subscriptions.values()) {
      this.sendSubscribeFrame(sub);
    }
  }

  /**
   * Parses incoming WebSocket messages into STOMP frames and routes them accordingly.
   */
  private handleIncomingRawData(raw: string): void {
    if (!raw || raw === LINE_FEED || raw === '\r\n') {
      // Heartbeat pulse received; keepalive acknowledged
      return;
    }

    const frames = this.parseFrames(raw);
    for (const frame of frames) {
      this.processFrame(frame);
    }
  }

  /**
   * Processes an individual parsed STOMP frame.
   */
  private processFrame(frame: StompFrame): void {
    if (frame.command === 'CONNECTED') {
      this.status.set('CONNECTED');
      this.reconnectAttempts = 0;
      this.rehydrateSubscriptions();
      this.flushPendingQueue();
      return;
    }

    if (frame.command === 'MESSAGE') {
      const subId = frame.headers['subscription'];
      if (subId && this.subscriptions.has(subId)) {
        this.subscriptions.get(subId)?.stream.next(frame);
      } else {
        // Fallback: match by destination header if subscription header is omitted
        const destination = frame.headers['destination'];
        for (const sub of this.subscriptions.values()) {
          if (sub.destination === destination) {
            sub.stream.next(frame);
          }
        }
      }
      return;
    }

    if (frame.command === 'ERROR') {
      this.status.set('ERROR');
    }
  }

  /**
   * Handles unexpected socket closure with backoff retry management.
   */
  private handleSocketClose(): void {
    this.socket = null;

    if (this.intentionallyDisconnected) {
      this.status.set('DISCONNECTED');
      return;
    }

    // Past the threshold the status reads ERROR so the UI can show "offline", but retries never
    // stop: the socket keeps trying with capped backoff and recovers when the server returns.
    this.scheduleReconnect(this.wsPath);
  }

  /**
   * Schedules a reconnection attempt with capped linear backoff that never gives up.
   *
   * @param path WebSocket path to reconnect to.
   */
  private scheduleReconnect(path: string): void {
    this.clearReconnectTimer();
    this.reconnectAttempts++;
    this.status.set(this.retryStatus());

    const delay = Math.min(RECONNECT_INTERVAL_MS * this.reconnectAttempts, MAX_RECONNECT_DELAY_MS);
    this.reconnectTimer = setTimeout(() => {
      this.reconnectTimer = null;
      this.connect(path);
    }, delay);
  }

  /** Status while retrying: ERROR once past the threshold, so "offline" does not flicker per retry. */
  private retryStatus(): StompConnectionStatus {
    return this.reconnectAttempts > ATTEMPTS_BEFORE_ERROR ? 'ERROR' : 'RECONNECTING';
  }

  /**
   * Cancels any pending reconnection timer.
   */
  private clearReconnectTimer(): void {
    if (this.reconnectTimer) {
      clearTimeout(this.reconnectTimer);
      this.reconnectTimer = null;
    }
  }

  /**
   * Converts a relative or absolute WebSocket path to a fully qualified URL
   * matching current browser protocol (`ws:` or `wss:`).
   */
  private resolveWebSocketUrl(path: string): string {
    if (path.startsWith('ws://') || path.startsWith('wss://')) {
      return path;
    }

    const protocol = window.location.protocol === 'https:' ? 'wss:' : 'ws:';
    const host = window.location.host;
    const sanitizedPath = path.startsWith('/') ? path : `/${path}`;

    return `${protocol}//${host}${sanitizedPath}`;
  }

  /**
   * Formats a complete STOMP 1.2 text frame.
   */
  /**
   * STOMP bypasses `HttpClient`, so JSON bodies use the same key transform as the interceptor.
   */
  private readPayload<T>(body: string): T {
    try {
      return transformKeys(JSON.parse(body), snakeToCamel) as T;
    } catch {
      return body as unknown as T;
    }
  }

  formatFrame(command: StompCommand, headers: StompHeaders, body = ''): string {
    let result = `${command}${LINE_FEED}`;

    for (const [key, value] of Object.entries(headers)) {
      result += `${this.escapeHeader(key)}:${this.escapeHeader(value)}${LINE_FEED}`;
    }

    result += LINE_FEED;
    result += body;
    result += NULL_BYTE;

    return result;
  }

  /**
   * Parses raw STOMP text streams which may contain one or multiple frames.
   */
  parseFrames(raw: string): StompFrame[] {
    const rawFrames = raw.split(NULL_BYTE);
    const parsed: StompFrame[] = [];

    for (const chunk of rawFrames) {
      // Strip only leading keepalive/heartbeat newlines before command
      const cleaned = chunk.replace(/^[\r\n]+/, '');
      if (!cleaned) {
        continue;
      }

      let splitIndex = cleaned.indexOf('\r\n\r\n');
      let delimiterLength = 4;
      if (splitIndex === -1) {
        splitIndex = cleaned.indexOf('\n\n');
        delimiterLength = 2;
      }

      if (splitIndex === -1) {
        continue;
      }

      const headerPart = cleaned.substring(0, splitIndex);
      const bodyPart = cleaned.substring(splitIndex + delimiterLength);

      const headerLines = headerPart.split(/\r?\n/);
      const command = headerLines[0].trim() as StompCommand;
      if (!command) {
        continue;
      }

      const headers: StompHeaders = {};

      for (let i = 1; i < headerLines.length; i++) {
        const line = headerLines[i];
        const colonIndex = line.indexOf(':');
        if (colonIndex !== -1) {
          const key = this.unescapeHeader(line.substring(0, colonIndex).trim());
          headers[key] = this.unescapeHeader(line.substring(colonIndex + 1).trim());
        }
      }

      parsed.push({
        command,
        headers,
        body: bodyPart,
      });
    }

    return parsed;
  }

  /**
   * Escapes reserved header characters according to STOMP 1.2 specifications.
   */
  private escapeHeader(val: string): string {
    return val
      .replace(/\\/g, '\\\\')
      .replace(/\r/g, '\\r')
      .replace(/\n/g, '\\n')
      .replace(/:/g, '\\c');
  }

  /**
   * Unescapes reserved header characters according to STOMP 1.2 specifications.
   */
  private unescapeHeader(val: string): string {
    return val
      .replace(/\\c/g, ':')
      .replace(/\\n/g, '\n')
      .replace(/\\r/g, '\r')
      .replace(/\\\\/g, '\\');
  }
}
