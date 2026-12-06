import { OverlayContainer } from '@angular/cdk/overlay';
import { ComponentFixture, TestBed } from '@angular/core/testing';
import { afterEach, describe, expect, it, vi } from 'vitest';

import { provideEnglishI18n, provideSpanishI18n } from '../../../../../../core/i18n/i18n-testing';
import { CsatKpi } from '../../data-access/csat-kpi.models';
import { KpiExportRequest } from '../../data-access/kpi-dashboard.service';
import { CourseKpiTableComponent } from './course-kpi-table.component';

const COURSE_ID = 'CURS-2W2';

const VISIBLE_KPI: CsatKpi = {
  courseId: COURSE_ID,
  distribution: { '1': 1, '2': 2, '3': 3, '4': 4, '5': 5 },
  responses: 120,
  abstentions: 15,
  satisfiedPct: 81.2,
  detractorPct: 6.4,
  insufficientSample: false,
  availableAfterCourseClose: false,
  nps: {
    score: 40,
    promotersPct: 60,
    passivesPct: 20,
    detractorsPct: 20,
    responses: 120,
    distribution: { '9': 40, '10': 32, '7': 12, '8': 12, '1': 12, '6': 12 },
  },
  participation: {
    ratePct: 80,
    eligible: 150,
    submissions: 120,
  },
};

const HIDDEN_KPI: CsatKpi = {
  courseId: 'CURS-SMALL',
  distribution: {},
  responses: 3,
  abstentions: null,
  satisfiedPct: null,
  detractorPct: null,
  insufficientSample: true,
  availableAfterCourseClose: false,
};

const OPEN_KPI: CsatKpi = {
  courseId: 'CURS-OPEN',
  distribution: {},
  responses: 25,
  abstentions: null,
  satisfiedPct: null,
  detractorPct: null,
  insufficientSample: false,
  availableAfterCourseClose: true,
};

describe('CourseKpiTableComponent', () => {
  let fixture: ComponentFixture<CourseKpiTableComponent>;

  async function setup(provider = provideSpanishI18n()): Promise<void> {
    await TestBed.configureTestingModule({
      imports: [CourseKpiTableComponent],
      providers: [provider],
    }).compileComponents();

    fixture = TestBed.createComponent(CourseKpiTableComponent);
    fixture.componentRef.setInput('courses', [VISIBLE_KPI]);
    fixture.componentRef.setInput(
      'courseNames',
      new Map([
        [COURSE_ID, 'Programación I'],
        ['CURS-SMALL', 'Análisis II'],
        ['CURS-OPEN', 'Sistemas Operativos'],
      ]),
    );
    fixture.detectChanges();
  }

  const host = (): HTMLElement => fixture.nativeElement as HTMLElement;

  const rowTrigger = (): HTMLButtonElement =>
    host().querySelector<HTMLButtonElement>('tbody button[aria-haspopup="menu"]')!;

  const menuItem = (label: string): HTMLButtonElement | undefined =>
    Array.from(
      TestBed.inject(OverlayContainer)
        .getContainerElement()
        .querySelectorAll<HTMLButtonElement>('[role="menuitem"]'),
    ).find(item => item.textContent?.trim() === label);

  afterEach(() => fixture?.destroy());

  it('renders an accessible table with caption, headers and all formatted course metrics', async () => {
    await setup();

    const caption = host().querySelector('table caption');
    const text = host().textContent ?? '';

    expect(caption?.textContent?.trim()).toBe('KPIs de satisfacción por curso');
    expect(text).toContain('Programación I');
    expect(text).toContain('81.2 %');
    expect(text).toContain('6.4 %');
    expect(text).toContain('120');
    expect(text).toContain('15');
    expect(text).toContain('40.0');
    expect(text).toContain('80.0 %');
  });

  it('shows status badges when metrics are hidden and unnamed fallback when name is missing', async () => {
    await setup();
    fixture.componentRef.setInput('courses', [
      HIDDEN_KPI,
      OPEN_KPI,
      { ...VISIBLE_KPI, courseId: 'CURS-UNNAMED' },
    ]);
    fixture.detectChanges();

    const text = host().textContent ?? '';
    expect(text).toContain('Muestra insuficiente');
    expect(text).toContain('Disponible al cierre del curso');
    expect(text).toContain('Curso sin nombre');
  });

  it('emits download with courseId and format when a format is picked from the row menu', async () => {
    await setup();
    const onDownload = vi.fn<(request: KpiExportRequest) => void>();
    fixture.componentInstance.download.subscribe(onDownload);

    rowTrigger().click();
    fixture.detectChanges();
    menuItem('CSV')?.click();
    fixture.detectChanges();

    expect(onDownload).toHaveBeenCalledWith({ courseId: COURSE_ID, format: 'CSV' });
  });

  it('ignores downloads while another download is running and marks the active row', async () => {
    await setup();
    const onDownload = vi.fn<(request: KpiExportRequest) => void>();
    fixture.componentInstance.download.subscribe(onDownload);

    fixture.componentRef.setInput('disabled', true);
    fixture.componentRef.setInput('downloadingCourseId', COURSE_ID);
    fixture.detectChanges();

    expect(host().textContent).toContain('Descargando…');

    rowTrigger().click();
    fixture.detectChanges();
    menuItem('PDF')?.click();
    fixture.detectChanges();

    expect(onDownload).not.toHaveBeenCalled();
  });

  it('translates headers in English', async () => {
    await setup(provideEnglishI18n());

    const headers = Array.from(host().querySelectorAll('thead th')).map(th =>
      th.textContent?.trim(),
    );
    expect(headers).toContain('Course');
    expect(headers).toContain('Satisfaction');
    expect(headers).toContain('Download');
  });
});
