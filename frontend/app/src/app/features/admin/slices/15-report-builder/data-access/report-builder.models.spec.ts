import { englishI18n, spanishI18n } from '../../../../../core/i18n/i18n-testing';

import {
  ReportConfig,
  ReportDimension,
  ReportMetric,
  ReportTemplate,
} from '../../../data-access/reports.models';
import {
  DEFAULT_PAGE_SIZE,
  DIMENSION_LABELS,
  MAX_PAGE_SIZE,
  METRIC_LABELS,
  MIN_PAGE_SIZE,
  RISK_LEVEL_LABELS,
  configRunRequest,
  dimensionLabel,
  metricLabel,
  newTemplate,
  rowsLabel,
  sortTemplates,
} from './report-builder.models';

const CONFIG: ReportConfig = {
  courseId: null,
  metrics: ['ACTIVE_STUDENTS'],
  groupBy: ['COURSE'],
  riskLevels: ['RED'],
  from: '2026-09-01',
  to: '2026-09-30',
};

describe('report-builder.models', () => {
  it('labels_closedCatalog_haveTranslationsInBothLanguages', () => {
    // GIVEN
    const spanish = spanishI18n();
    const english = englishI18n();

    // WHEN / THEN
    for (const metric of Object.keys(METRIC_LABELS) as ReportMetric[]) {
      expect(metricLabel(metric, spanish)).toBe(METRIC_LABELS[metric]);
      expect(metricLabel(metric, english)).not.toContain('admin.');
    }
    for (const dimension of Object.keys(DIMENSION_LABELS) as ReportDimension[]) {
      expect(dimensionLabel(dimension, spanish)).toBe(DIMENSION_LABELS[dimension]);
      expect(dimensionLabel(dimension, english)).not.toContain('admin.');
    }
    expect(metricLabel('APPROVAL_RATE', english)).toBe('Pass rate');
    expect(metricLabel('unknown' as ReportMetric, english)).toBe('Other metric');
    expect(rowsLabel(2, english)).toBe('2 rows');
  });

  it('configRunRequest_withDefaults_runsTheConfigWithoutTemplate', () => {
    // GIVEN / WHEN
    const request = configRunRequest(CONFIG);

    // THEN: template xor config, first page, default size
    expect(request).toEqual({ templateId: null, config: CONFIG, page: 0, size: DEFAULT_PAGE_SIZE });
  });

  it('pageSizeBounds_mirrorTheBackend', () => {
    // GIVEN / WHEN / THEN: ReportRunRequestDto accepts 1 to 100 and defaults to 50
    expect(MIN_PAGE_SIZE).toBe(1);
    expect(MAX_PAGE_SIZE).toBe(100);
    expect(DEFAULT_PAGE_SIZE).toBe(20);
  });

  it('METRIC_LABELS_everyMetric_hasALabel', () => {
    // GIVEN / WHEN
    const labels = Object.values(METRIC_LABELS);

    // THEN: the 16 metrics of the closed catalog
    expect(labels.length).toBe(16);
    for (const label of labels) {
      expect(label.trim().length).toBeGreaterThan(0);
    }
  });

  it('DIMENSION_LABELS_offersNoTeacherDimension', () => {
    // GIVEN / WHEN
    const dimensions = Object.keys(DIMENSION_LABELS);

    // THEN: anti-comparison (HU12 CA4): a report is never grouped by teacher
    expect(dimensions.sort()).toEqual(['CHALLENGE', 'COURSE', 'RISK_LEVEL', 'WEEK']);
    expect(dimensions).not.toContain('TEACHER');
  });

  it('RISK_LEVEL_LABELS_everyLevel_hasALabel', () => {
    // GIVEN / WHEN / THEN
    expect(RISK_LEVEL_LABELS).toEqual({
      GREEN: 'Riesgo bajo',
      YELLOW: 'Riesgo medio',
      RED: 'Riesgo alto',
    });
  });

  it('newTemplate_request_takesTheCourseFromTheConfig', () => {
    // GIVEN / WHEN
    const template = newTemplate({ name: 'Riesgo', favorite: true, config: CONFIG });

    // THEN: course and config cannot disagree; the backend assigns the id
    expect(template).toEqual({
      id: null,
      name: 'Riesgo',
      courseId: null,
      config: CONFIG,
      favorite: true,
    });
  });

  it('sortTemplates_mixed_favoritesFirstThenByNameWithoutMutating', () => {
    // GIVEN
    const named = (name: string, favorite: boolean): ReportTemplate => ({
      id: null,
      name,
      courseId: null,
      config: CONFIG,
      favorite,
    });
    const input = [named('Ñandú', false), named('Zeta', true), named('árbol', false)];

    // WHEN
    const sorted = sortTemplates(input);

    // THEN: Spanish collation puts "árbol" before "Ñandú"
    expect(sorted.map(template => template.name)).toEqual(['Zeta', 'árbol', 'Ñandú']);
    expect(input.map(template => template.name)).toEqual(['Ñandú', 'Zeta', 'árbol']);
  });

  it('rowsLabel_oneRow_isSingular', () => {
    // GIVEN / WHEN / THEN
    expect(rowsLabel(1)).toBe('1 fila');
  });

  it('rowsLabel_zeroOrMany_isPlural', () => {
    // GIVEN / WHEN / THEN
    expect(rowsLabel(0)).toBe('0 filas');
    expect(rowsLabel(120)).toBe('120 filas');
  });
});
