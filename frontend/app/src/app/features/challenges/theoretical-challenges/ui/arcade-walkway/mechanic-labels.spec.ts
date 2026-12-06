import { StudentQuestion } from '../../data-access/student-attempt.models';

import { spanishI18n } from '../../../../../core/i18n/i18n-testing';
import { MechanicKey, mechanicOf } from './mechanic-labels';

describe('mechanic labels (HU74)', () => {
  const i18n = spanishI18n();
  const label = (key: MechanicKey): string => i18n.t(`arcadeAssets.mechanic.${key}.label`);
  const hint = (key: MechanicKey): string => i18n.t(`arcadeAssets.mechanic.${key}.hint`);
  const KEYS: MechanicKey[] = [
    'DOORS',
    'BRIDGE',
    'SCROLLS',
    'DELIVERY',
    'TYPEWRITER',
    'CALCULATOR',
    'LECTERN',
    'CLOZE',
    'DIALOG',
  ];

  const question = (type: string, payload: unknown): StudentQuestion => ({
    itemVersionId: 1,
    statement: '¿?',
    type,
    points: 0,
    payload,
  });

  it('names a true or false as doors (HU74 mechanics)', () => {
    expect(mechanicOf(question('TRUE_FALSE', {}))).toBe('DOORS');
    expect(label(mechanicOf(question('TRUE_FALSE', {})))).toBe('Puertas');
  });

  it('names a missing word as the bridge', () => {
    const payload = { text: '___ y ___', gaps: [{ options: ['x'] }, { options: ['y', 'z'] }] };

    expect(mechanicOf(question('MISSING_WORD', payload))).toBe('BRIDGE');
    expect(label('BRIDGE')).toBe('Puente');
  });

  it('names an ordering as the scrolls', () => {
    expect(mechanicOf(question('ORDERING', { items: ['a', 'b', 'c'] }))).toBe('SCROLLS');
    expect(label('SCROLLS')).toBe('Pergaminos');
  });

  it('names a cloze as the blanks, and a calculated question as the calculator or the doors', () => {
    const cloze = {
      text: 'a ___ b ___',
      blanks: [
        { type: 'NUMERIC', payload: {} },
        { type: 'TRUE_FALSE', payload: {} },
      ],
    };

    expect(mechanicOf(question('CLOZE', cloze))).toBe('CLOZE');
    expect(label('CLOZE')).toBe('Espacios');
    expect(mechanicOf(question('CALCULATED', { values: { b: 7 } }))).toBe('CALCULATOR');
    expect(mechanicOf(question('CALCULATED_SIMPLE', { values: { x: 4 } }))).toBe('CALCULATOR');
    expect(label(mechanicOf(question('CALCULATED', { values: {} })))).toBe('Calculadora');
    expect(
      label(mechanicOf(question('CALCULATED_MULTIPLE_CHOICE', { values: {}, options: [1, 2] }))),
    ).toBe('Puertas');
  });

  it('names a matching as the delivery', () => {
    expect(mechanicOf(question('MATCHING', { left: ['a', 'b'], right: ['x', 'y'] }))).toBe(
      'DELIVERY',
    );
    expect(label('DELIVERY')).toBe('Reparto');
  });

  it('names a short answer as the typewriter', () => {
    expect(mechanicOf(question('SHORT_ANSWER', {}))).toBe('TYPEWRITER');
    expect(label('TYPEWRITER')).toBe('Máquina de escribir');
  });

  it('names a numeric answer as the calculator', () => {
    expect(mechanicOf(question('NUMERIC', {}))).toBe('CALCULATOR');
    expect(label('CALCULATOR')).toBe('Calculadora');
  });

  it('names an open answer as the lectern', () => {
    expect(mechanicOf(question('OPEN_ANSWER', {}))).toBe('LECTERN');
    expect(label('LECTERN')).toBe('Atril');
  });

  it('keeps the dialog for a multiple choice with several correct answers', () => {
    const payload = { options: ['a', 'b'], multipleAnswers: true };

    expect(mechanicOf(question('MULTIPLE_CHOICE', payload))).toBe('DIALOG');
    expect(label('DIALOG')).toBe('Diálogo');
  });

  it('explains every mechanic in its hint, the dialog included', () => {
    for (const key of KEYS) {
      expect(hint(key)).toContain(label(key));
    }
    expect(hint('DIALOG')).toContain('no entra en ninguna mecánica');
  });
});
