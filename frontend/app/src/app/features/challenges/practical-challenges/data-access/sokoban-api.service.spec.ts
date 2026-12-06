import { TestBed } from '@angular/core/testing';

import { Observable, of } from 'rxjs';

import { HttpGenericService, RequestOptions } from '../../../../core/http';
import { SKIP_ERROR_TOAST } from '../../../../core/interceptors/auth.interceptor';

import {
  SokobanApiService,
  sokobanAttemptEndpoint,
  sokobanEndpoint,
  sokobanGateAttemptEndpoint,
  sokobanPublicLevelEndpoint,
} from './sokoban-api.service';

describe('SokobanApiService', () => {
  const challengeId = 'challenge-1';

  interface CapturedPost {
    path: string;
    body: unknown;
    options?: RequestOptions;
  }
  let lastPost: CapturedPost | undefined;

  const httpStub = {
    post: (path: string, body: unknown, options?: RequestOptions): Observable<unknown> => {
      lastPost = { path, body, options };
      return of({ ok: true });
    },
  };

  let service: SokobanApiService;

  beforeEach(() => {
    lastPost = undefined;
    TestBed.configureTestingModule({
      providers: [{ provide: HttpGenericService, useValue: httpStub }],
    });
    service = TestBed.inject(SokobanApiService);
  });

  describe('endpoints', () => {
    it('hang from the challenge of the practical-challenge service', () => {
      expect(sokobanEndpoint(challengeId)).toBe(
        '/practical-challenge/challenges/challenge-1/sokoban',
      );
      expect(sokobanPublicLevelEndpoint(challengeId)).toBe(
        '/practical-challenge/challenges/challenge-1/sokoban/level/public',
      );
      expect(sokobanAttemptEndpoint(challengeId)).toBe(
        '/practical-challenge/challenges/challenge-1/sokoban/attempt',
      );
      expect(sokobanGateAttemptEndpoint(challengeId, 'gate-9')).toBe(
        '/practical-challenge/challenges/challenge-1/sokoban/attempt/gates/gate-9/attempt',
      );
    });
  });

  describe('mutations', () => {
    const skipsErrorToast = (): boolean | undefined =>
      lastPost?.options?.context?.get(SKIP_ERROR_TOAST);

    it('starts the attempt with an empty body', () => {
      service.start(challengeId).subscribe();

      expect(lastPost?.path).toBe(`${sokobanAttemptEndpoint(challengeId)}/start`);
      expect(lastPost?.body).toEqual({});
      expect(skipsErrorToast()).toBe(true);
    });

    it('sends only the direction of a move', () => {
      service.move(challengeId, 'left').subscribe();

      expect(lastPost?.path).toBe(`${sokobanAttemptEndpoint(challengeId)}/move`);
      expect(lastPost?.body).toEqual({ direction: 'left' });
      expect(skipsErrorToast()).toBe(true);
    });

    it('sends the snippet and the direction of a gate attempt to that gate', () => {
      service.attemptGate(challengeId, 'gate-9', { code: 'int a;', direction: 'down' }).subscribe();

      expect(lastPost?.path).toBe(sokobanGateAttemptEndpoint(challengeId, 'gate-9'));
      expect(lastPost?.body).toEqual({ code: 'int a;', direction: 'down' });
      expect(skipsErrorToast()).toBe(true);
    });

    it('resets the attempt with an empty body', () => {
      service.reset(challengeId).subscribe();

      expect(lastPost?.path).toBe(`${sokobanAttemptEndpoint(challengeId)}/reset`);
      expect(lastPost?.body).toEqual({});
      expect(skipsErrorToast()).toBe(true);
    });
  });
});
