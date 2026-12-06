import { provideHttpClient, withInterceptors } from '@angular/common/http';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';
import { ApplicationRef } from '@angular/core';
import { TestBed } from '@angular/core/testing';

import { afterEach, beforeEach, describe, expect, it } from 'vitest';

import { caseConverterInterceptor } from '../../../../core/interceptors/case-converter.interceptor';
import { SKIP_ERROR_TOAST } from '../../../../core/http';

import {
  ATTEMPT_REVIEW_MODES,
  MAX_REVIEW_DIFF_CHARS,
  MAX_REVIEW_FILES,
  isAttemptReviewMode,
  isReviewLaunchUri,
  parseAttemptReviewPackage,
  parseAttemptReviewSession,
  parseAttemptReviewSessionStatus,
} from './attempt-review-package.models';
import {
  AttemptReviewPackageService,
  AttemptReviewSessionError,
  attemptReviewPackageEndpoint,
  attemptReviewSessionEndpoint,
  attemptReviewSessionExtendEndpoint,
  attemptReviewSessionStatusEndpoint,
} from './attempt-review-package.service';

/** Wire body of the endpoint, snake_case as the backend sends it. */
function wirePackage(overrides: Record<string, unknown> = {}): Record<string, unknown> {
  return {
    attempt_id: 'att-1',
    student_id: 'stud-1',
    student_name: 'Carlos Tevez',
    student_number: '10101',
    attempt_number: 2,
    challenge_id: 'challenge-1',
    challenge_title: 'Refactor del catálogo',
    submitted_sha: '0123456789abcdef0123456789abcdef01234567',
    submitted_at: '2026-10-10T10:30:00Z',
    review_mode: 'PREVIEW_FRONT',
    archive_available: true,
    correction_available: false,
    ...overrides,
  };
}

/** Wire body of a review session, snake_case as the backend sends it. */
function wireSession(overrides: Record<string, unknown> = {}): Record<string, unknown> {
  return {
    code: '7KQX-M2XP',
    expires_at: '2026-10-10T11:00:00Z',
    launch_uri: 'tpi-assessment://review?code=7KQX-M2XP&ticket=ticket.payload',
    review_ticket: 'ticket.payload',
    download_url: 'https://preview.invalid/desktop-app',
    windows_launch_command: "irm 'https://preview.invalid/review.ps1' | iex",
    unix_launch_command: "curl -fsSL 'https://preview.invalid/review.sh' | sh",
    ...overrides,
  };
}

describe('attempt review package model', () => {
  it('lists the five review modes this version can label', () => {
    expect(ATTEMPT_REVIEW_MODES).toEqual([
      'PREVIEW_FRONT',
      'PREVIEW_BACK',
      'TESTS_ONLY',
      'SQL_REVIEW',
      'STATIC_ONLY',
    ]);
    expect(isAttemptReviewMode('SQL_REVIEW')).toBe(true);
    expect(isAttemptReviewMode('SOMETHING_NEW')).toBe(false);
    expect(isAttemptReviewMode(null)).toBe(false);
  });

  it('parses the snake_case wire body into the camelCase model', () => {
    expect(parseAttemptReviewPackage(wirePackage())).toEqual({
      attemptId: 'att-1',
      studentId: 'stud-1',
      studentName: 'Carlos Tevez',
      studentNumber: '10101',
      attemptNumber: 2,
      challengeId: 'challenge-1',
      challengeTitle: 'Refactor del catálogo',
      submittedSha: '0123456789abcdef0123456789abcdef01234567',
      submittedAt: '2026-10-10T10:30:00Z',
      reviewMode: 'PREVIEW_FRONT',
      archiveAvailable: true,
      correctionAvailable: false,
      files: null,
      filesTruncated: false,
      diff: null,
      tests: null,
      correction: null,
      sql: null,
    });
  });

  it('accepts the camelCase shape the case converter delivers, blank strings and numeric strings', () => {
    const camel = parseAttemptReviewPackage({
      attemptId: 'att-1',
      studentId: 'stud-1',
      studentName: '  Carlos Tevez  ',
      studentNumber: '',
      attemptNumber: '2',
      challengeId: 'challenge-1',
      challengeTitle: null,
      submittedSha: null,
      submittedAt: null,
      reviewMode: 'TESTS_ONLY',
      archiveAvailable: true,
      correctionAvailable: true,
    });

    expect(camel).toMatchObject({
      studentName: 'Carlos Tevez',
      studentNumber: null,
      attemptNumber: 2,
      challengeTitle: null,
      reviewMode: 'TESTS_ONLY',
      archiveAvailable: true,
      correctionAvailable: true,
    });
  });

  it('leaves an unknown review mode unlabelled and treats missing availability as false', () => {
    const parsed = parseAttemptReviewPackage(
      wirePackage({ review_mode: 'NEW_MODE', archive_available: undefined }),
    );

    expect(parsed?.reviewMode).toBeNull();
    expect(parsed?.archiveAvailable).toBe(false);
    expect(parsed?.correctionAvailable).toBe(false);
  });

  it('parses every section the backend may send', () => {
    const parsed = parseAttemptReviewPackage(
      wirePackage({
        files: [
          { path: 'src/main.ts', status: 'MODIFIED', additions: 12, deletions: 3 },
          { path: 'src/old.ts', status: 'D', additions: '4', deletions: 40 },
          { path: 'src/new.ts', status: 'A' },
        ],
        diff: { unified: '--- a\n+++ b\n@@ -1 +1 @@\n-old\n+new', truncated: true },
        tests: { total: 12, passed: 9, failed: 2, skipped: 1 },
        correction: {
          status: 'COMPLETED',
          verdict: 'PASSED',
          quality: 83,
          feedback: ['Buen refactor.', '  ', 'Falta un test.'],
        },
        sql: {
          answer_script: 'SELECT id FROM alumnos;',
          schema: 'CREATE TABLE alumnos (id int);',
          visible_tables: [
            { name: 'alumnos', columns: ['id', 'nombre'] },
            { name: 'cursos' },
            'docentes',
            { columns: ['sin', 'nombre'] },
          ],
          visible_dataset: { id: 'visible', seed: 'INSERT INTO alumnos VALUES (1);' },
          reference_query: 'SELECT * FROM hidden_data;',
          hidden_datasets: ['notas_finales'],
        },
      }),
    );

    expect(parsed?.files).toEqual([
      { path: 'src/main.ts', status: 'MODIFIED', additions: 12, deletions: 3 },
      { path: 'src/old.ts', status: 'REMOVED', additions: 4, deletions: 40 },
      { path: 'src/new.ts', status: 'ADDED', additions: null, deletions: null },
    ]);
    expect(parsed?.filesTruncated).toBe(false);
    expect(parsed?.diff).toEqual({
      unified: '--- a\n+++ b\n@@ -1 +1 @@\n-old\n+new',
      truncated: true,
    });
    expect(parsed?.tests).toEqual({ total: 12, passed: 9, failed: 2, skipped: 1 });
    expect(parsed?.correction).toEqual({
      status: 'COMPLETED',
      verdict: 'PASSED',
      quality: 83,
      feedback: ['Buen refactor.', 'Falta un test.'],
    });
    expect(parsed?.sql).toEqual({
      answerScript: 'SELECT id FROM alumnos;',
      schema: 'CREATE TABLE alumnos (id int);',
      visibleTables: [
        { name: 'alumnos', columns: ['id', 'nombre'] },
        { name: 'cursos', columns: [] },
        { name: 'docentes', columns: [] },
      ],
      visibleDataset: { id: 'visible', seed: 'INSERT INTO alumnos VALUES (1);' },
    });
    expect(JSON.stringify(parsed)).not.toContain('hidden');
    expect(JSON.stringify(parsed)).not.toContain('referenceQuery');
  });

  it('accepts a diff sent as plain text and a feedback string with line breaks', () => {
    const parsed = parseAttemptReviewPackage(
      wirePackage({
        diff: '+only line',
        correction: { status: 'NO_COMPILE', feedback: 'Primera línea.\n\nSegunda línea.' },
      }),
    );

    expect(parsed?.diff).toEqual({ unified: '+only line', truncated: false });
    expect(parsed?.correction?.feedback).toEqual(['Primera línea.', 'Segunda línea.']);
    expect(parsed?.correction?.verdict).toBeNull();
    expect(parsed?.correction?.quality).toBeNull();
  });

  it('drops an unknown correction status and ignores a tests section with no counts', () => {
    const parsed = parseAttemptReviewPackage(
      wirePackage({
        correction: { status: 'SOMETHING_NEW', verdict: 'MAYBE' },
        tests: {},
      }),
    );

    expect(parsed?.correction).toEqual({
      status: null,
      verdict: null,
      quality: null,
      feedback: [],
    });
    expect(parsed?.tests).toBeNull();
  });

  it('caps the file list and marks it as truncated', () => {
    const files = Array.from({ length: MAX_REVIEW_FILES + 5 }, (_, index) => ({
      path: `src/file-${index}.ts`,
      status: 'M',
      additions: 1,
      deletions: 1,
    }));
    const parsed = parseAttemptReviewPackage(wirePackage({ files }));

    expect(parsed?.files?.length).toBe(MAX_REVIEW_FILES);
    expect(parsed?.filesTruncated).toBe(true);
  });

  it('honours the backend file truncation flag even when the list fits', () => {
    const parsed = parseAttemptReviewPackage(
      wirePackage({
        files: [{ path: 'src/main.ts', status: 'M', additions: 1, deletions: 0 }],
        files_truncated: true,
      }),
    );

    expect(parsed?.filesTruncated).toBe(true);
  });

  it('bounds the diff it renders and keeps the truncation notice', () => {
    const parsed = parseAttemptReviewPackage(
      wirePackage({ diff: { unified: '+'.repeat(MAX_REVIEW_DIFF_CHARS + 10) } }),
    );

    expect(parsed?.diff?.unified.length).toBe(MAX_REVIEW_DIFF_CHARS);
    expect(parsed?.diff?.truncated).toBe(true);
  });

  it('keeps an empty section distinct from a missing one', () => {
    const parsed = parseAttemptReviewPackage(
      wirePackage({ files: [], sql: { answer_script: '', visible_tables: [] } }),
    );

    expect(parsed?.files).toEqual([]);
    expect(parsed?.sql?.answerScript).toBeNull();
    expect(parsed?.sql?.visibleTables).toEqual([]);
    expect(parsed?.sql?.visibleDataset).toBeNull();
    expect(parsed?.diff).toBeNull();
  });

  it('returns null for a body that is not an object, so the section shows its empty state', () => {
    expect(parseAttemptReviewPackage(null)).toBeNull();
    expect(parseAttemptReviewPackage(undefined)).toBeNull();
    expect(parseAttemptReviewPackage('not a package')).toBeNull();
    expect(parseAttemptReviewPackage([wirePackage()])).toBeNull();
  });
});

describe('attempt review session model', () => {
  it('parses the snake_case session the endpoint answers', () => {
    expect(parseAttemptReviewSession(wireSession())).toEqual({
      code: '7KQX-M2XP',
      expiresAt: '2026-10-10T11:00:00Z',
      launchUri: 'tpi-assessment://review?code=7KQX-M2XP&ticket=ticket.payload',
      ticket: 'ticket.payload',
      downloadUrl: 'https://preview.invalid/desktop-app',
      windowsLaunchCommand: "irm 'https://preview.invalid/review.ps1' | iex",
      unixLaunchCommand: "curl -fsSL 'https://preview.invalid/review.sh' | sh",
    });
  });

  it('accepts the camelCase shape and an absent download link', () => {
    expect(
      parseAttemptReviewSession({
        code: '7KQX-M2XP',
        expiresAt: '2026-10-10T11:00:00Z',
        launchUri: 'tpi-assessment://review?code=7KQX-M2XP',
      }),
    ).toMatchObject({ code: '7KQX-M2XP', downloadUrl: null });
    expect(
      parseAttemptReviewSession(wireSession({ download_url: 'javascript:alert(1)' }))?.downloadUrl,
    ).toBeNull();
  });

  it('accepts the signed ticket after the code and rejects extra parameters', () => {
    expect(isReviewLaunchUri('tpi-assessment://review?code=7KQ2-M9XP&ticket=abc.def')).toBe(true);
    expect(isReviewLaunchUri('tpi-assessment://review?code=7KQ2-M9XP&ticket=abc.def&x=1')).toBe(
      false,
    );
    expect(parseAttemptReviewSession(wireSession())?.launchUri).toContain('&ticket=');
  });

  it('refuses a session that cannot open anything', () => {
    expect(parseAttemptReviewSession(null)).toBeNull();
    expect(parseAttemptReviewSession({})).toBeNull();
    expect(parseAttemptReviewSession(wireSession({ code: '' }))).toBeNull();
    expect(parseAttemptReviewSession(wireSession({ launch_uri: undefined }))).toBeNull();
    expect(
      parseAttemptReviewSession(wireSession({ launch_uri: 'javascript:alert(1)' })),
    ).toBeNull();
    expect(
      parseAttemptReviewSession(
        wireSession({ launch_uri: 'https://evil.example/review?code=7KQX-M2XP' }),
      ),
    ).toBeNull();
    expect(parseAttemptReviewSession(wireSession({ expires_at: undefined }))).toBeNull();
  });
});

describe('attempt review session status model', () => {
  it('parses the live snake_case status', () => {
    expect(
      parseAttemptReviewSessionStatus({
        active: true,
        expires_at: '2026-10-10T12:00:00Z',
        extendable_at: '2026-10-10T11:45:00Z',
        can_extend: true,
        max_expires_at: '2026-10-10T14:00:00Z',
      }),
    ).toEqual({
      active: true,
      expiresAt: '2026-10-10T12:00:00Z',
      extendableAt: '2026-10-10T11:45:00Z',
      canExtend: true,
      maxExpiresAt: '2026-10-10T14:00:00Z',
    });
  });

  it('accepts the camelCase shape and treats an inactive answer as no session', () => {
    expect(
      parseAttemptReviewSessionStatus({
        active: true,
        expiresAt: '2026-10-10T12:00:00Z',
        canExtend: false,
      }),
    ).toMatchObject({ active: true, expiresAt: '2026-10-10T12:00:00Z', canExtend: false });
    expect(parseAttemptReviewSessionStatus({ active: false })).toEqual({
      active: false,
      expiresAt: null,
      extendableAt: null,
      canExtend: false,
      maxExpiresAt: null,
    });
  });

  it('refuses an active status without a usable expiry', () => {
    expect(parseAttemptReviewSessionStatus(null)).toBeNull();
    expect(parseAttemptReviewSessionStatus({ active: true })).toBeNull();
    expect(
      parseAttemptReviewSessionStatus({ active: true, expires_at: 'not-an-instant' }),
    ).toBeNull();
  });
});

describe('AttemptReviewPackageService', () => {
  let service: AttemptReviewPackageService;
  let http: HttpTestingController;

  beforeEach(() => {
    TestBed.configureTestingModule({
      providers: [
        AttemptReviewPackageService,
        provideHttpClient(withInterceptors([caseConverterInterceptor])),
        provideHttpClientTesting(),
      ],
    });
    service = TestBed.inject(AttemptReviewPackageService);
    http = TestBed.inject(HttpTestingController);
  });

  afterEach(() => {
    http.verify();
    TestBed.resetTestingModule();
  });

  /** Runs the lazy resource reads, including those scheduled after an async turn. */
  async function settleResourceReads(): Promise<void> {
    for (let round = 0; round < 6; round += 1) {
      TestBed.inject(ApplicationRef).tick();
      TestBed.tick();
      await new Promise(resolve => setTimeout(resolve, 0));
      TestBed.inject(ApplicationRef).tick();
      TestBed.tick();
    }
  }

  it('builds the endpoints of the attempt', () => {
    expect(attemptReviewPackageEndpoint('att 1')).toBe(
      '/practical-challenge/attempts/att%201/review-package',
    );
    expect(attemptReviewSessionEndpoint('att 1')).toBe(
      '/practical-challenge/attempts/att%201/review-sessions',
    );
    expect(attemptReviewSessionStatusEndpoint('att 1')).toBe(
      '/practical-challenge/attempts/att%201/review-sessions/current',
    );
    expect(attemptReviewSessionExtendEndpoint('att 1')).toBe(
      '/practical-challenge/attempts/att%201/review-sessions/extend',
    );
  });

  it('reads the live session quietly and delivers its lifecycle', async () => {
    const resource = TestBed.runInInjectionContext(() =>
      service.getReviewSessionStatusResource(() => 'att-1'),
    );
    await settleResourceReads();

    const request = http.expectOne(
      '/api/practical-challenge/attempts/att-1/review-sessions/current',
    );
    expect(request.request.method).toBe('GET');
    expect(request.request.context.get(SKIP_ERROR_TOAST)).toBe(true);

    request.flush({
      active: true,
      expires_at: '2026-10-10T12:00:00Z',
      extendable_at: '2026-10-10T11:45:00Z',
      can_extend: true,
      max_expires_at: '2026-10-10T14:00:00Z',
    });
    await settleResourceReads();

    expect(resource.value()).toEqual({
      active: true,
      expiresAt: '2026-10-10T12:00:00Z',
      extendableAt: '2026-10-10T11:45:00Z',
      canExtend: true,
      maxExpiresAt: '2026-10-10T14:00:00Z',
    });
  });

  it('extends the live session quietly and delivers the new lifecycle', () => {
    let status: unknown;
    service.extendReviewSession('att 1').subscribe(value => {
      status = value;
    });

    const request = http.expectOne(
      '/api/practical-challenge/attempts/att%201/review-sessions/extend',
    );
    expect(request.request.method).toBe('POST');
    expect(request.request.context.get(SKIP_ERROR_TOAST)).toBe(true);
    request.flush({
      active: true,
      expires_at: '2026-10-10T13:00:00Z',
      extendable_at: '2026-10-10T12:45:00Z',
      can_extend: false,
      max_expires_at: '2026-10-10T14:00:00Z',
    });

    expect(status).toEqual({
      active: true,
      expiresAt: '2026-10-10T13:00:00Z',
      extendableAt: '2026-10-10T12:45:00Z',
      canExtend: false,
      maxExpiresAt: '2026-10-10T14:00:00Z',
    });
  });

  it('reads the package quietly and delivers it as camelCase', async () => {
    const resource = TestBed.runInInjectionContext(() =>
      service.getReviewPackageResource(() => 'att-1'),
    );
    await settleResourceReads();

    const request = http.expectOne('/api/practical-challenge/attempts/att-1/review-package');
    expect(request.request.method).toBe('GET');
    expect(request.request.context.get(SKIP_ERROR_TOAST)).toBe(true);

    request.flush(wirePackage());
    await settleResourceReads();

    expect(resource.status()).toBe('resolved');
    expect(resource.value()).toEqual({
      attemptId: 'att-1',
      studentId: 'stud-1',
      studentName: 'Carlos Tevez',
      studentNumber: '10101',
      attemptNumber: 2,
      challengeId: 'challenge-1',
      challengeTitle: 'Refactor del catálogo',
      submittedSha: '0123456789abcdef0123456789abcdef01234567',
      submittedAt: '2026-10-10T10:30:00Z',
      reviewMode: 'PREVIEW_FRONT',
      archiveAvailable: true,
      correctionAvailable: false,
      files: null,
      filesTruncated: false,
      diff: null,
      tests: null,
      correction: null,
      sql: null,
    });
  });

  it('keeps the failure in the resource, for the section to tell it', async () => {
    const resource = TestBed.runInInjectionContext(() =>
      service.getReviewPackageResource(() => 'att-2'),
    );
    await settleResourceReads();

    http
      .expectOne('/api/practical-challenge/attempts/att-2/review-package')
      .flush(
        { title: 'Service unavailable', status: 503 },
        { status: 503, statusText: 'Service Unavailable' },
      );
    await settleResourceReads();

    expect(resource.status()).toBe('error');
    expect(resource.error()).toBeTruthy();
  });

  it('sends no request while no attempt is selected', async () => {
    const resource = TestBed.runInInjectionContext(() =>
      service.getReviewPackageResource(() => null),
    );
    await settleResourceReads();

    expect(resource.status()).toBe('idle');
    http.expectNone('/api/practical-challenge/attempts/att-1/review-package');
  });

  it('asks for a review session quietly and delivers the parsed code', () => {
    let session: unknown;
    service.createReviewSession('att 1').subscribe(value => {
      session = value;
    });

    const request = http.expectOne('/api/practical-challenge/attempts/att%201/review-sessions');
    expect(request.request.method).toBe('POST');
    expect(request.request.context.get(SKIP_ERROR_TOAST)).toBe(true);

    request.flush(wireSession());

    expect(session).toEqual({
      code: '7KQX-M2XP',
      expiresAt: '2026-10-10T11:00:00Z',
      launchUri: 'tpi-assessment://review?code=7KQX-M2XP&ticket=ticket.payload',
      ticket: 'ticket.payload',
      downloadUrl: 'https://preview.invalid/desktop-app',
      windowsLaunchCommand: "irm 'https://preview.invalid/review.ps1' | iex",
      unixLaunchCommand: "curl -fsSL 'https://preview.invalid/review.sh' | sh",
    });
  });

  it('rejects a session body that cannot open the submission', () => {
    let failure: unknown;
    service.createReviewSession('att-1').subscribe({
      error: error => {
        failure = error;
      },
    });

    http
      .expectOne('/api/practical-challenge/attempts/att-1/review-sessions')
      .flush({ code: '7KQX-M2XP' });

    expect(failure).toBeTruthy();
    expect(String(failure)).toContain('invalid JSON');
  });

  it('keeps the status of a failed session request for the section to explain it', () => {
    let failure: unknown;
    service.createReviewSession('att-1').subscribe({
      error: error => {
        failure = error;
      },
    });

    http
      .expectOne('/api/practical-challenge/attempts/att-1/review-sessions')
      .flush(
        { title: 'Service unavailable', status: 503 },
        { status: 503, statusText: 'Service Unavailable' },
      );

    expect(failure).toBeInstanceOf(AttemptReviewSessionError);
    expect((failure as AttemptReviewSessionError).status).toBe(503);
  });
});
