import { describe, expect, it, vi } from 'vitest';
import type { EditorGatewayHandle, EditorGatewayPort, EditorGatewayRequest } from '@tpi/core';
import {
  REVIEW_PREVIEW_PARTITION,
  applyReviewPreviewPolicy,
  createReviewPreview,
  waitForPreviewOrigin,
  type ReviewPreviewSession,
  type ReviewPreviewTarget,
  type ReviewPreviewWebContents,
  type ReviewPreviewWindow,
  type ReviewPreviewWindowOptions,
} from './review-preview';

const TARGET: ReviewPreviewTarget = {
  alias: 'web',
  containerPort: 4200,
  internalNetwork: 'tpi-egi-review-1',
  path: '/app',
  mode: 'BROWSER_DEV_SERVER',
};

type NavigationListener = (event: { preventDefault(): void }, url: string) => void;

class FakeWindow implements ReviewPreviewWindow {
  readonly handlers: { navigate: NavigationListener[]; redirect: NavigationListener[] } = {
    navigate: [],
    redirect: [],
  };
  readonly openHandler: { current?: (details: { url: string }) => { action: 'deny' | 'allow' } } =
    {};
  readonly loaded: string[] = [];
  readonly shown: string[] = [];
  /** A window whose load fails, as a preview that never connects. */
  loadFails = false;
  readonly requests: { cancel: boolean }[] = [];
  requestListener:
    | ((details: { url: string }, callback: (response: { cancel: boolean }) => void) => void)
    | undefined;
  permission: ((webContents: unknown, permission: string) => boolean) | undefined;
  readonly webContents: ReviewPreviewWebContents;
  readonly session: ReviewPreviewSession;
  closed = false;

  constructor() {
    const requests = this.requests;
    this.session = {
      setPermissionRequestHandler: (handler) => {
        handler(undefined, 'clipboard-read', (granted) => {
          expect(granted).toBe(false);
        });
      },
      setPermissionCheckHandler: (handler) => {
        this.permission = handler;
      },
      webRequest: {
        onBeforeRequest: (_filter, listener) => {
          this.requestListener = listener;
          listener({ url: 'http://127.0.0.1:34567/app' }, (response) => response.cancel);
          listener({ url: 'http://127.0.0.1:34567/app' }, (response) => {
            requests.push(response);
          });
          listener({ url: 'https://evil.example/' }, (response) => {
            requests.push(response);
          });
        },
      },
      clearStorageData: vi.fn(() => Promise.resolve()),
    };
    this.webContents = {
      on: (event, listener) => {
        if (event === 'will-navigate') this.handlers.navigate.push(listener);
        else this.handlers.redirect.push(listener);
      },
      setWindowOpenHandler: (handler) => {
        this.openHandler.current = handler;
      },
      session: this.session,
    };
  }

  loadURL(url: string): Promise<void> {
    this.loaded.push(url);
    return this.loadFails ? Promise.reject(new Error('ERR_CONNECTION_REFUSED')) : Promise.resolve();
  }
  show(): void {
    this.shown.push('shown');
  }
  once(event: 'ready-to-show', listener: () => void): void {
    this.shown.push(event);
    listener();
  }
  close(): void {
    this.closed = true;
  }
  isDestroyed(): boolean {
    return this.closed;
  }

  request(url: string): boolean {
    let cancel = true;
    this.requestListener?.({ url }, (response) => {
      cancel = response.cancel;
    });
    return cancel;
  }
}

const loadedPage = (window: FakeWindow | undefined): string => {
  if (window === undefined) throw new Error('no window');
  const url = window.loaded[0];
  if (url === undefined || !url.includes('review-preview.html')) {
    throw new Error(`the preview did not load the shell: ${String(url)}`);
  }
  return url;
};

function setup(overrides: { readonly waitFails?: boolean } = {}) {
  const windows: FakeWindow[] = [];
  const options: ReviewPreviewWindowOptions[] = [];
  const requests: EditorGatewayRequest[] = [];
  const calls: string[] = [];
  const warnings: string[] = [];
  const disposed = vi.fn(() => Promise.resolve());
  const gateway: EditorGatewayPort = {
    start: (request) => {
      calls.push('gateway');
      requests.push(request);
      return Promise.resolve({
        containerId: 'gateway-1',
        port: 34567,
        dispose: disposed,
      } satisfies EditorGatewayHandle);
    },
  };
  const preview = createReviewPreview({
    gateway,
    waitUntilServing: (origin) => {
      calls.push(`wait:${origin}`);
      return overrides.waitFails === true
        ? Promise.reject(new Error('no answer'))
        : Promise.resolve();
    },
    devServerUrl: 'http://localhost:5173',
    preload: '/tmp/review-preview.js',
    createWindow: (windowOptions) => {
      calls.push('window');
      options.push(windowOptions);
      const window = new FakeWindow();
      windows.push(window);
      return window;
    },
    warn: (message) => warnings.push(message),
  });
  return { preview, windows, options, requests, gateway, disposed, calls, warnings };
}

describe('review preview window', () => {
  it('publishes the component through the preview gateway and loads only its origin', async () => {
    const { preview, requests, windows, options, disposed } = setup();
    const opened = await preview.open('review-1', [TARGET]);
    expect(opened.ok).toBe(true);
    expect(requests[0]).toEqual({
      sessionId: 'review-1',
      upstream: { host: 'web', port: 4200 },
      internalNetwork: 'tpi-egi-review-1',
      preferredPort: 0,
      instance: 'web',
    });
    expect(loadedPage(windows[0])).toBe('http://localhost:5173/review-preview.html?locale=en');
    expect(preview.origin).toBe('http://127.0.0.1:34567');
    expect(preview.tabs()).toEqual({
      tabs: [{ label: 'Frontend', origin: 'http://127.0.0.1:34567', path: '/app' }],
      api: false,
    });

    // One narrow preload, no node, no devtools: this window never gets `window.tpi`.
    const webPreferences = options[0]?.webPreferences as Record<string, unknown>;
    expect(options[0]?.partition).toBe(REVIEW_PREVIEW_PARTITION);
    expect(webPreferences['preload']).toBe('/tmp/review-preview.js');
    expect(webPreferences['nodeIntegration']).toBe(false);
    expect(webPreferences['contextIsolation']).toBe(true);
    expect(webPreferences['sandbox']).toBe(true);
    expect(webPreferences['devTools']).toBe(false);

    await preview.close();
    expect(windows[0]?.closed).toBe(true);
    expect(disposed).toHaveBeenCalled();
  });

  it('waits for the gateway to answer before creating and loading the preview', async () => {
    const { preview, calls, windows } = setup();
    await preview.open('review-1', [TARGET]);
    // Docker publishes the host port before the gateway listens: the wait is what stops the window
    // from loading an origin that still answers with ERR_EMPTY_RESPONSE.
    expect(calls).toEqual(['gateway', 'wait:http://127.0.0.1:34567', 'window']);
    expect(loadedPage(windows[0])).toContain('review-preview.html');
  });

  it('reports a gateway that never answers instead of loading an empty page', async () => {
    const { preview, windows, disposed, warnings } = setup({ waitFails: true });
    const opened = await preview.open('review-1', [TARGET]);
    expect(opened.ok).toBe(false);
    expect(windows).toEqual([]);
    expect(disposed).toHaveBeenCalled();
    expect(preview.origin).toBeUndefined();
    expect(warnings[0]).toContain('did not answer');
    expect(warnings[0]).not.toContain('127.0.0.1');
  });

  it('cancels every request and navigation outside the preview origin, and opens no window', async () => {
    const { preview, windows } = setup();
    await preview.open('review-1', [TARGET]);
    const window = windows[0];
    if (window === undefined) throw new Error('no window');

    // Requests seen by the policy in the fake session: same origin allowed, anything else cancelled.
    expect(window.requests).toEqual([{ cancel: false }, { cancel: true }]);
    // Every permission is denied.
    expect(window.permission?.(undefined, 'clipboard-write')).toBe(false);
    expect(window.permission?.(undefined, 'notifications')).toBe(false);

    const navigate = window.handlers.navigate[0];
    if (navigate === undefined) throw new Error('no navigation handler');
    const sameOrigin = { prevented: false, preventDefault: () => (sameOrigin.prevented = true) };
    navigate(sameOrigin, 'http://127.0.0.1:34567/another');
    expect(sameOrigin.prevented).toBe(false);
    const otherOrigin = { prevented: false, preventDefault: () => (otherOrigin.prevented = true) };
    navigate(otherOrigin, 'https://evil.example/');
    expect(otherOrigin.prevented).toBe(true);
    const otherPort = { prevented: false, preventDefault: () => (otherPort.prevented = true) };
    navigate(otherPort, 'http://127.0.0.1:34568/');
    expect(otherPort.prevented).toBe(true);
    const inline = { prevented: false, preventDefault: () => (inline.prevented = true) };
    navigate(inline, 'data:text/html,<h1>x</h1>');
    expect(inline.prevented).toBe(true);

    const redirect = window.handlers.redirect[0];
    if (redirect === undefined) throw new Error('no redirect handler');
    const redirected = { prevented: false, preventDefault: () => (redirected.prevented = true) };
    redirect(redirected, 'https://evil.example/');
    expect(redirected.prevented).toBe(true);

    expect(window.openHandler.current?.({ url: 'https://evil.example/' })).toEqual({
      action: 'deny',
    });
  });

  it('allows the renderer dev server requests but never a navigation to it', async () => {
    const { preview, windows } = setup();
    await preview.open('review-1', [TARGET]);
    const window = windows[0];
    if (window === undefined) throw new Error('no window');

    // The shell page and its modules come from the dev server; the reviewed front stays in its iframe.
    expect(window.request('http://localhost:5173/review-preview.ts')).toBe(false);
    expect(window.request('http://localhost:5199/review-preview.ts')).toBe(true);
    const navigate = window.handlers.navigate[0];
    if (navigate === undefined) throw new Error('no navigation handler');
    const devNavigation = {
      prevented: false,
      preventDefault: () => (devNavigation.prevented = true),
    };
    navigate(devNavigation, 'http://localhost:5173/review-preview.html');
    expect(devNavigation.prevented).toBe(true);
  });

  it('exposes the reviewed backend to the API tab through the same client of the attempt', async () => {
    const { preview, windows } = setup();
    await preview.open('review-1', [TARGET], { apiOrigin: 'http://127.0.0.1:8080' });

    expect(preview.tabs().api).toBe(true);
    expect(preview.apiStatus()).toMatchObject({
      state: 'ready',
      available: true,
      scope: 'review',
      selected: 'api',
    });
    expect(preview.owns(windows[0]?.webContents)).toBe(true);
    expect(preview.owns({})).toBe(false);

    await preview.close();
    expect(preview.tabs()).toEqual({ tabs: [], api: false });
    expect(preview.apiStatus().state).toBe('error');
  });

  it('releases the previous preview before opening the next one', async () => {
    const { preview, windows, disposed } = setup();
    await preview.open('review-1', [TARGET]);
    await preview.open('review-1', [{ ...TARGET, alias: 'api', containerPort: 8080 }]);
    expect(windows[0]?.closed).toBe(true);
    expect(disposed).toHaveBeenCalledTimes(1);
    expect(loadedPage(windows[1])).toContain('review-preview.html');
  });

  it('reports a gateway that cannot start instead of opening an unsandboxed window', async () => {
    const windows: FakeWindow[] = [];
    const preview = createReviewPreview({
      gateway: {
        start: () => Promise.reject(new Error('no network')),
      },
      waitUntilServing: () => Promise.resolve(),
      createWindow: () => {
        const window = new FakeWindow();
        windows.push(window);
        return window;
      },
    });
    const opened = await preview.open('review-1', [TARGET]);
    expect(opened.ok).toBe(false);
    expect(windows).toEqual([]);
    expect(preview.origin).toBeUndefined();
  });

  it('keeps the policy a value: one origin, inline schemes refused', () => {
    const window = new FakeWindow();
    const policy = applyReviewPreviewPolicy(window, 'http://127.0.0.1:34567');
    expect(policy.origin).toBe('http://127.0.0.1:34567');
    expect(policy.origins).toEqual(['http://127.0.0.1:34567']);
    const navigate = window.handlers.navigate[0];
    if (navigate === undefined) throw new Error('no navigation handler');
    const blob = { prevented: false, preventDefault: () => (blob.prevented = true) };
    navigate(blob, 'blob:http://127.0.0.1:34567/abc');
    expect(blob.prevented).toBe(true);
  });

  it('shows the window when it is ready and reports a window that cannot load', async () => {
    const factoryError: string[] = [];
    const ok = createReviewPreview({
      gateway: {
        start: () =>
          Promise.resolve({
            containerId: 'gateway-1',
            port: 34567,
            dispose: () => Promise.resolve(),
          }),
      },
      waitUntilServing: () => Promise.resolve(),
      createWindow: () => new FakeWindow(),
    });
    expect((await ok.open('review-1', [TARGET])).ok).toBe(true);
    await ok.close();

    const preview = createReviewPreview({
      gateway: {
        start: () =>
          Promise.resolve({
            containerId: 'gateway-1',
            port: 34567,
            dispose: () => Promise.resolve(),
          }),
      },
      waitUntilServing: () => Promise.resolve(),
      createWindow: () => {
        const window = new FakeWindow();
        window.loadFails = true;
        return window;
      },
      warn: (message) => factoryError.push(message),
    });
    const opened = await preview.open('review-1', [TARGET]);
    expect(opened.ok).toBe(false);
    // The gateway of a preview that never loaded is released, and the failure is not a URL.
    expect(preview.origin).toBeUndefined();
    expect(factoryError[0]).toContain('could not be opened');
    expect(factoryError[0]).not.toContain('127.0.0.1');
  });

  it('reports a window factory that throws', async () => {
    const preview = createReviewPreview({
      gateway: {
        start: () =>
          Promise.resolve({
            containerId: 'gateway-1',
            port: 34567,
            dispose: () => Promise.resolve(),
          }),
      },
      waitUntilServing: () => Promise.resolve(),
      createWindow: () => {
        throw new Error('no display');
      },
    });
    await expect(preview.open('review-1', [TARGET])).resolves.toEqual({
      ok: false,
      error: { message: 'The preview of this submission could not be opened.' },
    });
  });
});

describe('waitForPreviewOrigin', () => {
  it('keeps probing until the gateway answers', async () => {
    const fetch = vi
      .fn()
      .mockRejectedValueOnce(new Error('ERR_EMPTY_RESPONSE'))
      .mockResolvedValueOnce({ status: 200 });
    vi.stubGlobal('fetch', fetch);
    try {
      await expect(waitForPreviewOrigin('http://127.0.0.1:34567')).resolves.toBeUndefined();
      expect(fetch).toHaveBeenCalledTimes(2);
      expect(fetch).toHaveBeenCalledWith(
        'http://127.0.0.1:34567/',
        expect.objectContaining({ redirect: 'manual' }),
      );
    } finally {
      vi.unstubAllGlobals();
    }
  });

  it('gives up after the deadline instead of waiting forever', async () => {
    const fetch = vi.fn(() => Promise.reject(new Error('ERR_CONNECTION_REFUSED')));
    vi.stubGlobal('fetch', fetch);
    try {
      await expect(waitForPreviewOrigin('http://127.0.0.1:34567', 0)).rejects.toThrow(
        /did not answer/,
      );
      expect(fetch).toHaveBeenCalledTimes(1);
    } finally {
      vi.unstubAllGlobals();
    }
  });
});
