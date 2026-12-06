import { provideHttpClient, withInterceptors } from '@angular/common/http';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';
import { TestBed } from '@angular/core/testing';

import { firstValueFrom } from 'rxjs';

import { environment } from '../../../../environments/environment';
import { SKIP_ERROR_TOAST } from '../../../core/interceptors/auth.interceptor';
import { caseConverterInterceptor } from '../../../core/interceptors/case-converter.interceptor';
import { describeCommunityFailure } from './community.errors';
import type { ModeratorQuery } from './community.models';
import { CohortModeratorsService } from './cohort-moderators.service';

const URL = `${environment.apiUrl}/community/cohorts/cohort-1/moderators`;

/** First page, newest first, every status. */
const QUERY: ModeratorQuery = { page: 0, size: 10, sort: 'ASSIGNED_AT', direction: 'DESC' };

describe('CohortModeratorsService', () => {
  let service: CohortModeratorsService;
  let controller: HttpTestingController;

  beforeEach(() => {
    TestBed.configureTestingModule({
      providers: [
        provideHttpClient(withInterceptors([caseConverterInterceptor])),
        provideHttpClientTesting(),
      ],
    });
    service = TestBed.inject(CohortModeratorsService);
    controller = TestBed.inject(HttpTestingController);
  });

  afterEach(() => controller.verify());

  it('lists the assignments and reads them in camelCase', async () => {
    const promise = firstValueFrom(service.list('cohort-1', QUERY));

    const request = controller.expectOne(r => r.url === URL);
    expect(request.request.method).toBe('GET');
    request.flush({
      items: [
        {
          id: 'a-1',
          student_user_id: 'user-2',
          assigned_by_user_id: 'user-9',
          assigned_at: '2026-10-19T12:00:00Z',
          expires_at: null,
          revoked_at: '2026-10-20T12:00:00Z',
          revoked_by_user_id: 'user-9',
          reason: 'helps a lot',
          revocation_reason: 'term ended',
          active: false,
        },
      ],
      page: 0,
      size: 10,
      total: 1,
      active_student_ids: ['user-3'],
    });

    const page = await promise;
    const [first] = page.items;
    expect(page.total).toBe(1);
    expect(page.activeStudentIds).toEqual(['user-3']);
    expect(first.studentUserId).toBe('user-2');
    expect(first.assignedByUserId).toBe('user-9');
    expect(first.revokedByUserId).toBe('user-9');
    expect(first.revocationReason).toBe('term ended');
    expect(first.active).toBe(false);
  });

  it('asks the backend for the page, the order and only the filters that are set', () => {
    service.list('cohort-1', QUERY).subscribe();
    service.list('cohort-1', { ...QUERY, status: 'REVOKED', search: 'ana', page: 2 }).subscribe();

    const [plain, filtered] = controller.match(r => r.url === URL);
    expect(plain.request.params.toString()).toBe('page=0&size=10&sort=ASSIGNED_AT&direction=DESC');
    expect(filtered.request.params.toString()).toBe(
      'page=2&size=10&sort=ASSIGNED_AT&direction=DESC&status=REVOKED&search=ana',
    );
    plain.flush({ items: [], page: 0, size: 10, total: 0, active_student_ids: [] });
    filtered.flush({ items: [], page: 2, size: 10, total: 0, active_student_ids: [] });
  });

  it('assigns a moderator with a snake_case body', async () => {
    const promise = firstValueFrom(
      service.assign('cohort-1', {
        studentUserId: 'user-2',
        reason: 'helps a lot',
        expiresAt: '2026-12-01T00:00:00Z',
      }),
    );

    const request = controller.expectOne(URL);
    expect(request.request.method).toBe('POST');
    expect(request.request.body).toEqual({
      student_user_id: 'user-2',
      reason: 'helps a lot',
      expires_at: '2026-12-01T00:00:00Z',
    });
    request.flush({
      id: 'a-1',
      student_user_id: 'user-2',
      assigned_by_user_id: 'user-9',
      assigned_at: '2026-10-19T12:00:00Z',
      expires_at: '2026-12-01T00:00:00Z',
      revoked_at: null,
      revoked_by_user_id: null,
      reason: 'helps a lot',
      revocation_reason: null,
      active: true,
    });

    const created = await promise;
    expect(created.active).toBe(true);
    expect(created.expiresAt).toBe('2026-12-01T00:00:00Z');
  });

  it('revokes with a DELETE that carries the revocation reason in snake_case', async () => {
    const promise = firstValueFrom(
      service.revoke('cohort-1', 'user-2', { revocationReason: 'term ended' }),
    );

    const request = controller.expectOne(`${URL}/user-2`);
    expect(request.request.method).toBe('DELETE');
    expect(request.request.body).toEqual({ revocation_reason: 'term ended' });
    request.flush(null, { status: 204, statusText: 'No Content' });

    expect(await promise).toBeNull();
  });

  it('keeps list, assign and revoke failures out of the global error toast', () => {
    service.list('cohort-1', QUERY).subscribe();
    service.assign('cohort-1', { studentUserId: 'user-2' }).subscribe();
    service.revoke('cohort-1', 'user-2', { revocationReason: 'x' }).subscribe();

    const all = controller.match(() => true);
    expect(all.length).toBe(3);
    for (const r of all) expect(r.request.context.get(SKIP_ERROR_TOAST)).toBe(true);
    all.forEach(r => r.flush(null));
  });

  describe('failures', () => {
    const problem = (status: number, slug: string, extra: object = {}): object => ({
      type: `https://tpi.utn.frc/errors/${slug}`,
      title: 'Failure',
      status,
      detail: 'detail',
      instance: '/api/community',
      ...extra,
    });

    async function failureOf(
      call: Promise<unknown>,
      status: number,
      body: object,
    ): Promise<unknown> {
      const request = controller.expectOne(() => true);
      request.flush(body, {
        status,
        statusText: 'Failure',
        headers: { 'content-type': 'application/problem+json' },
      });
      return call.then(
        () => {
          throw new Error('expected a failure');
        },
        (error: unknown) => error,
      );
    }

    it('maps 409 on assign to the conflict message', async () => {
      const error = await failureOf(
        firstValueFrom(service.assign('cohort-1', { studentUserId: 'user-2' })),
        409,
        problem(409, 'conflict'),
      );
      expect(describeCommunityFailure(error, 'assign')).toBe('community.errors.assign.conflict');
    });

    it('maps 422 on assign to the invalid message', async () => {
      const error = await failureOf(
        firstValueFrom(service.assign('cohort-1', { studentUserId: 'user-2' })),
        422,
        problem(422, 'validation-failed'),
      );
      expect(describeCommunityFailure(error, 'assign')).toBe('community.errors.assign.invalid');
    });

    it('maps 404 on revoke to the notFound message', async () => {
      const error = await failureOf(
        firstValueFrom(service.revoke('cohort-1', 'user-2', { revocationReason: 'x' })),
        404,
        problem(404, 'not-found'),
      );
      expect(describeCommunityFailure(error, 'revoke')).toBe('community.errors.revoke.notFound');
    });

    it('maps 403 on list to the forbidden message', async () => {
      const error = await failureOf(
        firstValueFrom(service.list('cohort-1', QUERY)),
        403,
        problem(403, 'access-denied'),
      );
      expect(describeCommunityFailure(error, 'load')).toBe('community.errors.load.forbidden');
    });
  });
});
