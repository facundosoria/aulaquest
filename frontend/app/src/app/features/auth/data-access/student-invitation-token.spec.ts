import { readInvitationToken, urlWithoutFragment } from './student-invitation-token';

describe('invitation-token', () => {
  describe('readInvitationToken', () => {
    it('reads the token from a fragment with or without the leading hash', () => {
      expect(readInvitationToken('#token=abc123')).toBe('abc123');
      expect(readInvitationToken('token=abc123')).toBe('abc123');
    });

    it('keeps other fragment parameters working', () => {
      expect(readInvitationToken('#token=abc123&source=mail')).toBe('abc123');
    });

    it('returns an empty string when there is no token', () => {
      expect(readInvitationToken('')).toBe('');
      expect(readInvitationToken('#')).toBe('');
      expect(readInvitationToken('#other=1')).toBe('');
    });

    it('trims surrounding spaces', () => {
      expect(readInvitationToken('#token=%20abc%20')).toBe('abc');
    });
  });

  describe('urlWithoutFragment', () => {
    it('strips the fragment from absolute and relative urls', () => {
      expect(urlWithoutFragment('https://host/invitation#token=abc')).toBe(
        'https://host/invitation',
      );
      expect(urlWithoutFragment('/invitation#token=abc')).toBe('/invitation');
      expect(urlWithoutFragment('/invitation?lang=es#token=abc')).toBe('/invitation?lang=es');
    });

    it('leaves a url without fragment untouched', () => {
      expect(urlWithoutFragment('/invitation')).toBe('/invitation');
    });
  });
});
