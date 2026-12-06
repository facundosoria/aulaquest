import { provideHttpClient, withInterceptors } from '@angular/common/http';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';
import { ApplicationRef, signal } from '@angular/core';
import { TestBed } from '@angular/core/testing';
import { firstValueFrom } from 'rxjs';

import { afterEach, beforeEach, describe, expect, it } from 'vitest';

import { caseConverterInterceptor } from '../../../core/interceptors/case-converter.interceptor';

import {
  ACTIVITY_PAGE_WIRE,
  CREDENTIALS_PAGE_WIRE,
  CREDENTIAL_SINGLE_WIRE,
  GROUPS_PAGE_WIRE,
  GROUP_WIRE,
  REVOCATION_RESULT_WIRE,
  SUMMARY_WIRE,
} from './git-credentials.contract.fixtures';
import { GitCredentialsService } from './git-credentials.service';

/**
 * These specs register the real case-converter interceptor: they prove the v1 wire
 * contract (snake_case bodies/query, camelCase values), not a camelCase mock.
 */
describe('GitCredentialsService (v1 wire contract)', () => {
  let service: GitCredentialsService;
  let http: HttpTestingController;

  beforeEach(() => {
    TestBed.configureTestingModule({
      providers: [
        provideHttpClient(withInterceptors([caseConverterInterceptor])),
        provideHttpClientTesting(),
      ],
    });
    service = TestBed.inject(GitCredentialsService);
    http = TestBed.inject(HttpTestingController);
  });

  afterEach(() => {
    http.verify();
    TestBed.resetTestingModule();
  });

  const stable = (): Promise<unknown> => TestBed.inject(ApplicationRef).whenStable();

  it('asks the credential page with snake_case filters and reads camelCase values', async () => {
    const filters = signal({
      q: 'note',
      status: 'ACTIVE' as const,
      accessMode: 'READ_WRITE' as const,
      challengeId: 'challenge-1',
      groupId: 'group-1',
      sort: 'created_at_desc' as const,
      page: 1,
      pageSize: 8,
    });
    const resource = TestBed.runInInjectionContext(() =>
      service.credentialsResource(() => filters()),
    );
    TestBed.tick();

    const request = http.expectOne(
      '/api/practical-challenge/git-local/authorizations?q=note&status=ACTIVE&access_mode=READ_WRITE&challenge_id=challenge-1&group_id=group-1&sort=created_at_desc&page=1&page_size=8',
    );
    expect(request.request.method).toBe('GET');
    request.flush(CREDENTIALS_PAGE_WIRE);
    await stable();

    const value = resource.value();
    expect(value?.pagination).toEqual({
      page: 0,
      pageSize: 8,
      totalItems: 2,
      totalPages: 1,
    });
    expect(value?.data[0]).toEqual({
      authorizationId: '11111111-1111-4111-8111-111111111111',
      deviceLabel: 'Notebook personal',
      tokenPrefix: 'abcdef',
      challengeId: '1dcfc0d2-aa38-4962-a1a3-dcafb626e219',
      challengeTitle: 'Practical example',
      challengeAccessible: true,
      group: {
        groupId: '22222222-2222-4222-8222-222222222222',
        name: 'Notebook',
        deleted: false,
      },
      accessMode: 'READ_WRITE',
      status: 'ACTIVE',
      createdAt: '2026-11-01T14:00:00Z',
      lastUsedAt: null,
      expiresAt: '2027-04-30T14:00:00Z',
      revokedAt: null,
      historyComplete: true,
    });
    expect(value?.data[1].tokenPrefix).toBeNull();
    expect(value?.data[1].group).toBeNull();
    expect(value?.data[1].historyComplete).toBe(false);
    expect(value?.data[1].expiresAt).toBe('2025-07-01T10:00:00Z');
  });

  it('sends ungrouped=false and no owner or organization in the query', async () => {
    TestBed.runInInjectionContext(() =>
      service.credentialsResource(() => ({
        ungrouped: false,
        page: 0,
        pageSize: 8,
      })),
    );
    TestBed.tick();

    const request = http.expectOne(
      '/api/practical-challenge/git-local/authorizations?ungrouped=false&page=0&page_size=8',
    );
    expect(request.request.url).not.toContain('organization');
    expect(request.request.url).not.toContain('owner');
    request.flush(CREDENTIALS_PAGE_WIRE);
    await stable();
  });

  it('holds the credential request while filters are undefined', () => {
    const resource = TestBed.runInInjectionContext(() =>
      service.credentialsResource(() => undefined),
    );
    TestBed.tick();

    http.expectNone('/api/practical-challenge/git-local/authorizations');
    expect(resource.value()).toBeUndefined();
  });

  it('asks again when the page signal changes', async () => {
    const page = signal(0);
    TestBed.runInInjectionContext(() =>
      service.credentialsResource(() => ({ page: page(), pageSize: 6 })),
    );
    TestBed.tick();
    http
      .expectOne('/api/practical-challenge/git-local/authorizations?page=0&page_size=6')
      .flush(CREDENTIALS_PAGE_WIRE);
    await stable();

    page.set(1);
    TestBed.tick();
    http
      .expectOne('/api/practical-challenge/git-local/authorizations?page=1&page_size=6')
      .flush(CREDENTIALS_PAGE_WIRE);
    await stable();
  });

  it('reads the unfiltered summary only while enabled', async () => {
    const enabled = signal(false);
    const resource = TestBed.runInInjectionContext(() => service.summaryResource(() => enabled()));
    TestBed.tick();
    http.expectNone('/api/practical-challenge/git-local/authorizations/summary');

    enabled.set(true);
    TestBed.tick();
    http.expectOne('/api/practical-challenge/git-local/authorizations/summary').flush(SUMMARY_WIRE);
    await stable();

    expect(resource.value()?.data).toEqual({
      totalCount: 3,
      activeCount: 2,
      expiredCount: 1,
      revokedCount: 0,
      groupCount: 1,
      pendingBootstrapCount: 0,
    });
  });

  it('asks the group page with its own filters and reads the counts', async () => {
    TestBed.runInInjectionContext(() =>
      service.groupsResource(() => ({ q: 'note', page: 0, pageSize: 8 })),
    );
    TestBed.tick();

    const request = http.expectOne(
      '/api/practical-challenge/git-local/credential-groups?q=note&page=0&page_size=8',
    );
    request.flush(GROUPS_PAGE_WIRE);
    await stable();
    expect(GROUPS_PAGE_WIRE.data[0].credential_count).toBe(3);
  });

  it('asks the activity page with snake_case filters', async () => {
    const resource = TestBed.runInInjectionContext(() =>
      service.activityResource(() => ({
        authorizationId: 'auth-1',
        groupId: 'group-1',
        action: 'GIT_WRITE' as const,
        outcome: 'REJECTED' as const,
        from: '2026-11-01T00:00:00Z',
        to: '2026-12-01T00:00:00Z',
        page: 0,
        pageSize: 8,
      })),
    );
    TestBed.tick();

    const request = http.expectOne(
      '/api/practical-challenge/git-local/activity?authorization_id=auth-1&group_id=group-1&action=GIT_WRITE&outcome=REJECTED&from=2026-11-01T00:00:00Z&to=2026-12-01T00:00:00Z&page=0&page_size=8',
    );
    request.flush(ACTIVITY_PAGE_WIRE);
    await stable();

    expect(resource.value()?.data[0].reasonCode).toBe('READ_ONLY');
    expect(resource.value()?.data[0].changes).toEqual([]);
    expect(resource.value()?.data[1].authorizationId).toBeNull();
    expect(resource.value()?.data[1].changes).toEqual([
      { field: 'name', oldValue: 'Pc', newValue: 'Notebook' },
    ]);
  });

  it('reads one credential and leaves a 404 as an error, never as fixture fallback', async () => {
    const resource = TestBed.runInInjectionContext(() => service.credentialResource(() => 'a/1'));
    TestBed.tick();
    http
      .expectOne('/api/practical-challenge/git-local/authorizations/a%2F1')
      .flush(CREDENTIAL_SINGLE_WIRE);
    await stable();
    expect(resource.value()?.data.authorizationId).toBe('11111111-1111-4111-8111-111111111111');

    const missing = TestBed.runInInjectionContext(() =>
      service.credentialResource(() => 'foreign'),
    );
    TestBed.tick();
    http
      .expectOne('/api/practical-challenge/git-local/authorizations/foreign')
      .flush(
        { type: 'about:blank', title: 'Not Found', status: 404, code: 'NOT_FOUND' },
        { status: 404, statusText: 'Not Found' },
      );
    await stable();

    expect(missing.hasValue()).toBe(false);
    expect(missing.error()).toBeTruthy();
  });

  it('patches metadata with only the editable fields', async () => {
    const pending = firstValueFrom(
      service.updateCredential('a1', { deviceLabel: 'Escritorio', groupId: null }),
    );
    const request = http.expectOne('/api/practical-challenge/git-local/authorizations/a1');
    expect(request.request.method).toBe('PATCH');
    expect(request.request.body).toEqual({ device_label: 'Escritorio', group_id: null });
    request.flush(CREDENTIAL_SINGLE_WIRE);

    expect((await pending).data.deviceLabel).toBe('Notebook personal');
  });

  it('reduces access with the fixed READ_ONLY body', async () => {
    const pending = firstValueFrom(service.reduceAccess('a1'));
    const request = http.expectOne(
      '/api/practical-challenge/git-local/authorizations/a1/access-mode',
    );
    expect(request.request.method).toBe('PATCH');
    expect(request.request.body).toEqual({ access_mode: 'READ_ONLY' });
    request.flush(CREDENTIAL_SINGLE_WIRE);
    await pending;
  });

  it('posts the three revocation selectors with their exact bodies', async () => {
    const selected = firstValueFrom(
      service.revokeCredentials({ scope: 'SELECTED', authorizationIds: ['a1', 'a2'] }),
    );
    const selectedRequest = http.expectOne(
      '/api/practical-challenge/git-local/authorizations/revocations',
    );
    expect(selectedRequest.request.method).toBe('POST');
    expect(selectedRequest.request.body).toEqual({
      scope: 'SELECTED',
      authorization_ids: ['a1', 'a2'],
    });
    selectedRequest.flush(REVOCATION_RESULT_WIRE);
    expect((await selected).data).toEqual({ revokedCount: 2, cancelledBootstrapCount: 1 });

    const group = firstValueFrom(service.revokeCredentials({ scope: 'GROUP', groupId: 'g1' }));
    const groupRequest = http.expectOne(
      '/api/practical-challenge/git-local/authorizations/revocations',
    );
    expect(groupRequest.request.body).toEqual({ scope: 'GROUP', group_id: 'g1' });
    groupRequest.flush(REVOCATION_RESULT_WIRE);
    await group;

    const all = firstValueFrom(service.revokeCredentials({ scope: 'ALL' }));
    const allRequest = http.expectOne(
      '/api/practical-challenge/git-local/authorizations/revocations',
    );
    expect(allRequest.request.body).toEqual({ scope: 'ALL' });
    allRequest.flush(REVOCATION_RESULT_WIRE);
    await all;
  });

  it('revokes one credential as a 204 with no body', async () => {
    const pending = firstValueFrom(service.revokeCredential('a/1'));
    const request = http.expectOne('/api/practical-challenge/git-local/authorizations/a%2F1');
    expect(request.request.method).toBe('DELETE');
    request.flush(null, { status: 204, statusText: 'No Content' });
    await expect(pending).resolves.toBeNull();
  });

  it('creates and renames groups, reading the returned group', async () => {
    const created = firstValueFrom(service.createGroup('Notebook'));
    const createRequest = http.expectOne('/api/practical-challenge/git-local/credential-groups');
    expect(createRequest.request.method).toBe('POST');
    expect(createRequest.request.body).toEqual({ name: 'Notebook' });
    createRequest.flush(
      { data: GROUP_WIRE, success: true, timestamp: '2026-11-01T15:00:00Z' },
      { status: 201, statusText: 'Created' },
    );
    expect((await created).data.groupId).toBe('22222222-2222-4222-8222-222222222222');

    const renamed = firstValueFrom(service.renameGroup('g/1', 'Escritorio'));
    const renameRequest = http.expectOne(
      '/api/practical-challenge/git-local/credential-groups/g%2F1',
    );
    expect(renameRequest.request.method).toBe('PATCH');
    expect(renameRequest.request.body).toEqual({ name: 'Escritorio' });
    renameRequest.flush({ data: GROUP_WIRE, success: true, timestamp: '2026-11-01T15:00:00Z' });
    await renamed;
  });

  it('deletes a group with a 200 revocation result, not the 204 of one credential', async () => {
    const pending = firstValueFrom(service.deleteGroup('g1'));
    const request = http.expectOne('/api/practical-challenge/git-local/credential-groups/g1');
    expect(request.request.method).toBe('DELETE');
    request.flush(REVOCATION_RESULT_WIRE);
    expect((await pending).data).toEqual({ revokedCount: 2, cancelledBootstrapCount: 1 });
  });
});
