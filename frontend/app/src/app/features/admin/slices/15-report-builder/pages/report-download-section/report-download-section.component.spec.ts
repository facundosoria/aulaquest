import { HttpErrorResponse } from '@angular/common/http';
import { signal } from '@angular/core';
import { ComponentFixture, TestBed } from '@angular/core/testing';
import { By } from '@angular/platform-browser';
import { Observable, Subject } from 'rxjs';
import { describe, expect, it, vi } from 'vitest';

import { provideSpanishI18n } from '../../../../../../core/i18n/i18n-testing';
import { ExportService } from '../../../../../../core/services/export.service';
import { CourseLookupService } from '../../../../data-access/course-lookup.service';
import { ReportConfig } from '../../../../data-access/reports.models';
import { ApiError, ProblemDetails } from '../../../../../../core/models/problem-details.model';
import { ReportExportJob } from '../../../07-admin-dashboard-shell/services/report-export.models';
import { ReportExportService } from '../../../07-admin-dashboard-shell/services/report-export.service';
import { ReportDownloadBarComponent } from '../../ui/report-download-bar/report-download-bar.component';
import { ReportDownloadSectionComponent } from './report-download-section.component';

/** Report on display that the file is made from. */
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
    exportType: 'DYNAMIC_METRICS',
    format: 'PDF',
    courseId: 'CURS-2W2',
    downloadUrl: null,
    expiresAt: null,
    createdAt: null,
    completedAt: null,
    errorMessage: null,
    ...overrides,
  };
}

describe('ReportDownloadSectionComponent', () => {
  let fixture: ComponentFixture<ReportDownloadSectionComponent>;
  let requests: Subject<ReportExportJob>;
  let tracking: Subject<ReportExportJob>;
  let api: {
    request: ReturnType<typeof vi.fn>;
    track: ReturnType<typeof vi.fn>;
    download: ReturnType<typeof vi.fn>;
  };
  let files: { saveBlob: ReturnType<typeof vi.fn> };
  let requestCourses: ReturnType<typeof vi.fn<(ids: Iterable<string>) => void>>;

  const render = async (definition: ReportConfig = REPORT): Promise<void> => {
    requests = new Subject<ReportExportJob>();
    tracking = new Subject<ReportExportJob>();
    api = {
      request: vi.fn((): Observable<ReportExportJob> => requests.asObservable()),
      track: vi.fn((): Observable<ReportExportJob> => tracking.asObservable()),
      download: vi.fn(),
    };
    files = { saveBlob: vi.fn() };
    requestCourses = vi.fn<(ids: Iterable<string>) => void>();
    await TestBed.configureTestingModule({
      imports: [ReportDownloadSectionComponent],
      providers: [
        provideSpanishI18n(),
        { provide: ReportExportService, useValue: api },
        { provide: ExportService, useValue: files },
        {
          provide: CourseLookupService,
          useValue: {
            names: signal(new Map([['CURS-2W2', 'Programación IV']])),
            request: requestCourses,
          },
        },
      ],
    }).compileComponents();
    fixture = TestBed.createComponent(ReportDownloadSectionComponent);
    fixture.componentRef.setInput('definition', definition);
    fixture.detectChanges();
  };

  const bar = (): ReportDownloadBarComponent =>
    fixture.debugElement.query(By.directive(ReportDownloadBarComponent))
      .componentInstance as ReportDownloadBarComponent;

  /** Asks for a PDF and answers that the server accepted it. */
  const askForThePdf = (): void => {
    bar().downloadRequested.emit('PDF');
    requests.next(job());
    fixture.detectChanges();
  };

  /** The server finishes the file. */
  const finishTheFile = (completedAt: string | null = null): void => {
    tracking.next(job({ status: 'COMPLETED', completedAt }));
    fixture.detectChanges();
    TestBed.tick();
    fixture.detectChanges();
  };

  it('request_sendsTheDynamicMetricsExportWithTheReportOnDisplay', async () => {
    await render();

    bar().downloadRequested.emit('XLSX');

    expect(api.request).toHaveBeenCalledExactlyOnceWith({
      exportType: 'DYNAMIC_METRICS',
      format: 'XLSX',
      config: REPORT,
    });
  });

  it('state_beforeAnyRequest_isIdle', async () => {
    await render();

    expect(bar().state()).toBe('idle');
  });

  it('state_whileTheServerBuildsTheFile_isGenerating', async () => {
    await render();

    bar().downloadRequested.emit('PDF');
    fixture.detectChanges();
    expect(bar().state()).toBe('generating');

    requests.next(job());
    fixture.detectChanges();
    expect(bar().state()).toBe('generating');
    expect(api.track).toHaveBeenCalledWith('job-1');
  });

  it('fileReady_savesItByItselfWithTheNameOfTheCourse', async () => {
    await render();
    const blob = new Blob(['a,b']);
    const saved = new Subject<Blob>();
    api.download.mockReturnValueOnce(saved.asObservable());
    askForThePdf();

    finishTheFile('2026-11-05T05:07:30Z');

    expect(api.download).toHaveBeenCalledExactlyOnceWith('job-1');
    expect(bar().state()).toBe('downloading');

    saved.next(blob);
    fixture.detectChanges();

    expect(files.saveBlob).toHaveBeenCalledExactlyOnceWith(
      blob,
      'metricas-dinamicas-programacion-iv-05-11-2026_02-07.pdf',
    );
    expect(bar().state()).toBe('idle');
  });

  it('saveFails_keepsTheFileAndOffersToTryAgainWithoutLooping', async () => {
    await render();
    api.download.mockReturnValueOnce(
      new Observable<Blob>(subscriber => subscriber.error(new HttpErrorResponse({ status: 500 }))),
    );
    askForThePdf();

    finishTheFile();
    fixture.detectChanges();
    TestBed.tick();

    // One attempt only: the failed save does not trigger the next one by itself.
    expect(api.download).toHaveBeenCalledTimes(1);
    expect(bar().state()).toBe('ready');
    expect(bar().error()).toContain('No pudimos completar la solicitud');

    const again = new Subject<Blob>();
    api.download.mockReturnValueOnce(again.asObservable());
    bar().readyDownloadRequested.emit();
    again.next(new Blob(['a,b']));
    fixture.detectChanges();

    expect(api.download).toHaveBeenCalledTimes(2);
    expect(files.saveBlob).toHaveBeenCalledOnce();
    expect(bar().state()).toBe('idle');
  });

  it('saved_fileSaved_isTrueUntilTheNextFileIsAskedFor', async () => {
    await render();
    const saved = new Subject<Blob>();
    api.download.mockReturnValueOnce(saved.asObservable());
    askForThePdf();
    finishTheFile();
    expect(bar().saved()).toBe(false);

    saved.next(new Blob(['a,b']));
    fixture.detectChanges();

    expect(bar().state()).toBe('idle');
    expect(bar().saved()).toBe(true);
    expect(
      (fixture.nativeElement as HTMLElement).querySelector('[role="status"]')?.textContent?.trim(),
    ).toBe('Listo, se descargó el archivo.');

    bar().downloadRequested.emit('CSV');
    fixture.detectChanges();

    expect(bar().state()).toBe('generating');
    expect(bar().saved()).toBe(false);
  });

  it('saved_saveFails_isNotAnnounced', async () => {
    await render();
    api.download.mockReturnValueOnce(
      new Observable<Blob>(subscriber => subscriber.error(new HttpErrorResponse({ status: 500 }))),
    );
    askForThePdf();

    finishTheFile();
    fixture.detectChanges();
    TestBed.tick();

    expect(bar().state()).toBe('ready');
    expect(bar().saved()).toBe(false);
  });

  it('saved_fileExpiredBeforeItWasSaved_isNotAnnounced', async () => {
    await render();
    api.download.mockReturnValueOnce(
      new Observable<Blob>(subscriber => subscriber.error(new HttpErrorResponse({ status: 410 }))),
    );
    askForThePdf();

    finishTheFile();
    fixture.detectChanges();
    TestBed.tick();

    expect(bar().state()).toBe('idle');
    expect(bar().saved()).toBe(false);
    expect(files.saveBlob).not.toHaveBeenCalled();
  });

  it('saved_previousJobExpired_announcesSubsequentSuccessfulDownload', async () => {
    await render();
    api.download.mockReturnValueOnce(
      new Observable<Blob>(subscriber => subscriber.error(new HttpErrorResponse({ status: 410 }))),
    );
    askForThePdf();
    finishTheFile();
    fixture.detectChanges();
    TestBed.tick();
    expect(bar().saved()).toBe(false);

    // Ask for a second file after the first one expired
    const saved = new Subject<Blob>();
    api.download.mockReturnValueOnce(saved.asObservable());
    bar().downloadRequested.emit('CSV');
    requests.next(job({ jobId: 'job-2', format: 'CSV' }));
    fixture.detectChanges();
    tracking.next(job({ jobId: 'job-2', format: 'CSV', status: 'COMPLETED' }));
    fixture.detectChanges();
    TestBed.tick();
    saved.next(new Blob(['a,b']));
    fixture.detectChanges();

    expect(bar().state()).toBe('idle');
    expect(bar().saved()).toBe(true);
  });

  it('requestRefusedForHavingNoRows_showsTheMessageOfTheBackendAndAllowsAskingAgain', async () => {
    await render();
    const problem: ProblemDetails = {
      type: 'about:blank',
      title: 'Backend title',
      status: 422,
      detail: 'Backend technical detail',
      instance: '/backoffice/reports/exports',
      requestId: 'req-1',
      code: 'BACKOFFICE_EXPORT_NO_DATA',
      params: {},
      errors: [],
    };

    bar().downloadRequested.emit('CSV');
    requests.error(new ApiError(problem, null));
    fixture.detectChanges();

    expect(bar().state()).toBe('idle');
    expect(bar().error()).toBe(
      'No hay datos para exportar con esta selección. Elegí otro curso o ajustá los filtros del reporte.',
    );
    expect(bar().saved()).toBe(false);
  });

  it('requestFails_showsTheMessageAndAllowsAskingAgain', async () => {
    await render();

    bar().downloadRequested.emit('CSV');
    requests.error(new HttpErrorResponse({ status: 403 }));
    fixture.detectChanges();

    expect(bar().state()).toBe('idle');
    expect(bar().error()).toBe('No tenés acceso a los reportes de ese curso.');
  });

  it('course_ofTheReport_isLookedUpToNameTheFile', async () => {
    await render();

    expect([...requestCourses.mock.calls[0][0]]).toEqual(['CURS-2W2']);
  });

  it('course_wholePlatform_looksUpNothing', async () => {
    await render({ ...REPORT, courseId: null });

    expect(requestCourses).not.toHaveBeenCalled();
  });
});
