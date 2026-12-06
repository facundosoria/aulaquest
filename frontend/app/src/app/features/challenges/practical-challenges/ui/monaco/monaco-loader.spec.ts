import { afterEach, expect, vi } from 'vitest';

import monaco from './monaco-setup';
import { createMonacoLoader, createMonacoStylesheetLoader } from './monaco-loader';

const MONACO_STYLESHEET_ID = 'monaco-editor-stylesheet';

afterEach(() => document.getElementById(MONACO_STYLESHEET_ID)?.remove());

describe('loadMonaco', () => {
  it('loads Monaco once and hands every editor the same instance (#2723)', async () => {
    const loadMonaco = createMonacoLoader(() => Promise.resolve({ default: monaco }));

    const first = loadMonaco();

    expect(loadMonaco()).toBe(first);
    expect(await first).toBe(monaco);
  });

  it('retries the import after a failed load', async () => {
    let attempts = 0;
    const loadMonaco = createMonacoLoader(() => {
      attempts += 1;
      if (attempts === 1) return Promise.reject(new Error('download failed'));
      return Promise.resolve({ default: monaco });
    });

    const first = loadMonaco();
    await expect(first).rejects.toThrow('download failed');

    const retry = loadMonaco();
    expect(retry).not.toBe(first);
    await expect(retry).resolves.toBe(monaco);
    expect(attempts).toBe(2);
  });

  it('waits for the stylesheet and module, sharing the pending load', async () => {
    let resolveStylesheet!: () => void;
    const loadStylesheet = vi.fn(() => new Promise<void>(resolve => (resolveStylesheet = resolve)));
    const importModule = vi.fn(() => Promise.resolve({ default: monaco }));
    const loadMonaco = createMonacoLoader(importModule, loadStylesheet);
    const first = loadMonaco();
    let resolved = false;
    void first.then(() => (resolved = true));

    await Promise.resolve();
    expect(loadMonaco()).toBe(first);
    expect(loadStylesheet).toHaveBeenCalledTimes(1);
    expect(importModule).toHaveBeenCalledTimes(1);
    expect(resolved).toBe(false);

    resolveStylesheet();
    await expect(first).resolves.toBe(monaco);
  });
});

describe('Monaco stylesheet loader', () => {
  it('adds the stylesheet only when requested and shares its load', async () => {
    const loadStylesheet = createMonacoStylesheetLoader(() => document);
    expect(document.getElementById(MONACO_STYLESHEET_ID)).toBeNull();

    const first = loadStylesheet();
    const link = document.getElementById(MONACO_STYLESHEET_ID) as HTMLLinkElement;
    expect(link.rel).toBe('stylesheet');
    expect(link.href).toBe(new URL('monaco-editor.css', document.baseURI).href);
    expect(loadStylesheet()).toBe(first);

    link.dispatchEvent(new Event('load'));
    await expect(first).resolves.toBeUndefined();
    expect(link.dataset['monacoLoaded']).toBe('true');
  });

  it('removes a failed stylesheet so the next editor can retry', async () => {
    const loadStylesheet = createMonacoStylesheetLoader(() => document);
    const first = loadStylesheet();
    const failedLink = document.getElementById(MONACO_STYLESHEET_ID)!;

    failedLink.dispatchEvent(new Event('error'));
    await expect(first).rejects.toThrow('Failed to load Monaco stylesheet');
    expect(document.getElementById(MONACO_STYLESHEET_ID)).toBeNull();

    const retry = loadStylesheet();
    const retryLink = document.getElementById(MONACO_STYLESHEET_ID)!;
    retryLink.dispatchEvent(new Event('load'));
    await expect(retry).resolves.toBeUndefined();
  });
});
