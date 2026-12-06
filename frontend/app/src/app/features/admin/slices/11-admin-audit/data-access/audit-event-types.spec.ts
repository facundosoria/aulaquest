import { expect, it } from 'vitest';

import pt from '../../../../../../assets/i18n/pt.json';
import en from '../../../../../../assets/i18n/en.json';
import es from '../../../../../../assets/i18n/es.json';
import {
  ENTITY_TYPES,
  GROUPED_EVENT_CATEGORIES,
  NO_AUTHOR_LABEL_KEY,
  auditActorLabelKey,
  auditSourceLabelKey,
  canonicalEntityTypes,
  entityTypeLabelKey,
  entityTypesForGroup,
  eventGroup,
  eventLabelKey,
  eventTone,
  isSnapshotAuditEvent,
  serviceRoleLabelKey,
} from './audit-event-types';

/** Text of a dotted i18n key in a real dictionary, or undefined when it is missing. */
function textOf(key: string | null, dictionary: object = es): unknown {
  return (key ?? '').split('.').reduce<unknown>((node, part) => {
    return typeof node === 'object' && node !== null
      ? (node as Record<string, unknown>)[part]
      : undefined;
  }, dictionary);
}

describe('audit event types', () => {
  it.each([
    ['COURSE_COHORT_ACTIVATED', 'success'],
    ['COURSE_COHORT_ARCHIVED', 'neutral'],
    ['PROFESSOR_ASSIGNED', 'success'],
    ['PROFESSOR_UNASSIGNED', 'danger'],
    ['COURSE_COHORT_AI_TOGGLED', 'gold'],
  ])('courseEvent_%s_hasItsLabelToneAndGroup', (type, tone) => {
    expect(eventLabelKey(type)).not.toBeNull();
    expect(eventTone(type)).toBe(tone);
    expect(
      GROUPED_EVENT_CATEGORIES.find(g => g.groupKey === 'courses')?.events.map(e => e.value),
    ).toContain(type);
  });
  it('courseSourceAndNoAuthor_haveDistinctLabelsInEveryLanguage', () => {
    for (const [dictionary, noAuthor] of [
      [es, 'Responsable no identificado'],
      [en, 'Responsible not identified'],
      [pt, 'Responsável não identificado'],
    ] as const) {
      expect(textOf(auditActorLabelKey(null, 'SYSTEM'), dictionary)).toBe(noAuthor);
      expect(typeof textOf(auditSourceLabelKey('course-service'), dictionary)).toBe('string');
    }
    expect(textOf(auditSourceLabelKey('course-service'))).toBe('Cursos');
    expect(auditActorLabelKey(null, 'SYSTEM')).toBe(NO_AUTHOR_LABEL_KEY);
    expect(auditActorLabelKey('SYSTEM', 'SYSTEM')).toBe('admin.backoffice.audit.actor.system');
    expect(auditActorLabelKey(null, 'SERVICE')).toBe('admin.backoffice.audit.actor.service');
    expect(auditActorLabelKey(null, 'PERSON')).toBeNull();
    expect(auditActorLabelKey(null, undefined)).toBeNull();
  });
  it('eventLabelKey_knownType_returnsItsKeyAndTone', () => {
    // GIVEN / WHEN / THEN
    expect(textOf(eventLabelKey('PARAMETER_CHANGED'))).toBe('Actualización de parámetro');
    expect(eventTone('PARAMETER_DELETED')).toBe('danger');
  });

  it.each([
    ['LLM_MODEL_CREATED', 'success'],
    ['LLM_MODEL_ACTIVATED', 'success'],
    ['LLM_MODEL_DELETED', 'danger'],
    ['LLM_CREDENTIAL_CREATED', 'success'],
    ['LLM_CREDENTIAL_DELETED', 'danger'],
    ['ALERT_THRESHOLD_CREATED', 'success'],
    ['ALERT_THRESHOLD_UPDATED', 'gold'],
    ['ALERT_THRESHOLD_DELETED', 'danger'],
    ['ALERT_RESOLVED', 'gold'],
    ['ALERT_DELETED', 'danger'],
    ['MANUAL_ALERT_CREATED', 'success'],
    ['MANUAL_ALERT_DELETED', 'danger'],
    ['REPORT_EXPORTED', 'neutral'],
    ['GIT_INTEGRATION_CHANGED', 'gold'],
  ])('eventTone_%s_returnsExpectedTone', (type, tone) => {
    expect(eventTone(type)).toBe(tone);
  });

  it('eventLabelKey_unknownType_returnsNullWithNeutralTone', () => {
    // GIVEN / WHEN / THEN
    expect(eventLabelKey('SOMETHING_NEW')).toBeNull();
    expect(eventTone('SOMETHING_NEW')).toBe('neutral');
  });

  it('eventLabelKey_inheritedObjectName_isTreatedAsUnknown', () => {
    // GIVEN / WHEN / THEN
    expect(eventLabelKey('toString')).toBeNull();
    expect(eventTone('constructor')).toBe('neutral');
  });

  it('groupedCategories_offersOnlyTheEventsTheBackofficeAuditEmits', () => {
    // GIVEN the event types served after phase 2.

    // WHEN
    const names = GROUPED_EVENT_CATEGORIES.map(category => textOf(category.nameKey));
    const types = GROUPED_EVENT_CATEGORIES.flatMap(category => category.events.map(e => e.value));

    // THEN
    expect(names).toEqual([
      'Parámetros',
      'Sistema',
      'Inteligencia artificial',
      'Alertas',
      'Reportes',
      'Integraciones',
      'Cursos',
    ]);
    expect(
      GROUPED_EVENT_CATEGORIES.map(group => ({
        group: group.groupKey,
        types: group.events.map(event => event.value),
      })),
    ).toEqual([
      {
        group: 'parameters',
        types: ['PARAMETER_CHANGED', 'PARAMETER_DEFINITION_CREATED', 'PARAMETER_DELETED'],
      },
      { group: 'system', types: ['SYSTEM_SETTING_CHANGED'] },
      {
        group: 'ai',
        types: [
          'LLM_MODEL_CREATED',
          'LLM_MODEL_ACTIVATED',
          'LLM_MODEL_DELETED',
          'LLM_CREDENTIAL_CREATED',
          'LLM_CREDENTIAL_DELETED',
        ],
      },
      {
        group: 'alerts',
        types: [
          'ALERT_THRESHOLD_CREATED',
          'ALERT_THRESHOLD_UPDATED',
          'ALERT_THRESHOLD_DELETED',
          'ALERT_RESOLVED',
          'ALERT_DELETED',
          'MANUAL_ALERT_CREATED',
          'MANUAL_ALERT_DELETED',
        ],
      },
      { group: 'reports', types: ['REPORT_EXPORTED'] },
      { group: 'integrations', types: ['GIT_INTEGRATION_CHANGED'] },
      {
        group: 'courses',
        types: [
          'COURSE_COHORT_ACTIVATED',
          'COURSE_COHORT_ARCHIVED',
          'PROFESSOR_ASSIGNED',
          'PROFESSOR_UNASSIGNED',
          'COURSE_COHORT_AI_TOGGLED',
        ],
      },
    ]);
    expect(types).toEqual([
      'PARAMETER_CHANGED',
      'PARAMETER_DEFINITION_CREATED',
      'PARAMETER_DELETED',
      'SYSTEM_SETTING_CHANGED',
      'LLM_MODEL_CREATED',
      'LLM_MODEL_ACTIVATED',
      'LLM_MODEL_DELETED',
      'LLM_CREDENTIAL_CREATED',
      'LLM_CREDENTIAL_DELETED',
      'ALERT_THRESHOLD_CREATED',
      'ALERT_THRESHOLD_UPDATED',
      'ALERT_THRESHOLD_DELETED',
      'ALERT_RESOLVED',
      'ALERT_DELETED',
      'MANUAL_ALERT_CREATED',
      'MANUAL_ALERT_DELETED',
      'REPORT_EXPORTED',
      'GIT_INTEGRATION_CHANGED',
      'COURSE_COHORT_ACTIVATED',
      'COURSE_COHORT_ARCHIVED',
      'PROFESSOR_ASSIGNED',
      'PROFESSOR_UNASSIGNED',
      'COURSE_COHORT_AI_TOGGLED',
    ]);
  });

  it('groupedCategories_everyOption_hasANameInAllLanguages', () => {
    // GIVEN
    for (const category of GROUPED_EVENT_CATEGORIES) {
      for (const dictionary of [es, en, pt]) {
        expect(textOf(category.nameKey, dictionary)).toEqual(expect.any(String));
      }
    }
    const options = GROUPED_EVENT_CATEGORIES.flatMap(category => category.events);

    // WHEN / THEN
    expect(options.length).toBe(23);
    for (const option of options) {
      expect(option.labelKey).toBe(eventLabelKey(option.value) ?? '');
      expect(typeof textOf(option.labelKey, es)).toBe('string');
      expect(typeof textOf(option.labelKey, en)).toBe('string');
      expect(typeof textOf(option.labelKey, pt)).toBe('string');
    }
  });
  it('entityTypes_namesEveryServedResourceInAllLanguages', () => {
    expect(ENTITY_TYPES.map(option => option.value)).toEqual([
      'GLOBAL_PARAMETER',
      'PARAMETER_DEFINITION',
      'SYSTEM_SETTING',
      'LLM_MODEL',
      'LLM_CREDENTIAL',
      'ALERT_THRESHOLD',
      'ALERT',
      'MANUAL_ALERT',
      'REPORT_EXPORT',
      'GIT_INTEGRATION',
      'COURSE_COHORT',
    ]);
    for (const option of ENTITY_TYPES) {
      expect(entityTypeLabelKey(option.value)).toBe(option.labelKey);
      for (const dictionary of [es, en, pt]) {
        expect(typeof textOf(option.labelKey, dictionary)).toBe('string');
      }
    }
    expect(entityTypeLabelKey('UNKNOWN_RESOURCE')).toBeNull();
    expect(entityTypeLabelKey('toString')).toBeNull();
  });

  it('eventLabelKey_deadTypes_fallBackToTheirRawCode', () => {
    const deadTypes = [
      'PARAMETER_CONFIRMED',
      'ADMIN_ASSIGNED',
      'ADMIN_REVOKED',
      'ACCESS_APPROVED',
      'ACCESS_REJECTED',
      'EMAIL_ENABLED',
      'EMAIL_REMOVED',
      'CREDENTIAL_CREATED',
      'CREDENTIAL_ENABLED',
      'CREDENTIAL_DISABLED',
      'MODELS_DISCOVERED',
      'DLT_REPLAYED',
    ];
    for (const type of deadTypes) {
      expect(eventLabelKey(type)).toBeNull();
      expect(eventTone(type)).toBe('neutral');
    }
  });
});

describe('audit role, source and actor labels', () => {
  it('serviceRoleLabelKey_serviceRole_isNamedService', () => {
    // GIVEN / WHEN / THEN
    expect(textOf(serviceRoleLabelKey('MS'))).toBe('Servicio');
    expect(textOf(serviceRoleLabelKey(' MS '), en)).toBe('Service');
  });

  it('serviceRoleLabelKey_personOrMissingRole_isNull', () => {
    // GIVEN / WHEN / THEN: a person's role is named by RoleLabelPipe, not here
    expect(serviceRoleLabelKey('ADMIN')).toBeNull();
    expect(serviceRoleLabelKey(null)).toBeNull();
    expect(serviceRoleLabelKey('  ')).toBeNull();
  });

  it('auditSourceLabelKey_backofficeAndUsersServices_areNamed', () => {
    // GIVEN / WHEN / THEN
    expect(textOf(auditSourceLabelKey('backoffice-service'))).toBe('Backoffice');
    expect(textOf(auditSourceLabelKey('tema-12-backoffice-service'))).toBe('Backoffice');
    expect(textOf(auditSourceLabelKey('users-service'))).toBe('Usuarios');
  });

  it('auditSourceLabelKey_unknownOrMissingSource_isNull', () => {
    // GIVEN / WHEN / THEN: the screen then shows the source as it came
    expect(auditSourceLabelKey('chat-service')).toBeNull();
    expect(auditSourceLabelKey('hasOwnProperty')).toBeNull();
    expect(auditSourceLabelKey(undefined)).toBeNull();
  });

  it('auditActorLabelKey_systemAndServiceActors_areNamedAndAccountIsNull', () => {
    // GIVEN / WHEN / THEN
    expect(textOf(auditActorLabelKey('SYSTEM_ALIGN'))).toBe('Sistema');
    expect(textOf(auditActorLabelKey('SYSTEM'), en)).toBe('System');
    expect(textOf(auditActorLabelKey('t02-courses', 'SERVICE'))).toBe('Servicio');
    expect(textOf(auditActorLabelKey('t02-courses', 'SERVICE'), en)).toBe('Service');
    expect(textOf(auditActorLabelKey('t02-courses', 'SERVICE'), pt)).toBe('Serviço');
    expect(auditActorLabelKey('2f1c8a52-0000-4000-8000-000000000001')).toBeNull();
    expect(auditActorLabelKey('2f1c8a52-0000-4000-8000-000000000001', 'PERSON')).toBeNull();
    expect(auditActorLabelKey('SYSTEMATIC_USER')).toBeNull();
    expect(auditActorLabelKey('')).toBeNull();
  });

  it.each([
    [null, ' SYSTEM ', NO_AUTHOR_LABEL_KEY],
    ['   ', ' SYSTEM ', NO_AUTHOR_LABEL_KEY],
    ['SYSTEM', ' SYSTEM ', 'admin.backoffice.audit.actor.system'],
    ['t02-courses', ' SERVICE ', 'admin.backoffice.audit.actor.service'],
    ['person-1', ' PERSON ', null],
  ])('auditActorLabelKey_normalizesWhitespaceForKind_%s_%s', (actorId, kind, expected) => {
    expect(auditActorLabelKey(actorId, kind)).toBe(expected);
  });

  it('entityTypesForGroup_andCanonicalEntityTypes_keepSelectedValidAndOrdered', () => {
    // GIVEN / WHEN
    const allTypes = entityTypesForGroup('all');
    const paramTypes = entityTypesForGroup('parameters');
    const systemTypes = entityTypesForGroup('system');
    const aiTypes = entityTypesForGroup('ai');
    const alertTypes = entityTypesForGroup('alerts');
    const reportTypes = entityTypesForGroup('reports');
    const integrationTypes = entityTypesForGroup('integrations');

    // THEN
    expect(allTypes.length).toBe(ENTITY_TYPES.length);
    expect(paramTypes.length).toBeGreaterThan(0);
    expect(systemTypes.length).toBeGreaterThan(0);
    expect(aiTypes.map(type => type.value)).toEqual(['LLM_MODEL', 'LLM_CREDENTIAL']);
    expect(alertTypes.map(type => type.value)).toEqual([
      'ALERT_THRESHOLD',
      'ALERT',
      'MANUAL_ALERT',
    ]);
    expect(reportTypes.map(type => type.value)).toEqual(['REPORT_EXPORT']);
    expect(integrationTypes.map(type => type.value)).toEqual(['GIT_INTEGRATION']);
    expect(entityTypesForGroup('courses').map(type => type.value)).toEqual(['COURSE_COHORT']);
    expect(entityTypesForGroup('unknown')).toEqual([]);

    const lastTwoReversed = allTypes
      .slice(-2)
      .map(type => type.value)
      .reverse();
    expect(canonicalEntityTypes(lastTwoReversed)).toEqual(
      allTypes.slice(-2).map(type => type.value),
    );
  });

  it('eventGroupAndSnapshotHelpers_classifyCourseSnapshotsCleanly', () => {
    expect(eventGroup('COURSE_COHORT_AI_TOGGLED')).toBe('courses');
    expect(eventGroup('PARAMETER_CHANGED')).toBe('parameters');
    expect(eventGroup('UNKNOWN_EVENT')).toBeNull();

    expect(isSnapshotAuditEvent('COURSE_COHORT_ACTIVATED')).toBe(true);
    expect(isSnapshotAuditEvent('COURSE_COHORT_AI_TOGGLED')).toBe(true);
    expect(isSnapshotAuditEvent('PARAMETER_DEFINITION_CREATED')).toBe(false);
    expect(isSnapshotAuditEvent('UNKNOWN_EVENT')).toBe(false);
  });
});
