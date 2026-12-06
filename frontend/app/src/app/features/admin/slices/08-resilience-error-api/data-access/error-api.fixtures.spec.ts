import { isErrorApi } from './error-api.adapter';
import {
  ERROR_API_FIXTURES,
  FIXTURE_ERROR_TIMESTAMP,
  createErrorApiFixture,
  statusTextFor,
} from './error-api.fixtures';

describe('ErrorApi fixtures', () => {
  describe('statusTextFor', () => {
    it('returns the standard reason phrase for known error statuses', () => {
      expect(statusTextFor(400)).toBe('Bad Request');
      expect(statusTextFor(409)).toBe('Conflict');
      expect(statusTextFor(500)).toBe('Internal Server Error');
    });

    it('returns a generic reason phrase for unknown statuses', () => {
      expect(statusTextFor(418)).toBe('Unknown Status');
    });
  });

  describe('createErrorApiFixture', () => {
    it('builds a deterministic ErrorApi payload for the given status', () => {
      const result = createErrorApiFixture(409, 'Version conflict');

      expect(result).toEqual({
        timestamp: FIXTURE_ERROR_TIMESTAMP,
        status: 409,
        error: 'Conflict',
        message: 'Version conflict',
      });
    });
  });

  describe('ERROR_API_FIXTURES', () => {
    it('covers the canonical Backoffice error scenarios', () => {
      expect(ERROR_API_FIXTURES.badRequest.status).toBe(400);
      expect(ERROR_API_FIXTURES.forbidden.status).toBe(403);
      expect(ERROR_API_FIXTURES.notFound.status).toBe(404);
      expect(ERROR_API_FIXTURES.conflict.status).toBe(409);
      expect(ERROR_API_FIXTURES.unprocessableEntity.status).toBe(422);
      expect(ERROR_API_FIXTURES.internalServerError.status).toBe(500);
      expect(ERROR_API_FIXTURES.serviceUnavailable.status).toBe(503);
    });

    it('produces payloads that satisfy the ErrorApi contract with matching reason phrases', () => {
      for (const fixture of Object.values(ERROR_API_FIXTURES)) {
        expect(isErrorApi(fixture)).toBe(true);
        expect(fixture.error).toBe(statusTextFor(fixture.status));
        expect(fixture.message.length).toBeGreaterThan(0);
      }
    });
  });
});
