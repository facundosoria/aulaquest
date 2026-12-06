import { signal } from '@angular/core';
import { provideHttpClient } from '@angular/common/http';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';
import { TestBed } from '@angular/core/testing';
import { it, vi } from 'vitest';
import { throwError } from 'rxjs';
import { SKIP_ERROR_TOAST } from '../../../../core/http';
import { HttpGenericService } from '../../../../core/http/http-generic.service';
import { ApiError } from '../../../../core/models/problem-details.model';

import { ApiResponse } from '../../../../core/models/api-response.model';
import { NewBadge, StudentBadges } from '../badges/badges.models';
import { BackendBadgeResponse, BackendStudentBadges } from './backend-badges.dto';
import { BadgesApiError, HttpBadgesAdapter } from './http-badges.adapter';

describe('HttpBadgesAdapter', () => {
  let adapter: HttpBadgesAdapter;
  let httpTesting: HttpTestingController;

  const COURSE_ID = 'course-uuid-123';

  it('uses a reactive catalog and cancels the previous course request', async () => {
    const course = signal<string | undefined>('old-course');
    const query = TestBed.runInInjectionContext(() => adapter.catalogResource(course));
    TestBed.tick();
    const oldRead = httpTesting.expectOne('/api/roadmap/courses/old-course/badges');
    // The catalog page shows a failed read as its own error state.
    expect(oldRead.request.context.get(SKIP_ERROR_TOAST)).toBe(true);
    course.set('new-course');
    TestBed.tick();
    expect(oldRead.cancelled).toBe(true);
    httpTesting
      .expectOne('/api/roadmap/courses/new-course/badges')
      .flush({ data: [], success: true, timestamp: '' });
    await Promise.resolve();
    expect(query.value()).toEqual([]);
    course.set(undefined);
    TestBed.tick();
    expect(query.hasValue()).toBe(false);
  });

  it('moves a failed HTTP catalog through loading to success on retry', async () => {
    const query = TestBed.runInInjectionContext(() => adapter.catalogResource(() => COURSE_ID));
    TestBed.tick();
    httpTesting
      .expectOne(`/api/roadmap/courses/${COURSE_ID}/badges`)
      .flush({}, { status: 500, statusText: 'Unavailable' });
    await Promise.resolve();
    expect(query.error()).toBeTruthy();
    expect(query.isLoading()).toBe(false);

    const previousError = query.error();
    expect(query.reload()).toBe(true);
    TestBed.tick();
    expect(query.isLoading()).toBe(true);
    // Angular keeps the previous error while reloading; the page hides it during loading.
    expect(query.error()).toBe(previousError);
    httpTesting
      .expectOne(`/api/roadmap/courses/${COURSE_ID}/badges`)
      .flush({ data: [], success: true, timestamp: '' });
    await Promise.resolve();
    expect(query.isLoading()).toBe(false);
    expect(query.error()).toBeUndefined();
    expect(query.value()).toEqual([]);
  });

  it('cancels a pending HTTP retry when another course becomes current', async () => {
    const course = signal<string | undefined>('old-course');
    const query = TestBed.runInInjectionContext(() => adapter.catalogResource(course));
    TestBed.tick();
    httpTesting
      .expectOne('/api/roadmap/courses/old-course/badges')
      .flush({}, { status: 500, statusText: 'Unavailable' });
    await Promise.resolve();
    expect(query.error()).toBeTruthy();
    query.reload();
    TestBed.tick();
    const obsolete = httpTesting.expectOne('/api/roadmap/courses/old-course/badges');
    course.set('new-course');
    TestBed.tick();
    expect(obsolete.cancelled).toBe(true);
    expect(query.isLoading()).toBe(true);
    httpTesting
      .expectOne('/api/roadmap/courses/new-course/badges')
      .flush({ data: [], success: true, timestamp: '' });
    await Promise.resolve();
    expect(query.error()).toBeUndefined();
    expect(query.isLoading()).toBe(false);
    expect(query.value()).toEqual([]);
    // A cancelled HTTP response cannot be delivered into the new course resource.
    expect(() => obsolete.flush({ data: [{ id: 'obsolete' }] })).toThrow(/cancelled/i);
  });

  it.each([401, 403, 404, 409, 422, 500])(
    'preserves status %s from an intercepted ApiError without copying server text',
    status => {
      const problem = new ApiError(
        {
          status,
          type: 'about:blank',
          title: 'PRIVATE TITLE',
          detail: 'PRIVATE DETAIL',
          instance: '/test',
          requestId: 'test-request',
          code: 'BADGE_CODE',
        },
        null,
      );
      vi.spyOn(TestBed.inject(HttpGenericService), 'get').mockReturnValueOnce(
        throwError(() => problem),
      );
      let failure: BadgesApiError | undefined;
      adapter.getCatalog(COURSE_ID).subscribe({
        error: (error: BadgesApiError) => {
          failure = error;
        },
      });
      expect(failure?.status).toBe(status);
      expect(failure?.code).toBe('BADGE_CODE');
      expect(failure?.message).not.toContain('PRIVATE');
    },
  );

  beforeEach(() => {
    TestBed.configureTestingModule({
      providers: [provideHttpClient(), provideHttpClientTesting(), HttpBadgesAdapter],
    });

    adapter = TestBed.inject(HttpBadgesAdapter);
    httpTesting = TestBed.inject(HttpTestingController);
  });

  afterEach(() => {
    try {
      httpTesting.verify();
    } finally {
      // A failed assertion or pending-request check must not poison the following test's injector.
      TestBed.resetTestingModule();
    }
  });

  describe('getCatalog', () => {
    it('maps BadgeResponse list to BadgeCatalog list', () => {
      const mockResponse: BackendBadgeResponse[] = [
        {
          id: 'b-sys-1',
          origin: 'SYSTEM',
          type: 'CROSS_CUTTING',
          name: 'Paso Firme',
          description: 'Completar sección',
          criterion: 'SECTION_NO_LIVES_LOST',
          criterionValue: null,
          nodeId: null,
          iconCode: 'GENERIC_STAR',
        },
        {
          id: 'b-teach-1',
          origin: 'TEACHER',
          type: 'PER_NODE',
          name: 'Maestro del Algoritmo',
          description: 'Insignia por nodo',
          criterion: 'SPECIFIC_MANDATORY_NODE',
          criterionValue: null,
          nodeId: 'node-uuid-456',
          iconCode: 'GENERIC_GEM',
        },
      ];

      const envelope: ApiResponse<BackendBadgeResponse[]> = {
        success: true,
        data: mockResponse,
        timestamp: '2026-10-06T00:00:00Z',
      };

      let result: unknown;
      adapter.getCatalog(COURSE_ID).subscribe(badges => {
        result = badges;
      });

      const req = httpTesting.expectOne(`/api/roadmap/courses/${COURSE_ID}/badges`);
      expect(req.request.method).toBe('GET');
      req.flush(envelope);

      expect(result).toEqual([
        {
          badgeId: 'b-sys-1',
          code: 'GENERIC_STAR',
          name: 'Paso Firme',
          description: 'Completar sección',
          type: 'CROSS_CUTTING',
          origin: 'SYSTEM',
          criterion: 'SECTION_NO_LIVES_LOST',
          valueCriterion: undefined,
          nodeId: undefined,
        },
        {
          badgeId: 'b-teach-1',
          code: 'GENERIC_GEM',
          name: 'Maestro del Algoritmo',
          description: 'Insignia por nodo',
          type: 'PER_NODE',
          origin: 'TEACHER',
          criterion: 'SPECIFIC_MANDATORY_NODE',
          valueCriterion: undefined,
          nodeId: 'node-uuid-456',
        },
      ]);
    });
  });

  describe('create', () => {
    it('sends correct BadgeRequest body and maps BadgeResponse back to BadgeCatalog', () => {
      const newBadge: NewBadge = {
        name: 'Super Estrella',
        icon: 'GENERIC_STAR',
        type: 'CROSS_CUTTING',
        criterion: 'MIN_XP',
        valueCriterion: 500,
      };

      const backendResponse: BackendBadgeResponse = {
        id: 'new-badge-uuid',
        origin: 'TEACHER',
        type: 'CROSS_CUTTING',
        name: 'Super Estrella',
        description: 'XP mínimo acumulado: 500',
        criterion: 'MIN_XP',
        criterionValue: 500,
        nodeId: null,
        iconCode: 'GENERIC_STAR',
      };

      const envelope: ApiResponse<BackendBadgeResponse> = {
        success: true,
        data: backendResponse,
        timestamp: '2026-10-06T00:00:00Z',
      };

      let result: unknown;
      adapter.create(COURSE_ID, newBadge).subscribe(badge => {
        result = badge;
      });

      const req = httpTesting.expectOne(`/api/roadmap/courses/${COURSE_ID}/badges`);
      expect(req.request.method).toBe('POST');
      // The form shows why a save failed: no global toast on top.
      expect(req.request.context.get(SKIP_ERROR_TOAST)).toBe(true);
      expect(req.request.body).toEqual({
        name: 'Super Estrella',
        description: 'XP mínimo acumulado: 500',
        type: 'CROSS_CUTTING',
        criterion: 'MIN_XP',
        criterionValue: 500,
        nodeId: null,
        iconCode: 'GENERIC_STAR',
        iconTier: null,
      });
      req.flush(envelope);

      expect(result).toEqual({
        badgeId: 'new-badge-uuid',
        code: 'GENERIC_STAR',
        name: 'Super Estrella',
        description: 'XP mínimo acumulado: 500',
        type: 'CROSS_CUTTING',
        origin: 'TEACHER',
        criterion: 'MIN_XP',
        valueCriterion: 500,
        nodeId: undefined,
      });
    });

    it('defaults criterion to SPECIFIC_MANDATORY_NODE for PER_NODE badges when criterion is omitted', () => {
      const perNodeBadge: NewBadge = {
        name: 'Desafío Resuelto',
        icon: 'GENERIC_SWORD',
        type: 'PER_NODE',
        nodeId: 'node-uuid-789',
      };

      adapter.create(COURSE_ID, perNodeBadge).subscribe();

      const req = httpTesting.expectOne(`/api/roadmap/courses/${COURSE_ID}/badges`);
      expect(req.request.body).toEqual({
        name: 'Desafío Resuelto',
        description: 'Insignia por nodo — se otorga al completar el nodo elegido.',
        type: 'PER_NODE',
        criterion: 'SPECIFIC_MANDATORY_NODE',
        criterionValue: null,
        nodeId: 'node-uuid-789',
        iconCode: 'GENERIC_SWORD',
        iconTier: null,
      });
      req.flush({ success: true, data: {} });
    });
  });

  describe('update (HU-20, T-30.1)', () => {
    it('replaces the badge with PUT, keeping its rule and sending the edited texts and icon', () => {
      const edited: NewBadge = {
        name: 'Experto en funciones',
        description: 'Completá el desafío de Funciones.',
        icon: 'GENERIC_GEM',
        type: 'PER_NODE',
        criterion: 'SPECIFIC_MANDATORY_NODE',
        nodeId: 'node-7',
      };
      let result: unknown;

      adapter.update(COURSE_ID, 'badge-9', edited).subscribe(badge => (result = badge));

      const req = httpTesting.expectOne(`/api/roadmap/courses/${COURSE_ID}/badges/badge-9`);
      expect(req.request.method).toBe('PUT');
      expect(req.request.context.get(SKIP_ERROR_TOAST)).toBe(true);
      expect(req.request.body).toEqual({
        name: 'Experto en funciones',
        description: 'Completá el desafío de Funciones.',
        type: 'PER_NODE',
        criterion: 'SPECIFIC_MANDATORY_NODE',
        criterionValue: null,
        nodeId: 'node-7',
        iconCode: 'GENERIC_GEM',
        iconTier: null,
      });
      req.flush({
        success: true,
        timestamp: '2026-10-17T00:00:00Z',
        data: {
          id: 'badge-9',
          origin: 'TEACHER',
          type: 'PER_NODE',
          name: 'Experto en funciones',
          description: 'Completá el desafío de Funciones.',
          criterion: 'SPECIFIC_MANDATORY_NODE',
          criterionValue: null,
          nodeId: 'node-7',
          iconCode: 'GENERIC_GEM',
        },
      });

      expect((result as { badgeId: string }).badgeId).toBe('badge-9');
      expect((result as { name: string }).name).toBe('Experto en funciones');
    });

    it('propagates a typed BadgesApiError when the backend refuses a system badge (403)', () => {
      let error: unknown;

      adapter
        .update(COURSE_ID, 'system-1', {
          name: 'X',
          icon: 'GENERIC_GEM',
          type: 'CROSS_CUTTING',
          criterion: 'MIN_XP',
          valueCriterion: 1,
        })
        .subscribe({ error: (err: unknown) => (error = err) });

      httpTesting
        .expectOne(`/api/roadmap/courses/${COURSE_ID}/badges/system-1`)
        .flush(
          { type: 'about:blank', title: 'Forbidden' },
          { status: 403, statusText: 'Forbidden' },
        );

      expect(error).toBeInstanceOf(BadgesApiError);
      expect((error as BadgesApiError).status).toBe(403);
    });
  });

  describe('remove (HU-20, T-30.2)', () => {
    it('sends a DELETE to the badge route and completes with no body (204)', () => {
      let completed = false;

      adapter.remove(COURSE_ID, 'badge-9').subscribe({
        next: () => (completed = true),
      });

      const req = httpTesting.expectOne(`/api/roadmap/courses/${COURSE_ID}/badges/badge-9`);
      expect(req.request.method).toBe('DELETE');
      // The catalog shows a failed removal in its own callout.
      expect(req.request.context.get(SKIP_ERROR_TOAST)).toBe(true);

      req.flush(null, { status: 204, statusText: 'No Content' });

      expect(completed).toBe(true);
    });

    it('propagates a typed BadgesApiError when the professor is not the owner (403)', () => {
      let error: unknown;

      adapter.remove(COURSE_ID, 'badge-9').subscribe({ error: (err: unknown) => (error = err) });

      httpTesting
        .expectOne(`/api/roadmap/courses/${COURSE_ID}/badges/badge-9`)
        .flush(
          { detail: 'course.not-owner', title: 'Forbidden' },
          { status: 403, statusText: 'Forbidden' },
        );

      expect(error).toBeInstanceOf(BadgesApiError);
      expect((error as BadgesApiError).status).toBe(403);
      expect((error as BadgesApiError).code).toBe('course.not-owner');
    });

    it('propagates a typed BadgesApiError when the badge was already removed (404)', () => {
      let error: unknown;

      adapter.remove(COURSE_ID, 'badge-9').subscribe({ error: (err: unknown) => (error = err) });

      httpTesting
        .expectOne(`/api/roadmap/courses/${COURSE_ID}/badges/badge-9`)
        .flush(
          { detail: 'badge.not-found', title: 'Not Found' },
          { status: 404, statusText: 'Not Found' },
        );

      expect(error).toBeInstanceOf(BadgesApiError);
      expect((error as BadgesApiError).status).toBe(404);
    });
  });

  describe('error handling', () => {
    it('propagates typed BadgesApiError on 409 conflict (duplicate name)', () => {
      let apiError: BadgesApiError | undefined;
      adapter
        .create(COURSE_ID, {
          name: 'Duplicada',
          icon: 'GENERIC_STAR',
          type: 'CROSS_CUTTING',
          criterion: 'MIN_XP',
          valueCriterion: 100,
        })
        .subscribe({
          next: () => fail('should have failed with 409'),
          error: (err: unknown) => {
            apiError = err as BadgesApiError;
          },
        });

      const req = httpTesting.expectOne(`/api/roadmap/courses/${COURSE_ID}/badges`);
      req.flush(
        { detail: 'badge.duplicate-name', title: 'Conflict' },
        { status: 409, statusText: 'Conflict' },
      );

      expect(apiError instanceof BadgesApiError).toBe(true);
      expect(apiError?.status).toBe(409);
      expect(apiError?.code).toBe('badge.duplicate-name');
    });

    it('propagates typed BadgesApiError on 403 forbidden (not owner)', () => {
      let apiError: BadgesApiError | undefined;
      adapter.getCatalog(COURSE_ID).subscribe({
        next: () => fail('should have failed with 403'),
        error: (err: unknown) => {
          apiError = err as BadgesApiError;
        },
      });

      const req = httpTesting.expectOne(`/api/roadmap/courses/${COURSE_ID}/badges`);
      req.flush(
        { detail: 'course.not-owner', title: 'Forbidden' },
        { status: 403, statusText: 'Forbidden' },
      );

      expect(apiError instanceof BadgesApiError).toBe(true);
      expect(apiError?.status).toBe(403);
      expect(apiError?.code).toBe('course.not-owner');
    });

    it('propagates typed BadgesApiError on 400 bad request (invalid criterion or icon)', () => {
      let apiError: BadgesApiError | undefined;
      adapter
        .create(COURSE_ID, {
          name: 'Invalida',
          icon: 'INVALID_ICON',
          type: 'CROSS_CUTTING',
          criterion: 'MIN_XP',
        })
        .subscribe({
          next: () => fail('should have failed with 400'),
          error: (err: unknown) => {
            apiError = err as BadgesApiError;
          },
        });

      const req = httpTesting.expectOne(`/api/roadmap/courses/${COURSE_ID}/badges`);
      req.flush(
        { detail: 'badge.icon-invalid', title: 'Bad Request' },
        { status: 400, statusText: 'Bad Request' },
      );

      expect(apiError instanceof BadgesApiError).toBe(true);
      expect(apiError?.status).toBe(400);
      expect(apiError?.code).toBe('badge.invalid');
    });
  });

  describe('getStudentBadges', () => {
    const STUDENT_ID = 'student-uuid-456';

    it('fetches from /api/roadmap/courses/{courseId}/students/{studentId}/badges and maps earned and pending badges', () => {
      const mockResponse: BackendStudentBadges = {
        earned: [
          {
            badgeId: 'b-earned-1',
            name: 'Paso Firme',
            description: 'Completar sección',
            iconCode: 'GENERIC_STAR',
            type: 'CROSS_CUTTING',
            criterion: 'SECTION_NO_LIVES_LOST',
            criterionValue: null,
            nodeId: null,
            awardedAt: '2026-10-06T12:00:00Z',
          },
        ],
        pending: [
          {
            badgeId: 'b-pending-1',
            name: 'Maestro del Algoritmo',
            description: 'Insignia por nodo',
            iconCode: 'GENERIC_GEM',
            type: 'PER_NODE',
            criterion: 'SPECIFIC_MANDATORY_NODE',
            criterionValue: null,
            nodeId: 'node-uuid-789',
            awardedAt: null,
          },
        ],
      };

      const envelope: ApiResponse<BackendStudentBadges> = {
        success: true,
        data: mockResponse,
        timestamp: '2026-10-06T00:00:00Z',
      };

      let result: StudentBadges | undefined;
      adapter.getStudentBadges(COURSE_ID, STUDENT_ID).subscribe(badges => {
        result = badges;
      });

      const req = httpTesting.expectOne(
        `/api/roadmap/courses/${COURSE_ID}/students/${STUDENT_ID}/badges`,
      );
      expect(req.request.method).toBe('GET');
      // Its readers show their own error state.
      expect(req.request.context.get(SKIP_ERROR_TOAST)).toBe(true);
      req.flush(envelope);

      expect(result).toEqual({
        earned: [
          {
            badgeId: 'b-earned-1',
            code: 'GENERIC_STAR',
            name: 'Paso Firme',
            description: 'Completar sección',
            type: 'CROSS_CUTTING',
            criterion: 'SECTION_NO_LIVES_LOST',
            valueCriterion: undefined,
            nodeId: undefined,
            grantedIn: '2026-10-06T12:00:00Z',
          },
        ],
        pending: [
          {
            badgeId: 'b-pending-1',
            code: 'GENERIC_GEM',
            name: 'Maestro del Algoritmo',
            description: 'Insignia por nodo',
            type: 'PER_NODE',
            criterion: 'SPECIFIC_MANDATORY_NODE',
            valueCriterion: undefined,
            nodeId: 'node-uuid-789',
            grantedIn: undefined,
          },
        ],
      });
    });

    it('wraps a 403 into BadgesApiError', () => {
      let apiError: BadgesApiError | undefined;
      adapter.getStudentBadges(COURSE_ID, STUDENT_ID).subscribe({
        next: () => fail('should have failed with 403'),
        error: (err: unknown) => {
          apiError = err as BadgesApiError;
        },
      });

      const req = httpTesting.expectOne(
        `/api/roadmap/courses/${COURSE_ID}/students/${STUDENT_ID}/badges`,
      );
      req.flush(
        { detail: 'student.not-enrolled', title: 'Forbidden' },
        { status: 403, statusText: 'Forbidden' },
      );

      expect(apiError instanceof BadgesApiError).toBe(true);
      expect(apiError?.status).toBe(403);
    });
  });

  describe('getLevelCount', () => {
    const URL = `/api/roadmap/courses/${COURSE_ID}/effective-parameters`;

    // The interceptor of the app turns every response into camelCase before the adapter reads it.
    it('counts the levels of the course curve, bare or inside the envelope', () => {
      const counts: (number | null)[] = [];
      const curve = [
        { level: 1, xpRequired: 0 },
        { level: 2, xpRequired: 500 },
        { level: 3, xpRequired: 1200 },
      ];

      adapter.getLevelCount(COURSE_ID).subscribe(n => counts.push(n));
      httpTesting.expectOne(URL).flush({ levelCurve: curve });
      adapter.getLevelCount(COURSE_ID).subscribe(n => counts.push(n));
      httpTesting.expectOne(URL).flush({ data: { levelCurve: curve }, success: true });

      expect(counts).toEqual([3, 3]);
    });

    it('answers null when the course sends no curve', () => {
      let count: number | null | undefined;

      adapter.getLevelCount(COURSE_ID).subscribe(n => (count = n));
      httpTesting.expectOne(URL).flush({ levelCurve: [] });

      expect(count).toBeNull();
    });
  });

  describe('setHidden', () => {
    const URL = `/api/roadmap/courses/${COURSE_ID}/badges/b-sys/hidden`;

    it('PUTs the flag and maps the badge with its hidden state', () => {
      let badge: { badgeId: string; hidden?: boolean } | undefined;

      adapter.setHidden(COURSE_ID, 'b-sys', true).subscribe(b => (badge = b));
      const req = httpTesting.expectOne(URL);
      expect(req.request.method).toBe('PUT');
      expect(req.request.body).toEqual({ hidden: true });
      req.flush({
        success: true,
        timestamp: '',
        data: {
          id: 'b-sys',
          origin: 'SYSTEM',
          type: 'CROSS_CUTTING',
          name: 'Explorador',
          description: '',
          iconCode: 'badge_explorer',
          hidden: true,
        },
      });

      expect(badge?.badgeId).toBe('b-sys');
      expect(badge?.hidden).toBe(true);
    });

    it('wraps a 400 (not a system badge) into BadgesApiError', () => {
      let error: unknown;

      adapter.setHidden(COURSE_ID, 'b-sys', true).subscribe({ error: (e: unknown) => (error = e) });
      httpTesting.expectOne(URL).flush({}, { status: 400, statusText: 'Bad Request' });

      expect(error instanceof BadgesApiError).toBe(true);
      expect((error as BadgesApiError).status).toBe(400);
    });
  });
});
