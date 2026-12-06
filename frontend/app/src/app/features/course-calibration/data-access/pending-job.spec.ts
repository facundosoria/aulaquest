import { signal } from '@angular/core';
import { TestBed } from '@angular/core/testing';
import { afterEach, beforeEach, describe, expect, it } from 'vitest';

import { OrganizationContextService } from '../../../core/organization/organization-context.service';
import { OrganizationScopedStorageService } from '../../../core/organization/organization-scoped-storage.service';
import { TokenStoreService } from '../../../core/services/token-store.service';

import {
  clearPendingJob,
  PendingAuthoringJob,
  pendingJobStorage,
  readPendingJob,
  savePendingJob,
} from './pending-job';

const job: PendingAuthoringJob = {
  kind: 'preflight',
  id: 'p1',
  rubricName: 'TP2',
  caseCount: 3,
  userPrompt: 'Armá una rúbrica',
  criteria: [{ name: 'Claridad', weight: 100, description: 'Explica con sus palabras.' }],
  templateId: '',
  startedAt: 1,
};

describe('pending request in this browser', () => {
  const memory = () => {
    const values = new Map<string, string>();
    return {
      getItem: (key: string) => values.get(key) ?? null,
      setItem: (key: string, value: string) => void values.set(key, value),
      removeItem: (key: string) => void values.delete(key),
    };
  };

  it('keeps one request per course', () => {
    const storage = memory();
    savePendingJob('c1', job, storage);
    expect(readPendingJob('c1', storage)).toEqual(job);
    expect(readPendingJob('c2', storage)).toBeNull();
    clearPendingJob('c1', storage);
    expect(readPendingJob('c1', storage)).toBeNull();
  });

  it('survives storage that throws or holds damaged data', () => {
    const broken = {
      getItem: () => {
        throw new Error('blocked');
      },
      setItem: () => {
        throw new Error('blocked');
      },
      removeItem: () => {
        throw new Error('blocked');
      },
    };
    expect(() => savePendingJob('c1', job, broken)).not.toThrow();
    expect(readPendingJob('c1', broken)).toBeNull();
    expect(() => clearPendingJob('c1', broken)).not.toThrow();
    const storage = memory();
    storage.setItem('aiRequest.c1', '{"kind":"other"}');
    expect(readPendingJob('c1', storage)).toBeNull();
    expect(readPendingJob('c1', null)).toBeNull();
  });
});

describe('pending request per account', () => {
  const organizationId = signal<string | null>('org-tup');
  const userId = signal<string | null>('ana');
  let storage: OrganizationScopedStorageService;

  beforeEach(() => {
    localStorage.clear();
    sessionStorage.clear();
    userId.set('ana');
    organizationId.set('org-tup');
    TestBed.configureTestingModule({
      providers: [
        { provide: OrganizationContextService, useValue: { slug: signal<string | null>(null) } },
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

  it('does not show the request of one account to another on the same browser', () => {
    savePendingJob('c1', job, pendingJobStorage(storage));
    expect(readPendingJob('c1', pendingJobStorage(storage))).toEqual(job);

    userId.set('bruno');
    TestBed.flushEffects();
    expect(readPendingJob('c1', pendingJobStorage(storage))).toBeNull();
  });
});
