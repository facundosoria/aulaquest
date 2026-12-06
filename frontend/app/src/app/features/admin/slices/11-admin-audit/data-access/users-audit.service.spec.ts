import { provideHttpClient, withInterceptors } from '@angular/common/http';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';
import { ApplicationRef, signal } from '@angular/core';
import { TestBed } from '@angular/core/testing';
import { firstValueFrom } from 'rxjs';
import { afterEach, beforeEach, describe, expect, it } from 'vitest';

import { API } from '../../../../../core/config/api.config';
import { SKIP_ERROR_TOAST } from '../../../../../core/http/http-context-tokens';
import { caseConverterInterceptor } from '../../../../../core/interceptors/case-converter.interceptor';
import { PEOPLE_PRELOAD_SIZE, UserAuditEntry, UserAuditQuery } from './users-audit.models';
import { UsersAuditService, buildUsersAuditParams } from './users-audit.service';

const ACCOUNT = '22222222-2222-4222-8222-222222222222';

describe('buildUsersAuditParams', () => {
  it('emptyFilters_askOnlyForThePage', () => {
    // GIVEN / WHEN
    const params = buildUsersAuditParams({ kinds: [], from: '', to: '', page: 2 });

    // THEN
    expect(params).toEqual({ page: 2, size: 20 });
  });

  it('sort_whenSet_travelsAsOneWireParameter', () => {
    expect(
      buildUsersAuditParams({ kinds: [], from: '', to: '', page: 0, sort: 'actor,desc' }),
    ).toEqual({ page: 0, size: 20, sort: 'actor,desc' });
  });

  it('kindsAndPeriod_travelAsTheBackendNamesThem', () => {
    // GIVEN local datetime-local bounds
    const query: UserAuditQuery = {
      kinds: ['USER', 'STAFF_INVITATION'],
      from: '2026-10-20T00:00',
      to: '2026-10-27T23:59',
      page: 0,
    };

    // WHEN
    const params = buildUsersAuditParams(query);

    // THEN: `to` is exclusive in users-service, so it is the minute after the one picked
    expect(params.entity).toBe('USER,STAFF_INVITATION');
    expect(params.from).toBe(new Date('2026-10-20T00:00').toISOString());
    expect(params.to).toBe(new Date(new Date('2026-10-27T23:59').getTime() + 60_000).toISOString());
  });
});

describe('UsersAuditService', () => {
  let service: UsersAuditService;
  let http: HttpTestingController;

  beforeEach(() => {
    TestBed.configureTestingModule({
      providers: [
        provideHttpClient(withInterceptors([caseConverterInterceptor])),
        provideHttpClientTesting(),
      ],
    });
    service = TestBed.inject(UsersAuditService);
    http = TestBed.inject(HttpTestingController);
  });

  afterEach(() => http.verify());

  it('resource_readsThePageWithTheSnapshotKeysAsStored', async () => {
    // GIVEN
    const query = signal<UserAuditQuery | undefined>({ kinds: [], from: '', to: '', page: 0 });
    const resource = TestBed.runInInjectionContext(() => service.usersAuditResource(query));
    TestBed.tick();

    // WHEN
    const request = http.expectOne(candidate => candidate.url === API.usersAdminAudit);
    request.flush({
      items: [
        {
          entity_type: 'USER',
          entity_id: ACCOUNT,
          version: 1,
          changed_at: '2026-10-27T15:00:00Z',
          snapshot: { first_names: 'Beto', account_status: 'ACTIVE' },
          current: false,
          changed_fields: null,
        },
      ],
      total: 1,
    });
    await TestBed.inject(ApplicationRef).whenStable();

    // THEN: the global case converter would have renamed first_names
    expect(request.request.params.get('page')).toBe('0');
    expect(request.request.params.has('sort')).toBe(false);
    expect(resource.value()?.items[0].snapshot).toEqual({
      first_names: 'Beto',
      account_status: 'ACTIVE',
    });
  });

  it('resource_sendsSortExactlyOnce', async () => {
    const query = signal<UserAuditQuery>({
      kinds: [],
      from: '',
      to: '',
      page: 0,
      sort: 'entity,asc',
    });
    TestBed.runInInjectionContext(() => service.usersAuditResource(query));
    TestBed.tick();
    const request = http.expectOne(candidate => candidate.url === API.usersAdminAudit);
    expect(request.request.params.getAll('sort')).toEqual(['entity,asc']);
    request.flush({ items: [], total: 0 });
    await TestBed.inject(ApplicationRef).whenStable();
  });

  it('previousState_asksForTheStateRightBeforeTheEntry', async () => {
    // GIVEN an update of a record
    const entry: UserAuditEntry = {
      rowId: `USER:${ACCOUNT}:7`,
      entityType: 'USER',
      entityId: ACCOUNT,
      version: 7,
      changedAt: '2026-10-27T15:00:00Z',
      actorUser: null,
      actorService: null,
      snapshot: { role: 'PROFESSOR' },
      current: false,
      changedFields: ['role'],
    };

    // WHEN
    const previous = firstValueFrom(service.previousState(entry));
    const request = http.expectOne(candidate => candidate.url === API.usersAdminAudit);
    request.flush({
      items: [
        { entity_type: 'USER', entity_id: ACCOUNT, version: 6, snapshot: { role: 'STUDENT' } },
      ],
      total: 7,
    });

    // THEN: the newest state written before this one, of the same record (`to` is exclusive)
    expect(request.request.params.get('entity')).toBe('USER');
    expect(request.request.params.get('entity_id')).toBe(ACCOUNT);
    expect(request.request.params.get('to')).toBe('2026-10-27T15:00:00Z');
    expect(request.request.params.get('size')).toBe('1');
    expect((await previous)?.snapshot).toEqual({ role: 'STUDENT' });
  });

  it('previousState_ofACreation_asksNothing', async () => {
    // GIVEN the first state of a record has no previous one
    const created = {
      rowId: 'r',
      entityType: 'USER',
      entityId: ACCOUNT,
      version: 1,
      changedAt: '2026-10-27T15:00:00Z',
      actorUser: null,
      actorService: null,
      snapshot: {},
      current: false,
      changedFields: null,
    };

    // WHEN / THEN
    expect(await firstValueFrom(service.previousState(created))).toBeNull();
  });

  it('fetchForExport_readsEveryPageUpToTheCap', async () => {
    // GIVEN 130 entries: two pages of the largest size users-service accepts
    const wire = (count: number, from: number): Record<string, unknown>[] =>
      Array.from({ length: count }, (_, i) => ({
        entity_type: 'USER',
        entity_id: ACCOUNT,
        version: from + i,
        changed_at: '2026-10-27T15:00:00Z',
        snapshot: {},
        changed_fields: ['role'],
      }));
    const query = { kinds: ['USER'], from: '', to: '', page: 3, sort: 'action,desc' };

    // WHEN
    const result = firstValueFrom(service.fetchForExport(query));
    const first = http.expectOne(candidate => candidate.params.get('page') === '0');
    first.flush({ items: wire(100, 0), total: 130 });
    const second = http.expectOne(candidate => candidate.params.get('page') === '1');
    second.flush({ items: wire(30, 100), total: 130 });

    // THEN the filters on screen, every match, from the first page whatever page is on screen
    expect(first.request.params.get('size')).toBe('100');
    expect(first.request.params.getAll('sort')).toEqual(['action,desc']);
    expect(second.request.params.getAll('sort')).toEqual(['action,desc']);
    expect(first.request.params.get('entity')).toBe('USER');
    expect((await result).entries).toHaveLength(130);
    expect((await result).truncated).toBe(false);
  });

  it('exportPdf_postsTheRowsAsTheyAreWithoutAToastAndAnswersTheFile', async () => {
    // GIVEN the worded rows of the table
    const request = {
      language: 'es',
      period: 'Últimos 7 días',
      filters: '',
      rows: [
        {
          changedAt: '27/10/2026 12:00',
          actor: 'Ana Pérez',
          action: 'Actualización de rol',
          kind: 'Cuentas',
          subject: 'Beto Gómez',
          changes: 'Rol',
        },
      ],
    };

    // WHEN
    const file = firstValueFrom(service.exportPdf(request));
    const print = http.expectOne('/api/backoffice/audit/users/export');
    print.flush(new Blob(['%PDF'], { type: 'application/pdf' }));

    // THEN: a POST of the body untouched by the case converter, whose failure the panel words
    expect(print.request.method).toBe('POST');
    expect(print.request.responseType).toBe('blob');
    expect(print.request.body).toEqual(request);
    expect(print.request.context.get(SKIP_ERROR_TOAST)).toBe(true);
    expect((await file).type).toBe('application/pdf');
  });

  it('searchPeople_asksTheDirectoryForActiveAccountsByNameEmailOrFileNumber', async () => {
    // GIVEN / WHEN
    const people = firstValueFrom(service.searchPeople(' ana '));
    const request = http.expectOne(candidate => candidate.url === API.users);
    request.flush({
      items: [
        {
          id: ACCOUNT,
          first_names: 'Ana',
          last_names: 'Pérez',
          email: 'usuario14@example.com',
          legajo: '51234',
          role: 'ADMIN',
        },
      ],
      page: 0,
      size: 8,
      total_elements: 1,
      total_pages: 1,
    });

    // THEN
    expect(request.request.params.get('q')).toBe('ana');
    expect(request.request.params.get('size')).toBe('8');
    expect(await people).toEqual([
      { id: ACCOUNT, name: 'Ana Pérez', email: 'usuario14@example.com', legajo: '51234' },
    ]);
  });

  it('searchPeople_noText_listsTheFirstAccountsWithoutAQuery', async () => {
    // GIVEN / WHEN: the pickers open before anything is typed
    const people = firstValueFrom(service.searchPeople('  '));
    const request = http.expectOne(candidate => candidate.url === API.users);
    request.flush({ items: [{ id: ACCOUNT, first_names: 'Ana', last_names: 'Pérez' }] });

    // THEN: no q is sent, and the list is longer than a typed search so there is something to pick
    expect(request.request.params.has('q')).toBe(false);
    expect(request.request.params.get('size')).toBe(String(PEOPLE_PRELOAD_SIZE));
    expect(await people).toHaveLength(1);
  });
});

describe('UsersAuditService people search against an older users-service', () => {
  it('searchPeople_legacyArrayAnswer_isFilteredHereByNameEmailOrFileNumber', async () => {
    // GIVEN a users-service that ignores q/page/size and answers the whole active directory
    TestBed.configureTestingModule({
      providers: [
        provideHttpClient(withInterceptors([caseConverterInterceptor])),
        provideHttpClientTesting(),
      ],
    });
    const service = TestBed.inject(UsersAuditService);
    const http = TestBed.inject(HttpTestingController);
    const person = (
      id: string,
      first: string,
      email: string,
      legajo: string | null,
    ): Record<string, unknown> => ({
      id,
      first_names: first,
      last_names: 'Demo',
      email,
      legajo,
    });

    // WHEN
    const people = firstValueFrom(service.searchPeople('ADMIN'));
    http
      .expectOne(candidate => candidate.url === API.users)
      .flush([
        person('1', 'Admin 3', 'usuario31@example.com', null),
        person('2', 'Profesor 1', 'usuario32@example.com', '51234'),
        person('3', 'Ana', 'usuario33@example.com', null),
      ]);

    // THEN case-insensitive, over the same fields the backend search reads
    expect((await people).map(found => found.id)).toEqual(['1', '3']);
    http.verify();
  });
});

describe('buildUsersAuditParams with people', () => {
  it('responsibleAndAccount_travelAsActorAndEntityId', () => {
    // GIVEN / WHEN
    const params = buildUsersAuditParams({
      kinds: [],
      from: '',
      to: '',
      page: 0,
      actor: ACCOUNT,
      account: '33333333-3333-4333-8333-333333333333',
    });

    // THEN
    expect(params.actor).toBe(ACCOUNT);
    expect(params.entity_id).toBe('33333333-3333-4333-8333-333333333333');
  });
});
