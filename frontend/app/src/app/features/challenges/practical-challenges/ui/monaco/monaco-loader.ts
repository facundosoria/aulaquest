import { InjectionToken } from '@angular/core';

import type { MonacoCore } from './monaco-setup';

/** Creates a shared, retryable lazy loader for an asynchronously imported module. */
export function createMonacoLoader<T>(
  importModule: () => Promise<{ default: T }>,
  loadStylesheet: () => Promise<void> = () => Promise.resolve(),
): () => Promise<T> {
  let pending: Promise<T> | undefined;

  return () => {
    pending ??= Promise.resolve()
      .then(() => Promise.all([loadStylesheet(), importModule()]))
      .then(([, module]) => module.default)
      .catch((error: unknown) => {
        pending = undefined;
        throw error;
      });
    return pending;
  };
}

const MONACO_STYLESHEET_ID = 'monaco-editor-stylesheet';

/** Creates a shared, retryable loader for the separately built Monaco stylesheet. */
export function createMonacoStylesheetLoader(getDocument: () => Document): () => Promise<void> {
  let pending: Promise<void> | undefined;

  return () => {
    if (pending) return pending;

    const documentRef = getDocument();
    const existing = documentRef.getElementById(MONACO_STYLESHEET_ID) as HTMLLinkElement | null;
    if (existing?.dataset['monacoLoaded'] === 'true') {
      pending = Promise.resolve();
      return pending;
    }

    const link = existing ?? documentRef.createElement('link');
    link.id = MONACO_STYLESHEET_ID;
    link.rel = 'stylesheet';
    link.href = new URL('monaco-editor.css', documentRef.baseURI).href;
    pending = new Promise<void>((resolve, reject) => {
      link.addEventListener(
        'load',
        () => {
          link.dataset['monacoLoaded'] = 'true';
          resolve();
        },
        { once: true },
      );
      link.addEventListener('error', () => reject(new Error('Failed to load Monaco stylesheet')), {
        once: true,
      });
      if (!existing) documentRef.head.appendChild(link);
    }).catch((error: unknown) => {
      link.remove();
      pending = undefined;
      throw error;
    });
    return pending;
  };
}

const loadMonacoStylesheet = createMonacoStylesheetLoader(() => document);

/**
 * Loads Monaco, its stylesheet, languages and workers the first time an editor opens (#2723, #2724).
 * The core and language definitions are a chunk of their own, so a screen without an editor does
 * not download them. Every caller gets the same promise.
 * @returns Monaco, ready to create editors
 */
export const loadMonaco = createMonacoLoader(() => import('./monaco-setup'), loadMonacoStylesheet);

/** Injection seam so editor components can cover failed downloads without module mocks. */
export const MONACO_LOADER = new InjectionToken<() => Promise<MonacoCore>>('MONACO_LOADER', {
  factory: (): (() => Promise<MonacoCore>) => loadMonaco,
});
