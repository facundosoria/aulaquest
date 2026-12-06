import { signal } from '@angular/core';
import { ComponentFixture, TestBed } from '@angular/core/testing';
import { By } from '@angular/platform-browser';
import { beforeEach, describe, expect, it, vi } from 'vitest';

import { GenericInput, GenericPagination, GenericSearchField, GenericSelect } from '@2026-p4-fe/ui';

import { provideSwitchableI18n } from '../../../../../../core/i18n/i18n-testing';
import { I18nPort } from '../../../../../../core/i18n/i18n.port';
import { statusView } from '../../../../../../core/ui/status/status-tone';
import { AdminCourseCatalogService } from '../../../../data-access/admin-course-catalog.service';
import { ReportConfig } from '../../../../data-access/reports.models';
import { ReportExportJob, ReportExportRequest } from '../../services/report-export.models';
import { ReportExportPanelComponent } from './report-export-panel.component';

/** Report of the builder that the dynamic metrics export runs. */
const REPORT: ReportConfig = {
  courseId: 'CURS-2W2',
  metrics: ['APPROVAL_RATE', 'ACTIVE_STUDENTS'],
  groupBy: ['WEEK', 'RISK_LEVEL'],
  riskLevels: [],
  from: '2026-10-01',
  to: '2026-10-28',
};

function job(overrides: Partial<ReportExportJob> = {}): ReportExportJob {
  return {
    jobId: 'job-1',
    status: 'COMPLETED',
    exportType: 'COHORT_SUMMARY',
    format: 'CSV',
    courseId: 'CURS-2W2',
    downloadUrl: null,
    expiresAt: '2026-10-05T18:30:00Z',
    createdAt: null,
    completedAt: null,
    errorMessage: null,
    ...overrides,
  };
}

describe('ReportExportPanelComponent', () => {
  let fixture: ComponentFixture<ReportExportPanelComponent>;
  let component: ReportExportPanelComponent;
  let requested: ReturnType<typeof vi.fn<(request: ReportExportRequest) => void>>;
  let downloaded: ReturnType<typeof vi.fn<(job: ReportExportJob) => void>>;

  beforeEach(async () => {
    await TestBed.configureTestingModule({
      imports: [ReportExportPanelComponent],
      providers: [
        provideSwitchableI18n(),
        {
          provide: AdminCourseCatalogService,
          useValue: {
            entries: signal([
              {
                id: 'CURS-2W2',
                name: 'Programación IV',
                status: 'ACTIVE',
                startDate: '2026-03-02',
                endDate: '2026-07-10',
              },
            ]),
            ensureLoaded: vi.fn(),
          },
        },
      ],
    }).compileComponents();

    fixture = TestBed.createComponent(ReportExportPanelComponent);
    component = fixture.componentInstance;
    requested = vi.fn<(request: ReportExportRequest) => void>();
    downloaded = vi.fn<(job: ReportExportJob) => void>();
    component.exportRequested.subscribe(request => requested(request));
    component.downloadRequested.subscribe(job => downloaded(job));
    fixture.detectChanges();
  });

  function host(): HTMLElement {
    return fixture.nativeElement as HTMLElement;
  }

  function select(): HTMLSelectElement {
    return host().querySelector('select')!;
  }

  function courseInput(): HTMLInputElement {
    return host().querySelector('app-course-picker input')!;
  }

  function button(label: string): HTMLButtonElement | undefined {
    return Array.from(host().querySelectorAll<HTMLButtonElement>('generic-button button')).find(b =>
      (b.textContent ?? '').includes(label),
    );
  }

  function chooseReport(value: string): void {
    select().value = value;
    select().dispatchEvent(new Event('change'));
    fixture.detectChanges();
  }

  /** Opens the list of courses and picks one by the name it shows. */
  function pickCourse(name: string): void {
    courseInput().click();
    fixture.detectChanges();
    Array.from(host().querySelectorAll<HTMLElement>('[role="option"]'))
      .find(option => option.textContent?.trim() === name)!
      .click();
    fixture.detectChanges();
  }

  function submitForm(): void {
    host().querySelector('form')?.dispatchEvent(new Event('submit'));
    fixture.detectChanges();
  }

  it('offers the five available reports in Spanish, without the AI consumption one', () => {
    const labels = Array.from(select().options).map(option => option.textContent?.trim());

    expect(labels).toEqual([
      'Resumen de curso',
      'Panel docente',
      'Alumnos en riesgo',
      'Métricas dinámicas',
      'Auditoría de parámetros',
    ]);
  });

  it('picks the course from the list of courses, never typing an identifier', () => {
    expect(host().querySelector('app-course-picker')).not.toBeNull();
    expect(host().textContent).not.toContain('CURS-2W2');
  });

  it('requests a per-course report with the picked course', () => {
    chooseReport('TEACHER_PANEL');
    pickCourse('Programación IV');

    submitForm();

    expect(requested).toHaveBeenCalledWith({
      exportType: 'TEACHER_PANEL',
      format: 'CSV',
      courseId: 'CURS-2W2',
    });
  });

  it('requires a course for the students at risk report and sends it when picked', () => {
    chooseReport('STUDENTS_AT_RISK');

    expect(courseInput().getAttribute('aria-required')).toBe('true');
    submitForm();
    expect(requested).not.toHaveBeenCalled();
    expect(host().textContent).toContain('El curso es obligatorio para este reporte.');

    pickCourse('Programación IV');
    submitForm();

    expect(requested).toHaveBeenCalledWith({
      exportType: 'STUDENTS_AT_RISK',
      format: 'CSV',
      courseId: 'CURS-2W2',
    });
  });

  it('does not request a per-course report without a course and says why', () => {
    submitForm();

    expect(requested).not.toHaveBeenCalled();
    expect(host().textContent).toContain('El curso es obligatorio para este reporte.');
    expect(courseInput().getAttribute('aria-invalid')).toBe('true');
  });

  it('clears the course error as soon as the admin picks a course', () => {
    submitForm();
    pickCourse('Programación IV');

    expect(host().textContent).not.toContain('El curso es obligatorio');
  });

  it('marks the course as required for a per-course report', () => {
    expect(courseInput().getAttribute('aria-required')).toBe('true');
    expect(courseInput().value).toBe('');
  });

  describe('dynamic metrics: the export runs the report on display', () => {
    function setReport(report: ReportConfig | null): void {
      fixture.componentRef.setInput('definition', report);
      fixture.detectChanges();
    }

    function note(): string {
      return host().querySelector('.dynamic-note')?.textContent ?? '';
    }

    it('does not ask for the course: it shows the one of the report, locked, and says why', () => {
      setReport(REPORT);

      chooseReport('DYNAMIC_METRICS');

      expect(courseInput().value).toBe('Programación IV');
      expect(courseInput().disabled).toBe(true);
      expect(courseInput().getAttribute('aria-required')).toBeNull();
      expect(host().querySelector('app-course-picker .field-hint')?.textContent).toContain(
        'El curso sale del reporte que generaste.',
      );
    });

    it('shows a report of the whole platform as the whole platform', () => {
      setReport({ ...REPORT, courseId: null });

      chooseReport('DYNAMIC_METRICS');

      expect(courseInput().value).toBe('Todos los cursos');
      expect(courseInput().disabled).toBe(true);
    });

    it('sends the report on display as config, with no course beside it', () => {
      setReport(REPORT);
      chooseReport('DYNAMIC_METRICS');

      submitForm();

      expect(requested).toHaveBeenCalledTimes(1);
      expect(requested).toHaveBeenCalledWith({
        exportType: 'DYNAMIC_METRICS',
        format: 'CSV',
        config: REPORT,
      });
      expect(requested.mock.calls[0][0]).not.toHaveProperty('courseId');
    });

    it('ignores a course picked for another report and keeps the one of the report', () => {
      setReport({ ...REPORT, courseId: null });
      pickCourse('Programación IV');
      chooseReport('DYNAMIC_METRICS');

      submitForm();

      expect(requested).toHaveBeenCalledWith({
        exportType: 'DYNAMIC_METRICS',
        format: 'CSV',
        config: { ...REPORT, courseId: null },
      });
      expect(requested.mock.calls[0][0]).not.toHaveProperty('courseId');
    });

    it('says which report the file comes from: metrics, grouping and period', () => {
      setReport(REPORT);

      chooseReport('DYNAMIC_METRICS');

      expect(note()).toContain('Se exporta el reporte que generaste');
      expect(note()).toContain(
        'Métricas: Tasa de aprobación, Alumnos activos. Agrupado por: Semana, Nivel de riesgo. ' +
          'Período: del 01/10/2026 al 28/10/2026.',
      );
      expect(note()).not.toContain('Niveles de riesgo');
    });

    it('names the risk levels only when the report is limited to some of them', () => {
      setReport({ ...REPORT, riskLevels: ['RED', 'YELLOW'] });

      chooseReport('DYNAMIC_METRICS');

      expect(note()).toContain('Niveles de riesgo: Riesgo alto, Riesgo medio.');
    });

    it('says so when the report is not grouped', () => {
      setReport({ ...REPORT, groupBy: [] });

      chooseReport('DYNAMIC_METRICS');

      expect(note()).toContain('Sin agrupar.');
      expect(note()).not.toContain('Agrupado por');
    });

    it('cannot be requested without a report: the button is off and the notice says what to do', () => {
      chooseReport('DYNAMIC_METRICS');

      expect(button('Generar CSV')?.disabled).toBe(true);
      expect(note()).toContain('Primero generá un reporte');
      expect(note()).toContain('Constructor dinámico');
      submitForm();

      expect(requested).not.toHaveBeenCalled();
    });

    it('leaves the course field out without a report, instead of an empty locked one', () => {
      chooseReport('DYNAMIC_METRICS');

      expect(host().querySelector('app-course-picker')).toBeNull();
      expect(host().querySelector('app-course-picker .field-hint')).toBeNull();
    });

    it('turns the button on as soon as the host hands over a report', () => {
      chooseReport('DYNAMIC_METRICS');
      expect(button('Generar CSV')?.disabled).toBe(true);

      setReport(REPORT);

      expect(button('Generar CSV')?.disabled).toBe(false);
      expect(note()).not.toContain('Primero generá un reporte');
      expect(courseInput().value).toBe('Programación IV');
    });

    describe('announcement of the report to export', () => {
      function region(): HTMLElement {
        return host().querySelector<HTMLElement>('.dynamic-note')!;
      }

      it('keeps one live region in the page, so the change of report is announced', () => {
        const before = region();
        expect(before.getAttribute('role')).toBe('status');
        expect(before.textContent?.trim()).toBe('');

        chooseReport('DYNAMIC_METRICS');
        setReport(REPORT);

        expect(region()).toBe(before);
        expect(region().textContent).toContain('Se exporta el reporte que generaste');
      });

      it('announces through the region only: its callouts are not live regions themselves', () => {
        chooseReport('DYNAMIC_METRICS');
        expect(region().querySelector('[role="status"], [role="alert"], [aria-live]')).toBeNull();

        setReport(REPORT);

        expect(region().querySelector('[role="status"], [role="alert"], [aria-live]')).toBeNull();
      });

      it('points the button that is off at the reason, and only while it is off', () => {
        chooseReport('DYNAMIC_METRICS');

        const generate = button('Generar CSV')!;
        expect(generate.disabled).toBe(true);
        expect(generate.getAttribute('aria-describedby')).toBe(region().id);
        expect(region().id).not.toBe('');
        expect(region().textContent).toContain('Primero generá un reporte');

        setReport(REPORT);

        expect(button('Generar CSV')!.hasAttribute('aria-describedby')).toBe(false);
      });

      it('has no description on the button for the other reports', () => {
        chooseReport('TEACHER_PANEL');

        expect(button('Generar CSV')!.hasAttribute('aria-describedby')).toBe(false);
        expect(region().textContent?.trim()).toBe('');
      });
    });

    it('goes back to asking for the course when the admin picks another report', () => {
      setReport(REPORT);
      chooseReport('DYNAMIC_METRICS');

      chooseReport('TEACHER_PANEL');

      expect(note()).toBe('');
      expect(courseInput().disabled).toBe(false);
      expect(courseInput().getAttribute('aria-required')).toBe('true');
    });

    it('leaves the other reports as they were, with a report on display', () => {
      setReport(REPORT);
      chooseReport('TEACHER_PANEL');
      pickCourse('Programación IV');

      submitForm();

      expect(requested).toHaveBeenCalledWith({
        exportType: 'TEACHER_PANEL',
        format: 'CSV',
        courseId: 'CURS-2W2',
      });
      expect(requested.mock.calls[0][0]).not.toHaveProperty('config');
    });

    it('words the notice and the dates in the language of the admin', async () => {
      const i18n = TestBed.inject(I18nPort);
      await i18n.setLang('en');
      // The test port answers `has` from the Spanish dictionary: ask the active one, as the app does.
      vi.spyOn(i18n, 'has').mockImplementation(key => i18n.t(key) !== key);
      setReport({ ...REPORT, riskLevels: ['RED'] });

      chooseReport('DYNAMIC_METRICS');

      expect(note()).toContain('The report you generated is exported');
      expect(note()).toContain(
        'Metrics: Pass rate, Active students. Grouped by: Week, Risk level. ' +
          'Risk levels: High risk. Period: from 10/01/2026 to 10/28/2026.',
      );
    });

    it('tells what to narrow when a dynamic metrics export fails, and only then', () => {
      fixture.componentRef.setInput('jobs', [
        job({ jobId: 'a', status: 'FAILED', exportType: 'DYNAMIC_METRICS', errorMessage: 'sql' }),
        job({ jobId: 'b', status: 'FAILED' }),
      ]);
      fixture.detectChanges();

      const details = Array.from(host().querySelectorAll('li.job .job-error')).map(detail =>
        detail.textContent?.trim(),
      );
      expect(details).toEqual([
        'La exportación del reporte no pudo completarse. Si abarca muchos datos, probá con un período más corto o con un solo curso y pedila de nuevo.',
        'La exportación del reporte no pudo completarse. Por favor, solicitá una nueva descarga.',
      ]);
      expect(host().textContent).not.toContain('sql');
    });

    it('tells what to narrow in English too', async () => {
      await TestBed.inject(I18nPort).setLang('en');
      fixture.componentRef.setInput('jobs', [
        job({ status: 'FAILED', exportType: 'DYNAMIC_METRICS' }),
      ]);
      fixture.detectChanges();

      expect(host().querySelector('li.job .job-error')?.textContent).toContain(
        'If it covers a lot of data, try a shorter period or a single course',
      );
    });
  });

  it('locks the course picker to the whole platform for the parameters audit report and restores the picked course when switching back', () => {
    pickCourse('Programación IV');
    chooseReport('PARAMETERS_AUDIT');

    expect(courseInput().value).toBe('Toda la plataforma');
    expect(courseInput().disabled).toBe(true);
    const hint = host().querySelector('app-course-picker .field-hint');
    expect(hint?.textContent).toContain('Este reporte abarca toda la plataforma.');
    expect(courseInput().getAttribute('aria-describedby')).toBe(hint?.id);
    expect(courseInput().parentElement?.getAttribute('title')).toBeNull();
    submitForm();

    expect(requested).toHaveBeenCalledWith({ exportType: 'PARAMETERS_AUDIT', format: 'CSV' });

    chooseReport('COHORT_SUMMARY');

    expect(courseInput().disabled).toBe(false);
    expect(courseInput().value).toBe('Programación IV');
  });

  it('disables the button and ignores the form while a request is being sent', () => {
    fixture.componentRef.setInput('submitting', true);
    fixture.detectChanges();
    pickCourse('Programación IV');

    submitForm();

    expect(button('Generando…')?.disabled).toBe(true);
    expect(requested).not.toHaveBeenCalled();
  });

  it('lists each job with its report, course, format and status', () => {
    fixture.componentRef.setInput('jobs', [
      job({ jobId: 'a', status: 'PENDING', format: 'PDF', errorMessage: 'sql secret' }),
      job({
        jobId: 'b',
        status: 'PROCESSING',
        exportType: 'TEACHER_PANEL',
        format: 'XLSX',
        errorMessage: 'worker secret',
      }),
      job({
        jobId: 'c',
        status: 'FAILED',
        errorMessage: 'Export failed: database password leaked',
      }),
      job({ jobId: 'd', status: 'EXPIRED', exportType: 'DYNAMIC_METRICS', courseId: null }),
    ]);
    fixture.detectChanges();

    const text = host().textContent ?? '';
    expect(host().querySelectorAll('li.job').length).toBe(4);
    expect(text).toContain('Pendiente');
    expect(text).toContain('Procesando');
    expect(text).toContain('Falló');
    expect(text).toContain(
      'La exportación del reporte no pudo completarse. Por favor, solicitá una nueva descarga.',
    );
    expect(text).not.toContain('sql secret');
    expect(text).not.toContain('worker secret');
    expect(text).not.toContain('database password leaked');
    expect(text).not.toContain('Export failed');
    expect(text).toContain('Vencido');
    expect(text).toContain('Métricas dinámicas · Toda la plataforma (CSV)');
    expect(text).toContain('Panel docente · Curso sin nombre (XLSX)');
    expect(button('Descargar')).toBeUndefined();
  });

  it('does not show a pending job detail supplied by the worker', () => {
    fixture.componentRef.setInput('jobs', [
      job({
        status: 'PENDING',
        errorMessage: 'worker detail: sql secret',
      }),
    ]);
    fixture.detectChanges();

    const detail = host().querySelector('li.job .job-detail');
    expect(detail?.textContent?.trim()).toBe('');
    expect(host().textContent).not.toContain('sql secret');
    expect(detail?.classList.contains('job-error')).toBe(false);
    expect(host().querySelector('li.job .job-error')).toBeNull();
  });

  it('keeps the failed detail of a failed job in the error style', () => {
    fixture.componentRef.setInput('jobs', [
      job({ status: 'FAILED', errorMessage: 'SQL statement failed: password=secret' }),
    ]);
    fixture.detectChanges();

    expect(host().querySelector('li.job .job-error')?.textContent).toContain(
      'La exportación del reporte no pudo completarse. Por favor, solicitá una nueva descarga.',
    );
    expect(host().textContent).not.toContain('password=secret');
  });

  it('shows the failed detail in English without exposing the worker message', async () => {
    await TestBed.inject(I18nPort).setLang('en');
    fixture.componentRef.setInput('jobs', [
      job({ status: 'FAILED', errorMessage: 'worker detail: secret' }),
    ]);
    fixture.detectChanges();

    expect(host().querySelector('li.job .job-error')?.textContent).toContain(
      'The report export could not be completed. Please request a new download.',
    );
    expect(host().textContent).not.toContain('worker detail: secret');
  });

  it('renders every status as a small badge from the shared status map, with its icon', () => {
    fixture.componentRef.setInput('jobs', [
      job({ jobId: 'a', status: 'PENDING' }),
      job({ jobId: 'b', status: 'PROCESSING' }),
      job({ jobId: 'c', status: 'COMPLETED' }),
      job({ jobId: 'd', status: 'FAILED' }),
      job({ jobId: 'e', status: 'EXPIRED' }),
    ]);
    fixture.detectChanges();

    const chips = Array.from(
      host().querySelectorAll<HTMLElement>('li.job generic-badge .tpi-badge'),
    );
    expect(
      chips.map(chip => [
        Array.from(chip.classList).sort().join(' '),
        chip.querySelector('generic-icon') !== null,
      ]),
    ).toEqual([
      ['tpi-badge tpi-badge-outline tpi-sm', false],
      ['tpi-badge tpi-badge-primary tpi-sm', true],
      ['tpi-badge tpi-badge-success tpi-sm', true],
      ['tpi-badge tpi-badge-danger tpi-sm', true],
      ['tpi-badge tpi-badge-outline tpi-sm', false],
    ]);
    const texts = chips.map(chip => chip.textContent ?? '');
    expect(texts[0]).toContain('Pendiente');
    expect(texts[1]).toContain('Procesando');
    expect(texts[2]).toContain('Listo');
    expect(texts[3]).toContain('Falló');
    expect(texts[4]).toContain('Vencido');
    expect(component.badgeFor(job({ status: 'PENDING' }))).toBe(statusView('idle'));
    expect(component.badgeFor(job({ status: 'PROCESSING' }))).toBe(statusView('running'));
    expect(component.badgeFor(job({ status: 'COMPLETED' }))).toBe(statusView('done'));
    expect(component.badgeFor(job({ status: 'FAILED' }))).toBe(statusView('failed'));
    expect(component.badgeFor(job({ status: 'EXPIRED' }))).toBe(statusView('idle'));
  });

  it('titles the panel with a level 2 heading', () => {
    // GenericTitle renders a div with role="heading", not a native h2.
    const heading = host().querySelector('.panel-title [role="heading"]');
    expect(heading?.getAttribute('aria-level')).toBe('2');
    expect(host().querySelector('[role="heading"][aria-level="3"]')).toBeNull();
  });

  it('gives the failed detail no live role, because the error toast announces it', () => {
    fixture.componentRef.setInput('jobs', [job({ status: 'FAILED' })]);
    fixture.detectChanges();

    const detail = host().querySelector('li.job .job-error');
    expect(detail?.textContent).toContain(
      'La exportación del reporte no pudo completarse. Por favor, solicitá una nueva descarga.',
    );
    expect(detail?.getAttribute('role')).toBeNull();
    expect(host().querySelector('li.job [role="status"]')).toBeNull();
  });

  it('keeps an empty live region but suppresses a later raw worker message', () => {
    fixture.componentRef.setInput('jobs', [job({ status: 'PENDING' })]);
    fixture.detectChanges();

    const note = host().querySelector('li.job [role="status"]');
    expect(note).not.toBeNull();
    expect(note?.textContent?.trim()).toBe('');

    fixture.componentRef.setInput('jobs', [
      job({ status: 'PENDING', errorMessage: 'worker detail: secret' }),
    ]);
    fixture.detectChanges();

    expect(host().querySelector('li.job [role="status"]')).toBe(note);
    expect(note?.textContent?.trim()).toBe('');
    expect(host().textContent).not.toContain('worker detail: secret');
  });

  it('announces trusted expiry and tracking-timeout copy without rendering worker details', async () => {
    fixture.componentRef.setInput('jobs', [
      job({ jobId: 'expired', status: 'EXPIRED', errorMessage: 'worker detail: private' }),
      job({ jobId: 'timeout', status: 'PROCESSING', errorMessage: 'worker detail: sql secret' }),
    ]);
    fixture.componentRef.setInput('jobNotices', new Map([['timeout', 'stillRunning']]));
    fixture.detectChanges();

    const notes = Array.from(host().querySelectorAll('li.job [role="status"]'));
    expect(notes.map(note => note.textContent?.trim())).toEqual([
      'El enlace de descarga venció. Volvé a generar el archivo.',
      'El export sigue en proceso. Volvé a generarlo en unos minutos.',
    ]);
    expect(host().textContent).not.toContain('worker detail: private');
    expect(host().textContent).not.toContain('sql secret');

    await TestBed.inject(I18nPort).setLang('en');
    fixture.detectChanges();

    expect(notes.map(note => note.textContent?.trim())).toEqual([
      'The download link has expired. Generate the file again.',
      'The export is still running. Generate it again in a few minutes.',
    ]);
  });

  it('names each download button with its report and course, never with the course id', () => {
    fixture.componentRef.setInput('courseNames', new Map([['CURS-2W2', 'Programación IV']]));
    fixture.componentRef.setInput('jobs', [job()]);
    fixture.detectChanges();

    const label = host().querySelector('li.job generic-button button')?.getAttribute('aria-label');
    expect(label).toBe('Descargar Resumen de curso · Programación IV (CSV)');
    expect(label).not.toContain('CURS-2W2');
    expect(host().querySelector('li.job generic-button')?.hasAttribute('aria-label')).toBe(false);
  });

  it('names the course of each job, never shows its identifier', () => {
    fixture.componentRef.setInput('courseNames', new Map([['CURS-2W2', 'Programación IV']]));
    fixture.componentRef.setInput('jobs', [
      job({ jobId: 'a' }),
      job({ jobId: 'b', courseId: 'X' }),
    ]);
    fixture.detectChanges();

    const text = host().querySelector('ul.jobs')?.textContent ?? '';
    expect(text).toContain('Resumen de curso · Programación IV (CSV)');
    expect(text).toContain('Resumen de curso · Curso sin nombre (CSV)');
    expect(text).not.toContain('CURS-2W2');
  });

  it('offers the download of a completed job with its expiry', () => {
    fixture.componentRef.setInput('jobs', [job()]);
    fixture.detectChanges();

    expect(host().textContent).toContain('Listo');
    expect(host().textContent).toContain('Disponible hasta el 05/10/2026 15:30');
    button('Descargar')?.click();

    expect(downloaded).toHaveBeenCalledWith(job());
  });

  it('blocks the downloads while one is running', () => {
    fixture.componentRef.setInput('jobs', [job(), job({ jobId: 'job-2' })]);
    fixture.componentRef.setInput('downloadingJobId', 'job-1');
    fixture.detectChanges();

    expect(host().textContent).toContain('Descargando…');
    component.download(job({ jobId: 'job-2' }));

    expect(downloaded).not.toHaveBeenCalled();
  });

  it('shows the error it receives', () => {
    fixture.componentRef.setInput('error', 'No tenés acceso a los reportes de ese curso.');
    fixture.detectChanges();

    expect(host().textContent).toContain('No tenés acceso a los reportes de ese curso.');
  });

  describe('format, busy button and ready notice (#299)', () => {
    function readyNotice(): HTMLElement | null {
      return host().querySelector('.ready-notice');
    }

    // The report select comes first in the form, the format select second.
    function formatSelect(): HTMLSelectElement {
      return host().querySelectorAll<HTMLSelectElement>('form select')[1];
    }

    function chooseFormat(value: string): void {
      formatSelect().value = value;
      formatSelect().dispatchEvent(new Event('change'));
      fixture.detectChanges();
    }

    it('offers CSV, PDF and XLSX in the format dropdown and updates the submit button', () => {
      const values = Array.from(formatSelect().options).map(option => option.value);
      expect(values).toEqual(['CSV', 'PDF', 'XLSX']);
      expect(host().querySelector('input[type="radio"]')).toBeNull();
      expect(button('Generar CSV')).toBeDefined();

      chooseFormat('PDF');
      expect(button('Generar PDF')).toBeDefined();

      chooseFormat('XLSX');
      expect(button('Generar XLSX')).toBeDefined();

      fixture.componentRef.setInput('definition', REPORT);
      chooseReport('DYNAMIC_METRICS');
      submitForm();

      expect(requested).toHaveBeenCalledWith({
        exportType: 'DYNAMIC_METRICS',
        format: 'XLSX',
        config: REPORT,
      });
    });

    it('only disables the button and changes its label while the request is being sent', () => {
      fixture.componentRef.setInput('submitting', true);
      fixture.detectChanges();

      const submit = button('Generando…');
      expect(submit?.disabled).toBe(true);
    });

    it('keeps the button enabled while nothing is being sent', () => {
      expect(button('Generar CSV')?.disabled).toBe(false);
    });

    it('shows the ready notice as a visible callout that is not a live region', () => {
      fixture.componentRef.setInput('readyJob', job());
      fixture.detectChanges();

      const notice = readyNotice();
      const callout = notice?.querySelector('generic-callout');
      expect(callout).not.toBeNull();
      expect(notice?.getAttribute('role')).toBeNull();
      expect(notice?.getAttribute('aria-live')).toBeNull();
      expect(callout?.getAttribute('role')).toBeNull();
      expect(notice?.querySelector('[role="status"], [role="alert"], [aria-live]')).toBeNull();
    });

    it('offers the download of the ready notice as the primary action', () => {
      fixture.componentRef.setInput('readyJob', job());
      fixture.detectChanges();

      const download = button('Descargar ahora');
      expect(download?.className).toContain('primary');
      expect(download?.className).not.toContain('success');
    });

    it('shows the ready export with its report, course, format and expiry (not announced by the notice)', () => {
      fixture.componentRef.setInput('courseNames', new Map([['CURS-2W2', 'Programación IV']]));
      fixture.componentRef.setInput('readyJob', job());
      fixture.detectChanges();

      const notice = readyNotice();
      expect(notice?.getAttribute('role')).toBeNull();
      expect(notice?.textContent).toContain('Tu archivo está listo');
      expect(notice?.textContent).toContain('Resumen de curso · Programación IV (CSV)');
      expect(notice?.textContent).not.toContain('CURS-2W2');
      expect(notice?.textContent).toContain('disponible hasta el 05/10/2026 15:30');
    });

    it('downloads the ready export from the link of the notice', () => {
      fixture.componentRef.setInput('readyJob', job());
      fixture.detectChanges();

      button('Descargar ahora')?.click();

      expect(downloaded).toHaveBeenCalledWith(job());
    });

    it('puts the ghost close before the primary download in the ready notice', () => {
      fixture.componentRef.setInput('readyJob', job());
      fixture.detectChanges();

      const buttons = Array.from(
        readyNotice()?.querySelectorAll<HTMLElement>('.ready-actions generic-button') ?? [],
      );

      expect(buttons.map(item => item.textContent?.trim())).toEqual([
        'Cerrar aviso',
        'Descargar ahora',
      ]);
      expect(buttons[0].querySelector('button')?.classList.contains('tpi-btn-ghost')).toBe(true);
      expect(buttons[1].querySelector('button')?.classList.contains('tpi-btn-primary')).toBe(true);
    });

    it('lets the admin close the notice', () => {
      let dismissed = 0;
      component.readyDismissed.subscribe(() => dismissed++);
      fixture.componentRef.setInput('readyJob', job());
      fixture.detectChanges();

      button('Cerrar aviso')?.click();

      expect(dismissed).toBe(1);
    });

    it('keeps the notice container in the DOM while no export is ready, without a callout', () => {
      const notice = readyNotice();

      expect(notice).not.toBeNull();
      expect(notice?.getAttribute('role')).toBeNull();
      expect(notice?.querySelector('generic-callout')).toBeNull();
    });

    it('fills the same container when an export becomes ready', () => {
      const before = readyNotice();
      fixture.componentRef.setInput('readyJob', job());
      fixture.detectChanges();

      expect(readyNotice()).toBe(before);
      expect(readyNotice()?.querySelector('generic-callout')).not.toBeNull();
    });

    it('names the download of the notice with its report and course', () => {
      fixture.componentRef.setInput('courseNames', new Map([['CURS-2W2', 'Programación IV']]));
      fixture.componentRef.setInput('readyJob', job());
      fixture.detectChanges();

      const label = button('Descargar ahora')?.getAttribute('aria-label');
      expect(label).toBe('Descargar ahora Resumen de curso · Programación IV (CSV)');
      expect(label).not.toContain('CURS-2W2');
    });
  });

  describe('focus', () => {
    it('moves focus to the course picker when a required course is missing', () => {
      button('Generar CSV')?.focus();

      submitForm();

      expect(document.activeElement).toBe(courseInput());
    });

    it('moves focus to the submit button when the ready notice is dismissed', () => {
      fixture.componentRef.setInput('readyJob', job());
      fixture.detectChanges();
      button('Cerrar aviso')?.focus();

      button('Cerrar aviso')?.click();
      fixture.componentRef.setInput('readyJob', null);
      fixture.detectChanges();

      expect(document.activeElement).toBe(button('Generar CSV'));
    });

    it('moves focus to the submit button when the download of the notice is requested', () => {
      fixture.componentRef.setInput('readyJob', job());
      fixture.detectChanges();
      button('Descargar ahora')?.focus();

      button('Descargar ahora')?.click();
      fixture.componentRef.setInput('readyJob', null);
      fixture.detectChanges();

      expect(downloaded).toHaveBeenCalledWith(job());
      expect(document.activeElement).toBe(button('Generar CSV'));
    });
  });

  describe('search and filters of the list of exports', () => {
    const day = (dayOfMonth: number): string => new Date(2026, 10, dayOfMonth, 12).toISOString();

    const sessionJobs = (): ReportExportJob[] => [
      job({ jobId: 'a', exportType: 'COHORT_SUMMARY', format: 'CSV', createdAt: day(3) }),
      job({
        jobId: 'b',
        exportType: 'TEACHER_PANEL',
        format: 'PDF',
        status: 'FAILED',
        createdAt: day(4),
      }),
      job({
        jobId: 'c',
        exportType: 'DYNAMIC_METRICS',
        format: 'XLSX',
        status: 'PROCESSING',
        courseId: null,
        createdAt: day(5),
      }),
    ];

    const withJobs = (list: ReportExportJob[]): void => {
      fixture.componentRef.setInput('jobs', list);
      fixture.detectChanges();
    };

    const shown = (): string[] => component.pageJobs().map(candidate => candidate.jobId);

    const bar = (): HTMLElement => host().querySelector('app-list-filter-bar')!;

    const type = (value: string): void => {
      fixture.debugElement
        .query(By.directive(GenericSearchField))
        .triggerEventHandler('valueChange', value);
      fixture.detectChanges();
    };

    /** The select of the filter bar with that label (the form above has its own "Formato"). */
    const pick = (label: string, value: string): void => {
      fixture.debugElement
        .query(By.css('app-list-filter-bar'))
        .queryAll(By.directive(GenericSelect))
        .find(debug => (debug.componentInstance as GenericSelect).label() === label)
        ?.triggerEventHandler('valueChange', value);
      fixture.detectChanges();
    };

    const setDate = (label: string, value: string): void => {
      fixture.debugElement
        .queryAll(By.directive(GenericInput))
        .find(debug => (debug.componentInstance as GenericInput).label() === label)
        ?.triggerEventHandler('valueChange', value);
      fixture.detectChanges();
    };

    it('has no bar while there are no exports', () => {
      expect(host().querySelector('app-list-filter-bar')).toBeNull();
    });

    it('shows the bar with the count of the exports', () => {
      withJobs(sessionJobs());

      expect(bar()).not.toBeNull();
      expect(bar().textContent).toContain('3 resultados');
    });

    it('searches by what the list says, ignoring case and accents', () => {
      withJobs(sessionJobs());

      type('PANEL DOCENTE');
      expect(shown()).toEqual(['b']);

      type('toda la plataforma');
      expect(shown()).toEqual(['c']);

      type('metricas');
      expect(shown()).toEqual(['c']);
    });

    it('filters by state and by format', () => {
      withJobs(sessionJobs());

      pick('Estado', 'FAILED');
      expect(shown()).toEqual(['b']);

      pick('Estado', '');
      pick('Formato', 'XLSX');
      expect(shown()).toEqual(['c']);
    });

    it('filters by the day the export was created, both ends included', () => {
      withJobs(sessionJobs());
      const dateInput = (label: string): GenericInput =>
        fixture.debugElement
          .queryAll(By.directive(GenericInput))
          .map(debug => debug.componentInstance as GenericInput)
          .find(input => input.label() === label)!;

      expect(dateInput('Creado desde').max()).toBeUndefined();
      expect(dateInput('Creado hasta').min()).toBeUndefined();

      setDate('Creado desde', '2026-11-04');
      expect(shown()).toEqual(['b', 'c']);
      expect(dateInput('Creado hasta').min()).toBe('2026-11-04');

      setDate('Creado hasta', '2026-11-04');
      expect(shown()).toEqual(['b']);
      expect(dateInput('Creado desde').max()).toBe('2026-11-04');
    });

    it('counts the filters, clears them and brings every export back', () => {
      withJobs(sessionJobs());
      type('panel');
      pick('Estado', 'FAILED');
      expect(bar().textContent).toContain('Limpiar filtros (2)');

      bar().querySelector<HTMLButtonElement>('.clear button')!.click();
      fixture.detectChanges();

      expect(shown()).toEqual(['a', 'b', 'c']);
      expect(bar().textContent).not.toContain('Limpiar filtros (');
    });

    it('says so, with a way out, when nothing matches', () => {
      withJobs(sessionJobs());

      type('zzz');

      expect(host().textContent).toContain('No hay resultados con estos filtros');
      expect(host().querySelector('ul.jobs')).toBeNull();
    });

    it('pages the list under it, ten at a time and with a limit to choose', () => {
      withJobs(
        Array.from({ length: 12 }, (_, index) =>
          job({ jobId: `job-${index + 1}`, createdAt: day(3) }),
        ),
      );
      const pagination = fixture.debugElement.query(By.directive(GenericPagination));
      const pager = pagination.componentInstance as GenericPagination;
      const list = host().querySelector('ul.jobs')!;

      // ten on the first page and a pager under the list, outside of it
      expect(shown()).toHaveLength(10);
      expect(pager.pageSizeOptions()).toEqual([10, 20, 50]);
      expect(list.contains(pagination.nativeElement as HTMLElement)).toBe(false);
      expect(list.compareDocumentPosition(pagination.nativeElement as HTMLElement)).toBe(
        Node.DOCUMENT_POSITION_FOLLOWING,
      );

      // the second page has the rest
      pagination.triggerEventHandler('pageChange', 1);
      fixture.detectChanges();
      expect(shown()).toEqual(['job-11', 'job-12']);

      // a bigger page brings everything back to the first page
      pagination.triggerEventHandler('pageSizeChange', 20);
      fixture.detectChanges();
      expect(shown()).toHaveLength(12);
    });

    it('hides the pager when every export fits in ten', () => {
      withJobs(sessionJobs());

      expect(host().querySelector('generic-pagination')).toBeNull();
    });
  });
});
