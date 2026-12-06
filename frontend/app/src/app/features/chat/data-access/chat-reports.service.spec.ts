import '@angular/compiler';
import { provideHttpClient, withInterceptors } from '@angular/common/http';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';
import { Injector } from '@angular/core';
import { TestBed } from '@angular/core/testing';
import { BrowserTestingModule, platformBrowserTesting } from '@angular/platform-browser/testing';
import { Observable, of } from 'rxjs';
import { afterEach, beforeEach, describe, expect, it } from 'vitest';

try {
  TestBed.initTestEnvironment(BrowserTestingModule, platformBrowserTesting());
} catch {
  // Already initialized by test runner
}

import { caseConverterInterceptor } from '../../../core/interceptors/case-converter.interceptor';
import { SKIP_ERROR_TOAST } from '../../../core/interceptors/auth.interceptor';
import { HttpGenericService } from '../../../core/http/http-generic.service';
import {
  type ChatReportCreatedResponse,
  type CreateChatReportPayload,
} from './chat-reports.models';
import { ChatReportsService } from './chat-reports.service';

class HttpGenericServiceStub {
  postEndpoint = '';
  postBody: unknown;

  post<T, B>(endpoint: string, body: B, _options?: unknown): Observable<T> {
    this.postEndpoint = endpoint;
    this.postBody = body;
    const response: ChatReportCreatedResponse = {
      incidentId: 'inc-1',
      messageId: 'msg-1',
      status: 'PENDING',
      reason: 'HARASSMENT',
      reportedAt: '2026-10-19T18:00:00Z',
    };
    return of(response as unknown as T);
  }
}

describe('ChatReportsService', () => {
  let service: ChatReportsService;
  let httpStub: HttpGenericServiceStub;

  beforeEach(() => {
    httpStub = new HttpGenericServiceStub();
    const injector = Injector.create({
      providers: [ChatReportsService, { provide: HttpGenericService, useValue: httpStub }],
    });
    service = injector.get(ChatReportsService);
  });

  it('submits a new report via POST to /notifications/chat/messages/:messageId/report', () => {
    const payload: CreateChatReportPayload = {
      reason: 'HARASSMENT',
      comment: 'Lenguaje agresivo.',
    };

    let result: ChatReportCreatedResponse | undefined;
    service.createReport('msg-1', payload).subscribe(res => {
      result = res;
    });

    expect(httpStub.postEndpoint).toBe('/notifications/chat/messages/msg-1/report');
    expect(httpStub.postBody).toEqual(payload);
    expect(result?.incidentId).toBe('inc-1');
    expect(result?.status).toBe('PENDING');
  });
});

describe('ChatReportsService HTTP wire integration', () => {
  let service: ChatReportsService;
  let http: HttpTestingController;

  beforeEach(() => {
    TestBed.configureTestingModule({
      providers: [
        provideHttpClient(withInterceptors([caseConverterInterceptor])),
        provideHttpClientTesting(),
      ],
    });
    service = TestBed.inject(ChatReportsService);
    http = TestBed.inject(HttpTestingController);
  });

  afterEach(() => {
    http.verify();
  });

  it('verifies real HTTP URL and POST method for reporting a message', () => {
    const payload: CreateChatReportPayload = {
      reason: 'HATE_SPEECH',
      comment: 'Mensaje de odio',
    };

    let response: ChatReportCreatedResponse | undefined;
    service.createReport('msg-456', payload).subscribe(res => {
      response = res;
    });

    const req = http.expectOne('/api/notifications/chat/messages/msg-456/report');
    expect(req.request.method).toBe('POST');
    expect(req.request.body).toEqual(payload);
    expect(req.request.context.get(SKIP_ERROR_TOAST)).toBe(true);

    req.flush({
      incident_id: 'inc-999',
      message_id: 'msg-456',
      status: 'PENDING',
      reason: 'HATE_SPEECH',
      reported_at: '2026-10-20T12:00:00Z',
    });

    expect(response).toEqual({
      incidentId: 'inc-999',
      messageId: 'msg-456',
      status: 'PENDING',
      reason: 'HATE_SPEECH',
      reportedAt: '2026-10-20T12:00:00Z',
    });
  });
});
