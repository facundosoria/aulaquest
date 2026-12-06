import { provideHttpClient, withInterceptors } from '@angular/common/http';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';
import { signal } from '@angular/core';
import { TestBed } from '@angular/core/testing';

import { firstValueFrom } from 'rxjs';

import { environment } from '../../../../environments/environment';
import { caseConverterInterceptor } from '../../../core/interceptors/case-converter.interceptor';
import type { ReportPageQuery } from './community.models';
import { CommunityService } from './community.service';

const API = `${environment.apiUrl}/community`;

describe('CommunityService reports and moderation', () => {
  let service: CommunityService;
  let controller: HttpTestingController;

  beforeEach(() => {
    TestBed.configureTestingModule({
      providers: [
        // The wire translation is part of the contract: requests leave in snake_case and
        // responses come back in camelCase, so the spec registers the real interceptor.
        provideHttpClient(withInterceptors([caseConverterInterceptor])),
        provideHttpClientTesting(),
      ],
    });
    service = TestBed.inject(CommunityService);
    controller = TestBed.inject(HttpTestingController);
  });

  afterEach(() => controller.verify());

  describe('createReport', () => {
    it('sends the report in snake_case and returns the created report', async () => {
      const promise = firstValueFrom(
        service.createReport('cohort-1', {
          targetType: 'ANSWER',
          targetId: 'answer-9',
          reason: 'OFFENSIVE',
          description: 'insultos',
        }),
      );

      const request = controller.expectOne(`${API}/cohorts/cohort-1/reports`);
      expect(request.request.method).toBe('POST');
      expect(request.request.body).toEqual({
        target_type: 'ANSWER',
        target_id: 'answer-9',
        reason: 'OFFENSIVE',
        description: 'insultos',
      });
      request.flush({
        id: 'report-1',
        cohort_id: 'cohort-1',
        target_type: 'ANSWER',
        target_id: 'answer-9',
        reason: 'OFFENSIVE',
        description: 'insultos',
        status: 'PENDING',
        created_at: '2026-10-19T12:00:00Z',
      });

      const report = await promise;
      expect(report.id).toBe('report-1');
      expect(report.status).toBe('PENDING');
      expect(report.targetType).toBe('ANSWER');
    });

    it('keeps the description null when the reader left it out', async () => {
      const promise = firstValueFrom(
        service.createReport('cohort-1', {
          targetType: 'POST',
          targetId: 'post-1',
          reason: 'SPAM',
          description: null,
        }),
      );

      const request = controller.expectOne(`${API}/cohorts/cohort-1/reports`);
      expect(request.request.body).toEqual({
        target_type: 'POST',
        target_id: 'post-1',
        reason: 'SPAM',
        description: null,
      });
      request.flush({
        id: 'report-2',
        cohort_id: 'cohort-1',
        target_type: 'POST',
        target_id: 'post-1',
        reason: 'SPAM',
        description: null,
        status: 'PENDING',
        created_at: '2026-10-19T12:00:00Z',
      });

      const created = await promise;
      expect(created.status).toBe('PENDING');
    });
  });
  describe('moderate', () => {
    it('posts the action to the segment of the moderated kind, in snake_case', async () => {
      const promise = firstValueFrom(
        service.moderate('COMMENT', 'comment-3', {
          action: 'HIDE',
          reason: 'insultos',
          reportId: 'report-1',
        }),
      );

      const request = controller.expectOne(`${API}/comments/comment-3/moderation`);
      expect(request.request.method).toBe('POST');
      expect(request.request.body).toEqual({
        action: 'HIDE',
        reason: 'insultos',
        report_id: 'report-1',
      });
      request.flush({
        target_type: 'COMMENT',
        target_id: 'comment-3',
        action: 'HIDE',
        hidden: true,
        report_id: 'report-1',
        report_status: 'RESOLVED',
      });

      const outcome = await promise;
      expect(outcome.hidden).toBe(true);
      expect(outcome.reportStatus).toBe('RESOLVED');
    });

    it('omits the report when the action is not tied to one', async () => {
      const promise = firstValueFrom(
        service.moderate('POST', 'post-1', { action: 'HIDE', reason: 'duplicado', reportId: null }),
      );

      const request = controller.expectOne(`${API}/posts/post-1/moderation`);
      expect(request.request.body).toEqual({
        action: 'HIDE',
        reason: 'duplicado',
        report_id: null,
      });
      request.flush({
        target_type: 'POST',
        target_id: 'post-1',
        action: 'HIDE',
        hidden: true,
        report_id: null,
        report_status: null,
      });

      const outcome = await promise;
      expect(outcome.hidden).toBe(true);
      expect(outcome.reportId).toBeNull();
    });
  });

  describe('resolveReport', () => {
    it('patches the resolution in snake_case', async () => {
      const promise = firstValueFrom(
        service.resolveReport('report-1', {
          status: 'DISMISSED',
          resolutionNotes: 'no incumple las normas',
        }),
      );

      const request = controller.expectOne(`${API}/reports/report-1`);
      expect(request.request.method).toBe('PATCH');
      expect(request.request.body).toEqual({
        status: 'DISMISSED',
        resolution_notes: 'no incumple las normas',
      });
      request.flush({
        id: 'report-1',
        cohort_id: 'cohort-1',
        target_type: 'POST',
        target_id: 'post-1',
        reason: 'SPAM',
        description: null,
        status: 'DISMISSED',
        reporter_user_id: 'user-2',
        created_at: '2026-10-19T12:00:00Z',
        reviewed_by_user_id: 'user-9',
        reviewed_at: '2026-10-19T13:00:00Z',
        resolution_notes: 'no incumple las normas',
        target_author_user_id: 'user-3',
        target_excerpt: 'texto reportado',
      });

      const report = await promise;
      expect(report.status).toBe('DISMISSED');
      expect(report.reporterUserId).toBe('user-2');
      expect(report.targetAuthorUserId).toBe('user-3');
    });
  });

  describe('reportPage', () => {
    it('asks for the requested status and page and reads the camelCase page', async () => {
      const query = signal({
        cohortId: 'cohort-1',
        status: 'PENDING' as const,
        page: 2,
        size: 10,
      });
      const resource = TestBed.runInInjectionContext(() => service.reportPage(() => query()));
      TestBed.tick();

      const request = controller.expectOne(
        req =>
          req.url === `${API}/cohorts/cohort-1/reports` &&
          req.params.get('status') === 'PENDING' &&
          req.params.get('page') === '2' &&
          req.params.get('size') === '10',
      );
      request.flush({
        items: [
          {
            id: 'report-1',
            cohort_id: 'cohort-1',
            target_type: 'POST',
            target_id: 'post-1',
            reason: 'SPAM',
            description: null,
            status: 'PENDING',
            reporter_user_id: 'user-2',
            created_at: '2026-10-19T12:00:00Z',
            reviewed_by_user_id: null,
            reviewed_at: null,
            resolution_notes: null,
            target_author_user_id: 'user-3',
            target_excerpt: 'texto reportado',
          },
        ],
        page: 2,
        size: 10,
        total: 21,
      });
      await Promise.resolve();

      expect(resource.value()?.total).toBe(21);
      expect(resource.value()?.items[0].reporterUserId).toBe('user-2');
      expect(resource.value()?.items[0].targetExcerpt).toBe('texto reportado');
    });

    it('never calls the backend while the host has no query to make', async () => {
      const resource = TestBed.runInInjectionContext(() => service.reportPage(() => undefined));
      TestBed.tick();
      await Promise.resolve();

      expect(resource.value()).toBeUndefined();
      expect(resource.error()).toBeUndefined();
      controller.expectNone(`${API}/cohorts/cohort-1/reports`);
    });

    it('carries the search term of the moderator, and omits it while there is none', async () => {
      const query = signal<ReportPageQuery>({
        cohortId: 'cohort-1',
        status: 'RESOLVED',
        page: 0,
        size: 10,
        search: 'duplicado',
      });
      const resource = TestBed.runInInjectionContext(() => service.reportPage(() => query()));
      TestBed.tick();

      const searched = controller.expectOne(
        req =>
          req.url === `${API}/cohorts/cohort-1/reports` && req.params.get('search') === 'duplicado',
      );
      searched.flush({ items: [], page: 0, size: 10, total: 0 });
      await Promise.resolve();

      query.set({ cohortId: 'cohort-1', status: 'RESOLVED', page: 0, size: 10 });
      TestBed.tick();

      const plain = controller.expectOne(req => req.url === `${API}/cohorts/cohort-1/reports`);
      expect(plain.request.params.has('search')).toBe(false);
      plain.flush({ items: [], page: 0, size: 10, total: 0 });
      await Promise.resolve();

      expect(resource.value()?.total).toBe(0);
    });
  });
});
