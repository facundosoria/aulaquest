import { ComponentFixture, TestBed } from '@angular/core/testing';
import { By } from '@angular/platform-browser';

import { beforeEach, describe, expect, it } from 'vitest';

import { GenericTable, GenericDropdown } from '@2026-p4-fe/ui';

import en from '../../../../../../../assets/i18n/en.json';
import { provideSystemSettingsTesting } from '../../../../../../core/config/system-settings/system-settings.testing';
import { I18nPort } from '../../../../../../core/i18n';
import { FakeI18nPort, provideSpanishI18n } from '../../../../../../core/i18n/i18n-testing';
import { AuditEntry } from '../../data-access/admin-audit.models';
import { MISSING_VALUE, resourceOf } from '../../data-access/audit-entry.view';
import { AdminAuditTableComponent } from './admin-audit-table.component';

const entry: AuditEntry = {
  eventId: 'evt-1',
  eventType: 'PARAMETER_CHANGED',
  occurredAt: '2026-09-26T15:00:00Z',
  correlationId: 'corr-1',
  actorId: 'usr-admin-1',
  role: 'ADMIN',
  source: 'tema-12-backoffice-service',
  payload: { resource: 'PAR-13' },
};

/** Flattens a nested dictionary into dot-separated keys, e.g. `admin.backoffice.audit.events`. */
function flatten(node: unknown, prefix = ''): Record<string, string> {
  if (typeof node !== 'object' || node === null) return { [prefix]: String(node) };
  return Object.entries(node).reduce<Record<string, string>>(
    (flat, [key, value]) => ({ ...flat, ...flatten(value, prefix ? `${prefix}.${key}` : key) }),
    {},
  );
}

/** Text of every `.cell-title` of the table (the user and the resource), whitespace collapsed. */
function titles(fixture: ComponentFixture<AdminAuditTableComponent>): (string | undefined)[] {
  const element = fixture.nativeElement as HTMLElement;
  return Array.from(element.querySelectorAll('.cell-title'), title =>
    title.textContent?.replace(/\s+/g, ' ').trim(),
  );
}

/** Text of the cells of every body row, whitespace collapsed: one array per row. */
function bodyCells(element: HTMLElement): string[][] {
  return Array.from(element.querySelectorAll('tbody tr'), row =>
    Array.from(
      row.querySelectorAll('td'),
      cell => cell.textContent?.replace(/\s+/g, ' ').trim() ?? '',
    ),
  );
}

/** Text of every `.cell-sub` of the table, whitespace collapsed. */
function subLines(fixture: ComponentFixture<AdminAuditTableComponent>): (string | undefined)[] {
  const element = fixture.nativeElement as HTMLElement;
  return Array.from(element.querySelectorAll('.cell-sub'), sub =>
    sub.textContent?.replace(/\s+/g, ' ').trim(),
  );
}

// Selects the detail through the real kit menu, including its CDK overlay.
function openDetailMenu(
  fixture: ComponentFixture<AdminAuditTableComponent>,
): HTMLButtonElement | null {
  const trigger = (fixture.nativeElement as HTMLElement).querySelector<HTMLButtonElement>(
    'generic-table generic-dropdown button[aria-haspopup="menu"]',
  );
  trigger?.click();
  fixture.detectChanges();
  document.body.querySelector<HTMLButtonElement>('[role="menuitem"]')?.click();
  fixture.detectChanges();
  return trigger;
}

describe('AdminAuditTableComponent', () => {
  let fixture: ComponentFixture<AdminAuditTableComponent>;
  let component: AdminAuditTableComponent;

  beforeEach(async () => {
    await TestBed.configureTestingModule({
      imports: [AdminAuditTableComponent],
      providers: [provideSpanishI18n(), provideSystemSettingsTesting()],
    }).compileComponents();
    fixture = TestBed.createComponent(AdminAuditTableComponent);
    component = fixture.componentInstance;
  });

  it.each(['list', 'cards'])('courseWithoutAuthor_%sView_isNamedAndNeverEmpty', view => {
    fixture.componentRef.setInput('view', view);
    fixture.componentRef.setInput('entries', [
      {
        ...entry,
        eventType: 'COURSE_COHORT_AI_TOGGLED',
        actorId: null,
        actorName: null,
        actorKind: 'SYSTEM',
        entityType: 'COURSE_COHORT',
        entityKey: 'COH-1A2B3C4D',
        summaryLabel: 'Programming IV',
        newValue: { ai_enabled: true },
      },
    ]);
    fixture.detectChanges();
    expect(component.rows()[0]['actor']).toBe('Responsable no identificado');
    expect((fixture.nativeElement as HTMLElement).textContent).toContain(
      'Responsable no identificado',
    );
    expect((fixture.nativeElement as HTMLElement).textContent).toContain('Programming IV');
  });

  it.each(['list', 'cards'])('kindAndReason_%sView_showsBothValues', view => {
    fixture.componentRef.setInput('view', view);
    fixture.componentRef.setInput('entries', [
      { ...entry, entityType: 'GLOBAL_PARAMETER', reason: 'Recorded reason' },
    ]);
    fixture.detectChanges();
    const text = (fixture.nativeElement as HTMLElement).textContent;
    expect(text).toContain('Parámetro global');
    expect(text).toContain('Recorded reason');
  });

  it('kind_unknownResourceType_showsTheRawCode', () => {
    fixture.componentRef.setInput('entries', [{ ...entry, entityType: 'UNKNOWN_RESOURCE' }]);
    fixture.detectChanges();
    expect(component.rows()[0]['kind']).toBe('UNKNOWN_RESOURCE');
  });

  it.each(['list', 'cards'])(
    'actor_historicName_%sView_winsOverTheCurrentNameEvenWhileResolving',
    view => {
      fixture.componentRef.setInput('view', view);
      const actorId = '0b6f6a1e-6d1c-4c52-9a52-6f2f7f4d1c11';
      fixture.componentRef.setInput('entries', [{ ...entry, actorId, actorName: 'Historic name' }]);
      fixture.componentRef.setInput('names', new Map([[actorId, 'Current name']]));
      fixture.componentRef.setInput('resolving', true);
      fixture.detectChanges();
      expect(component.rows()[0]['actor']).toBe('Historic name');
      expect((fixture.nativeElement as HTMLElement).textContent).toContain('Historic name');
    },
  );

  it('actor_blankHistoricName_usesCurrentLookup', () => {
    const actorId = '0b6f6a1e-6d1c-4c52-9a52-6f2f7f4d1c11';
    fixture.componentRef.setInput('entries', [{ ...entry, actorId, actorName: '  ' }]);
    fixture.componentRef.setInput('names', new Map([[actorId, 'Current name']]));
    fixture.detectChanges();
    expect(component.rows()[0]['actor']).toBe('Current name');
  });

  it('actor_systemWithHistoricName_keepsTheSystemLabel', () => {
    fixture.componentRef.setInput('entries', [
      { ...entry, actorId: 'SYSTEM', actorName: 'Historic name' },
    ]);
    fixture.detectChanges();
    expect(component.rows()[0]['actor']).toBe('Sistema');
  });

  it.each([undefined, null, '', '  '])('reason_%s_showsTheMissingValueInTheTable', reason => {
    fixture.componentRef.setInput('entries', [{ ...entry, reason }]);
    fixture.detectChanges();
    expect(component.rows()[0]['reason']).toBe(MISSING_VALUE);
    const element = fixture.nativeElement as HTMLElement;
    expect(element.querySelector('tbody .reason')?.textContent?.trim()).toBe(MISSING_VALUE);
  });

  it.each([undefined, null, '', '  '])('reason_%s_omitsTheReasonLineInCards', reason => {
    fixture.componentRef.setInput('view', 'cards');
    fixture.componentRef.setInput('entries', [{ ...entry, reason }]);
    fixture.detectChanges();
    expect((fixture.nativeElement as HTMLElement).querySelector('.reason')).toBeNull();
  });

  it('reason_present_keepsTheTrimmedReasonLineInCards', () => {
    fixture.componentRef.setInput('view', 'cards');
    fixture.componentRef.setInput('entries', [{ ...entry, reason: '  Recorded reason  ' }]);
    fixture.detectChanges();
    const element = fixture.nativeElement as HTMLElement;
    expect(element.querySelector('.reason')?.textContent?.trim()).toBe('Motivo: Recorded reason');
  });

  it('kindHeader_nativeButton_emitsBothWireSortDirections', () => {
    fixture.componentRef.setInput('entries', [entry]);
    fixture.detectChanges();
    const requested: string[] = [];
    component.sortRequested.subscribe(sort => requested.push(sort));
    const header = Array.from(
      (fixture.nativeElement as HTMLElement).querySelectorAll('thead th'),
    ).find(th => th.textContent?.trim().startsWith('Tipo') && !th.textContent?.includes('evento'));
    const button = header?.querySelector('button');
    expect(button).toBeTruthy();
    button?.focus();
    expect(document.activeElement).toBe(button);
    button?.click();
    fixture.detectChanges();
    button?.click();
    expect(requested).toEqual(['entity_type,asc', 'entity_type,desc']);
  });

  it('rowMenu_usesTheKitGhostSmallIconTrigger', () => {
    fixture.componentRef.setInput('entries', [entry]);
    fixture.detectChanges();
    const menu = fixture.debugElement.query(By.directive(GenericDropdown))
      .componentInstance as GenericDropdown;
    expect(menu.iconOnly()).toBe(true);
    expect(menu.iconOnlyTouchTarget()).toBe(true);
    expect(menu.variant()).toBe('ghost');
    expect(menu.size()).toBe('sm');
    expect(menu.label()).toBe('Acciones: PAR-13');
    expect(menu.items().map(item => item.label)).toEqual(['Ver detalles']);
    expect(
      (fixture.nativeElement as HTMLElement).querySelector(
        'button.tpi-btn-ghost.tpi-btn-sm.tpi-btn-icon',
      ),
    ).not.toBeNull();
  });

  it('rows_entryGiven_holdTheVisibleTextOfEveryCell', () => {
    // GIVEN
    fixture.componentRef.setInput('entries', [entry]);

    // WHEN
    fixture.detectChanges();

    // THEN: the rows hold what the ADMIN reads
    expect(component.rows()).toEqual([
      {
        eventId: 'evt-1',
        // The cell holds the instant, so the table's own sort agrees with the backend's.
        occurredAt: '2026-09-26T15:00:00Z',
        // Fixed audit format (24h, same as the exports) in the SYS-02 zone: 15:00 UTC is 12:00 in Córdoba.
        occurredAtText: '2026-09-26 12:00:00',
        actor: 'usr-admin-1',
        role: 'Administrador',
        action: 'Actualización de parámetro',
        actionCode: 'PARAMETER_CHANGED',
        resource: 'PAR-13',
        resourceKey: '',
        kind: MISSING_VALUE,
        reason: MISSING_VALUE,
        change: '',
        hasChange: false,
      },
    ]);
    expect((fixture.nativeElement as HTMLElement).querySelector('generic-table')).not.toBeNull();
  });

  describe('people are never shown as an id', () => {
    const ACTOR_UUID = '0b6f6a1e-6d1c-4c52-9a52-6f2f7f4d1c11';
    const uuidEntry: AuditEntry = { ...entry, actorId: ACTOR_UUID };

    function text(): string {
      return ((fixture.nativeElement as HTMLElement).textContent ?? '').replace(/\s+/g, ' ');
    }

    it('actor_uuidWithName_showsTheName', () => {
      fixture.componentRef.setInput('entries', [uuidEntry]);
      fixture.componentRef.setInput('names', new Map([[ACTOR_UUID, 'Ana Pérez']]));
      fixture.detectChanges();

      expect(component.rows()[0]['actor']).toBe('Ana Pérez');
      expect(text()).toContain('Ana Pérez');
      expect(text()).not.toContain(ACTOR_UUID);
    });

    it('actor_uuidWithoutName_saysUnnamedInsteadOfTheUuid', () => {
      fixture.componentRef.setInput('entries', [uuidEntry]);
      fixture.detectChanges();

      expect(component.rows()[0]['actor']).toBe('Usuario sin nombre');
      expect(text()).not.toContain(ACTOR_UUID);
    });

    it('actor_uuidWhileNamesAreBeingRead_waitsInsteadOfSayingUnnamed', () => {
      fixture.componentRef.setInput('entries', [uuidEntry]);
      fixture.componentRef.setInput('resolving', true);
      fixture.detectChanges();

      expect(component.rows()[0]['actor']).toBe('…');
    });

    it('resource_uuid_isNamedLikeAnActor', () => {
      const resourceUuid = '22222222-2222-4222-8222-222222222222';
      fixture.componentRef.setInput('entries', [
        { ...entry, payload: { targetKey: resourceUuid } },
      ]);
      fixture.componentRef.setInput('names', new Map([[resourceUuid, 'Beto Gómez']]));
      fixture.detectChanges();

      expect(component.rows()[0]['resource']).toBe('Beto Gómez');
      expect(text()).not.toContain(resourceUuid);
    });
  });

  it('rows_missingOptionalFields_showsPlaceholders', () => {
    // GIVEN
    const minimal: AuditEntry = {
      eventId: 'evt-2',
      eventType: 'LOGIN',
      occurredAt: '2026-09-26T15:00:00Z',
    };
    fixture.componentRef.setInput('entries', [minimal]);

    // WHEN
    fixture.detectChanges();

    // THEN
    const [row] = component.rows();
    expect(row['actor']).toBe(MISSING_VALUE);
    expect(row['role']).toBe('');
    expect(row['resource']).toBe(MISSING_VALUE);
  });

  it('rows_blankRole_isLeftEmptyInsteadOfAPlaceholder', () => {
    // GIVEN
    fixture.componentRef.setInput('entries', [{ ...entry, role: '  ', source: '' }]);

    // WHEN
    fixture.detectChanges();

    // THEN
    const [row] = component.rows();
    expect(row['role']).toBe('');
  });

  it('template_roleNotRecorded_showsNoPlaceholderUnderTheActor', () => {
    // GIVEN the parameter history records no role: every row used to say "—" under its actor
    fixture.componentRef.setInput('entries', [{ ...entry, role: null }]);

    // WHEN
    fixture.detectChanges();

    // THEN
    expect(subLines(fixture)).toEqual([]);
    const cellLine = (fixture.nativeElement as HTMLElement).querySelector('.cell-line');
    expect(cellLine?.querySelector('.cell-sub')).toBeNull();
    expect(cellLine?.textContent?.trim()).toBe('usr-admin-1');
    expect(cellLine?.textContent).not.toContain(MISSING_VALUE);
  });

  it('template_entryWithoutChange_neverShowsTheReportingService', () => {
    // GIVEN every entry comes from the Backoffice: its name tells the ADMIN nothing
    fixture.componentRef.setInput('entries', [entry]);

    // WHEN
    fixture.detectChanges();

    // THEN
    expect('source' in component.rows()[0]).toBe(false);
    expect((fixture.nativeElement as HTMLElement).textContent).not.toContain('Backoffice');
  });

  it('rows_unparseableDate_keepsTheRawValue', () => {
    // GIVEN
    fixture.componentRef.setInput('entries', [{ ...entry, occurredAt: 'not-a-date' }]);

    // WHEN
    fixture.detectChanges();

    // THEN
    expect(component.rows()[0]['occurredAtText']).toBe('not-a-date');
  });

  it('template_knownCodes_showsTheirNamesInsteadOfTheBackendCodes', () => {
    // GIVEN
    fixture.componentRef.setInput('entries', [entry]);

    // WHEN
    fixture.detectChanges();

    // THEN
    const text = (fixture.nativeElement as HTMLElement).textContent ?? '';
    expect(text).toContain('Actualización de parámetro');
    expect(text).not.toContain('PARAMETER_CHANGED');
    expect(titles(fixture)).toEqual(['usr-admin-1', 'PAR-13']);
    expect(subLines(fixture)).toEqual(['Administrador']);
  });

  it('template_serviceRoleAndSystemActor_showsServiceAndSystem', () => {
    // GIVEN
    fixture.componentRef.setInput('entries', [{ ...entry, actorId: 'SYSTEM_ALIGN', role: 'MS' }]);

    // WHEN
    fixture.detectChanges();

    // THEN
    expect(titles(fixture)[0]).toBe('Sistema');
    expect(subLines(fixture)[0]).toBe('Servicio');
  });

  it('template_serviceActorKindAndOverrideReason_translateInTableAndPayload', () => {
    // GIVEN
    fixture.componentRef.setInput('entries', [
      {
        ...entry,
        actorId: 't02-courses',
        actorKind: 'SERVICE',
        role: 'MS',
        reason: 'OVERRIDE_REMOVED',
      },
      {
        ...entry,
        eventId: 'evt-2',
        reason: null,
        payload: { reason: 'Changed from system setting SYS-06' },
      },
    ]);

    // WHEN
    fixture.detectChanges();

    // THEN
    const [first, second] = component.rows();
    expect(first['actor']).toBe('Servicio');
    expect(first['reason']).toBe(
      'Restaurado al valor predeterminado (se quitó el ajuste de la organización)',
    );
    expect(second['reason']).toBe('Cambio desde la configuración del sistema SYS-06');
  });

  it('template_unknownCodes_showsThemAsTheyCame', () => {
    // GIVEN: codes with no name yet must stay apart, not collapse into one "Other …" text
    fixture.componentRef.setInput('entries', [
      { ...entry, eventType: 'PARAMETER_REVERTED', role: 'AUDITOR', source: 'chat-service' },
      { ...entry, eventId: 'evt-3', eventType: 'PARAMETER_ARCHIVED', source: 'quiz-service' },
    ]);

    // WHEN
    fixture.detectChanges();

    // THEN
    const element = fixture.nativeElement as HTMLElement;
    const badges = Array.from(element.querySelectorAll('generic-badge'), badge =>
      badge.textContent?.trim(),
    );
    expect(badges).toEqual(['PARAMETER_REVERTED', 'PARAMETER_ARCHIVED']);
    expect(subLines(fixture)).toEqual(['AUDITOR', 'Administrador']);
  });

  it('columns_spanish_namesEveryHeader', () => {
    // GIVEN / WHEN
    fixture.componentRef.setInput('entries', [entry]);

    // THEN
    expect(component.columns().map(column => column.header)).toEqual([
      'Fecha y hora',
      'Responsable',
      'Tipo de evento',
      'Registro afectado',
      'Cambio',
      'Tipo de recurso',
      'Motivo',
      'Acciones',
    ]);
    expect(component.columns().map(column => column.key)).toEqual([
      'occurredAt',
      'actor',
      'action',
      'resource',
      'change',
      'kind',
      'reason',
      'actions',
    ]);
  });

  it('columns_onlyTheColumnsTheBackendOrders_areSortable', () => {
    // GIVEN / WHEN
    fixture.componentRef.setInput('entries', [entry]);

    // THEN: only columns with a backend order are sortable; the change remains display-only.
    const sortable = component
      .columns()
      .filter(column => column.sortable)
      .map(column => column.key);
    expect(sortable).toEqual(['occurredAt', 'actor', 'action', 'resource', 'kind']);
    expect(component.columns().find(column => column.key === 'change')?.sortable).toBeFalsy();
  });

  it('template_backendSortableColumns_renderSortButtons', () => {
    // GIVEN
    fixture.componentRef.setInput('entries', [entry]);

    // WHEN
    fixture.detectChanges();

    // THEN: date, responsible, event and record headers sort; change and actions do not.
    const headers = Array.from(
      (fixture.nativeElement as HTMLElement).querySelectorAll<HTMLElement>('thead th'),
    );
    const sortableHeaders = headers.filter(th => th.querySelector('button') !== null);
    expect(sortableHeaders.length).toBe(5);
    const expectedHeaders = component.columns().filter(column => column.sortable);
    sortableHeaders.forEach((header, index) => {
      expect(header.textContent).toContain(expectedHeaders[index].header);
    });
  });

  it('cardsView_showsOneCardPerEntryWithItsDetailButton', () => {
    // GIVEN
    const requested: string[] = [];
    component.changeRequested.subscribe((id: string) => requested.push(id));
    fixture.componentRef.setInput('view', 'cards');
    fixture.componentRef.setInput('entries', [entry]);

    // WHEN
    fixture.detectChanges();

    // THEN
    const element = fixture.nativeElement as HTMLElement;
    expect(element.querySelectorAll('li.audit-card').length).toBe(1);
    expect(element.querySelector('generic-table')).toBeNull();
    element.querySelector<HTMLButtonElement>('li.audit-card button')?.click();
    expect(requested).toEqual([entry.eventId]);
  });

  it('sortChange_sortableColumn_asksTheBackendOrderByItsWireField', () => {
    // GIVEN
    fixture.componentRef.setInput('entries', [entry]);
    fixture.detectChanges();
    const requested: string[] = [];
    component.sortRequested.subscribe(sort => requested.push(sort));
    const table = fixture.debugElement.query(By.directive(GenericTable));

    // WHEN
    table.triggerEventHandler('sortChange', { key: 'resourceKey', direction: 'asc' });
    table.triggerEventHandler('sortChange', { key: 'resourceKey', direction: 'desc' });
    table.triggerEventHandler('sortChange', { key: 'occurredAt', direction: 'asc' });
    table.triggerEventHandler('sortChange', { key: 'occurredAt', direction: 'desc' });
    table.triggerEventHandler('sortChange', { key: 'resource', direction: 'asc' });
    table.triggerEventHandler('sortChange', { key: 'resource', direction: 'desc' });
    table.triggerEventHandler('sortChange', { key: 'actor', direction: 'asc' });
    table.triggerEventHandler('sortChange', { key: 'actor', direction: 'desc' });
    table.triggerEventHandler('sortChange', { key: 'action', direction: 'asc' });
    table.triggerEventHandler('sortChange', { key: 'action', direction: 'desc' });
    table.triggerEventHandler('sortChange', { key: 'kind', direction: 'asc' });
    table.triggerEventHandler('sortChange', { key: 'kind', direction: 'desc' });
    table.triggerEventHandler('sortChange', { key: 'change', direction: 'asc' });
    table.triggerEventHandler('sortChange', { key: 'actor_id', direction: 'asc' });
    table.triggerEventHandler('sortChange', { key: 'unknown', direction: 'desc' });

    // THEN: a column the backend cannot order asks nothing
    expect(requested).toEqual([
      'entity_key,asc',
      'entity_key,desc',
      'occurred_at,asc',
      'occurred_at,desc',
      'entity_name,asc',
      'entity_name,desc',
      'actor_name,asc',
      'actor_name,desc',
      'event_type,asc',
      'event_type,desc',
      'entity_type,asc',
      'entity_type,desc',
    ]);
  });

  it('template_anyEntry_leavesTheTraceOutOfTheGrid', () => {
    // GIVEN
    fixture.componentRef.setInput('entries', [entry]);

    // WHEN
    fixture.detectChanges();

    // THEN: the trace is read in the row's detail, not in the grid
    expect(component.columns().map(column => column.key)).not.toContain('trace');
    expect((fixture.nativeElement as HTMLElement).textContent).not.toContain('corr-1');
  });

  it('template_noEntries_showsEmptyState', () => {
    // GIVEN
    fixture.componentRef.setInput('entries', []);

    // WHEN
    fixture.detectChanges();

    // THEN
    const element = fixture.nativeElement as HTMLElement;
    expect(element.querySelector('generic-empty-state')?.textContent).toContain(
      'Sin registros de auditoría',
    );
    expect(element.querySelector('generic-table')).toBeNull();
  });
});

describe('AdminAuditTableComponent before/after (S3-15)', () => {
  let fixture: ComponentFixture<AdminAuditTableComponent>;
  const change: AuditEntry = {
    ...entry,
    entityKey: 'PAR-13',
    summaryLabel: 'Intentos por desafío',
    oldValue: 3,
    newValue: 5,
  };

  const render = (entries: AuditEntry[]): HTMLElement => {
    fixture.componentRef.setInput('entries', entries);
    fixture.detectChanges();
    return fixture.nativeElement as HTMLElement;
  };

  beforeEach(async () => {
    await TestBed.configureTestingModule({
      imports: [AdminAuditTableComponent],
      providers: [provideSpanishI18n(), provideSystemSettingsTesting()],
    }).compileComponents();
    fixture = TestBed.createComponent(AdminAuditTableComponent);
  });

  it('plainChange_showsTheCurrentNameAndBeforeArrowAfter', () => {
    // GIVEN a parameter that went from 3 to 5

    // WHEN
    const element = render([change]);

    // THEN
    const [row] = fixture.componentInstance.rows();
    expect(row['resource']).toBe('Intentos por desafío');
    expect(row['change']).toBe('3 → 5');
    expect(element.querySelector('.change')?.textContent?.trim()).toBe('3 → 5');
  });

  it('record_isSplitIntoNameAndChangeCells', () => {
    // GIVEN an entry with a name, a key and a change of one value
    // WHEN
    const element = render([change]);

    // THEN each one has its own cell, in order, between the event and the action
    const [cells] = bodyCells(element);
    expect(cells.slice(3, 5)).toEqual(['Intentos por desafío', '3 → 5']);
    // AND the name cell holds the name only
    expect(cells[3]).not.toContain('PAR-13');
    expect(cells[3]).not.toContain('→');
  });

  it('record_withALongKey_keepsItWholeInItsDetail', () => {
    // GIVEN a dotted key of an organization parameter
    const dotted: AuditEntry = {
      ...change,
      entityKey: 't01.whitelist.request_expiration_days',
      summaryLabel: 'Días de vencimiento de la solicitud',
      oldValue: 3,
      newValue: 4,
    };

    // WHEN
    const element = render([dotted]);

    // THEN the change cell shows the value transition
    expect(bodyCells(element)[0].slice(3, 5)).toEqual([
      'Días de vencimiento de la solicitud',
      '3 → 4',
    ]);
  });

  it('record_titledByItsKey_hasNoSeparateChange', () => {
    // GIVEN an entry the backend sent with no name: the first cell already is the key
    // WHEN
    const element = render([entry]);

    // THEN the change cell is empty
    expect(bodyCells(element)[0].slice(3, 5)).toEqual(['PAR-13', '']);
  });

  it('record_createdObject_putsTheFieldCountInTheChangeCell', () => {
    // GIVEN a created object of nine fields
    const created: AuditEntry = {
      ...change,
      oldValue: null,
      newValue: Object.fromEntries(Array.from({ length: 9 }, (_, i) => [`field_${i}`, i])),
    };

    // WHEN
    const element = render([created]);

    // THEN
    expect(bodyCells(element)[0].slice(3, 5)).toEqual([
      'Intentos por desafío',
      'Campos del nuevo registro: 9',
    ]);
  });

  it('creation_showsOnlyTheNewValue', () => {
    // GIVEN
    const created: AuditEntry = { ...change, oldValue: null, newValue: 'dd/MM/yyyy' };

    // WHEN
    render([created]);

    // THEN
    expect(fixture.componentInstance.rows()[0]['change']).toBe('Nuevo: dd/MM/yyyy');
  });

  it('definitionCreated_saysNewRecordInsteadOfChangedFields', () => {
    // GIVEN the new_value of PARAMETER_DEFINITION_CREATED (BE #225): nine fields, no before
    const created: AuditEntry = {
      ...change,
      eventType: 'PARAMETER_DEFINITION_CREATED',
      oldValue: null,
      newValue: {
        param_key: 'PAR-25',
        name: 'Intentos por desafío',
        description: null,
        owner_microservice: 'challenges',
        parameter_type: 'GLOBAL',
        value_type: 'INTEGER',
        validation_rules: { min: 1, max: 10 },
        default_value: 3,
        status: 'ACTIVE',
      },
    };

    // WHEN
    const element = render([created]);

    // THEN: nothing existed to change, so the row does not count changed fields
    expect(fixture.componentInstance.rows()[0]['change']).toBe('Campos del nuevo registro: 9');
    expect(element.querySelector('.change')?.textContent?.trim()).toBe(
      'Campos del nuevo registro: 9',
    );
  });

  it('removal_namesTheRemovalInsteadOfAnEmptyArrow', () => {
    // GIVEN a value that was there and is gone
    const removed: AuditEntry = { ...change, oldValue: 3, newValue: null };

    // WHEN
    const element = render([removed]);

    // THEN
    expect(fixture.componentInstance.rows()[0]['change']).toBe('Quitado: 3');
    expect(element.querySelector('.change')?.textContent?.trim()).toBe('Quitado: 3');
  });

  it('objectChange_countsTheFieldsThatChanged', () => {
    // GIVEN
    const objectChange: AuditEntry = {
      ...change,
      oldValue: { initialLives: 3, maxLives: 3 },
      newValue: { initialLives: 3, maxLives: 5 },
    };

    // WHEN
    render([objectChange]);

    // THEN
    expect(fixture.componentInstance.rows()[0]['change']).toBe('Campos que cambiaron: 1');
  });

  it('removedObject_countsItsRemovedFieldsInsteadOfOneChange', () => {
    // GIVEN an object value that was there and is gone
    const removed: AuditEntry = {
      ...change,
      oldValue: { initialLives: 3, maxLives: 5 },
      newValue: null,
    };

    // WHEN
    const element = render([removed]);

    // THEN
    expect(element.querySelector('.change')?.textContent?.trim()).toBe('Campos quitados: 2');
  });

  it('entryTitledByItsName_retainsKeyInRowData', () => {
    // GIVEN an entry with a name (summaryLabel) and a key (entityKey)
    const named: AuditEntry = { ...change };

    // WHEN
    const element = render([named]);

    // THEN: the key is kept in row data for detail view and filters
    expect(fixture.componentInstance.rows()[0]['resourceKey']).toBe('PAR-13');
    const titles = [...element.querySelectorAll('.cell-title')].map(title =>
      title.textContent?.trim(),
    );
    expect(titles).toContain('Intentos por desafío');
  });

  it('entryWithoutAMoment_showsTheMissingValueInsteadOfAnEmptyCell', () => {
    // GIVEN an entry the backend sent without occurred_at
    const undated: AuditEntry = { ...entry, occurredAt: '' };

    // WHEN
    render([undated]);

    // THEN
    expect(fixture.componentInstance.rows()[0]['occurredAtText']).toBe(MISSING_VALUE);
  });

  it('nullFieldPresenceChange_countsOneChangedFieldInEitherDirection', () => {
    // GIVEN a key whose stored null value is added or removed
    const removed: AuditEntry = { ...change, oldValue: { a: null }, newValue: {} };
    const added: AuditEntry = { ...change, eventId: 'evt-2', oldValue: {}, newValue: { a: null } };

    // WHEN
    const element = render([removed, added]);

    // THEN
    expect(fixture.componentInstance.rows().map(row => row['change'])).toEqual([
      'Campos que cambiaron: 1',
      'Campos que cambiaron: 1',
    ]);
    expect([...element.querySelectorAll('.change')].map(cell => cell.textContent?.trim())).toEqual([
      'Campos que cambiaron: 1',
      'Campos que cambiaron: 1',
    ]);
  });

  it('viewChangeButton_click_emitsTheEventIdOfTheEntry', () => {
    // GIVEN
    const requested: string[] = [];
    fixture.componentInstance.changeRequested.subscribe(id => requested.push(id));
    const element = render([change]);

    // WHEN
    const button = openDetailMenu(fixture);

    // THEN
    expect(button).not.toBeNull();
    expect(button?.getAttribute('aria-label')).toBe('Acciones: Intentos por desafío');
    expect(requested).toEqual(['evt-1']);
    expect(element.querySelector('.cell-line button.view-change')).toBeNull();
  });

  it('entryWithoutValues_offersItsDetail', () => {
    // GIVEN an entry of an older backend, without before/after: its trace is still in the detail
    const requested: string[] = [];
    fixture.componentInstance.changeRequested.subscribe(id => requested.push(id));

    // WHEN
    const element = render([entry]);
    const button = openDetailMenu(fixture);

    // THEN
    expect(button).not.toBeNull();
    expect(button?.getAttribute('aria-label')).toBe('Acciones: PAR-13');
    expect(requested).toEqual(['evt-1']);
    expect(element.querySelector('.cell-sub.change')).toBeNull();
  });

  it('actionsColumn_isRightAligned_andContainsTheRowAction', () => {
    // GIVEN / WHEN
    const element = render([change]);

    // THEN
    // Pinned to the end: on a narrow screen the table scrolls and the action stays in reach
    expect(fixture.componentInstance.columns().at(-1)).toEqual({
      key: 'actions',
      header: 'Acciones',
      align: 'right',
      sticky: 'end',
      width: '5rem',
    });
    expect(element.querySelector('generic-dropdown button[aria-haspopup="menu"]')).not.toBeNull();
    expect(element.querySelector('.cell-line button.view-change')).toBeNull();
  });

  it('courseCohortWithoutSummaryLabel_usesSnapshotCourseNameOrUnnamedCourseAndNeverShowsCode', () => {
    fixture.componentRef.setInput('entries', [
      {
        ...entry,
        eventId: 'evt-course-named',
        eventType: 'COURSE_COHORT_ARCHIVED',
        entityType: 'COURSE_COHORT',
        entityKey: 'COH-1A2B3C4D',
        summaryLabel: null,
        newValue: { status: 'ARCHIVED', course_name: 'Matemática Discreta' },
      },
      {
        ...entry,
        eventId: 'evt-course-unnamed',
        eventType: 'COURSE_COHORT_ACTIVATED',
        entityType: 'COURSE_COHORT',
        entityKey: 'COH-99999999',
        summaryLabel: null,
        newValue: { status: 'ACTIVE' },
      },
    ]);
    fixture.detectChanges();

    expect(fixture.componentInstance.rows()[0]['resource']).toBe('Matemática Discreta');
    expect(fixture.componentInstance.rows()[1]['resource']).toBe('Curso sin nombre');
    expect((fixture.nativeElement as HTMLElement).textContent).not.toContain('COH-1A2B3C4D');
    expect((fixture.nativeElement as HTMLElement).textContent).not.toContain('COH-99999999');
  });

  it('courseChangeText_singleSnapshots_showReadableSummaryInsteadOfNewRecordCount', () => {
    fixture.componentRef.setInput('entries', [
      {
        ...entry,
        eventId: 'evt-ai',
        eventType: 'COURSE_COHORT_AI_TOGGLED',
        newValue: { ai_enabled: true },
      },
      {
        ...entry,
        eventId: 'evt-arch',
        eventType: 'COURSE_COHORT_ARCHIVED',
        newValue: { status: 'ARCHIVED' },
      },
      {
        ...entry,
        eventId: 'evt-prof-gestor',
        eventType: 'PROFESSOR_ASSIGNED',
        newValue: {
          professor_id: '11111111-2222-4333-8444-555555555555',
          professor_name: null,
          role: 'GESTOR',
        },
      },
      {
        ...entry,
        eventId: 'evt-prof-named',
        eventType: 'PROFESSOR_UNASSIGNED',
        newValue: {
          professor_name: 'Ana Pérez',
          role: 'PROFESSOR',
        },
      },
    ]);
    fixture.detectChanges();

    const rows = fixture.componentInstance.rows();
    expect(rows[0]['change']).toBe('Inteligencia artificial: Activada');
    expect(rows[1]['change']).toBe('Archivado');
    expect(rows[2]['change']).toBe('Docente desconocido · Gestor');
    expect(rows[3]['change']).toBe('Ana Pérez · Profesor');
  });
});

describe('AdminAuditTableComponent in English', () => {
  it('rowsAndColumns_englishActive_followTheLanguage', async () => {
    // GIVEN
    await TestBed.configureTestingModule({
      imports: [AdminAuditTableComponent],
      providers: [
        { provide: I18nPort, useValue: new FakeI18nPort(flatten(en)) },
        provideSystemSettingsTesting(),
      ],
    }).compileComponents();
    const fixture = TestBed.createComponent(AdminAuditTableComponent);
    fixture.componentRef.setInput('entries', [{ ...entry, role: 'MS', actorId: 'SYSTEM' }]);

    // WHEN
    fixture.detectChanges();

    // THEN
    const component = fixture.componentInstance;
    expect(component.columns().map(column => column.header)).toEqual([
      'Date and time',
      'Responsible',
      'Event type',
      'Affected record',
      'Change',
      'Resource type',
      'Reason',
      'Actions',
    ]);
    const [row] = component.rows();
    expect(row['action']).toBe('Parameter update');
    expect(row['actor']).toBe('System');
    expect(row['role']).toBe('Service');
  });
});

describe('AdminAuditTableComponent with course names input', () => {
  it('courseCohortWithoutSummaryLabelOrWithSyntheticKey_prefersCourseNamesOverSnapshotOrFallback', async () => {
    const names = new Map([['cohort-42', 'Análisis Matemático I']]);
    await TestBed.configureTestingModule({
      imports: [AdminAuditTableComponent],
      providers: [provideSpanishI18n(), provideSystemSettingsTesting()],
    }).compileComponents();
    const fixture = TestBed.createComponent(AdminAuditTableComponent);
    const baseCohort: AuditEntry = {
      ...entry,
      eventId: 'evt-catalog',
      eventType: 'COURSE_COHORT_AI_TOGGLED',
      entityType: 'COURSE_COHORT',
      entityKey: 'COH-1A2B3C4D',
      courseId: 'cohort-42',
      summaryLabel: null,
      newValue: { ai_enabled: false },
    };
    fixture.componentRef.setInput('courseNames', names);
    fixture.componentRef.setInput('entries', [
      baseCohort,
      { ...baseCohort, eventId: 'evt-synthetic', summaryLabel: 'COH-1A2B3C4D' },
      {
        ...baseCohort,
        eventId: 'evt-snapshot',
        courseId: 'cohort-missing',
        summaryLabel: 'COH-1A2B3C4D',
        newValue: { ai_enabled: false, course_name: 'Física II' },
      },
      {
        ...baseCohort,
        eventId: 'evt-unnamed',
        courseId: 'cohort-missing',
        summaryLabel: 'COH-1A2B3C4D',
      },
    ]);
    fixture.detectChanges();

    expect(fixture.componentInstance.rows().map(row => row['resource'])).toEqual([
      'Análisis Matemático I',
      'Análisis Matemático I',
      'Física II',
      'Curso sin nombre',
    ]);
    expect((fixture.nativeElement as HTMLElement).textContent).not.toContain('COH-1A2B3C4D');
  });
});

describe('resourceOf', () => {
  it('resourceOf_entityKey_winsOverThePayload', () => {
    // GIVEN / WHEN / THEN
    expect(resourceOf({ ...entry, entityKey: 'PAR-12', payload: { resource: 'other' } })).toBe(
      'PAR-12',
    );
  });

  it('resourceOf_snakeCasePayloadKeys_areReadAsStored', () => {
    // GIVEN / WHEN / THEN
    expect(resourceOf({ ...entry, payload: { param_key: 'PAR-03' } })).toBe('PAR-03');
    expect(resourceOf({ ...entry, payload: { target_key: 'cred-7' } })).toBe('cred-7');
  });

  it('resourceOf_targetKeyOnly_usesTargetKey', () => {
    // GIVEN / WHEN / THEN
    expect(resourceOf({ ...entry, payload: { targetKey: 'cred-42' } })).toBe('cred-42');
  });

  it('resourceOf_blankOrNonTextValues_returnsPlaceholder', () => {
    // GIVEN / WHEN / THEN
    expect(resourceOf({ ...entry, payload: { resource: '  ', targetKey: 7 } })).toBe(MISSING_VALUE);
    expect(resourceOf({ ...entry, payload: null })).toBe(MISSING_VALUE);
  });
});
