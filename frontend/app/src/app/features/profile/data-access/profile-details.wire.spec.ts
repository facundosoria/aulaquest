import { provideHttpClient, withInterceptors } from '@angular/common/http';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';
import { ApplicationRef } from '@angular/core';
import { TestBed } from '@angular/core/testing';

import { afterEach, beforeEach, describe, expect, it } from 'vitest';

import { caseConverterInterceptor } from '../../../core/interceptors/case-converter.interceptor';
import { ProfileDetails } from './profile-details.models';
import { ProfileService } from './profile.service';

/** GET/PATCH /api/users/me/profile-details as users-service writes it on the wire. */
const PROFILE_DETAILS_WIRE = {
  country: 'AR',
  city: 'Rosario',
  time_zone: 'America/Argentina/Cordoba',
  description: null,
  email_visible_to_course: true,
  first_access_at: '2026-10-01T10:00:00Z',
  last_access_at: '2026-10-02T10:00:00Z',
  workplace: 'Mercado Libre',
  social_links: ['https://linkedin.com/in/ana'],
};

describe('ProfileService (users-service extended profile wire contract)', () => {
  let service: ProfileService;
  let http: HttpTestingController;

  beforeEach(() => {
    TestBed.configureTestingModule({
      providers: [
        provideHttpClient(withInterceptors([caseConverterInterceptor])),
        provideHttpClientTesting(),
      ],
    });
    service = TestBed.inject(ProfileService);
    http = TestBed.inject(HttpTestingController);
  });

  afterEach(() => http.verify());

  it('reads the extended profile from snake_case as camelCase', async () => {
    const resource = TestBed.runInInjectionContext(() => service.profileDetailsResource());
    TestBed.tick();

    const request = http.expectOne('/api/users/me/profile-details');
    expect(request.request.method).toBe('GET');
    request.flush(PROFILE_DETAILS_WIRE);
    await TestBed.inject(ApplicationRef).whenStable();

    const details = resource.value();
    expect(details?.timeZone).toBe('America/Argentina/Cordoba');
    expect(details?.emailVisibleToCourse).toBe(true);
    expect(details?.firstAccessAt).toBe('2026-10-01T10:00:00Z');
    expect(details?.lastAccessAt).toBe('2026-10-02T10:00:00Z');
    expect(details?.workplace).toBe('Mercado Libre');
    expect(details?.socialLinks).toEqual(['https://linkedin.com/in/ana']);
  });

  it('patches the changed fields in snake_case and reads the answer as camelCase', () => {
    let details: ProfileDetails | undefined;
    service
      .updateProfileDetails({ city: 'Rosario', timeZone: 'America/Argentina/Cordoba' })
      .subscribe(value => (details = value));

    const request = http.expectOne('/api/users/me/profile-details');
    expect(request.request.method).toBe('PATCH');
    expect(request.request.body).toEqual({
      city: 'Rosario',
      time_zone: 'America/Argentina/Cordoba',
    });
    request.flush(PROFILE_DETAILS_WIRE);

    expect(details?.city).toBe('Rosario');
    expect(details?.timeZone).toBe('America/Argentina/Cordoba');
    expect(details?.emailVisibleToCourse).toBe(true);
  });
});
