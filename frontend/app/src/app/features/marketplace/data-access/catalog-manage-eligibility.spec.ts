import { registerLocaleData } from '@angular/common';
import localeEsAr from '@angular/common/locales/es-AR';
import { TestBed } from '@angular/core/testing';
import { beforeAll, beforeEach, describe, expect, it } from 'vitest';

import { SystemSettingsService } from '../../../core/config/system-settings';
import {
  SystemSettingsStub,
  createSystemSettingsStub,
} from '../../../core/config/system-settings/system-settings.testing';
import { RegionalFormatService } from '../../../core/format';
import { spanishI18n } from '../../../core/i18n/i18n-testing';
import { CohortRole, CourseCohortItem } from '../../courses/data-access/course-cohort.models';
import {
  CATALOG_MANAGE_BLOCK_KEYS,
  catalogManageEligibility,
  formatCohortPeriod,
} from './catalog-manage-eligibility';

function cohort(
  overrides: Partial<Pick<CourseCohortItem, 'status' | 'professorRole'>>,
): Pick<CourseCohortItem, 'status' | 'professorRole'> {
  return { status: 'ACTIVE', professorRole: CohortRole.Professor, ...overrides };
}

describe('catalogManageEligibility', () => {
  it('allows an active cohort taught by the professor', () => {
    expect(catalogManageEligibility(cohort({}))).toEqual({ canManage: true });
  });
  it('allows a draft cohort so its catalog can be prepared before it opens', () => {
    expect(catalogManageEligibility(cohort({ status: 'DRAFT' }))).toEqual({ canManage: true });
  });
  it('allows a cohort where the professor is the manager', () => {
    expect(catalogManageEligibility(cohort({ professorRole: CohortRole.Manager }))).toEqual({
      canManage: true,
    });
  });
  it('blocks an archived cohort', () => {
    expect(catalogManageEligibility(cohort({ status: 'ARCHIVED' }))).toEqual({
      canManage: false,
      reason: 'ARCHIVED',
    });
  });
  it('blocks a cohort where the professor is read-only', () => {
    expect(
      catalogManageEligibility(cohort({ professorRole: CohortRole.ReadOnlyProfessor })),
    ).toEqual({ canManage: false, reason: 'READ_ONLY' });
  });
  it('reports ARCHIVED when the cohort is both archived and read-only', () => {
    expect(
      catalogManageEligibility(
        cohort({ status: 'ARCHIVED', professorRole: CohortRole.ReadOnlyProfessor }),
      ),
    ).toEqual({ canManage: false, reason: 'ARCHIVED' });
  });
  it('exposes the label shown for each block reason', () => {
    const i18n = spanishI18n();
    expect(i18n.t(CATALOG_MANAGE_BLOCK_KEYS.ARCHIVED)).toBe('Archivado');
    expect(i18n.t(CATALOG_MANAGE_BLOCK_KEYS.READ_ONLY)).toBe('Solo lectura');
  });
});

describe('formatCohortPeriod', () => {
  let settings: SystemSettingsStub;
  let format: RegionalFormatService;

  beforeAll(() => registerLocaleData(localeEsAr, 'es-AR'));

  beforeEach(() => {
    settings = createSystemSettingsStub();
    TestBed.configureTestingModule({
      providers: [{ provide: SystemSettingsService, useValue: settings }],
    });
    format = TestBed.inject(RegionalFormatService);
  });

  it('formats yyyy-MM-dd with SYS-03 without shifting the day', () => {
    expect(formatCohortPeriod('2026-03-01', '2026-07-31', format)).toBe('01/03/2026 — 31/07/2026');
  });

  it.each(['America/Argentina/Cordoba', 'Asia/Tokyo', 'Pacific/Kiritimati'])(
    'keeps the written day of an unzoned datetime at 00:00:00 and 23:59:59 in %s',
    timeZone => {
      settings.settings.update(current => ({ ...current, timeZone }));

      expect(formatCohortPeriod('2027-03-01T00:00:00', '2027-07-31T23:59:59', format)).toBe(
        '01/03/2027 — 31/07/2027',
      );
    },
  );

  it('follows a configurable SYS-03 pattern for the day', () => {
    settings.settings.update(current => ({ ...current, dateTimeFormat: 'yyyy-MM-dd hh:mm a' }));

    expect(formatCohortPeriod('2027-03-01T00:00:00', '2027-07-31T23:59:59', format)).toBe(
      '2027-03-01 — 2027-07-31',
    );
  });

  it('shows a placeholder for a missing or malformed side', () => {
    expect(formatCohortPeriod('2026-03-01', '', format)).toBe('01/03/2026 — —');
    expect(formatCohortPeriod('soon', '2026-03-01', format)).toBe('— — 01/03/2026');
  });

  it('collapses to a single placeholder when both dates are missing', () => {
    expect(formatCohortPeriod('', '', format)).toBe('—');
  });
});
