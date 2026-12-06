import { describe, expect, it } from 'vitest';

import { groupPermissionCodes } from './access-admin.models';

describe('groupPermissionCodes', () => {
  it('groups unique codes by segment and entity while retaining full actions', () => {
    expect(
      groupPermissionCodes([
        'users.users.read',
        'users.users.write',
        'platform.access.read',
        'users.users.read',
      ]),
    ).toEqual([
      { key: 'platform.access', codes: ['platform.access.read'] },
      { key: 'users.users', codes: ['users.users.read', 'users.users.write'] },
    ]);
  });

  it('keeps short nonstandard codes in their own group', () => {
    expect(groupPermissionCodes(['legacy']).map(group => group.key)).toEqual(['legacy']);
  });
});
