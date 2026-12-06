import { TestBed } from '@angular/core/testing';
import { firstValueFrom, Observable, of } from 'rxjs';
import { vi } from 'vitest';

import { HttpGenericService, RequestOptions } from '../../../core/http/http-generic.service';
import { SKIP_ERROR_TOAST } from '../../../core/interceptors/auth.interceptor';
import { PublicProfile } from '../../../core/models/auth.model';
import { ProfileService, StudentEnrollmentPageResponse } from './profile.service';
import { NotificationPreferencesService } from './notification-preferences.service';

class HttpGenericServiceStub {
  getEndpoint = '';
  getOptions?: RequestOptions;

  get<T>(endpoint: string, options?: RequestOptions): Observable<T> {
    this.getEndpoint = endpoint;
    this.getOptions = options;
    return of({ id: 'u-1' } as T);
  }

  /** The request function the service handed to `resource()`, evaluated on demand. */
  resourceRequest: () => unknown = () => undefined;

  resource(request: () => unknown): object {
    this.resourceRequest = request;
    return {};
  }

  patchEndpoint = '';
  patchBody: unknown;
  patchOptions?: RequestOptions;

  patch<T>(endpoint: string, body: unknown, options?: RequestOptions): Observable<T> {
    this.patchEndpoint = endpoint;
    this.patchBody = body;
    this.patchOptions = options;
    return of({ city: 'Rosario' } as T);
  }
}

describe('ProfileService', () => {
  let service: ProfileService;
  let httpService: HttpGenericServiceStub;
  let notificationPreferences: {
    get: ReturnType<typeof vi.fn>;
    update: ReturnType<typeof vi.fn>;
  };

  beforeEach(() => {
    httpService = new HttpGenericServiceStub();
    notificationPreferences = {
      get: vi.fn(),
      update: vi.fn(),
    };
    TestBed.configureTestingModule({
      providers: [
        { provide: HttpGenericService, useValue: httpService },
        { provide: NotificationPreferencesService, useValue: notificationPreferences },
      ],
    });
    service = TestBed.inject(ProfileService);
  });

  it('queries the users-service profile endpoint (no /v1 prefix)', () => {
    let response: PublicProfile | undefined;
    service.getPublicProfile('u-1').subscribe(value => (response = value));

    expect(httpService.getEndpoint).toBe('/api/users/profile/u-1');
    expect(response?.id).toBe('u-1');
  });

  it('reads the student courses without the global toast, since the profile explains a failure itself', () => {
    service.myEnrollments();

    expect(httpService.getEndpoint).toBe('/course/enrollments/me');
    expect(httpService.getOptions?.context?.get(SKIP_ERROR_TOAST)).toBe(true);
  });

  it('flattens all pages when myEnrollments returns multiple pages', async () => {
    const page0: StudentEnrollmentPageResponse = {
      content: [
        {
          enrollmentId: 'e-1',
          cohortId: 'c-1',
          courseBaseName: 'Base 1',
          cohortStatus: 'ACTIVE',
          startDate: '2026-01-01',
          endDate: '2026-12-31',
        },
      ],
      page: 0,
      size: 100,
      totalElements: 2,
      totalPages: 2,
    };
    const page1: StudentEnrollmentPageResponse = {
      content: [
        {
          enrollmentId: 'e-2',
          cohortId: 'c-2',
          courseBaseName: 'Base 2',
          cohortStatus: 'ACTIVE',
          startDate: '2026-01-01',
          endDate: '2026-12-31',
        },
      ],
      page: 1,
      size: 100,
      totalElements: 2,
      totalPages: 2,
    };

    let callCount = 0;
    httpService.get = vi.fn().mockImplementation((endpoint: string, options?: RequestOptions) => {
      httpService.getEndpoint = endpoint;
      httpService.getOptions = options;
      callCount++;
      return of(callCount === 1 ? page0 : page1);
    });

    const enrollments = await firstValueFrom(service.myEnrollments());
    expect(enrollments.length).toBe(2);
    expect(enrollments[0].enrollmentId).toBe('e-1');
    expect(enrollments[1].enrollmentId).toBe('e-2');
  });

  it('reads the extended profile as a resource on /me/profile-details without a bypass', () => {
    service.profileDetailsResource();

    const request = httpService.resourceRequest() as { url: string; context?: unknown };
    expect(request.url).toBe('/api/users/me/profile-details');
    expect(request.context).toBeUndefined();
  });

  it('patches only the given fields, leaving the case converter in charge', () => {
    let city: string | null | undefined;
    service.updateProfileDetails({ city: 'Rosario' }).subscribe(value => (city = value.city));

    expect(httpService.patchEndpoint).toBe('/api/users/me/profile-details');
    expect(httpService.patchBody).toEqual({ city: 'Rosario' });
    expect(city).toBe('Rosario');
  });

  it('saves the extended profile without the interceptor toast: the card explains a failure', () => {
    service.updateProfileDetails({ city: 'Rosario' }).subscribe();

    expect(httpService.patchOptions?.context?.get(SKIP_ERROR_TOAST)).toBe(true);
  });

  it('exposes the own-profile notification preference API through profile data access', () => {
    service.notificationPreferences();
    service.updateNotificationPreference('STAFF_ACCESS_APPROVED', false);

    expect(notificationPreferences.get).toHaveBeenCalledTimes(1);
    expect(notificationPreferences.update).toHaveBeenCalledWith('STAFF_ACCESS_APPROVED', false);
  });
});
