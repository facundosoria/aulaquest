import { describe, expect, it } from 'vitest';

import { CSAT_KPI_STATUSES, CsatKpi, CsatKpiStatus, csatKpiStatus } from './csat-kpi.models';

const AVAILABLE_KPI: CsatKpi = {
  courseId: 'C-101',
  distribution: { '1': 1, '2': 2, '3': 3, '4': 4, '5': 5 },
  responses: 15,
  abstentions: 1,
  satisfiedPct: 60,
  detractorPct: 20,
  insufficientSample: false,
  availableAfterCourseClose: false,
};

/** What the backend answers when no survey summary reached it: nothing to show, no flag raised. */
const EMPTY_KPI: CsatKpi = {
  courseId: null,
  distribution: {},
  responses: 0,
  abstentions: null,
  satisfiedPct: null,
  detractorPct: null,
  insufficientSample: false,
  availableAfterCourseClose: false,
};

describe('csatKpiStatus', () => {
  it.each(CSAT_KPI_STATUSES)('trusts the %s status the backend sends', status => {
    expect(csatKpiStatus({ ...EMPTY_KPI, status })).toBe(status);
  });

  it('prefers the status over the flags when both come', () => {
    expect(csatKpiStatus({ ...EMPTY_KPI, status: 'NO_DATA', insufficientSample: true })).toBe(
      'NO_DATA',
    );
    expect(csatKpiStatus({ ...EMPTY_KPI, status: 'AVAILABLE', insufficientSample: true })).toBe(
      'AVAILABLE',
    );
  });

  describe('against a status it does not know', () => {
    // The backend sends the status as free text and the case converter only renames keys.
    const unknownStatus = 'SOMETHING_NEW' as unknown as CsatKpiStatus;

    it('reads the flag instead of trusting the text', () => {
      const kpi: CsatKpi = {
        ...EMPTY_KPI,
        responses: 3,
        insufficientSample: true,
        status: unknownStatus,
      };

      expect(csatKpiStatus(kpi)).toBe('INSUFFICIENT_SAMPLE');
    });

    it('reads the values when there is no flag either', () => {
      const unknownWithoutValues: CsatKpi = {
        ...EMPTY_KPI,
        status: unknownStatus,
      };
      const unknownWithValues: CsatKpi = {
        ...AVAILABLE_KPI,
        status: unknownStatus,
      };

      expect(csatKpiStatus(unknownWithoutValues)).toBe('NO_DATA');
      expect(csatKpiStatus(unknownWithValues)).toBe('AVAILABLE');
    });
  });

  describe('against a backend that does not send the status yet', () => {
    it('reads the insufficient-sample flag', () => {
      expect(csatKpiStatus({ ...EMPTY_KPI, responses: 3, insufficientSample: true })).toBe(
        'INSUFFICIENT_SAMPLE',
      );
    });

    it('reads the available-after-close flag', () => {
      expect(csatKpiStatus({ ...EMPTY_KPI, responses: 20, availableAfterCourseClose: true })).toBe(
        'AVAILABLE_AFTER_COURSE_CLOSE',
      );
    });

    it('gives the insufficient sample priority when both flags come', () => {
      const kpi: CsatKpi = {
        ...EMPTY_KPI,
        responses: 3,
        insufficientSample: true,
        availableAfterCourseClose: true,
      };

      expect(csatKpiStatus(kpi)).toBe('INSUFFICIENT_SAMPLE');
    });

    it('takes a KPI with values and no flag as available', () => {
      expect(csatKpiStatus(AVAILABLE_KPI)).toBe('AVAILABLE');
    });

    it('takes a KPI with no values and no flag as no data, not as a sample of zeros', () => {
      expect(csatKpiStatus(EMPTY_KPI)).toBe('NO_DATA');
    });

    it('does not call it no data while there are answers, even without values or a flag', () => {
      expect(csatKpiStatus({ ...EMPTY_KPI, responses: 7 })).toBe('AVAILABLE');
    });

    it('takes a value of zero as a value, not as missing data', () => {
      expect(csatKpiStatus({ ...EMPTY_KPI, satisfiedPct: 0, detractorPct: 0 })).toBe('AVAILABLE');
    });

    it('takes a single percentage as enough to have data', () => {
      expect(csatKpiStatus({ ...EMPTY_KPI, satisfiedPct: 50 })).toBe('AVAILABLE');
      expect(csatKpiStatus({ ...EMPTY_KPI, detractorPct: 50 })).toBe('AVAILABLE');
    });
  });
});
