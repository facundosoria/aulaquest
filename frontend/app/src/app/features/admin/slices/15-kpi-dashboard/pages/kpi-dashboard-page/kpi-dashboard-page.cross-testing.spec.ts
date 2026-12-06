import { Provider, signal } from '@angular/core';
import { ComponentFixture, TestBed } from '@angular/core/testing';
import { describe, expect, it, vi } from 'vitest';

import { provideEnglishI18n, provideSpanishI18n } from '../../../../../../core/i18n/i18n-testing';
import { ExportService } from '../../../../../../core/services/export.service';
import { ToastService } from '../../../../../../core/services/toast.service';
import { AdminCourseCatalogService } from '../../../../data-access/admin-course-catalog.service';
import { CourseLookupService } from '../../../../data-access/course-lookup.service';
import { SystemSettingsService } from '../../../../../../core/config/system-settings';
import { createSystemSettingsStub } from '../../../../../../core/config/system-settings/system-settings.testing';
import { CsatKpi } from '../../data-access/csat-kpi.models';
import { CsatKpiReadService } from '../../data-access/csat-kpi-read.service';
import { fakeCourseKpiPageBackend, fakeKpiRead } from '../../testing/fake-course-kpi-page.testing';
import { KpiDashboardPageComponent } from './kpi-dashboard-page.component';

/** Regression coverage: KPI endpoints have no period, so the page must not imply date filtering. */
const COURSE_KPI: CsatKpi = {
  courseId: 'C-101',
  distribution: { '1': 1, '2': 2, '3': 3, '4': 4, '5': 5 },
  responses: 15,
  abstentions: 1,
  satisfiedPct: 60,
  detractorPct: 20,
  insufficientSample: false,
  availableAfterCourseClose: false,
};

const PLATFORM_KPI: CsatKpi = { ...COURSE_KPI, courseId: null, responses: 300 };

describe('KpiDashboardPageComponent unsupported period regression', () => {
  let fixture: ComponentFixture<KpiDashboardPageComponent>;

  async function setup(i18n: Provider): Promise<void> {
    const systemSettingsStub = createSystemSettingsStub();
    await TestBed.configureTestingModule({
      imports: [KpiDashboardPageComponent],
      providers: [
        i18n,
        {
          provide: SystemSettingsService,
          useValue: systemSettingsStub,
        },
        {
          provide: CsatKpiReadService,
          useValue: {
            coursePageResource: fakeCourseKpiPageBackend(() => [COURSE_KPI]).coursePageResource,
            consolidatedResource: (): ReturnType<typeof fakeKpiRead> =>
              fakeKpiRead(() => PLATFORM_KPI),
            courseResource: (): ReturnType<typeof fakeKpiRead> => fakeKpiRead(() => COURSE_KPI),
            downloadKpisExport: vi.fn(),
          },
        },
        { provide: ExportService, useValue: { saveBlob: vi.fn() } },
        { provide: ToastService, useValue: { success: vi.fn(), error: vi.fn() } },
        {
          provide: AdminCourseCatalogService,
          useValue: {
            names: signal(new Map([['C-101', 'Programación IV']])),
            entries: signal([]),
            ensureLoaded: vi.fn(),
          },
        },
      ],
    })
      .overrideComponent(KpiDashboardPageComponent, {
        set: {
          providers: [
            {
              provide: CourseLookupService,
              useValue: {
                names: signal(new Map<string, string>()),
                request: vi.fn(),
                label: vi.fn((id: string) =>
                  id === 'C-101' ? 'Programación IV' : 'Curso sin nombre',
                ),
              },
            },
          ],
        },
      })
      .compileComponents();

    fixture = TestBed.createComponent(KpiDashboardPageComponent);
    fixture.detectChanges();
  }

  for (const [language, i18n] of [
    ['Spanish', provideSpanishI18n()],
    ['English', provideEnglishI18n()],
  ] as const) {
    it(`does not offer misleading period controls in ${language}`, async () => {
      await setup(i18n);
      const host = fixture.nativeElement as HTMLElement;
      expect(host.querySelectorAll('generic-input[type="date"]')).toHaveLength(0);
      expect(host.querySelector('#kpi-period-error')).toBeNull();
      expect(host.querySelector('app-course-picker')).not.toBeNull();
      expect(host.querySelector('app-kpi-export-menu')).not.toBeNull();
    });
  }
});
