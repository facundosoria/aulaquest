import { provideHttpClient, withInterceptors } from '@angular/common/http';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';
import { ApplicationRef } from '@angular/core';
import { TestBed } from '@angular/core/testing';

import { firstValueFrom } from 'rxjs';
import { vi } from 'vitest';

import { caseConverterInterceptor } from '../../../../core/interceptors/case-converter.interceptor';
import { SKIP_ERROR_TOAST } from '../../../../core/http';

import { ChallengeAuthoringService } from './challenge-authoring.service';
import { ChallengeType, EvaluationStatus } from './practical-challenges.models';
import { PracticalChallengesService } from './practical-challenges.service';

/**
 * Wire contract of the practical-challenge API: HTTP bodies travel snake_case
 * while this code keeps camelCase (org convention `snake-case-wire-angular`).
 * These specs register the REAL case-converter interceptor, so they fail if the
 * interceptor is removed from the TestBed: they prove the conversion, not a
 * camelCase mock.
 */
describe('practical-challenge wire contract (snake_case)', () => {
  let http: HttpTestingController;
  let service: PracticalChallengesService;
  let authoring: ChallengeAuthoringService;

  beforeEach(() => {
    TestBed.configureTestingModule({
      providers: [
        provideHttpClient(withInterceptors([caseConverterInterceptor])),
        provideHttpClientTesting(),
      ],
    });
    http = TestBed.inject(HttpTestingController);
    service = TestBed.inject(PracticalChallengesService);
    authoring = TestBed.inject(ChallengeAuthoringService);
    service.select({ intentoId: 'intento-1', desafioId: 'desafio-1', alumnoId: 'alumno-1' });
  });

  afterEach(() => http.verify());

  /** Runs the lazy resource reads, including those scheduled after an async turn. */
  async function settleResourceReads(): Promise<void> {
    for (let round = 0; round < 6; round += 1) {
      TestBed.inject(ApplicationRef).tick();
      TestBed.tick();
      await vi.advanceTimersByTimeAsync(0);
      TestBed.inject(ApplicationRef).tick();
      TestBed.tick();
      for (const request of http.match(request => request.method === 'GET')) {
        const url = request.request.url;
        if (url.endsWith('/template/files') || url.endsWith('/workspace/files')) {
          request.flush([]);
        } else if (url.endsWith('/content/status')) {
          request.flush({ complete: true, missing: [] });
        } else {
          request.flush({ type: 'ALGORITHMS_WITH_AUTOMATIC_TESTS' });
        }
      }
    }
  }

  it('sends the tutor message in snake_case and reads the answer as camelCase', async () => {
    const pending = firstValueFrom(service.sendTutorMessage('How do I start?', 'class A {}'));

    const request = http.expectOne('/api/practical-challenge/attempts/intento-1/tutor/messages');
    expect(request.request.method).toBe('POST');
    expect(request.request.body).toEqual({
      content: 'How do I start?',
      current_code: 'class A {}',
    });

    request.flush({
      message: 'Start here',
      conversation_id: 'conv-1',
      created_at: '2026-01-01T00:00:00Z',
    });
    const answer = await pending;
    expect(answer).toEqual({
      message: 'Start here',
      conversationId: 'conv-1',
      createdAt: '2026-01-01T00:00:00Z',
    });
  });

  it('sends the chosen material as document_ids', async () => {
    const pending = firstValueFrom(service.sendTutorMessage('Q', undefined, ['doc-1', 'doc-2']));

    const request = http.expectOne('/api/practical-challenge/attempts/intento-1/tutor/messages');
    expect(request.request.body).toEqual({ content: 'Q', document_ids: ['doc-1', 'doc-2'] });
    request.flush({ message: 'ok' });
    await pending;
  });

  it('omits document_ids when nothing is chosen', async () => {
    const pending = firstValueFrom(service.sendTutorMessage('Q', undefined, []));

    const request = http.expectOne('/api/practical-challenge/attempts/intento-1/tutor/messages');
    expect('document_ids' in (request.request.body as object)).toBe(false);
    request.flush({ message: 'ok' });
    await pending;
  });

  it('reads the tutor material list', async () => {
    const pending = firstValueFrom(service.getTutorMaterials());

    const request = http.expectOne('/api/practical-challenge/attempts/intento-1/tutor/materials');
    expect(request.request.method).toBe('GET');
    request.flush({ items: [{ id: 'doc-1', name: 'Unidad 1 - Apunte' }] });

    expect(await pending).toEqual({ items: [{ id: 'doc-1', name: 'Unidad 1 - Apunte' }] });
  });

  it('maps a failed material list to a WorkspaceWriteError with the status', async () => {
    const pending = firstValueFrom(service.getTutorMaterials()).catch((error: unknown) => error);

    const request = http.expectOne('/api/practical-challenge/attempts/intento-1/tutor/materials');
    expect(request.request.context.get(SKIP_ERROR_TOAST)).toBe(true);
    request.flush({ title: 'Unavailable' }, { status: 503, statusText: 'Service Unavailable' });

    expect(((await pending) as { status: number }).status).toBe(503);
  });

  it('reads the tutor session response as camelCase', async () => {
    const pending = firstValueFrom(service.getTutorSession());

    const request = http.expectOne('/api/practical-challenge/attempts/intento-1/tutor/session');
    expect(request.request.method).toBe('GET');
    request.flush({ attempt_id: 'intento-1', session_id: 'session-xyz' });

    const answer = await pending;
    expect(answer).toEqual({ attemptId: 'intento-1', sessionId: 'session-xyz' });
  });

  it('reads the manual-save answer as camelCase', async () => {
    const pending = firstValueFrom(service.sync([{ path: 'a.java', content: 'x' }]));

    const request = http.expectOne('/api/practical-challenge/attempts/intento-1/workspace/sync');
    expect(request.request.body).toEqual({ files: [{ path: 'a.java', content: 'x' }] });
    request.flush({
      commit_sha: 'sha-1',
      branch: 'attempt/intento-1',
      timestamp: '2026-01-01T00:00:00Z',
    });

    const answer = await pending;
    expect(answer).toEqual({
      commitSha: 'sha-1',
      branch: 'attempt/intento-1',
      timestamp: '2026-01-01T00:00:00Z',
    });
  });

  it('reads the submit answer as camelCase', async () => {
    const pending = firstValueFrom(service.submit([{ path: 'a.java', content: 'x' }]));

    const request = http.expectOne('/api/practical-challenge/attempts/intento-1/submit');
    request.flush({
      attempt_id: 'intento-1',
      status: 'PARTIAL_PENDING',
      commit_sha: 'sha-1',
      branch: 'attempt/intento-1',
      submission_datetime: '2026-01-01T00:00:00Z',
    });

    const answer = await pending;
    expect(answer).toEqual({
      attemptId: 'intento-1',
      status: EvaluationStatus.PartialPending,
      commitSha: 'sha-1',
      branch: 'attempt/intento-1',
      submissionDatetime: '2026-01-01T00:00:00Z',
    });
  });

  it('sends the authoring bodies in snake_case', async () => {
    const imported = firstValueFrom(
      authoring.ensureFromMotor('challenge-1', 'course-1', ChallengeType.BugHunting, 'cohort-1'),
    );
    const importRequest = http.expectOne('/api/practical-challenge/challenges');
    expect(importRequest.request.body).toEqual({
      challenge_id: 'challenge-1',
      course_id: 'course-1',
      type: 'BUG_HUNTING',
      course_cohort_id: 'cohort-1',
    });
    importRequest.flush({ id: 'challenge-1' });
    expect((await imported).id).toBe('challenge-1');

    authoring.select('challenge-1');
    const synced = firstValueFrom(
      authoring.syncTemplate([{ path: 'a.java', content: 'x' }], ['old.java'], 'Fix the starter'),
    );
    const syncRequest = http.expectOne(
      '/api/practical-challenge/challenges/challenge-1/template/sync',
    );
    expect(syncRequest.request.urlWithParams).toBe(
      '/api/practical-challenge/challenges/challenge-1/template/sync',
    );
    const sentBody = syncRequest.request.body as Record<string, unknown>;
    // Every save carries its own idempotency key, repeated verbatim if the save is repeated.
    expect(typeof sentBody['operation_id']).toBe('string');
    expect((sentBody['operation_id'] as string).length).toBeGreaterThan(0);
    const { operation_id: _operationId, ...withoutOperation } = sentBody;
    expect(withoutOperation).toEqual({
      files: [{ path: 'a.java', content: 'x' }],
      deleted_paths: ['old.java'],
      expected_refs: [
        { ref: 'refs/heads/main', sha: null },
        { ref: 'refs/heads/tests', sha: null },
      ],
      commit_message: 'Fix the starter',
    });
    expect('commitMessage' in sentBody).toBe(false);
    expect('message' in sentBody).toBe(false);
    syncRequest.flush({
      commit_sha: 'sha-2',
      branch: 'main',
      timestamp: '2026-01-01T00:00:00Z',
    });
    expect(await synced).toEqual({
      commitSha: 'sha-2',
      branch: 'main',
      timestamp: '2026-01-01T00:00:00Z',
    });
  });

  it('resumes a 202 save with the same commit_message and the snake_case operation_id', async () => {
    vi.useFakeTimers();
    try {
      authoring.select('challenge-1');
      await settleResourceReads();
      const saved = firstValueFrom(
        authoring.syncTemplate([{ path: 'a.java', content: 'x' }], ['old.java'], 'Fix the starter'),
      );
      const first = http.expectOne('/api/practical-challenge/challenges/challenge-1/template/sync');
      const firstBody = first.request.body as Record<string, unknown>;
      expect(firstBody['commit_message']).toBe('Fix the starter');
      first.flush(
        { operation_id: 'save-1', validation_id: 'validation-1' },
        { status: 202, statusText: 'Accepted' },
      );

      await vi.advanceTimersByTimeAsync(0);
      http
        .expectOne(
          '/api/practical-challenge/challenges/challenge-1/bug-fix-baseline/previews/validation-1',
        )
        .flush({ status: 'READY', failingTests: [], passingTests: [] });

      const resumed = http.expectOne(
        '/api/practical-challenge/challenges/challenge-1/template/sync',
      );
      expect(resumed.request.body).toEqual({
        files: [{ path: 'a.java', content: 'x' }],
        deleted_paths: ['old.java'],
        expected_refs: [
          { ref: 'refs/heads/main', sha: null },
          { ref: 'refs/heads/tests', sha: null },
        ],
        commit_message: 'Fix the starter',
        operation_id: 'save-1',
      });
      resumed.flush({
        commit_sha: 'sha-3',
        branch: 'main',
        timestamp: '2026-01-01T00:00:00Z',
      });

      expect(await saved).toEqual({
        commitSha: 'sha-3',
        branch: 'main',
        timestamp: '2026-01-01T00:00:00Z',
      });
    } finally {
      vi.useRealTimers();
    }
  });

  it('sends the refactoring preview in snake_case and reads its metrics as camelCase', async () => {
    authoring.select('challenge-1');
    const pending = firstValueFrom(
      authoring.rerunRefactoringBaseline([{ path: 'Main.java', content: 'class Main {}' }]),
    );

    const request = http.expectOne(
      '/api/practical-challenge/challenges/challenge-1/refactoring-baseline/previews',
    );
    expect(request.request.method).toBe('POST');
    expect(request.request.body).toEqual({
      files: [{ path: 'Main.java', content: 'class Main {}' }],
      test_source: 'draft',
    });
    request.flush({
      preview_id: 'preview-1',
      status: 'PENDING',
      metrics: {
        complexity_score: 52.5,
        style_score: 70,
        cyclomatic_complexity: 10,
        max_nesting_depth: 3,
        complexity_issue_count: 2,
        style_issue_count: 1,
      },
      baseline_metrics: {
        complexity_score: 45,
        style_score: 70,
        cyclomatic_complexity: 12,
        max_nesting_depth: 3,
        complexity_issue_count: 4,
        style_issue_count: 1,
      },
      complexity_improvement_pct: 16.67,
      style_regression_pct: 0,
      min_complexity_improvement_pct: 10,
      max_style_regression_pct: 0,
      failing_tests: [],
      passing_tests: ['ar.edu.utn.MainTest#works'],
      reason: null,
      requested_at: '2026-01-01T00:00:00Z',
      completed_at: null,
    });

    const answer = await pending;
    expect(answer).toEqual({
      previewId: 'preview-1',
      status: 'PENDING',
      metrics: {
        complexityScore: 52.5,
        styleScore: 70,
        cyclomaticComplexity: 10,
        maxNestingDepth: 3,
        complexityIssueCount: 2,
        styleIssueCount: 1,
      },
      baselineMetrics: {
        complexityScore: 45,
        styleScore: 70,
        cyclomaticComplexity: 12,
        maxNestingDepth: 3,
        complexityIssueCount: 4,
        styleIssueCount: 1,
      },
      complexityImprovementPct: 16.67,
      styleRegressionPct: 0,
      minComplexityImprovementPct: 10,
      maxStyleRegressionPct: 0,
      failingTests: [],
      passingTests: ['ar.edu.utn.MainTest#works'],
      reason: null,
      requestedAt: '2026-01-01T00:00:00Z',
      completedAt: null,
    });
  });
});
