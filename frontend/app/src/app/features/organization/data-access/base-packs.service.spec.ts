import { provideHttpClient, withInterceptors } from '@angular/common/http';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';
import { ApplicationRef } from '@angular/core';
import { TestBed } from '@angular/core/testing';
import { afterEach, beforeEach, describe, expect, it } from 'vitest';

import { API } from '../../../core/config/api.config';
import { SKIP_ERROR_TOAST } from '../../../core/http/http-context-tokens';
import { caseConverterInterceptor } from '../../../core/interceptors/case-converter.interceptor';
import { BASE_PACK_HISTORY_LIMIT, BasePacksService } from './base-packs.service';

describe('BasePacksService', () => {
  let http: HttpTestingController;
  let service: BasePacksService;

  beforeEach(() => {
    TestBed.configureTestingModule({
      providers: [
        provideHttpClient(withInterceptors([caseConverterInterceptor])),
        provideHttpClientTesting(),
      ],
    });
    http = TestBed.inject(HttpTestingController);
    service = TestBed.inject(BasePacksService);
  });

  afterEach(() => http.verify({ ignoreCancelled: true }));

  it('reads the latest history entries and converts their fields from snake_case', async () => {
    const resource = TestBed.runInInjectionContext(() => service.history());
    TestBed.tick();

    const request = http.expectOne(
      `${API.platformBasePackHistory}?limit=${BASE_PACK_HISTORY_LIMIT}`,
    );
    expect(request.request.method).toBe('GET');
    expect(request.request.context.get(SKIP_ERROR_TOAST)).toBe(true);
    request.flush([
      {
        id: 'entry-1',
        pack_key: 'GESTOR',
        code: 'course.stats.read',
        action: 'REMOVED',
        actor_id: 'actor-1',
        actor_name: 'Ada Lovelace',
        created_at: '2026-10-25T12:00:00Z',
      },
    ]);
    await TestBed.inject(ApplicationRef).whenStable();

    expect(resource.value()?.[0]?.packKey).toBe('GESTOR');
    expect(resource.value()?.[0]?.actorName).toBe('Ada Lovelace');
    expect(resource.value()?.[0]?.createdAt).toBe('2026-10-25T12:00:00Z');
  });

  it('adds and removes one permission of one base pack by its path', () => {
    service.addPermission('ADMIN', 'course.stats.read').subscribe();
    const add = http.expectOne(API.platformBasePackPermission('ADMIN', 'course.stats.read'));
    expect(add.request.method).toBe('PUT');
    expect(add.request.context.get(SKIP_ERROR_TOAST)).toBe(true);
    add.flush(null, { status: 204, statusText: 'No Content' });

    service.removePermission('STUDENT', 'course.surveys.respond').subscribe();
    const remove = http.expectOne(
      API.platformBasePackPermission('STUDENT', 'course.surveys.respond'),
    );
    expect(remove.request.method).toBe('DELETE');
    expect(remove.request.context.get(SKIP_ERROR_TOAST)).toBe(true);
    remove.flush(null, { status: 204, statusText: 'No Content' });
  });
});
