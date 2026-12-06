import { HttpErrorResponse, provideHttpClient, withInterceptors } from '@angular/common/http';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';
import { TestBed } from '@angular/core/testing';
import { defer, of, throwError } from 'rxjs';
import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest';

import { HttpGenericService } from '../../../../../core/http';
import { provideEnglishI18n, provideSpanishI18n } from '../../../../../core/i18n/i18n-testing';
import { SKIP_ERROR_TOAST } from '../../../../../core/interceptors/auth.interceptor';
import {
  caseConverterInterceptor,
  SKIP_CASE_CONVERSION,
} from '../../../../../core/interceptors/case-converter.interceptor';
import { ApiError, ProblemDetails } from '../../../../../core/models/problem-details.model';
import { ReportConfig } from '../../../data-access/reports.models';

import { ReportExportJob } from './report-export.models';
import {
  EXPORT_POLL_INTERVAL_MS,
  EXPORT_POLL_TIMEOUT_MS,
  ExportFollowTimeoutError,
  REPORT_EXPORTS_ENDPOINT,
  ReportExportService,
} from './report-export.service';

const URL = '/api' + REPORT_EXPORTS_ENDPOINT;

/** Report of the builder that the dynamic metrics export runs. */
const REPORT: ReportConfig = {
  courseId: 'CURS-2W2',
  metrics: ['APPROVAL_RATE', 'ACTIVE_STUDENTS'],
  groupBy: ['WEEK', 'RISK_LEVEL'],
  riskLevels: ['RED'],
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
    createdAt: '2026-10-04T12:00:00Z',
    completedAt: null,
    errorMessage: null,
    ...overrides,
  };
}

/** The job as the backend sends it (ExportJobResponseDto, snake_case). */
function wire(state: ReportExportJob): Record<string, unknown> {
  return {
    job_id: state.jobId,
    status: state.status,
    export_type: state.exportType,
    format: state.format,
    course_id: state.courseId,
    download_url: state.downloadUrl,
    expires_at: state.expiresAt,
    created_at: state.createdAt,
    completed_at: state.completedAt,
    error_message: state.errorMessage,
  };
}

describe('ReportExportService', () => {
  let service: ReportExportService;
  let httpTesting: HttpTestingController;

  beforeEach(() => {
    TestBed.configureTestingModule({
      providers: [
        provideHttpClient(withInterceptors([caseConverterInterceptor])),
        provideHttpClientTesting(),
        HttpGenericService,
        provideSpanishI18n(),
      ],
    });
    service = TestBed.inject(ReportExportService);
    httpTesting = TestBed.inject(HttpTestingController);
  });

  afterEach(() => {
    httpTesting.verify();
    vi.useRealTimers();
  });

  describe('request', () => {
    it('posts the report as CSV in snake_case with the trimmed course', () => {
      let accepted: ReportExportJob | undefined;
      service
        .request({ exportType: 'TEACHER_PANEL', courseId: '  CURS-2W2  ' })
        .subscribe(created => (accepted = created));

      const req = httpTesting.expectOne(URL);
      expect(req.request.method).toBe('POST');
      expect(req.request.context.get(SKIP_CASE_CONVERSION)).toBe(false);
      expect(req.request.body).toEqual({
        language: 'es',
        export_type: 'TEACHER_PANEL',
        format: 'CSV',
        course_id: 'CURS-2W2',
      });
      req.flush(wire(job({ exportType: 'TEACHER_PANEL' })), {
        status: 202,
        statusText: 'Accepted',
      });

      expect(accepted).toEqual(job({ exportType: 'TEACHER_PANEL' }));
    });

    it('sends the language of the app, so the file comes out in it', () => {
      TestBed.resetTestingModule();
      TestBed.configureTestingModule({
        providers: [
          provideHttpClient(withInterceptors([caseConverterInterceptor])),
          provideHttpClientTesting(),
          HttpGenericService,
          provideEnglishI18n(),
        ],
      });
      const english = TestBed.inject(ReportExportService);
      httpTesting = TestBed.inject(HttpTestingController);

      english.request({ exportType: 'PARAMETERS_AUDIT', format: 'PDF' }).subscribe();

      const req = httpTesting.expectOne(URL);
      expect((req.request.body as { language: string }).language).toBe('en');
      req.flush(wire(job({ exportType: 'PARAMETERS_AUDIT' })), {
        status: 202,
        statusText: 'Accepted',
      });
    });

    it('leaves the course out when it is blank, so the platform is exported', () => {
      service.request({ exportType: 'DYNAMIC_METRICS', courseId: '   ' }).subscribe();

      const req = httpTesting.expectOne(URL);
      expect(req.request.body).toEqual({
        export_type: 'DYNAMIC_METRICS',
        format: 'CSV',
        language: 'es',
      });
      req.flush(wire(job({ exportType: 'DYNAMIC_METRICS', courseId: null })));
    });

    it('reads the validation error of the backend', () => {
      let message: string | undefined;
      service.request({ exportType: 'TEACHER_PANEL', courseId: 'CURS-2W2' }).subscribe({
        error: (error: HttpErrorResponse) =>
          (message = (error.error as { message?: string } | null)?.message),
      });

      httpTesting
        .expectOne(URL)
        .flush(
          { status: 400, error: 'Bad Request', message: 'export_type is mandatory' },
          { status: 400, statusText: 'Bad Request' },
        );

      expect(message).toBe('export_type is mandatory');
    });

    it('sends the format the admin picked (#299)', () => {
      service.request({ exportType: 'DYNAMIC_METRICS', format: 'PDF' }).subscribe();

      const req = httpTesting.expectOne(URL);
      expect(req.request.body).toEqual({
        export_type: 'DYNAMIC_METRICS',
        format: 'PDF',
        language: 'es',
      });
      req.flush(wire(job({ exportType: 'DYNAMIC_METRICS', courseId: null })));
    });

    it.each(['PDF', 'XLSX'] as const)('sends %s as the requested format', format => {
      service.request({ exportType: 'TEACHER_PANEL', courseId: 'CURS-2W2', format }).subscribe();

      const req = httpTesting.expectOne(URL);
      expect((req.request.body as { format: string }).format).toBe(format);
      req.flush(wire(job({ format })));
    });

    it('sends the filters of the parameters audit by their wire names', () => {
      service
        .request({
          exportType: 'PARAMETERS_AUDIT',
          format: 'PDF',
          filters: {
            resource: 'PAR-13',
            actorId: 'usr-1',
            eventType: ['PARAMETER_CHANGED'],
            from: '2026-10-15T03:00:00.000Z',
          },
        })
        .subscribe();

      const req = httpTesting.expectOne(URL);
      expect(req.request.body).toEqual({
        language: 'es',
        export_type: 'PARAMETERS_AUDIT',
        format: 'PDF',
        filters: {
          resource: 'PAR-13',
          actor_id: 'usr-1',
          event_type: ['PARAMETER_CHANGED'],
          from: '2026-10-15T03:00:00.000Z',
        },
      });
      req.flush(wire(job({ exportType: 'PARAMETERS_AUDIT', format: 'PDF', courseId: null })));
    });

    it('keeps entity_type, q and sort intact through the case converter', () => {
      service
        .request({
          exportType: 'PARAMETERS_AUDIT',
          format: 'PDF',
          filters: {
            entity_type: ['GLOBAL_PARAMETER', 'SYSTEM_SETTING'],
            q: 'PAR-13',
            sort: 'entity_name,asc',
          },
        })
        .subscribe();

      const req = httpTesting.expectOne(URL);
      expect(req.request.body).toEqual({
        language: 'es',
        export_type: 'PARAMETERS_AUDIT',
        format: 'PDF',
        filters: {
          entity_type: ['GLOBAL_PARAMETER', 'SYSTEM_SETTING'],
          q: 'PAR-13',
          sort: 'entity_name,asc',
        },
      });
      req.flush(wire(job({ exportType: 'PARAMETERS_AUDIT', format: 'PDF', courseId: null })));
    });

    it('never sends filters with a report that is not the parameters audit', () => {
      service
        .request({ exportType: 'DYNAMIC_METRICS', filters: { resource: 'PAR-13' } })
        .subscribe();

      const req = httpTesting.expectOne(URL);
      expect(req.request.body).toEqual({
        export_type: 'DYNAMIC_METRICS',
        format: 'CSV',
        language: 'es',
      });
      req.flush(wire(job()));
    });

    it('never sends a course for a platform-only report, even if one is given', () => {
      service.request({ exportType: 'PARAMETERS_AUDIT', courseId: 'X' }).subscribe();

      const req = httpTesting.expectOne(URL);
      const body = req.request.body as Record<string, unknown>;
      expect(body).not.toHaveProperty('course_id');
      expect(body).not.toHaveProperty('courseId');
      expect(body).toEqual({ export_type: 'PARAMETERS_AUDIT', format: 'CSV', language: 'es' });
      req.flush(wire(job({ exportType: 'PARAMETERS_AUDIT', courseId: null })));
    });

    it('sends the report to run inside config, by its wire names, for the dynamic metrics', () => {
      service
        .request({ exportType: 'DYNAMIC_METRICS', format: 'XLSX', config: REPORT })
        .subscribe();

      const req = httpTesting.expectOne(URL);
      expect(req.request.body).toEqual({
        language: 'es',
        export_type: 'DYNAMIC_METRICS',
        format: 'XLSX',
        config: {
          course_id: 'CURS-2W2',
          metrics: ['APPROVAL_RATE', 'ACTIVE_STUDENTS'],
          group_by: ['WEEK', 'RISK_LEVEL'],
          risk_levels: ['RED'],
          from: '2026-10-01',
          to: '2026-10-28',
        },
      });
      req.flush(wire(job({ exportType: 'DYNAMIC_METRICS', format: 'XLSX' })));
    });

    it('keeps the platform inside config as a null course, never as a course beside it', () => {
      service
        .request({
          exportType: 'DYNAMIC_METRICS',
          courseId: 'CURS-2W2',
          config: { ...REPORT, courseId: null },
        })
        .subscribe();

      const req = httpTesting.expectOne(URL);
      const body = req.request.body as { config: Record<string, unknown> };
      expect(body).not.toHaveProperty('course_id');
      expect(body.config['course_id']).toBeNull();
      req.flush(wire(job({ exportType: 'DYNAMIC_METRICS', courseId: null })));
    });

    it('never sends config with a report that is not the dynamic metrics', () => {
      service
        .request({ exportType: 'TEACHER_PANEL', courseId: 'CURS-2W2', config: REPORT })
        .subscribe();

      const req = httpTesting.expectOne(URL);
      expect(req.request.body).toEqual({
        language: 'es',
        export_type: 'TEACHER_PANEL',
        format: 'CSV',
        course_id: 'CURS-2W2',
      });
      req.flush(wire(job({ exportType: 'TEACHER_PANEL' })));
    });

    it('sends nothing of a report to run when the dynamic metrics come without one', () => {
      service.request({ exportType: 'DYNAMIC_METRICS', courseId: 'CURS-2W2' }).subscribe();

      const req = httpTesting.expectOne(URL);
      expect(req.request.body).toEqual({
        export_type: 'DYNAMIC_METRICS',
        format: 'CSV',
        language: 'es',
      });
      req.flush(wire(job({ exportType: 'DYNAMIC_METRICS', courseId: null })));
    });
  });

  it('skips the global error toast on request, status and download', () => {
    service.request({ exportType: 'DYNAMIC_METRICS' }).subscribe();
    const requested = httpTesting.expectOne(URL);
    expect(requested.request.context.get(SKIP_ERROR_TOAST)).toBe(true);
    requested.flush(wire(job()));

    service.status('job-1').subscribe();
    const status = httpTesting.expectOne(`${URL}/job-1`);
    expect(status.request.context.get(SKIP_ERROR_TOAST)).toBe(true);
    status.flush(wire(job()));

    service.download('job-1').subscribe();
    const download = httpTesting.expectOne(`${URL}/job-1/download`);
    expect(download.request.context.get(SKIP_ERROR_TOAST)).toBe(true);
    download.flush(new Blob(['a']));
  });

  it('reads the state of a job in camelCase, encoding its id', () => {
    let state: ReportExportJob | undefined;
    const completed = job({
      status: 'COMPLETED',
      downloadUrl: '/reports/exports/job-1/download',
      expiresAt: '2026-10-05T12:00:00Z',
      completedAt: '2026-10-04T12:01:00Z',
    });
    service.status('job 1/x').subscribe(read => (state = read));

    const req = httpTesting.expectOne(`${URL}/job%201%2Fx`);
    expect(req.request.method).toBe('GET');
    req.flush(wire(completed));

    expect(state).toEqual(completed);
  });

  it('downloads the CSV as a blob', () => {
    let file: Blob | undefined;
    service.download('job-1').subscribe(blob => (file = blob));

    const req = httpTesting.expectOne(`${URL}/job-1/download`);
    expect(req.request.method).toBe('GET');
    expect(req.request.responseType).toBe('blob');
    req.flush(new Blob(['a,b'], { type: 'text/csv' }));

    expect(file).toBeInstanceOf(Blob);
  });

  it('downloads a non-CSV file (XLSX) as a blob too', () => {
    const xlsx = 'application/vnd.openxmlformats-officedocument.spreadsheetml.sheet';
    let file: Blob | undefined;
    service.download('job-1').subscribe(blob => (file = blob));

    httpTesting.expectOne(`${URL}/job-1/download`).flush(new Blob(['xlsx'], { type: xlsx }));

    expect(file).toBeInstanceOf(Blob);
    expect(file?.type).toBe(xlsx);
  });

  describe('track', () => {
    beforeEach(() => {
      vi.useFakeTimers();
    });

    it('polls until the job is completed and then stops', () => {
      const states: string[] = [];
      let completed = false;
      service.track('job-1').subscribe({
        next: state => states.push(state.status),
        complete: () => (completed = true),
      });

      vi.advanceTimersByTime(0);
      httpTesting.expectOne(`${URL}/job-1`).flush(wire(job({ status: 'PENDING' })));
      vi.advanceTimersByTime(EXPORT_POLL_INTERVAL_MS);
      httpTesting.expectOne(`${URL}/job-1`).flush(wire(job({ status: 'PROCESSING' })));
      vi.advanceTimersByTime(EXPORT_POLL_INTERVAL_MS);
      httpTesting.expectOne(`${URL}/job-1`).flush(wire(job({ status: 'COMPLETED' })));
      vi.advanceTimersByTime(EXPORT_POLL_INTERVAL_MS * 3);

      expect(states).toEqual(['PENDING', 'PROCESSING', 'COMPLETED']);
      expect(completed).toBe(true);
      httpTesting.expectNone(`${URL}/job-1`);
    });

    it('stops at a failed job and keeps its message', () => {
      let last: ReportExportJob | undefined;
      service.track('job-1').subscribe(state => (last = state));

      vi.advanceTimersByTime(0);
      httpTesting
        .expectOne(`${URL}/job-1`)
        .flush(wire(job({ status: 'FAILED', errorMessage: 'No hay datos del curso' })));
      vi.advanceTimersByTime(EXPORT_POLL_INTERVAL_MS * 2);

      expect(last?.status).toBe('FAILED');
      expect(last?.errorMessage).toBe('No hay datos del curso');
    });

    it('gives up with a typed error when the job is still running after the timeout', () => {
      let failure: Error | undefined;
      service.track('job-1').subscribe({ error: (error: Error) => (failure = error) });

      for (let elapsed = 0; elapsed < EXPORT_POLL_TIMEOUT_MS; elapsed += EXPORT_POLL_INTERVAL_MS) {
        vi.advanceTimersByTime(elapsed === 0 ? 0 : EXPORT_POLL_INTERVAL_MS);
        httpTesting
          .match(`${URL}/job-1`)
          .forEach(req => req.flush(wire(job({ status: 'PROCESSING' }))));
      }
      vi.advanceTimersByTime(EXPORT_POLL_INTERVAL_MS);
      httpTesting
        .match(`${URL}/job-1`)
        .forEach(req => req.flush(wire(job({ status: 'PROCESSING' }))));

      expect(failure).toBeInstanceOf(ExportFollowTimeoutError);
    });

    it('does not cancel a slow status request when the next tick arrives (exhaustMap)', () => {
      const states: string[] = [];
      service.track('job-1').subscribe(state => states.push(state.status));

      vi.advanceTimersByTime(0);
      const slow = httpTesting.expectOne(`${URL}/job-1`);
      vi.advanceTimersByTime(EXPORT_POLL_INTERVAL_MS * 2);

      expect(slow.cancelled).toBe(false);
      expect(httpTesting.match(`${URL}/job-1`)).toEqual([]);

      slow.flush(wire(job({ status: 'PROCESSING' })));
      expect(states).toEqual(['PROCESSING']);

      vi.advanceTimersByTime(EXPORT_POLL_INTERVAL_MS);
      httpTesting.expectOne(`${URL}/job-1`).flush(wire(job({ status: 'COMPLETED' })));
      expect(states).toEqual(['PROCESSING', 'COMPLETED']);
    });

    it('skips the tick of a transient status error and keeps following the job', () => {
      const states: string[] = [];
      let failure: unknown;
      service.track('job-1').subscribe({
        next: state => states.push(state.status),
        error: (error: unknown) => (failure = error),
      });

      vi.advanceTimersByTime(0);
      httpTesting
        .expectOne(`${URL}/job-1`)
        .flush(null, { status: 503, statusText: 'Service Unavailable' });
      vi.advanceTimersByTime(EXPORT_POLL_INTERVAL_MS);
      httpTesting.expectOne(`${URL}/job-1`).flush(wire(job({ status: 'COMPLETED' })));

      expect(states).toEqual(['COMPLETED']);
      expect(failure).toBeUndefined();
    });

    it('skips the tick of a transient error that reaches it as an ApiError', () => {
      const states: string[] = [];
      let attempts = 0;
      vi.spyOn(service, 'status').mockReturnValue(
        defer(() =>
          attempts++ === 0
            ? throwError(
                () => new ApiError({ status: 503 } as ProblemDetails, 'service-unavailable'),
              )
            : of(job({ status: 'COMPLETED' })),
        ),
      );

      service.track('job-1').subscribe(state => states.push(state.status));
      vi.advanceTimersByTime(0);
      vi.advanceTimersByTime(EXPORT_POLL_INTERVAL_MS);

      expect(states).toEqual(['COMPLETED']);
    });

    it.each([0, 408, 429, 500, 502])(
      'keeps following through a failure of status %i until the deadline',
      status => {
        let failure: unknown;
        service.track('job-1').subscribe({ error: (error: unknown) => (failure = error) });

        for (
          let elapsed = 0;
          elapsed < EXPORT_POLL_TIMEOUT_MS;
          elapsed += EXPORT_POLL_INTERVAL_MS
        ) {
          vi.advanceTimersByTime(elapsed === 0 ? 0 : EXPORT_POLL_INTERVAL_MS);
          httpTesting
            .match(`${URL}/job-1`)
            .forEach(req => req.flush(null, { status, statusText: 'Transient' }));
          expect(failure).toBeUndefined();
        }
        vi.advanceTimersByTime(EXPORT_POLL_INTERVAL_MS);
        httpTesting
          .match(`${URL}/job-1`)
          .forEach(req => req.flush(null, { status, statusText: 'Transient' }));

        expect(failure).toBeInstanceOf(ExportFollowTimeoutError);
      },
    );

    it('ends the follow-up at once with an error that is not transient', () => {
      let failure: unknown;
      service.track('job-1').subscribe({ error: (error: unknown) => (failure = error) });

      vi.advanceTimersByTime(0);
      httpTesting.expectOne(`${URL}/job-1`).flush(null, { status: 404, statusText: 'Not Found' });
      vi.advanceTimersByTime(EXPORT_POLL_INTERVAL_MS);

      expect((failure as HttpErrorResponse).status).toBe(404);
      httpTesting.expectNone(`${URL}/job-1`);
    });
  });
});
