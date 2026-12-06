import { signal } from '@angular/core';
import { TestBed } from '@angular/core/testing';
import { afterEach, beforeEach, describe, expect, it } from 'vitest';

import { OrganizationContextService } from '../organization/organization-context.service';
import type { PublicOrganization } from '../organization/organization.models';
import { TokenStoreService } from '../services/token-store.service';
import { MascotVisibilityService } from './mascot-visibility.service';
import type { MascotKind } from './mascot.models';

describe('MascotVisibilityService', () => {
  const organization = signal<Partial<PublicOrganization> | null>(null);
  const appMascot = signal<MascotKind>('NONE');
  const authenticated = signal(false);
  let service: MascotVisibilityService;

  beforeEach(() => {
    organization.set(null);
    appMascot.set('NONE');
    authenticated.set(false);
    TestBed.configureTestingModule({
      providers: [
        { provide: OrganizationContextService, useValue: { organization } },
        {
          provide: TokenStoreService,
          useValue: { mascot: appMascot, isAuthenticated: authenticated },
        },
      ],
    });
    service = TestBed.inject(MascotVisibilityService);
  });

  afterEach(() => TestBed.resetTestingModule());

  it('has no sign-in mascot without an organization, as on the platform sign-in', () => {
    expect(service.signInMascot()).toBe('NONE');
  });

  it('takes the sign-in mascot from the public context of the organization', () => {
    organization.set({ slug: 'tup', signInMascot: 'ROBOT' });
    expect(service.signInMascot()).toBe('ROBOT');

    organization.set({ slug: 'tup', signInMascot: 'NONE' });
    expect(service.signInMascot()).toBe('NONE');
  });

  it('treats an answer without the field as no mascot', () => {
    organization.set({ slug: 'tup' });
    expect(service.signInMascot()).toBe('NONE');
  });

  it('takes the in-app mascot from the session claim', () => {
    appMascot.set('ROBOT');
    expect(service.appMascot()).toBe('ROBOT');
  });

  it('lets pages with and without a session pick whichever mascot applies right now', () => {
    organization.set({ slug: 'tup', signInMascot: 'ROBOT' });
    appMascot.set('NONE');

    expect(service.currentMascot()).toBe('ROBOT');

    authenticated.set(true);
    expect(service.currentMascot()).toBe('NONE');

    appMascot.set('ROBOT');
    expect(service.currentMascot()).toBe('ROBOT');
  });
});
