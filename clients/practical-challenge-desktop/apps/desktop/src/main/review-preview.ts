import { join } from 'node:path';
import { pathToFileURL } from 'node:url';

import type { EditorGatewayPort, EditorGatewayHandle } from '@tpi/core';
import { err, ok, type Result } from '@tpi/contracts';
import {
  refusedApiResponse,
  type ApiDiscovery,
  type ApiResponse,
  type ApiStatus,
} from '../shared/api';
import type { ReviewPreviewTab, ReviewPreviewTabs } from '../shared/review-preview';
import { isAllowedPreviewNavigationUrl, isAllowedPreviewUrl } from './preview-policy';
import { createReviewApiPort, type ReviewApiPort } from './review-api-port';
import { setupDefaultSessionPermissions } from './window-hardening';

/**
 * The isolated window that shows the preview of a reviewer session.
 *
 * It reuses the preview sandbox of the container runtime: the preview gateway publishes the
 * component's port on host loopback exactly as it does for the student's frontend preview, and this
 * window only ever loads those origins. It is not the app window: its only preload is the narrow
 * bridge of the preview tabs and the Postman client of the reviewed backend. It never receives the
 * review token or the platform session, the front runs in an iframe without the preload, and a
 * navigation or a request to any host, port or scheme outside the preview is cancelled.
 */

/** Partition of the preview window: its own storage, cleared when the review closes. */
export const REVIEW_PREVIEW_PARTITION = 'tpi-review-preview';

/** Where the preview lives inside the review session network. */
export interface ReviewPreviewTarget {
  /** The component alias: its DNS name on the session network and the upstream host. */
  readonly alias: string;
  readonly containerPort: number;
  /** The `--internal` network the gateway joins to reach the alias by name. */
  readonly internalNetwork: string;
  /** The route the component declares (`preview_path`); absent means its application root. */
  readonly path?: string | undefined;
  /** What kind of server the component runs: the front tab is labelled first. */
  readonly mode?: 'HTTP_SERVICE' | 'BROWSER_DEV_SERVER' | 'CONSOLE' | undefined;
  /** Toolchain technology of the component, for the tab label (Java, Node, .NET). */
  readonly technology?: string | undefined;
}

/** The preview sandbox policy, as a value: what the window is and is not allowed to reach. */
export interface ReviewPreviewPolicy {
  readonly origin: string;
  readonly origins: readonly string[];
}

export interface ReviewPreviewWindowOptions {
  readonly url: string;
  readonly partition: string;
  readonly webPreferences: {
    readonly contextIsolation: true;
    readonly nodeIntegration: false;
    readonly sandbox: true;
    readonly webSecurity: true;
    readonly allowRunningInsecureContent: false;
    /** A preview is not a development tool: no devtools. */
    readonly devTools: false;
    /** The narrow bridge of the preview (tabs + API client); absent in the policy tests. */
    readonly preload?: string;
  };
}

interface PreviewEvent {
  preventDefault(): void;
}

export interface ReviewPreviewSession {
  setPermissionRequestHandler(
    handler: (
      webContents: unknown,
      permission: string,
      callback: (permissionGranted: boolean) => void,
    ) => void,
  ): void;
  setPermissionCheckHandler?(handler: (webContents: unknown, permission: string) => boolean): void;
  readonly webRequest?: {
    onBeforeRequest(
      filter: { urls: string[] },
      listener: (
        details: { url: string },
        callback: (response: { cancel: boolean }) => void,
      ) => void,
    ): void;
  };
  clearStorageData?(): Promise<void>;
}

export interface ReviewPreviewWebContents {
  on(
    event: 'will-navigate' | 'will-redirect',
    listener: (event: PreviewEvent, url: string) => void,
  ): void;
  setWindowOpenHandler(handler: (details: { url: string }) => { action: 'deny' | 'allow' }): void;
  readonly session?: ReviewPreviewSession;
}

/** The part of `BrowserWindow` the review preview needs, so the policy is tested without Electron. */
export interface ReviewPreviewWindow {
  readonly webContents: ReviewPreviewWebContents;
  loadURL(url: string): Promise<void>;
  show?(): void;
  close(): void;
  isDestroyed(): boolean;
  once?(event: 'ready-to-show', listener: () => void): void;
}

export interface ReviewPreviewDeps {
  /** The preview gateway of the container runtime (`runtime.previewGateway`). */
  readonly gateway: EditorGatewayPort;
  readonly createWindow: (options: ReviewPreviewWindowOptions) => ReviewPreviewWindow;
  /** A stage and its error, never a URL with a query or a secret. */
  readonly warn?: (message: string) => void;
  /** The language of the shell's title and heading. */
  readonly locale?: () => 'es' | 'en' | 'pt';
  /** The renderer dev server in development; absent in a packaged build (loads the file). */
  readonly devServerUrl?: string;
  /** The preload that exposes the preview tabs and the API client bridge. */
  readonly preload?: string;
  /**
   * Resolves once the published origin answers over HTTP (`waitForPreviewOrigin` in production).
   * Docker binds the host port before the gateway process inside the container listens, so loading
   * it in that window fails with `ERR_EMPTY_RESPONSE`.
   */
  readonly waitUntilServing: (origin: string) => Promise<void>;
}

/** How long the preview waits for its gateway to answer before giving up. */
export const REVIEW_PREVIEW_READY_TIMEOUT_MS = 20_000;

const EMPTY_API_STATUS: ApiStatus = {
  state: 'error',
  available: false,
  targets: [],
  scope: 'review',
};

export interface ReviewPreview {
  /**
   * Starts one gateway per target and opens the tabbed shell. A previous preview is released first.
   * The loopback URLs never leave this module.
   */
  open(
    sessionId: string,
    targets: readonly ReviewPreviewTarget[],
    options?: { readonly apiOrigin?: string },
  ): Promise<Result<void, { readonly message: string }>>;
  close(): Promise<void>;
  readonly origin: string | undefined;
  /** Whether an IPC message comes from the current preview window. */
  owns(sender: unknown): boolean;
  /** The tabs the open preview shows; empty when there is none. */
  tabs(): ReviewPreviewTabs;
  apiStatus(): ApiStatus;
  apiEndpoints(): Promise<ApiDiscovery>;
  apiSend(request: unknown): Promise<ApiResponse>;
  apiCancel(): void;
  apiChoose(id: unknown): Promise<void>;
  apiSelect(id: unknown): Promise<void>;
}

/** How long the preview probe waits for one HTTP answer. */
const REVIEW_PREVIEW_PROBE_INTERVAL_MS = 250;
const REVIEW_PREVIEW_PROBE_TIMEOUT_MS = 2_000;

const messageOf = (error: unknown): string =>
  error instanceof Error ? error.message : 'unknown error';

const sleep = (ms: number): Promise<void> =>
  new Promise((resolve) => {
    setTimeout(resolve, ms);
  });

/**
 * Waits until the published loopback origin answers. The gateway publishes the host port before
 * the process inside the container listens, so loading it too early fails with an empty response.
 */
export async function waitForPreviewOrigin(
  origin: string,
  timeoutMs = REVIEW_PREVIEW_READY_TIMEOUT_MS,
): Promise<void> {
  const deadline = Date.now() + timeoutMs;
  for (;;) {
    try {
      const response = await fetch(`${origin}/`, {
        redirect: 'manual',
        signal: AbortSignal.timeout(REVIEW_PREVIEW_PROBE_TIMEOUT_MS),
      });
      if (response.status > 0) return;
    } catch {
      // Not listening yet.
    }
    if (Date.now() >= deadline) {
      throw new Error(`the preview gateway did not answer within ${String(timeoutMs)} ms`);
    }
    await sleep(REVIEW_PREVIEW_PROBE_INTERVAL_MS);
  }
}

export type ReviewPreviewFailure = { readonly message: string };

/**
 * Applies the sandbox to a window that was just created: the allowed preview origins, no popups,
 * no navigation or request elsewhere, no permission, and no API of the platform. The shell page
 * itself may come from the renderer dev server, so its origin is allowed for requests only; a
 * top-level navigation still has to stay inside a preview origin.
 */
export function applyReviewPreviewPolicy(
  window: ReviewPreviewWindow,
  originOrOrigins: string | readonly string[],
  options: { readonly rendererOrigin?: string } = {},
): ReviewPreviewPolicy {
  const origins = typeof originOrOrigins === 'string' ? [originOrOrigins] : [...originOrOrigins];
  const contents = window.webContents;
  contents.setWindowOpenHandler(() => ({ action: 'deny' }));
  const rendererOrigin = options.rendererOrigin;
  const allowed = (url: string): boolean =>
    origins.some((origin) => isAllowedPreviewUrl(url, origin)) ||
    (rendererOrigin !== undefined && isAllowedPreviewUrl(url, rendererOrigin));
  const block = (event: PreviewEvent, url: string): void => {
    if (!origins.some((origin) => isAllowedPreviewNavigationUrl(url, origin))) {
      event.preventDefault();
    }
  };
  contents.on('will-navigate', block);
  contents.on('will-redirect', block);
  const session = contents.session;
  if (session !== undefined) {
    setupDefaultSessionPermissions(session);
    session.webRequest?.onBeforeRequest({ urls: ['*://*/*'] }, (details, callback) => {
      callback({ cancel: !allowed(details.url) });
    });
  }
  return { origin: origins[0] ?? '', origins };
}

export function createReviewPreview(deps: ReviewPreviewDeps): ReviewPreview {
  let current:
    | {
        readonly window: ReviewPreviewWindow;
        readonly handles: readonly EditorGatewayHandle[];
        readonly origin: string;
        readonly tabs: readonly ReviewPreviewTab[];
        readonly api: ReviewApiPort | undefined;
      }
    | undefined;

  async function close(): Promise<void> {
    const selected = current;
    current = undefined;
    if (selected === undefined) return;
    selected.api?.cancel();
    try {
      try {
        if (!selected.window.isDestroyed()) selected.window.close();
      } catch {
        // A window already gone is closed.
      }
      if (!selected.window.isDestroyed()) {
        await selected.window.webContents.session?.clearStorageData?.().catch(() => undefined);
      }
    } finally {
      // Even a destroyed window must release its gateways and ports.
      await Promise.allSettled(
        selected.handles.map((handle) => Promise.resolve(handle.dispose?.())),
      );
    }
  }

  /** The shell page: the dev server in development, the packaged renderer file otherwise. */
  function pageUrl(locale: 'es' | 'en' | 'pt'): string {
    const page =
      deps.devServerUrl !== undefined && deps.devServerUrl !== ''
        ? new URL('review-preview.html', `${deps.devServerUrl.replace(/\/+$/, '')}/`)
        : pathToFileURL(join(__dirname, '../renderer/review-preview.html'));
    page.searchParams.set('locale', locale);
    return page.href;
  }

  return {
    get origin() {
      return current?.origin;
    },

    owns(sender) {
      return current !== undefined && current.window.webContents === sender;
    },

    tabs() {
      return current === undefined
        ? { tabs: [], api: false }
        : { tabs: current.tabs, api: current.api !== undefined };
    },

    apiStatus() {
      return current?.api?.status() ?? EMPTY_API_STATUS;
    },

    apiEndpoints() {
      return current?.api?.endpoints() ?? Promise.resolve({ kind: 'none' });
    },

    apiSend(request) {
      return current?.api?.send(request) ?? Promise.resolve(refusedApiResponse('transport'));
    },

    apiCancel() {
      current?.api?.cancel();
    },

    apiChoose(id) {
      return current?.api?.choose(id) ?? Promise.resolve();
    },

    apiSelect(id) {
      return current?.api?.select(id) ?? Promise.resolve();
    },

    async open(sessionId, targets, options = {}) {
      await close();
      if (targets.length === 0) {
        return err({ message: 'The preview of this submission could not be opened.' });
      }
      const handles: EditorGatewayHandle[] = [];
      const tabs: ReviewPreviewTab[] = [];
      for (const [index, target] of targets.entries()) {
        let handle: EditorGatewayHandle;
        try {
          handle = await deps.gateway.start({
            sessionId,
            upstream: { host: target.alias, port: target.containerPort },
            internalNetwork: target.internalNetwork,
            preferredPort: 0,
            instance: target.alias.toLowerCase(),
          });
          handles.push(handle);
        } catch (error) {
          deps.warn?.(`The review preview gateway could not start: ${messageOf(error)}`);
          await Promise.allSettled(handles.map((started) => Promise.resolve(started.dispose?.())));
          return err({ message: 'The preview of this submission could not be opened.' });
        }
        const origin = `http://127.0.0.1:${String(handle.port)}`;
        try {
          await deps.waitUntilServing(origin);
        } catch (error) {
          deps.warn?.(`The review preview gateway did not answer: ${messageOf(error)}`);
          await Promise.allSettled(handles.map((started) => Promise.resolve(started.dispose?.())));
          return err({ message: 'The preview of this submission could not be opened.' });
        }
        tabs.push({
          label:
            index === 0 && target.mode === 'BROWSER_DEV_SERVER'
              ? 'Frontend'
              : `${target.alias}${target.technology === undefined ? '' : ` · ${target.technology}`}`,
          origin,
          path: target.path ?? '/',
        });
      }
      const origins = tabs.map((tab) => tab.origin);
      const api =
        options.apiOrigin === undefined ? undefined : createReviewApiPort(options.apiOrigin);
      const url = pageUrl(deps.locale?.() ?? 'en');
      let window: ReviewPreviewWindow;
      try {
        window = deps.createWindow({
          url,
          partition: REVIEW_PREVIEW_PARTITION,
          webPreferences: {
            contextIsolation: true,
            nodeIntegration: false,
            sandbox: true,
            webSecurity: true,
            allowRunningInsecureContent: false,
            devTools: false,
            ...(deps.preload === undefined ? {} : { preload: deps.preload }),
          },
        });
      } catch (error) {
        deps.warn?.(`The review preview window could not be opened: ${messageOf(error)}`);
        await Promise.allSettled(handles.map((started) => Promise.resolve(started.dispose?.())));
        return err({ message: 'The preview of this submission could not be opened.' });
      }
      // The page asks for its tabs as soon as it loads, so the state is set before loading it.
      current = { window, handles, origin: origins[0] ?? '', tabs, api };
      const rendererOrigin =
        deps.devServerUrl === undefined || deps.devServerUrl === ''
          ? undefined
          : new URL(deps.devServerUrl).origin;
      applyReviewPreviewPolicy(
        window,
        origins,
        rendererOrigin === undefined ? {} : { rendererOrigin },
      );
      try {
        await window.loadURL(url);
        window.once?.('ready-to-show', () => {
          window.show?.();
        });
        window.show?.();
      } catch (error) {
        deps.warn?.(`The review preview window could not be opened: ${messageOf(error)}`);
        await close();
        return err({ message: 'The preview of this submission could not be opened.' });
      }
      return ok(undefined);
    },

    close,
  };
}
