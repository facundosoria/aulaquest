import { describe, expect, it } from 'vitest';

import { spanishI18n } from '../../../../../core/i18n/i18n-testing';
import { ApiError, ProblemDetails } from '../../../../../core/models/problem-details.model';
import { ReportConfig, ReportMetric } from '../../../data-access/reports.models';
import { exportNoComputableMetricsMessage, exportNoDataMessage } from './report-export-no-data';

const INTRO = 'No se generó el archivo: el reporte no tiene datos para mostrar.';
const ADVICE = 'Probá con otro curso o período, o quitá esas métricas del reporte.';
const GENERIC =
  'No hay datos para exportar con esta selección. Elegí otro curso o ajustá los filtros del reporte.';

/** The refusal of the export when the report has no rows, with the params the backend adds. */
function noData(params: Record<string, unknown> = {}): ApiError {
  const problem: ProblemDetails = {
    type: 'about:blank',
    title: 'Backend title',
    status: 422,
    detail: 'There is no data to export for this report',
    instance: '/backoffice/reports/exports',
    requestId: 'req-1',
    code: 'BACKOFFICE_EXPORT_NO_DATA',
    params,
    errors: [],
  };
  return new ApiError(problem, null);
}

/** The refusal of the export when none of the metrics of the report can be computed today. */
function noMetrics(params: Record<string, unknown> = {}): ApiError {
  const problem: ProblemDetails = {
    type: 'about:blank',
    title: 'Backend title',
    status: 400,
    detail: 'None of the requested metrics can be computed yet',
    instance: '/backoffice/reports/exports',
    requestId: 'req-1',
    code: 'BACKOFFICE_REPORT_METRIC_REQUIRED',
    params,
    errors: [],
  };
  return new ApiError(problem, null);
}

function report(...metrics: ReportMetric[]): ReportConfig {
  return {
    courseId: 'CURS-2W2',
    metrics,
    groupBy: ['COURSE'],
    riskLevels: [],
    from: '2026-10-01',
    to: '2026-10-28',
  };
}

// Plain functions: they need the Spanish dictionary, not an Angular injector.
const i18n = spanishI18n();

describe('exportNoDataMessage', () => {
  it('keeps the generic text for a refusal that carries nothing to explain', () => {
    expect(exportNoDataMessage(noData(), report('APPROVAL_RATE'), i18n)).toBe(GENERIC);
  });

  it('keeps the generic text for an export that is not a report to run', () => {
    expect(exportNoDataMessage(noData({ minimumSample: 5 }), undefined, i18n)).toBe(GENERIC);
  });

  it('names the metrics that cannot be computed and says to remove them when none can', () => {
    const message = exportNoDataMessage(
      noData({ unavailableMetrics: ['LATE_SUBMISSIONS', 'AI_TUTOR_USAGE'], minimumSample: 5 }),
      report('LATE_SUBMISSIONS', 'AI_TUTOR_USAGE'),
      i18n,
    );

    expect(message).toBe(
      [
        INTRO,
        'Todavía no se pueden calcular estas métricas: Entregas tardías, Uso del tutor IA.',
        'Quitalas del reporte o esperá a que estén disponibles.',
      ].join(' '),
    );
  });

  it('explains the survey rule with the minimum sample of the organization', () => {
    const message = exportNoDataMessage(
      noData({ minimumSample: 5 }),
      report('CSAT_SATISFIED_PCT'),
      i18n,
    );

    expect(message).toBe(
      [
        INTRO,
        'Las métricas de encuesta solo muestran los cursos con la encuesta cerrada y al menos 5 personas que la respondieron.',
        ADVICE,
      ].join(' '),
    );
  });

  it('explains the promotion and dropout rule, the practicals one and the activity one together', () => {
    const message = exportNoDataMessage(
      noData({ minimumSample: 8 }),
      report('PROMOTION_RATE', 'LATE_SUBMISSIONS', 'APPROVAL_RATE'),
      i18n,
    );

    expect(message).toBe(
      [
        INTRO,
        'La tasa de promoción y la de abandono solo existen para cursos archivados, con al menos 8 matrículas validadas.',
        'Las entregas tardías vienen de Prácticos: un curso sin intentos, o que todavía no se actualizó, queda vacío.',
        'No hay actividad registrada de los alumnos en el período elegido.',
        ADVICE,
      ].join(' '),
    );
  });

  it('explains the metrics that can be computed besides the ones that cannot', () => {
    const message = exportNoDataMessage(
      noData({ unavailableMetrics: ['AI_TUTOR_USAGE'], minimumSample: 5 }),
      report('AI_TUTOR_USAGE', 'DROPOUT_RATE'),
      i18n,
    );

    expect(message).toBe(
      [
        INTRO,
        'Todavía no se pueden calcular estas métricas: Uso del tutor IA.',
        'La tasa de promoción y la de abandono solo existen para cursos archivados, con al menos 5 matrículas validadas.',
        ADVICE,
      ].join(' '),
    );
  });

  it('ignores values it does not understand in the params', () => {
    const message = exportNoDataMessage(
      noData({ unavailableMetrics: ['LATE_SUBMISSIONS', 7, null], minimumSample: 'cinco' }),
      report('LATE_SUBMISSIONS'),
      i18n,
    );

    expect(message).toBe(
      [
        INTRO,
        'Todavía no se pueden calcular estas métricas: Entregas tardías.',
        'Quitalas del reporte o esperá a que estén disponibles.',
      ].join(' '),
    );
  });

  it('ignores a metric code the catalog does not have instead of naming it', () => {
    const message = exportNoDataMessage(
      noData({ unavailableMetrics: ['LATE_SUBMISSIONS', 'SOME_NEW_METRIC'], minimumSample: 5 }),
      report('LATE_SUBMISSIONS'),
      i18n,
    );

    expect(message).toBe(
      [
        INTRO,
        'Todavía no se pueden calcular estas métricas: Entregas tardías.',
        'Quitalas del reporte o esperá a que estén disponibles.',
      ].join(' '),
    );
  });

  it('names a metric once when the backend repeats it', () => {
    const message = exportNoDataMessage(
      noData({ unavailableMetrics: ['LATE_SUBMISSIONS', 'LATE_SUBMISSIONS'], minimumSample: 5 }),
      report('LATE_SUBMISSIONS'),
      i18n,
    );

    expect(message).toBe(
      [
        INTRO,
        'Todavía no se pueden calcular estas métricas: Entregas tardías.',
        'Quitalas del reporte o esperá a que estén disponibles.',
      ].join(' '),
    );
  });

  it('keeps the generic text when the report has no metric to explain, even with a minimum sample', () => {
    expect(exportNoDataMessage(noData({ minimumSample: 5 }), report(), i18n)).toBe(GENERIC);
  });

  it('keeps the generic text when the codes it was sent are all unknown and there is no minimum', () => {
    expect(
      exportNoDataMessage(
        noData({ unavailableMetrics: ['SOME_NEW_METRIC'] }),
        report('APPROVAL_RATE'),
        i18n,
      ),
    ).toBe(GENERIC);
  });
});

describe('exportNoComputableMetricsMessage', () => {
  it('names the metrics that cannot be computed instead of asking to choose one', () => {
    const message = exportNoComputableMetricsMessage(
      noMetrics({ field: 'metrics', unavailableMetrics: ['LATE_SUBMISSIONS', 'AI_TUTOR_USAGE'] }),
      i18n,
    );

    expect(message).toBe(
      [
        'No se generó el archivo: ninguna de las métricas elegidas se puede calcular todavía (Entregas tardías, Uso del tutor IA).',
        'Quitalas del reporte o esperá a que estén disponibles.',
      ].join(' '),
    );
  });

  it('keeps the text of the code when the backend names no metric', () => {
    const message = exportNoComputableMetricsMessage(noMetrics({ field: 'metrics' }), i18n);

    expect(message).toBe('Elegí al menos una métrica para el reporte.');
  });

  it('keeps the text of the code when the list holds nothing it understands', () => {
    const message = exportNoComputableMetricsMessage(
      noMetrics({ field: 'metrics', unavailableMetrics: [7, null, 'SOME_NEW_METRIC'] }),
      i18n,
    );

    expect(message).toBe('Elegí al menos una métrica para el reporte.');
  });

  it('names a metric once when the backend repeats it', () => {
    const message = exportNoComputableMetricsMessage(
      noMetrics({ field: 'metrics', unavailableMetrics: ['AI_TUTOR_USAGE', 'AI_TUTOR_USAGE'] }),
      i18n,
    );

    expect(message).toBe(
      [
        'No se generó el archivo: ninguna de las métricas elegidas se puede calcular todavía (Uso del tutor IA).',
        'Quitalas del reporte o esperá a que estén disponibles.',
      ].join(' '),
    );
  });
});
