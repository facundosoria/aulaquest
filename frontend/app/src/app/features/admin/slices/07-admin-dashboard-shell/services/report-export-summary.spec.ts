import { describe, expect, it } from 'vitest';

import { englishI18n, spanishI18n } from '../../../../../core/i18n/i18n-testing';
import { ReportConfig } from '../../../data-access/reports.models';
import { reportDefinitionSummary } from './report-export-summary';

const REPORT: ReportConfig = {
  courseId: 'CURS-2W2',
  metrics: ['APPROVAL_RATE', 'ACTIVE_STUDENTS'],
  groupBy: ['WEEK', 'RISK_LEVEL'],
  riskLevels: [],
  from: '2026-10-01',
  to: '2026-10-28',
};

describe('reportDefinitionSummary', () => {
  const es = spanishI18n();

  it('lists the metrics, the grouping and the period, in the order of the report', () => {
    expect(reportDefinitionSummary(REPORT, es)).toBe(
      'Métricas: Tasa de aprobación, Alumnos activos. Agrupado por: Semana, Nivel de riesgo. ' +
        'Período: del 01/10/2026 al 28/10/2026.',
    );
  });

  it('says the report is not grouped when it has no dimension', () => {
    expect(reportDefinitionSummary({ ...REPORT, groupBy: [] }, es)).toBe(
      'Métricas: Tasa de aprobación, Alumnos activos. Sin agrupar. ' +
        'Período: del 01/10/2026 al 28/10/2026.',
    );
  });

  it('names the risk levels between the grouping and the period only when it has some', () => {
    expect(reportDefinitionSummary({ ...REPORT, riskLevels: ['RED', 'YELLOW'] }, es)).toBe(
      'Métricas: Tasa de aprobación, Alumnos activos. Agrupado por: Semana, Nivel de riesgo. ' +
        'Niveles de riesgo: Riesgo alto, Riesgo medio. Período: del 01/10/2026 al 28/10/2026.',
    );
  });

  it('writes the same report in English, with the dates the way English writes them', () => {
    expect(reportDefinitionSummary({ ...REPORT, riskLevels: ['RED'] }, englishI18n())).toBe(
      'Metrics: Pass rate, Active students. Grouped by: Week, Risk level. ' +
        'Risk levels: High risk. Period: from 10/01/2026 to 10/28/2026.',
    );
  });

  it('keeps a date it cannot read as it came, instead of hiding it', () => {
    expect(reportDefinitionSummary({ ...REPORT, from: 'soon', to: '' }, es)).toContain(
      'Período: del soon al .',
    );
  });
});
