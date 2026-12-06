import { signal, WritableSignal } from '@angular/core';
import { TestBed } from '@angular/core/testing';
import { Observable, of, Subject, throwError } from 'rxjs';

import { AuthService } from '../../../core/auth/auth.service';
import { provideSpanishI18n, spanishI18n } from '../../../core/i18n/i18n-testing';
import { ApiError, ProblemDetails } from '../../../core/models/problem-details.model';
import { Capability, PermissionsService } from '../../../core/services/permissions.service';
import { User } from '../../auth/data-access/auth.models';

import { CohortContextFacade, isCohortStudent } from './cohort-context.facade';
import { CohortFacade } from './cohort.facade';
import { CohortMembershipResponse, CourseCohortDetail } from './cohort-detail.models';
import { CohortRole, CourseCohortResponse } from './course-cohort.models';
import { CoursesService } from './courses.service';

const es = spanishI18n();

function problemDetail(detail: string): ProblemDetails {
  return {
    type: 'https://api.utn.edu.ar/problems/validation',
    title: 'Validation failed',
    status: 400,
    detail,
    instance: '/course/course-cohorts/cohort-100/invitation-code',
    requestId: 'req-1',
  };
}

class CoursesServiceStub {
  cohortByIdResponse: Observable<CourseCohortDetail> = of({} as CourseCohortDetail);
  regenerateResponse: Observable<CourseCohortResponse> = of({} as CourseCohortResponse);
  lastRequestedId = '';
  callCount = 0;

  getCohortById(id: string): Observable<CourseCohortDetail> {
    this.lastRequestedId = id;
    this.callCount++;
    return this.cohortByIdResponse;
  }

  getCohortByIdProgressively(id: string): Observable<CourseCohortDetail> {
    return this.getCohortById(id);
  }

  regenerateCalls = 0;

  regenerateInvitationCode(): Observable<CourseCohortResponse> {
    this.regenerateCalls++;
    return this.regenerateResponse;
  }

  setCodeResponse: Observable<CourseCohortResponse> = of({} as CourseCohortResponse);
  setCodeCalls: { cohortId: string; code: string }[] = [];

  setInvitationCode(cohortId: string, code: string): Observable<CourseCohortResponse> {
    this.setCodeCalls.push({ cohortId, code });
    return this.setCodeResponse;
  }
}

class AuthServiceStub {
  readonly currentUser: WritableSignal<User | null> = signal<User | null>(null);
}

class CohortFacadeStub {
  updates: { cohortId: string; code: string }[] = [];

  updateInvitationCode(cohortId: string, code: string): void {
    this.updates.push({ cohortId, code });
  }
}

describe('CohortContextFacade', () => {
  let facade: CohortContextFacade;
  let coursesService: CoursesServiceStub;
  let cohortFacade: CohortFacadeStub;
  let authStub: AuthServiceStub;
  let grantedCapabilities: WritableSignal<ReadonlySet<Capability>>;
  /** Grants a capability through a signal, so computed permissions read it again. */
  const grant = (capability: Capability): void =>
    grantedCapabilities.update(granted => new Set([...granted, capability]));

  const mockCohort: CourseCohortDetail = {
    id: 'cohort-100',
    courseBaseId: 'base-1',
    courseBaseName: 'Programación IV',
    status: 'ACTIVE',
    startDate: '2026-03-01',
    endDate: '2026-07-15',
    invitationCode: 'INV-100',
    professorRole: 'PROFESSOR',
  };

  beforeEach(() => {
    coursesService = new CoursesServiceStub();
    cohortFacade = new CohortFacadeStub();
    authStub = new AuthServiceStub();
    grantedCapabilities = signal<ReadonlySet<Capability>>(new Set<Capability>());

    TestBed.configureTestingModule({
      providers: [
        provideSpanishI18n(),
        CohortContextFacade,
        { provide: CoursesService, useValue: coursesService },
        { provide: CohortFacade, useValue: cohortFacade },
        { provide: AuthService, useValue: authStub },
        {
          provide: PermissionsService,
          useValue: {
            can: (capability: Capability): boolean => grantedCapabilities().has(capability),
          },
        },
      ],
    });

    facade = TestBed.inject(CohortContextFacade);
  });

  it('initializes with default empty values', () => {
    expect(facade.cohort()).toBeNull();
    expect(facade.membership()).toBeNull();
    expect(facade.isLoading()).toBe(false);
    expect(facade.error()).toBeNull();
    expect(facade.isLoaded()).toBe(false);
  });

  it('loads cohort details successfully', () => {
    coursesService.cohortByIdResponse = of(mockCohort);

    facade.loadCohort('cohort-100');

    expect(coursesService.lastRequestedId).toBe('cohort-100');
    expect(facade.cohort()).toEqual(mockCohort);
    expect(facade.isLoaded()).toBe(true);
    expect(facade.isLoading()).toBe(false);
    expect(facade.error()).toBeNull();
  });

  it('publishes the base cohort before enrichment and ignores stale enrichment', () => {
    const first = new Subject<CourseCohortDetail>();
    const second = new Subject<CourseCohortDetail>();
    coursesService.cohortByIdResponse = first;
    facade.loadCohort('cohort-100');
    first.next(mockCohort);
    expect(facade.cohort()).toEqual(mockCohort);
    expect(facade.isLoading()).toBe(false);

    coursesService.cohortByIdResponse = second;
    facade.loadCohort('cohort-200');
    first.next({ ...mockCohort, courseBaseName: 'Stale' });
    const next = { ...mockCohort, id: 'cohort-200' };
    second.next(next);
    second.next({ ...next, courseBaseName: 'Enriched' });
    expect(facade.cohort()?.courseBaseName).toBe('Enriched');
  });

  it('does not re-request cohort if already loaded with same ID', () => {
    facade.setCohort(mockCohort);

    facade.loadCohort('cohort-100');

    expect(coursesService.callCount).toBe(0);
  });

  it('forces reload when force is true', () => {
    facade.setCohort(mockCohort);
    coursesService.cohortByIdResponse = of(mockCohort);

    facade.loadCohort('cohort-100', true);

    expect(coursesService.callCount).toBe(1);
    expect(coursesService.lastRequestedId).toBe('cohort-100');
  });

  it('handles error gracefully when getCohortById fails, without the raw error text', () => {
    coursesService.cohortByIdResponse = throwError(
      () => new Error('GET /api/course/cohorts/7aa28d82-c436-48e1-8181-c530ec214f89 failed'),
    );

    facade.loadCohort('cohort-error');

    expect(facade.cohort()).toBeNull();
    expect(facade.error()).toBe('No se pudo cargar la información del curso.');
    expect(facade.isLoading()).toBe(false);
  });

  it('removes the previous cohort and permissions while loading a different cohort', () => {
    facade.setCohort(mockCohort);
    facade.setMembership({
      courseCohortId: mockCohort.id,
      role: 'PROFESSOR',
      canRead: true,
      canWrite: true,
    });
    const pending = new Subject<CourseCohortDetail>();
    coursesService.cohortByIdResponse = pending;

    facade.loadCohort('cohort-next');

    expect(facade.cohort()).toBeNull();
    expect(facade.membership()).toBeNull();
    expect(facade.isLoading()).toBe(true);
    expect(facade.canWrite()).toBe(false);

    pending.error(new Error('network down'));
    expect(facade.canWrite()).toBe(false);
    coursesService.cohortByIdResponse = of({ ...mockCohort, id: 'cohort-next' });
    facade.reload();

    expect(coursesService.lastRequestedId).toBe('cohort-next');
    expect(facade.cohort()?.id).toBe('cohort-next');
  });

  it('preserves membership already resolved for the destination cohort', () => {
    facade.setCohort(mockCohort);
    const membership: CohortMembershipResponse = {
      courseCohortId: 'cohort-next',
      role: 'PROFESSOR_READ_ONLY',
      canRead: true,
      canWrite: false,
    };
    facade.setMembership(membership);
    coursesService.cohortByIdResponse = of({ ...mockCohort, id: 'cohort-next' });

    facade.loadCohort('cohort-next');

    expect(facade.membership()).toEqual(membership);
    expect(facade.canWrite()).toBe(false);
  });

  it('retries a failed initial load and forgets the retry target on clear', () => {
    coursesService.cohortByIdResponse = throwError(() => new Error('network down'));
    facade.loadCohort('cohort-next');
    coursesService.cohortByIdResponse = of({ ...mockCohort, id: 'cohort-next' });

    facade.reload();

    expect(coursesService.callCount).toBe(2);
    expect(facade.cohort()?.id).toBe('cohort-next');
    facade.clear();
    facade.reload();
    expect(coursesService.callCount).toBe(2);
  });

  it('evaluates canWrite and roleLabel based on membership', () => {
    facade.setCohort(mockCohort);
    facade.setMembership({
      courseCohortId: 'cohort-100',
      role: 'GESTOR',
      canRead: true,
      canWrite: true,
    });
    expect(facade.canWrite()).toBe(true);
    expect(facade.isReadOnly()).toBe(false);
    expect(es.t(facade.roleLabel())).toBe('Gestor');

    facade.setMembership({
      courseCohortId: 'cohort-100',
      role: 'PROFESSOR_READ_ONLY',
      canRead: true,
      canWrite: false,
    });
    expect(facade.canWrite()).toBe(false);
    expect(facade.isReadOnly()).toBe(true);
    expect(es.t(facade.roleLabel())).toBe('Profesor de solo lectura');

    facade.setMembership({
      courseCohortId: 'cohort-100',
      role: 'PROFESSOR',
      canRead: true,
      canWrite: true,
    });
    expect(facade.canWrite()).toBe(true);
    expect(es.t(facade.roleLabel())).toBe('Profesor');
  });

  it('keeps ADMIN content read-only when no effective content permission is granted', () => {
    authStub.currentUser.set({
      id: 'admin-1',
      email: 'usuario2@example.com',
      firstName: 'Admin',
      lastName: 'User',
      role: 'ADMIN' as unknown as 'student',
    });

    facade.setMembership({
      courseCohortId: 'cohort-100',
      role: 'GESTOR',
      canRead: true,
      canWrite: true,
    });

    expect(facade.canWrite()).toBe(false);
    expect(facade.isReadOnly()).toBe(true);
  });

  it('allows an unassigned ADMIN to edit course content only with the content scope', () => {
    authStub.currentUser.set({
      id: 'admin-1',
      email: 'usuario2@example.com',
      firstName: 'Admin',
      lastName: 'User',
      role: 'ADMIN' as unknown as 'student',
    });
    facade.setCohort(mockCohort);
    facade.setMembership({
      courseCohortId: 'cohort-100',
      role: 'PROFESSOR_READ_ONLY',
      canRead: true,
      canWrite: false,
    });

    expect(facade.canWrite()).toBe(false);
    grant('writeAnyCohortContent');
    expect(facade.canWrite()).toBe(true);
    expect(facade.canManageGroups()).toBe(false);
  });

  it('requires separate effective grants for section settings and repository actions', () => {
    authStub.currentUser.set({
      id: 'admin-1',
      email: 'usuario2@example.com',
      firstName: 'Admin',
      lastName: 'User',
      role: 'ADMIN' as unknown as 'student',
    });
    facade.setCohort(mockCohort);

    expect(facade.canWriteSectionSettings()).toBe(false);
    expect(facade.canWriteContentRepository()).toBe(false);

    grant('writeSectionSettings');
    grant('writeContentRepository');

    expect(facade.canWriteSectionSettings()).toBe(true);
    expect(facade.canWriteContentRepository()).toBe(true);
  });

  it('keeps a read-only professor read-only although its pack holds the operation codes', () => {
    authStub.currentUser.set({
      id: 'prof-ro',
      email: 'usuario20@example.com',
      firstName: 'Read',
      lastName: 'Only',
      role: 'PROFESSOR' as unknown as 'student',
    });
    facade.setCohort(mockCohort);
    facade.setMembership({
      courseCohortId: 'cohort-100',
      role: 'PROFESSOR_READ_ONLY',
      canRead: true,
      canWrite: false,
    });
    grant('writeCourseAttendance');
    grant('configureCohortParameters');
    grant('writeSectionSettings');
    grant('writeContentRepository');

    expect(facade.canWriteAttendance()).toBe(false);
    expect(facade.canConfigureCohort()).toBe(false);
    expect(facade.canWriteSectionSettings()).toBe(false);
    expect(facade.canWriteContentRepository()).toBe(false);
  });

  describe('canViewDashboard', () => {
    const membershipOf = (
      courseCohortId: string,
      role: CohortMembershipResponse['role'],
      canWrite: boolean,
    ): CohortMembershipResponse => ({ courseCohortId, role, canRead: true, canWrite });

    it('canViewDashboard_professorWithWriteOfTheLoadedCohort_isTrue', () => {
      // GIVEN
      facade.setCohort(mockCohort);
      facade.setMembership(membershipOf('cohort-100', 'PROFESSOR', true));

      // WHEN / THEN
      expect(facade.canViewDashboard()).toBe(true);
    });

    it('canViewDashboard_readOnlyProfessor_isFalse', () => {
      // GIVEN
      facade.setCohort(mockCohort);
      facade.setMembership(membershipOf('cohort-100', 'PROFESSOR_READ_ONLY', false));

      // WHEN / THEN
      expect(facade.canViewDashboard()).toBe(false);
    });

    it('canViewDashboard_membershipOfAnotherCohort_isFalse', () => {
      // GIVEN: the membership of the cohort left behind must not open the loaded one
      facade.setCohort(mockCohort);
      facade.setMembership(membershipOf('cohort-previous', 'GESTOR', true));

      // WHEN / THEN
      expect(facade.canViewDashboard()).toBe(false);
    });

    it('canViewDashboard_archivedCohort_staysReadable', () => {
      // GIVEN: archiving leaves the cohort read-only, which does not forbid reading its summary
      facade.setCohort({ ...mockCohort, status: 'ARCHIVED' });
      facade.setMembership(membershipOf('cohort-100', 'PROFESSOR', true));

      // WHEN / THEN
      expect(facade.canWrite()).toBe(false);
      expect(facade.canViewDashboard()).toBe(true);
    });

    it('canViewDashboard_admin_isTrueWithoutCourseWriteScope', () => {
      // GIVEN
      authStub.currentUser.set({
        id: 'admin-1',
        email: 'usuario2@example.com',
        firstName: 'Admin',
        lastName: 'User',
        role: 'ADMIN' as unknown as 'student',
      });
      facade.setCohort(mockCohort);
      facade.setMembership(membershipOf('cohort-100', 'GESTOR', true));

      // WHEN / THEN
      expect(facade.canWrite()).toBe(false);
      expect(facade.canViewDashboard()).toBe(true);
    });
  });

  it('leaves an archived cohort read-only without changing the role shown (CA6)', () => {
    facade.setCohort({ ...mockCohort, status: 'ARCHIVED' });
    facade.setMembership({
      courseCohortId: 'cohort-100',
      role: 'PROFESSOR',
      canRead: true,
      canWrite: true,
    });

    expect(facade.isArchived()).toBe(true);
    expect(facade.hasWriteRole()).toBe(true);
    expect(facade.canWrite()).toBe(false);
    expect(facade.isReadOnly()).toBe(true);
    expect(es.t(facade.roleLabel())).toBe('Profesor');
  });

  it('falls back to the cohort role while no membership is resolved', () => {
    facade.setCohort({ ...mockCohort, professorRole: 'PROFESSOR_READ_ONLY' });

    expect(facade.membership()).toBeNull();
    expect(facade.canWrite()).toBe(false);
    expect(facade.isReadOnly()).toBe(true);
  });

  it('clears state correctly', () => {
    facade.setCohort(mockCohort);
    facade.clear();

    expect(facade.cohort()).toBeNull();
    expect(facade.membership()).toBeNull();
    expect(facade.error()).toBeNull();
  });

  it('applies a saved configuration keeping the professor role', () => {
    facade.setCohort(mockCohort);

    facade.applyConfiguration({
      ...mockCohort,
      professorRole: undefined,
      endDate: '2026-08-01',
      settings: { displayName: 'Comisión 1' },
      aiEnabled: false,
    });

    expect(facade.cohort()?.settings).toEqual({ displayName: 'Comisión 1' });
    expect(facade.cohort()?.endDate).toBe('2026-08-01');
    expect(facade.cohort()?.aiEnabled).toBe(false);
    expect(facade.cohort()?.professorRole).toBe('PROFESSOR');
  });

  it('keeps the saved AI request and clears it once calibration enables AI', () => {
    facade.setCohort(mockCohort);
    facade.applyConfiguration({
      ...mockCohort,
      aiEnabled: false,
      calibrationStatus: 'PENDING',
      aiRequestedAt: '2026-10-24T05:20:15Z',
    });
    expect(facade.cohort()?.aiRequestedAt).toBe('2026-10-24T05:20:15Z');
    expect(facade.cohort()?.calibrationStatus).toBe('PENDING');
    facade.applyConfiguration({
      ...mockCohort,
      aiEnabled: true,
      calibrationStatus: 'APPROVED',
      aiRequestedAt: null,
    });
    expect(facade.cohort()?.aiRequestedAt).toBeNull();
    expect(facade.cohort()?.aiEnabled).toBe(true);
    expect(facade.cohort()?.calibrationStatus).toBe('APPROVED');
  });

  it('applies the subject the cohort moved to', () => {
    coursesService.cohortByIdResponse = new Subject<CourseCohortDetail>().asObservable();
    facade.setCohort(mockCohort);

    facade.applyConfiguration({
      ...mockCohort,
      courseBaseId: 'base-eng',
      courseBaseName: 'Inglés I',
    });

    expect(facade.cohort()?.courseBaseId).toBe('base-eng');
    expect(facade.cohort()?.courseBaseName).toBe('Inglés I');
  });

  it('drops the descriptions of the previous subject and reads the course again', () => {
    const refreshed = new Subject<CourseCohortDetail>();
    coursesService.cohortByIdResponse = refreshed.asObservable();
    facade.setCohort({
      ...mockCohort,
      courseBaseShortDescription: 'Programación',
      courseBaseLongDescription: 'Programación larga',
    });

    facade.applyConfiguration({
      ...mockCohort,
      courseBaseId: 'base-eng',
      courseBaseName: 'Inglés I',
    });

    expect(facade.cohort()?.courseBaseShortDescription).toBeUndefined();
    expect(facade.cohort()?.courseBaseLongDescription).toBeUndefined();
    expect(coursesService.lastRequestedId).toBe(mockCohort.id);

    refreshed.next({
      ...mockCohort,
      courseBaseId: 'base-eng',
      courseBaseName: 'Inglés I',
      courseBaseShortDescription: 'Inglés',
    });

    expect(facade.cohort()?.courseBaseShortDescription).toBe('Inglés');
  });

  it('does not read the course again when the subject stays the same', () => {
    facade.setCohort(mockCohort);
    const calls = coursesService.callCount;

    facade.applyConfiguration({ ...mockCohort, endDate: '2026-12-31' });

    expect(coursesService.callCount).toBe(calls);
  });

  it('keeps the subject when the saved configuration does not carry it', () => {
    facade.setCohort(mockCohort);

    facade.applyConfiguration({ ...mockCohort, courseBaseId: '', courseBaseName: '' });

    expect(facade.cohort()?.courseBaseId).toBe(mockCohort.courseBaseId);
    expect(facade.cohort()?.courseBaseName).toBe(mockCohort.courseBaseName);
  });

  it('ignores a configuration saved for a different cohort', () => {
    facade.setCohort(mockCohort);

    facade.applyConfiguration({ ...mockCohort, id: 'other', settings: { displayName: 'Otra' } });

    expect(facade.cohort()?.settings).toBeUndefined();
  });

  it('applies the authoring preference keeping the membership and loaded detail', () => {
    facade.setCohort({ ...mockCohort, aiEnabled: false, authoringEnabled: false });
    facade.setMembership({
      courseCohortId: 'cohort-100',
      role: 'PROFESSOR',
      canRead: true,
      canWrite: true,
    });

    facade.applyConfiguration({
      ...mockCohort,
      professorRole: undefined,
      aiEnabled: false,
      authoringEnabled: true,
    });

    expect(facade.cohort()?.authoringEnabled).toBe(true);
    expect(facade.cohort()?.aiEnabled).toBe(false);
    expect(facade.cohort()?.professorRole).toBe('PROFESSOR');
    expect(facade.membership()?.canWrite).toBe(true);
    expect(facade.canWrite()).toBe(true);
  });

  it('keeps the stored authoring preference when the response omits it', () => {
    facade.setCohort({ ...mockCohort, authoringEnabled: true });

    facade.applyConfiguration({ ...mockCohort, authoringEnabled: undefined });

    expect(facade.cohort()?.authoringEnabled).toBe(true);
  });

  it('reports authoring with a strict AND of the two flags', () => {
    facade.setCohort({ ...mockCohort, aiEnabled: true, authoringEnabled: true });
    expect(facade.authoringEnabled()).toBe(true);
    expect(facade.authoringAvailable()).toBe(true);

    facade.setCohort({ ...mockCohort, aiEnabled: false, authoringEnabled: true });
    expect(facade.authoringEnabled()).toBe(true);
    expect(facade.authoringAvailable()).toBe(false);

    facade.setCohort({ ...mockCohort, aiEnabled: true });
    expect(facade.authoringEnabled()).toBe(false);
    expect(facade.authoringAvailable()).toBe(false);

    facade.setCohort({ ...mockCohort, aiEnabled: true, authoringEnabled: false });
    expect(facade.authoringAvailable()).toBe(false);

    facade.setCohort(null);
    expect(facade.authoringEnabled()).toBe(false);
    expect(facade.authoringAvailable()).toBe(false);
  });

  it('fails closed while the context is loading or after a load error', () => {
    facade.setCohort({ ...mockCohort, aiEnabled: true, authoringEnabled: true });
    const pending = new Subject<CourseCohortDetail>();
    coursesService.cohortByIdResponse = pending.asObservable();

    facade.loadCohort('cohort-100', true);
    expect(facade.isLoading()).toBe(true);
    expect(facade.authoringAvailable()).toBe(false);

    pending.error(new Error('network down'));
    expect(facade.error()).not.toBeNull();
    expect(facade.authoringAvailable()).toBe(false);
  });

  it('merges the regenerated invitation code keeping the loaded detail', () => {
    facade.setCohort(mockCohort);
    coursesService.regenerateResponse = of({
      id: 'cohort-100',
      invitationCode: 'NEW-CODE',
    } as CourseCohortResponse);

    facade.regenerateInvitationCode();

    expect(facade.cohort()?.invitationCode).toBe('NEW-CODE');
    expect(facade.cohort()?.professorRole).toBe('PROFESSOR');
    expect(facade.isRegeneratingCode()).toBe(false);
  });

  it('does not merge a code returned after switching to another cohort', () => {
    facade.setCohort(mockCohort);
    const response = new Subject<CourseCohortResponse>();
    coursesService.regenerateResponse = response;

    facade.regenerateInvitationCode();
    facade.setCohort({ ...mockCohort, id: 'cohort-200', invitationCode: 'INV-200' });
    response.next({ id: 'cohort-100', invitationCode: 'NEW-CODE' } as CourseCohortResponse);
    response.complete();

    expect(facade.cohort()?.id).toBe('cohort-200');
    expect(facade.cohort()?.invitationCode).toBe('INV-200');
    expect(cohortFacade.updates).toEqual([{ cohortId: 'cohort-100', code: 'NEW-CODE' }]);
  });

  it('does not request a new invitation code for an archived cohort', () => {
    facade.setCohort({ ...mockCohort, status: 'ARCHIVED' });

    facade.regenerateInvitationCode();

    expect(coursesService.regenerateCalls).toBe(0);
    expect(facade.isRegeneratingCode()).toBe(false);
    expect(facade.cohort()?.invitationCode).toBe('INV-100');
  });

  it('does not request a new invitation code for a read-only professor', () => {
    facade.setCohort({ ...mockCohort, professorRole: 'PROFESSOR_READ_ONLY' });

    facade.regenerateInvitationCode();

    expect(coursesService.regenerateCalls).toBe(0);
  });

  it('leaves a failed regeneration to the interceptor toast and keeps the code', () => {
    facade.setCohort(mockCohort);
    coursesService.regenerateResponse = throwError(
      () => new ApiError(problemDetail('El código no se puede regenerar.'), 'validation'),
    );

    facade.regenerateInvitationCode();

    expect(facade.isRegeneratingCode()).toBe(false);
    expect(facade.cohort()?.invitationCode).toBe('INV-100');
  });

  describe('custom invitation code', () => {
    // --- Camino feliz ---

    it('saves the code, merges it keeping the loaded detail and syncs the cohort list', () => {
      facade.setCohort(mockCohort);
      coursesService.setCodeResponse = of({
        id: 'cohort-100',
        invitationCode: 'MI-CODIGO',
      } as CourseCohortResponse);
      let saved = false;

      facade.setInvitationCode('MI-CODIGO', () => (saved = true));

      expect(coursesService.setCodeCalls).toEqual([{ cohortId: 'cohort-100', code: 'MI-CODIGO' }]);
      expect(facade.cohort()?.invitationCode).toBe('MI-CODIGO');
      expect(facade.cohort()?.professorRole).toBe('PROFESSOR');
      expect(facade.cohort()?.courseBaseName).toBe('Programación IV');
      expect(cohortFacade.updates).toEqual([{ cohortId: 'cohort-100', code: 'MI-CODIGO' }]);
      expect(saved).toBe(true);
      expect(facade.isSavingCode()).toBe(false);
      expect(facade.saveCodeError()).toBe('');
    });

    // --- Casos inversos ---

    it('does not save a code for an archived cohort', () => {
      facade.setCohort({ ...mockCohort, status: 'ARCHIVED' });

      facade.setInvitationCode('MI-CODIGO');

      expect(coursesService.setCodeCalls.length).toBe(0);
      expect(facade.cohort()?.invitationCode).toBe('INV-100');
    });

    it('does not save a code for a read-only professor', () => {
      facade.setCohort({ ...mockCohort, professorRole: 'PROFESSOR_READ_ONLY' });

      facade.setInvitationCode('MI-CODIGO');

      expect(coursesService.setCodeCalls.length).toBe(0);
    });

    it('does nothing when no cohort is loaded', () => {
      facade.setInvitationCode('MI-CODIGO');

      expect(coursesService.setCodeCalls.length).toBe(0);
    });

    it('shows a translated message on a conflict and keeps the previous code', () => {
      facade.setCohort(mockCohort);
      coursesService.setCodeResponse = throwError(
        () =>
          new ApiError(
            {
              ...problemDetail('The invitation code is already in use by another Course Cohort'),
              status: 409,
            },
            'validation',
          ),
      );
      let saved = false;

      facade.setInvitationCode('OCUPADO', () => (saved = true));

      expect(facade.saveCodeError()).toBe('No se pudo guardar el código de invitación.');
      expect(saved).toBe(false);
      expect(facade.cohort()?.invitationCode).toBe('INV-100');
      expect(cohortFacade.updates.length).toBe(0);
    });

    it('falls back to a generic message for an unexpected error', () => {
      facade.setCohort(mockCohort);
      coursesService.setCodeResponse = throwError(() => new Error('network down'));

      facade.setInvitationCode('MI-CODIGO');

      expect(facade.saveCodeError()).toBe(es.t('courses.layout.setCodeError'));
    });

    // --- Casos borde ---

    it('ignores a second save while one is in flight', () => {
      facade.setCohort(mockCohort);
      const pending = new Subject<CourseCohortResponse>();
      coursesService.setCodeResponse = pending.asObservable();

      facade.setInvitationCode('PRIMERO');
      facade.setInvitationCode('SEGUNDO');

      expect(coursesService.setCodeCalls.length).toBe(1);
      expect(facade.isSavingCode()).toBe(true);

      pending.next({ id: 'cohort-100', invitationCode: 'PRIMERO' } as CourseCohortResponse);
      pending.complete();

      expect(facade.isSavingCode()).toBe(false);
    });

    it('resets the saving flag after a failure', () => {
      facade.setCohort(mockCohort);
      coursesService.setCodeResponse = throwError(() => new Error('boom'));

      facade.setInvitationCode('MI-CODIGO');

      expect(facade.isSavingCode()).toBe(false);
    });

    it('clears a previous error when asked and before a new attempt', () => {
      facade.setCohort(mockCohort);
      coursesService.setCodeResponse = throwError(() => new Error('boom'));
      facade.setInvitationCode('MI-CODIGO');
      expect(facade.saveCodeError()).not.toBe('');

      facade.clearSaveCodeError();
      expect(facade.saveCodeError()).toBe('');

      coursesService.setCodeResponse = throwError(() => new Error('boom'));
      facade.setInvitationCode('OTRO');
      coursesService.setCodeResponse = of({
        id: 'cohort-100',
        invitationCode: 'OK',
      } as CourseCohortResponse);
      facade.setInvitationCode('OK');
      expect(facade.saveCodeError()).toBe('');
    });

    it('does not run onSaved nor show the error once the user moved to another cohort', () => {
      facade.setCohort(mockCohort);
      const pending = new Subject<CourseCohortResponse>();
      coursesService.setCodeResponse = pending.asObservable();
      let saved = false;
      facade.setInvitationCode('MI-CODIGO', () => (saved = true));

      facade.setCohort({ ...mockCohort, id: 'cohort-200' });
      pending.next({ id: 'cohort-100', invitationCode: 'MI-CODIGO' } as CourseCohortResponse);
      pending.complete();

      expect(saved).toBe(false);
      expect(facade.cohort()?.invitationCode).toBe('INV-100');

      const failing = new Subject<CourseCohortResponse>();
      coursesService.setCodeResponse = failing.asObservable();
      facade.setInvitationCode('OTRO');
      facade.setCohort(mockCohort);
      failing.error(new Error('boom'));

      expect(facade.saveCodeError()).toBe('');
    });

    it('clears the save error together with the cohort context', () => {
      facade.setCohort(mockCohort);
      coursesService.setCodeResponse = throwError(() => new Error('boom'));
      facade.setInvitationCode('MI-CODIGO');

      facade.clear();

      expect(facade.saveCodeError()).toBe('');
    });

    it('clears the saving flag together with the cohort context', () => {
      facade.setCohort(mockCohort);
      const pending = new Subject<CourseCohortResponse>();
      coursesService.setCodeResponse = pending.asObservable();
      facade.setInvitationCode('MI-CODIGO');
      expect(facade.isSavingCode()).toBe(true);

      facade.clear();

      expect(facade.isSavingCode()).toBe(false);
      pending.complete();
    });

    it('does not regenerate and save a custom code at the same time', () => {
      facade.setCohort(mockCohort);
      const pending = new Subject<CourseCohortResponse>();
      coursesService.setCodeResponse = pending.asObservable();
      facade.setInvitationCode('MI-CODIGO');

      facade.regenerateInvitationCode();
      expect(coursesService.regenerateCalls).toBe(0);

      pending.complete();
      coursesService.regenerateResponse = new Subject<CourseCohortResponse>().asObservable();
      facade.regenerateInvitationCode();
      facade.setInvitationCode('OTRO');
      expect(coursesService.setCodeCalls.length).toBe(1);
    });
    it('notifies participant changes by incrementing participantsRefreshTrigger', () => {
      expect(facade.participantsRefreshTrigger()).toBe(0);
      facade.notifyParticipantsChanged();
      expect(facade.participantsRefreshTrigger()).toBe(1);
    });

    it('silently refreshes without altering isLoading or error on failure', () => {
      facade.setCohort(mockCohort);
      coursesService.cohortByIdResponse = throwError(() => new Error('boom'));

      facade.refresh();

      expect(facade.cohort()).toEqual(mockCohort);
      expect(facade.isLoading()).toBe(false);
      expect(facade.error()).toBeNull();
    });

    it('cancels in-flight load on applyConfiguration so stale response does not overwrite', () => {
      facade.setCohort(mockCohort);
      const pending = new Subject<CourseCohortDetail>();
      coursesService.cohortByIdResponse = pending.asObservable();

      facade.refresh();

      const savedCohort: CourseCohortDetail = {
        ...mockCohort,
        aiEnabled: true,
        calibrationStatus: 'APPROVED',
      };
      facade.applyConfiguration(savedCohort);

      expect(facade.cohort()?.aiEnabled).toBe(true);
      expect(facade.cohort()?.calibrationStatus).toBe('APPROVED');

      // Old GET response arrives later:
      pending.next({ ...mockCohort, aiEnabled: false, calibrationStatus: 'PENDING' });
      pending.complete();

      expect(facade.cohort()?.aiEnabled).toBe(true);
      expect(facade.cohort()?.calibrationStatus).toBe('APPROVED');
    });
  });
});

// Guards the precedence of the caller's teaching assignment over the account role, which this
// branch once inverted: an assistant (a student account that teaches the course) lost the staff tabs.
describe('isCohortStudent without a resolved membership', () => {
  it('treats a student account as a student', () => {
    expect(isCohortStudent(null, { status: 'ACTIVE' }, 'student')).toBe(true);
  });

  it('keeps the staff view for a student account that teaches the course', () => {
    const assisted = { status: 'ACTIVE', professorRole: CohortRole.Professor } as const;

    expect(isCohortStudent(null, assisted, 'student')).toBe(false);
  });
});
