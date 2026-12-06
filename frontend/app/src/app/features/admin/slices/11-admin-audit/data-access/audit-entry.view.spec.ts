import { it } from 'vitest';
import { formatDate, registerLocaleData } from '@angular/common';
import localeEsAr from '@angular/common/locales/es-AR';
import { TestBed } from '@angular/core/testing';

import { I18nPort } from '../../../../../core/i18n';
import { provideSpanishI18n } from '../../../../../core/i18n/i18n-testing';
import { AuditEntry } from './admin-audit.models';
import {
  AUDIT_CSV_COLUMNS,
  AUDIT_TIMESTAMP_FORMAT,
  MISSING_VALUE,
  courseCohortDisplayName,
  csvSafe,
  formatAuditTimestamp,
  isUuid,
  meaningfulSummaryLabel,
  personIdsOf,
  personLabel,
  resourceKeyOf,
  resourceNameOf,
  resourceOf,
  toAuditExportRow,
} from './audit-entry.view';

const entry: AuditEntry = {
  eventId: 'evt-1',
  eventType: 'PARAMETER_CHANGED',
  occurredAt: '2026-10-06T15:30:00Z',
  actorId: 'usr-admin-1',
  role: 'ADMIN',
  source: 'backoffice-service',
  correlationId: '00-4bf92f3577b34da6a3ce929d0e0e4736-00f067aa0ba902b7-01',
  payload: { resource: 'PAR-13', version: 3, reason: 'Meeting adjustment' },
};

beforeAll(() => registerLocaleData(localeEsAr, 'es-AR'));

describe('toAuditExportRow', () => {
  it.each([
    'Responsable no identificado',
    'Responsible not identified',
    'Responsável não identificado',
  ])('noAuthor_%s_usesTheProvidedLabelRegardlessOfTheTimestampLocale', label => {
    const row = toAuditExportRow(
      {
        ...entry,
        actorId: null,
        actorName: null,
        actorKind: 'SYSTEM',
        eventType: 'COURSE_COHORT_AI_TOGGLED',
        entityKey: 'COH-1A2B3C4D',
      },
      'en-US',
      { names: new Map(), unnamed: 'Unnamed', noAuthor: label },
    );
    expect(row.actor).toBe(label);
    expect(row.resource).toBe('COH-1A2B3C4D');
  });

  it('noAuthor_withI18nPort_resolvesTranslatedNoAuthorLabel', () => {
    TestBed.configureTestingModule({ providers: [provideSpanishI18n()] });
    const i18n = TestBed.inject(I18nPort);
    const row = toAuditExportRow(
      {
        ...entry,
        actorId: null,
        actorName: null,
        actorKind: 'SYSTEM',
        eventType: 'COURSE_COHORT_AI_TOGGLED',
        entityKey: 'COH-1A2B3C4D',
      },
      'en-US',
      { names: new Map(), unnamed: 'Unnamed' },
      undefined,
      i18n,
    );
    expect(row.actor).toBe('Responsable no identificado');
  });
  it('toAuditExportRow_fullEntry_mapsTheTableColumnsAndThePayload', () => {
    // GIVEN / WHEN
    const row = toAuditExportRow(entry, 'en-US');

    // THEN
    expect(row).toEqual({
      occurredAt: formatDate(entry.occurredAt, AUDIT_TIMESTAMP_FORMAT, 'en-US'),
      actor: 'usr-admin-1',
      role: 'ADMIN',
      action: 'PARAMETER_CHANGED',
      resource: 'PAR-13',
      source: 'backoffice-service',
      reason: 'Meeting adjustment',
      entityType: MISSING_VALUE,
      before: null,
      after: null,
      detail: { resource: 'PAR-13', version: 3, reason: 'Meeting adjustment' },
    });
  });

  it('toAuditExportRow_entryWithBeforeAndAfter_exportsBothValuesAsStored', () => {
    // GIVEN
    const change: AuditEntry = {
      ...entry,
      oldValue: { initialLives: 3, max_lives: 3 },
      newValue: { initialLives: 3, max_lives: 5 },
    };

    // WHEN
    const row = toAuditExportRow(change, 'en-US');

    // THEN
    expect(row.before).toEqual({ initialLives: 3, max_lives: 3 });
    expect(row.after).toEqual({ initialLives: 3, max_lives: 5 });
    expect(AUDIT_CSV_COLUMNS.map(column => column.header)).toContain(
      'admin.backoffice.audit.export.columns.before',
    );
    expect(AUDIT_CSV_COLUMNS.map(column => column.header)).toContain(
      'admin.backoffice.audit.export.columns.after',
    );
  });

  it('toAuditExportRow_minimalEntry_usesPlaceholdersAndNullDetail', () => {
    // GIVEN
    const minimal: AuditEntry = {
      eventId: 'evt-2',
      eventType: 'PARAMETER_CHANGED',
      occurredAt: '2026-10-06T15:30:00Z',
    };

    // WHEN
    const row = toAuditExportRow(minimal, 'en-US');

    // THEN
    expect(row.actor).toBe(MISSING_VALUE);
    expect(row.role).toBe(MISSING_VALUE);
    expect(row.resource).toBe(MISSING_VALUE);
    expect(row.source).toBe(MISSING_VALUE);
    expect(row.detail).toBeNull();
  });
});

const ACTOR_UUID = '0b6f6a1e-6d1c-4c52-9a52-6f2f7f4d1c11';

describe('isUuid', () => {
  it('isUuid_uuidInAnyCase_isTrue', () => {
    expect(isUuid(ACTOR_UUID)).toBe(true);
    expect(isUuid(ACTOR_UUID.toUpperCase())).toBe(true);
  });

  it('isUuid_otherValues_isFalse', () => {
    expect(isUuid('PAR-13')).toBe(false);
    expect(isUuid('usr-admin-1')).toBe(false);
    expect(isUuid(null)).toBe(false);
    expect(isUuid(undefined)).toBe(false);
  });
});

describe('personLabel', () => {
  const names = new Map([[ACTOR_UUID, 'Ana Pérez']]);

  it('personLabel_resolvedUuid_returnsTheName', () => {
    expect(
      personLabel(ACTOR_UUID, names, { unnamed: 'Usuario sin nombre', resolving: false }),
    ).toBe('Ana Pérez');
  });

  it('personLabel_unresolvedUuid_neverReturnsTheUuid', () => {
    const other = '11111111-2222-4333-8444-555555555555';

    expect(personLabel(other, names, { unnamed: 'Usuario sin nombre', resolving: false })).toBe(
      'Usuario sin nombre',
    );
    expect(personLabel(other, names, { unnamed: 'Usuario sin nombre', resolving: true })).toBe('…');
  });

  it('personLabel_blankName_fallsBackInsteadOfShowingAnEmptyCell', () => {
    const blank = new Map([[ACTOR_UUID, '   ']]);

    expect(
      personLabel(ACTOR_UUID, blank, { unnamed: 'Usuario sin nombre', resolving: false }),
    ).toBe('Usuario sin nombre');
  });

  it('personLabel_codeThatIsNotAUuid_isKeptAsItCame', () => {
    expect(
      personLabel('usr-admin-1', names, { unnamed: 'Usuario sin nombre', resolving: false }),
    ).toBe('usr-admin-1');
  });

  it('personLabel_missing_isThePlaceholder', () => {
    expect(personLabel(null, names, { unnamed: 'Usuario sin nombre', resolving: false })).toBe(
      MISSING_VALUE,
    );
  });
});

describe('personIdsOf', () => {
  it('personIdsOf_entries_collectsActorUuidsAndUuidResourcesOnce', () => {
    const entries: AuditEntry[] = [
      { ...entry, actorId: ACTOR_UUID, payload: { resource: 'PAR-13' } },
      {
        ...entry,
        eventId: 'evt-2',
        actorId: ACTOR_UUID,
        payload: { targetKey: '22222222-2222-4222-8222-222222222222' },
      },
      { ...entry, eventId: 'evt-3', actorId: 'usr-admin-1' },
    ];

    expect(personIdsOf(entries)).toEqual([ACTOR_UUID, '22222222-2222-4222-8222-222222222222']);
  });
});

describe('resourceOf', () => {
  it('resourceOf_parameterChange_usesTheParamKey', () => {
    expect(resourceOf({ ...entry, payload: { paramKey: 'PAR-01', newValue: '5' } })).toBe('PAR-01');
  });
});

describe('resourceNameOf', () => {
  it('resourceNameOf_dynamicParameter_usesItsCatalogNameNotItsKey', () => {
    expect(
      resourceNameOf({
        ...entry,
        entityKey: 't08.coin_grants.max_amount',
        summaryLabel: 'Tope de monedas por ajuste',
      }),
    ).toBe('Tope de monedas por ajuste');
  });

  it('resourceNameOf_noLabel_fallsBackToTheKey', () => {
    expect(resourceNameOf({ ...entry, entityKey: 'PAR-01', summaryLabel: '  ' })).toBe('PAR-01');
  });

  it('resourceNameOf_uuidLabel_isSkipped', () => {
    expect(resourceNameOf({ ...entry, entityKey: 'PAR-01', summaryLabel: ACTOR_UUID })).toBe(
      'PAR-01',
    );
  });
});

describe('toAuditExportRow with names', () => {
  it('toAuditExportRow_historicalActorAndReason_prefersStoredNameAndEscapesText', () => {
    const row = toAuditExportRow(
      {
        ...entry,
        actorId: ACTOR_UUID,
        actorName: '=Historical author',
        reason: '+Policy adjustment',
        entityType: 'GLOBAL_PARAMETER',
      },
      'en-US',
      { names: new Map([[ACTOR_UUID, 'Current author']]), unnamed: 'Unnamed' },
    );
    expect(row.actor).toBe("'=Historical author");
    expect(row.reason).toBe("'+Policy adjustment");
    expect(row.entityType).toBe('GLOBAL_PARAMETER');
  });

  it('toAuditExportRow_blankStoredName_usesCurrentNameResolution', () => {
    expect(
      toAuditExportRow({ ...entry, actorId: ACTOR_UUID, actorName: ' ' }, 'en-US', {
        names: new Map([[ACTOR_UUID, 'Current author']]),
        unnamed: 'Unnamed',
      }).actor,
    ).toBe('Current author');
  });

  it('toAuditExportRow_uuidActor_namesThemAndNeverExportsTheId', () => {
    const row = toAuditExportRow({ ...entry, actorId: ACTOR_UUID }, 'en-US', {
      names: new Map([[ACTOR_UUID, 'Ana Pérez']]),
      unnamed: 'Usuario sin nombre',
    });

    expect(row.actor).toBe('Ana Pérez');
    expect(JSON.stringify(row)).not.toContain(ACTOR_UUID);
  });

  it('toAuditExportRow_entry_neverExportsTheTraceNorTheActorId', () => {
    const row = toAuditExportRow(entry, 'en-US');

    expect(Object.keys(row)).not.toContain('trace');
    expect(Object.keys(row)).not.toContain('actorId');
    expect(AUDIT_CSV_COLUMNS.map(column => column.key)).not.toContain('trace');
    expect(AUDIT_CSV_COLUMNS.map(column => column.key)).not.toContain('actorId');
  });

  it('toAuditExportRow_unresolvedUuidActor_isUnnamedInTheActorColumn', () => {
    const row = toAuditExportRow({ ...entry, actorId: ACTOR_UUID }, 'en-US', {
      names: new Map(),
      unnamed: 'Usuario sin nombre',
    });

    expect(row.actor).toBe('Usuario sin nombre');
    expect(JSON.stringify(row)).not.toContain(ACTOR_UUID);
  });
});

describe('formatAuditTimestamp', () => {
  it('formatAuditTimestamp_unparseableValue_returnsItAsIs', () => {
    // GIVEN / WHEN
    const formatted = formatAuditTimestamp('not-a-date', 'en-US');

    // THEN
    expect(formatted).toBe('not-a-date');
  });
});

describe('AUDIT_CSV_COLUMNS', () => {
  it('AUDIT_CSV_COLUMNS_order_matchesTheTableAndEndsWithTheDetail', () => {
    // GIVEN / WHEN
    const headers = AUDIT_CSV_COLUMNS.map(column => column.header);

    // THEN
    expect(headers).toEqual([
      'admin.backoffice.audit.export.columns.occurredAt',
      'admin.backoffice.audit.export.columns.actor',
      'admin.backoffice.audit.export.columns.role',
      'admin.backoffice.audit.export.columns.action',
      'admin.backoffice.audit.export.columns.resource',
      'admin.backoffice.audit.export.columns.source',
      'admin.backoffice.audit.export.columns.entityType',
      'admin.backoffice.audit.export.columns.reason',
      'admin.backoffice.audit.export.columns.before',
      'admin.backoffice.audit.export.columns.after',
      'admin.backoffice.audit.export.columns.detail',
    ]);
  });
});

describe('review of the author (#878)', () => {
  it('formatAuditTimestamp_withTheSys02Zone_showsTheHourOfThatZone', () => {
    // GIVEN 15:30 UTC
    const value = '2026-10-06T15:30:00Z';

    // WHEN
    const cordoba = formatAuditTimestamp(value, 'es-AR', 'America/Argentina/Cordoba');
    const utc = formatAuditTimestamp(value, 'es-AR', 'UTC');

    // THEN: the CSV shows the hour the table shows, whatever the browser zone is
    expect(cordoba).toBe('2026-10-06 12:30:00');
    expect(utc).toBe('2026-10-06 15:30:00');
  });

  it('toAuditExportRow_textThatStartsAFormula_isMadeLiteral', () => {
    // GIVEN texts an ADMIN can type, one of them a spreadsheet formula
    const change: AuditEntry = { ...entry, oldValue: '=HYPERLINK("http://x")', newValue: '-3' };

    // WHEN
    const row = toAuditExportRow(change, 'en-US');

    // THEN: the formula is text in the file; a plain negative number stays a number
    expect(row.before).toBe(`'=HYPERLINK("http://x")`);
    expect(row.after).toBe('-3');
  });

  it('csvSafe_anyValue_onlyChangesTextsThatStartAFormula', () => {
    // GIVEN / WHEN / THEN
    expect(csvSafe('+1 al total')).toBe("'+1 al total");
    expect(csvSafe('@SUM(A1)')).toBe("'@SUM(A1)");
    expect(csvSafe('Intentos')).toBe('Intentos');
    expect(csvSafe('+5')).toBe('+5');
    expect(csvSafe(5)).toBe(5);
    expect(csvSafe(null)).toBeNull();
  });

  it('resourceKeyOf_uuidSummaryLabel_isNotATitleSoTheKeyIsNotRepeated', () => {
    // GIVEN: the backend sent an id where the name belongs
    const byId: AuditEntry = {
      ...entry,
      entityKey: 'PAR-01',
      summaryLabel: '3f2b8c1e-9a4d-4e6f-8b7a-1c2d3e4f5a6b',
    };

    // THEN: the entry is titled by its key, once, never by the id
    expect(resourceNameOf(byId)).toBe('PAR-01');
    expect(resourceKeyOf(byId)).toBe('');
    expect(meaningfulSummaryLabel(byId)).toBe('');
  });

  it('resourceKeyOf_entryTitledByItsName_answersItsKey', () => {
    // GIVEN
    const named: AuditEntry = { ...entry, entityKey: 'PAR-13', summaryLabel: 'Intentos' };

    // WHEN / THEN: the key only when the title is not the key already
    expect(resourceKeyOf(named)).toBe('PAR-13');
    expect(resourceKeyOf({ ...named, summaryLabel: null })).toBe('');
    expect(resourceKeyOf({ ...named, summaryLabel: 'PAR-13' })).toBe('');
    expect(
      resourceKeyOf({
        ...entry,
        entityType: 'COURSE_COHORT',
        entityKey: 'COH-1A2B3C4D',
        summaryLabel: 'coh-1a2b3c4d',
      }),
    ).toBe('');
    expect(
      resourceKeyOf({
        ...entry,
        entityType: 'COURSE_COHORT',
        entityKey: 'COH-1A2B3C4D',
        summaryLabel: 'Programación IV',
      }),
    ).toBe('COH-1A2B3C4D');
  });

  it.each([
    ['  coh-1a2b3c4d  ', 'COH-1A2B3C4D'],
    ['COH-1234ABCD', 'COH-1A2B3C4D'],
    ['  Custom cohort key ', 'custom COHORT KEY'],
  ])('meaningfulSummaryLabel_rejectsSyntheticOrEquivalentKey_%s', (summaryLabel, entityKey) => {
    expect(meaningfulSummaryLabel({ entityType: 'COURSE_COHORT', summaryLabel, entityKey })).toBe(
      '',
    );
  });

  it('courseCohortDisplayName_ignoresSyntheticCohortKeyInSummaryLabel', () => {
    const base: AuditEntry = {
      ...entry,
      eventType: 'COURSE_COHORT_AI_TOGGLED',
      entityType: 'COURSE_COHORT',
      entityKey: 'COH-1A2B3C4D',
      courseId: 'cohort-42',
      summaryLabel: 'COH-1A2B3C4D',
    };
    expect(meaningfulSummaryLabel(base)).toBe('');
    expect(
      meaningfulSummaryLabel({
        ...entry,
        entityType: 'GLOBAL_PARAMETER',
        entityKey: 'PAR-13',
        summaryLabel: 'PAR-13',
      }),
    ).toBe('PAR-13');
    expect(courseCohortDisplayName(base, new Map([['cohort-42', 'Programación IV']]))).toBe(
      'Programación IV',
    );
    expect(
      courseCohortDisplayName({ ...base, newValue: { course_name: 'Bases de Datos' } }, new Map()),
    ).toBe('Bases de Datos');
    expect(
      courseCohortDisplayName(
        { ...base, oldValue: { courseName: 'Sistemas Operativos' } },
        new Map(),
      ),
    ).toBe('Sistemas Operativos');
    expect(courseCohortDisplayName(base, new Map())).toBe('');
    expect(
      courseCohortDisplayName(
        { ...base, summaryLabel: 'Histórico' },
        new Map([['cohort-42', 'Live']]),
      ),
    ).toBe('Histórico');
  });

  it('toAuditExportRow_withI18n_translatesActorRoleEntityTypeReasonAndBlankReason', () => {
    // GIVEN
    TestBed.configureTestingModule({ providers: [provideSpanishI18n()] });
    const i18n = TestBed.inject(I18nPort);

    // WHEN
    const serviceRow = toAuditExportRow(
      {
        ...entry,
        actorId: 't02-courses',
        actorKind: 'SERVICE',
        role: 'MS',
        entityType: 'GLOBAL_PARAMETER',
        reason: 'OVERRIDE_REMOVED',
      },
      'en-US',
      undefined,
      undefined,
      i18n,
    );
    const blankReasonRow = toAuditExportRow(
      {
        ...entry,
        actorId: 'SYSTEM',
        role: 'MS',
        reason: '   ',
        payload: { reason: 'OVERRIDE_REMOVED' },
      },
      'en-US',
      undefined,
      undefined,
      i18n,
    );

    // THEN
    expect(serviceRow.actor).toBe('Servicio');
    expect(serviceRow.role).toBe('Servicio');
    expect(serviceRow.entityType).toBe('Parámetro global');
    expect(serviceRow.reason).toBe(
      'Restaurado al valor predeterminado (se quitó el ajuste de la organización)',
    );
    expect(blankReasonRow.actor).toBe('Sistema');
    expect(blankReasonRow.reason).toBe(MISSING_VALUE);
  });
});
