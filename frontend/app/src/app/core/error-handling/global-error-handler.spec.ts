import { TestBed } from '@angular/core/testing';
import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest';

import { provideFakeI18n } from '../i18n/i18n-testing';
import { LoggerService } from '../logger/logger.service';
import { ApiError, ProblemDetails } from '../models/problem-details.model';
import { ToastService } from '../services/toast.service';

import { GlobalErrorHandler } from './global-error-handler';

describe('GlobalErrorHandler', () => {
  let handler: GlobalErrorHandler;
  let loggerSpy: { error: ReturnType<typeof vi.fn> };
  let toastSpy: { error: ReturnType<typeof vi.fn> };

  const problem: ProblemDetails = {
    type: 'https://api.example.com/errors/validation',
    title: 'Validation',
    status: 400,
    detail: 'The field is required',
    instance: '/api/profile',
    requestId: 'req-1',
  };

  beforeEach(() => {
    loggerSpy = { error: vi.fn() };
    toastSpy = { error: vi.fn() };

    TestBed.configureTestingModule({
      providers: [
        GlobalErrorHandler,
        { provide: LoggerService, useValue: loggerSpy },
        { provide: ToastService, useValue: toastSpy },
        provideFakeI18n({ 'errors.unhandled': 'The app failed. Reload the page.' }),
      ],
    });

    handler = TestBed.inject(GlobalErrorHandler);
  });

  afterEach(() => {
    TestBed.resetTestingModule();
    vi.restoreAllMocks();
  });

  it('logs the error and shows the translated fallback toast', () => {
    handler.handleError(new Error('boom'));

    expect(loggerSpy.error).toHaveBeenCalledWith('Unhandled application error', expect.any(Error));
    expect(toastSpy.error).toHaveBeenCalledWith('The app failed. Reload the page.');
  });

  it('logs but does not toast an error already surfaced as ApiError', () => {
    handler.handleError(new ApiError(problem, 'validation'));

    expect(loggerSpy.error).toHaveBeenCalledTimes(1);
    expect(toastSpy.error).not.toHaveBeenCalled();
  });

  it('logs but does not toast a resource error that wraps an ApiError', () => {
    const resourceError = new Error('Resource is currently in an error state', {
      cause: new ApiError(problem, 'validation'),
    });

    handler.handleError(resourceError);

    expect(loggerSpy.error).toHaveBeenCalledTimes(1);
    expect(toastSpy.error).not.toHaveBeenCalled();
  });

  it('toasts a resource error whose cause is not an ApiError', () => {
    handler.handleError(new Error('Resource failed', { cause: new TypeError('bad payload') }));

    expect(toastSpy.error).toHaveBeenCalledWith('The app failed. Reload the page.');
  });

  it('logs but does not toast an aborted operation', () => {
    handler.handleError(new DOMException('The operation was aborted.', 'AbortError'));

    expect(loggerSpy.error).toHaveBeenCalledTimes(1);
    expect(toastSpy.error).not.toHaveBeenCalled();
  });

  it('toasts a DOMException that is not a cancellation', () => {
    handler.handleError(new DOMException('Quota exceeded', 'QuotaExceededError'));

    expect(toastSpy.error).toHaveBeenCalledWith('The app failed. Reload the page.');
  });

  it('shows a single toast for errors within the cooldown window', () => {
    const now = vi.spyOn(Date, 'now').mockReturnValue(10_000);

    handler.handleError(new Error('first'));
    handler.handleError(new Error('second'));

    expect(toastSpy.error).toHaveBeenCalledTimes(1);
    now.mockRestore();
  });

  it('shows the toast again once the cooldown has elapsed', () => {
    const now = vi.spyOn(Date, 'now').mockReturnValue(10_000);
    handler.handleError(new Error('first'));

    now.mockReturnValue(20_000);
    handler.handleError(new Error('second'));

    expect(toastSpy.error).toHaveBeenCalledTimes(2);
    now.mockRestore();
  });
});
