import { InjectionToken } from '@angular/core';

/** Module shape of the lazily loaded wysiwyg engine. */
type WysiwygEngineModule = typeof import('./wysiwyg-engine');

/**
 * Loads the wysiwyg engine chunk. Internal: it is not exported from the public API. It exists so a
 * spec can provide a loader that fails and check the fallback to the `tabs` variant, which the
 * Angular test runner cannot do by mocking a relative dynamic import.
 */
export const WYSIWYG_ENGINE_LOADER = new InjectionToken<() => Promise<WysiwygEngineModule>>(
  'WYSIWYG_ENGINE_LOADER',
  { providedIn: 'root', factory: () => () => import('./wysiwyg-engine') },
);
