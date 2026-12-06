import { ComponentFixture, TestBed } from '@angular/core/testing';
import { beforeEach, describe, expect, it, vi } from 'vitest';

import { I18nPort } from '../../../../../../core/i18n';
import { provideSwitchableI18n } from '../../../../../../core/i18n/i18n-testing';
import { toAuditEntry } from '../../data-access/audit-wire';
import { AuditDiffComponent } from './audit-diff.component';

describe('AuditDiffComponent (S3-15)', () => {
  let fixture: ComponentFixture<AuditDiffComponent>;

  const render = (
    oldValue: unknown,
    newValue: unknown,
    subject = '',
    snapshotOnly = false,
  ): HTMLElement => {
    fixture.componentRef.setInput('oldValue', oldValue);
    fixture.componentRef.setInput('newValue', newValue);
    fixture.componentRef.setInput('subject', subject);
    fixture.componentRef.setInput('snapshotOnly', snapshotOnly);
    fixture.detectChanges();
    return fixture.nativeElement as HTMLElement;
  };

  const headers = (element: HTMLElement): string[] =>
    [...element.querySelectorAll('th')].map(cell => cell.textContent?.trim() ?? '');

  const cells = (element: HTMLElement): string[][] =>
    [...element.querySelectorAll('tbody tr')].map(row =>
      [...row.querySelectorAll('td')].map(
        cell => cell.textContent?.replace(/\s+/g, ' ').trim() ?? '',
      ),
    );

  beforeEach(() => {
    TestBed.configureTestingModule({ providers: [provideSwitchableI18n()] });
    const i18n = TestBed.inject(I18nPort);
    // The switchable fake translates dynamically but inherits an empty dictionary for has().
    vi.spyOn(i18n, 'has').mockImplementation(key => i18n.t(key) !== key);
    fixture = TestBed.createComponent(AuditDiffComponent);
  });

  it.each(['assigned', 'unassigned'])('professor_%s_showsTheNameWithoutTheUuid', action => {
    const fact = {
      professor_id: '11111111-2222-4333-8444-555555555555',
      professor_name: 'Ana Pérez',
      role: 'PROFESSOR',
    };
    const element = action === 'assigned' ? render(null, fact) : render(fact, null);
    expect(element.textContent).toContain('Ana Pérez');
    expect(element.textContent).toContain('Profesor');
    expect(element.textContent).not.toContain(fact.professor_id);
    expect(fixture.componentInstance.rows()).toHaveLength(2);
  });

  it.each(['professor_id', 'professorId', 'professor_name', 'professorName'])(
    '%s_changedUuids_keepBothIdentitiesHidden',
    field => {
      const before = '11111111-2222-4333-8444-555555555555';
      const after = '22222222-2222-4333-8444-555555555555';
      const element = render({ [field]: before }, { [field]: after });
      expect(element.textContent).not.toContain(before);
      expect(element.textContent).not.toContain(after);
      expect(element.textContent).toContain('Cambiado');
      expect(fixture.componentInstance.rows()[0]['before']).toBe('Docente desconocido');
      expect(fixture.componentInstance.rows()[0]['after']).toBe('Docente desconocido');
    },
  );

  it.each([
    ['es', 'Docente desconocido'],
    ['en', 'Unknown teacher'],
    ['pt', 'Docente desconhecido'],
  ] as const)('professor_withoutAName_in_%s_neverShowsTheUuid', async (lang, label) => {
    await TestBed.inject(I18nPort).setLang(lang);
    const id = '11111111-2222-4333-8444-555555555555';
    const element = render(null, { professor_id: id });
    expect(element.textContent).not.toContain(id);
    expect(element.textContent).toContain(label);
  });

  it('courseFacts_translateStatusAndAiInEveryLanguage', async () => {
    for (const [lang, status, ai] of [
      ['es', 'Archivado', 'Desactivada'],
      ['en', 'Archived', 'Disabled'],
      ['pt', 'Arquivado', 'Desativada'],
    ] as const) {
      await TestBed.inject(I18nPort).setLang(lang);
      const element = render(null, { status: 'ARCHIVED', ai_enabled: false });
      expect(element.textContent).toContain(status);
      expect(element.textContent).toContain(ai);
    }
  });

  it('plainChange_namesBothColumnsInTextAndMarksTheChange', () => {
    // GIVEN a parameter that went from 3 to 5 (HU20, scenario 1)

    // WHEN
    const element = render(3, 5, 'Intentos por desafío');

    // THEN
    expect(headers(element)).toEqual(['Antes', 'Después', 'Estado del cambio']);
    expect(cells(element)).toEqual([['3', '5', 'Cambiado']]);
    expect(element.querySelector('caption')?.textContent).toContain('Intentos por desafío');
  });

  it('identifierChange_keepsTheChangedBadgeButDoesNotReviveUuidsWhenLabelsMatch', () => {
    const before = { id: '550e8400-e29b-41d4-a716-446655440000', model_name: 'gpt-x' };
    const after = { id: '550e8400-e29b-41d4-a716-446655440001', model_name: 'gpt-x' };
    const element = render(before, after);
    expect(cells(element)[0]).toEqual(['Identificador', 'gpt-x', 'gpt-x', 'Cambiado']);
    expect(element.textContent).not.toContain(before.id);
    expect(element.textContent).not.toContain(after.id);
  });

  it.each([
    ['es', 'Curso sin nombre'],
    ['en', 'Unnamed course'],
    ['pt', 'Curso sem nome'],
  ] as const)('unnamed course snapshots never expose UUIDs in %s', async (language, label) => {
    const before = { course_id: '550e8400-e29b-41d4-a716-446655440000', indicator: 'FAILURE_RATE' };
    const after = { course_id: '550e8400-e29b-41d4-a716-446655440001', indicator: 'FAILURE_RATE' };
    await TestBed.inject(I18nPort).setLang(language);
    const element = render(before, after);
    expect(cells(element)[0].slice(1, 3)).toEqual([label, label]);
    expect(element.textContent).not.toContain(before.course_id);
    expect(element.textContent).not.toContain(after.course_id);
    expect(fixture.componentInstance.rows()[0]['changed']).toBe(true);
  });

  it.each([
    [false, true, 'No', 'Sí'],
    [true, false, 'Sí', 'No'],
  ])(
    'PARAMETER_CHANGED boolean value %s to %s is intentionally localized',
    (before, after, previousLabel, nextLabel) => {
      const entry = toAuditEntry({
        event_type: 'PARAMETER_CHANGED',
        old_value: { value: before },
        new_value: { value: after },
      });
      const element = render(entry.oldValue, entry.newValue);
      expect(cells(element)[0].slice(1)).toEqual([previousLabel, nextLabel, 'Cambiado']);
    },
  );

  it('update_keepsTheChangeStatusSeparateFromTheStoredValues', () => {
    const element = render({ github_username: null }, { github_username: 'example-user' });
    expect(headers(element)).toEqual(['Campo', 'Antes', 'Después', 'Estado del cambio']);
    expect(cells(element)).toEqual([['Usuario de GitHub', '—', 'example-user', 'Cambiado']]);
    expect(element.querySelectorAll('tbody td')[2].querySelector('generic-badge')).toBeNull();
  });

  it('columnWidths_keepBeforeAndAfterBalancedAndCreationLabelsCloserToValues', () => {
    render({ role: 'STUDENT' }, { role: 'PROFESSOR' });
    expect(fixture.componentInstance.columns().map(column => column.width)).toEqual([
      '28%',
      '24%',
      '24%',
      '24%',
    ]);
    render(null, { role: 'STUDENT' });
    expect(fixture.componentInstance.columns().map(column => column.width)).toEqual(['40%', '60%']);
  });

  it('objectChange_comparesKeyByKeyWithTheReadableNameOfEachKey', () => {
    // GIVEN
    const before = { initialLives: 3, maxLives: 3 };
    const after = { initialLives: 3, maxLives: 5 };

    // WHEN
    const element = render(before, after);

    // THEN
    expect(headers(element)).toEqual(['Campo', 'Antes', 'Después', 'Estado del cambio']);
    expect(cells(element)).toEqual([
      ['Vidas iniciales', '3', '3', 'Sin cambios'],
      ['Vidas máximas', '3', '5', 'Cambiado'],
    ]);
  });

  it('creation_ofAPlainValue_showsOnlyItsInitialValue', () => {
    // GIVEN a parameter created in the catalogue (PARAMETER_DEFINITION_CREATED)

    // WHEN
    const element = render(null, 'dd/MM/yyyy');

    // THEN: nothing existed before, so there is no "Antes" to repeat "nuevo registro" in
    expect(headers(element)).toEqual(['Valor inicial']);
    expect(cells(element)).toEqual([['dd/MM/yyyy']]);
    expect(element.textContent).not.toContain('nuevo registro');
    expect(element.textContent).not.toContain('Antes');
  });

  it('creation_saysItIsANewRecordInAMutedLineAboveTheTable', () => {
    // GIVEN / WHEN
    const element = render(null, { name: 'Intentos' });

    // THEN: one short line, before the table, says what the values are
    const note = element.querySelector('p');
    expect(note?.textContent?.trim()).toBe(
      'Registro nuevo: estos son los valores con los que se creó.',
    );
    expect(note?.compareDocumentPosition(element.querySelector('table') as Node)).toBe(
      Node.DOCUMENT_POSITION_FOLLOWING,
    );
  });

  it('update_hasNoNewRecordLine', () => {
    // GIVEN / WHEN
    const element = render({ a: 1 }, { a: 2 });

    // THEN
    expect(element.querySelector('p')).toBeNull();
    expect(headers(element)).toEqual(['Campo', 'Antes', 'Después', 'Estado del cambio']);
  });

  it('updateAddingAField_saysThatFieldHadNoPreviousValueInMutedText', () => {
    // GIVEN an update where only one of the lines has a previous value
    // WHEN
    const element = render({ a: 1 }, { a: 2, b: 3 });

    // THEN
    expect(cells(element)).toEqual([
      ['a', '1', '2', 'Cambiado'],
      ['b', 'Sin valor previo', '3', 'Agregado'],
    ]);
    // AND only that one is muted
    const muted = element.querySelectorAll('.muted');
    expect(muted.length).toBe(1);
    expect(muted[0].textContent?.trim()).toBe('Sin valor previo');
  });

  it('definitionCreated_listsEveryFieldWithoutMarkingAnyAsChanged', () => {
    // GIVEN the new_value of PARAMETER_DEFINITION_CREATED (BE #225), with an empty description
    const created = {
      param_key: 'PAR-25',
      name: 'Intentos por desafío',
      description: null,
      owner_microservice: 'challenges',
      parameter_type: 'GLOBAL',
      value_type: 'INTEGER',
      validation_rules: { min: 1, max: 10 },
      default_value: 3,
      status: 'ACTIVE',
    };

    // WHEN
    const element = render(null, created, 'Intentos por desafío');

    // THEN each field has one value, with no "Antes" column to repeat "nuevo registro" in
    const lines = cells(element);
    expect(headers(element)).toEqual(['Campo', 'Valor inicial']);
    expect(lines.length).toBe(9);
    expect(lines.every(line => line.length === 2)).toBe(true);
    expect(element.textContent).not.toContain('Cambió');
    expect(element.textContent).not.toContain('nuevo registro');
    // A field the record starts without was never removed
    expect(lines[2]).toEqual(['Descripción', '—']);
  });

  it('removedKey_readsRemovedAfter', () => {
    // GIVEN
    const before = { average: 5, legacy: 1 };
    const after = { average: 5 };

    // WHEN
    const element = render(before, after);

    // THEN
    expect(cells(element)[1]).toEqual(['legacy', '1', '— (quitado)', 'Quitado']);
  });

  it('nullFieldRemoved_marksTheRemovalWithoutConfusingItWithAnEmptyValue', () => {
    // GIVEN a stored null value followed by an absent key

    // WHEN
    const element = render({ a: null }, {});

    // THEN
    expect(cells(element)).toEqual([['a', '—', '— (quitado)', 'Quitado']]);
  });

  it('nullFieldAdded_showsAnEmptyValueWithoutCallingItRemoved', () => {
    // GIVEN an absent key followed by a stored null value

    // WHEN
    const element = render({}, { a: null });

    // THEN
    expect(cells(element)).toEqual([['a', 'Sin valor previo', '—', 'Agregado']]);
  });

  it('removedObject_listsEveryFieldAsRemovedAndChanged', () => {
    // GIVEN an object value that was there and is gone

    // WHEN
    const element = render({ initialLives: 3, maxLives: 5 }, null);

    // THEN
    expect(headers(element)).toEqual(['Campo', 'Antes', 'Después', 'Estado del cambio']);
    expect(cells(element)).toEqual([
      ['Vidas iniciales', '3', '— (quitado)', 'Quitado'],
      ['Vidas máximas', '5', '— (quitado)', 'Quitado'],
    ]);
  });

  it('typeChange_showsTheQuotesThatTellTheValuesApart', () => {
    // GIVEN 3 against "3"

    // WHEN
    const element = render(3, '3');

    // THEN
    expect(cells(element)).toEqual([['3', '"3"', 'Cambiado']]);
  });

  it('objectChange_everyColumnHoldsItsValueInAWrappingSpan', () => {
    // GIVEN a long compact JSON, which has no spaces to break at
    const before = { rules: { min: 1, max: 10, allowed: ['recursion', 'iteration', 'arrays'] } };

    // WHEN
    const element = render(before, { rules: null });

    // THEN: Campo, Antes and Después wrap it, not only Después
    const firstRow = element.querySelector('tbody tr');
    expect(firstRow?.querySelectorAll('td .value').length).toBe(3);
  });

  it('definitionCreated_namesFieldsAndCodesInPlainLanguage', () => {
    // GIVEN the new_value of a dynamic parameter, as the backend stores it
    const created = {
      param_key: 'PAR-30',
      name: 'Largo del apodo',
      owner_microservice: 'T01_USERS',
      parameter_type: 'COURSE',
      value_type: 'STRING',
      validation_rules: { max_length: 20, min_length: 5 },
      default_value: 'x',
      status: 'ACTIVE',
    };

    // WHEN
    const lines = cells(render(null, created));

    // THEN
    expect(lines.map(line => line[0])).toEqual([
      'Clave',
      'Nombre',
      'Área responsable',
      'Alcance',
      'Tipo de dato',
      'Límites permitidos',
      'Valor inicial',
      'Estado',
    ]);
    expect(lines.map(line => line[1])).toEqual([
      'PAR-30',
      'Largo del apodo',
      'Usuarios y Autenticación',
      'Curso',
      'Texto libre',
      'Largo máximo: 20 · Largo mínimo: 5',
      'x',
      'Activo',
    ]);
  });

  it('unknownFieldAndCode_stayAsStoredSoNoDataIsHidden', () => {
    // GIVEN a field and a status the dictionary does not know
    const created = { brand_new_flag: 'WEIRD_CODE', status: 'ON_HOLD' };

    // WHEN
    const lines = cells(render(null, created));

    // THEN
    expect(lines).toEqual([
      ['brand_new_flag', 'WEIRD_CODE'],
      ['Estado', 'ON_HOLD'],
    ]);
  });

  it('reportExportSnapshot_localizesFieldsCodesAndPeriodWithoutHidingFilters', () => {
    const filters = {
      course_ids: ['course-1'],
      status: 'ACTIVE',
      custom: { include_archived: false },
    };
    const period = { from: '2026-01-01', to: '2026-03-31' };
    const element = render(null, {
      export_type: 'ORGANIZATION_SUMMARY',
      format: 'PDF',
      language: 'es',
      filters,
      period,
    });
    expect(cells(element)).toEqual([
      ['Tipo de exportación', 'Resumen de organización'],
      ['Formato', 'PDF'],
      ['Idioma', 'Español'],
      ['Filtros', JSON.stringify(filters)],
      ['Período', 'Desde: 2026-01-01 · Hasta: 2026-03-31'],
    ]);
    expect(element.textContent).not.toContain(JSON.stringify(period));
  });

  it('periodComparison_rendersMissingAndNullBoundariesWithoutRawJson', () => {
    expect(
      cells(
        render({ period: { from: null, to: '2026-03-31' } }, { period: { from: '2026-01-01' } }),
      ),
    ).toEqual([
      ['Período', 'Desde: — · Hasta: 2026-03-31', 'Desde: 2026-01-01 · Hasta: —', 'Cambiado'],
    ]);
    expect(cells(render(null, { period: null }))).toEqual([['Período', '—']]);
  });

  it('periodComparison_doesNotReviveRawJsonWhenMissingAndNullEndpointsReadTheSame', () => {
    expect(cells(render({ period: { from: null, to: null } }, { period: {} }))).toEqual([
      ['Período', 'Desde: — · Hasta: —', 'Desde: — · Hasta: —', 'Cambiado'],
    ]);
  });

  it.each([
    ['en', 'Period', 'From: 2026-01-01 · To: 2026-03-31'],
    ['pt', 'Período', 'De: 2026-01-01 · Até: 2026-03-31'],
  ] as const)('periodBoundaries_useTheActiveDictionaryIn%s', async (language, field, value) => {
    await TestBed.inject(I18nPort).setLang(language);
    expect(cells(render(null, { period: { from: '2026-01-01', to: '2026-03-31' } }))).toEqual([
      [field, value],
    ]);
  });

  it('gitIntegrationSnapshot_localizesFieldsAndBooleansAndPreservesUnknownStatus', () => {
    expect(
      cells(
        render(null, {
          enabled: true,
          status: 'VERIFIED',
          organization: 'example-org',
          installation_linked: true,
        }),
      ),
    ).toEqual([
      ['Habilitado', 'Sí'],
      ['Estado', 'VERIFIED'],
      ['Organización', 'example-org'],
      ['Instalación vinculada', 'Sí'],
    ]);
  });

  it.each([
    [{ min: 3 }, { min: '3' }],
    [{ required_keys: [1] }, { required_keys: ['1'] }],
  ])('keeps different rule types distinguishable after formatting', (before, after) => {
    const lines = cells(render({ validation_rules: before }, { validation_rules: after }));

    expect(lines).toEqual([
      ['Límites permitidos', JSON.stringify(before), JSON.stringify(after), 'Cambiado'],
    ]);
  });

  it('keeps a changed code distinct from a literal equal to its translated label', () => {
    expect(cells(render({ status: 'ACTIVE' }, { status: 'Activo' }))).toEqual([
      ['Estado', 'ACTIVE', 'Activo', 'Cambiado'],
    ]);
  });

  it('updates readable fields, codes and rules when the active language changes', async () => {
    const element = render(null, { owner_microservice: 'T01_USERS', validation_rules: { min: 3 } });
    expect(element.textContent).toContain('Usuarios y Autenticación');

    await TestBed.inject(I18nPort).setLang('en');
    fixture.detectChanges();

    expect(headers(element)).toEqual(['Field', 'Initial value']);
    expect(element.querySelector('p')?.textContent?.trim()).toBe(
      'New record: these are the values it was created with.',
    );
    expect(cells(element)).toEqual([
      ['Responsible area', 'Users and Authentication'],
      ['Allowed limits', 'Minimum: 3'],
    ]);
  });

  it('renamedField_keepsTheStoredNameReachableByKeyboard', async () => {
    // GIVEN a field the dictionary renames and one it does not
    const element = render({ max_lives: 3, other: 1 }, { max_lives: 5, other: 1 });

    // WHEN
    const trigger = element.querySelector<HTMLElement>('generic-tooltip [tabindex="0"]');
    expect(trigger).not.toBeNull();
    expect(element.querySelectorAll('generic-tooltip')).toHaveLength(1);
    expect(element.querySelector('.value[title]')).toBeNull();
    trigger!.focus();
    fixture.detectChanges();
    await fixture.whenStable();
    expect(document.activeElement).toBe(trigger);
    const describedBy = trigger!.getAttribute('aria-describedby');
    expect(describedBy).toBeTruthy();
    expect(document.getElementById(describedBy!)?.textContent).toContain('max_lives');

    trigger!.dispatchEvent(new KeyboardEvent('keydown', { key: 'Escape', bubbles: true }));
    fixture.detectChanges();
    await fixture.whenStable();
    expect(trigger!.getAttribute('aria-describedby')).toBeNull();
  });

  it('withoutSubject_usesTheGenericCaption', () => {
    // GIVEN no name for what changed

    // WHEN
    const element = render(1, 2);

    // THEN
    expect(element.querySelector('caption')?.textContent?.trim()).toBe(
      'Comparación antes y después',
    );
  });

  it('snapshotOnly_singleState_showsSnapshotNoteAndValueHeader', () => {
    const element = render(null, { ai_enabled: true }, 'Programación IV', true);

    expect(fixture.componentInstance.isSnapshot()).toBe(true);
    expect(fixture.componentInstance.isCreation()).toBe(false);
    expect(headers(element)).toEqual(['Campo', 'Valor']);
    expect(element.textContent).toContain(
      'Detalle del evento: valores registrados en el momento del cambio.',
    );
    expect(cells(element)).toEqual([['Inteligencia artificial', 'Activada']]);
  });

  it('professor_assignedWithNullNameAndGestorRole_hidesEmptyNameDuplicateAndShowsTeacherOnce', () => {
    const id = '11111111-2222-4333-8444-555555555555';
    const element = render(null, { professor_id: id, professor_name: null, role: 'GESTOR' });

    expect(element.textContent).not.toContain(id);
    expect(cells(element)).toEqual([
      ['Docente', 'Docente desconocido'],
      ['Rol', 'Gestor'],
    ]);
  });
});
