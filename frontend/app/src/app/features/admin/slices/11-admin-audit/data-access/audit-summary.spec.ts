import { TestBed } from '@angular/core/testing';
import { beforeEach, describe, expect, it } from 'vitest';
import { I18nPort } from '../../../../../core/i18n';
import {
  englishI18n,
  portugueseI18n,
  provideSpanishI18n,
} from '../../../../../core/i18n/i18n-testing';
import { AuditEntry } from './admin-audit.models';
import { auditSummary, auditSummaryIcon } from './audit-summary';

const ENTRY: AuditEntry = {
  eventId: 'event',
  eventType: '',
  occurredAt: '',
  summaryLabel: 'Historic label',
};
const CASES = [
  ['PARAMETER_DELETED', 'eliminó el parámetro', 'Se eliminó el parámetro', 'trash'],
  ['SYSTEM_SETTING_CHANGED', 'actualizó la configuración', 'Se actualizó la configuración', 'edit'],
  ['LLM_MODEL_CREATED', 'creó el modelo', 'Se creó el modelo', 'plus'],
  ['LLM_MODEL_ACTIVATED', 'activó el modelo', 'Se activó el modelo', 'edit'],
  ['LLM_MODEL_DELETED', 'eliminó el modelo', 'Se eliminó el modelo', 'trash'],
  ['LLM_CREDENTIAL_CREATED', 'creó la credencial', 'Se creó la credencial', 'plus'],
  ['LLM_CREDENTIAL_DELETED', 'deshabilitó la credencial', 'Se deshabilitó la credencial', 'trash'],
  ['ALERT_THRESHOLD_CREATED', 'creó el umbral', 'Se creó el umbral', 'plus'],
  ['ALERT_THRESHOLD_UPDATED', 'actualizó el umbral', 'Se actualizó el umbral', 'edit'],
  ['ALERT_THRESHOLD_DELETED', 'eliminó el umbral', 'Se eliminó el umbral', 'trash'],
  ['ALERT_RESOLVED', 'resolvió la alerta', 'Se resolvió la alerta', 'bell'],
  ['ALERT_DELETED', 'eliminó la alerta', 'Se eliminó la alerta', 'trash'],
  ['MANUAL_ALERT_CREATED', 'creó la alerta manual', 'Se creó la alerta manual', 'bell'],
  ['MANUAL_ALERT_DELETED', 'eliminó la alerta manual', 'Se eliminó la alerta manual', 'trash'],
  ['REPORT_EXPORTED', 'exportó', 'Se exportó', 'arrow-down'],
  [
    'GIT_INTEGRATION_CHANGED',
    'actualizó la integración de Git de',
    'Se actualizó la integración de Git de',
    'github',
  ],
];

describe('audit summary', () => {
  let i18n: I18nPort;
  beforeEach(() => {
    TestBed.configureTestingModule({ providers: [provideSpanishI18n()] });
    i18n = TestBed.inject(I18nPort);
  });
  it.each(CASES)('summarizes %s with and without an actor', (eventType, verb, passive, icon) => {
    const entry = { ...ENTRY, eventType };
    expect(
      auditSummary(i18n, { ...entry, actorName: 'Ana Pérez' }, 'Current label', 'Current actor'),
    ).toBe('Ana Pérez ' + verb + ' «Historic label».');
    expect(auditSummary(i18n, entry, 'Current label')).toBe(passive + ' «Historic label».');
    expect(auditSummaryIcon(eventType)).toBe(icon);
  });
  it('uses localized report type and format', () => {
    expect(
      auditSummary(i18n, {
        ...ENTRY,
        eventType: 'REPORT_EXPORTED',
        summaryLabel: 'ORGANIZATION_SUMMARY',
        newValue: { export_type: 'ORGANIZATION_SUMMARY', format: 'pdf' },
      }),
    ).toBe('Se exportó «Resumen de organización» en PDF.');
  });
  it('renders report summaries in English and Portuguese with no unresolved placeholders', () => {
    const entry = {
      ...ENTRY,
      eventType: 'REPORT_EXPORTED',
      summaryLabel: 'ORGANIZATION_SUMMARY',
      newValue: { format: 'PDF' },
    };
    expect(auditSummary(englishI18n(), entry)).toBe('“Organization summary” was exported in PDF.');
    expect(auditSummary(portugueseI18n(), entry)).toBe(
      'Foi exportado «Resumo da organização» em PDF.',
    );
  });

  it('keeps platform and service actors localized and names missing resources without identifiers', () => {
    expect(
      auditSummary(i18n, {
        ...ENTRY,
        eventType: 'LLM_MODEL_CREATED',
        actorId: 'SYSTEM',
        actorName: 'Not a person',
      }),
    ).not.toContain('Not a person');
    expect(
      auditSummary(i18n, {
        ...ENTRY,
        eventType: 'LLM_MODEL_CREATED',
        actorId: 't02-courses',
        actorKind: 'SERVICE',
        actorName: 'Not a person',
      }),
    ).toBe('Servicio creó el modelo «Historic label».');
    expect(
      auditSummary(englishI18n(), {
        ...ENTRY,
        eventType: 'LLM_MODEL_CREATED',
        actorId: 't02-courses',
        actorKind: 'SERVICE',
        actorName: null,
      }),
    ).toBe('Service created the model “Historic label”.');
    expect(
      auditSummary(i18n, { ...ENTRY, eventType: 'LLM_CREDENTIAL_DELETED', summaryLabel: null }),
    ).toBe('Se deshabilitó la credencial «recurso sin nombre».');
  });
  it('localizes indicator labels and never replaces historic labels with current names', () => {
    expect(
      auditSummary(
        i18n,
        { ...ENTRY, eventType: 'ALERT_RESOLVED', summaryLabel: 'FAILURE_RATE' },
        'Current',
      ),
    ).toBe('Se resolvió la alerta «Tasa de fallos».');
  });
  it('falls back to snapshot names and never uses a UUID as a subject or actor', () => {
    const id = '550e8400-e29b-41d4-a716-446655440000';
    expect(
      auditSummary(
        i18n,
        {
          ...ENTRY,
          eventType: 'LLM_MODEL_DELETED',
          summaryLabel: null,
          entityKey: id,
          oldValue: { id, model_name: 'gpt-x' },
        },
        id,
        id,
      ),
    ).toBe('Se eliminó el modelo «gpt-x».');
  });
  it('uses the generic sentence for unknown types without adopting users audit event names', () => {
    for (const eventType of ['FUTURE_EVENT', 'CREDENTIAL_CREATED', 'constructor']) {
      expect(auditSummary(i18n, { ...ENTRY, eventType }, '', 'Ana')).toBe(
        'Ana registró una acción sobre «Historic label».',
      );
      expect(auditSummary(i18n, { ...ENTRY, eventType })).toBe(
        'Se registró una acción sobre «Historic label».',
      );
    }
  });

  it.each([
    ['COURSE_COHORT_ACTIVATED', 'activó la comisión', 'Se activó la comisión', 'check'],
    ['COURSE_COHORT_ARCHIVED', 'archivó la comisión', 'Se archivó la comisión', 'folder'],
    ['PROFESSOR_ASSIGNED', 'asignó un docente a', 'Se asignó un docente a', 'users'],
    ['PROFESSOR_UNASSIGNED', 'desasignó un docente de', 'Se desasignó un docente de', 'minus'],
    ['COURSE_COHORT_AI_TOGGLED', 'actualizó la IA de', 'Se actualizó la IA de', 'bot'],
  ])(
    'course event %s uses passive fallback when actor is unattributed',
    (type, verb, passive, icon) => {
      const base = {
        ...ENTRY,
        eventType: type,
        entityType: 'COURSE_COHORT',
        entityKey: 'COH-1A2B3C4D',
        summaryLabel: 'Programación IV',
      };
      expect(auditSummary(i18n, { ...base, actorName: 'Ana Pérez' })).toBe(
        `Ana Pérez ${verb} «Programación IV».`,
      );
      expect(
        auditSummary(
          i18n,
          { ...base, actorId: null, actorName: null, actorKind: 'SYSTEM' },
          '',
          'Current actor',
        ),
      ).toBe(`${passive} «Programación IV».`);
      expect(auditSummaryIcon(type)).toBe(icon);
    },
  );

  it('course cohort without summaryLabel falls back to course_name, heading, or unnamedCourse, never entityKey', () => {
    const base = {
      ...ENTRY,
      eventType: 'COURSE_COHORT_AI_TOGGLED',
      entityType: 'COURSE_COHORT',
      entityKey: 'COH-1A2B3C4D',
      summaryLabel: null,
      actorId: null,
      actorName: null,
      actorKind: 'SYSTEM' as const,
    };
    expect(auditSummary(i18n, { ...base, newValue: { course_name: 'Sistemas' } })).toBe(
      'Se actualizó la IA de «Sistemas».',
    );
    expect(auditSummary(i18n, base, 'Heading Course')).toBe(
      'Se actualizó la IA de «Heading Course».',
    );
    const unnamed = auditSummary(i18n, base);
    expect(unnamed).toBe('Se actualizó la IA de «Curso sin nombre».');
    expect(unnamed).not.toContain('COH-1A2B3C4D');
  });

  it('uses the resolved catalog heading before a course snapshot and rejects synthetic headings', () => {
    const entry: AuditEntry = {
      ...ENTRY,
      eventType: 'COURSE_COHORT_ACTIVATED',
      entityType: 'COURSE_COHORT',
      entityKey: 'COH-1A2B3C4D',
      summaryLabel: 'COH-1A2B3C4D',
      newValue: { course_name: 'Snapshot course' },
    };
    expect(auditSummary(englishI18n(), entry, 'Catalog course')).toContain('Catalog course');
    expect(auditSummary(englishI18n(), entry, 'COH-1A2B3C4D')).toContain('Snapshot course');
  });

  it('course cohort with synthetic entityKey in summaryLabel falls back cleanly and never leaks COH key', () => {
    const synthetic = {
      ...ENTRY,
      eventType: 'COURSE_COHORT_AI_TOGGLED',
      entityType: 'COURSE_COHORT',
      entityKey: 'COH-1A2B3C4D',
      summaryLabel: 'COH-1A2B3C4D',
      actorId: null,
      actorName: null,
      actorKind: 'SYSTEM' as const,
    };
    expect(auditSummary(i18n, synthetic, 'Análisis Matemático I')).toBe(
      'Se actualizó la IA de «Análisis Matemático I».',
    );
    expect(auditSummary(i18n, { ...synthetic, newValue: { course_name: 'Sistemas' } })).toBe(
      'Se actualizó la IA de «Sistemas».',
    );
    const unnamed = auditSummary(i18n, synthetic);
    expect(unnamed).toBe('Se actualizó la IA de «Curso sin nombre».');
    expect(unnamed).not.toContain('COH-1A2B3C4D');
  });
});
