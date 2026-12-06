import { HttpErrorResponse } from '@angular/common/http';

import { ApiError, ProblemDetails } from '../../../../core/models/problem-details.model';

import { classifySokobanFailure, problemSlug } from './sokoban-errors';

describe('sokoban errors', () => {
  const problem = (slug: string, status: number): ApiError => {
    const body: ProblemDetails = {
      type: `https://tpi.utn.frc/errors/${slug}`,
      title: slug,
      status,
      detail: 'detail',
      instance: '',
      requestId: 'req-1',
    };
    return new ApiError(body, null);
  };

  describe('problemSlug', () => {
    it('takes the last segment of a problem type URI', () => {
      expect(problemSlug('https://tpi.utn.frc/errors/gate-position-mismatch')).toBe(
        'gate-position-mismatch',
      );
    });

    it('also understands URN types', () => {
      expect(problemSlug('urn:tpi:practical:invalid-move')).toBe('invalid-move');
    });

    it('is undefined without a type', () => {
      expect(problemSlug(undefined)).toBeUndefined();
    });
  });

  describe('classifySokobanFailure', () => {
    it('recognizes a level that was never configured', () => {
      expect(classifySokobanFailure(problem('sokoban-level-not-configured', 404))).toBe(
        'level-not-configured',
      );
    });

    it('recognizes a direction that does not reach the gate', () => {
      expect(classifySokobanFailure(problem('gate-position-mismatch', 409))).toBe(
        'gate-position-mismatch',
      );
    });

    it('recognizes a snippet the server refused', () => {
      expect(classifySokobanFailure(problem('invalid-gate-attempt', 400))).toBe('invalid-attempt');
    });

    it('reads the slug of a raw HTTP error body too', () => {
      const raw = new HttpErrorResponse({
        status: 404,
        error: { type: 'https://tpi.utn.frc/errors/sokoban-level-not-configured' },
      });

      expect(classifySokobanFailure(raw)).toBe('level-not-configured');
    });

    it('treats any other failure as unknown', () => {
      expect(classifySokobanFailure(problem('challenge-not-found', 404))).toBe('unknown');
      expect(classifySokobanFailure(new HttpErrorResponse({ status: 500 }))).toBe('unknown');
      expect(classifySokobanFailure(new Error('network'))).toBe('unknown');
    });
  });
});
