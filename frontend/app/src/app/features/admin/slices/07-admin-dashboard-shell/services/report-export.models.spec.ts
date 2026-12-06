import { describe, expect, it } from 'vitest';

import {
  isPlatformOnly,
  isTerminalExportStatus,
  needsDefinition,
  REPORT_EXPORT_FORMATS,
  REPORT_EXPORT_OPTIONS,
  REPORT_EXPORT_TYPES,
  ReportExportJob,
  reportExportFileName,
  reportExportFileStamp,
  reportExportLabel,
  reportExportLabelKey,
  requiresCourse,
} from './report-export.models';

function job(overrides: Partial<ReportExportJob>): ReportExportJob {
  return {
    jobId: 'job-1',
    status: 'COMPLETED',
    exportType: 'COHORT_SUMMARY',
    format: 'CSV',
    courseId: 'CURS-2W2',
    downloadUrl: null,
    expiresAt: null,
    createdAt: null,
    completedAt: null,
    errorMessage: null,
    ...overrides,
  };
}

describe('report-export.models', () => {
  it('includes every offered type and the organization report without enabling AI exports', () => {
    for (const option of REPORT_EXPORT_OPTIONS) {
      expect(REPORT_EXPORT_TYPES).toContain(option.type);
    }
    expect(REPORT_EXPORT_TYPES).toContain('ORGANIZATION_SUMMARY');
    expect(REPORT_EXPORT_TYPES).not.toContain('AI_CONSUMPTION_METRICS');
  });

  it('requires a course for the cohort, teacher panel and students at risk reports only', () => {
    expect(requiresCourse('COHORT_SUMMARY')).toBe(true);
    expect(requiresCourse('TEACHER_PANEL')).toBe(true);
    expect(requiresCourse('STUDENTS_AT_RISK')).toBe(true);
    expect(requiresCourse('DYNAMIC_METRICS')).toBe(false);
    expect(requiresCourse('PARAMETERS_AUDIT')).toBe(false);
  });

  it('marks only the parameters audit report as platform-only', () => {
    expect(isPlatformOnly('PARAMETERS_AUDIT')).toBe(true);
    expect(isPlatformOnly('COHORT_SUMMARY')).toBe(false);
    expect(isPlatformOnly('TEACHER_PANEL')).toBe(false);
    expect(isPlatformOnly('STUDENTS_AT_RISK')).toBe(false);
    expect(isPlatformOnly('DYNAMIC_METRICS')).toBe(false);
  });

  it('exports only the dynamic metrics from the definition of a report', () => {
    expect(needsDefinition('DYNAMIC_METRICS')).toBe(true);
    expect(needsDefinition('COHORT_SUMMARY')).toBe(false);
    expect(needsDefinition('TEACHER_PANEL')).toBe(false);
    expect(needsDefinition('STUDENTS_AT_RISK')).toBe(false);
    expect(needsDefinition('PARAMETERS_AUDIT')).toBe(false);
  });

  it('labels every report in Spanish', () => {
    expect(reportExportLabel('COHORT_SUMMARY')).toBe('Resumen de curso');
    expect(reportExportLabel('TEACHER_PANEL')).toBe('Panel docente');
    expect(reportExportLabel('STUDENTS_AT_RISK')).toBe('Alumnos en riesgo');
    expect(reportExportLabel('DYNAMIC_METRICS')).toBe('Métricas dinámicas');
    expect(reportExportLabel('PARAMETERS_AUDIT')).toBe('Auditoría de parámetros');
  });

  it('names the period report, which the export screen does not offer', () => {
    expect(REPORT_EXPORT_OPTIONS.map(option => option.type)).not.toContain('ORGANIZATION_SUMMARY');
    expect(reportExportLabelKey('ORGANIZATION_SUMMARY')).toBe('admin.settings.periodReport.title');
  });

  it('does not offer the AI consumption report, which the backend rejects with 501', () => {
    expect(REPORT_EXPORT_OPTIONS.map(option => option.type)).not.toContain(
      'AI_CONSUMPTION_METRICS',
    );
  });

  it('treats COMPLETED, FAILED and EXPIRED as terminal', () => {
    expect(isTerminalExportStatus('COMPLETED')).toBe(true);
    expect(isTerminalExportStatus('FAILED')).toBe(true);
    expect(isTerminalExportStatus('EXPIRED')).toBe(true);
    expect(isTerminalExportStatus('PENDING')).toBe(false);
    expect(isTerminalExportStatus('PROCESSING')).toBe(false);
  });

  it('names the file after the report and the course name, without accents or the id', () => {
    expect(reportExportFileName(job({}), 'Programación IV')).toBe(
      'resumen-de-curso-programacion-iv.csv',
    );
    expect(reportExportFileName(job({}))).toBe('resumen-de-curso-curso.csv');
    expect(reportExportFileName(job({ exportType: 'DYNAMIC_METRICS', courseId: null }))).toBe(
      'metricas-dinamicas-plataforma.csv',
    );
    expect(
      reportExportFileName(job({ exportType: 'PARAMETERS_AUDIT', courseId: null, format: 'XLSX' })),
    ).toBe('auditoria-de-parametros-plataforma.xlsx');
  });

  it('takes the file extension from the format (#299)', () => {
    expect(reportExportFileName(job({ format: 'PDF' }), 'Programación IV')).toBe(
      'resumen-de-curso-programacion-iv.pdf',
    );
    expect(reportExportFileName(job({ format: 'XLSX' }), 'Programación IV')).toBe(
      'resumen-de-curso-programacion-iv.xlsx',
    );
  });

  it('writes the date and time of the export in the PDF and Excel names, not in the CSV', () => {
    const stamp = '05-11-2026_02-07';

    expect(reportExportFileName(job({ format: 'PDF' }), 'Programación IV', stamp)).toBe(
      'resumen-de-curso-programacion-iv-05-11-2026_02-07.pdf',
    );
    expect(
      reportExportFileName(
        job({ exportType: 'PARAMETERS_AUDIT', courseId: null, format: 'XLSX' }),
        undefined,
        stamp,
      ),
    ).toBe('auditoria-de-parametros-plataforma-05-11-2026_02-07.xlsx');
    expect(reportExportFileName(job({ format: 'CSV' }), 'Programación IV', stamp)).toBe(
      'resumen-de-curso-programacion-iv.csv',
    );
    expect(reportExportFileName(job({ format: 'PDF' }), 'Programación IV', '')).toBe(
      'resumen-de-curso-programacion-iv.pdf',
    );
  });

  it('makes a date and time written with the system pattern safe for a file name', () => {
    expect(reportExportFileStamp('05/11/2026 02:07')).toBe('05-11-2026_02-07');
    expect(reportExportFileStamp('  2026-11-05 14:30 ')).toBe('2026-11-05_14-30');
    expect(reportExportFileStamp('11/05/2026 2:07 PM')).toBe('11-05-2026_2-07_PM');
    expect(reportExportFileStamp('///')).toBe('-');
    expect(reportExportFileStamp('')).toBe('');
  });

  it('offers CSV, PDF and XLSX as available formats', () => {
    expect(
      REPORT_EXPORT_FORMATS.filter(option => option.available).map(option => option.format),
    ).toEqual(['CSV', 'PDF', 'XLSX']);
    expect(REPORT_EXPORT_FORMATS.map(option => option.format)).toEqual(['CSV', 'PDF', 'XLSX']);
  });
});
