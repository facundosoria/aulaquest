import { InjectionToken } from '@angular/core';

/**
 * Whether the chat views are hosted inside the floating chat panel instead of a full page.
 *
 * The conversation views were drawn for a full page (they ask for most of the viewport height),
 * so inside the 640 px panel they would overflow. The panel provides `true` for the views it
 * hosts and everything else keeps the default `false`, so the full-page chat is untouched.
 */
export const CHAT_COMPACT_LAYOUT = new InjectionToken<boolean>('CHAT_COMPACT_LAYOUT', {
  providedIn: 'root',
  factory: (): boolean => false,
});
