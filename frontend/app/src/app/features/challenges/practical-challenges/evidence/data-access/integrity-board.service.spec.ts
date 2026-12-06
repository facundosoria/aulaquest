import { provideHttpClient } from '@angular/common/http';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';
import { TestBed } from '@angular/core/testing';

import { CourseIntegrityRow } from './evidence-integrity';
import { IntegrityBoardService } from './integrity-board.service';

const url = '/api/practical-challenge/courses/c1/attempts/integrity';

const row = (attemptId: string, priorityCount: number): CourseIntegrityRow => ({
  attemptId,
  studentId: 's-' + attemptId,
  submitted: true,
  reviewSignalCount: priorityCount,
  integritySignalCount: 0,
  priorityCount,
  maxSimilarity: null,
  similarityStatus: 'DONE',
  origin: 'ENVIRONMENT',
});

describe('IntegrityBoardService', () => {
  let http: HttpTestingController;
  let service: IntegrityBoardService;

  beforeEach(() => {
    TestBed.configureTestingModule({
      providers: [provideHttpClient(), provideHttpClientTesting()],
    });
    http = TestBed.inject(HttpTestingController);
    service = TestBed.inject(IntegrityBoardService);
  });
  afterEach(() => http.verify());

  it('follows the cursor and keys every attempt of the challenge by its id', () => {
    let result: ReadonlyMap<string, CourseIntegrityRow> | undefined;
    service.board('c1', 'ch-1').subscribe(board => (result = board));

    const first = http.expectOne(request => request.url === url);
    expect(first.request.params.get('challenge_id')).toBe('ch-1');
    expect(first.request.params.get('limit')).toBe('100');
    expect(first.request.params.has('cursor')).toBe(false);
    first.flush({ attempts: [row('a1', 2)], nextCursor: 'a1' });

    const second = http.expectOne(request => request.url === url);
    expect(second.request.params.get('cursor')).toBe('a1');
    second.flush({ attempts: [row('a2', 0)], nextCursor: null });

    expect(result?.size).toBe(2);
    expect(result?.get('a1')?.priorityCount).toBe(2);
    expect(result?.get('a2')?.studentId).toBe('s-a2');
  });

  it('fails when a page fails so the screen can say it has no signals', () => {
    let failed = false;
    service.board('c1', 'ch-1').subscribe({ error: () => (failed = true) });
    http.expectOne(request => request.url === url).flush('boom', { status: 500, statusText: 'x' });
    expect(failed).toBe(true);
  });
});
