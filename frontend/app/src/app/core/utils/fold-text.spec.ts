import { describe, expect, it } from 'vitest';

import { foldText } from './fold-text';

describe('foldText', () => {
  it('drops accents, the tilde and the dieresis, and lowers the case', () => {
    expect(foldText('Programación AÑO Pingüino')).toBe('programacion ano pinguino');
  });

  it('drops the spaces around the text, not the ones inside it', () => {
    expect(foldText('  Bases de  Datos ')).toBe('bases de  datos');
  });

  it('keeps the characters that are not marks, like a caret or a backtick', () => {
    expect(foldText('a^b`c')).toBe('a^b`c');
  });
});
