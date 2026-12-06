import { describe, expect, it } from 'vitest';

import { openAnswerText } from './open-answer-text';

describe('openAnswerText', () => {
  it('keeps plain text as it is', () => {
    expect(openAnswerText('REST es un estilo de arquitectura')).toBe(
      'REST es un estilo de arquitectura',
    );
  });

  it('unwraps the text of a JSON object', () => {
    expect(openAnswerText('{"text":"REST es un estilo"}')).toBe('REST es un estilo');
    expect(openAnswerText('{"answer":"Un índice acelera búsquedas"}')).toBe(
      'Un índice acelera búsquedas',
    );
  });

  it('keeps accents and line breaks of a JSON answer', () => {
    expect(openAnswerText(JSON.stringify({ text: 'Línea uno\nAcción dos' }))).toBe(
      'Línea uno\nAcción dos',
    );
  });

  it('unwraps a JSON string', () => {
    expect(openAnswerText('"solo texto"')).toBe('solo texto');
  });

  it('returns null for an empty or missing answer', () => {
    expect(openAnswerText(null)).toBeNull();
    expect(openAnswerText(undefined)).toBeNull();
    expect(openAnswerText('   ')).toBeNull();
  });

  it('keeps what it cannot read as text, so nothing the student wrote is lost', () => {
    expect(openAnswerText('{no es json')).toBe('{no es json');
    expect(openAnswerText('{"selected_index":1}')).toBe('{"selected_index":1}');
  });
});
