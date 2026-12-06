import { ComponentFixture, TestBed } from '@angular/core/testing';
import { By } from '@angular/platform-browser';
import { beforeEach, describe, expect, it, vi } from 'vitest';

import { GenericDataList, GenericDrawer } from '@2026-p4-fe/ui';

import { provideSpanishI18n } from '../../../../../../core/i18n/i18n-testing';
import { AuditEntry } from '../../data-access/admin-audit.models';
import { toAuditEntry } from '../../data-access/audit-wire';
import { AuditChangeDrawerComponent } from './audit-change-drawer.component';

const CHANGE: AuditEntry = {
  eventId: 'evt-1',
  eventType: 'PARAMETER_CHANGED',
  occurredAt: '2026-10-20T17:30:00Z',
  payload: { resource: 'PAR-13', reason: 'Ajuste de la cátedra' },
  entityKey: 'PAR-13',
  summaryLabel: 'Intentos por desafío',
  oldValue: 3,
  newValue: 5,
};

describe('AuditChangeDrawerComponent (S3-15)', () => {
  let fixture: ComponentFixture<AuditChangeDrawerComponent>;

  const render = (entry: AuditEntry | null, actor = ''): HTMLElement => {
    fixture.componentRef.setInput('entry', entry);
    fixture.componentRef.setInput('actor', actor);
    fixture.componentRef.setInput('heading', entry?.summaryLabel ?? '');
    fixture.componentRef.setInput('subtitle', 'Cambio de parámetro · 20/10/2026 14:30');
    fixture.componentRef.setInput('when', '20/10/2026 14:30');
    fixture.detectChanges();
    return document.body;
  };

  beforeEach(() => {
    TestBed.configureTestingModule({ providers: [provideSpanishI18n()] });
    fixture = TestBed.createComponent(AuditChangeDrawerComponent);
  });

  it('courseWireWithoutAuthor_drawerUsesNoAuthorRatherThanSystemOrEmptyText', () => {
    const entry = toAuditEntry({
      event_id: 'evt-course-1',
      event_type: 'COURSE_COHORT_AI_TOGGLED',
      occurred_at: '2026-10-20T17:30:00Z',
      source: 'course-service',
      entity_type: 'COURSE_COHORT',
      entity_key: 'COH-1A2B3C4D',
      actor_id: null,
      actor_name: null,
      actor_kind: 'SYSTEM',
      old_value: null,
      new_value: { ai_enabled: true },
    });
    expect(entry.actorKind).toBe('SYSTEM');
    const page = render(entry);
    expect(fixture.componentInstance.displayedActor()).toBe('Responsable no identificado');
    expect(context(page)).toContain('Responsable no identificado');
    expect(page.textContent).toContain('Se actualizó la IA de «Curso sin nombre».');
    expect(page.textContent).toContain(
      'Detalle del evento: valores registrados en el momento del cambio.',
    );
    expect(page.textContent).toContain('Valor');
    expect(page.textContent).toContain('Activada');
  });

  it('courseProfessorAssigned_nullNameAndGestorRole_rendersSingleTeacherRowAndRole', () => {
    const id = '11111111-2222-4333-8444-555555555555';
    const entry = toAuditEntry({
      event_id: 'evt-course-prof-1',
      event_type: 'PROFESSOR_ASSIGNED',
      occurred_at: '2026-10-20T17:30:00Z',
      source: 'course-service',
      entity_type: 'COURSE_COHORT',
      entity_key: 'COH-1A2B3C4D',
      actor_id: null,
      actor_name: null,
      actor_kind: 'SYSTEM',
      old_value: null,
      new_value: {
        professor_id: id,
        professor_name: null,
        role: 'GESTOR',
        course_name: 'Programación IV',
      },
    });
    const page = render(entry);
    expect(page.textContent).toContain('Se asignó un docente a «Programación IV».');
    expect(page.textContent).toContain('Docente desconocido');
    expect(page.textContent).toContain('Gestor');
    expect(page.textContent).not.toContain(id);
    const teacherRows = Array.from(page.querySelectorAll('app-audit-diff tbody tr')).filter(row =>
      row.textContent?.includes('Docente'),
    );
    expect(teacherRows).toHaveLength(1);
  });

  it('withoutEntry_keepsTheDrawerClosed', () => {
    // GIVEN no entry chosen

    // WHEN
    render(null);

    // THEN
    expect(fixture.componentInstance.entry()).toBeNull();
    expect((fixture.nativeElement as HTMLElement).querySelector('app-audit-diff')).toBeNull();
  });

  it('reason_entryValue_winsOverLegacyPayload', () => {
    const page = render({ ...CHANGE, reason: 'Historic reason' });
    expect(context(page)).toContain('Historic reason');
    expect(context(page)).not.toContain('Ajuste de la cátedra');
  });

  it('reason_blankEntryValue_doesNotReviveLegacyPayload', () => {
    const page = render({ ...CHANGE, reason: '  ' });
    expect(context(page)).toContain('Sin motivo registrado');
    expect(context(page)).not.toContain('Ajuste de la cátedra');
  });

  it('reason_missingEntryValue_usesLegacyPayload', () => {
    const page = render({ ...CHANGE, reason: null });
    expect(context(page)).toContain('Ajuste de la cátedra');
  });

  it('withEntry_showsTheComparisonAndTheReason', () => {
    // GIVEN
    const entry = CHANGE;

    // WHEN
    const page = render(entry);

    // THEN
    expect(page.querySelector('app-audit-diff')).not.toBeNull();
    expect(page.textContent).toContain('Intentos por desafío');
    expect(page.textContent).toContain('Motivo');
    expect(page.textContent).toContain('Ajuste de la cátedra');
  });

  it('plainValues_useTheCompactKitDrawerAndAdaptiveMetadata', () => {
    render(CHANGE);
    const drawer = fixture.debugElement.query(By.directive(GenericDrawer))
      .componentInstance as GenericDrawer;
    const context = fixture.debugElement.query(By.directive(GenericDataList))
      .componentInstance as GenericDataList;
    expect(drawer.size()).toBe('md');
    expect(context.columns()).toBe(3);
    expect(context.items().at(-1)?.wide).toBe(true);
    expect(document.body.querySelector('.comparison .title-row')).not.toBeNull();
  });

  it('objectComparison_getsRoomForFourColumnsButCreationStaysCompact', () => {
    const drawer = (): GenericDrawer =>
      fixture.debugElement.query(By.directive(GenericDrawer)).componentInstance as GenericDrawer;
    render({ ...CHANGE, oldValue: { value: 3 }, newValue: { value: 5 } });
    expect(drawer().size()).toBe('lg');
    render({ ...CHANGE, oldValue: null, newValue: { value: 5 } });
    expect(drawer().size()).toBe('md');
  });

  it('eventContext_separatesTheSummaryFromTheEventAndComparisonSections', () => {
    const page = render(CHANGE, 'Ana Pérez');
    expect(page.querySelector('.event-summary generic-card')).not.toBeNull();
    expect(page.querySelector('.event-context')?.textContent).toContain('Información del evento');
    expect(context(page)).toContain('Tipo de evento');
    expect(context(page)).toContain('Fecha y hora');
    expect(context(page)).toContain('20/10/2026 14:30');
    expect(page.querySelector('.title-row')?.textContent).toContain('Qué cambió');
  });

  /** Text of the drawer's summary sentence. */
  const summary = (page: HTMLElement): string | undefined =>
    page.querySelector('.summary')?.textContent?.replace(/\s+/g, ' ').trim();

  /** Label and value of every line of the drawer's context list. */
  const context = (page: HTMLElement): string | undefined =>
    page.querySelector('generic-data-list.context')?.textContent?.replace(/\s+/g, ' ').trim();

  it('plainChange_summarizesWhoChangedWhatFromBeforeToAfter', () => {
    // GIVEN / WHEN
    const page = render(CHANGE, 'Ana Pérez');

    // THEN
    expect(summary(page)).toBe('Ana Pérez actualizó «Intentos por desafío» de 3 a 5.');
  });

  it('modelActivation_rendersHistoricSummaryAndLocalizedDiff', () => {
    const page = render(
      {
        ...CHANGE,
        eventType: 'LLM_MODEL_ACTIVATED',
        actorName: 'Ana Pérez',
        summaryLabel: 'gpt-x v2 (OpenAI)',
        oldValue: { status: 'INACTIVE', max_tokens: 1000 },
        newValue: { status: 'ACTIVE', max_tokens: 2000 },
      },
      'Current actor',
    );
    expect(summary(page)).toBe('Ana Pérez activó el modelo «gpt-x v2 (OpenAI)».');
    expect(page.querySelector('app-audit-diff')?.textContent).toContain('Máximo de tokens');
    expect(page.querySelector('app-audit-diff')?.textContent).toContain('1000');
    expect(page.querySelector('app-audit-diff')?.textContent).toContain('2000');
    expect(page.textContent).not.toContain('Es el nombre actual');
  });

  it('credentialCreation_usesTheAliasInsteadOfItsUuidWithoutDroppingTheRow', () => {
    const id = '550e8400-e29b-41d4-a716-446655440000';
    const page = render({
      ...CHANGE,
      eventType: 'LLM_CREDENTIAL_CREATED',
      summaryLabel: 'Primary key',
      oldValue: null,
      newValue: { credential_id: id, display_name: 'Primary key', credentials_provided: true },
    });
    expect(summary(page)).toBe('Se creó la credencial «Primary key».');
    expect(page.textContent).toContain('Identificador de credencial');
    expect(page.textContent).not.toContain(id);
    expect(page.querySelector('app-audit-diff')?.textContent).toContain('Sí');
  });

  it('creation_summarizesWhoCreatedTheParameter', () => {
    // GIVEN
    const creation: AuditEntry = {
      ...CHANGE,
      eventType: 'PARAMETER_DEFINITION_CREATED',
      oldValue: null,
      newValue: { param_key: 'PAR-30', default_value: 500 },
    };

    // WHEN
    const page = render(creation, 'Ana Pérez');

    // THEN
    expect(summary(page)).toBe('Ana Pérez creó el parámetro «Intentos por desafío».');
  });

  it('objectChange_summarizesWithoutRepeatingTheComparison', () => {
    // GIVEN
    const change: AuditEntry = {
      ...CHANGE,
      oldValue: { initial_lives: 3, max_lives: 3 },
      newValue: { initial_lives: 5, max_lives: 3 },
    };

    // WHEN
    const page = render(change, 'Ana Pérez');

    // THEN
    expect(summary(page)).toBe('Ana Pérez actualizó «Intentos por desafío».');
  });

  it('changeWithoutActor_summarizesWithoutNamingAnyone', () => {
    // GIVEN / WHEN
    const page = render(CHANGE, '');

    // THEN
    expect(summary(page)).toBe('«Intentos por desafío» se actualizó de 3 a 5.');
  });

  it('context_listsWhoActedAndTheReason', () => {
    // GIVEN / WHEN
    const page = render(CHANGE, 'Ana Pérez');

    // THEN
    expect(context(page)).toContain('Responsable');
    expect(context(page)).toContain('Ana Pérez');
    expect(context(page)).toContain('Motivo');
    expect(context(page)).toContain('Ajuste de la cátedra');
  });

  it('context_withoutActorOrReason_saysNeitherWasRecorded', () => {
    // GIVEN an omitted reason is stored as an empty text
    const page = render({ ...CHANGE, payload: { resource: 'PAR-13', reason: '' } }, '');

    // THEN
    expect(context(page)).toContain('Responsable no identificado');
    expect(context(page)).toContain('Sin motivo registrado');
  });

  it('withEntry_explainsBeforeAndAfterBesideItsHeadingNotInsideIt', () => {
    // GIVEN / WHEN
    const page = render(CHANGE);

    // THEN: one help, named after its topic, and outside every heading
    const triggers = Array.from(
      page.querySelectorAll<HTMLButtonElement>('app-help-hint button[aria-haspopup]'),
    );
    expect(triggers).toHaveLength(1);
    expect(triggers.map(button => button.getAttribute('aria-label'))).toEqual([
      'Ayuda: Antes y después',
    ]);
    expect(triggers[0].closest('h1, h2, h3, h4, [role="heading"]')).toBeNull();

    // AND the heading it explains is a level 3, under the drawer title
    const heading = page.querySelector('.title-row generic-title [role="heading"]');
    expect(heading?.getAttribute('aria-level')).toBe('3');
    expect(heading?.textContent?.trim()).toBe('Qué cambió');
  });

  it('creationEntry_explainsBeforeAndAfterToo', () => {
    // GIVEN a parameter created from the catalog: no previous value
    const creation: AuditEntry = {
      ...CHANGE,
      eventType: 'PARAMETER_DEFINITION_CREATED',
      oldValue: null,
      newValue: { param_key: 't10.unit.characters_limit', default_value: 500 },
    };

    // WHEN
    const page = render(creation);

    // THEN
    const triggers = page.querySelectorAll('app-help-hint button[aria-haspopup]');
    expect(triggers).toHaveLength(1);
    // A creation lists the initial values: no "Antes" column repeating "nuevo registro"
    expect(page.textContent).toContain('Registro nuevo');
    expect(page.textContent).toContain('Valor inicial');
    expect(page.textContent).not.toContain('nuevo registro');
  });

  it('helpOpen_escape_closesOnlyTheHelpAndGivesTheFocusBackToItsButton', async () => {
    // GIVEN the help open inside the drawer
    const closed = vi.fn();
    fixture.componentInstance.closed.subscribe(closed);
    const page = render(CHANGE);
    const trigger = page.querySelector<HTMLButtonElement>('app-help-hint button[aria-haspopup]');
    trigger?.click();
    fixture.detectChanges();
    await fixture.whenStable();
    const help = (): HTMLElement | null =>
      document.querySelector<HTMLElement>('[role="dialog"][aria-label="Antes y después"]');
    expect(help()).not.toBeNull();

    // WHEN
    help()?.dispatchEvent(new KeyboardEvent('keydown', { key: 'Escape', bubbles: true }));
    fixture.detectChanges();
    await fixture.whenStable();
    fixture.detectChanges();

    // THEN the help closes, the drawer stays open and the focus is back on the 'i'
    expect(help()).toBeNull();
    expect(closed).not.toHaveBeenCalled();
    expect(page.querySelector('app-audit-diff')).not.toBeNull();
    expect(document.activeElement).toBe(trigger);
  });

  it('entryWithoutValues_saysItCarriesNoDetail', () => {
    // GIVEN an entry from a backend that predates the before/after (BE #215)
    const entry: AuditEntry = { ...CHANGE, oldValue: null, newValue: null, payload: null };

    // WHEN
    const page = render(entry);

    // THEN
    expect(page.querySelector('app-audit-diff')).toBeNull();
    expect(page.textContent).toContain('Esta entrada no trae el detalle del cambio.');
    expect(page.querySelector('app-help-hint')).toBeNull();
  });

  it('entryWithTrace_neverShowsTheTraceToTheAdmin', () => {
    // GIVEN a trace id is an implementation detail: it answers none of the ADMIN's questions
    const trace = '00-4bf92f3577b34da6a3ce929d0e0e4736-00f067aa0ba902b7-01';

    // WHEN
    const page = render({ ...CHANGE, correlationId: trace });

    // THEN
    expect(page.textContent).not.toContain(trace);
    expect(page.textContent).not.toContain('Datos técnicos');
    expect(page.querySelector('.trace-id')).toBeNull();
  });

  it('historicActorName_explainsItIsTheNameAtThatTime', () => {
    const page = render({ ...CHANGE, actorName: 'Historic name' }, 'Current name');
    expect(context(page)).toContain('Historic name');
    expect(page.querySelector('.name-note')?.textContent).toContain(
      'Nombre del responsable al momento del evento.',
    );
    expect(page.textContent).not.toContain('Es el nombre actual');
  });

  it('currentActorName_doesNotClaimItIsHistoric', () => {
    const page = render(CHANGE, 'Current name');
    expect(page.querySelector('.name-note')).toBeNull();
  });

  it('backendEnglishReason_andServiceActorKind_areShownTranslated', () => {
    // GIVEN a creation whose reason the backend wrote in English and a service actor
    const creation: AuditEntry = {
      ...CHANGE,
      actorId: 't02-courses',
      actorKind: 'SERVICE',
      eventType: 'PARAMETER_DEFINITION_CREATED',
      oldValue: null,
      newValue: { param_key: 'PAR-30' },
      payload: { reason: 'Initial dynamic parameter definition creation' },
    };

    // WHEN
    const page = render(creation);

    // THEN
    expect(context(page)).toContain('Servicio');
    expect(page.textContent).toContain('Alta inicial del parámetro dinámico');
    expect(page.textContent).not.toContain('Initial dynamic parameter definition creation');
  });

  it('closingTheDrawer_emitsClosed', () => {
    // GIVEN
    const closed = vi.fn();
    fixture.componentInstance.closed.subscribe(closed);
    render(CHANGE);

    // WHEN
    const close = document.body.querySelector<HTMLButtonElement>(
      'generic-drawer button[aria-label="Cerrar"]',
    );
    close?.click();
    fixture.detectChanges();

    // THEN
    expect(close).not.toBeNull();
    expect(closed).toHaveBeenCalledTimes(1);
  });
});
