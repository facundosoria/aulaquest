import { describe, expect, it } from 'vitest';

import { ApiError } from '../../../core/models/problem-details.model';
import { allowedDomainsOf } from './invitation-errors';
import { notWhitelistedError } from './invitation-errors.testing';

describe('allowedDomainsOf', () => {
  it('reads the domains the backend would have accepted', () => {
    const error = notWhitelistedError({ allowedDomains: ['frc.utn.edu.ar', 'gmail.com'] });
    expect(allowedDomainsOf(error)).toEqual(['frc.utn.edu.ar', 'gmail.com']);
  });

  it('answers no domains when the error carries none', () => {
    expect(allowedDomainsOf(notWhitelistedError())).toEqual([]);
    expect(allowedDomainsOf(notWhitelistedError({ allowedDomains: [] }))).toEqual([]);
  });

  it('drops blank entries and answers none when only blanks remain', () => {
    expect(
      allowedDomainsOf(notWhitelistedError({ allowedDomains: [' gmail.com ', '', ' '] })),
    ).toEqual(['gmail.com']);
    expect(allowedDomainsOf(notWhitelistedError({ allowedDomains: ['', ' '] }))).toEqual([]);
  });

  it('ignores a list that is not made of text', () => {
    expect(allowedDomainsOf(notWhitelistedError({ allowedDomains: 'gmail.com' }))).toEqual([]);
    expect(allowedDomainsOf(notWhitelistedError({ allowedDomains: ['gmail.com', 3] }))).toEqual([]);
  });

  it('only applies to email-not-whitelisted', () => {
    const other = new ApiError(
      {
        ...notWhitelistedError({ allowedDomains: ['gmail.com'] }).problem,
        type: 'x/duplicate-legajo',
      },
      'duplicate-legajo',
    );
    expect(allowedDomainsOf(other)).toEqual([]);
    expect(allowedDomainsOf(new Error('boom'))).toEqual([]);
  });
});
