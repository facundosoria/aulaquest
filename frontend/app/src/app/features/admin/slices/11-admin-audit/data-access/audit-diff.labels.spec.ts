import { TestBed } from '@angular/core/testing';
import { beforeEach, describe, expect, it } from 'vitest';

import { I18nPort } from '../../../../../core/i18n';
import {
  englishI18n,
  portugueseI18n,
  provideSpanishI18n,
  spanishI18n,
} from '../../../../../core/i18n/i18n-testing';
import { REPORT_EXPORT_TYPES } from '../../07-admin-dashboard-shell/services/report-export.models';
import {
  auditFieldLabel,
  auditReasonLabel,
  auditValueLabel,
  rawReasonOf,
} from './audit-diff.labels';

describe('audit diff labels', () => {
  let i18n: I18nPort;

  beforeEach(() => {
    TestBed.configureTestingModule({ providers: [provideSpanishI18n()] });
    i18n = TestBed.inject(I18nPort);
  });

  it('courseFieldsAndValues_areNamedWithoutExposingProfessorIds', () => {
    for (const [field, label] of [
      ['professor_name', 'Docente'],
      ['professor_id', 'Docente'],
      ['ai_enabled', 'Inteligencia artificial'],
      ['start_date', 'Fecha de inicio'],
      ['end_date', 'Fecha de fin'],
    ]) {
      expect(auditFieldLabel(i18n, field)).toBe(label);
    }
    expect(auditValueLabel(i18n, 'status', 'ARCHIVED', 'ARCHIVED')).toBe('Archivado');
    for (const [role, label] of [
      ['GESTOR', 'Gestor'],
      ['MANAGER', 'Gestor'],
      ['PROFESSOR', 'Profesor'],
      ['PROFESSOR_READ_ONLY', 'Profesor de solo lectura'],
    ]) {
      expect(auditValueLabel(i18n, 'role', role, role)).toBe(label);
    }
    expect(auditValueLabel(i18n, 'ai_enabled', true, 'true')).toBe('Activada');
    expect(auditValueLabel(i18n, 'ai_enabled', false, 'false')).toBe('Desactivada');
    const id = '11111111-2222-4333-8444-555555555555';
    const wireSnapshot = {
      professor_id: id,
      professor_name: null,
      role: 'GESTOR',
      ai_enabled: true,
    };
    expect(auditValueLabel(i18n, 'professor_id', id, id, wireSnapshot)).toBe('Docente desconocido');
    expect(auditValueLabel(i18n, 'role', wireSnapshot.role, wireSnapshot.role, wireSnapshot)).toBe(
      'Gestor',
    );
    expect(auditValueLabel(i18n, 'ai_enabled', wireSnapshot.ai_enabled, 'true', wireSnapshot)).toBe(
      'Activada',
    );
    expect(auditValueLabel(i18n, 'role', 'NEW_ROLE', 'NEW_ROLE')).toBe('NEW_ROLE');
  });

  it('auditFieldLabel_snakeAndCamelSpelling_resolveTheSameName', () => {
    // GIVEN / WHEN / THEN
    expect(auditFieldLabel(i18n, 'param_key')).toBe('Clave');
    expect(auditFieldLabel(i18n, 'paramKey')).toBe('Clave');
    expect(auditFieldLabel(i18n, 'initial_lives')).toBe('Vidas iniciales');
  });

  it('auditFieldLabel_unknownField_staysAsStored', () => {
    // GIVEN / WHEN / THEN
    expect(auditFieldLabel(i18n, 'something_else')).toBe('something_else');
  });

  it.each([
    [{ from: '2026-01-01', to: '2026-03-31' }, 'Desde: 2026-01-01 · Hasta: 2026-03-31'],
    [{ from: null, to: '2026-03-31' }, 'Desde: — · Hasta: 2026-03-31'],
    [{ from: '2026-01-01' }, 'Desde: 2026-01-01 · Hasta: —'],
    [{ to: null }, 'Desde: — · Hasta: —'],
    [{}, 'Desde: — · Hasta: —'],
    [{ from: '', to: null }, 'Desde: "" · Hasta: —'],
  ])('labels period boundaries including null and missing endpoints', (period, expected) => {
    expect(auditValueLabel(i18n, 'period', period, JSON.stringify(period))).toBe(expected);
  });

  it('preserves unknown period fields and other nested objects', () => {
    const period = { from: '2026-01-01', to: null, future_option: { inclusive: true } };
    expect(auditValueLabel(i18n, 'period', period, JSON.stringify(period))).toBe(
      'Desde: 2026-01-01 · Hasta: — · future_option: {"inclusive":true}',
    );
    const filters = { course_ids: ['course-1'], future_filter: { status: 'ACTIVE' } };
    expect(auditValueLabel(i18n, 'filters', filters, JSON.stringify(filters))).toBe(
      JSON.stringify(filters),
    );
    expect(auditValueLabel(i18n, 'period', null, 'null')).toBe('null');
  });

  it.each([
    ['max_tokens', 'Máximo de tokens'],
    ['model_name', 'Nombre del modelo'],
    ['credential_id', 'Identificador de credencial'],
    ['display_name', 'Alias'],
    ['min_value', 'Valor mínimo'],
    ['duration_minutes', 'Duración en minutos'],
    ['alert_id', 'Identificador de alerta'],
    ['current_value', 'Valor actual'],
    ['title', 'Título'],
    ['recipients', 'Destinatarios'],
    ['category', 'Categoría'],
    ['export_type', 'Tipo de exportación'],
    ['filters', 'Filtros'],
    ['installation_linked', 'Instalación vinculada'],
    ['repository', 'Repositorio'],
  ])('labels phase two field %s', (field, label) => {
    expect(auditFieldLabel(i18n, field)).toBe(label);
  });

  it.each([
    ['indicator', 'FAILURE_RATE', 'Tasa de fallos'],
    ['indicator', 'INACTIVITY_DAYS', 'Días de inactividad'],
    ['indicator', 'HIGH_RISK_STUDENTS_RATE', 'Tasa de estudiantes en alto riesgo'],
    ['indicator', 'DROPOUT_RATE', 'Tasa de abandono'],
    ['indicator', 'CSAT_SATISFACTION', 'Satisfacción CSAT'],
    ['export_type', 'ORGANIZATION_SUMMARY', 'Resumen de organización'],
    ['format', 'pdf', 'PDF'],
    ['format', 'CSV', 'CSV'],
    ['status', 'APPROVED', 'Aprobado'],
    ['status', 'PENDING_REVIEW', 'Pendiente de revisión'],
    ['status', 'RESOLVED', 'Resuelto'],
    ['status', 'DISABLED', 'Deshabilitado'],
    ['language', 'pt', 'Portugués'],
  ])('labels phase two value %s %s', (field, value, label) => {
    expect(auditValueLabel(i18n, field, value, value)).toBe(label);
  });

  it('labels booleans and leaves unknown codes and nested filters intact', () => {
    expect(auditValueLabel(i18n, 'enabled', true, 'true')).toBe('Sí');
    expect(auditValueLabel(i18n, 'deleted', false, 'false')).toBe('No');
    expect(auditValueLabel(i18n, 'recipients', 'FUTURE_GROUP', 'FUTURE_GROUP')).toBe(
      'FUTURE_GROUP',
    );
    expect(auditValueLabel(i18n, 'filters', { status: 'ACTIVE' }, '{"status":"ACTIVE"}')).toBe(
      '{"status":"ACTIVE"}',
    );
  });

  it.each([spanishI18n, englishI18n, portugueseI18n])(
    'labels modeled, synchronous and historical export types in each language',
    createI18n => {
      const port = createI18n();
      for (const type of [...REPORT_EXPORT_TYPES, 'PARAMETERS', 'CSAT', 'AI_CONSUMPTION_METRICS']) {
        const key = `admin.backoffice.audit.diff.values.exportType.${type}`;
        expect(port.has(key)).toBe(true);
        expect(auditValueLabel(port, 'export_type', type, type)).toBe(port.t(key));
        expect(auditValueLabel(port, 'export_type', type, type)).not.toBe(type);
      }
    },
  );

  it.each([
    [spanishI18n, 'PARAMETERS', 'Parámetros'],
    [spanishI18n, 'CSAT', 'Satisfacción CSAT'],
    [portugueseI18n, 'PARAMETERS', 'Parâmetros'],
    [portugueseI18n, 'CSAT', 'Satisfação CSAT'],
  ] as const)(
    'renders synchronous export %s %s with exact localized characters',
    (createI18n, type, expected) => {
      expect(auditValueLabel(createI18n(), 'export_type', type, type)).toBe(expected);
    },
  );

  it('names identifiers only from matching names in the same snapshot', () => {
    const id = '550e8400-e29b-41d4-a716-446655440000';
    expect(auditValueLabel(i18n, 'credential_id', id, id, { display_name: 'Primary key' })).toBe(
      'Primary key',
    );
    expect(
      auditValueLabel(i18n, 'previous_active_model_id', id, id, {
        previous_active_label: 'gpt-old',
      }),
    ).toBe('gpt-old');
    expect(auditValueLabel(i18n, 'id', id, id, { model_name: 'gpt-x' })).toBe('gpt-x');
    expect(auditValueLabel(i18n, 'course_id', id, id, { model_name: 'gpt-x' })).toBe(
      'Curso sin nombre',
    );
    expect(auditValueLabel(i18n, 'credential_id', id, id, { model_name: 'gpt-x' })).toBe(id);
  });

  it.each([undefined, {}, { course_name: null }, { course_name: '' }, { course_name: '   ' }])(
    'never exposes a course UUID when its snapshot has no usable course name: %j',
    snapshot => {
      const id = '550e8400-e29b-41d4-a716-446655440000';
      expect(auditValueLabel(i18n, 'course_id', id, id, snapshot)).toBe('Curso sin nombre');
      expect(auditValueLabel(i18n, 'courseId', id, id, snapshot)).toBe('Curso sin nombre');
    },
  );

  it('uses only a usable same-side course name and keeps a missing course empty', () => {
    const id = '550e8400-e29b-41d4-a716-446655440000';
    expect(auditValueLabel(i18n, 'course_id', id, id, { course_name: 'Programming IV' })).toBe(
      'Programming IV',
    );
    expect(auditValueLabel(i18n, 'course_id', id, id, { course_name: id })).toBe(
      'Curso sin nombre',
    );
    expect(auditValueLabel(i18n, 'course_id', null, '—')).toBe('—');
  });

  it('auditValueLabel_knownCodes_areNamed', () => {
    // GIVEN / WHEN / THEN
    expect(auditValueLabel(i18n, 'owner_microservice', 'T01_USERS', 'T01_USERS')).toBe(
      'Usuarios y Autenticación',
    );
    expect(auditValueLabel(i18n, 'parameter_type', 'SYSTEM', 'SYSTEM')).toBe('Sistema');
    expect(auditValueLabel(i18n, 'value_type', 'STRING', 'STRING')).toBe('Texto libre');
    expect(auditValueLabel(i18n, 'status', 'ACTIVE', 'ACTIVE')).toBe('Activo');
  });

  it('auditValueLabel_unknownCode_staysAsText', () => {
    // GIVEN / WHEN / THEN
    expect(auditValueLabel(i18n, 'status', 'ON_HOLD', 'ON_HOLD')).toBe('ON_HOLD');
    expect(auditValueLabel(i18n, 'owner_microservice', 'T99_X', 'T99_X')).toBe('T99_X');
  });

  it.each(['constructor', 'toString', 'hasOwnProperty', '__proto__'])(
    'prototype property %s is treated as unknown audit data',
    name => {
      expect(auditFieldLabel(i18n, name)).toBe(name);
      expect(auditValueLabel(i18n, name, 'original', 'original')).toBe('original');
      expect(auditValueLabel(i18n, 'status', name, name)).toBe(name);
      expect(auditReasonLabel(i18n, name)).toBe(name);
    },
  );

  it('auditValueLabel_plainValueWithoutField_staysAsText', () => {
    // GIVEN / WHEN / THEN
    expect(auditValueLabel(i18n, null, 5, '5')).toBe('5');
    expect(auditValueLabel(i18n, 'default_value', 5, '5')).toBe('5');
  });

  it('auditValueLabel_validationRules_readAsASentence', () => {
    // GIVEN
    const rules = { max_length: 20, min_length: 5, required_keys: ['a', 'b'], odd_rule: true };

    // WHEN
    const text = auditValueLabel(i18n, 'validation_rules', rules, JSON.stringify(rules));

    // THEN
    expect(text).toBe(
      'Largo máximo: 20 · Largo mínimo: 5 · Claves obligatorias: a, b · odd_rule: true',
    );
  });

  it('auditValueLabel_emptyValidationRules_keepsTheCompactText', () => {
    // GIVEN / WHEN / THEN
    expect(auditValueLabel(i18n, 'validation_rules', {}, '{}')).toBe('{}');
  });

  it('auditReasonLabel_backendReason_isTranslatedAndOthersStay', () => {
    // GIVEN / WHEN / THEN
    expect(auditReasonLabel(i18n, 'Initial dynamic parameter definition creation')).toBe(
      'Alta inicial del parámetro dinámico',
    );
    expect(auditReasonLabel(i18n, 'OVERRIDE_REMOVED')).toBe(
      'Restaurado al valor predeterminado (se quitó el ajuste de la organización)',
    );
    expect(auditReasonLabel(i18n, 'ORGANIZATION_PARAMETER_DELETED')).toBe(
      'Baja del parámetro propio de la organización',
    );
    expect(auditReasonLabel(i18n, 'Initial organization email domain rules')).toBe(
      'Reglas iniciales de dominios de correo de la organización',
    );
    expect(auditReasonLabel(i18n, 'Changed from system setting SYS-06')).toBe(
      'Cambio desde la configuración del sistema SYS-06',
    );
    expect(auditReasonLabel(i18n, 'Ajuste de la cátedra')).toBe('Ajuste de la cátedra');
  });

  it('rawReasonOf_prefersTopLevelReason_andDropsBlankWithoutRevivingPayload', () => {
    // GIVEN / WHEN / THEN
    expect(rawReasonOf({ reason: 'OVERRIDE_REMOVED', payload: { reason: 'OTHER' } })).toBe(
      'OVERRIDE_REMOVED',
    );
    expect(rawReasonOf({ reason: '', payload: { reason: 'OVERRIDE_REMOVED' } })).toBeNull();
    expect(rawReasonOf({ reason: '   ', payload: { reason: 'OVERRIDE_REMOVED' } })).toBeNull();
    expect(rawReasonOf({ reason: null, payload: { reason: 'OVERRIDE_REMOVED' } })).toBe(
      'OVERRIDE_REMOVED',
    );
    expect(rawReasonOf({ reason: null, payload: {} })).toBeNull();
  });
});
