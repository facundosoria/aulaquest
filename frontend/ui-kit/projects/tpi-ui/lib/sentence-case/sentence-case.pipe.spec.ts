import { describe, expect, it } from 'vitest';
import { SentenceCasePipe } from './sentence-case.pipe';

describe('SentenceCasePipe', () => {
  const pipe = new SentenceCasePipe();

  it('should transform empty or null values to empty string', () => {
    expect(pipe.transform('')).toBe('');
    expect(pipe.transform(null)).toBe('');
    expect(pipe.transform(undefined)).toBe('');
  });

  it('should capitalize the first letter of a sentence', () => {
    expect(pipe.transform('hola mundo')).toBe('Hola mundo');
  });

  it('should capitalize after sentence-ending punctuation', () => {
    expect(pipe.transform('hola mundo. esto es una prueba!')).toBe(
      'Hola mundo. Esto es una prueba!',
    );
  });

  it('should handle inverted question and exclamation marks in Spanish', () => {
    expect(pipe.transform('¿cómo estás? ¡muy bien!')).toBe('¿Cómo estás? ¡Muy bien!');
  });
});
