import { describe, expect, it, vi } from 'vitest';
import { IPC_CHANNELS } from '../shared/ipc';
import { buildApi } from '../shared/transport';
import {
  createWebTransport,
  isSessionExpiredError,
  type WebEventSource,
  type WebFetchResponse,
} from './web-transport';

interface FetchCall {
  readonly url: string;
  readonly init: RequestInit;
}

const reply = (status: number, body: string): WebFetchResponse => ({
  status,
  text: () => Promise.resolve(body),
});

const jsonReply = (body: unknown, status = 200): WebFetchResponse =>
  reply(status, JSON.stringify(body));

/** A fetch that records its calls and answers with `respond`. */
const fakeFetch = (
  respond: () => Promise<WebFetchResponse> = () => Promise.resolve(jsonReply({ ok: true })),
) => {
  const calls: FetchCall[] = [];
  const fetch = (url: string, init: RequestInit): Promise<WebFetchResponse> => {
    calls.push({ url, init });
    return respond();
  };
  return { fetch, calls };
};

class FakeEventSource implements WebEventSource {
  static instances: FakeEventSource[] = [];
  readonly listeners = new Map<string, Set<(event: { data: string }) => void>>();
  closed = false;
  private readonly lifecycle = new Map<string, (() => void)[]>();

  constructor(readonly url: string) {
    FakeEventSource.instances.push(this);
  }

  addEventListener(type: string, listener: (event: { data: string }) => void): void {
    if (type === 'open') {
      this.lifecycle.set('open', [
        ...(this.lifecycle.get('open') ?? []),
        () => {
          listener({ data: '' });
        },
      ]);
      return;
    }
    const set = this.listeners.get(type) ?? new Set();
    set.add(listener);
    this.listeners.set(type, set);
  }

  removeEventListener(type: string, listener: (event: { data: string }) => void): void {
    this.listeners.get(type)?.delete(listener);
  }

  close(): void {
    this.closed = true;
  }

  open(): void {
    this.lifecycle.get('open')?.forEach((fire) => {
      fire();
    });
  }

  emit(type: string, data: string): void {
    this.listeners.get(type)?.forEach((listener) => {
      listener({ data });
    });
  }
}

const setup = (respond?: () => Promise<WebFetchResponse>, onReconnect?: () => void) => {
  FakeEventSource.instances = [];
  const http = fakeFetch(respond);
  const transport = createWebTransport({
    fetch: http.fetch,
    EventSource: FakeEventSource,
    ...(onReconnect === undefined ? {} : { onReconnect }),
  });
  return { transport, calls: http.calls, sources: FakeEventSource.instances };
};

describe('createWebTransport invoke', () => {
  it('posts the args as JSON to /api/<channel> with the session cookie', async () => {
    const { transport, calls } = setup();
    await transport.invoke(IPC_CHANNELS.pairingSubmitCode, '7K-XP');
    expect(calls).toEqual([
      {
        url: '/api/pairing:submit-code',
        init: {
          method: 'POST',
          credentials: 'same-origin',
          headers: { 'Content-Type': 'application/json' },
          body: JSON.stringify({ args: ['7K-XP'] }),
        },
      },
    ]);
  });

  it('sends an empty args list when there are no arguments', async () => {
    const { transport, calls } = setup();
    await transport.invoke(IPC_CHANNELS.appInfo);
    expect(calls[0]?.init.body).toBe('{"args":[]}');
  });

  it('prefixes the base URL when one is given', async () => {
    const http = fakeFetch();
    const transport = createWebTransport({
      fetch: http.fetch,
      EventSource: FakeEventSource,
      baseUrl: 'http://127.0.0.1:7777',
    });
    await transport.invoke(IPC_CHANNELS.appInfo);
    expect(http.calls[0]?.url).toBe('http://127.0.0.1:7777/api/app:info');
  });

  it('resolves with the result of an ok reply', async () => {
    const { transport } = setup(() => Promise.resolve(jsonReply({ ok: true, result: { v: 1 } })));
    await expect(transport.invoke(IPC_CHANNELS.appInfo)).resolves.toEqual({ v: 1 });
  });

  it('resolves undefined when the ok reply has no result', async () => {
    const { transport } = setup(() => Promise.resolve(jsonReply({ ok: true })));
    await expect(transport.invoke(IPC_CHANNELS.sessionCopyWebUrl)).resolves.toBeUndefined();
  });

  it('rejects with the server error message of a failed reply', async () => {
    const { transport } = setup(() =>
      Promise.resolve(jsonReply({ ok: false, error: 'Nope' }, 500)),
    );
    await expect(transport.invoke(IPC_CHANNELS.appInfo)).rejects.toThrow('Nope');
  });

  it('rejects with SessionExpiredError on HTTP 401', async () => {
    const { transport } = setup(() =>
      Promise.resolve(jsonReply({ ok: false, error: 'Unauthorized' }, 401)),
    );
    await expect(transport.invoke(IPC_CHANNELS.appInfo)).rejects.toMatchObject({
      name: 'SessionExpiredError',
    });
  });

  it('rejects with SessionExpiredError on 401 even with a non-JSON body', async () => {
    const { transport } = setup(() => Promise.resolve(reply(401, 'denied')));
    await expect(transport.invoke(IPC_CHANNELS.appInfo)).rejects.toMatchObject({
      name: 'SessionExpiredError',
    });
  });

  it('rejects with a generic error on a non-JSON body', async () => {
    const { transport } = setup(() => Promise.resolve(reply(502, '<html>bad gateway</html>')));
    await expect(transport.invoke(IPC_CHANNELS.appInfo)).rejects.toThrow('Request failed (502)');
  });

  it('rejects with a generic error on an unexpected JSON shape', async () => {
    const { transport } = setup(() => Promise.resolve(jsonReply({ hello: 'world' })));
    await expect(transport.invoke(IPC_CHANNELS.appInfo)).rejects.toThrow('Request failed (200)');
  });

  it('propagates a network failure', async () => {
    const { transport } = setup(() => Promise.reject(new TypeError('network down')));
    await expect(transport.invoke(IPC_CHANNELS.appInfo)).rejects.toThrow('network down');
  });

  it('rejects an unknown channel before calling fetch', async () => {
    const { transport, calls } = setup();
    // @ts-expect-error a channel outside IPC_CHANNELS must be refused at runtime too
    await expect(transport.invoke('shell:exec')).rejects.toThrow('Unknown channel');
    expect(calls).toEqual([]);
  });
});

describe('createWebTransport on', () => {
  it('opens no EventSource until the first subscription', () => {
    const { transport, sources } = setup();
    expect(sources).toHaveLength(0);
    transport.on(IPC_CHANNELS.ideStatusChanged, () => undefined);
    expect(sources).toHaveLength(1);
    expect(sources[0]?.url).toBe('/events');
  });

  it('shares one EventSource across channels', () => {
    const { transport, sources } = setup();
    transport.on(IPC_CHANNELS.ideStatusChanged, () => undefined);
    transport.on(IPC_CHANNELS.setupStateChanged, () => undefined);
    expect(sources).toHaveLength(1);
  });

  it('delivers the parsed payload to the listener of its channel only', () => {
    const { transport, sources } = setup();
    const ide = vi.fn();
    const setupState = vi.fn();
    transport.on(IPC_CHANNELS.ideStatusChanged, ide);
    transport.on(IPC_CHANNELS.setupStateChanged, setupState);
    sources[0]?.emit(IPC_CHANNELS.ideStatusChanged, '{"state":"ready"}');
    expect(ide).toHaveBeenCalledWith({ state: 'ready' });
    expect(setupState).not.toHaveBeenCalled();
  });

  it('turns a null payload into undefined', () => {
    const { transport, sources } = setup();
    const listener = vi.fn();
    transport.on(IPC_CHANNELS.ideStatusChanged, listener);
    sources[0]?.emit(IPC_CHANNELS.ideStatusChanged, 'null');
    expect(listener).toHaveBeenCalledWith(undefined);
  });

  it('drops malformed data without throwing', () => {
    const { transport, sources } = setup();
    const listener = vi.fn();
    transport.on(IPC_CHANNELS.ideStatusChanged, listener);
    expect(() => {
      sources[0]?.emit(IPC_CHANNELS.ideStatusChanged, '{not json');
    }).not.toThrow();
    expect(listener).not.toHaveBeenCalled();
  });

  it('throws on an unknown channel without opening the stream', () => {
    const { transport, sources } = setup();
    // @ts-expect-error a channel outside IPC_CHANNELS must be refused at runtime too
    expect(() => transport.on('shell:exec', () => undefined)).toThrow('Unknown channel');
    expect(sources).toHaveLength(0);
  });

  it('stops delivering after unsubscribe and keeps the source while others remain', () => {
    const { transport, sources } = setup();
    const first = vi.fn();
    const second = vi.fn();
    const off = transport.on(IPC_CHANNELS.ideStatusChanged, first);
    transport.on(IPC_CHANNELS.setupStateChanged, second);
    off();
    sources[0]?.emit(IPC_CHANNELS.ideStatusChanged, '1');
    expect(first).not.toHaveBeenCalled();
    expect(sources[0]?.closed).toBe(false);
  });

  it('closes the source when the last listener leaves and reopens on the next subscription', () => {
    const { transport, sources } = setup();
    const off = transport.on(IPC_CHANNELS.ideStatusChanged, () => undefined);
    off();
    off();
    expect(sources[0]?.closed).toBe(true);
    transport.on(IPC_CHANNELS.ideStatusChanged, () => undefined);
    expect(sources).toHaveLength(2);
    expect(sources[1]?.closed).toBe(false);
  });

  it('fires onReconnect on the second open of a stream, not the first', () => {
    const onReconnect = vi.fn();
    const { transport, sources } = setup(undefined, onReconnect);
    transport.on(IPC_CHANNELS.ideStatusChanged, () => undefined);
    sources[0]?.open();
    expect(onReconnect).not.toHaveBeenCalled();
    sources[0]?.open();
    expect(onReconnect).toHaveBeenCalledTimes(1);
  });
});

describe('session expiry', () => {
  const expired = () => Promise.resolve(jsonReply({ ok: false, error: 'Unauthorized' }, 401));

  const withExpiry = (respond: () => Promise<WebFetchResponse>) => {
    const onSessionExpired = vi.fn();
    const http = fakeFetch(respond);
    const transport = createWebTransport({
      fetch: http.fetch,
      EventSource: FakeEventSource,
      onSessionExpired,
    });
    return { transport, onSessionExpired };
  };

  it('calls onSessionExpired once for repeated 401s and still rejects each call', async () => {
    const { transport, onSessionExpired } = withExpiry(expired);
    await expect(transport.invoke(IPC_CHANNELS.appInfo)).rejects.toMatchObject({
      name: 'SessionExpiredError',
    });
    await expect(transport.invoke(IPC_CHANNELS.appInfo)).rejects.toMatchObject({
      name: 'SessionExpiredError',
    });
    expect(onSessionExpired).toHaveBeenCalledTimes(1);
  });

  it('does not call onSessionExpired for other failures or successes', async () => {
    const { transport, onSessionExpired } = withExpiry(() =>
      Promise.resolve(jsonReply({ ok: false, error: 'Nope' }, 500)),
    );
    await expect(transport.invoke(IPC_CHANNELS.appInfo)).rejects.toThrow('Nope');
    const ok = withExpiry(() => Promise.resolve(jsonReply({ ok: true })));
    await ok.transport.invoke(IPC_CHANNELS.appInfo);
    expect(onSessionExpired).not.toHaveBeenCalled();
    expect(ok.onSessionExpired).not.toHaveBeenCalled();
  });

  it('still rejects with SessionExpiredError when onSessionExpired throws', async () => {
    const http = fakeFetch(expired);
    const transport = createWebTransport({
      fetch: http.fetch,
      EventSource: FakeEventSource,
      onSessionExpired: () => {
        throw new Error('render failed');
      },
    });
    await expect(transport.invoke(IPC_CHANNELS.appInfo)).rejects.toMatchObject({
      name: 'SessionExpiredError',
    });
  });

  it('isSessionExpiredError is true only for the named error', () => {
    const named = new Error('x');
    named.name = 'SessionExpiredError';
    expect(isSessionExpiredError(named)).toBe(true);
    expect(isSessionExpiredError(new Error('x'))).toBe(false);
    expect(isSessionExpiredError({ name: 'SessionExpiredError' })).toBe(false);
    expect(isSessionExpiredError(undefined)).toBe(false);
  });
});

describe('buildApi over the web transport', () => {
  it('sends every invoke method to its own /api/<channel> and opens the stream for events', async () => {
    const { transport, calls, sources } = setup();
    const api = buildApi(transport);
    const channels = new Set<string>(Object.values(IPC_CHANNELS));
    let invoked = 0;
    const exercise = async (group: Record<string, unknown>): Promise<void> => {
      for (const [name, method] of Object.entries(group)) {
        if (typeof method === 'object' && method !== null) {
          await exercise(method as Record<string, unknown>);
          continue;
        }
        const fn = method as (arg?: unknown) => unknown;
        if (name.startsWith('on')) fn(() => undefined);
        else {
          invoked += 1;
          await fn('x');
        }
      }
    };
    for (const group of Object.values(api)) await exercise(group as Record<string, unknown>);
    expect(calls).toHaveLength(invoked);
    const urls = calls.map((call) => call.url);
    expect(new Set(urls).size).toBe(invoked);
    for (const url of urls) {
      expect(url.startsWith('/api/')).toBe(true);
      expect(channels.has(url.slice('/api/'.length))).toBe(true);
    }
    expect(sources).toHaveLength(1);
  });
});
