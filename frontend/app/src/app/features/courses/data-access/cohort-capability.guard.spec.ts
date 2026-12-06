import { TestBed } from '@angular/core/testing';
import {
  provideRouter,
  Router,
  convertToParamMap,
  type ActivatedRouteSnapshot,
  type RouterStateSnapshot,
} from '@angular/router';
import { firstValueFrom, isObservable, Observable, of } from 'rxjs';
import { beforeEach, describe, expect, it, vi } from 'vitest';

import { AuthService } from '../../../core/auth/auth.service';
import { provideSpanishI18n } from '../../../core/i18n/i18n-testing';
import { Capability, PermissionsService } from '../../../core/services/permissions.service';
import { UserCapabilitiesService } from '../../../core/services/user-capabilities.service';
import { cohortCapabilityGuard, CohortCapabilityGuardOptions } from './cohort-capability.guard';
import { CohortContextFacade } from './cohort-context.facade';
import { CohortMembershipResponse } from './cohort-detail.models';
import { ACCESS_DENIED_PATH } from './cohort-membership.guard';
import { CohortMembershipService } from './cohort-membership.service';
import { CoursesService } from './courses.service';

/** A tab only for someone who can change the cohort. */
const WRITE_ROLE: CohortCapabilityGuardOptions = { requireWriteRole: true };

describe('cohortCapabilityGuard', () => {
  const can = vi.fn<(capability: string) => boolean>();
  let state: 'loading' | 'ready' | 'error';
  const ensureLoaded = vi.fn(() => of('ready' as const));
  let router: Router;
  let cohortFacade: CohortContextFacade;
  const getMembershipMock = vi.fn();
  const currentUserMock = vi.fn((): { id: string; role: string } => ({
    id: 'prof-1',
    role: 'PROFESSOR',
  }));

  beforeEach(() => {
    can.mockReset();
    ensureLoaded.mockClear();
    getMembershipMock.mockReset();
    currentUserMock.mockReturnValue({ id: 'prof-1', role: 'PROFESSOR' });
    state = 'ready';
    TestBed.configureTestingModule({
      providers: [
        provideSpanishI18n(),
        provideRouter([]),
        CohortContextFacade,
        {
          provide: CoursesService,
          useValue: { getCohortByIdProgressively: (): Observable<unknown> => of({}) },
        },
        { provide: PermissionsService, useValue: { can } },
        {
          provide: UserCapabilitiesService,
          useValue: { state: (): typeof state => state, ensureLoaded },
        },
        { provide: CohortMembershipService, useValue: { getMembership: getMembershipMock } },
        { provide: AuthService, useValue: { currentUser: currentUserMock } },
      ],
    });
    router = TestBed.inject(Router);
    cohortFacade = TestBed.inject(CohortContextFacade);
  });

  function run(
    id: string | null = 'c1',
    capability: Capability = 'readCourseContent',
    fallbackTab = 'participants',
    options?: CohortCapabilityGuardOptions,
  ): ReturnType<ReturnType<typeof cohortCapabilityGuard>> {
    const cohortRoute = { paramMap: convertToParamMap(id ? { cohortId: id } : {}) };
    const route = {
      pathFromRoot: [
        { paramMap: convertToParamMap({}) },
        cohortRoute,
        { paramMap: convertToParamMap({}) },
      ],
    } as unknown as ActivatedRouteSnapshot;
    return TestBed.runInInjectionContext(() =>
      cohortCapabilityGuard(capability, fallbackTab, options)(route, {} as RouterStateSnapshot),
    );
  }

  it('lets a member whose pack grants the capability open the tab', () => {
    can.mockReturnValue(true);
    expect(run()).toBe(true);
    expect(can).toHaveBeenCalledWith('readCourseContent');
  });

  it('sends a member without the capability to the fallback tab of the same cohort', () => {
    can.mockReturnValue(false);
    expect(run()).toEqual(router.createUrlTree(['/courses', 'c1', 'participants']));
  });

  it('waits for the permission snapshot before deciding', async () => {
    state = 'loading';
    can.mockReturnValue(false);
    const result = run();
    expect(isObservable(result)).toBe(true);
    if (!isObservable(result)) return;
    expect(await firstValueFrom(result)).toEqual(
      router.createUrlTree(['/courses', 'c1', 'participants']),
    );
    expect(ensureLoaded).toHaveBeenCalled();
  });

  it('rejects a route without a cohort id', () => {
    expect(run(null)).toEqual(router.parseUrl(ACCESS_DENIED_PATH));
    expect(can).not.toHaveBeenCalled();
  });

  it('lets a read-only professor open the parameters, which the page shows without editing', () => {
    can.mockReturnValue(true);
    cohortFacade.membership.set({
      courseCohortId: 'c1',
      role: 'PROFESSOR_READ_ONLY',
      canRead: true,
      canWrite: false,
    });

    expect(run('c1', 'configureCohortParameters', 'participants')).toBe(true);
    expect(getMembershipMock).not.toHaveBeenCalled();
  });

  it('asks for no write role unless the route requires it', () => {
    can.mockReturnValue(true);
    cohortFacade.membership.set(null);

    expect(run('c1', 'configureCohortParameters', 'participants')).toBe(true);
    expect(getMembershipMock).not.toHaveBeenCalled();
  });

  it('redirects to fallback when user holds configureCohortParameters capability but is a student in the cohort', () => {
    can.mockReturnValue(true);
    currentUserMock.mockReturnValue({ id: 'student-1', role: 'STUDENT' });
    cohortFacade.membership.set({
      courseCohortId: 'c1',
      role: 'STUDENT',
      canRead: true,
      canWrite: false,
    });
    const result = run('c1', 'configureCohortParameters', 'participants', WRITE_ROLE);
    expect(result).toEqual(router.createUrlTree(['/courses', 'c1', 'participants']));
  });

  it('redirects to fallback when user is a read-only professor in the cohort', () => {
    can.mockReturnValue(true);
    cohortFacade.membership.set({
      courseCohortId: 'c1',
      role: 'PROFESSOR_READ_ONLY',
      canRead: true,
      canWrite: false,
    });
    const result = run('c1', 'configureCohortParameters', 'participants', WRITE_ROLE);
    expect(result).toEqual(router.createUrlTree(['/courses', 'c1', 'participants']));
  });

  it('allows access to parameters for a TA (global STUDENT role with PROFESSOR membership and write rights)', () => {
    can.mockReturnValue(true);
    currentUserMock.mockReturnValue({ id: 'ta-1', role: 'STUDENT' });
    cohortFacade.membership.set({
      courseCohortId: 'c1',
      role: 'PROFESSOR',
      canRead: true,
      canWrite: true,
    });
    const result = run('c1', 'configureCohortParameters', 'participants', WRITE_ROLE);
    expect(result).toBe(true);
  });

  it('queries membership service when membership is not cached and allows access if write role is confirmed', async () => {
    can.mockReturnValue(true);
    cohortFacade.membership.set(null);
    const mockMem: CohortMembershipResponse = {
      courseCohortId: 'c1',
      role: 'PROFESSOR',
      canRead: true,
      canWrite: true,
    };
    getMembershipMock.mockReturnValue(of(mockMem));
    const result = run('c1', 'configureCohortParameters', 'participants', WRITE_ROLE);
    expect(isObservable(result)).toBe(true);
    if (!isObservable(result)) return;
    const final = await firstValueFrom(result);
    expect(final).toBe(true);
    expect(cohortFacade.membership()).toEqual(mockMem);
  });

  it('queries membership service and redirects to fallback if membership confirms student role', async () => {
    can.mockReturnValue(true);
    currentUserMock.mockReturnValue({ id: 'student-1', role: 'STUDENT' });
    cohortFacade.membership.set(null);
    const mockMem: CohortMembershipResponse = {
      courseCohortId: 'c1',
      role: 'STUDENT',
      canRead: true,
      canWrite: false,
    };
    getMembershipMock.mockReturnValue(of(mockMem));
    const result = run('c1', 'configureCohortParameters', 'participants', WRITE_ROLE);
    expect(isObservable(result)).toBe(true);
    if (!isObservable(result)) return;
    const final = await firstValueFrom(result);
    expect(final).toEqual(router.createUrlTree(['/courses', 'c1', 'participants']));
  });
});
