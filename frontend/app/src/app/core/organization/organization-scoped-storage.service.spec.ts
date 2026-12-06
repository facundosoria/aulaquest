import { signal } from '@angular/core';
import { TestBed } from '@angular/core/testing';
import { afterEach, beforeEach, describe, expect, it } from 'vitest';

import { OrganizationContextService } from './organization-context.service';
import { OrganizationScopedStorageService } from './organization-scoped-storage.service';
import { TokenStoreService } from '../services/token-store.service';

describe('OrganizationScopedStorageService', () => {
  const slug = signal<string | null>(null);
  const organizationId = signal<string | null>(null);
  const userId = signal<string | null>(null);
  let storage: OrganizationScopedStorageService;

  beforeEach(() => {
    localStorage.clear();
    sessionStorage.clear();
    slug.set(null);
    organizationId.set(null);
    userId.set(null);
    TestBed.configureTestingModule({
      providers: [
        {
          provide: OrganizationContextService,
          useValue: { slug: slug.asReadonly() },
        },
        {
          provide: TokenStoreService,
          useValue: {
            organizationId: organizationId.asReadonly(),
            userId: userId.asReadonly(),
          },
        },
      ],
    });
    storage = TestBed.inject(OrganizationScopedStorageService);
  });

  afterEach(() => {
    localStorage.clear();
    sessionStorage.clear();
    TestBed.resetTestingModule();
  });

  it('namespaces state by organization and user and clears old account prefixes', () => {
    storage.setItem('challenges', 'view', 'cards');
    storage.setSessionItem('challenges', 'attempt-mode', 'CLASSIC');
    expect(storage.key('challenges', 'view')).toBe('tpi:o:platform:u:prelogin:challenges:view');

    slug.set('tup');
    TestBed.flushEffects();
    expect(localStorage.length).toBe(0);
    expect(sessionStorage.length).toBe(0);

    organizationId.set('org-tup');
    userId.set('student-1');
    TestBed.flushEffects();
    storage.setItem('challenges', 'view', 'list');
    expect(storage.getItem('challenges', 'view')).toBe('list');
    expect(storage.key('challenges', 'view')).toBe('tpi:o:org-tup:u:student-1:challenges:view');
  });

  it('clears both local and tab-scoped account state on logout', () => {
    organizationId.set('org-tup');
    userId.set('student-1');
    TestBed.flushEffects();
    storage.setItem('roadmap', 'progress', 'saved');
    storage.setSessionItem('challenges', 'attempt', 'active');

    storage.clearCurrentAccount();

    expect(storage.getItem('roadmap', 'progress')).toBeNull();
    expect(storage.getSessionItem('challenges', 'attempt')).toBeNull();
  });

  it('removes legacy account state while keeping visual preferences', () => {
    TestBed.resetTestingModule();
    localStorage.setItem('roadmap-mock-v3', 'previous-account-data');
    localStorage.setItem('tc.preferred-mode', 'ARCADE');
    localStorage.setItem('tc.preferred-layout', 'list');
    sessionStorage.setItem('tc.attempt-mode.legacy', 'ARCADE');
    sessionStorage.setItem('tc.attempt-layout.legacy', 'list');
    localStorage.setItem('generic-ui-accent', '#16a34a');
    TestBed.configureTestingModule({
      providers: [
        { provide: OrganizationContextService, useValue: { slug: slug.asReadonly() } },
        {
          provide: TokenStoreService,
          useValue: {
            organizationId: organizationId.asReadonly(),
            userId: userId.asReadonly(),
          },
        },
      ],
    });
    storage = TestBed.inject(OrganizationScopedStorageService);
    storage.clearLegacyState();

    expect(localStorage.getItem('roadmap-mock-v3')).toBeNull();
    expect(localStorage.getItem('tc.preferred-mode')).toBe('ARCADE');
    expect(localStorage.getItem('tc.preferred-layout')).toBe('list');
    expect(sessionStorage.getItem('tc.attempt-mode.legacy')).toBeNull();
    expect(sessionStorage.getItem('tc.attempt-layout.legacy')).toBe('list');
    expect(localStorage.getItem('generic-ui-accent')).toBe('#16a34a');
  });

  it('migrates a legacy visual preference only on its first scoped read', () => {
    localStorage.setItem('arcade-walkway-speed', '1.5');
    localStorage.setItem('mock-avatar-v2', 'legacy-account-data');
    storage.clearLegacyState();

    expect(localStorage.getItem('arcade-walkway-speed')).toBe('1.5');
    expect(localStorage.getItem('mock-avatar-v2')).toBeNull();
    expect(storage.getItem('challenges', 'arcade-walkway-speed')).toBe('1.5');
    expect(localStorage.getItem('arcade-walkway-speed')).toBeNull();
    expect(localStorage.getItem(storage.key('challenges', 'arcade-walkway-speed'))).toBe('1.5');
  });
});
