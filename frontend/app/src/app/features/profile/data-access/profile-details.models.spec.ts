import {
  ProfileDetails,
  ProfileDetailsFormValue,
  assignLinkSlots,
  buildProfileDetailsUpdate,
  containsHtml,
  normalizeSocialLink,
  normalizeText,
  socialLinkError,
} from './profile-details.models';

const CURRENT: ProfileDetails = {
  country: 'AR',
  city: 'Córdoba',
  timeZone: 'America/Argentina/Cordoba',
  description: 'Estudiante de la TUP',
  emailVisibleToCourse: false,
  firstAccessAt: null,
  lastAccessAt: null,
  workplace: null,
  socialLinks: [],
};

const UNCHANGED: ProfileDetailsFormValue = {
  country: 'AR',
  city: 'Córdoba',
  timeZone: 'America/Argentina/Cordoba',
  emailVisibleToCourse: false,
  workplace: '',
  socialLinks: { github: '', linkedin: '', instagram: '', website: '' },
};

const NO_LINKS = { github: '', linkedin: '', instagram: '', website: '' };

describe('profile details models', () => {
  describe('social links', () => {
    it('accepts a profile of a known network, with or without a scheme', () => {
      expect(socialLinkError('linkedin.com/in/ana-gomez', 'linkedin')).toBe('');
      expect(socialLinkError('https://www.linkedin.com/in/ana-gomez/', 'linkedin')).toBe('');
      expect(socialLinkError('https://github.com/ana', 'github')).toBe('');
      expect(socialLinkError('https://www.instagram.com/ana.gomez', 'instagram')).toBe('');
      expect(socialLinkError('https://ana.dev', 'website')).toBe('');
      expect(socialLinkError('midominio.com/proyectos', 'website')).toBe('');
      expect(normalizeSocialLink('linkedin.com/in/ana-gomez')).toBe(
        'https://linkedin.com/in/ana-gomez',
      );
    });

    it('rejects a known network when the address is not a profile', () => {
      expect(socialLinkError('https://linkedin.com', 'linkedin')).toBe(
        'profile.details.errors.linkedin',
      );
      expect(socialLinkError('https://www.linkedin.com/company/acme', 'linkedin')).toBe(
        'profile.details.errors.linkedin',
      );
      expect(socialLinkError('https://github.com/ana/repo', 'github')).toBe(
        'profile.details.errors.github',
      );
      expect(socialLinkError('https://github.com/login', 'github')).toBe(
        'profile.details.errors.github',
      );
      expect(socialLinkError('https://instagram.com/p/abc123', 'instagram')).toBe(
        'profile.details.errors.instagram',
      );
      expect(socialLinkError('ftp://ana.dev', 'website')).toBe('profile.details.errors.http');
      expect(socialLinkError('https://github.com/ana', 'linkedin')).toBe(
        'profile.details.errors.linkedin',
      );
      expect(normalizeSocialLink('javascript:alert(1)')).toBeNull();
    });

    it('rejects an address that is not one of the allowed networks', () => {
      expect(socialLinkError('https://translate.google.com/?hl=es', 'linkedin')).toBe(
        'profile.details.errors.linkedin',
      );
      expect(socialLinkError('https://ana.dev', 'github')).toBe('profile.details.errors.github');
      expect(socialLinkError('javascript:alert(1)', 'instagram')).toBe(
        'profile.details.errors.http',
      );
    });
  });

  describe('social link rules shared with the backend', () => {
    it('lets the website be any http(s) address, even a page of a known network', () => {
      expect(socialLinkError('https://github.com/ana/repo', 'website')).toBe('');
      expect(socialLinkError('https://linkedin.com/company/acme', 'website')).toBe('');
      expect(normalizeSocialLink('https://linkedin.com/company/acme')).toBe(
        'https://linkedin.com/company/acme',
      );
    });

    it('lets the website repeat a real profile that is also in its own field', () => {
      expect(socialLinkError('https://github.com/ana', 'website')).toBe('');
      expect(socialLinkError('https://linkedin.com/in/ana-gomez', 'website')).toBe('');
      expect(socialLinkError('https://instagram.com/ana', 'website')).toBe('');
    });

    it('treats host and port as an address without a scheme', () => {
      expect(normalizeSocialLink('example.com:8080/me')).toBe('https://example.com:8080/me');
      expect(normalizeSocialLink('localhost:3000')).toBe('https://localhost:3000/');
      expect(socialLinkError('example.com:8080/me', 'website')).toBe('');
    });

    it('rejects an address with credentials', () => {
      expect(socialLinkError('https://github.com@evil.example/x', 'website')).toBe(
        'profile.details.errors.http',
      );
      expect(socialLinkError('https://user:pw@site.com', 'website')).toBe(
        'profile.details.errors.http',
      );
      expect(normalizeSocialLink('https://user:pw@site.com')).toBeNull();
    });

    it('treats a subdomain of github.com as a website', () => {
      expect(socialLinkError('https://gist.github.com/ana/abc', 'website')).toBe('');
    });

    it('stores the address the way the URL parser writes it', () => {
      expect(normalizeSocialLink('ana.dev/mi proyecto')).toBe('https://ana.dev/mi%20proyecto');
    });
  });

  describe('normalizeText', () => {
    it('trims and collapses runs of whitespace', () => {
      expect(normalizeText('  Villa   María \n Norte ')).toBe('Villa María Norte');
    });
  });

  describe('containsHtml', () => {
    it('detects tags, closing tags, comments and unterminated tags', () => {
      expect(containsHtml('<b>hola</b>')).toBe(true);
      expect(containsHtml('</div>')).toBe(true);
      expect(containsHtml('<!-- x -->')).toBe(true);
      expect(containsHtml('<img src=x onerror=alert(1)')).toBe(true);
    });

    it('accepts angle brackets that do not open a tag', () => {
      expect(containsHtml('I <3 Java')).toBe(false);
      expect(containsHtml('1 < 2 > 0')).toBe(false);
    });
  });

  describe('buildProfileDetailsUpdate', () => {
    it('returns null when nothing changed', () => {
      expect(buildProfileDetailsUpdate(CURRENT, UNCHANGED)).toBeNull();
    });

    it('ignores whitespace-only differences in text fields', () => {
      expect(buildProfileDetailsUpdate(CURRENT, { ...UNCHANGED, city: '  Córdoba ' })).toBeNull();
    });

    it('sends only the fields that changed', () => {
      const body = buildProfileDetailsUpdate(CURRENT, {
        ...UNCHANGED,
        country: 'UY',
        emailVisibleToCourse: true,
      });

      expect(body).toEqual({ country: 'UY', emailVisibleToCourse: true });
    });

    it('sends a blank string to clear the city', () => {
      const body = buildProfileDetailsUpdate(CURRENT, { ...UNCHANGED, city: ' ' });

      expect(body).toEqual({ city: '' });
    });

    it('never sends an empty country or time zone (they cannot be cleared)', () => {
      const body = buildProfileDetailsUpdate(CURRENT, { ...UNCHANGED, country: '', timeZone: '' });

      expect(body).toBeNull();
    });

    it('treats a never-set profile as empty strings', () => {
      const empty: ProfileDetails = { ...CURRENT, country: null, city: null, description: null };

      const body = buildProfileDetailsUpdate(empty, {
        ...UNCHANGED,
        country: 'AR',
        city: 'Rosario',
      });

      expect(body).toEqual({ country: 'AR', city: 'Rosario' });
    });

    it('sends the workplace and the links that were filled in', () => {
      const body = buildProfileDetailsUpdate(CURRENT, {
        ...UNCHANGED,
        workplace: 'Mercado Libre',
        socialLinks: {
          ...NO_LINKS,
          linkedin: 'linkedin.com/in/ana',
          github: 'https://github.com/ana',
        },
      });

      expect(body).toEqual({
        workplace: 'Mercado Libre',
        socialLinks: ['https://github.com/ana', 'https://linkedin.com/in/ana'],
      });
    });

    it('sends an empty list to clear the links', () => {
      const current = { ...CURRENT, socialLinks: ['https://github.com/ana'] };
      const body = buildProfileDetailsUpdate(current, { ...UNCHANGED, socialLinks: NO_LINKS });

      expect(body).toEqual({ socialLinks: [] });
    });

    it('sends nothing when the stored links only come in another order', () => {
      const current = {
        ...CURRENT,
        socialLinks: ['https://linkedin.com/in/ana', 'https://github.com/ana'],
      };
      const body = buildProfileDetailsUpdate(current, {
        ...UNCHANGED,
        socialLinks: {
          ...NO_LINKS,
          github: 'https://github.com/ana',
          linkedin: 'https://linkedin.com/in/ana',
        },
      });

      expect(body).toBeNull();
    });

    it('sends the website last, even when it repeats a profile', () => {
      const body = buildProfileDetailsUpdate(CURRENT, {
        ...UNCHANGED,
        socialLinks: {
          github: 'https://github.com/ana',
          linkedin: '',
          instagram: 'https://instagram.com/ana',
          website: 'https://instagram.com/ana',
        },
      });

      expect(body).toEqual({
        socialLinks: [
          'https://github.com/ana',
          'https://instagram.com/ana',
          'https://instagram.com/ana',
        ],
      });
    });

    it('sends every change together: the one-per-field links and the other fields', () => {
      const current = {
        ...CURRENT,
        socialLinks: ['https://github.com/ana', 'https://ana.dev'],
      };
      const body = buildProfileDetailsUpdate(current, {
        ...UNCHANGED,
        city: 'Rosario',
        socialLinks: {
          ...NO_LINKS,
          github: 'https://github.com/ana',
          website: 'https://blog.ana.dev',
        },
      });

      expect(body).toEqual({
        city: 'Rosario',
        socialLinks: ['https://github.com/ana', 'https://blog.ana.dev/'],
      });
    });
  });

  describe('assignLinkSlots', () => {
    it('puts each profile in its own field and any other address in the website', () => {
      expect(
        assignLinkSlots([
          'https://github.com/ana',
          'https://linkedin.com/in/ana-gomez',
          'https://ana.dev',
        ]),
      ).toEqual({
        github: 'https://github.com/ana',
        linkedin: 'https://linkedin.com/in/ana-gomez',
        instagram: '',
        website: 'https://ana.dev',
      });
    });

    it('gives a repeated profile to the website, like the backend', () => {
      expect(assignLinkSlots(['https://github.com/ana', 'https://github.com/ana'])).toEqual({
        github: 'https://github.com/ana',
        linkedin: '',
        instagram: '',
        website: 'https://github.com/ana',
      });
    });

    it('keeps a page of a known network in the website field', () => {
      expect(assignLinkSlots(['https://github.com/ana/repo']).website).toBe(
        'https://github.com/ana/repo',
      );
    });
  });
});
