import { describe, expect, it } from 'vitest';

import type { I18nPort } from '../../../../core/i18n';
import {
  customProfessorLines,
  defaultProfessorGreeting,
  isDefaultProfessorGreeting,
  localizedProfessorLines,
} from './professor-greeting';

/** Port that renders the Spanish dictionary, like a student reading in Spanish. */
const spanish = {
  t: (key: string, params?: Record<string, string | number>) =>
    key === 'courses.harbor.hud.defaultGreetingWithName'
      ? `Hola, soy ${params?.['name']}`
      : key === 'courses.harbor.hud.defaultGreeting'
        ? '¡Hola!'
        : key,
} as unknown as I18nPort;

describe('professor greeting', () => {
  it('recognises the default greeting stored in any language', () => {
    expect(isDefaultProfessorGreeting('Hello, I am Marta', 'Marta')).toBe(true);
    expect(isDefaultProfessorGreeting('Olá, eu sou Marta', 'Marta')).toBe(true);
    expect(isDefaultProfessorGreeting('Hola, soy Marta', 'Marta')).toBe(true);
    expect(isDefaultProfessorGreeting('Hello!')).toBe(true);
    expect(isDefaultProfessorGreeting('¡Hola!')).toBe(true);
    expect(isDefaultProfessorGreeting('Hola')).toBe(true);
  });

  it('matches the name regardless of case and extra spaces', () => {
    expect(isDefaultProfessorGreeting('  hello, i am  marta   perez ', 'Marta Perez')).toBe(true);
  });

  it('does not take a line the professor wrote for the default greeting', () => {
    expect(isDefaultProfessorGreeting('Hola, ¿repasaste la unidad 2?', 'Marta')).toBe(false);
    expect(isDefaultProfessorGreeting('Hola, soy Marta y hoy repasamos recursión', 'Marta')).toBe(
      false,
    );
    expect(isDefaultProfessorGreeting('Hello, I am Marta and I teach algorithms', 'Marta')).toBe(
      false,
    );
    expect(isDefaultProfessorGreeting('Hola, soy Marta', 'Laura')).toBe(false);
    expect(isDefaultProfessorGreeting('Hola, soy Marta')).toBe(false);
  });

  it('shows a default stored in English in the active language', () => {
    expect(localizedProfessorLines(spanish, ['Hello, I am Marta'], 'Marta')).toEqual([
      'Hola, soy Marta',
    ]);
  });

  it('keeps the lines the professor wrote', () => {
    const lines = ['Hello, I am Marta', 'Repasen recursión'];
    expect(customProfessorLines(lines, 'Marta')).toEqual(['Repasen recursión']);
    expect(localizedProfessorLines(spanish, lines, 'Marta')).toEqual([
      'Hola, soy Marta',
      'Repasen recursión',
    ]);
  });

  it('keeps a line that only starts like the greeting', () => {
    const own = 'Hola, soy Marta y hoy repasamos recursión';
    expect(customProfessorLines([own], 'Marta')).toEqual([own]);
    expect(localizedProfessorLines(spanish, [own, 'Hello, I am Marta'], 'Marta')).toEqual([
      own,
      'Hola, soy Marta',
    ]);
  });

  it('falls back to the default greeting with or without a name', () => {
    expect(localizedProfessorLines(spanish, [], '')).toEqual(['¡Hola!']);
    expect(defaultProfessorGreeting(spanish, ' Marta ')).toBe('Hola, soy Marta');
  });
});
