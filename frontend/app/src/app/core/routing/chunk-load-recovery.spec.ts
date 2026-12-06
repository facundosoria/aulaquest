import { DOCUMENT } from '@angular/common';
import { TestBed } from '@angular/core/testing';
import { NavigationError } from '@angular/router';
import { afterEach, beforeEach, describe, expect, it, vi, type Mock } from 'vitest';

import { provideFakeI18n } from '../i18n/i18n-testing';
import { ToastService } from '../services/toast.service';

import {
  type ChunkReloadEnvironment,
  consumeChunkReloadMarker,
  isChunkLoadError,
  recoverFromChunkLoadError,
  reloadOnChunkLoadError,
  resetChunkReloadMarker,
} from './chunk-load-recovery';

const CHUNK_ERROR = new TypeError('Failed to fetch dynamically imported module');
const URL_A = '/challenges/practical/attempts/a-1';

const environment = (
  stored: string | null = null,
  chained = 0,
): { reload: Mock; env: ChunkReloadEnvironment } => {
  const reload = vi.fn();
  return {
    reload,
    env: {
      now: (): number => 100_000,
      storage: { getItem: (): string | null => stored, setItem: vi.fn() },
      chainedReloads: (): number => chained,
      reload,
    },
  };
};

describe('chunk load recovery', () => {
  it('recognises the browser messages of a missing lazy chunk', () => {
    expect(isChunkLoadError(CHUNK_ERROR)).toBe(true);
    expect(isChunkLoadError(new Error('error loading dynamically imported module'))).toBe(true);
    expect(isChunkLoadError(new Error('Importing a module script failed.'))).toBe(true);
  });

  it('does not take any other error for a chunk failure', () => {
    expect(isChunkLoadError(new Error('boom'))).toBe(false);
    expect(isChunkLoadError(undefined)).toBe(false);
  });

  it('reloads at the address the navigation was heading to, counting the reload', () => {
    const { env, reload } = environment();
    expect(reloadOnChunkLoadError(CHUNK_ERROR, URL_A, env)).toBe('reloading');
    expect(reload).toHaveBeenCalledWith(URL_A, 1);
  });

  it('blocks a second reload for the same address inside the window', () => {
    const { env, reload } = environment(`${URL_A}|95000`);
    expect(reloadOnChunkLoadError(CHUNK_ERROR, URL_A, env)).toBe('blocked');
    expect(reload).not.toHaveBeenCalled();
  });

  it('reloads again once the guard window has passed', () => {
    const { env, reload } = environment(`${URL_A}|1000`);
    expect(reloadOnChunkLoadError(CHUNK_ERROR, URL_A, env)).toBe('reloading');
    expect(reload).toHaveBeenCalledTimes(1);
  });

  it('stops at the hard limit even when the storage is unavailable', () => {
    const noStorage = environment(null, 0);
    noStorage.env = { ...noStorage.env, storage: null };
    expect(reloadOnChunkLoadError(CHUNK_ERROR, URL_A, noStorage.env)).toBe('reloading');
    const exhausted = environment(null, 2);
    expect(reloadOnChunkLoadError(CHUNK_ERROR, URL_A, exhausted.env)).toBe('blocked');
    expect(exhausted.reload).not.toHaveBeenCalled();
  });

  it('keeps counting when the storage throws', () => {
    const reload = vi.fn();
    const throwing = (): never => {
      throw new Error('denied');
    };
    const env: ChunkReloadEnvironment = {
      now: () => 1,
      storage: { getItem: throwing, setItem: throwing },
      chainedReloads: () => 1,
      reload,
    };
    expect(reloadOnChunkLoadError(CHUNK_ERROR, URL_A, env)).toBe('reloading');
    expect(reload).toHaveBeenCalledWith(URL_A, 2);
  });

  it('ignores other errors', () => {
    const { env, reload } = environment();
    expect(reloadOnChunkLoadError(new Error('boom'), '/x', env)).toBe('ignored');
    expect(reload).not.toHaveBeenCalled();
  });
});

describe('recoverFromChunkLoadError', () => {
  let toast: { error: Mock };
  let replace: Mock;
  let assign: Mock;
  let replaceState: Mock;
  let href: string;
  let storage: Pick<Storage, 'getItem' | 'setItem'>;

  const run = (error: unknown, url = URL_A): unknown =>
    TestBed.runInInjectionContext(() =>
      recoverFromChunkLoadError(new NavigationError(1, url, error)),
    );

  beforeEach(() => {
    vi.useFakeTimers();
    resetChunkReloadMarker();
    toast = { error: vi.fn() };
    replace = vi.fn();
    assign = vi.fn();
    replaceState = vi.fn();
    href = `http://localhost${URL_A}`;
    storage = { getItem: () => null, setItem: vi.fn() };
    const view = {
      get location() {
        const u = new URL(href);
        return {
          href,
          origin: u.origin,
          pathname: u.pathname,
          search: u.search,
          hash: u.hash,
          replace,
          assign,
        };
      },
      history: { state: null, replaceState },
      get sessionStorage() {
        return storage;
      },
    };
    TestBed.configureTestingModule({
      providers: [
        { provide: DOCUMENT, useValue: { defaultView: view } },
        { provide: ToastService, useValue: toast },
        provideFakeI18n({ 'errors.unhandled': 'The app failed.' }),
      ],
    });
  });

  afterEach(() => {
    vi.useRealTimers();
  });

  it('returns without throwing so the router still emits NavigationError', () => {
    expect(() => run(new Error('boom'))).not.toThrow();
    expect(() => run(CHUNK_ERROR)).not.toThrow();
  });

  it('defers the reload and replaces the entry when already at the target', () => {
    run(CHUNK_ERROR);
    expect(replace).not.toHaveBeenCalled();
    vi.runAllTimers();
    expect(replace).toHaveBeenCalledWith(`${URL_A}?chunkReload=1`);
    expect(assign).not.toHaveBeenCalled();
  });

  it('assigns the target when the address bar is somewhere else', () => {
    href = 'http://localhost/dashboard';
    run(CHUNK_ERROR, `${URL_A}?x=1#top`);
    vi.runAllTimers();
    expect(assign).toHaveBeenCalledWith(`${URL_A}?x=1&chunkReload=1#top`);
  });

  it('tells the person when a guard blocks the reload', () => {
    storage = { getItem: () => `${URL_A}|${Date.now()}`, setItem: vi.fn() };
    run(CHUNK_ERROR);
    vi.runAllTimers();
    expect(toast.error).toHaveBeenCalledWith('The app failed.');
    expect(replace).not.toHaveBeenCalled();
    expect(assign).not.toHaveBeenCalled();
  });

  it('does not toast for an error that is not a chunk failure', () => {
    run(new Error('boom'));
    expect(toast.error).not.toHaveBeenCalled();
  });

  it('stops after the hard limit when the storage is unavailable', () => {
    storage = {
      getItem: () => {
        throw new Error('denied');
      },
      setItem: () => {
        throw new Error('denied');
      },
    };
    href = `http://localhost${URL_A}?chunkReload=2`;
    consumeChunkReloadMarker(TestBed.inject(DOCUMENT).defaultView);
    expect(replaceState).toHaveBeenCalledWith(null, '', URL_A);
    run(CHUNK_ERROR);
    vi.runAllTimers();
    expect(replace).not.toHaveBeenCalled();
    expect(toast.error).toHaveBeenCalledTimes(1);
  });

  it('removes only its own marker from the address at bootstrap', () => {
    href = `http://localhost${URL_A}?a=1&chunkReload=1#h`;
    consumeChunkReloadMarker(TestBed.inject(DOCUMENT).defaultView);
    expect(replaceState).toHaveBeenCalledWith(null, '', `${URL_A}?a=1#h`);
  });
});
