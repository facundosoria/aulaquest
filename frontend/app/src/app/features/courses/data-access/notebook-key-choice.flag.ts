import { InjectionToken } from '@angular/core';

import { environment } from '../../../../environments/environment';

/**
 * Whether the settings of "Mi cuaderno" let the student choose the key and the model. It reads
 * `environment.notebookKeyChoiceEnabled`; until the backend can save the choice, the settings only
 * show the key in use. A spec provides its own value.
 */
export const NOTEBOOK_KEY_CHOICE_ENABLED = new InjectionToken<boolean>(
  'NOTEBOOK_KEY_CHOICE_ENABLED',
  {
    providedIn: 'root',
    factory: (): boolean => environment.notebookKeyChoiceEnabled,
  },
);
