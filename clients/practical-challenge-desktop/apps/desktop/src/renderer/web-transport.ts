// The browser flavour of the `window.tpi` transport: calls go to the desktop web server as
// `POST /api/<channel>` and push events come back over one shared Server-Sent Events stream. The
// session is the `tpi_ui` cookie the server sets, so this module never sees or stores a credential.
// Everything it touches (fetch, EventSource) is injected so it runs in a plain node test.
import { IPC_CHANNELS } from '../shared/ipc';
import type { IpcChannel, TpiTransport } from '../shared/transport';

/** The part of a fetch `Response` this transport reads. */
export interface WebFetchResponse {
  readonly status: number;
  text(): Promise<string>;
}

/** The part of the DOM `EventSource` this transport uses. */
export interface WebEventSource {
  addEventListener(type: string, listener: (event: { data: string }) => void): void;
  removeEventListener(type: string, listener: (event: { data: string }) => void): void;
  close(): void;
}

export interface WebTransportDeps {
  readonly fetch: (url: string, init: RequestInit) => Promise<WebFetchResponse>;
  readonly EventSource: new (url: string) => WebEventSource;
  /** Prefix of every URL; empty means the page's own origin. */
  readonly baseUrl?: string;
  /** Called when the event stream reconnects, so the page can refresh what it missed. */
  readonly onReconnect?: () => void;
  /** Called once, on the first call rejected with `SessionExpiredError`; callers still get the rejection. */
  readonly onSessionExpired?: () => void;
}

/** True for the rejection of a call whose browser session is gone. */
export const isSessionExpiredError = (error: unknown): boolean =>
  error instanceof Error && error.name === 'SessionExpiredError';

const KNOWN_CHANNELS: ReadonlySet<string> = new Set(Object.values(IPC_CHANNELS));

const assertKnown = (channel: string): void => {
  if (!KNOWN_CHANNELS.has(channel)) throw new Error('Unknown channel');
};

/** Rejection of a call whose browser session is gone: the UI tells the student to reopen the link. */
const sessionExpired = (): Error => {
  const error = new Error('The browser session ended. Reopen the link from the desktop app.');
  error.name = 'SessionExpiredError';
  return error;
};

const parseJson = (text: string): unknown => {
  try {
    return JSON.parse(text) as unknown;
  } catch {
    return undefined;
  }
};

/** Reads the `{ok, result|error}` envelope; anything else is a generic failure. */
const unwrap = (response: WebFetchResponse, text: string): unknown => {
  if (response.status === 401) throw sessionExpired();
  const body = parseJson(text);
  if (typeof body === 'object' && body !== null && 'ok' in body) {
    if (body.ok === true) return 'result' in body ? body.result : undefined;
    if (body.ok === false && 'error' in body && typeof body.error === 'string') {
      throw new Error(body.error);
    }
  }
  throw new Error(`Request failed (${String(response.status)})`);
};

export const createWebTransport = (deps: WebTransportDeps): TpiTransport => {
  const base = deps.baseUrl ?? '';
  let source: WebEventSource | undefined;
  let subscribers = 0;
  let expiredReported = false;

  const open = (): WebEventSource => {
    if (source !== undefined) return source;
    const stream = new deps.EventSource(`${base}/events`);
    let opened = 0;
    stream.addEventListener('open', () => {
      opened += 1;
      if (opened > 1) deps.onReconnect?.();
    });
    source = stream;
    return stream;
  };

  return {
    invoke: async (channel: IpcChannel, ...args: unknown[]): Promise<unknown> => {
      assertKnown(channel);
      const response = await deps.fetch(`${base}/api/${channel}`, {
        method: 'POST',
        credentials: 'same-origin',
        headers: { 'Content-Type': 'application/json' },
        body: JSON.stringify({ args }),
      });
      try {
        return unwrap(response, await response.text());
      } catch (error) {
        if (!expiredReported && isSessionExpiredError(error)) {
          expiredReported = true;
          try {
            deps.onSessionExpired?.();
          } catch {
            // A failing notice must not replace the rejection the caller is waiting for.
          }
        }
        throw error;
      }
    },

    on: (channel: IpcChannel, listener: (payload: unknown) => void): (() => void) => {
      assertKnown(channel);
      const stream = open();
      subscribers += 1;
      const handler = (event: { data: string }): void => {
        let payload: unknown;
        try {
          payload = JSON.parse(event.data);
        } catch {
          return; // A malformed frame is dropped.
        }
        // The server sends `null` for an event without payload; the preload API has `undefined`.
        listener(payload ?? undefined);
      };
      stream.addEventListener(channel, handler);

      let active = true;
      return () => {
        if (!active) return;
        active = false;
        stream.removeEventListener(channel, handler);
        subscribers -= 1;
        if (subscribers === 0) {
          stream.close();
          source = undefined;
        }
      };
    },
  };
};
