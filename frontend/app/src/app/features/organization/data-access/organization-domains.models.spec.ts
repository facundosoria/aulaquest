import { describe, expect, it } from 'vitest';

import {
  normalizeAllowedEmailDomain,
  parseAllowedEmailDomains,
} from './organization-domains.models';

describe('organization email-domain models', () => {
  it('normalizes case and surrounding whitespace while rejecting non-FQDNs', () => {
    expect(normalizeAllowedEmailDomain(' FRC.UTN.EDU.AR ')).toBe('frc.utn.edu.ar');
    expect(normalizeAllowedEmailDomain('@frc.utn.edu.ar')).toBe('frc.utn.edu.ar');
    expect(normalizeAllowedEmailDomain('localhost')).toBeNull();
    expect(normalizeAllowedEmailDomain('https://frc.utn.edu.ar')).toBeNull();
  });

  it('parses comma and line separated values, collapsing duplicates', () => {
    expect(parseAllowedEmailDomains('FRC.UTN.EDU.AR, frc.utn.edu.ar\nexample.edu')).toEqual({
      domains: ['frc.utn.edu.ar', 'example.edu'],
      invalid: [],
      duplicates: ['frc.utn.edu.ar'],
    });
  });

  it('reports malformed values and ignores duplicate valid domains', () => {
    const malformed = parseAllowedEmailDomains('frc.utn.edu.ar,*.example.edu');
    expect(malformed.domains).toEqual(['frc.utn.edu.ar']);
    expect(malformed.invalid).toEqual(['*.example.edu']);
    expect(parseAllowedEmailDomains(['@example.edu', 'example.edu']).domains).toEqual([
      'example.edu',
    ]);
  });
});
