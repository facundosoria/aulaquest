import { HttpErrorResponse } from '@angular/common/http';
import { describe, expect, it } from 'vitest';

import { spanishI18n } from '../../../../core/i18n/i18n-testing';
import {
  ApiError,
  ProblemDetails,
  problemTypeSlug,
} from '../../../../core/models/problem-details.model';
import {
  CORRECTION_EXPIRED_MESSAGE,
  formatTimeLeft,
  isCorrectionExpired,
} from './correction-deadline';

const NOW = new Date('2026-10-11T12:00:00Z');
const i18n = spanishI18n();

describe('correction deadline (HU82)', () => {
  describe('formatTimeLeft', () => {
    it('says how many hours are left when it is less than two days', () => {
      expect(formatTimeLeft(i18n, '2026-10-11T17:00:00Z', NOW)).toBe('en 5 h');
      expect(formatTimeLeft(i18n, '2026-10-13T11:00:00Z', NOW)).toBe('en 47 h');
    });

    it('says how many days are left from two days on', () => {
      expect(formatTimeLeft(i18n, '2026-10-13T12:00:00Z', NOW)).toBe('en 2 días');
      expect(formatTimeLeft(i18n, '2026-10-15T11:00:00Z', NOW)).toBe('en 3 días');
    });

    it('says less than an hour instead of rounding down to zero', () => {
      expect(formatTimeLeft(i18n, '2026-10-11T12:59:00Z', NOW)).toBe('en menos de 1 h');
    });

    it('says it already expired when the deadline passed', () => {
      expect(formatTimeLeft(i18n, '2026-10-11T12:00:00Z', NOW)).toBe('ya venció');
      expect(formatTimeLeft(i18n, '2026-10-10T12:00:00Z', NOW)).toBe('ya venció');
    });
  });

  describe('isCorrectionExpired', () => {
    it('recognizes the 409 the back answers when the correction deadline passed', () => {
      expect(
        isCorrectionExpired(
          new HttpErrorResponse({
            status: 409,
            error: { code: 'THEORY_CORRECTION_DEADLINE_PASSED', message: 'Changed wording' },
          }),
        ),
      ).toBe(true);
    });

    it('does not mistake another 409 or another status for it', () => {
      expect(
        isCorrectionExpired(
          new HttpErrorResponse({
            status: 409,
            error: { message: 'la correccion ya esta finalizada' },
          }),
        ),
      ).toBe(false);
      expect(
        isCorrectionExpired(
          new HttpErrorResponse({ status: 400, error: { message: CORRECTION_EXPIRED_MESSAGE } }),
        ),
      ).toBe(false);
    });

    it('HU96: recognizes it in the ApiError the interceptor makes of the problem+json', () => {
      const problem = (status: number, detail: string): ProblemDetails => ({
        type: 'about:blank',
        title: 'Conflict',
        status,
        detail,
        code:
          detail === CORRECTION_EXPIRED_MESSAGE ? 'THEORY_CORRECTION_DEADLINE_PASSED' : undefined,
        instance: '/theoretical-challenge/corrections/c-1',
        requestId: 'r1',
      });
      const wrap = (body: ProblemDetails): ApiError => new ApiError(body, problemTypeSlug(body));

      expect(isCorrectionExpired(wrap(problem(409, CORRECTION_EXPIRED_MESSAGE)))).toBe(true);
      expect(isCorrectionExpired(wrap(problem(409, 'la correccion ya esta finalizada')))).toBe(
        false,
      );
      expect(isCorrectionExpired(wrap(problem(400, CORRECTION_EXPIRED_MESSAGE)))).toBe(false);
      expect(isCorrectionExpired(new Error(CORRECTION_EXPIRED_MESSAGE))).toBe(false);
    });
  });
});
