import { provideHttpClient, withInterceptors } from '@angular/common/http';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';
import { TestBed } from '@angular/core/testing';
import { Router } from '@angular/router';
import { vi } from 'vitest';

import { AuthService } from '../../../../../core/auth/auth.service';
import { HttpGenericService } from '../../../../../core/http/http-generic.service';
import { provideFakeI18n } from '../../../../../core/i18n/i18n-testing';
import {
  authInterceptor,
  SKIP_ERROR_TOAST,
} from '../../../../../core/interceptors/auth.interceptor';
import { caseConverterInterceptor } from '../../../../../core/interceptors/case-converter.interceptor';
import { ToastService } from '../../../../../core/services/toast.service';
import { TokenStoreService } from '../../../../../core/services/token-store.service';
import type { NotebookPdfSettings } from './notebook-pdf-settings.models';
import type { NotebookSettings } from './notebook-settings.models';
import { NotebookSettingsService } from './notebook-settings.service';

const URL = '/api/llm/admin/notebook/settings';
const PDF_URL = '/api/llm/admin/notebook/settings/pdf';

const values = {
  notebook_enabled: true,
  student_key_enabled: false,
  questions: { period: 'WEEKLY', limit: 200, reset_day: 1, reset_hour: 8, reset_minute: 30 },
  files: { max_files: 10, max_file_mb: 20, max_links_and_notes: 8 },
  teacher_limits: {
    questions: { daily: 200, weekly: 1000, monthly: 3000 },
    max_files: 50,
    max_file_mb: 24,
    max_links_and_notes: 30,
  },
};

const body = {
  ...values,
  service_defaults: values,
  technical: { max_file_mb: 24, max_files: 500, max_questions: 100000, max_links_and_notes: 500 },
  customized_courses: ['course-1'],
  updated_at: '2026-11-20T12:00:00Z',
  updated_by: 'admin-1',
};

describe('NotebookSettingsService', () => {
  let service: NotebookSettingsService;
  let http: HttpTestingController;

  beforeEach(() => {
    TestBed.configureTestingModule({
      providers: [
        provideHttpClient(withInterceptors([authInterceptor, caseConverterInterceptor])),
        provideHttpClientTesting(),
        HttpGenericService,
        provideFakeI18n(),
        { provide: AuthService, useValue: { clearLocalSession: vi.fn() } },
        { provide: Router, useValue: { url: '/admin', navigate: vi.fn(), navigateByUrl: vi.fn() } },
        { provide: TokenStoreService, useValue: { patchClaims: vi.fn() } },
        { provide: ToastService, useValue: { error: vi.fn() } },
      ],
    });
    http = TestBed.inject(HttpTestingController);
    service = TestBed.inject(NotebookSettingsService);
  });

  afterEach(() => http.verify());

  it('reads the settings quietly and keeps the period keys of the teacher limits', () => {
    let result: NotebookSettings | undefined;
    service.settings().subscribe(value => (result = value));

    const request = http.expectOne(URL);
    expect(request.request.method).toBe('GET');
    expect(request.request.context.get(SKIP_ERROR_TOAST)).toBe(true);
    request.flush(body);

    expect(result?.questions.resetDay).toBe(1);
    expect(result?.teacherLimits.questions.weekly).toBe(1000);
    expect(result?.serviceDefaults.files.maxFiles).toBe(10);
    expect(result?.technical.maxQuestions).toBe(100000);
    expect(result?.files.maxLinksAndNotes).toBe(8);
    expect(result?.teacherLimits.maxLinksAndNotes).toBe(30);
    expect(result?.customizedCourses).toEqual(['course-1']);
  });

  it('sends only the editable values, in snake_case, and returns the stored settings', () => {
    let result: NotebookSettings | undefined;
    const settings = {
      notebookEnabled: true,
      studentKeyEnabled: false,
      questions: { period: 'WEEKLY', limit: 200, resetDay: 1, resetHour: 8, resetMinute: 30 },
      files: { maxFiles: 10, maxFileMb: 20, maxLinksAndNotes: 8 },
      teacherLimits: {
        questions: { daily: 200, weekly: 1000, monthly: 3000 },
        maxFiles: 50,
        maxFileMb: 24,
        maxLinksAndNotes: 30,
      },
      updatedAt: null,
    } as const;
    service.save(settings).subscribe(value => (result = value));

    const request = http.expectOne(URL);
    expect(request.request.method).toBe('PUT');
    expect(request.request.context.get(SKIP_ERROR_TOAST)).toBe(true);
    expect(request.request.body).toEqual(values);
    request.flush(body);

    expect(result?.updatedBy).toBe('admin-1');
  });

  it('reads the PDF summaries quietly, with the read-only fields when they come', () => {
    let result: NotebookPdfSettings | undefined;
    service.pdfSettings().subscribe(value => (result = value));

    const request = http.expectOne(PDF_URL);
    expect(request.request.method).toBe('GET');
    expect(request.request.context.get(SKIP_ERROR_TOAST)).toBe(true);
    request.flush({
      pdf_enabled: true,
      pdf_max_pages: 12,
      service_enabled: false,
      technical_max_pages: 100,
    });

    expect(result).toEqual({
      pdfEnabled: true,
      pdfMaxPages: 12,
      serviceEnabled: false,
      technicalMaxPages: 100,
    });
  });

  it('sends only the two PDF values, in snake_case, and returns what was stored', () => {
    let result: NotebookPdfSettings | undefined;
    service
      .savePdf({
        pdfEnabled: true,
        pdfMaxPages: 8,
        serviceEnabled: true,
        technicalMaxPages: 100,
      } as NotebookPdfSettings)
      .subscribe(value => (result = value));

    const request = http.expectOne(PDF_URL);
    expect(request.request.method).toBe('PUT');
    expect(request.request.context.get(SKIP_ERROR_TOAST)).toBe(true);
    expect(request.request.body).toEqual({ pdf_enabled: true, pdf_max_pages: 8 });
    request.flush({ pdf_enabled: true, pdf_max_pages: 8 });

    expect(result).toEqual({ pdfEnabled: true, pdfMaxPages: 8 });
  });
});
