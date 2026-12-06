import { ChangeDetectionStrategy, Component, computed, inject, input } from '@angular/core';

import { RegionalFormatService } from '../../../../../core/format';
import { I18nPort, TPipe } from '../../../../../core/i18n';

import { Telemetry } from '../../data-access/attempt-feedback.rules';

interface Reading {
  id: string;
  label: string;
  value: string;
}

/**
 * Measurements of the correction run. The observed test counts are informative: the grade is
 * weighted by the rubric and is not derived from them.
 */
@Component({
  selector: 'app-run-telemetry',
  imports: [TPipe],
  templateUrl: './run-telemetry.component.html',
  styleUrl: './run-telemetry.component.css',
  changeDetection: ChangeDetectionStrategy.OnPush,
})
export class RunTelemetryComponent {
  private readonly i18n = inject(I18nPort);
  private readonly regional = inject(RegionalFormatService);

  readonly telemetry = input.required<Telemetry>();

  readonly readings = computed<Reading[]>(() => {
    this.i18n.lang();
    const data = this.telemetry();
    const t = (key: string, params?: Record<string, string | number>): string =>
      this.i18n.t(`practicalReview.telemetry.${key}`, params);
    const readings: Reading[] = [];
    if (data.testsPassed !== null && data.testsTotal !== null) {
      readings.push({
        id: 'tests',
        label: t('tests'),
        value: t('testsValue', {
          passed: this.regional.number(data.testsPassed, '1.0-0'),
          total: this.regional.number(data.testsTotal, '1.0-0'),
        }),
      });
    }
    if (data.avgExecutionTimeMs !== null) {
      readings.push({
        id: 'time',
        label: t('avgTime'),
        value: t('milliseconds', { value: this.regional.number(data.avgExecutionTimeMs, '1.0-2') }),
      });
    }
    if (data.avgRamKb !== null) {
      readings.push({
        id: 'ram',
        label: t('avgRam'),
        value:
          data.avgRamKb >= 1024
            ? t('megabytes', { value: this.regional.number(data.avgRamKb / 1024, '1.0-2') })
            : t('kilobytes', { value: this.regional.number(data.avgRamKb, '1.0-2') }),
      });
    }
    if (data.timedOutCount !== null) {
      readings.push({
        id: 'timeouts',
        label: t('timeouts'),
        value: this.regional.number(data.timedOutCount, '1.0-0'),
      });
    }
    return readings;
  });
}
