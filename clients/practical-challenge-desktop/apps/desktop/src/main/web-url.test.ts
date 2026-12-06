import { describe, expect, it } from 'vitest';
import { webUrlFor } from './web-url';

const WEB = 'https://tpi.example';

describe('webUrlFor (decision B)', () => {
  it('opens the attempt the app was paired with', () => {
    expect(webUrlFor(WEB, '3e51e1e1-c2b8-4a7b-afd0-edfe1882b4a8')).toBe(
      'https://tpi.example/challenges/practical/attempts/3e51e1e1-c2b8-4a7b-afd0-edfe1882b4a8',
    );
  });

  it('opens the root when the attempt is not known', () => {
    expect(webUrlFor(WEB, undefined)).toBe(WEB);
  });

  it.each(['../admin', 'a/b', 'x?y=1', '', 'a'.repeat(65)])(
    'never puts a malformed id %j into the URL',
    (attemptId) => {
      expect(webUrlFor(WEB, attemptId)).toBe(WEB);
    },
  );
});
