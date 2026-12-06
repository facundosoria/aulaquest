import { describe, expect, it } from 'vitest';
import { spanishI18n } from '../../../../../core/i18n/i18n-testing';
import { UserAuditEntry } from './users-audit.models';
import {
  toUserAuditExportRow,
  userAuditActionLabel,
  userAuditActorLabel,
  userAuditCodeLabel,
  userAuditKindLabel,
  userAuditSubjectLabel,
} from './users-audit.labels';

describe('users-audit.labels', () => {
  const i18n = spanishI18n({
    'admin.backoffice.audit.users.kinds.STAFF_INVITATION': 'Invitación de equipo',
    'admin.backoffice.audit.users.kinds.WHITELIST_REQUEST': 'Solicitud de lista blanca',
    'admin.whitelist.invitationStates.REVOKED': 'Revocada',
    'admin.whitelist.status.PENDING': 'Pendiente',
    'admin.usersList.status.ACTIVE': 'Activo',
    'admin.backoffice.audit.users.actions.UPDATE': 'Actualización',
    'admin.backoffice.audit.users.actions.CREATE': 'Creación',
    'admin.backoffice.audit.users.actionWithResult': '{{ action }}: {{ result }}',
    'admin.backoffice.audit.users.actor.service': 'Servicio {{ name }}',
    'admin.backoffice.audit.users.actor.noActor': 'Desconocido',
    'admin.backoffice.audit.table.unnamedPerson': 'Sin nombre',
  });

  const ACTOR_UUID = '0b6f6a1e-6d1c-4c52-9a52-6f2f7f4d1c11';

  const baseEntry: UserAuditEntry = {
    rowId: 'u-1',
    entityType: 'STAFF_INVITATION',
    entityId: 'ent-1',
    version: 2,
    changedAt: '2026-10-15T12:00:00Z',
    actorUser: ACTOR_UUID,
    actorService: null,
    snapshot: { state: 'REVOKED' },
    current: true,
    changedFields: ['state'],
  };

  it('userAuditKindLabel_whenKnownKind_returnsTranslatedKind', () => {
    // GIVEN & WHEN
    const label = userAuditKindLabel(i18n, 'STAFF_INVITATION');
    const subject = userAuditSubjectLabel(i18n, baseEntry);

    // THEN
    expect(label).toBe('Invitación de equipo');
    expect(typeof subject).toBe('string');
  });

  it('userAuditKindLabel_whenUnknownKind_returnsRawKind', () => {
    // GIVEN & WHEN
    const label = userAuditKindLabel(i18n, 'UNKNOWN_CUSTOM_KIND');

    // THEN
    expect(label).toBe('UNKNOWN_CUSTOM_KIND');
  });

  it('userAuditCodeLabel_returnsTranslatedCodeOrNull', () => {
    // GIVEN & WHEN
    const known = userAuditCodeLabel(i18n, 'STAFF_INVITATION', 'state', 'REVOKED');
    const unknown = userAuditCodeLabel(i18n, 'STAFF_INVITATION', 'non_existing_col', 'REVOKED');

    // THEN
    expect(known).toBe('Revocada');
    expect(unknown).toBeNull();
  });

  it('userAuditActionLabel_withAndWithoutOutcome_formatsProperly', () => {
    // GIVEN
    const entryWithoutOutcome: UserAuditEntry = {
      ...baseEntry,
      version: null,
      changedFields: null,
      snapshot: {},
    };

    // WHEN
    const withResult = userAuditActionLabel(i18n, baseEntry);
    const withoutResult = userAuditActionLabel(i18n, entryWithoutOutcome);

    // THEN
    expect(typeof withResult).toBe('string');
    expect(withResult.length).toBeGreaterThan(0);
    expect(typeof withoutResult).toBe('string');
    expect(withoutResult.length).toBeGreaterThan(0);
  });

  it('userAuditActionLabel_prefersTheWireActionAndOtherwiseDerivesIt', () => {
    const removed = { ...baseEntry, action: 'REMOVED' as const };
    expect(userAuditActionLabel(i18n, removed)).toBe(
      i18n.t('admin.backoffice.audit.users.actions.removed'),
    );
    expect(userAuditActionLabel(i18n, { ...baseEntry, changedFields: [] })).toBe(
      i18n.t('admin.backoffice.audit.users.actions.unchanged'),
    );
  });

  it('userAuditActorLabel_handlesUser_service_andNoActor', () => {
    // GIVEN
    const naming = {
      names: new Map([[ACTOR_UUID, 'Profesor X']]),
      resolving: false,
    };
    const serviceEntry: UserAuditEntry = {
      ...baseEntry,
      actorUser: null,
      actorService: 'cron-job',
    };
    const anonymousEntry: UserAuditEntry = {
      ...baseEntry,
      actorUser: null,
      actorService: null,
    };

    // WHEN & THEN
    expect(userAuditActorLabel(i18n, baseEntry, naming)).toBe('Profesor X');
    expect(userAuditActorLabel(i18n, serviceEntry, naming)).toBe('Servicio cron-job');
    expect(userAuditActorLabel(i18n, anonymousEntry, naming)).toBe('Desconocido');
  });

  it('toUserAuditExportRow_formatsFlattenedSpreadsheetRecord', () => {
    // GIVEN
    const naming = {
      names: new Map([[ACTOR_UUID, 'Profesor X']]),
      resolving: false,
    };

    // WHEN
    const row = toUserAuditExportRow(i18n, baseEntry, naming, '15/10/2026 12:00');

    // THEN
    expect(row.changedAt).toBe('15/10/2026 12:00');
    expect(row.actor).toBe('Profesor X');
    expect(row.kind).toBe('Invitación de equipo');
    expect(typeof row.subject).toBe('string');
  });
});
