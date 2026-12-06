import { HttpErrorResponse } from '@angular/common/http';
import { signal } from '@angular/core';
import { TestBed } from '@angular/core/testing';
import { Subject } from 'rxjs';
import { beforeEach, describe, expect, it, vi } from 'vitest';

import { provideSpanishI18n } from '../../../../../core/i18n/i18n-testing';
import { ApiError, ProblemDetails } from '../../../../../core/models/problem-details.model';
import { ToastService } from '../../../../../core/services/toast.service';
import { CourseLookupService } from '../../../data-access/course-lookup.service';
import { ReportConfig } from '../../../data-access/reports.models';

import { ExportService } from '../../../../../core/services/export.service';
import { ReportExportJob } from './report-export.models';
import { ExportFollowTimeoutError, ReportExportService } from './report-export.service';
import { ReportExportTracker } from './report-export-tracker.service';

/** The error the auth interceptor propagates for a problem+json response. */
function apiError(status: number, detail = 'Backend technical detail'): ApiError {
  const problem: ProblemDetails = {
    type: 'https://api.example/errors/some-type',
    title: 'Backend title',
    status,
    detail,
    instance: '/backoffice/reports/exports',
    requestId: 'req-1',
  };
  return new ApiError(problem, null);
}

/** An answer of the Backoffice with the `code` of its contract, as the interceptor hands it on. */
function backofficeError(
  status: number,
  code: string,
  params: Record<string, unknown> = {},
): ApiError {
  const problem: ProblemDetails = {
    type: 'about:blank',
    title: 'Backend title',
    status,
    detail: 'Backend technical detail',
    instance: '/backoffice/reports/exports',
    requestId: 'req-1',
    code,
    params,
    errors: [],
  };
  return new ApiError(problem, null);
}

/** Report of the builder that the dynamic metrics export runs. */
const REPORT: ReportConfig = {
  courseId: 'CURS-2W2',
  metrics: ['APPROVAL_RATE'],
  groupBy: ['WEEK'],
  riskLevels: [],
  from: '2026-10-01',
  to: '2026-10-28',
};

function job(overrides: Partial<ReportExportJob> = {}): ReportExportJob {
  return {
    jobId: 'job-1',
    status: 'PENDING',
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

describe('ReportExportTracker', () => {
  let tracker: ReportExportTracker;
  let requestSubject: Subject<ReportExportJob>;
  let trackSubject: Subject<ReportExportJob>;
  let downloadSubject: Subject<Blob>;
  let api: {
    request: ReturnType<typeof vi.fn>;
    track: ReturnType<typeof vi.fn>;
    download: ReturnType<typeof vi.fn>;
  };
  let saveBlob: ReturnType<typeof vi.fn>;
  let toast: { success: ReturnType<typeof vi.fn>; error: ReturnType<typeof vi.fn> };
  let courseNames: ReturnType<typeof signal<ReadonlyMap<string, string>>>;

  beforeEach(() => {
    requestSubject = new Subject<ReportExportJob>();
    trackSubject = new Subject<ReportExportJob>();
    downloadSubject = new Subject<Blob>();
    api = {
      request: vi.fn(() => requestSubject.asObservable()),
      track: vi.fn(() => trackSubject.asObservable()),
      download: vi.fn(() => downloadSubject.asObservable()),
    };
    saveBlob = vi.fn();
    toast = { success: vi.fn(), error: vi.fn() };
    courseNames = signal<ReadonlyMap<string, string>>(new Map([['CURS-2W2', 'Programación IV']]));

    TestBed.configureTestingModule({
      providers: [
        ReportExportTracker,
        provideSpanishI18n(),
        { provide: CourseLookupService, useValue: { names: courseNames } },
        { provide: ReportExportService, useValue: api },
        { provide: ExportService, useValue: { saveBlob } },
        { provide: ToastService, useValue: toast },
      ],
    });
    tracker = TestBed.inject(ReportExportTracker);
  });

  describe('request', () => {
    it('adds the accepted job on top and follows it until it ends', () => {
      tracker.jobs.set([job({ jobId: 'older', status: 'COMPLETED' })]);

      tracker.request({ exportType: 'COHORT_SUMMARY', courseId: 'CURS-2W2' });
      expect(tracker.submitting()).toBe(true);
      requestSubject.next(job());

      expect(tracker.submitting()).toBe(false);
      expect(tracker.jobs().map(current => current.jobId)).toEqual(['job-1', 'older']);
      expect(api.track).toHaveBeenCalledWith('job-1');

      trackSubject.next(job({ status: 'PROCESSING' }));
      trackSubject.next(job({ status: 'COMPLETED', expiresAt: '2026-10-05T12:00:00Z' }));

      expect(tracker.jobs()[0].status).toBe('COMPLETED');
      expect(tracker.jobs()[1].jobId).toBe('older');
    });

    it('ignores a second request while the first is being sent', () => {
      tracker.request({ exportType: 'DYNAMIC_METRICS' });
      tracker.request({ exportType: 'DYNAMIC_METRICS' });

      expect(api.request).toHaveBeenCalledTimes(1);
    });

    it('explains a 403 as a course out of the caller scope', () => {
      tracker.request({ exportType: 'TEACHER_PANEL', courseId: 'OTHER' });
      requestSubject.error(new HttpErrorResponse({ status: 403, error: { message: 'Forbidden' } }));

      expect(tracker.error()).toBe('No tenés acceso a los reportes de ese curso.');
      expect(tracker.submitting()).toBe(false);
      expect(tracker.jobs()).toEqual([]);
    });

    it('explains a 403 on a platform-wide export as lacking permissions for the report', () => {
      tracker.request({ exportType: 'PARAMETERS_AUDIT' });
      requestSubject.error(new HttpErrorResponse({ status: 403, error: { message: 'Forbidden' } }));

      expect(tracker.error()).toBe('No tenés permisos para exportar este reporte.');
      expect(tracker.submitting()).toBe(false);
      expect(tracker.jobs()).toEqual([]);
    });

    it('explains an ApiError 403 on a per-course export as a course out of scope', () => {
      tracker.request({ exportType: 'TEACHER_PANEL', courseId: 'OTHER' });
      requestSubject.error(apiError(403));

      expect(tracker.error()).toBe('No tenés acceso a los reportes de ese curso.');
    });

    it('explains an ApiError 403 on a platform-wide export as lacking permissions', () => {
      tracker.request({ exportType: 'PARAMETERS_AUDIT' });
      requestSubject.error(apiError(403));

      expect(tracker.error()).toBe('No tenés permisos para exportar este reporte.');
    });

    it('explains an ApiError 404 as an export that cannot be found', () => {
      tracker.request({ exportType: 'COHORT_SUMMARY', courseId: 'CURS-2W2' });
      requestSubject.error(apiError(404));

      expect(tracker.error()).toBe('No encontramos ese export. Volvé a generarlo.');
    });

    it('explains a raw HTTP 404 as an export that cannot be found', () => {
      tracker.request({ exportType: 'COHORT_SUMMARY', courseId: 'CURS-2W2' });
      requestSubject.error(new HttpErrorResponse({ status: 404 }));

      expect(tracker.error()).toBe('No encontramos ese export. Volvé a generarlo.');
    });

    it('shows a generic translated text for any other failure, never the backend detail or status', () => {
      tracker.request({ exportType: 'COHORT_SUMMARY' });
      requestSubject.error(apiError(409, 'Course ID is mandatory for cohort and panel reports'));

      expect(tracker.error()).toBe(
        'No pudimos completar la solicitud. Probá de nuevo en unos segundos.',
      );
      expect(tracker.error()).not.toContain('mandatory');
      expect(tracker.error()).not.toContain('409');
    });

    it('says why the backend refused a report to run, in the words of its error code', () => {
      tracker.request({ exportType: 'DYNAMIC_METRICS', config: REPORT });
      requestSubject.error(backofficeError(422, 'BACKOFFICE_REPORT_PERIOD_TOO_LONG'));

      expect(tracker.error()).toBe(
        'El período del reporte es demasiado largo. Elegí un rango de fechas más corto.',
      );
      expect(tracker.error()).not.toContain('Backend technical detail');
      expect(tracker.submitting()).toBe(false);
      expect(tracker.jobs()).toEqual([]);
    });

    it('words a 400 of a report to run by its code too', () => {
      tracker.request({ exportType: 'DYNAMIC_METRICS', config: REPORT });
      requestSubject.error(backofficeError(400, 'BACKOFFICE_REPORT_METRIC_REQUIRED'));

      expect(tracker.error()).toBe('Elegí al menos una métrica para el reporte.');
    });

    it('words the refusal of a course that does not match the report by its code', () => {
      tracker.request({ exportType: 'DYNAMIC_METRICS', config: REPORT });
      requestSubject.error(backofficeError(400, 'BACKOFFICE_EXPORT_COURSE_MISMATCH'));

      expect(tracker.error()).toBe(
        'El curso de la exportación no coincide con el del reporte. Pedí la exportación de nuevo desde el reporte que está en pantalla.',
      );
      expect(tracker.error()).not.toContain('Backend technical detail');
    });

    it('keeps the text of the status for a report to run refused with no code of its own', () => {
      tracker.request({ exportType: 'DYNAMIC_METRICS', config: REPORT });
      requestSubject.error(apiError(422));

      expect(tracker.error()).toBe('Hay datos que no son válidos. Revisalos e intentá de nuevo.');
      expect(tracker.error()).not.toContain('Backend technical detail');
    });

    it('says there is nothing to export before any file exists, for a course report', () => {
      tracker.request({ exportType: 'COHORT_SUMMARY', courseId: 'CURS-2W2' });
      requestSubject.error(backofficeError(422, 'BACKOFFICE_EXPORT_NO_DATA'));

      expect(tracker.error()).toBe(
        'No hay datos para exportar con esta selección. Elegí otro curso o ajustá los filtros del reporte.',
      );
      expect(tracker.submitting()).toBe(false);
      expect(tracker.jobs()).toEqual([]);
      expect(api.download).not.toHaveBeenCalled();
      expect(saveBlob).not.toHaveBeenCalled();
    });

    it('says there is nothing to export for a report to run too', () => {
      tracker.request({ exportType: 'DYNAMIC_METRICS', config: REPORT });
      requestSubject.error(backofficeError(422, 'BACKOFFICE_EXPORT_NO_DATA'));

      expect(tracker.error()).toBe(
        'No hay datos para exportar con esta selección. Elegí otro curso o ajustá los filtros del reporte.',
      );
      expect(tracker.jobs()).toEqual([]);
    });

    it('says why a report to run has nothing to export when the backend names the metrics', () => {
      tracker.request({
        exportType: 'DYNAMIC_METRICS',
        config: { ...REPORT, metrics: ['LATE_SUBMISSIONS'] },
      });
      requestSubject.error(
        backofficeError(422, 'BACKOFFICE_EXPORT_NO_DATA', {
          unavailableMetrics: ['LATE_SUBMISSIONS'],
          minimumSample: 5,
        }),
      );

      expect(tracker.error()).toBe(
        'No se generó el archivo: el reporte no tiene datos para mostrar. ' +
          'Todavía no se pueden calcular estas métricas: Entregas tardías. ' +
          'Quitalas del reporte o esperá a que estén disponibles.',
      );
      expect(tracker.error()).not.toContain('There is no data');
      expect(tracker.jobs()).toEqual([]);
    });

    it('names the metrics when none of the ones of a report to run can be computed', () => {
      tracker.request({
        exportType: 'DYNAMIC_METRICS',
        config: { ...REPORT, metrics: ['LATE_SUBMISSIONS'] },
      });
      requestSubject.error(
        backofficeError(400, 'BACKOFFICE_REPORT_METRIC_REQUIRED', {
          field: 'metrics',
          unavailableMetrics: ['LATE_SUBMISSIONS'],
        }),
      );

      expect(tracker.error()).toBe(
        'No se generó el archivo: ninguna de las métricas elegidas se puede calcular todavía (Entregas tardías). ' +
          'Quitalas del reporte o esperá a que estén disponibles.',
      );
      expect(tracker.error()).not.toContain('Elegí al menos una métrica');
      expect(tracker.jobs()).toEqual([]);
    });

    describe('period report of the organization', () => {
      const summary = {
        exportType: 'ORGANIZATION_SUMMARY' as const,
        format: 'PDF' as const,
        organizationSummary: { from: '2026-10-01', to: '2026-10-28', courses: [] },
      };

      it('explains a 403 ORGANIZATION_MISMATCH as courses that are not the organization', () => {
        tracker.request(summary);
        requestSubject.error(backofficeError(403, 'ORGANIZATION_MISMATCH'));

        expect(tracker.error()).toBe(
          'La organización o los cursos elegidos no pertenecen a tu sesión. Actualizá la página y probá de nuevo.',
        );
      });

      it('says there is nothing to export in the period (422 BACKOFFICE_EXPORT_NO_DATA)', () => {
        tracker.request(summary);
        requestSubject.error(backofficeError(422, 'BACKOFFICE_EXPORT_NO_DATA'));

        expect(tracker.error()).toContain('No hay datos para exportar');
      });

      it('says the service is unavailable on a 503 instead of a generic failure', () => {
        tracker.request(summary);
        requestSubject.error(apiError(503));

        expect(tracker.error()).not.toContain('Backend technical detail');
        expect(tracker.error()).not.toBeNull();
        expect(tracker.jobs()).toEqual([]);
      });
    });

    it('does not read the code of a refusal of the other reports', () => {
      tracker.request({ exportType: 'COHORT_SUMMARY', courseId: 'CURS-2W2' });
      requestSubject.error(backofficeError(422, 'BACKOFFICE_REPORT_PERIOD_TOO_LONG'));

      expect(tracker.error()).toBe(
        'No pudimos completar la solicitud. Probá de nuevo en unos segundos.',
      );
    });

    it('explains a 403 on the dynamic metrics of a course as a course out of scope', () => {
      tracker.request({ exportType: 'DYNAMIC_METRICS', config: REPORT });
      requestSubject.error(apiError(403));

      expect(tracker.error()).toBe('No tenés acceso a los reportes de ese curso.');
    });

    it('explains a 403 on the dynamic metrics of the platform as lacking permissions', () => {
      tracker.request({ exportType: 'DYNAMIC_METRICS', config: { ...REPORT, courseId: null } });
      requestSubject.error(apiError(403));

      expect(tracker.error()).toBe('No tenés permisos para exportar este reporte.');
    });

    it('does not echo the body or the status of a raw HTTP error either', () => {
      tracker.request({ exportType: 'COHORT_SUMMARY' });
      requestSubject.error(
        new HttpErrorResponse({ status: 400, error: { message: 'export_type is mandatory' } }),
      );

      expect(tracker.error()).toBe(
        'No pudimos completar la solicitud. Probá de nuevo en unos segundos.',
      );
    });

    it('keeps the job with the translated reason when the follow-up gives up', () => {
      tracker.request({ exportType: 'COHORT_SUMMARY', courseId: 'CURS-2W2' });
      requestSubject.next(job());

      trackSubject.error(new ExportFollowTimeoutError());

      expect(tracker.jobs()[0].status).toBe('PENDING');
      expect(tracker.jobs()[0].errorMessage).toBe(
        'El export sigue en proceso. Volvé a generarlo en unos minutos.',
      );
      expect(tracker.jobNotices().get('job-1')).toBe('stillRunning');
    });

    it('translates a failed follow-up status check without leaking the backend text', () => {
      tracker.request({ exportType: 'COHORT_SUMMARY', courseId: 'CURS-2W2' });
      requestSubject.next(job());

      trackSubject.error(apiError(500, 'NullPointerException at ExportJob'));

      expect(tracker.jobs()[0].errorMessage).toBe(
        'No pudimos completar la solicitud. Probá de nuevo en unos segundos.',
      );
    });
  });

  describe('download', () => {
    it('saves the CSV with a readable file name', () => {
      const completed = job({ status: 'COMPLETED' });

      tracker.download(completed);
      expect(tracker.downloadingJobId()).toBe('job-1');
      const blob = new Blob(['a,b']);
      downloadSubject.next(blob);

      expect(saveBlob).toHaveBeenCalledWith(blob, 'resumen-de-curso-programacion-iv.csv');
      expect(tracker.downloadingJobId()).toBeNull();
    });

    it('puts the date and time of the export, in the system zone and pattern, in the PDF name', () => {
      // 05:07 UTC is 02:07 in Córdoba (UTC-3), the default zone of the system settings.
      const completed = job({
        status: 'COMPLETED',
        format: 'PDF',
        completedAt: '2026-11-05T05:07:30Z',
      });

      tracker.download(completed);
      downloadSubject.next(new Blob(['%PDF']));

      expect(saveBlob).toHaveBeenCalledWith(
        expect.anything(),
        'resumen-de-curso-programacion-iv-05-11-2026_02-07.pdf',
      );
    });

    it('names the file without the course id when the name is not known', () => {
      courseNames.set(new Map());

      tracker.download(job({ status: 'COMPLETED' }));
      downloadSubject.next(new Blob(['a,b']));

      expect(saveBlob).toHaveBeenCalledWith(expect.anything(), 'resumen-de-curso-curso.csv');
    });

    it('does not download a job that is not completed or while another download runs', () => {
      tracker.download(job({ status: 'PROCESSING' }));
      expect(api.download).not.toHaveBeenCalled();

      tracker.download(job({ status: 'COMPLETED' }));
      tracker.download(job({ jobId: 'job-2', status: 'COMPLETED' }));

      expect(api.download).toHaveBeenCalledTimes(1);
    });

    it('marks the job as expired when the link is gone (410)', () => {
      const completed = job({ status: 'COMPLETED' });
      tracker.jobs.set([completed]);

      tracker.download(completed);
      downloadSubject.error(new HttpErrorResponse({ status: 410 }));

      expect(tracker.jobs()[0].status).toBe('EXPIRED');
      expect(tracker.jobs()[0].errorMessage).toBe(
        'El enlace de descarga venció. Volvé a generar el archivo.',
      );
      expect(tracker.error()).toBeNull();
      expect(tracker.jobNotices().get('job-1')).toBe('expired');
      expect(saveBlob).not.toHaveBeenCalled();
    });

    it('marks the job as expired when the link is gone and the error is an ApiError (410)', () => {
      const completed = job({ status: 'COMPLETED' });
      tracker.jobs.set([completed]);

      tracker.download(completed);
      downloadSubject.error(apiError(410));

      expect(tracker.jobs()[0].status).toBe('EXPIRED');
      expect(tracker.jobs()[0].errorMessage).toBe(
        'El enlace de descarga venció. Volvé a generar el archivo.',
      );
      expect(tracker.error()).toBeNull();
    });

    it('shows any other download failure with the generic translated text', () => {
      tracker.download(job({ status: 'COMPLETED' }));
      downloadSubject.error(new HttpErrorResponse({ status: 500, error: null }));

      expect(tracker.error()).toBe(
        'No pudimos completar la solicitud. Probá de nuevo en unos segundos.',
      );
      expect(tracker.error()).not.toContain('500');
      expect(tracker.downloadingJobId()).toBeNull();
    });
  });

  describe('ready notice (#299)', () => {
    function startExport(): void {
      tracker.request({ exportType: 'COHORT_SUMMARY', courseId: 'CURS-2W2' });
      requestSubject.next(job());
    }

    it('announces an export that becomes ready and keeps it as the notice with its link', () => {
      startExport();
      trackSubject.next(job({ status: 'PROCESSING' }));
      expect(tracker.readyJob()).toBeNull();

      trackSubject.next(job({ status: 'COMPLETED', expiresAt: '2026-10-05T12:00:00Z' }));

      expect(tracker.readyJob()?.jobId).toBe('job-1');
      expect(toast.success).toHaveBeenCalledWith(
        'Tu CSV está listo',
        'Resumen de curso (Programación IV)',
      );
    });

    it('names the course of the announcement, never its id', () => {
      courseNames.set(new Map());
      startExport();

      trackSubject.next(job({ status: 'COMPLETED' }));

      expect(toast.success).toHaveBeenCalledWith(
        'Tu CSV está listo',
        'Resumen de curso (Curso sin nombre)',
      );
    });

    it('announces a platform export with the whole platform as its scope', () => {
      startExport();

      trackSubject.next(
        job({ status: 'COMPLETED', exportType: 'PARAMETERS_AUDIT', courseId: null }),
      );

      expect(toast.success).toHaveBeenCalledWith(
        'Tu CSV está listo',
        'Auditoría de parámetros (Toda la plataforma)',
      );
    });

    it('announces the period report by its name, without a platform scope', () => {
      startExport();

      trackSubject.next(
        job({ status: 'COMPLETED', exportType: 'ORGANIZATION_SUMMARY', courseId: null }),
      );

      expect(toast.success).toHaveBeenCalledWith(
        'Tu CSV está listo',
        'Informe del período de la organización',
      );
    });

    it('announces it once even if the same state arrives again', () => {
      startExport();
      trackSubject.next(job({ status: 'COMPLETED' }));
      trackSubject.next(job({ status: 'COMPLETED' }));

      expect(toast.success).toHaveBeenCalledTimes(1);
    });

    it('announces a failed export in plain Spanish, not with the technical reason', () => {
      startExport();
      trackSubject.next(job({ status: 'FAILED', errorMessage: 'Export failed' }));

      expect(toast.error).toHaveBeenCalledWith(
        'No se pudo generar el CSV',
        'La exportación del reporte no pudo completarse. Por favor, solicitá una nueva descarga.',
      );
      expect(tracker.readyJob()).toBeNull();
    });

    it('tells what to narrow when a dynamic metrics export fails', () => {
      tracker.request({ exportType: 'DYNAMIC_METRICS', config: REPORT });
      requestSubject.next(job({ exportType: 'DYNAMIC_METRICS' }));

      trackSubject.next(
        job({ status: 'FAILED', exportType: 'DYNAMIC_METRICS', errorMessage: 'too many facts' }),
      );

      expect(toast.error).toHaveBeenCalledWith(
        'No se pudo generar el CSV',
        'La exportación del reporte no pudo completarse. Si abarca muchos datos, probá con un período más corto o con un solo curso y pedila de nuevo.',
      );
    });

    it('clears the notice once its file is downloaded', () => {
      startExport();
      trackSubject.next(job({ status: 'COMPLETED' }));

      tracker.download(tracker.jobs()[0]);
      downloadSubject.next(new Blob(['a,b']));

      expect(tracker.readyJob()).toBeNull();
    });

    it('clears the notice when its link already expired (410)', () => {
      startExport();
      trackSubject.next(job({ status: 'COMPLETED' }));

      tracker.download(tracker.jobs()[0]);
      downloadSubject.error(new HttpErrorResponse({ status: 410 }));

      expect(tracker.readyJob()).toBeNull();
    });

    it('hides the notice when the admin dismisses it', () => {
      startExport();
      trackSubject.next(job({ status: 'COMPLETED' }));

      tracker.dismissReady();

      expect(tracker.readyJob()).toBeNull();
    });
  });
});
