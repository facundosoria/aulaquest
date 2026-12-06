import { DOCUMENT } from '@angular/common';
import { inject } from '@angular/core';
import { NavigationError } from '@angular/router';

import { I18nPort } from '../i18n';
import { ToastService } from '../services/toast.service';

/** Window of time in which a second chunk failure for the same address is not reloaded again. */
const RELOAD_GUARD_MS = 15_000;
const RELOAD_GUARD_KEY = 'tpi.chunk-reload';
/** Query parameter that carries the reload count across a reload; removed again at bootstrap. */
const RELOAD_MARKER_PARAM = 'chunkReload';
/** Hard limit of reloads in a row, whatever the storage does: a tab can never reload forever. */
const MAX_CHAINED_RELOADS = 2;

/** Messages the browsers give when the file of a lazy route is gone (a deploy replaced it). */
const CHUNK_LOAD_MESSAGES = [
  'failed to fetch dynamically imported module',
  'error loading dynamically imported module',
  'importing a module script failed',
  'unable to preload css',
];

/**
 * Whether an error is the browser failing to download the file of a lazy route. After a deploy the
 * chunks the open tab knows no longer exist, so every lazy navigation fails until the page reloads.
 * @param error value a navigation rejected with
 */
export function isChunkLoadError(error: unknown): boolean {
  if (error instanceof Error && error.name === 'ChunkLoadError') return true;
  const message = (
    error instanceof Error ? error.message : typeof error === 'string' ? error : ''
  ).toLowerCase();
  return CHUNK_LOAD_MESSAGES.some(fragment => message.includes(fragment));
}

/** What the recovery decided for a navigation error. */
export type ChunkRecoveryOutcome = 'ignored' | 'reloading' | 'blocked';

/** The pieces of the browser the recovery needs, injectable so a test needs no real reload. */
export interface ChunkReloadEnvironment {
  readonly now: () => number;
  readonly storage: Pick<Storage, 'getItem' | 'setItem'> | null;
  /** Reloads in a row that led to this page (read from the URL marker at bootstrap). */
  readonly chainedReloads: () => number;
  readonly reload: (url: string, chainedReloads: number) => void;
}

/**
 * Decides whether a failed navigation is recovered by reloading at its address. Two guards stop a
 * loop: a per-address window in sessionStorage, and a hard limit of reloads in a row carried by a
 * URL marker, which survives the reload even when the storage throws or is missing.
 * @param error value the navigation rejected with
 * @param url address the navigation was heading to
 * @param environment browser pieces used to guard and perform the reload
 * @returns `ignored` (not a chunk error), `reloading`, or `blocked` by a guard
 */
export function reloadOnChunkLoadError(
  error: unknown,
  url: string,
  environment: ChunkReloadEnvironment,
): ChunkRecoveryOutcome {
  if (!isChunkLoadError(error)) return 'ignored';
  const chained = environment.chainedReloads();
  if (chained >= MAX_CHAINED_RELOADS) return 'blocked';
  const now = environment.now();
  try {
    const last = environment.storage?.getItem(RELOAD_GUARD_KEY);
    if (last) {
      const [lastUrl, lastAt] = last.split('|');
      if (lastUrl === url && now - Number(lastAt) < RELOAD_GUARD_MS) return 'blocked';
    }
    environment.storage?.setItem(RELOAD_GUARD_KEY, `${url}|${now}`);
  } catch {
    // Without storage only the URL marker limits the reloads.
  }
  environment.reload(url, chained + 1);
  return 'reloading';
}

interface ReloadMarker {
  readonly count: number;
  readonly at: number;
}

let consumedMarker: ReloadMarker | null = null;

/**
 * Reads the reload marker the previous page put in the URL and removes it from the address bar, so
 * it never reaches a route. Call once at bootstrap, before the first navigation.
 * @param view the window of the document
 */
export function consumeChunkReloadMarker(view: Window | null): void {
  if (!view) return;
  try {
    const location = new URL(view.location.href);
    const raw = location.searchParams.get(RELOAD_MARKER_PARAM);
    if (raw === null) return;
    const count = Number(raw);
    consumedMarker = {
      count: Number.isFinite(count) ? count : MAX_CHAINED_RELOADS,
      at: Date.now(),
    };
    location.searchParams.delete(RELOAD_MARKER_PARAM);
    view.history.replaceState(
      view.history.state,
      '',
      location.pathname + location.search + location.hash,
    );
  } catch {
    // A malformed address keeps no marker; the storage guard still applies.
  }
}

/** Test hook: forgets a marker consumed by an earlier test. */
export function resetChunkReloadMarker(): void {
  consumedMarker = null;
}

function chainedReloadsNow(now: number): number {
  return consumedMarker && now - consumedMarker.at < RELOAD_GUARD_MS ? consumedMarker.count : 0;
}

function withMarker(url: string, view: Window, count: number): string {
  const target = new URL(url, view.location.origin);
  target.searchParams.set(RELOAD_MARKER_PARAM, String(count));
  return target.pathname + target.search + target.hash;
}

/**
 * Router error handler: a lazy route whose chunk is stale reloads the page at that address (deferred
 * so a back/forward history restore is not raced); when a guard blocks the reload the person is
 * told. It always returns, never throws: the router then emits `NavigationError` (screens re-arm
 * their unsaved-changes guard on it) and still rejects the navigation with the original error.
 * @param failure the router's navigation error
 */
export function recoverFromChunkLoadError(failure: NavigationError): void {
  const view = inject(DOCUMENT).defaultView;
  const toast = inject(ToastService);
  const i18n = inject(I18nPort);
  if (!view) return;
  const outcome = reloadOnChunkLoadError(failure.error, failure.url, {
    now: () => Date.now(),
    storage: safeSessionStorage(view),
    chainedReloads: () => chainedReloadsNow(Date.now()),
    reload: (url, count) => {
      const target = withMarker(url, view, count);
      const here = view.location.pathname + view.location.search + view.location.hash;
      setTimeout(() => {
        if (here === url) view.location.replace(target);
        else view.location.assign(target);
      }, 0);
    },
  });
  if (outcome === 'blocked') toast.error(i18n.t('errors.unhandled'));
}

function safeSessionStorage(view: Window): Storage | null {
  try {
    return view.sessionStorage;
  } catch {
    return null;
  }
}
