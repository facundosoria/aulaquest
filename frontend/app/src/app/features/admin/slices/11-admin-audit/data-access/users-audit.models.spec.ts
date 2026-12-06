import { describe, expect, it } from 'vitest';

import {
  ORGANIZATION_AUDIT_KINDS,
  PLATFORM_AUDIT_KINDS,
  USER_AUDIT_KINDS,
  USERS_AUDIT_SORT_FIELDS,
} from './users-audit.models';

describe('users audit kinds', () => {
  it('organizationKinds_areTheFiveAnOrganizationAdminCanFilterBy', () => {
    // GIVEN / WHEN / THEN
    expect([...ORGANIZATION_AUDIT_KINDS]).toEqual([
      'USER',
      'WHITELIST_ENTRY',
      'WHITELIST_REQUEST',
      'STAFF_INVITATION',
      'GIT_PROVIDER_LINK',
    ]);
  });

  it('platformKinds_areTheThreeThatBelongToThePlatform', () => {
    expect([...PLATFORM_AUDIT_KINDS]).toEqual([
      'SERVICE_CLIENT',
      'PLATFORM_SETTINGS',
      'LEGAL_SETTINGS',
    ]);
  });

  it('allKinds_areTheOrganizationOnesFollowedByThePlatformOnes', () => {
    expect([...USER_AUDIT_KINDS]).toEqual([...ORGANIZATION_AUDIT_KINDS, ...PLATFORM_AUDIT_KINDS]);
    expect(new Set(USER_AUDIT_KINDS).size).toBe(8);
  });
});

describe('USERS_AUDIT_SORT_FIELDS', () => {
  it('mapsOnlyTheFiveServerSortableColumns', () => {
    expect(USERS_AUDIT_SORT_FIELDS).toEqual({
      changedAt: 'changed_at',
      actor: 'actor',
      action: 'action',
      kind: 'entity',
      subject: 'subject',
    });
  });
});
