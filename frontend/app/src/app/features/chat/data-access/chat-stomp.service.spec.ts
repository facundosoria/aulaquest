import '@angular/compiler';
import { DestroyRef, Injector } from '@angular/core';
import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest';

import { ChatStompService } from './chat-stomp.service';

describe('ChatStompService', () => {
  let service: ChatStompService;

  beforeEach(() => {
    const injector = Injector.create({
      providers: [ChatStompService, { provide: DestroyRef, useValue: { onDestroy: vi.fn() } }],
    });
    service = injector.get(ChatStompService);
  });

  afterEach(() => {
    service.disconnect();
  });

  describe('STOMP 1.2 Frame Serialization & Parsing', () => {
    it('formats a STOMP frame with escaped headers and null-byte termination', () => {
      const formatted = service.formatFrame(
        'SEND',
        {
          destination: '/app/channel/test:room/messages',
          'custom-header': 'line1\nline2\\backslash',
        },
        '{"text":"hello"}',
      );

      expect(formatted).toContain('SEND\n');
      expect(formatted).toContain('destination:/app/channel/test\\croom/messages\n');
      expect(formatted).toContain('custom-header:line1\\nline2\\\\backslash\n');
      expect(formatted).toContain('\n{"text":"hello"}\0');
    });

    it('parses raw incoming STOMP frames and unescapes header values correctly', () => {
      const rawFrame =
        'MESSAGE\n' +
        'subscription:sub-0\n' +
        'destination:/user/queue/chat-feedback\n' +
        'header-with-colon:foo\\cbar\n' +
        '\n' +
        '{"delivery_status":"BLOCKED"}\0';

      const frames = service.parseFrames(rawFrame);

      expect(frames.length).toBe(1);
      const frame = frames[0];
      expect(frame.command).toBe('MESSAGE');
      expect(frame.headers['subscription']).toBe('sub-0');
      expect(frame.headers['destination']).toBe('/user/queue/chat-feedback');
      expect(frame.headers['header-with-colon']).toBe('foo:bar');
      expect(frame.body).toBe('{"delivery_status":"BLOCKED"}');
    });

    it('handles multiple STOMP frames concatenated in a single packet', () => {
      const packet =
        'CONNECTED\nversion:1.2\n\n\0' +
        'MESSAGE\nsubscription:sub-1\ndestination:/topic/chat\n\n{"msg":1}\0';

      const frames = service.parseFrames(packet);

      expect(frames.length).toBe(2);
      expect(frames[0].command).toBe('CONNECTED');
      expect(frames[1].command).toBe('MESSAGE');
      expect(frames[1].body).toBe('{"msg":1}');
    });

    it('ignores empty whitespace or keepalive heartbeat pulses', () => {
      const emptyFrames = service.parseFrames('\n\r\n');
      expect(emptyFrames.length).toBe(0);
    });
  });

  describe('Subscriptions and Payload Routing', () => {
    it('subscribes to a destination and delivers parsed JSON payloads', async () => {
      const testDestination = '/user/queue/chat-feedback';
      const mockPayload = {
        message_id: 'm-1',
        delivery_status: 'BLOCKED',
        display_message: 'Tu mensaje fue bloqueado',
      };

      const payloadPromise = new Promise<typeof mockPayload>(resolve => {
        service.subscribe<typeof mockPayload>(testDestination).subscribe({
          next: (payload: typeof mockPayload): void => {
            resolve(payload);
          },
        });
      });

      // Simulate incoming raw STOMP MESSAGE frame directed to that destination
      const incomingRaw =
        'MESSAGE\n' +
        'destination:/user/queue/chat-feedback\n' +
        'subscription:sub-0\n' +
        '\n' +
        JSON.stringify(mockPayload) +
        '\0';

      // Exercise frame processor
      const parsed = service.parseFrames(incomingRaw);
      expect(parsed.length).toBe(1);

      // Access private handleIncomingRawData via reflection for testing
      (
        service as unknown as { handleIncomingRawData: (raw: string) => void }
      ).handleIncomingRawData(incomingRaw);

      const result = await payloadPromise;
      expect(result).toEqual({
        messageId: 'm-1',
        deliveryStatus: 'BLOCKED',
        displayMessage: 'Tu mensaje fue bloqueado',
      });
    });

    it('writes a camelCase send body as snake_case JSON', () => {
      service.status.set('CONNECTED');
      const sent: string[] = [];
      (
        service as unknown as {
          socket: { readyState: number; send: (frame: string) => void; close: () => void };
        }
      ).socket = {
        readyState: WebSocket.OPEN,
        send: (frame: string): void => {
          sent.push(frame);
        },
        close: (): void => undefined,
      };

      service.send('/app/channels/room-1/send', {
        content: 'hola',
        clientMessageId: 'client-1',
      });

      expect(sent[0]).toContain('destination:/app/channels/room-1/send');
      expect(sent[0]).toContain('{"content":"hola","client_message_id":"client-1"}');
    });

    it('returns raw text if incoming message body is not valid JSON', async () => {
      const textPromise = new Promise<string>(resolve => {
        service.subscribe<string>('/topic/plain').subscribe({
          next: (payload: string): void => {
            resolve(payload);
          },
        });
      });

      const incomingRaw =
        'MESSAGE\n' +
        'destination:/topic/plain\n' +
        'subscription:sub-0\n' +
        '\n' +
        'plain string\0';

      (
        service as unknown as { handleIncomingRawData: (raw: string) => void }
      ).handleIncomingRawData(incomingRaw);

      const result = await textPromise;
      expect(result).toBe('plain string');
    });
  });

  describe('Connection Lifecycle', () => {
    it('initializes in DISCONNECTED status', () => {
      expect(service.status()).toBe('DISCONNECTED');
    });

    it('transitions to CONNECTED and resets reconnect attempts when CONNECTED frame arrives', () => {
      const connectedRaw = 'CONNECTED\nversion:1.2\nheart-beat:10000,10000\n\n\0';

      (
        service as unknown as { handleIncomingRawData: (raw: string) => void }
      ).handleIncomingRawData(connectedRaw);

      expect(service.status()).toBe('CONNECTED');
    });

    it('transitions to ERROR status when ERROR frame arrives', () => {
      const errorRaw = 'ERROR\nmessage:Connection failed\n\n\0';

      (
        service as unknown as { handleIncomingRawData: (raw: string) => void }
      ).handleIncomingRawData(errorRaw);

      expect(service.status()).toBe('ERROR');
    });

    it('keeps reconnecting after the ERROR threshold instead of giving up', () => {
      vi.useFakeTimers();
      try {
        const internals = service as unknown as {
          handleSocketClose: () => void;
          reconnectAttempts: number;
          reconnectTimer: ReturnType<typeof setTimeout> | null;
        };

        // Past the threshold the status reads ERROR, but a retry is still scheduled.
        for (let i = 0; i < 8; i++) {
          internals.handleSocketClose();
        }

        expect(service.status()).toBe('ERROR');
        expect(internals.reconnectTimer).not.toBeNull();
      } finally {
        vi.clearAllTimers();
        vi.useRealTimers();
      }
    });

    it('reconnectNow does nothing while already connected', () => {
      (
        service as unknown as { handleIncomingRawData: (raw: string) => void }
      ).handleIncomingRawData('CONNECTED\nversion:1.2\n\n\0');
      expect(service.status()).toBe('CONNECTED');

      service.reconnectNow();

      expect(service.status()).toBe('CONNECTED');
    });
  });

  describe('Reconnection', () => {
    /** Socket stub that never opens, so each retry can be counted without a real server. */
    class FakeWebSocket {
      static readonly CONNECTING = 0;
      static readonly OPEN = 1;
      static instances = 0;
      readyState = FakeWebSocket.CONNECTING;
      binaryType = 'blob';
      onopen: (() => void) | null = null;
      onmessage: (() => void) | null = null;
      onerror: (() => void) | null = null;
      onclose: (() => void) | null = null;

      constructor() {
        FakeWebSocket.instances++;
      }

      close(): void {
        this.readyState = 3;
      }
    }

    const internals = (): { handleSocketClose: () => void } =>
      service as unknown as { handleSocketClose: () => void };

    beforeEach(() => {
      FakeWebSocket.instances = 0;
      vi.stubGlobal('WebSocket', FakeWebSocket);
      vi.useFakeTimers();
    });

    afterEach(() => {
      vi.clearAllTimers();
      vi.useRealTimers();
      vi.unstubAllGlobals();
    });

    it('does not open a socket on focus when the chat was never started', () => {
      document.dispatchEvent(new Event('visibilitychange'));
      window.dispatchEvent(new Event('online'));

      expect(FakeWebSocket.instances).toBe(0);
      expect(service.status()).toBe('DISCONNECTED');
    });

    it('skips the pending backoff and connects at once when the network comes back', () => {
      internals().handleSocketClose();
      expect(service.status()).toBe('RECONNECTING');

      window.dispatchEvent(new Event('online'));

      expect(FakeWebSocket.instances).toBe(1);
      expect(service.status()).toBe('CONNECTING');
    });

    it('keeps the backoff while a handshake is already in flight', () => {
      internals().handleSocketClose();
      vi.advanceTimersByTime(3000);
      expect(FakeWebSocket.instances).toBe(1);

      service.reconnectNow();

      expect(FakeWebSocket.instances).toBe(1);
      expect(service.status()).toBe('RECONNECTING');
    });

    it('stays in ERROR while each retry past the threshold is in flight', () => {
      for (let i = 0; i < 6; i++) {
        internals().handleSocketClose();
      }
      expect(service.status()).toBe('ERROR');

      vi.advanceTimersByTime(18000);

      expect(FakeWebSocket.instances).toBe(1);
      expect(service.status()).toBe('ERROR');
    });

    it('caps the wait between retries at 30 seconds', () => {
      for (let i = 0; i < 20; i++) {
        internals().handleSocketClose();
      }

      vi.advanceTimersByTime(29999);
      expect(FakeWebSocket.instances).toBe(0);
      vi.advanceTimersByTime(1);
      expect(FakeWebSocket.instances).toBe(1);
    });
  });
});
