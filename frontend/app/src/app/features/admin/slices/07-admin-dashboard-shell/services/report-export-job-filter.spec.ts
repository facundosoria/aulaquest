import { describe, expect, it } from 'vitest';

import { ReportExportJob } from './report-export.models';
import {
  NO_JOB_FILTERS,
  ReportExportJobFilters,
  activeDateBounds,
  activeJobFilterCount,
  jobMatches,
  localDay,
  normalizeSearchText,
} from './report-export-job-filter';

function job(overrides: Partial<ReportExportJob> = {}): ReportExportJob {
  return {
    jobId: 'job-1',
    status: 'COMPLETED',
    exportType: 'DYNAMIC_METRICS',
    format: 'CSV',
    courseId: null,
    downloadUrl: null,
    expiresAt: null,
    createdAt: '2026-11-03T15:00:00Z',
    completedAt: null,
    errorMessage: null,
    ...overrides,
  };
}

const filters = (patch: Partial<ReportExportJobFilters>): ReportExportJobFilters => ({
  ...NO_JOB_FILTERS,
  ...patch,
});

const SEARCH = normalizeSearchText('Métricas dinámicas · Toda la plataforma (CSV) Listo');

describe('normalizeSearchText', () => {
  it('lowercasesAndDropsAccents', () => {
    expect(normalizeSearchText(' Métricas Dinámicas ')).toBe('metricas dinamicas');
  });
});

describe('localDay', () => {
  it('readsTheDayOfAnInstantInTheLocalZone', () => {
    const noon = new Date(2026, 10, 3, 12, 0, 0).toISOString();

    expect(localDay(noon)).toBe('2026-11-03');
  });

  it('noInstantOrAnInvalidOne_isNull', () => {
    expect(localDay(null)).toBeNull();
    expect(localDay('not a date')).toBeNull();
  });
});

describe('jobMatches', () => {
  it('noFilters_everyJobPasses', () => {
    expect(jobMatches(job(), SEARCH, NO_JOB_FILTERS)).toBe(true);
  });

  it('search_ignoresCaseAndAccentsAndReadsWhatTheListSays', () => {
    expect(jobMatches(job(), SEARCH, filters({ query: 'METRICAS' }))).toBe(true);
    expect(jobMatches(job(), SEARCH, filters({ query: 'plataforma' }))).toBe(true);
    expect(jobMatches(job(), SEARCH, filters({ query: 'auditoria' }))).toBe(false);
  });

  it('statusAndFormat_keepOnlyThatOne', () => {
    expect(jobMatches(job(), SEARCH, filters({ status: 'COMPLETED' }))).toBe(true);
    expect(jobMatches(job(), SEARCH, filters({ status: 'FAILED' }))).toBe(false);
    expect(jobMatches(job(), SEARCH, filters({ format: 'PDF' }))).toBe(false);
  });

  it('dateRange_keepsTheJobsCreatedBetweenBothDaysIncluded', () => {
    const created = job({ createdAt: new Date(2026, 10, 3, 12).toISOString() });

    expect(jobMatches(created, SEARCH, filters({ from: '2026-11-03', to: '2026-11-03' }))).toBe(
      true,
    );
    expect(jobMatches(created, SEARCH, filters({ from: '2026-11-04' }))).toBe(false);
    expect(jobMatches(created, SEARCH, filters({ to: '2026-11-02' }))).toBe(false);
    expect(jobMatches(created, SEARCH, filters({ from: '2026-11-01', to: '2026-11-30' }))).toBe(
      true,
    );
  });

  it('dateRange_dropsTheJobsWithoutACreationTime', () => {
    expect(jobMatches(job({ createdAt: null }), SEARCH, filters({ from: '2026-01-01' }))).toBe(
      false,
    );
    expect(jobMatches(job({ createdAt: null }), SEARCH, NO_JOB_FILTERS)).toBe(true);
  });
});

describe('activeJobFilterCount', () => {
  it('nothing_isZero', () => {
    expect(activeJobFilterCount(NO_JOB_FILTERS)).toBe(0);
    expect(activeDateBounds(NO_JOB_FILTERS)).toBe(0);
  });

  it('countsTheSearchTheStateTheFormatAndEachBound', () => {
    const active = filters({ query: 'a', status: 'FAILED', format: 'PDF', from: '2026-11-01' });

    expect(activeJobFilterCount(active)).toBe(4);
    expect(activeDateBounds(active)).toBe(1);
    expect(activeJobFilterCount({ ...active, to: '2026-11-30' })).toBe(5);
  });

  it('aSearchOfBlanks_doesNotCount', () => {
    expect(activeJobFilterCount(filters({ query: '  ' }))).toBe(0);
  });
});
