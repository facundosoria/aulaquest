import { describe, expect, it } from 'vitest';

import { UserAuditEntry } from './users-audit.models';
import {
  toUserAuditPage,
  userAuditAction,
  userAuditChange,
  userAuditPersonIds,
  userAuditSubject,
} from './users-audit.view';

const ADMIN = '0b6f6a1e-6d1c-4c52-9a52-6f2f7f4d1c11';
const STUDENT = '22222222-2222-4222-8222-222222222222';
const ORGANIZATION = '33333333-3333-4333-8333-333333333333';

const USER_STATE: UserAuditEntry = {
  rowId: `USER:${STUDENT}:7`,
  entityType: 'USER',
  entityId: STUDENT,
  version: 7,
  changedAt: '2026-10-27T15:00:00Z',
  actorUser: ADMIN,
  actorService: null,
  snapshot: {
    first_names: 'Beto',
    last_names: 'Gómez',
    email: 'usuario34@example.com',
    role: 'PROFESSOR',
    account_status: 'ACTIVE',
    deleted_at: null,
  },
  current: false,
  changedFields: ['role'],
};

describe('toUserAuditPage', () => {
  it('wireEntry_mapsTheStructuralNamesAndKeepsTheSnapshotKeys', () => {
    // GIVEN the page as GET /api/users/admin/audit sends it, trace id included
    const body = {
      items: [
        {
          entity_type: 'USER',
          entity_id: STUDENT,
          version: 7,
          changed_at: '2026-10-27T15:00:00Z',
          actor_user: ADMIN,
          actor_service: null,
          trace_id: '00-abc-01',
          snapshot: { first_names: 'Beto', account_status: 'ACTIVE' },
          current: false,
          changed_fields: ['account_status'],
        },
      ],
      page: 0,
      size: 10,
      total: 794,
    };

    // WHEN
    const page = toUserAuditPage(body);

    // THEN
    expect(page.total).toBe(794);
    expect(page.items).toEqual([
      {
        rowId: `USER:${STUDENT}:7`,
        entityType: 'USER',
        entityId: STUDENT,
        version: 7,
        changedAt: '2026-10-27T15:00:00Z',
        actorUser: ADMIN,
        actorService: null,
        snapshot: { first_names: 'Beto', account_status: 'ACTIVE' },
        current: false,
        changedFields: ['account_status'],
      },
    ]);
    // The trace is an implementation detail: it never reaches the model
    expect(JSON.stringify(page)).not.toContain('00-abc-01');
  });

  it('wireAction_isParsedOnlyWhenItIsAKnownCode', () => {
    for (const action of [
      'CREATED',
      'REMOVED',
      'RESTORED',
      'ROLE_CHANGED',
      'STATUS_CHANGED',
      'UNCHANGED',
      'UPDATED',
    ]) {
      expect(toUserAuditPage({ items: [{ action }] }).items[0].action).toBe(action);
    }
    for (const action of [undefined, null, 7, 'UNKNOWN']) {
      expect(toUserAuditPage({ items: [{ action }] }).items[0].action).toBeUndefined();
    }
  });

  it('currentState_hasNoVersionAndGetsItsOwnRowId', () => {
    // GIVEN
    const body = {
      items: [{ entity_type: 'USER', entity_id: STUDENT, version: null, current: true }],
      total: 1,
    };

    // WHEN / THEN
    expect(toUserAuditPage(body).items[0].rowId).toBe(`USER:${STUDENT}:current`);
  });

  it('bodyThatIsNotAPage_readsAsEmpty', () => {
    // GIVEN / WHEN / THEN
    expect(toUserAuditPage(null)).toEqual({ items: [], total: 0 });
    expect(toUserAuditPage({ items: 'nope' })).toEqual({ items: [], total: 0 });
  });
});

describe('userAuditAction', () => {
  it('firstStateOfARecord_isACreation', () => {
    expect(userAuditAction({ ...USER_STATE, changedFields: null })).toBe('created');
  });

  it('deletionInstantSet_isARemoval', () => {
    const removed = {
      ...USER_STATE,
      changedFields: ['deleted_at'],
      snapshot: { ...USER_STATE.snapshot, deleted_at: '2026-10-27T15:00:00Z' },
    };
    expect(userAuditAction(removed)).toBe('removed');
  });

  it('deletionInstantCleared_isARestore', () => {
    expect(userAuditAction({ ...USER_STATE, changedFields: ['deleted_at'] })).toBe('restored');
  });

  it('roleOfAnAccount_isARoleChangeEvenWithOtherFields', () => {
    expect(userAuditAction({ ...USER_STATE, changedFields: ['email_verified', 'role'] })).toBe(
      'roleChanged',
    );
  });

  it('statusOfAnAccountInvitationOrRequest_isAStatusChange', () => {
    expect(userAuditAction({ ...USER_STATE, changedFields: ['account_status'] })).toBe(
      'statusChanged',
    );
    expect(
      userAuditAction({ ...USER_STATE, entityType: 'STAFF_INVITATION', changedFields: ['state'] }),
    ).toBe('statusChanged');
    expect(
      userAuditAction({
        ...USER_STATE,
        entityType: 'WHITELIST_REQUEST',
        changedFields: ['status'],
      }),
    ).toBe('statusChanged');
  });

  it('noAuditedFieldChanged_saysSoInsteadOfInventingAChange', () => {
    expect(userAuditAction({ ...USER_STATE, changedFields: [] })).toBe('unchanged');
  });

  it('anyOtherField_isAnUpdate', () => {
    expect(userAuditAction({ ...USER_STATE, changedFields: ['first_names'] })).toBe('updated');
  });
});

describe('userAuditSubject', () => {
  it('account_isThePersonsNameAsItWasInThatState', () => {
    expect(userAuditSubject(USER_STATE)).toBe('Beto Gómez');
  });

  it('accountWithoutNames_isItsEmail', () => {
    const unnamed = { ...USER_STATE, snapshot: { first_names: ' ', email: 'usuario35@example.com' } };
    expect(userAuditSubject(unnamed)).toBe('usuario35@example.com');
  });

  it('eachKind_isNamedByItsReadableField', () => {
    const of = (entityType: string, snapshot: Record<string, unknown>): string =>
      userAuditSubject({ ...USER_STATE, entityType, snapshot });

    expect(of('WHITELIST_ENTRY', { email: 'usuario36@example.com' })).toBe('usuario36@example.com');
    expect(of('STAFF_INVITATION', { email: 'usuario37@example.com' })).toBe('usuario37@example.com');
    expect(of('WHITELIST_REQUEST', { requested_email: 'usuario38@example.com' })).toBe('usuario38@example.com');
    expect(of('SERVICE_CLIENT', { client_id: 'accounting-service' })).toBe('accounting-service');
    expect(of('GIT_PROVIDER_LINK', { username: 'beto', provider: 'GITHUB' })).toBe('beto (GITHUB)');
    // A single settings row has no name of its own: the screen names its area instead
    expect(of('PLATFORM_SETTINGS', { git_link_required: true })).toBe('');
  });
});

describe('userAuditChange', () => {
  const PREVIOUS: UserAuditEntry = {
    ...USER_STATE,
    version: 6,
    snapshot: { ...USER_STATE.snapshot, role: 'STUDENT' },
    changedFields: ['email_verified'],
  };

  it('update_comparesOnlyTheChangedFieldsAgainstThePreviousState', () => {
    // GIVEN / WHEN
    const change = userAuditChange(USER_STATE, PREVIOUS);

    // THEN
    expect(change).toEqual({ oldValue: { role: 'STUDENT' }, newValue: { role: 'PROFESSOR' } });
  });

  it('creation_listsTheVisibleFieldsItStartedWith', () => {
    // GIVEN a first state, with a column the screen never shows
    const created: UserAuditEntry = {
      ...USER_STATE,
      entityType: 'GIT_PROVIDER_LINK',
      changedFields: null,
      snapshot: { user_id: STUDENT, provider: 'GITHUB', external_user_id: '991', username: 'beto' },
    };

    // WHEN
    const change = userAuditChange(created, null);

    // THEN
    expect(change).toEqual({
      oldValue: null,
      newValue: { user_id: STUDENT, provider: 'GITHUB', username: 'beto' },
    });
  });

  it('unknownKindWithOrganizationId_neverShowsTheOrganizationRow', () => {
    // GIVEN a kind the screen does not know, whose snapshot carries system ids
    const unknown: UserAuditEntry = {
      ...USER_STATE,
      entityType: 'FUTURE_KIND',
      changedFields: null,
      snapshot: {
        organization_id: ORGANIZATION,
        external_user_id: '991',
        generation: 3,
        whitelist_entry_id: STUDENT,
        label: 'Something',
      },
    };

    // WHEN
    const change = userAuditChange(unknown, null);

    // THEN only the readable column is listed
    expect(change).toEqual({ oldValue: null, newValue: { label: 'Something' } });
  });

  it('knownKindWithOrganizationId_listsOnlyTheAllowlistedFields', () => {
    // GIVEN a known kind whose snapshot also carries the organization id
    const created: UserAuditEntry = {
      ...USER_STATE,
      entityType: 'WHITELIST_ENTRY',
      changedFields: null,
      snapshot: { organization_id: ORGANIZATION, email: 'usuario36@example.com', role: 'STUDENT' },
    };

    // WHEN
    const change = userAuditChange(created, null);

    // THEN
    expect(change).toEqual({
      oldValue: null,
      newValue: { email: 'usuario36@example.com', role: 'STUDENT' },
    });
    expect('organization_id' in (change?.newValue ?? {})).toBe(false);
  });

  it('updateOfUnknownKind_comparesNoSystemColumn', () => {
    // GIVEN an update of an unknown kind that touched a system column and a readable one
    const unknown: UserAuditEntry = {
      ...USER_STATE,
      entityType: 'FUTURE_KIND',
      changedFields: ['organization_id', 'label'],
      snapshot: { organization_id: ORGANIZATION, label: 'New' },
    };
    const before: UserAuditEntry = {
      ...unknown,
      snapshot: { organization_id: STUDENT, label: 'Old' },
    };

    // WHEN / THEN
    expect(userAuditChange(unknown, before)).toEqual({
      oldValue: { label: 'Old' },
      newValue: { label: 'New' },
    });
  });

  it('update_withoutThePreviousState_hasNoComparison', () => {
    // GIVEN the previous state could not be read: showing only "after" would read as a creation
    expect(userAuditChange(USER_STATE, null)).toBeNull();
  });

  it('nothingVisibleChanged_hasNoComparison', () => {
    expect(userAuditChange({ ...USER_STATE, changedFields: [] }, PREVIOUS)).toBeNull();
  });
});

describe('userAuditPersonIds', () => {
  it('actorsAndPeopleInsideTheSnapshots_areAskedForByName', () => {
    // GIVEN
    const request: UserAuditEntry = {
      ...USER_STATE,
      entityType: 'WHITELIST_REQUEST',
      actorUser: null,
      snapshot: { requested_by: ADMIN, resolved_by: STUDENT, reason: 'Ingreso' },
    };

    // WHEN / THEN
    expect(userAuditPersonIds([USER_STATE, request]).sort()).toEqual([ADMIN, STUDENT].sort());
  });

  it('systemIdsInsideTheSnapshots_areNotAskedForByName', () => {
    // GIVEN a snapshot whose organization id is a UUID, next to a real person
    const entry: UserAuditEntry = {
      ...USER_STATE,
      actorUser: null,
      snapshot: {
        organization_id: ORGANIZATION,
        whitelist_entry_id: ADMIN,
        added_by: STUDENT,
      },
    };

    // WHEN / THEN only the person is looked up: an organization is not an account
    expect(userAuditPersonIds([entry])).toEqual([STUDENT]);
  });
});
