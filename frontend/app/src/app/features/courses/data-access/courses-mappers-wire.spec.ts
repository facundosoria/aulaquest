import { HttpClient, provideHttpClient, withInterceptors } from '@angular/common/http';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';
import { TestBed } from '@angular/core/testing';
import { firstValueFrom } from 'rxjs';
import { afterEach, beforeEach, describe, expect, it } from 'vitest';

import { caseConverterInterceptor } from '../../../core/interceptors/case-converter.interceptor';
import { CohortParticipant, getParticipantLastConnection } from './cohort-participant.models';
import { readCohortSettings } from './cohort-settings.models';
import { invalidFieldsOf } from './http-error.utils';

/**
 * The course mappers only read camelCase: these specs flush what the backend really sends
 * (snake_case) through the real case converter, so a mapper that drifts from the wire fails here.
 */
describe('course mappers on the wire (snake_case in, camelCase read)', () => {
  let http: HttpClient;
  let controller: HttpTestingController;

  beforeEach(() => {
    TestBed.configureTestingModule({
      providers: [
        provideHttpClient(withInterceptors([caseConverterInterceptor])),
        provideHttpClientTesting(),
      ],
    });
    http = TestBed.inject(HttpClient);
    controller = TestBed.inject(HttpTestingController);
  });

  afterEach(() => controller.verify());

  it('reads the settings of a course cohort sent in snake_case', async () => {
    const response = firstValueFrom(
      http.get<{ settings: Record<string, unknown> }>('/api/course/course-cohorts/c-1'),
    );
    controller.expectOne('/api/course/course-cohorts/c-1').flush({
      id: 'c-1',
      settings: {
        display_name: 'Programación IV - 2026',
        short_description: 'Angular y Spring',
        max_students: 40,
        invitation_link_ttl_hours: 48,
        registration_alert_days: 5,
        git_organization: 'tup-2026',
      },
    });

    const settings = readCohortSettings((await response).settings);

    expect(settings.displayName).toBe('Programación IV - 2026');
    expect(settings.shortDescription).toBe('Angular y Spring');
    expect(settings.maxStudents).toBe(40);
    expect(settings.invitationLinkTtlHours).toBe(48);
    expect(settings.registrationAlertDays).toBe(5);
    expect(settings.gitOrganization).toBe('tup-2026');
  });

  it('reads the last connection of a participant sent in snake_case', async () => {
    const response = firstValueFrom(
      http.get<CohortParticipant>('/api/course/course-cohorts/c-1/participants/p-1'),
    );
    controller.expectOne('/api/course/course-cohorts/c-1/participants/p-1').flush({
      id: 'p-1',
      user: { last_login_at: '2026-10-30T12:00:00Z' },
    });

    expect(getParticipantLastConnection(await response)).toBe('2026-10-30T12:00:00Z');
  });

  it('camelCases the rejected fields of a problem sent in snake_case', async () => {
    const response = firstValueFrom(
      http.post('/api/course/course-cohorts/c-1/credits', { studentIds: ['s-1'] }),
    ).catch((error: unknown) => error);
    const request = controller.expectOne('/api/course/course-cohorts/c-1/credits');

    expect(request.request.body).toEqual({ student_ids: ['s-1'] });

    request.flush(
      {
        type: 'about:blank',
        status: 400,
        code: 'VALIDATION_ERROR',
        errors: [{ field: 'student_ids', message: 'must not be empty' }],
      },
      { status: 400, statusText: 'Bad Request' },
    );

    expect([...invalidFieldsOf(await response)]).toEqual(['studentIds']);
  });
});
