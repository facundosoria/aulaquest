import { describe, expect, it } from 'vitest';

import en from '../../../../assets/i18n/en.json';
import es from '../../../../assets/i18n/es.json';
import pt from '../../../../assets/i18n/pt.json';
import type { CreditDirection, CreditMovementSource } from './ai-credit.models';
import {
  type CreditMovementLike,
  creditMovementLabel,
  creditUsageLabel,
} from './credit-movement-label';

const entry = (
  source: CreditMovementSource | null | undefined,
  direction: CreditDirection = 'CREDIT',
): CreditMovementLike => ({
  source,
  direction,
  domain: null,
});
const use = (domain: string | null): CreditMovementLike => ({
  source: null,
  direction: 'DEBIT' as const,
  domain,
});

/** Reads a dotted key from a dictionary. */
function textOf(dictionary: unknown, key: string): unknown {
  return key
    .split('.')
    .reduce<unknown>(
      (node, part) => (node as Record<string, unknown> | undefined)?.[part],
      dictionary,
    );
}

describe('creditMovementLabel', () => {
  it('names each entry by its source, as the demo says it to the student', () => {
    expect(es.aiCredits.movements.source).toEqual({
      INITIAL: 'Asignación inicial',
      PROFESSOR: 'Te asignó el docente',
      ADMIN: 'Recarga',
      MARKET: 'Compra en Mercado',
    });
    expect(creditMovementLabel(entry('INITIAL'), 'student')).toEqual({
      key: 'aiCredits.movements.source.INITIAL',
      icon: 'star',
    });
    expect(creditMovementLabel(entry('PROFESSOR'), 'student')).toEqual({
      key: 'aiCredits.movements.source.PROFESSOR',
      icon: 'user',
    });
    expect(creditMovementLabel(entry('ADMIN'), 'student').key).toBe(
      'aiCredits.movements.source.ADMIN',
    );
    expect(creditMovementLabel(entry('MARKET'), 'student')).toEqual({
      key: 'aiCredits.movements.source.MARKET',
      icon: 'store',
    });
  });

  it('says it in the third person to a teacher looking at a student', () => {
    expect(creditMovementLabel(entry('PROFESSOR'), 'teacher').key).toBe(
      'aiCredits.movements.teacherSource.PROFESSOR',
    );
    expect(es.aiCredits.movements.teacherSource.PROFESSOR).toBe('Asignación del docente');
    expect(creditMovementLabel(entry('MARKET'), 'teacher').key).toBe(
      'aiCredits.movements.source.MARKET',
    );
  });

  it('names a use by its AI feature: Tutor, Agente de código or a generic AI use', () => {
    expect(creditMovementLabel(use('tutor'), 'student')).toEqual({
      key: 'aiCredits.movements.usage.tutor',
      icon: 'bot',
    });
    expect(creditMovementLabel(use('assistant'), 'teacher')).toEqual({
      key: 'aiCredits.movements.usage.assistant',
      icon: 'terminal',
    });
    expect(es.aiCredits.movements.usage.assistant).toBe('Agente de código');
    expect(creditMovementLabel(use('evaluator'), 'student').key).toBe(
      'aiCredits.movements.usage.other',
    );
    expect(creditMovementLabel(use(null), 'student').key).toBe('aiCredits.movements.usage.other');
  });

  it.each(['constructor', 'toString'])('ignores inherited keys such as %s', key => {
    expect(creditMovementLabel(use(key), 'student')).toEqual(creditUsageLabel(null));
    expect(creditUsageLabel(key)).toEqual({ key: 'aiCredits.movements.usage.other', icon: 'bot' });
    expect(es.aiCredits.movements.usage.other).toBe('Uso de IA');
    expect(creditMovementLabel(entry(key as CreditMovementSource), 'student')).toEqual(
      creditMovementLabel(entry(null), 'student'),
    );
  });

  it('uses the notebook kind before the domain in a student movement', () => {
    expect(
      creditMovementLabel({ ...use('agent'), kind: 'NOTEBOOK_CONSUMPTION' }, 'student'),
    ).toEqual({
      key: 'aiCredits.movements.usage.agent',
      icon: 'book',
    });
    expect(creditMovementLabel({ ...use(null), kind: 'NOTEBOOK_CONSUMPTION' }, 'student')).toEqual(
      creditUsageLabel('agent'),
    );
  });

  it('uses a neutral notebook label in the teacher movement list', () => {
    expect(
      creditMovementLabel({ ...use('agent'), kind: 'NOTEBOOK_CONSUMPTION' }, 'teacher'),
    ).toEqual({
      key: 'aiCredits.movements.teacherUsage.agent',
      icon: 'book',
    });
    expect([
      es.aiCredits.movements.teacherUsage.agent,
      en.aiCredits.movements.teacherUsage.agent,
      pt.aiCredits.movements.teacherUsage.agent,
    ]).toEqual(['Cuaderno', 'Notebook', 'Caderno']);
  });

  it.each(['student', 'teacher'] as const)(
    'uses the generic label for other agent debits seen by a %s',
    audience => {
      expect(creditMovementLabel(use('agent'), audience)).toEqual(creditUsageLabel(null));
      expect(creditMovementLabel({ ...use('agent'), kind: 'CONSUMPTION' }, audience)).toEqual(
        creditUsageLabel(null),
      );
    },
  );

  it('falls back on the direction when an older service sends no source', () => {
    expect(creditMovementLabel(entry(undefined), 'student').key).toBe(
      'aiCredits.movements.received',
    );
    expect(creditMovementLabel(entry(null, 'NONE'), 'student')).toEqual({
      key: 'aiCredits.movements.other',
      icon: 'scroll',
    });
    expect(
      creditMovementLabel(
        { source: 'UNKNOWN' as CreditMovementSource, direction: 'CREDIT', domain: null },
        'student',
      ).key,
    ).toBe('aiCredits.movements.received');
  });

  it('names the categories of the usage chart like the movements', () => {
    expect(creditUsageLabel('tutor').key).toBe('aiCredits.movements.usage.tutor');
    expect(creditUsageLabel('assistant').key).toBe('aiCredits.movements.usage.assistant');
    expect(creditUsageLabel(undefined).key).toBe('aiCredits.movements.usage.other');
  });

  it('has every label in es, en and pt', () => {
    const keys = [
      ...(['INITIAL', 'PROFESSOR', 'ADMIN', 'MARKET'] as const).map(
        source => creditMovementLabel(entry(source), 'student').key,
      ),
      creditMovementLabel(entry('PROFESSOR'), 'teacher').key,
      ...['tutor', 'assistant', null].map(
        domain => creditMovementLabel(use(domain), 'student').key,
      ),
      creditUsageLabel('agent').key,
      creditMovementLabel({ ...use('agent'), kind: 'NOTEBOOK_CONSUMPTION' }, 'teacher').key,
      creditMovementLabel(entry(null), 'student').key,
      creditMovementLabel(entry(null, 'NONE'), 'student').key,
    ];
    for (const dictionary of [es, en, pt])
      for (const key of keys) expect(typeof textOf(dictionary, key), key).toBe('string');
  });
});
