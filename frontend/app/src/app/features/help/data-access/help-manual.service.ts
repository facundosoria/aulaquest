import { HttpResourceRef } from '@angular/common/http';
import { inject, Injectable } from '@angular/core';

import { API } from '../../../core/config/api.config';
import { HttpGenericService, skipErrorToast } from '../../../core/http';
import { HELP_FROM_MANUAL } from './help-source.config';
import { HelpFeatureDetail, HelpFeatureIndex } from './help-manual.models';

/**
 * Reads the manual of the person's audience. Both reads are quiet (`skipErrorToast`): the page
 * tells each failure itself. Nothing is requested while `HELP_FROM_MANUAL` is off.
 */
@Injectable({ providedIn: 'root' })
export class HelpManualService {
  private readonly http = inject(HttpGenericService);
  private readonly fromManual = inject(HELP_FROM_MANUAL);

  /** The chapters and guides of the active manual. */
  index(): HttpResourceRef<HelpFeatureIndex | undefined> {
    return this.http.resource<HelpFeatureIndex>(() =>
      this.fromManual ? { url: API.helpFeatures, context: skipErrorToast() } : undefined,
    );
  }

  /** One guide; not requested while `number` is null. */
  detail(number: () => string | null): HttpResourceRef<HelpFeatureDetail | undefined> {
    return this.http.resource<HelpFeatureDetail>(() => {
      const value = this.fromManual ? number() : null;
      return value ? { url: API.helpFeature(value), context: skipErrorToast() } : undefined;
    });
  }
}
