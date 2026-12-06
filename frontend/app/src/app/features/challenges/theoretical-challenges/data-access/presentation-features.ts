import { InjectionToken } from '@angular/core';

/**
 * Whether the arcade presentation (HU97) is offered. The student picks it, or the classic
 * view, when the attempt opens; the professor no longer chooses the view. Providing `false`
 * hides the picker and every attempt opens in the classic view.
 */
export const ARCADE_ENABLED = new InjectionToken<boolean>('ARCADE_ENABLED', {
  providedIn: 'root',
  factory: (): boolean => true,
});
