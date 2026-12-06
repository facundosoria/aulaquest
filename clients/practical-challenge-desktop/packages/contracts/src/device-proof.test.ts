import { describe, expect, it } from 'vitest';

import { gitChallengePath, GIT_PROOF_HEADERS, gitChallengeFromWire } from './device-proof';

describe('device-proof', () => {
  describe('gitChallengePath', () => {
    it('builds correct path for a normal session id', () => {
      expect(gitChallengePath('abc123')).toBe(
        '/api/practical-challenge/assessment/sessions/abc123/git/challenge',
      );
    });

    it('encodes special characters in session id', () => {
      expect(gitChallengePath('a/b')).toBe(
        '/api/practical-challenge/assessment/sessions/a%2Fb/git/challenge',
      );
    });

    it('encodes spaces in session id', () => {
      expect(gitChallengePath('a b')).toBe(
        '/api/practical-challenge/assessment/sessions/a%20b/git/challenge',
      );
    });

    it('handles UUID format', () => {
      const uuid = '123e4567-e89b-12d3-a456-426614174000';
      expect(gitChallengePath(uuid)).toBe(
        `/api/practical-challenge/assessment/sessions/${uuid}/git/challenge`,
      );
    });
  });

  describe('GIT_PROOF_HEADERS', () => {
    it('has correct challengeId header', () => {
      expect(GIT_PROOF_HEADERS.challengeId).toBe('X-Assessment-Challenge-Id');
    });

    it('has correct installId header', () => {
      expect(GIT_PROOF_HEADERS.installId).toBe('X-Assessment-Install-Id');
    });

    it('has correct proof header', () => {
      expect(GIT_PROOF_HEADERS.proof).toBe('X-Assessment-Device-Proof');
    });

    it('has exactly 3 headers', () => {
      expect(Object.keys(GIT_PROOF_HEADERS)).toHaveLength(3);
    });
  });

  describe('gitChallengeFromWire', () => {
    it('maps challenge_id to challengeId', () => {
      const result = gitChallengeFromWire({
        challenge_id: 'ch-1',
        challenge: 'sign this',
        expires_at: '2024-01-01T00:00:00Z',
      }) as Record<string, unknown>;
      expect(result['challengeId']).toBe('ch-1');
    });

    it('maps challenge to challenge', () => {
      const result = gitChallengeFromWire({
        challenge_id: 'ch-1',
        challenge: 'sign this',
        expires_at: '2024-01-01T00:00:00Z',
      }) as Record<string, unknown>;
      expect(result['challenge']).toBe('sign this');
    });

    it('maps expires_at to expiresAt', () => {
      const result = gitChallengeFromWire({
        challenge_id: 'ch-1',
        challenge: 'sign this',
        expires_at: '2024-01-01T00:00:00Z',
      }) as Record<string, unknown>;
      expect(result['expiresAt']).toBe('2024-01-01T00:00:00Z');
    });

    it('does not include snake_case keys in output', () => {
      const result = gitChallengeFromWire({
        challenge_id: 'ch-1',
        challenge: 'sign this',
        expires_at: '2024-01-01T00:00:00Z',
      }) as Record<string, unknown>;
      expect(result['challenge_id']).toBeUndefined();
      expect(result['expires_at']).toBeUndefined();
    });

    it('returns null as-is', () => {
      expect(gitChallengeFromWire(null)).toBeNull();
    });

    it('returns undefined as-is', () => {
      expect(gitChallengeFromWire(undefined)).toBeUndefined();
    });

    it('returns string as-is', () => {
      expect(gitChallengeFromWire('hello')).toBe('hello');
    });

    it('returns number as-is', () => {
      expect(gitChallengeFromWire(42)).toBe(42);
    });

    it('returns boolean as-is', () => {
      expect(gitChallengeFromWire(true)).toBe(true);
    });

    it('handles empty object', () => {
      const result = gitChallengeFromWire({});
      expect(result).toEqual({});
    });

    it('handles object with only some fields', () => {
      const result = gitChallengeFromWire({ challenge_id: 'ch-1' }) as Record<string, unknown>;
      expect(result['challengeId']).toBe('ch-1');
      expect(result['challenge']).toBeUndefined();
      expect(result['expiresAt']).toBeUndefined();
    });
  });
});
