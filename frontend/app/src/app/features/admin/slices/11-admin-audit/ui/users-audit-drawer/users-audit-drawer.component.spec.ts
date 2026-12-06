import { ComponentFixture, TestBed } from '@angular/core/testing';
import { By } from '@angular/platform-browser';
import { beforeEach, describe, expect, it } from 'vitest';

import { GenericDataList, GenericDrawer } from '@2026-p4-fe/ui';

import { provideSystemSettingsTesting } from '../../../../../../core/config/system-settings/system-settings.testing';
import { provideSpanishI18n } from '../../../../../../core/i18n/i18n-testing';
import { UserAuditEntry } from '../../data-access/users-audit.models';
import { PreviousStateStatus, UsersAuditDrawerComponent } from './users-audit-drawer.component';

const ADMIN = '0b6f6a1e-6d1c-4c52-9a52-6f2f7f4d1c11';
const STUDENT = '22222222-2222-4222-8222-222222222222';

const ROLE_CHANGE: UserAuditEntry = {
  rowId: `USER:${STUDENT}:7`,
  entityType: 'USER',
  entityId: STUDENT,
  version: 7,
  changedAt: '2026-10-27T15:00:00Z',
  actorUser: ADMIN,
  actorService: null,
  snapshot: { first_names: 'Beto', last_names: 'Gómez', role: 'PROFESSOR' },
  current: false,
  changedFields: ['role'],
};

const PREVIOUS: UserAuditEntry = {
  ...ROLE_CHANGE,
  version: 6,
  snapshot: { ...ROLE_CHANGE.snapshot, role: 'STUDENT' },
};

describe('UsersAuditDrawerComponent', () => {
  let fixture: ComponentFixture<UsersAuditDrawerComponent>;

  const render = (
    entry: UserAuditEntry | null,
    status: PreviousStateStatus = 'loaded',
    previous: UserAuditEntry | null = PREVIOUS,
    actor = 'Ana Pérez',
  ): string => {
    fixture.componentRef.setInput('entry', entry);
    fixture.componentRef.setInput('actor', actor);
    fixture.componentRef.setInput('previous', previous);
    fixture.componentRef.setInput('previousStatus', status);
    fixture.componentRef.setInput('names', new Map([[ADMIN, 'Ana Pérez']]));
    fixture.detectChanges();
    return (document.body.querySelector('generic-drawer')?.textContent ?? '').replace(/\s+/g, ' ');
  };

  beforeEach(() => {
    TestBed.configureTestingModule({
      providers: [provideSpanishI18n(), provideSystemSettingsTesting()],
    });
    fixture = TestBed.createComponent(UsersAuditDrawerComponent);
  });

  it('roleChange_saysWhoChangedWhatAndComparesTheRoleByItsName', () => {
    // GIVEN / WHEN
    const text = render(ROLE_CHANGE);

    // THEN
    expect(text).toContain('Ana Pérez actualizó el rol de «Beto Gómez».');
    expect(text).toContain('Responsable');
    expect(text).toContain('Actualización de rol');
    expect(text).toContain('27/10/2026 12:00');
    expect(text).toContain('Rol');
    expect(text).toContain('Alumno');
    expect(text).toContain('Profesor');
    expect(text).not.toContain('PROFESSOR');
    expect(text).not.toContain(STUDENT);
  });

  it('withoutActor_wordsTheSentenceWithoutOne', () => {
    // GIVEN / WHEN
    const text = render(ROLE_CHANGE, 'loaded', PREVIOUS, '');

    // THEN
    expect(text).toContain('Se actualizó el rol de «Beto Gómez».');
    expect(text).toContain('Responsable no identificado');
  });

  it('drawerWidth_matchesTheComparisonShapeWithoutWaitingForPreviousState', () => {
    const drawer = (): GenericDrawer =>
      fixture.debugElement.query(By.directive(GenericDrawer)).componentInstance as GenericDrawer;
    render(ROLE_CHANGE, 'loading', null);
    expect(drawer().size()).toBe('lg');
    render(ROLE_CHANGE);
    expect(drawer().size()).toBe('lg');
    expect(document.body.querySelector('.comparison app-audit-diff')).not.toBeNull();
    const context = fixture.debugElement.query(By.directive(GenericDataList))
      .componentInstance as GenericDataList;
    expect(context.columns()).toBe(3);
    // The columns laid out, which would shrink if an item ever became `wide`.
    expect(context.layoutColumns()).toBe(3);
    render({ ...ROLE_CHANGE, changedFields: null }, 'loaded', null);
    expect(drawer().size()).toBe('md');
  });

  it('eventContext_groupsTheSummaryAndMetadataIntoNamedSections', () => {
    render(ROLE_CHANGE);
    const drawer = document.body.querySelector('generic-drawer');
    expect(drawer?.querySelector('.event-summary generic-card')).not.toBeNull();
    expect(drawer?.querySelector('.event-summary generic-badge')?.textContent).toContain(
      'Actualización de rol',
    );
    expect(drawer?.querySelector('.event-context')?.textContent).toContain(
      'Información del evento',
    );
    expect(drawer?.querySelector('.event-context generic-data-list')).not.toBeNull();
  });

  it('previousStateOnItsWay_saysItIsBeingRead', () => {
    expect(render(ROLE_CHANGE, 'loading', null)).toContain('Leyendo el estado anterior');
  });

  it('previousStateUnreadable_showsNoHalfComparison', () => {
    // GIVEN / WHEN
    const text = render(ROLE_CHANGE, 'failed', null);

    // THEN: an "after" alone would read as a creation
    expect(text).toContain('No se pudo leer el estado anterior');
    expect(document.body.querySelector('app-audit-diff')).toBeNull();
  });

  it('creation_listsTheDataItStartedWithAndNamesThePeopleInIt', () => {
    // GIVEN a whitelist entry added by an ADMIN
    const created: UserAuditEntry = {
      ...ROLE_CHANGE,
      entityType: 'WHITELIST_ENTRY',
      changedFields: null,
      snapshot: { email: 'usuario39@example.com', role: 'STUDENT', added_by: ADMIN, deleted_at: null },
    };

    // WHEN
    const text = render(created, 'loaded', null);

    // THEN
    expect(text).toContain('Ana Pérez creó «usuario39@example.com».');
    expect(text).toContain('Datos con los que se creó');
    expect(text).toContain('Agregado por');
    expect(text).toContain('Alumno');
    expect(text).not.toContain(ADMIN);
    // The table has one value per field: no "Antes" column that would repeat "nuevo registro"
    expect(text).toContain('Registro nuevo: estos son los valores con los que se creó.');
    expect(text).toContain('Valor inicial');
    expect(text).not.toContain('Antes');
    expect(text).not.toContain('nuevo registro');
  });

  it('update_keepsTheBeforeAndAfterColumns', () => {
    // GIVEN / WHEN
    const text = render(ROLE_CHANGE);

    // THEN
    expect(text).toContain('Antes');
    expect(text).toContain('Después');
    expect(text).not.toContain('Valor inicial');
    expect(text).not.toContain('Registro nuevo');
  });

  it('writeWithoutChanges_saysNothingAuditedChanged', () => {
    // GIVEN / WHEN
    const text = render({ ...ROLE_CHANGE, changedFields: [] });

    // THEN
    expect(text).toContain('Esta escritura no cambió ningún dato auditado.');
  });

  it('booleansAndDates_readAsWordsAndLocalTime', () => {
    // GIVEN
    const verified = { ...ROLE_CHANGE, changedFields: ['email_verified', 'password_changed_at'] };
    const before = {
      ...PREVIOUS,
      snapshot: { email_verified: false, password_changed_at: null },
    };
    verified.snapshot = {
      ...verified.snapshot,
      email_verified: true,
      password_changed_at: '2026-10-27T15:00:00Z',
    };

    // WHEN
    const text = render(verified, 'loaded', before);

    // THEN
    expect(text).toContain('Email verificado');
    expect(text).toContain('No');
    expect(text).toContain('Sí');
    expect(text).toContain('27/10/2026 12:00');
  });
});
