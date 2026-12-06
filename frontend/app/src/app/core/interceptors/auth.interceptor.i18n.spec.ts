import { HttpClient, provideHttpClient, withInterceptors } from '@angular/common/http';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';
import { TestBed } from '@angular/core/testing';
import { Router } from '@angular/router';
import { afterEach, describe, expect, it, vi } from 'vitest';

import { AuthService } from '../auth/auth.service';
import { provideFakeI18n } from '../i18n/i18n-testing';
import { ERROR_MESSAGES } from '../models/problem-details.model';
import { ToastService } from '../services/toast.service';

import { authInterceptor } from './auth.interceptor';

describe('authInterceptor global toast localization', () => {
  let httpClient: HttpClient;
  let httpTestingController: HttpTestingController;
  let toastSpy: { error: ReturnType<typeof vi.fn> };

  function configure(dictionary: Record<string, string>): void {
    toastSpy = { error: vi.fn() };

    TestBed.configureTestingModule({
      providers: [
        provideHttpClient(withInterceptors([authInterceptor])),
        provideHttpClientTesting(),
        { provide: AuthService, useValue: { clearLocalSession: vi.fn() } },
        {
          provide: Router,
          useValue: {
            navigate: vi.fn(),
            navigateByUrl: vi.fn(),
            currentNavigation: (): null => null,
            url: '/p',
          },
        },
        { provide: ToastService, useValue: toastSpy },
        provideFakeI18n(dictionary),
      ],
    });

    httpClient = TestBed.inject(HttpClient);
    httpTestingController = TestBed.inject(HttpTestingController);
  }

  function flushProblem(slug: string, status: number, detail?: string): void {
    const req = httpTestingController.expectOne('/api/x');
    req.flush(
      { type: `https://api.example.com/errors/${slug}`, status, title: 'Title', detail },
      { status, statusText: 'Error' },
    );
  }

  afterEach(() => {
    httpTestingController.verify();
    TestBed.resetTestingModule();
    vi.restoreAllMocks();
  });

  it('shows the translated message for a slug the dictionary defines', () => {
    configure({ 'errors.byType.resource-not-found': 'Translated not found' });

    httpClient.get('/api/x').subscribe({ error: () => undefined });
    flushProblem('resource-not-found', 404);

    expect(toastSpy.error).toHaveBeenCalledWith('Translated not found');
  });

  it('falls back to the ApiError message when the dictionary has no entry', () => {
    configure({});

    httpClient.get('/api/x').subscribe({ error: () => undefined });
    flushProblem('resource-not-found', 404);

    expect(toastSpy.error).toHaveBeenCalledWith(ERROR_MESSAGES['resource-not-found']);
  });

  it('does not toast a slug the component handles inline', () => {
    configure({});

    httpClient.get('/api/x').subscribe({ error: () => undefined });
    flushProblem('duplicate-email', 409, 'duplicate key');

    expect(toastSpy.error).not.toHaveBeenCalled();
  });
});
