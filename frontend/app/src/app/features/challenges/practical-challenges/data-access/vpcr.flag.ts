import { InjectionToken } from '@angular/core';

import { environment } from '../../../../../environments/environment';

/**
 * Whether the virtual peer code review (VPCR) screens are reachable: the student review attempt,
 * the authoring workbench and the teacher submission view. It reads `environment.vpcrEnabled`;
 * a spec provides its own value.
 */
export const VPCR_ENABLED = new InjectionToken<boolean>('VPCR_ENABLED', {
  providedIn: 'root',
  factory: () => environment.vpcrEnabled,
});
