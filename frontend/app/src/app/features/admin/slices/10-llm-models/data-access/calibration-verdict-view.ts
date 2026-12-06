import { Signal, computed, inject } from '@angular/core';

import { SystemSettingsService } from '../../../../../core/config/system-settings';
import { I18nPort } from '../../../../../core/i18n';
import { CalibrationVerdictView, toVerdictView } from './calibration-verdict.models';

/**
 * The verdict worded again in the active language and the SYS-04 number locale whenever either
 * changes, from the run and the PAR-14 the view carries. Shared by the verdict and the alert
 * banner; call it from a field initializer, because it injects.
 *
 * @param view verdict the page built
 * @returns the same verdict, always in the current language and number format
 */
export function injectVerdictView(
  view: Signal<CalibrationVerdictView>,
): Signal<CalibrationVerdictView> {
  const i18n = inject(I18nPort);
  const systemSettings = inject(SystemSettingsService);
  return computed(() => {
    i18n.lang();
    const { run, tolerance } = view();
    return toVerdictView(run, tolerance, i18n, systemSettings.settings().numberLocale);
  });
}
