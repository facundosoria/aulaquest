import { describe, expect, it } from 'vitest';
import {
  createPreviewTelemetry,
  destinationOf,
  PREVIEW_FLUSH_INTERVAL_MS,
  sourcePathOf,
  type PreviewCapture,
} from './preview-telemetry';

interface Harness {
  readonly events: PreviewCapture[];
  readonly errors: string[];
  readonly telemetry: ReturnType<typeof createPreviewTelemetry>;
  tick(): void;
  advance(ms: number): void;
  setEnabled(value: boolean): void;
  setConsoleLog(value: boolean): void;
  setDevtoolsConsole(value: boolean): void;
  readonly intervals: number[];
  readonly stopped: { count: number };
}

function harness(options: { captureFails?: boolean; omitConsoleGate?: boolean } = {}): Harness {
  const events: PreviewCapture[] = [];
  const errors: string[] = [];
  const intervals: number[] = [];
  const stopped = { count: 0 };
  let clock = Date.parse('2026-10-30T12:00:00.000Z');
  let enabled = true;
  let consoleLog = false;
  let devtoolsConsole = false;
  let callback: (() => void) | undefined;
  let counter = 0;
  const telemetry = createPreviewTelemetry({
    capture: (event) => {
      if (options.captureFails === true) return Promise.reject(new Error('agent stopped'));
      events.push(event);
      return Promise.resolve();
    },
    enabled: () => Promise.resolve(enabled),
    ...(options.omitConsoleGate === true
      ? {}
      : { consoleLogEnabled: () => Promise.resolve(consoleLog) }),
    devtoolsConsoleEnabled: () => Promise.resolve(devtoolsConsole),
    onError: (message) => errors.push(message),
    now: () => new Date(clock),
    newWindowId: () => {
      counter += 1;
      return `window-${String(counter)}`;
    },
    every: (cb, ms) => {
      callback = cb;
      intervals.push(ms);
      return () => {
        stopped.count += 1;
        callback = undefined;
      };
    },
  });
  return {
    events,
    errors,
    telemetry,
    intervals,
    stopped,
    tick: () => callback?.(),
    advance: (ms) => {
      clock += ms;
    },
    setEnabled: (value) => {
      enabled = value;
    },
    setConsoleLog: (value) => {
      consoleLog = value;
    },
    setDevtoolsConsole: (value) => {
      devtoolsConsole = value;
    },
  };
}

const types = (h: Harness): string[] => h.events.map((event) => event.type);

describe('preview window lifecycle', () => {
  it('reports the window opening and closing with the time it was open', async () => {
    const h = harness();
    h.telemetry.windowOpened(4200);
    h.advance(61_000);
    h.telemetry.windowClosed();
    await h.telemetry.settled();

    expect(h.events).toEqual([
      {
        type: 'PREVIEW_WINDOW_OPENED',
        typeVersion: 1,
        source: 'APP',
        payload: { windowId: 'window-1', port: 4200, observedAt: '2026-10-30T12:00:00.000Z' },
      },
      {
        type: 'PREVIEW_WINDOW_CLOSED',
        typeVersion: 1,
        source: 'APP',
        payload: {
          windowId: 'window-1',
          observedAt: '2026-10-30T12:01:01.000Z',
          openedAt: '2026-10-30T12:00:00.000Z',
          durationMs: 61_000,
        },
      },
    ]);
  });

  it('closing twice, or without a window, reports nothing more', async () => {
    const h = harness();
    h.telemetry.windowClosed();
    h.telemetry.windowOpened(4200);
    h.telemetry.windowClosed();
    h.telemetry.windowClosed();
    await h.telemetry.settled();

    expect(types(h)).toEqual(['PREVIEW_WINDOW_OPENED', 'PREVIEW_WINDOW_CLOSED']);
  });

  it('opening over an open window closes the previous one first (a restart)', async () => {
    const h = harness();
    h.telemetry.windowOpened(4200);
    h.telemetry.windowOpened(4200);
    await h.telemetry.settled();

    expect(types(h)).toEqual([
      'PREVIEW_WINDOW_OPENED',
      'PREVIEW_WINDOW_CLOSED',
      'PREVIEW_WINDOW_OPENED',
    ]);
    expect(h.events.map((event) => event.payload['windowId'])).toEqual([
      'window-1',
      'window-1',
      'window-2',
    ]);
  });

  it('flushes on an interval only while a window is open', async () => {
    const h = harness();
    h.telemetry.windowOpened(4200);
    expect(h.intervals).toEqual([PREVIEW_FLUSH_INTERVAL_MS]);
    h.telemetry.windowClosed();
    await h.telemetry.settled();
    expect(h.stopped.count).toBe(1);
  });
});

describe('two instances', () => {
  it('two instances keep their own window id, buffers and timers', async () => {
    const a = harness();
    const b = harness();
    a.telemetry.windowOpened(8081);
    b.telemetry.windowOpened(8082);
    b.telemetry.consoleMessage('error', 'boom', 'http://localhost:8082/x.js', 1);
    a.telemetry.windowClosed();
    await a.telemetry.settled();
    expect(a.stopped.count).toBe(1);
    expect(b.stopped.count).toBe(0);
    b.tick();
    await b.telemetry.settled();
    expect(types(a)).toEqual(['PREVIEW_WINDOW_OPENED', 'PREVIEW_WINDOW_CLOSED']);
    expect(types(b)).toEqual(['PREVIEW_WINDOW_OPENED', 'BROWSER_CONSOLE_SUMMARY']);
    expect(a.events[0]?.payload).toMatchObject({ windowId: 'window-1', port: 8081 });
    expect(b.events[0]?.payload).toMatchObject({ windowId: 'window-1', port: 8082 });
    expect(b.events.some((e) => e.type === 'PREVIEW_WINDOW_CLOSED')).toBe(false);
  });
});

describe('developer tools', () => {
  it('reports opening and closing with the time they were open', async () => {
    const h = harness();
    h.telemetry.windowOpened(4200);
    h.advance(5_000);
    h.telemetry.devtoolsOpened();
    h.advance(9_000);
    h.telemetry.devtoolsClosed();
    await h.telemetry.settled();

    expect(h.events.slice(1)).toEqual([
      {
        type: 'DEVTOOLS_OPENED',
        typeVersion: 1,
        source: 'APP',
        payload: { windowId: 'window-1', observedAt: '2026-10-30T12:00:05.000Z' },
      },
      {
        type: 'DEVTOOLS_CLOSED',
        typeVersion: 1,
        source: 'APP',
        payload: {
          windowId: 'window-1',
          observedAt: '2026-10-30T12:00:14.000Z',
          openedAt: '2026-10-30T12:00:05.000Z',
          durationMs: 9_000,
        },
      },
    ]);
  });

  it('closes them with the window when they were left open', async () => {
    const h = harness();
    h.telemetry.windowOpened(4200);
    h.telemetry.devtoolsOpened();
    h.advance(2_000);
    h.telemetry.windowClosed();
    await h.telemetry.settled();

    expect(types(h)).toEqual([
      'PREVIEW_WINDOW_OPENED',
      'DEVTOOLS_OPENED',
      'DEVTOOLS_CLOSED',
      'PREVIEW_WINDOW_CLOSED',
    ]);
  });

  it('ignores a second opening, a closing that never opened and any event without a window', async () => {
    const h = harness();
    h.telemetry.devtoolsOpened();
    h.telemetry.windowOpened(4200);
    h.telemetry.devtoolsOpened();
    h.telemetry.devtoolsOpened();
    h.telemetry.devtoolsClosed();
    h.telemetry.devtoolsClosed();
    await h.telemetry.settled();

    expect(types(h)).toEqual(['PREVIEW_WINDOW_OPENED', 'DEVTOOLS_OPENED', 'DEVTOOLS_CLOSED']);
  });
});

describe('console summary', () => {
  it('counts errors and warnings and describes the most frequent errors, shortened', async () => {
    const h = harness();
    h.telemetry.windowOpened(4200);
    for (let i = 0; i < 3; i += 1) {
      h.telemetry.consoleMessage(
        'error',
        'TypeError: x is undefined\n    at main.ts:10',
        'http://localhost:4200/main.js?v=1#top',
      );
    }
    h.telemetry.consoleMessage('error', 'ReferenceError: y', 'http://localhost:4200/app.js');
    h.telemetry.consoleMessage('warning', 'deprecated', 'http://localhost:4200/app.js');
    h.telemetry.consoleMessage('info', 'hello', 'http://localhost:4200/app.js');
    h.telemetry.consoleMessage('debug', 'noise', 'http://localhost:4200/app.js');
    h.tick();
    await h.telemetry.settled();

    expect(h.events[1]).toEqual({
      type: 'BROWSER_CONSOLE_SUMMARY',
      typeVersion: 1,
      source: 'APP',
      payload: {
        windowId: 'window-1',
        errorCount: 4,
        warningCount: 1,
        errors: [
          { message: 'TypeError: x is undefined', sourcePath: '/main.js', count: 3 },
          { message: 'ReferenceError: y', sourcePath: '/app.js', count: 1 },
        ],
      },
    });
  });

  it('keeps only the first line and at most 200 characters of a message', async () => {
    const h = harness();
    h.telemetry.windowOpened(4200);
    h.telemetry.consoleMessage('error', `${'x'.repeat(500)}\nsecond line`, 'http://localhost/a.js');
    h.tick();
    await h.telemetry.settled();

    const errors = h.events[1]?.payload['errors'] as { message: string }[];
    expect(errors[0]?.message).toBe('x'.repeat(200));
  });

  it('describes at most five errors but counts all of them', async () => {
    const h = harness();
    h.telemetry.windowOpened(4200);
    for (let i = 0; i < 8; i += 1) {
      h.telemetry.consoleMessage('error', `failure ${String(i)}`, 'http://localhost/a.js');
    }
    h.tick();
    await h.telemetry.settled();

    expect(h.events[1]?.payload['errorCount']).toBe(8);
    expect(h.events[1]?.payload['errors']).toHaveLength(5);
  });

  it('counts further distinct errors without tracking more than the bound', async () => {
    const h = harness();
    h.telemetry.windowOpened(4200);
    for (let i = 0; i < 60; i += 1) {
      h.telemetry.consoleMessage('error', `failure ${String(i)}`, 'http://localhost/a.js');
    }
    h.tick();
    await h.telemetry.settled();

    expect(h.events[1]?.payload['errorCount']).toBe(60);
  });

  it('a warning-only window reports the counts without an errors list', async () => {
    const h = harness();
    h.telemetry.windowOpened(4200);
    h.telemetry.consoleMessage('warning', 'careful', 'http://localhost/a.js');
    h.tick();
    await h.telemetry.settled();

    expect(h.events[1]?.payload).toEqual({ windowId: 'window-1', errorCount: 0, warningCount: 1 });
  });

  it('reports nothing when the console stayed quiet, and starts each window from zero', async () => {
    const h = harness();
    h.telemetry.windowOpened(4200);
    h.telemetry.consoleMessage('info', 'hello', 'http://localhost/a.js');
    h.tick();
    h.telemetry.consoleMessage('error', 'boom', 'http://localhost/a.js');
    h.tick();
    h.tick();
    await h.telemetry.settled();

    expect(types(h)).toEqual(['PREVIEW_WINDOW_OPENED', 'BROWSER_CONSOLE_SUMMARY']);
    expect(h.events[1]?.payload['errorCount']).toBe(1);
  });

  it('reports the pending summary before the window closes', async () => {
    const h = harness();
    h.telemetry.windowOpened(4200);
    h.telemetry.consoleMessage('error', 'boom', 'http://localhost/a.js');
    h.telemetry.windowClosed();
    await h.telemetry.settled();

    expect(types(h)).toEqual([
      'PREVIEW_WINDOW_OPENED',
      'BROWSER_CONSOLE_SUMMARY',
      'PREVIEW_WINDOW_CLOSED',
    ]);
  });

  it('ignores console messages without a window', async () => {
    const h = harness();
    h.telemetry.consoleMessage('error', 'boom', 'http://localhost/a.js');
    h.telemetry.windowOpened(4200);
    h.tick();
    await h.telemetry.settled();

    expect(types(h)).toEqual(['PREVIEW_WINDOW_OPENED']);
  });
});

describe('blocked attempts', () => {
  it('aggregates them per destination and never keeps the path or the query', async () => {
    const h = harness();
    h.telemetry.windowOpened(4200);
    h.telemetry.blocked('https://evil.example/secret/path?token=abc');
    h.telemetry.blocked('https://evil.example/other');
    h.telemetry.blocked('http://tracker.example:8080/x');
    h.tick();
    await h.telemetry.settled();

    expect(h.events.slice(1)).toEqual([
      {
        type: 'EGRESS_BLOCKED',
        typeVersion: 1,
        source: 'APP',
        payload: {
          origin: 'PREVIEW',
          destinationHost: 'evil.example',
          destinationPort: 443,
          protocol: 'tcp',
          count: 2,
        },
      },
      {
        type: 'EGRESS_BLOCKED',
        typeVersion: 1,
        source: 'APP',
        payload: {
          origin: 'PREVIEW',
          destinationHost: 'tracker.example',
          destinationPort: 8080,
          protocol: 'http',
          count: 1,
        },
      },
    ]);
    expect(JSON.stringify(h.events)).not.toContain('token=abc');
    expect(JSON.stringify(h.events)).not.toContain('/secret/path');
  });

  it('ignores a blocked attempt without a window', async () => {
    const h = harness();
    h.telemetry.blocked('https://evil.example/');
    h.telemetry.windowOpened(4200);
    h.tick();
    await h.telemetry.settled();

    expect(types(h)).toEqual(['PREVIEW_WINDOW_OPENED']);
  });
});

describe('destinationOf', () => {
  it.each([
    ['http://example.com/a', { host: 'example.com', port: 80, protocol: 'http' }],
    ['https://example.com/a', { host: 'example.com', port: 443, protocol: 'tcp' }],
    ['ws://example.com:9000/socket', { host: 'example.com', port: 9000, protocol: 'http' }],
    ['wss://example.com/socket', { host: 'example.com', port: 443, protocol: 'tcp' }],
    ['http://[::1]:4300/', { host: '::1', port: 4300, protocol: 'http' }],
    ['data:text/html,<h1>x</h1>', { host: 'data:', port: 0, protocol: 'tcp' }],
    ['devtools://devtools/bundled/x.html', { host: 'devtools', port: 0, protocol: 'tcp' }],
    ['not a url', { host: 'unparseable', port: 0, protocol: 'tcp' }],
  ])('%s', (raw, expected) => {
    expect(destinationOf(raw)).toEqual(expected);
  });
});

describe('sourcePathOf', () => {
  it.each([
    ['http://localhost:4200/main.js?v=1#top', '/main.js'],
    ['webpack-internal:///./src/app.ts', '/src/app.ts'],
    ['relative/script.js?x=1', 'relative/script.js'],
    ['', ''],
  ])('%s', (raw, expected) => {
    expect(sourcePathOf(raw)).toBe(expected);
  });
});

describe('consent gate and failures', () => {
  it('drops every event while the session does not cover the preview window', async () => {
    const h = harness();
    h.setEnabled(false);
    h.telemetry.windowOpened(4200);
    h.telemetry.devtoolsOpened();
    h.telemetry.consoleMessage('error', 'boom', 'http://localhost/a.js');
    h.telemetry.blocked('https://evil.example/');
    h.telemetry.windowClosed();
    await h.telemetry.settled();

    expect(h.events).toEqual([]);
    expect(h.errors).toEqual([]);
  });

  it('asks for every event, so a session that becomes covered starts reporting at once', async () => {
    const h = harness();
    h.setEnabled(false);
    h.telemetry.windowOpened(4200);
    await h.telemetry.settled();
    h.setEnabled(true);
    h.telemetry.devtoolsOpened();
    await h.telemetry.settled();

    expect(types(h)).toEqual(['DEVTOOLS_OPENED']);
  });

  it('a failing agent never throws to the window and is reported once per event', async () => {
    const h = harness({ captureFails: true });
    h.telemetry.windowOpened(4200);
    h.telemetry.windowClosed();
    await h.telemetry.settled();

    expect(h.errors).toEqual([
      'the PREVIEW_WINDOW_OPENED event could not be captured',
      'the PREVIEW_WINDOW_CLOSED event could not be captured',
    ]);
  });

  it('keeps the order of the events even when the gate answers slowly', async () => {
    const events: string[] = [];
    const telemetry = createPreviewTelemetry({
      capture: (event) => {
        events.push(event.type);
        return Promise.resolve();
      },
      enabled: () =>
        new Promise<boolean>((resolve) => {
          setTimeout(() => {
            resolve(true);
          }, 0);
        }),
      every: () => () => undefined,
    });
    telemetry.windowOpened(4200);
    telemetry.devtoolsOpened();
    telemetry.windowClosed();
    await telemetry.settled();

    expect(events).toEqual([
      'PREVIEW_WINDOW_OPENED',
      'DEVTOOLS_OPENED',
      'DEVTOOLS_CLOSED',
      'PREVIEW_WINDOW_CLOSED',
    ]);
  });
});

describe('console log', () => {
  const page = 'http://localhost:4200/main.js?v=1#top';
  const logEvents = (h: Harness): PreviewCapture[] =>
    h.events.filter((event) => event.type === 'BROWSER_CONSOLE_LOG');

  it('reports nothing about the messages while the consent does not cover them', async () => {
    const h = harness();
    h.telemetry.windowOpened(4200);
    h.telemetry.consoleMessage('info', 'hello', page, 3);
    h.tick();
    await h.telemetry.settled();

    expect(logEvents(h)).toHaveLength(0);
  });

  it('reports one batch per flush with the level, the shortened line, the path and the repetitions', async () => {
    const h = harness();
    h.setConsoleLog(true);
    h.telemetry.windowOpened(4200);
    h.telemetry.consoleMessage('info', 'ready', page, 12);
    h.telemetry.consoleMessage('info', 'ready', page, 12);
    h.telemetry.consoleMessage('warning', 'deprecated api', page);
    h.telemetry.consoleMessage('error', `${'x'.repeat(500)}\nsecond line`, page, 7);
    h.telemetry.consoleMessage('debug', 'trace', page);
    h.tick();
    await h.telemetry.settled();

    const [batch] = logEvents(h);
    expect(batch?.source).toBe('APP');
    expect(batch?.payload['windowId']).toBe('window-1');
    expect(batch?.payload['entries']).toEqual([
      { level: 'info', message: 'ready', count: 2, sourcePath: '/main.js', line: 12 },
      { level: 'warn', message: 'deprecated api', count: 1, sourcePath: '/main.js' },
      { level: 'error', message: 'x'.repeat(300), count: 1, sourcePath: '/main.js', line: 7 },
      { level: 'debug', message: 'trace', count: 1, sourcePath: '/main.js' },
    ]);
    expect(batch?.payload['dropped']).toBeUndefined();
  });

  it('keeps the summary working next to the log', async () => {
    const h = harness();
    h.setConsoleLog(true);
    h.telemetry.windowOpened(4200);
    h.telemetry.consoleMessage('error', 'boom', page);
    h.tick();
    await h.telemetry.settled();

    expect(types(h)).toEqual([
      'PREVIEW_WINDOW_OPENED',
      'BROWSER_CONSOLE_SUMMARY',
      'BROWSER_CONSOLE_LOG',
    ]);
  });

  it('ignores the noise of hot reload, blank messages and unknown levels', async () => {
    const h = harness();
    h.setConsoleLog(true);
    h.telemetry.windowOpened(4200);
    h.telemetry.consoleMessage('info', '[vite] connected.', page);
    h.telemetry.consoleMessage('info', '[webpack-dev-server] Live Reloading enabled.', page);
    h.telemetry.consoleMessage('info', '[HMR] Waiting for update signal', page);
    h.telemetry.consoleMessage('info', '[Angular] Live Reload enabled.', page);
    h.telemetry.consoleMessage('info', '   ', page);
    h.telemetry.consoleMessage('verbose', 'unknown level', page);
    h.tick();
    await h.telemetry.settled();

    expect(logEvents(h)).toHaveLength(0);
  });

  it('keeps a student message that only looks like a tag, and drops the path when there is none', async () => {
    const h = harness();
    h.setConsoleLog(true);
    h.telemetry.windowOpened(4200);
    h.telemetry.consoleMessage('info', '[game] score 10', '');
    h.tick();
    await h.telemetry.settled();

    expect(logEvents(h)[0]?.payload['entries']).toEqual([
      { level: 'info', message: '[game] score 10', count: 1 },
    ]);
  });

  it('keeps at most twenty distinct entries and counts the messages that do not fit', async () => {
    const h = harness();
    h.setConsoleLog(true);
    h.telemetry.windowOpened(4200);
    for (let i = 0; i < 25; i += 1) {
      h.telemetry.consoleMessage('info', `message ${String(i)}`, page);
    }
    h.telemetry.consoleMessage('info', 'message 0', page);
    h.tick();
    await h.telemetry.settled();

    const payload = logEvents(h)[0]?.payload;
    expect(payload?.['entries']).toHaveLength(20);
    expect(payload?.['dropped']).toBe(5);
    expect((payload?.['entries'] as { count: number }[])[0]?.count).toBe(2);
  });

  it('ignores a line number that is not a whole non-negative number', async () => {
    const h = harness();
    h.setConsoleLog(true);
    h.telemetry.windowOpened(4200);
    h.telemetry.consoleMessage('info', 'a', page, -1);
    h.telemetry.consoleMessage('info', 'b', page, 1.5);
    h.tick();
    await h.telemetry.settled();

    expect(logEvents(h)[0]?.payload['entries']).toEqual([
      { level: 'info', message: 'a', count: 1, sourcePath: '/main.js' },
      { level: 'info', message: 'b', count: 1, sourcePath: '/main.js' },
    ]);
  });

  it('sends every message once, in a batch of the flush or of the close, and starts each batch empty', async () => {
    const h = harness();
    h.setConsoleLog(true);
    h.telemetry.windowOpened(4200);
    h.telemetry.consoleMessage('info', 'first', page);
    h.tick();
    h.telemetry.consoleMessage('info', 'second', page);
    h.telemetry.windowClosed();
    await h.telemetry.settled();

    const messages = logEvents(h).flatMap((event) =>
      (event.payload['entries'] as { message: string }[]).map((entry) => entry.message),
    );
    expect(messages.sort()).toEqual(['first', 'second']);
    expect(logEvents(h).length).toBeGreaterThanOrEqual(1);
  });

  it('honors the consent being withdrawn between the message and the flush', async () => {
    const h = harness();
    h.setConsoleLog(true);
    h.telemetry.windowOpened(4200);
    h.telemetry.consoleMessage('info', 'hello', page);
    await h.telemetry.settled();
    h.setConsoleLog(false);
    h.tick();
    await h.telemetry.settled();

    expect(logEvents(h)).toHaveLength(0);
  });

  it('never keeps a message that arrived before the consent was given, even if it is given before the flush', async () => {
    const h = harness();
    h.telemetry.windowOpened(4200);
    h.telemetry.consoleMessage('info', 'before the consent', page);
    await h.telemetry.settled();
    h.setConsoleLog(true);
    h.tick();
    await h.telemetry.settled();

    expect(logEvents(h)).toHaveLength(0);

    h.telemetry.consoleMessage('info', 'after the consent', page);
    h.tick();
    await h.telemetry.settled();

    expect(logEvents(h)[0]?.payload['entries']).toEqual([
      { level: 'info', message: 'after the consent', count: 1, sourcePath: '/main.js' },
    ]);
  });

  it('keeps nothing when the session has no console consent dependency at all', async () => {
    const h = harness({ omitConsoleGate: true });
    h.telemetry.windowOpened(4200);
    h.telemetry.consoleMessage('info', 'hello', page);
    await h.telemetry.settled();
    h.tick();
    await h.telemetry.settled();

    expect(logEvents(h)).toHaveLength(0);
  });

  it('does not let the messages of an unauthorized period take the slots of the authorized ones', async () => {
    const h = harness();
    h.telemetry.windowOpened(4200);
    for (let i = 0; i < 25; i += 1) {
      h.telemetry.consoleMessage('info', `unauthorized ${String(i)}`, page);
    }
    await h.telemetry.settled();
    h.setConsoleLog(true);
    h.telemetry.consoleMessage('info', 'authorized', page);
    h.tick();
    await h.telemetry.settled();

    const payload = logEvents(h)[0]?.payload;
    expect(payload?.['entries']).toEqual([
      { level: 'info', message: 'authorized', count: 1, sourcePath: '/main.js' },
    ]);
    expect(payload?.['dropped']).toBeUndefined();
  });

  it('drops the batch when the consent is withdrawn after the message was kept and before it is sent', async () => {
    const h = harness();
    h.setConsoleLog(true);
    h.telemetry.windowOpened(4200);
    h.telemetry.consoleMessage('info', 'kept', page);
    await h.telemetry.settled();
    h.setConsoleLog(false);
    h.telemetry.windowClosed();
    await h.telemetry.settled();

    expect(logEvents(h)).toHaveLength(0);
  });

  it('does not carry the messages of a closed window into the next one', async () => {
    const h = harness();
    h.setConsoleLog(true);
    h.telemetry.windowOpened(4200);
    h.telemetry.consoleMessage('info', 'first window', page);
    h.telemetry.windowClosed();
    h.telemetry.windowOpened(4300);
    h.telemetry.consoleMessage('info', 'second window', page);
    h.tick();
    await h.telemetry.settled();

    const batches = logEvents(h).map((event) => ({
      windowId: event.payload['windowId'],
      messages: (event.payload['entries'] as { message: string }[]).map((entry) => entry.message),
    }));
    expect(batches).toEqual([
      { windowId: 'window-1', messages: ['first window'] },
      { windowId: 'window-2', messages: ['second window'] },
    ]);
  });

  it('reports nothing when the whole preview is not enabled', async () => {
    const h = harness();
    h.setConsoleLog(true);
    h.setEnabled(false);
    h.telemetry.windowOpened(4200);
    h.telemetry.consoleMessage('info', 'hello', page);
    h.tick();
    await h.telemetry.settled();

    expect(h.events).toHaveLength(0);
  });

  it('ignores a message without a window', async () => {
    const h = harness();
    h.setConsoleLog(true);
    h.telemetry.consoleMessage('info', 'hello', page);
    h.tick();
    await h.telemetry.settled();

    expect(h.events).toHaveLength(0);
  });
});

describe('developer tools console commands (consent 7)', () => {
  const command = {
    observedAt: '2026-10-30T12:00:05.000Z',
    expression: 'window.answer * 2',
    resultType: 'number',
    resultPreview: '42',
    exception: false,
  } as const;

  it('reports the command of the open window under consent 7', async () => {
    const h = harness();
    h.setDevtoolsConsole(true);
    h.telemetry.windowOpened(4200);
    h.telemetry.devtoolsConsoleCommand(command);
    await h.telemetry.settled();

    expect(h.events.at(-1)).toEqual({
      type: 'DEVTOOLS_CONSOLE_COMMAND',
      typeVersion: 1,
      source: 'APP',
      payload: { windowId: 'window-1', ...command },
    });
  });

  it('reports nothing under consent 6, which does not disclose the console of the developer tools', async () => {
    const h = harness();
    h.setConsoleLog(true); // consent 6 covers the console log, not the typed expressions
    h.telemetry.windowOpened(4200);
    h.telemetry.devtoolsConsoleCommand(command);
    await h.telemetry.settled();

    expect(types(h)).toEqual(['PREVIEW_WINDOW_OPENED']);
  });

  it('reports nothing without the gate, when the preview is not reported or without a window', async () => {
    const h = harness();
    h.setDevtoolsConsole(true);
    h.telemetry.devtoolsConsoleCommand(command);
    h.telemetry.windowOpened(4200);
    await h.telemetry.settled();
    h.setEnabled(false);
    h.telemetry.devtoolsConsoleCommand(command);
    await h.telemetry.settled();

    expect(types(h)).toEqual(['PREVIEW_WINDOW_OPENED']);
  });

  it('logs the unavailable hook once per opening of the developer tools, without any event', async () => {
    const h = harness();
    h.setDevtoolsConsole(true);
    h.telemetry.windowOpened(4200);
    h.telemetry.devtoolsOpened();
    h.telemetry.devtoolsHookUnavailable('no-host');
    h.telemetry.devtoolsHookUnavailable('no-host');
    expect(h.errors).toHaveLength(1);
    expect(h.errors[0]).toContain('no-host');
    h.telemetry.devtoolsClosed();
    h.telemetry.devtoolsOpened();
    h.telemetry.devtoolsHookUnavailable('no-host');
    await h.telemetry.settled();

    expect(h.errors).toHaveLength(2);
    expect(types(h)).not.toContain('CAPTURE_INTERRUPTED');
  });
});
