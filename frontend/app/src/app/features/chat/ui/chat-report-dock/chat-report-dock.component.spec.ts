import '@angular/compiler';
import { HttpErrorResponse } from '@angular/common/http';
import { ComponentFixture, TestBed } from '@angular/core/testing';
import { BrowserTestingModule, platformBrowserTesting } from '@angular/platform-browser/testing';
import { of, throwError } from 'rxjs';
import { beforeEach, describe, expect, it, vi } from 'vitest';

try {
  TestBed.initTestEnvironment(BrowserTestingModule, platformBrowserTesting());
} catch {
  // Already initialized by test runner
}

import { provideSpanishI18n } from '../../../../core/i18n/i18n-testing';
import { ApiError } from '../../../../core/models/problem-details.model';
import { ToastService } from '../../../../core/services/toast.service';
import { ChatReportCreatedResponse } from '../../data-access/chat-reports.models';
import { ChatReportsService } from '../../data-access/chat-reports.service';
import { ChatReportDockComponent } from './chat-report-dock.component';

describe('ChatReportDockComponent', () => {
  let fixture: ComponentFixture<ChatReportDockComponent>;
  let component: ChatReportDockComponent;

  const mockToast = {
    success: vi.fn(),
    error: vi.fn(),
  };

  const mockReportsService = {
    createReport: vi.fn(),
  };

  beforeEach(async () => {
    vi.clearAllMocks();
    TestBed.resetTestingModule();
    await TestBed.configureTestingModule({
      imports: [ChatReportDockComponent],
      providers: [
        provideSpanishI18n(),
        { provide: ToastService, useValue: mockToast },
        { provide: ChatReportsService, useValue: mockReportsService },
      ],
    }).compileComponents();

    fixture = TestBed.createComponent(ChatReportDockComponent);
    component = fixture.componentInstance;
    fixture.detectChanges();
  });

  it('opens report modal with valid message ID', () => {
    component.open('msg-101');

    expect(component.targetMessageId()).toBe('msg-101');
    expect(component.error()).toBe('');
  });

  it('ignores open request when message ID is empty', () => {
    component.open('');

    expect(component.targetMessageId()).toBeNull();
  });

  it('closes modal when not submitting', () => {
    component.open('msg-101');
    component.close();

    expect(component.targetMessageId()).toBeNull();
  });

  it('prevents closing while submission is in progress', () => {
    component.open('msg-101');
    component.submitting.set(true);
    component.close();

    expect(component.targetMessageId()).toBe('msg-101');
  });

  it('submits report successfully, notifies user and marks message as reported', () => {
    const successResponse: ChatReportCreatedResponse = {
      incidentId: 'inc-1',
      messageId: 'msg-101',
      status: 'PENDING',
      reason: 'HARASSMENT',
      reportedAt: '2026-10-19T14:30:00Z',
    };
    mockReportsService.createReport.mockReturnValue(of(successResponse));

    component.open('msg-101');
    component.submit({
      messageId: 'msg-101',
      payload: { reason: 'HARASSMENT', comment: 'Bullying text' },
    });

    expect(mockReportsService.createReport).toHaveBeenCalledWith('msg-101', {
      reason: 'HARASSMENT',
      comment: 'Bullying text',
    });
    expect(mockToast.success).toHaveBeenCalledWith(
      'El mensaje fue reportado y está siendo evaluado por moderación.',
    );
    expect(component.targetMessageId()).toBeNull();
    expect(component.isReported('msg-101')).toBe(true);
    expect(component.submitting()).toBe(false);
  });

  it('handles 409 conflict by marking as reported and showing conflict error', () => {
    const conflictError = new HttpErrorResponse({ status: 409, statusText: 'Conflict' });
    mockReportsService.createReport.mockReturnValue(throwError(() => conflictError));

    component.open('msg-102');
    component.submit({
      messageId: 'msg-102',
      payload: { reason: 'SPAM' },
    });

    expect(component.error()).toBe(
      'Este mensaje ya fue reportado previamente y se encuentra en revisión.',
    );
    expect(component.isReported('msg-102')).toBe(true);
    expect(component.submitting()).toBe(false);
  });

  it('handles ApiError 409 conflict correctly', () => {
    const apiError = new ApiError(
      {
        type: 'https://api.example.com/errors/conflict',
        title: 'Conflict',
        status: 409,
        detail: 'Already reported',
        instance: '/messages/msg-102/report',
        requestId: 'req-1',
      },
      'conflict',
    );
    mockReportsService.createReport.mockReturnValue(throwError(() => apiError));

    component.open('msg-102');
    component.submit({
      messageId: 'msg-102',
      payload: { reason: 'SPAM' },
    });

    expect(component.error()).toBe(
      'Este mensaje ya fue reportado previamente y se encuentra en revisión.',
    );
    expect(component.isReported('msg-102')).toBe(true);
    expect(component.submitting()).toBe(false);
    expect(component.submitting()).toBe(false);
  });

  it('handles generic error without marking as reported so user can retry', () => {
    const serverError = new HttpErrorResponse({ status: 500, statusText: 'Server Error' });
    mockReportsService.createReport.mockReturnValue(throwError(() => serverError));

    component.open('msg-103');
    component.submit({
      messageId: 'msg-103',
      payload: { reason: 'OTHER' },
    });

    expect(component.error()).toBe(
      'Ocurrió un error al enviar el reporte. Por favor, intentá nuevamente.',
    );
    expect(component.isReported('msg-103')).toBe(false);
    expect(component.submitting()).toBe(false);
  });

  it('prevents opening a message that is already reported', () => {
    mockReportsService.createReport.mockReturnValue(
      of({
        incidentId: 'inc-1',
        messageId: 'msg-101',
        status: 'PENDING',
        reason: 'HARASSMENT',
        reportedAt: '2026-10-19T14:30:00Z',
      }),
    );

    component.open('msg-101');
    component.submit({ messageId: 'msg-101', payload: { reason: 'HARASSMENT' } });

    // Attempt to open again
    component.open('msg-101');
    expect(component.targetMessageId()).toBeNull();
  });
});
