import { englishI18n, spanishI18n } from '../../../core/i18n/i18n-testing';

import { DIMENSION_LABELS, METRIC_LABELS, dimensionLabel, metricLabel } from './report-labels';
import { ReportDimension, ReportMetric } from './reports.models';

describe('report-labels', () => {
  it('names every metric and dimension of the closed catalog in both languages', () => {
    const spanish = spanishI18n();
    const english = englishI18n();

    for (const metric of Object.keys(METRIC_LABELS) as ReportMetric[]) {
      expect(metricLabel(metric, spanish)).toBe(METRIC_LABELS[metric]);
      expect(metricLabel(metric, english)).not.toContain('admin.');
    }
    for (const dimension of Object.keys(DIMENSION_LABELS) as ReportDimension[]) {
      expect(dimensionLabel(dimension, spanish)).toBe(DIMENSION_LABELS[dimension]);
      expect(dimensionLabel(dimension, english)).not.toContain('admin.');
    }
    expect(metricLabel('APPROVAL_RATE', english)).toBe('Pass rate');
    expect(dimensionLabel('RISK_LEVEL', english)).toBe('Risk level');
  });

  it('falls back to the Spanish text without a translation port, and to a neutral name for an unknown metric', () => {
    expect(metricLabel('ACTIVE_STUDENTS')).toBe('Alumnos activos');
    expect(dimensionLabel('WEEK')).toBe('Semana');
    expect(metricLabel('unknown' as ReportMetric, englishI18n())).toBe('Other metric');
    expect(metricLabel('unknown' as ReportMetric)).toBe('Otra métrica');
  });
});
