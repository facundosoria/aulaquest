import { HttpErrorResponse, provideHttpClient, withInterceptors } from '@angular/common/http';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';
import { TestBed } from '@angular/core/testing';
import { firstValueFrom } from 'rxjs';
import { afterEach, beforeEach, describe, expect, it } from 'vitest';

import { caseConverterInterceptor } from '../../../../../core/interceptors/case-converter.interceptor';
import { environment } from '../../../../../../environments/environment';
import { MANUAL_ALERTS_ENDPOINT } from '../../14-alerts/data-access/alerts.models';
import { TeacherPanelService } from './teacher-panel.service';

/**
 * Route the Gateway serves for the manual notice: the Backoffice exposes it as a manual alert of the
 * course addressed to one student (`ManualAlertController`), not as a `/reports/notices` route.
 */
const NOTICES_URL = `${environment.apiUrl}${MANUAL_ALERTS_ENDPOINT}`;

/**
 * Cross-testing of S3-33 (Mateo), by Máximo: the manual notice through the real HttpClient and
 * the real case converter. The unit spec of the service stubs `HttpGenericService`, so it never
 * checks what travels; this spec checks the wire against `ManualAlertRequestDto` and
 * `ManualAlertResponseDto` of the backend.
 *
 * The reuse of the `Idempotency-Key` across a retry lives in the page, not in the service, so it
 * is covered by `teacher-panel-page.component.spec.ts` (`confirmRemindNotice_whenFailed_...`).
 */
describe('TeacherPanelService.sendManualNotice on the wire (cross-testing S3-33)', () => {
  let service: TeacherPanelService;
  let httpTesting: HttpTestingController;

  beforeEach(() => {
    TestBed.configureTestingModule({
      providers: [
        provideHttpClient(withInterceptors([caseConverterInterceptor])),
        provideHttpClientTesting(),
      ],
    });
    service = TestBed.inject(TeacherPanelService);
    httpTesting = TestBed.inject(HttpTestingController);
  });

  afterEach(() => {
    httpTesting.verify();
  });

  it('sendManualNotice_anyNotice_postsTheSnakeCaseBodyTheBackendValidates', () => {
    // GIVEN
    const courseId = 'COH-2026-1';
    const studentId = '0b6f6a1e-6d1c-4c52-9a52-6f2f7f4d1c11';

    // WHEN
    service.sendManualNotice(courseId, studentId, 'Refuerzo de recursión', 'key-1').subscribe();

    // THEN
    const request = httpTesting.expectOne(NOTICES_URL);
    expect(request.request.method).toBe('POST');
    // ManualAlertRequestDto reads course_id, title, message, recipients and student_ids.
    expect(request.request.body).toEqual({
      course_id: courseId,
      title: 'Aviso del docente',
      message: 'Refuerzo de recursión',
      recipients: 'SELECTED',
      student_ids: [studentId],
    });
    request.flush({});
  });

  it('sendManualNotice_anyNotice_sendsTheIdempotencyKeyHeaderAsIs', () => {
    // GIVEN
    const key = '5d2f7c1e-9a4b-4c3d-8e2f-1a2b3c4d5e6f';

    // WHEN
    service.sendManualNotice('COH-1', 'stu-1', 'Motivo', key).subscribe();

    // THEN: the header is not a body key, so the converter must leave its name and value alone
    const request = httpTesting.expectOne(NOTICES_URL);
    expect(request.request.headers.get('Idempotency-Key')).toBe(key);
    request.flush({});
  });

  it('sendManualNotice_snakeCaseAnswer_readsTheResultInCamelCase', async () => {
    // GIVEN
    const result = firstValueFrom(service.sendManualNotice('COH-1', 'stu-1', 'Motivo', 'key-2'));

    // WHEN: ManualAlertResponseDto as it travels
    httpTesting.expectOne(NOTICES_URL).flush({
      id: 'alert-9',
      course_id: 'COH-1',
      title: 'Aviso del docente',
      message: 'Motivo',
      recipients: 'SELECTED',
      notices_count: 1,
      created_by: 'prof-1',
      created_at: '2026-10-20T22:00:00Z',
      replayed: true,
    });

    // THEN
    expect(await result).toEqual({
      noticeId: 'alert-9',
      createdAt: '2026-10-20T22:00:00Z',
      replayed: true,
    });
  });

  it('sendManualNotice_reasonOverTheBackendLimit_sendsItWholeAndPropagatesTheHttpErrorResponse', async () => {
    // GIVEN one character over MESSAGE_MAX_LENGTH (450) of ManualAlertRequestDto
    const reason = 'x'.repeat(451);
    const result = firstValueFrom(service.sendManualNotice('COH-1', 'stu-1', reason, 'key-3'));

    // WHEN: the backend answers the ErrorApi of its limit
    const request = httpTesting.expectOne(NOTICES_URL);
    request.flush(
      {
        timestamp: '2026-10-20T22:00:00Z',
        status: 400,
        error: 'Bad Request',
        message: 'message must contain at most 450 characters',
      },
      { status: 400, statusText: 'Bad Request' },
    );

    // THEN: the front does not cut the reason, and the service lets the HttpErrorResponse with
    // the backend ErrorApi reach its caller. What the page does with it (a generic toast; the
    // backend message is shown by the global adminErrorInterceptor) is not checked here.
    expect((request.request.body as { message: string }).message).toBe(reason);
    const failure = await result.then(
      () => null,
      (error: unknown) => error,
    );
    expect(failure).toBeInstanceOf(HttpErrorResponse);
    expect((failure as HttpErrorResponse).status).toBe(400);
    const errorApi = (failure as HttpErrorResponse).error as { message: string };
    expect(errorApi.message).toBe('message must contain at most 450 characters');
  });
});
