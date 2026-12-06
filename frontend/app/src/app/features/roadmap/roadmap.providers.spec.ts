import { provideHttpClient, withInterceptors } from '@angular/common/http';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';
import { TestBed } from '@angular/core/testing';
import { firstValueFrom } from 'rxjs';
import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest';

import { API_BASE_URL } from '../../core/http/api-base-url.token';
import { caseConverterInterceptor } from '../../core/interceptors/case-converter.interceptor';
import { BankDataPort } from './data-access/bank/bank-data.port';
import { BadgesDataPort } from './data-access/badges/badges-data.port';
import { HttpBadgesAdapter } from './data-access/badges-http/http-badges.adapter';
import { GroupProgressDataPort } from './data-access/group-progress/group-progress-data.port';
import { HttpGroupProgressAdapter } from './data-access/group-progress/http-group-progress.adapter';
import { RoadmapDataPort } from './data-access/roadmap/roadmap-data.port';
import { HttpRoadmapAdapter } from './data-access/roadmap-http/http-roadmap.adapter';
import { ROADMAP_DATA_PROVIDERS, ROADMAP_PROVIDERS } from './roadmap.providers';

const COURSE = '10000000-0000-4000-8000-000000000001';
const STUDENT = '20000000-0000-4000-8000-000000000001';
const OTHER_COURSE = '30000000-0000-4000-8000-000000000001';
const OTHER_STUDENT = '40000000-0000-4000-8000-000000000001';
const RETRIEVED_AT = '2026-10-27T12:00:00Z';

/** The legacy cache deliberately looks fresh, so expiry cannot explain why it is ignored. */
function seedLegacyBankCache(courseId: string = COURSE, studentId: string = STUDENT): void {
  localStorage.setItem(
    `bank-mock-v2-${courseId}-${studentId}`,
    JSON.stringify({ coins: 999999, xp: 999999, lives: 999, lastFetch: Date.now() }),
  );
}

/** Wire fixtures go through the existing response interceptor, just as production responses do. */
function progressReply(
  studentId: string,
  courseId: string,
  xpTotal: number,
  currentLives: number,
): Record<string, unknown> {
  return {
    success: true,
    timestamp: RETRIEVED_AT,
    data: {
      student_id: studentId,
      course_id: courseId,
      xp_total: xpTotal,
      current_lives: currentLives,
      nodes: [],
    },
  };
}

/** B3: production wiring cannot make a mock/localStorage balance authoritative. */
describe('Roadmap production data providers', () => {
  let http: HttpTestingController;

  beforeEach(() => {
    localStorage.clear();
    TestBed.configureTestingModule({
      providers: [
        provideHttpClient(withInterceptors([caseConverterInterceptor])),
        provideHttpClientTesting(),
        { provide: API_BASE_URL, useValue: '/api' },
        ...ROADMAP_PROVIDERS,
      ],
    });
    http = TestBed.inject(HttpTestingController);
  });

  afterEach(() => {
    try {
      http.verify();
    } finally {
      vi.restoreAllMocks();
      localStorage.clear();
    }
  });

  it('binds progress, badges and group progress to HTTP adapters', () => {
    expect(TestBed.inject(RoadmapDataPort)).toBeInstanceOf(HttpRoadmapAdapter);
    expect(TestBed.inject(BadgesDataPort)).toBeInstanceOf(HttpBadgesAdapter);
    expect(TestBed.inject(GroupProgressDataPort)).toBeInstanceOf(HttpGroupProgressAdapter);
  });

  it('does not expose the mock bank through either production provider list', () => {
    expect(TestBed.inject(BankDataPort, null)).toBeNull();
    expect(ROADMAP_PROVIDERS).toEqual(expect.arrayContaining(ROADMAP_DATA_PROVIDERS));
  });

  it('does not read localStorage to construct the production data ports', () => {
    const read = vi.spyOn(localStorage, 'getItem').mockImplementation(() => {
      throw new Error('browser storage is unavailable');
    });
    expect(TestBed.inject(RoadmapDataPort)).toBeInstanceOf(HttpRoadmapAdapter);
    expect(read).not.toHaveBeenCalled();
  });

  it('uses the supplied session/course context and server progress despite poisoned mock storage', async () => {
    seedLegacyBankCache();
    const result = firstValueFrom(TestBed.inject(RoadmapDataPort).getProgress(STUDENT, COURSE));
    const req = http.expectOne(`/api/roadmap/courses/${COURSE}/students/${STUDENT}/progress`);
    expect(req.request.method).toBe('GET');
    req.flush(progressReply(STUDENT, COURSE, 42, 2));
    expect(await result).toMatchObject({
      studentId: STUDENT,
      courseCohortId: COURSE,
      xpTotal: 42,
      currentLives: 2,
    });
  });

  it('propagates an unavailable backend instead of falling back to a saved mock balance', async () => {
    seedLegacyBankCache();
    const result = firstValueFrom(TestBed.inject(RoadmapDataPort).getProgress(STUDENT, COURSE));
    const failure = expect(result).rejects.toMatchObject({ status: 503 });
    http
      .expectOne(`/api/roadmap/courses/${COURSE}/students/${STUDENT}/progress`)
      .flush({}, { status: 503, statusText: 'Unavailable' });
    await failure;
  });

  it('completes a progress read without reading or writing browser storage', async () => {
    const read = vi.spyOn(localStorage, 'getItem').mockImplementation(() => {
      throw new Error('browser storage is unavailable');
    });
    const write = vi.spyOn(localStorage, 'setItem').mockImplementation(() => {
      throw new Error('browser storage is unavailable');
    });
    const progress = firstValueFrom(TestBed.inject(RoadmapDataPort).getProgress(STUDENT, COURSE));

    http
      .expectOne(`/api/roadmap/courses/${COURSE}/students/${STUDENT}/progress`)
      .flush(progressReply(STUDENT, COURSE, 42, 2));

    expect(await progress).toMatchObject({ xpTotal: 42, currentLives: 2 });
    expect(read).not.toHaveBeenCalled();
    expect(write).not.toHaveBeenCalled();
  });

  it('keeps simultaneous student/course reads separate when responses arrive in reverse order', async () => {
    seedLegacyBankCache();
    seedLegacyBankCache(OTHER_COURSE, OTHER_STUDENT);
    const port = TestBed.inject(RoadmapDataPort);
    const first = firstValueFrom(port.getProgress(STUDENT, COURSE));
    const second = firstValueFrom(port.getProgress(OTHER_STUDENT, OTHER_COURSE));

    http
      .expectOne(`/api/roadmap/courses/${OTHER_COURSE}/students/${OTHER_STUDENT}/progress`)
      .flush(progressReply(OTHER_STUDENT, OTHER_COURSE, 7, 1));
    http
      .expectOne(`/api/roadmap/courses/${COURSE}/students/${STUDENT}/progress`)
      .flush(progressReply(STUDENT, COURSE, 42, 2));

    const [firstProgress, secondProgress] = await Promise.all([first, second]);
    expect(firstProgress).toMatchObject({
      studentId: STUDENT,
      courseCohortId: COURSE,
      xpTotal: 42,
      currentLives: 2,
    });
    expect(secondProgress).toMatchObject({
      studentId: OTHER_STUDENT,
      courseCohortId: OTHER_COURSE,
      xpTotal: 7,
      currentLives: 1,
    });
  });

  it('keeps an offline progress read as a transport error instead of using the mock cache', async () => {
    seedLegacyBankCache();
    const result = firstValueFrom(TestBed.inject(RoadmapDataPort).getProgress(STUDENT, COURSE));
    const failure = expect(result).rejects.toMatchObject({ status: 0 });
    http
      .expectOne(`/api/roadmap/courses/${COURSE}/students/${STUDENT}/progress`)
      .error(new ProgressEvent('error'));
    await failure;
  });
});

/** The shared list must work without inheriting the full Roadmap route injector. */
describe('Roadmap shared production data providers', () => {
  let http: HttpTestingController;

  beforeEach(() => {
    localStorage.clear();
    TestBed.configureTestingModule({
      providers: [
        provideHttpClient(withInterceptors([caseConverterInterceptor])),
        provideHttpClientTesting(),
        { provide: API_BASE_URL, useValue: '/api' },
        ...ROADMAP_DATA_PROVIDERS,
      ],
    });
    http = TestBed.inject(HttpTestingController);
  });

  afterEach(() => {
    try {
      http.verify();
    } finally {
      localStorage.clear();
    }
  });

  it('reads real progress and omits the bank without the Roadmap-only providers', async () => {
    seedLegacyBankCache();
    expect(TestBed.inject(BankDataPort, null)).toBeNull();
    const result = firstValueFrom(TestBed.inject(RoadmapDataPort).getProgress(STUDENT, COURSE));
    const req = http.expectOne(`/api/roadmap/courses/${COURSE}/students/${STUDENT}/progress`);
    expect(req.request.method).toBe('GET');
    req.flush(progressReply(STUDENT, COURSE, 42, 2));
    expect(await result).toMatchObject({
      studentId: STUDENT,
      courseCohortId: COURSE,
      xpTotal: 42,
      currentLives: 2,
    });
  });
});
