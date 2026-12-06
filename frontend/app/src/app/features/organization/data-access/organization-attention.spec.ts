import { describe, expect, it } from 'vitest';

import { attentionGroups } from './organization-attention';
import { PlatformOrganization } from './platform-organizations.models';

function organization(overrides: Partial<PlatformOrganization>): PlatformOrganization {
  return {
    id: 'org',
    slug: 'org',
    name: 'Org',
    status: 'ACTIVE',
    createdAt: '2026-10-01T00:00:00Z',
    updatedAt: '2026-10-01T00:00:00Z',
    initialAdminInvitationId: null,
    initialAdminInvitation: null,
    displayName: 'Org',
    logoUrl: 'https://org.edu/logo.png',
    ...overrides,
  };
}

describe('attentionGroups', () => {
  it('returns no groups when every organization is fully configured and active', () => {
    expect(attentionGroups([organization({ id: 'a' })])).toEqual({ groups: [], pending: 0 });
  });

  it('flags missing logo or display name as incomplete branding', () => {
    const noLogo = organization({ id: 'a', logoUrl: null });
    const blankName = organization({ id: 'b', displayName: '  ' });
    const groups = attentionGroups([noLogo, blankName]);
    expect(groups).toEqual({
      groups: [{ kind: 'incompleteBranding', organizations: [noLogo, blankName] }],
      pending: 2,
    });
  });

  it('treats a blank logo URL as missing', () => {
    const blankLogo = organization({ id: 'a', logoUrl: '  ' });
    expect(attentionGroups([blankLogo]).groups[0]?.kind).toBe('incompleteBranding');
  });

  it('does not read allowedEmailDomains, which the list endpoint no longer sends', () => {
    const active = organization({ id: 'a' });
    expect('allowedEmailDomains' in active).toBe(false);
    expect(attentionGroups([active])).toEqual({ groups: [], pending: 0 });
  });

  it('leaves suspended organizations out, whatever they lack', () => {
    const suspended = organization({
      id: 'a',
      status: 'SUSPENDED',
      logoUrl: null,
    });
    expect(attentionGroups([suspended])).toEqual({ groups: [], pending: 0 });
  });

  it('lists only the organizations missing branding when some are suspended', () => {
    const bare = organization({ id: 'a', logoUrl: undefined });
    const suspended = organization({ id: 'b', status: 'SUSPENDED' });
    const attention = attentionGroups([suspended, bare]);
    expect(attention.groups).toEqual([{ kind: 'incompleteBranding', organizations: [bare] }]);
    expect(attention.pending).toBe(1);
  });
});
