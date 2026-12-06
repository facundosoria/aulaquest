import { describe, expect, it } from 'vitest';

import { AuditEntryWire } from './admin-audit.models';
import { UNIDENTIFIED_ENTRY_PREFIX, toAuditEntry, toAuditPage } from './audit-wire';

describe('audit wire mapping (S3-17)', () => {
  it('courseEvent_preservesActorKindAndStoredFacts', () => {
    expect(
      toAuditEntry({
        actor_id: null,
        actor_kind: 'SYSTEM',
        entity_type: 'COURSE_COHORT',
        entity_key: 'COH-1A2B3C4D',
        new_value: { ai_enabled: false },
      }),
    ).toMatchObject({
      actorId: null,
      actorKind: 'SYSTEM',
      entityType: 'COURSE_COHORT',
      entityKey: 'COH-1A2B3C4D',
      newValue: { ai_enabled: false },
    });
    expect(toAuditEntry({}).actorKind).toBeNull();
  });
  it('toAuditEntry_newNullableFields_preservesExplicitNullsAndEmptyTexts', () => {
    expect(
      toAuditEntry({ reason: null, actor_kind: null, actor_name: null, course_id: null }),
    ).toMatchObject({
      reason: null,
      actorKind: null,
      actorName: null,
      courseId: null,
    });
    expect(
      toAuditEntry({ reason: '', actor_kind: '', actor_name: '', course_id: '' }),
    ).toMatchObject({
      reason: '',
      actorKind: '',
      actorName: '',
      courseId: '',
    });
  });

  it('toAuditEntry_everyWireField_mapsItToItsFrontName', () => {
    // GIVEN
    const wire: AuditEntryWire = {
      event_id: 'evt-1',
      event_type: 'PARAMETER_CHANGED',
      occurred_at: '2026-10-20T17:30:00Z',
      correlation_id: '00-trace-01',
      actor_id: 'usr-1',
      actor_kind: 'ADMIN',
      actor_name: 'Historical author',
      reason: 'Policy adjustment',
      course_id: 'course-1',
      role: 'ADMIN',
      source: 'backoffice-service',
      payload: { resource: 'PAR-13', reason: 'Ajuste' },
      entity_type: 'GLOBAL_PARAMETER',
      entity_key: 'PAR-13',
      summary_label: 'Intentos por desafío',
      old_value: 3,
      new_value: 5,
    };

    // WHEN
    const entry = toAuditEntry(wire);

    // THEN
    expect(entry).toEqual({
      eventId: 'evt-1',
      eventType: 'PARAMETER_CHANGED',
      occurredAt: '2026-10-20T17:30:00Z',
      correlationId: '00-trace-01',
      actorId: 'usr-1',
      actorKind: 'ADMIN',
      actorName: 'Historical author',
      reason: 'Policy adjustment',
      courseId: 'course-1',
      role: 'ADMIN',
      source: 'backoffice-service',
      payload: { resource: 'PAR-13', reason: 'Ajuste' },
      entityType: 'GLOBAL_PARAMETER',
      entityKey: 'PAR-13',
      summaryLabel: 'Intentos por desafío',
      oldValue: 3,
      newValue: 5,
    });
  });

  it('toAuditEntry_dataKeys_keepsThemAsStored', () => {
    // GIVEN
    const wire: AuditEntryWire = {
      event_id: 'evt-2',
      event_type: 'PARAMETER_CHANGED',
      occurred_at: '2026-10-20T17:30:00Z',
      payload: { param_key: 'PAR-12' },
      old_value: { initialLives: 3, max_lives: 3 },
      new_value: { initialLives: 3, max_lives: 5 },
    };

    // WHEN
    const entry = toAuditEntry(wire);

    // THEN
    expect(entry.payload).toEqual({ param_key: 'PAR-12' });
    expect(entry.oldValue).toEqual({ initialLives: 3, max_lives: 3 });
    expect(entry.newValue).toEqual({ initialLives: 3, max_lives: 5 });
  });

  it('toAuditEntry_backendBeforeS313_readsTheEntityFieldsAsNull', () => {
    // GIVEN
    const wire: AuditEntryWire = {
      event_id: 'evt-3',
      event_type: 'ADMIN_ASSIGNED',
      occurred_at: '2026-10-20T17:30:00Z',
    };

    // WHEN
    const entry = toAuditEntry(wire);

    // THEN
    expect(entry.entityType).toBeNull();
    expect(entry.entityKey).toBeNull();
    expect(entry.summaryLabel).toBeNull();
    expect(entry.oldValue).toBeNull();
    expect(entry.newValue).toBeNull();
    expect(entry.payload).toBeNull();
    expect(entry.reason).toBeNull();
    expect(entry.actorKind).toBeNull();
    expect(entry.actorName).toBeNull();
    expect(entry.courseId).toBeNull();
  });

  it('toAuditEntry_falsyValues_keepsThemInsteadOfReadingThemAsMissing', () => {
    // GIVEN
    const wire: AuditEntryWire = {
      event_id: 'evt-4',
      event_type: 'PARAMETER_CHANGED',
      occurred_at: '2026-10-20T17:30:00Z',
      old_value: false,
      new_value: 0,
    };

    // WHEN
    const entry = toAuditEntry(wire);

    // THEN
    expect(entry.oldValue).toBe(false);
    expect(entry.newValue).toBe(0);
  });

  it('toAuditPage_wirePage_mapsItsItemsTotalAndNextOffset', () => {
    // GIVEN
    const body = {
      items: [{ event_id: 'evt-1', event_type: 'PARAMETER_CHANGED', occurred_at: 'x' }],
      total: 11,
      next_offset: 10,
    };

    // WHEN
    const page = toAuditPage(body);

    // THEN
    expect(page.items?.map(entry => entry.eventId)).toEqual(['evt-1']);
    expect(page.total).toBe(11);
    expect(page.nextOffset).toBe(10);
  });

  it('toAuditPage_bodyThatIsNotAPage_readsAsAnEmptyPage', () => {
    // GIVEN
    const bodies: unknown[] = [null, 'oops', [1, 2], { items: 'nope', total: '3' }];

    // WHEN
    const pages = bodies.map(toAuditPage);

    // THEN
    for (const page of pages) {
      expect(page).toEqual({ items: null, total: null, nextOffset: null, sortApplied: true });
    }
  });

  it('toAuditPage_sortAppliedFalse_preservesTheBackendFallback', () => {
    expect(toAuditPage({ sort_applied: false }).sortApplied).toBe(false);
  });

  it('toAuditPage_missingOrInvalidSortApplied_defaultsToTrueForOlderBackends', () => {
    const bodies = [{}, { sort_applied: true }, { sort_applied: null }, { sort_applied: 'false' }];
    for (const body of bodies) {
      expect(toAuditPage(body).sortApplied).toBe(true);
    }
  });

  it('toAuditPage_itemThatIsNotAnObject_skipsIt', () => {
    // GIVEN
    const body = { items: [null, 'x', { event_id: 'evt-1', event_type: 'T', occurred_at: 'y' }] };

    // WHEN
    const page = toAuditPage(body);

    // THEN
    expect(page.items?.map(entry => entry.eventId)).toEqual(['evt-1']);
  });

  it('toAuditPage_entryWithoutIdTypeOrMoment_isKeptWithARowIdAndEmptyTexts', () => {
    // GIVEN what the backend mapper sends when those columns are null, and an entry with them
    const body = {
      items: [
        {
          event_id: '0d8f3a52-1c1e-4b7a-9f00-2a6f1c9e4b11',
          event_type: 'PARAMETER_CHANGED',
          occurred_at: '2026-10-20T17:30:00Z',
        },
        { event_id: null, event_type: null, occurred_at: null, entity_key: 'PAR-13' },
      ],
    };

    // WHEN
    const page = toAuditPage(body);

    // THEN: an audit trail never drops an entry; it gets an id of its position on the page
    expect(page.items?.[1]).toEqual(
      expect.objectContaining({
        eventId: `${UNIDENTIFIED_ENTRY_PREFIX}1`,
        eventType: '',
        occurredAt: '',
        entityKey: 'PAR-13',
      }),
    );
    expect(page.items?.[0].eventId).toBe('0d8f3a52-1c1e-4b7a-9f00-2a6f1c9e4b11');
  });
});
