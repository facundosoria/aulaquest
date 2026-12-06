import { TestBed } from '@angular/core/testing';
import { firstValueFrom, of } from 'rxjs';

import { describe, expect, it, vi } from 'vitest';

import { HttpGenericService, type RequestOptions, SKIP_ERROR_TOAST } from '../../../../core/http';

import { StudentAttemptService } from './student-attempt.service';

describe('StudentAttemptService', () => {
  const get = vi.fn();
  const post = vi.fn();
  const put = vi.fn();

  const service = (): StudentAttemptService => {
    get.mockReset();
    post.mockReset();
    put.mockReset();
    post.mockReturnValue(of({ accepted: 1 }));
    put.mockReturnValue(of({ savedAt: '2026-10-24T10:00:00Z' }));
    TestBed.configureTestingModule({
      providers: [{ provide: HttpGenericService, useValue: { get, post, put } }],
    });
    return TestBed.inject(StudentAttemptService);
  };

  const attempt = (
    attemptId: string,
    title: string,
    extra: { challengeId?: string; courseId?: string; attemptNumber?: number | null } = {},
  ): unknown => ({
    title,
    challengeId: extra.challengeId ?? 'ch-1',
    courseId: extra.courseId ?? 'co-1',
    detail: { attemptId, attemptNumber: extra.attemptNumber ?? null },
  });

  describe('challengeAttempts (HU101)', () => {
    it("reads the challenge's title from the engine's list of the student's theoretical attempts", async () => {
      const attempts = service();
      get.mockReturnValue(
        of({ content: [attempt('other', 'Otro'), attempt('a-1', 'Herencia en Java')] }),
      );

      await expect(firstValueFrom(attempts.challengeAttempts('a-1'))).resolves.toMatchObject({
        title: 'Herencia en Java',
        challengeId: 'ch-1',
        courseId: 'co-1',
      });
      // Only the heading and the arrows: a failure leaves them out, with no toast.
      const [url, options] = get.mock.calls[0] as [string, RequestOptions];
      expect(url).toBe('/engine-challenge/attempts/me?page=0&size=48&type=THEORETICAL');
      expect(options.context?.get(SKIP_ERROR_TOAST)).toBe(true);
    });

    it('lists the attempts of the same challenge and course in attempt order', async () => {
      const attempts = service();
      get.mockReturnValue(
        of({
          content: [
            attempt('a-2', 'T', { attemptNumber: 2 }),
            attempt('x-1', 'Otro', { challengeId: 'ch-2', attemptNumber: 1 }),
            attempt('y-1', 'T', { courseId: 'co-2', attemptNumber: 1 }),
            attempt('a-1', 'T', { attemptNumber: 1 }),
          ],
        }),
      );

      const info = await firstValueFrom(attempts.challengeAttempts('a-2'));

      expect(info?.attempts).toEqual([
        { attemptId: 'a-1', attemptNumber: 1 },
        { attemptId: 'a-2', attemptNumber: 2 },
      ]);
    });

    it('reads the next pages, so an older attempt of the challenge keeps its arrow', async () => {
      const attempts = service();
      get.mockImplementation((url: string) =>
        of(
          url.includes('page=0')
            ? { page: 0, totalPages: 2, content: [attempt('a-2', 'T', { attemptNumber: 2 })] }
            : { page: 1, totalPages: 2, content: [attempt('a-1', 'T', { attemptNumber: 1 })] },
        ),
      );

      const info = await firstValueFrom(attempts.challengeAttempts('a-2'));

      expect(info?.attempts).toEqual([
        { attemptId: 'a-1', attemptNumber: 1 },
        { attemptId: 'a-2', attemptNumber: 2 },
      ]);
      expect(get).toHaveBeenCalledTimes(2);
      expect((get.mock.calls[1] as [string])[0]).toBe(
        '/engine-challenge/attempts/me?page=1&size=48&type=THEORETICAL',
      );
    });

    it('gives null when the engine does not list the attempt', async () => {
      const attempts = service();
      get.mockReturnValue(of({ content: [attempt('other', 'Otro')] }));

      await expect(firstValueFrom(attempts.challengeAttempts('a-1'))).resolves.toBeNull();
    });
  });

  describe('challengeProgress', () => {
    it('reads the attempts used and left of the challenge from the progress of the course', async () => {
      const attempts = service();
      get.mockReturnValue(
        of({
          page: 0,
          totalPages: 1,
          content: [
            { challengeId: 'other', attemptsUsed: 5, attemptsLeft: 0 },
            { challengeId: 'ch-1', attemptsUsed: '1', attemptsLeft: 2 },
          ],
        }),
      );

      await expect(firstValueFrom(attempts.challengeProgress('co-1', 'ch-1'))).resolves.toEqual({
        attemptsUsed: 1,
        attemptsLeft: 2,
      });
      const [url, options] = get.mock.calls[0] as [string, RequestOptions];
      expect(url).toBe('/engine-challenge/courses/co-1/progress?page=0&size=48');
      expect(options.context?.get(SKIP_ERROR_TOAST)).toBe(true);
    });

    it('gives null when the course has no row for the challenge', async () => {
      const attempts = service();
      get.mockReturnValue(of({ page: 0, totalPages: 1, content: [] }));

      await expect(firstValueFrom(attempts.challengeProgress('co-1', 'ch-1'))).resolves.toBeNull();
    });
  });

  it('posts telemetry to the attempt telemetry endpoint', () => {
    const attempts = service();
    attempts.sendTelemetry('a-1', [{ seq: 0, type: 'WINDOW_BLUR' }]).subscribe();
    const [endpoint, body, options] = post.mock.calls[0] as [
      string,
      { events: unknown[] },
      { context: import('@angular/common/http').HttpContext },
    ];
    expect(endpoint).toBe('/theoretical-challenge/attempts/a-1/telemetry');
    expect(body).toEqual({ events: [{ seq: 0, type: 'WINDOW_BLUR' }] });
    expect(options.context.get(SKIP_ERROR_TOAST)).toBe(true);
  });

  it('keeps the global toast quiet on a failed draft save: the page shows its own error', () => {
    const attempts = service();
    attempts.saveDraft('a-1', []).subscribe();
    const [endpoint, , options] = put.mock.calls[0] as [
      string,
      unknown,
      { context: import('@angular/common/http').HttpContext } | undefined,
    ];
    expect(endpoint).toBe('/theoretical-challenge/attempts/a-1/draft');
    expect(options?.context.get(SKIP_ERROR_TOAST)).toBe(true);
  });

  it('keeps the global toast quiet on a failed submit: the page shows its own error', () => {
    const attempts = service();
    attempts.submit('a-1').subscribe();
    const [endpoint, , options] = post.mock.calls[0] as [
      string,
      unknown,
      { context: import('@angular/common/http').HttpContext } | undefined,
    ];
    expect(endpoint).toBe('/theoretical-challenge/attempts/a-1/submit');
    expect(options?.context.get(SKIP_ERROR_TOAST)).toBe(true);
  });
});
