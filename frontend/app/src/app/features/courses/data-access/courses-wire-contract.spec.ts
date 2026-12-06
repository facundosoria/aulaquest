import { provideHttpClient, withInterceptors } from '@angular/common/http';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';
import { ApplicationRef } from '@angular/core';
import { TestBed } from '@angular/core/testing';

import { provideSpanishI18n } from '../../../core/i18n/i18n-testing';
import { caseConverterInterceptor } from '../../../core/interceptors/case-converter.interceptor';
import { isCohortAuthoringAvailable, type CloneCourseCohortResult } from './course-cohort.models';
import { CoursesService } from './courses.service';
import { DEFAULT_SECTION_SETTINGS } from './section.models';
import { SectionRestrictionsService } from './section-restrictions.service';
import { SectionsService } from './sections.service';

/**
 * Pins the courses wire contract with the real caseConverterInterceptor:
 * every request body leaves as snake_case and every response is read as camelCase.
 */
describe('courses wire contract (snake_case)', () => {
  let controller: HttpTestingController;

  beforeEach(() => {
    TestBed.configureTestingModule({
      providers: [
        provideSpanishI18n(),
        provideHttpClient(withInterceptors([caseConverterInterceptor])),
        provideHttpClientTesting(),
      ],
    });
    controller = TestBed.inject(HttpTestingController);
  });

  afterEach(() => controller.verify());

  it('sends the Course Base creation body as snake_case', () => {
    TestBed.inject(CoursesService)
      .createCourseBase({ institutionId: 'inst-1', name: 'Programación IV' })
      .subscribe();

    const req = controller.expectOne('/api/course/course-base');
    expect(req.request.body).toEqual({ institution_id: 'inst-1', name: 'Programación IV' });
    req.flush({});
  });

  it('sends the Course Cohort creation body as snake_case', () => {
    TestBed.inject(CoursesService)
      .createCourseCohort({
        courseBaseId: 'course-1',
        startDate: '2026-04-01',
        endDate: '2026-07-31',
        professorId: 'prof-1',
      })
      .subscribe();

    const req = controller.expectOne('/api/course/course-cohorts');
    expect(req.request.body).toEqual({
      course_base_id: 'course-1',
      start_date: '2026-04-01',
      end_date: '2026-07-31',
      professor_id: 'prof-1',
    });
    req.flush({});
  });

  it('serializes clone inheritance flags and reads the created cohort with exact ID maps', () => {
    let result: CloneCourseCohortResult | undefined;

    TestBed.inject(CoursesService)
      .cloneCourseCohort('origin-1', {
        startDate: '2026-08-01',
        endDate: '2026-12-01',
        name: 'Comisión Clonada',
        inheritSections: true,
        inheritMaterials: true,
        inheritRestrictions: true,
      })
      .subscribe(value => (result = value));

    const req = controller.expectOne('/api/course/course-cohorts/origin-1/clone');
    expect(req.request.method).toBe('POST');
    expect(req.request.body).toEqual({
      start_date: '2026-08-01',
      end_date: '2026-12-01',
      name: 'Comisión Clonada',
      inherit_sections: true,
      inherit_materials: true,
      inherit_restrictions: true,
    });
    req.flush(
      {
        cohort: {
          id: 'destination-1',
          course_base_id: 'base-1',
          status: 'DRAFT',
          start_date: '2026-08-01',
          end_date: '2026-12-01',
        },
        section_id_map: { 'section-origin-1': 'section-destination-1' },
        material_id_map: { 'material-origin-1': 'material-destination-1' },
      },
      { status: 201, statusText: 'Created' },
    );

    expect(result).toEqual({
      id: 'destination-1',
      courseBaseId: 'base-1',
      status: 'DRAFT',
      startDate: '2026-08-01',
      endDate: '2026-12-01',
      cohort: {
        id: 'destination-1',
        courseBaseId: 'base-1',
        status: 'DRAFT',
        startDate: '2026-08-01',
        endDate: '2026-12-01',
      },
      sectionIdMap: { 'section-origin-1': 'section-destination-1' },
      materialIdMap: { 'material-origin-1': 'material-destination-1' },
    });
  });

  it('sends the professor invitation body as snake_case', () => {
    TestBed.inject(CoursesService)
      .inviteProfessor('cohort-1', { professorId: 'prof-001', rol: 'PROFESSOR_READ_ONLY' })
      .subscribe();

    const req = controller.expectOne('/api/course/course-cohorts/cohort-1/professors');
    expect(req.request.body).toEqual({ professor_id: 'prof-001', rol: 'PROFESSOR_READ_ONLY' });
    req.flush({});
  });

  it('sends the cohort configuration PATCH body as snake_case', () => {
    TestBed.inject(CoursesService)
      .updateCohortConfiguration('cohort-1', {
        endDate: '2026-08-15',
        settings: { displayName: 'Comisión 1' },
      })
      .subscribe();

    const req = controller.expectOne('/api/course/course-cohorts/cohort-1');
    expect(req.request.body).toEqual({
      end_date: '2026-08-15',
      settings: { display_name: 'Comisión 1' },
    });
    req.flush({});
  });

  it('sends the new subject of the cohort as course_base_id and reads it back', () => {
    let result: { courseBaseId?: string; courseBaseName?: string } | undefined;
    TestBed.inject(CoursesService)
      .updateCohortConfiguration('cohort-1', { courseBaseId: 'base-eng' })
      .subscribe(updated => (result = updated));

    const req = controller.expectOne('/api/course/course-cohorts/cohort-1');
    expect(req.request.method).toBe('PATCH');
    expect(req.request.body).toEqual({ course_base_id: 'base-eng' });
    req.flush({ id: 'cohort-1', course_base_id: 'base-eng', course_base_name: 'Inglés I' });

    expect(result?.courseBaseId).toBe('base-eng');
    expect(result?.courseBaseName).toBe('Inglés I');
  });

  it('sends the authoring preference as snake_case and reads it back', () => {
    let result: { aiEnabled?: boolean; authoringEnabled?: boolean } | undefined;
    TestBed.inject(CoursesService)
      .updateCohortConfiguration('cohort-1', { authoringEnabled: true })
      .subscribe(value => (result = value));

    const req = controller.expectOne('/api/course/course-cohorts/cohort-1');
    expect(req.request.method).toBe('PATCH');
    expect(req.request.body).toEqual({ authoring_enabled: true });
    req.flush({ id: 'cohort-1', ai_enabled: false, authoring_enabled: true });

    expect(result?.aiEnabled).toBe(false);
    expect(result?.authoringEnabled).toBe(true);
  });

  it('reads a missing or false authoring flag without inventing availability', () => {
    let missing: { authoringEnabled?: boolean } | undefined;
    TestBed.inject(CoursesService)
      .updateCohortConfiguration('cohort-1', { authoringEnabled: false })
      .subscribe(value => (missing = value));

    controller
      .expectOne('/api/course/course-cohorts/cohort-1')
      .flush({ id: 'cohort-1', ai_enabled: true });
    expect(missing?.authoringEnabled).toBeUndefined();

    let disabled: { id?: string; aiEnabled?: boolean; authoringEnabled?: boolean } | undefined;
    TestBed.inject(CoursesService)
      .updateCohortConfiguration('cohort-1', { aiEnabled: true })
      .subscribe(value => (disabled = value));

    controller
      .expectOne('/api/course/course-cohorts/cohort-1')
      .flush({ id: 'cohort-1', ai_enabled: true, authoring_enabled: false });
    expect(disabled).toEqual({ id: 'cohort-1', aiEnabled: true, authoringEnabled: false });
  });

  it('keeps a null authoring flag fail-closed at the wire boundary', () => {
    let result: { aiEnabled?: boolean | null; authoringEnabled?: boolean | null } | undefined;
    TestBed.inject(CoursesService)
      .updateCohortConfiguration('cohort-1', { authoringEnabled: true })
      .subscribe(value => (result = value));

    const req = controller.expectOne('/api/course/course-cohorts/cohort-1');
    expect(req.request.body).toEqual({ authoring_enabled: true });
    req.flush({ id: 'cohort-1', ai_enabled: true, authoring_enabled: null });

    expect(result?.authoringEnabled).toBeNull();
    expect(isCohortAuthoringAvailable(result)).toBe(false);
  });

  it('sends the section creation body as snake_case', () => {
    TestBed.inject(SectionsService)
      .createSection('cohort-1', { title: 'Nueva', isVisible: false })
      .subscribe();

    const req = controller.expectOne('/api/course/course-cohorts/cohort-1/sections');
    expect(req.request.body).toEqual({ title: 'Nueva', is_visible: false });
    req.flush({});
  });

  it('sends the section reorder body as snake_case', () => {
    TestBed.inject(SectionsService).reorderSections('cohort-1', ['a', 'b']).subscribe();

    const req = controller.expectOne('/api/course/course-cohorts/cohort-1/sections/order');
    expect(req.request.body).toEqual({ ordered_section_ids: ['a', 'b'] });
    req.flush({ content: [] });
  });

  it('sends section settings with MARKDOWN content format as snake_case', () => {
    TestBed.inject(SectionsService)
      .replaceSectionSettings('sec-1', 2, {
        ...DEFAULT_SECTION_SETTINGS,
        content: { format: 'MARKDOWN', html: '# Guía de estudio' },
      })
      .subscribe();

    const req = controller.expectOne('/api/course/course-sections/sec-1/settings');
    const body = req.request.body as { content?: { format?: string; html?: string } };
    expect(body.content).toEqual({ format: 'MARKDOWN', html: '# Guía de estudio' });
    req.flush({});
  });

  it('sends the section restrictions body as snake_case', () => {
    TestBed.inject(SectionRestrictionsService)
      .replaceRestrictions('section-1', {
        operator: 'ALL',
        onUnmet: 'LOCKED',
        conditions: [{ type: 'SECTION_COMPLETED', requiredSectionId: 'sec-2' }],
      })
      .subscribe();

    const req = controller.expectOne('/api/course/course-sections/section-1/restrictions');
    expect(req.request.body).toEqual({
      operator: 'ALL',
      on_unmet: 'LOCKED',
      conditions: [{ type: 'SECTION_COMPLETED', required_section_id: 'sec-2' }],
    });
    req.flush({});
  });

  it('reads a snake_case response as camelCase', () => {
    let result: { institutionId?: string } | undefined;
    TestBed.inject(CoursesService)
      .createCourseBase({ institutionId: 'inst-1', name: 'x' })
      .subscribe(r => (result = r as { institutionId?: string }));

    controller.expectOne('/api/course/course-base').flush({ institution_id: 'inst-1' });
    expect(result?.institutionId).toBe('inst-1');
  });

  it('sends the invitation resend body as snake_case', () => {
    TestBed.inject(CoursesService)
      .resendInvitations('cohort-1', ['entry-1', 'entry-2'])
      .subscribe();

    const req = controller.expectOne('/api/course/course-cohorts/cohort-1/invitations/resend');
    expect(req.request.body).toEqual({ roster_entry_ids: ['entry-1', 'entry-2'] });
    req.flush({ resent: 2, rejected: [] });
  });

  it('sends the bulk invitation body as snake_case', () => {
    TestBed.inject(CoursesService).sendPendingInvitations('cohort-1').subscribe();

    const req = controller.expectOne('/api/course/course-cohorts/cohort-1/invitations/send');
    expect(req.request.body).toEqual({});
    req.flush({ invited: 3 });
  });

  it('reads the invitation roster resource as camelCase and keeps the camelCase filter', async () => {
    const roster = TestBed.runInInjectionContext(() =>
      TestBed.inject(CoursesService).getCohortInvitationRosterResource(
        () => 'cohort-1',
        () => 'ana',
        () => 1,
        () => 20,
        () => 'FAILED',
      ),
    );
    TestBed.tick();

    controller
      .expectOne(
        '/api/course/course-cohorts/cohort-1/students?page=1&size=20&search=ana&invitationStatus=FAILED',
      )
      .flush({
        content: [
          {
            id: 'entry-1',
            student_number: '12345',
            institutional_email: 'usuario14@example.com',
            first_name: 'Ana',
            last_name: 'Paz',
            invitation_status: 'FAILED',
            invitation_kind: 'NEW',
            last_sent_at: '2026-10-06T12:00:00Z',
            link_expires_at: '2026-10-13T12:00:00Z',
            link_expired: false,
            send_attempts: 2,
          },
        ],
        page: 1,
        size: 20,
        total_elements: 1,
        total_pages: 1,
      });
    await TestBed.inject(ApplicationRef).whenStable();

    expect(roster.value()).toEqual({
      content: [
        {
          id: 'entry-1',
          studentNumber: '12345',
          institutionalEmail: 'usuario14@example.com',
          firstName: 'Ana',
          lastName: 'Paz',
          invitationStatus: 'FAILED',
          invitationKind: 'NEW',
          lastSentAt: '2026-10-06T12:00:00Z',
          linkExpiresAt: '2026-10-13T12:00:00Z',
          linkExpired: false,
          sendAttempts: 2,
        },
      ],
      page: 1,
      size: 20,
      totalElements: 1,
      totalPages: 1,
    });
  });

  it('reads the invitation summary counters as camelCase', async () => {
    const summary = TestBed.runInInjectionContext(() =>
      TestBed.inject(CoursesService).getInvitationSummaryResource(() => 'cohort-1'),
    );
    TestBed.tick();

    controller.expectOne('/api/course/course-cohorts/cohort-1/invitations/summary').flush({
      total: 10,
      counts: { SENT: 4, FAILED: 1 },
      expired_count: 2,
      registration_alert_days: 7,
      unfinished_after_alert_days: 3,
    });
    await TestBed.inject(ApplicationRef).whenStable();

    expect(summary.value()).toEqual({
      total: 10,
      counts: { SENT: 4, FAILED: 1 },
      expiredCount: 2,
      registrationAlertDays: 7,
      unfinishedAfterAlertDays: 3,
    });
  });

  it('downloads the invitation report CSV with the status filter and keeps the Blob', () => {
    let result: Blob | undefined;
    TestBed.inject(CoursesService)
      .exportInvitationReportCsv('cohort-1')
      .subscribe(value => (result = value));

    const req = controller.expectOne(
      request =>
        request.url ===
          '/api/course/course-cohorts/cohort-1/invitations/report/csv?status=FAILED%2CBOUNCED' &&
        request.method === 'GET',
    );
    expect(req.request.responseType).toBe('blob');
    const payload = new Blob(['institutional_email\n'], { type: 'text/csv' });
    req.flush(payload);

    expect(result).toBe(payload);
  });
});
